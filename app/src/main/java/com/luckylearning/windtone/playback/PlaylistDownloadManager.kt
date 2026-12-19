package com.luckylearning.windtone.playback

import android.content.Context
import android.net.Uri
import com.luckylearning.windtone.data.DownloadedIndex
import com.luckylearning.windtone.data.DownloadsBus
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.data.online.NetworkPolicy
import com.luckylearning.windtone.data.online.OnlineLibrary
import com.luckylearning.windtone.data.online.OnlineResolver
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.online.source.Quality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.provider.DocumentsContract
import com.luckylearning.windtone.data.docIdOf

/**
 * 整份在线歌单离线下载：统一队列、逐首取址并保存到用户授权的 SAF 下载目录。
 * 与「边播边存」共享同一缓存与落盘实现，但独立管理进度、取消、重试与失败统计。
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object PlaylistDownloadManager {

    enum class State { RUNNING, COMPLETED, CANCELED, FAILED }

    data class Task(
        val sheetKey: String,
        val title: String,
        val total: Int,
        val completed: Int = 0,
        val failed: Int = 0,
        val currentTitle: String = "",
        val currentProgress: Float = 0f,
        val state: State = State.RUNNING,
        val error: String? = null,
        val quality: String = "",
        val directory: String = "",
        val updatedAt: Long = 0L,
    ) {
        val overallProgress: Float
            get() = if (total <= 0) 0f else ((completed + failed + currentProgress) / total).coerceIn(0f, 1f)
    }

    private data class Request(
        val context: Context,
        val sheet: OnlineSonglists.Sheet,
        val tracks: List<OnlineTrack>,
        val treeUri: String,
        val wifiOnly: Boolean,
        val quality: Quality?,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val jobs = HashMap<String, Job>()
    private val requests = HashMap<String, Request>()
    private val _tasks = MutableStateFlow<Map<String, Task>>(emptyMap())
    val tasks: StateFlow<Map<String, Task>> = _tasks.asStateFlow()

    fun taskOf(sheetKey: String): Task? = _tasks.value[sheetKey]

    /** 该任务是否还有可重试的请求记录（下载管理页据此决定显不显示「重试」）。 */
    fun canRetry(sheetKey: String): Boolean = synchronized(lock) { requests[sheetKey] != null }

    fun start(
        context: Context,
        sheet: OnlineSonglists.Sheet,
        tracks: List<OnlineTrack>,
        treeUri: String,
        wifiOnly: Boolean,
        quality: Quality? = null,
    ) {
        val app = context.applicationContext
        if (tracks.isEmpty()) return
        if (treeUri.isBlank()) {
            setTask(sheet.key, Task(sheet.key, sheet.name, tracks.size, state = State.FAILED, error = "请先在设置中选择下载目录"))
            return
        }
        val hasPermission = app.contentResolver.persistedUriPermissions.any {
            it.uri.toString() == treeUri && it.isWritePermission
        }
        if (!hasPermission) {
            setTask(sheet.key, Task(sheet.key, sheet.name, tracks.size, state = State.FAILED, error = "下载目录没有写入权限，请重新选择目录"))
            return
        }
        if (wifiOnly && !NetworkPolicy.isWifiConnected(app)) {
            setTask(sheet.key, Task(sheet.key, sheet.name, tracks.size, state = State.FAILED, error = "当前不是 Wi-Fi 网络，已暂停整单下载"))
            return
        }
        synchronized(lock) {
            jobs[sheet.key]?.cancel()
            val req = Request(app, sheet, tracks, treeUri, wifiOnly, quality)
            requests[sheet.key] = req
            setTask(
                sheet.key,
                Task(
                    sheet.key, sheet.name, tracks.size,
                    quality = quality?.id ?: Prefs(app).onlineQuality,
                    directory = treeUri,
                ),
            )
            jobs[sheet.key] = scope.launch { runRequest(req) }
        }
    }

    /** 重试同一任务中尚未离线保存的曲目。 */
    fun retry(context: Context, sheetKey: String) {
        val req = synchronized(lock) { requests[sheetKey] } ?: return
        val pending = req.tracks.filter { !DownloadedIndex.isDownloaded(req.context, it.stableKey) }
        if (pending.isEmpty()) {
            setTask(sheetKey, (taskOf(sheetKey) ?: Task(sheetKey, req.sheet.name, req.tracks.size)).copy(state = State.COMPLETED, failed = 0))
            return
        }
        start(req.context, req.sheet, req.tracks, req.treeUri, req.wifiOnly, req.quality)
    }

    fun cancel(sheetKey: String) {
        val hadJob = synchronized(lock) {
            jobs.remove(sheetKey)?.also { it.cancel() } != null
        }
        if (!hadJob && taskOf(sheetKey)?.state != State.RUNNING) return
        _tasks.update { map ->
            val t = map[sheetKey] ?: return@update map
            if (t.state != State.RUNNING) return@update map
            map + (sheetKey to t.copy(state = State.CANCELED, error = "已取消", currentProgress = 0f, updatedAt = System.currentTimeMillis()))
        }
    }

    fun dismiss(sheetKey: String) {
        synchronized(lock) {
            if (jobs[sheetKey]?.isActive == true) return
            requests.remove(sheetKey)
        }
        _tasks.update { it - sheetKey }
    }

    /** 下载目录已用空间（音频等文件大小合计），用于整单下载面板显示占用。 */
    suspend fun directoryUsageBytes(context: Context, treeUri: String): Long = withContext(Dispatchers.IO) {
        if (treeUri.isBlank()) return@withContext 0L
        runCatching {
            val app = context.applicationContext
            val resolver = app.contentResolver
            val tree = Uri.parse(treeUri)
            val rootId = docIdOf(treeUri) ?: return@runCatching 0L
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, rootId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
            )
            var total = 0L
            resolver.query(children, projection, null, null, null)?.use { c ->
                val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val mimeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                while (c.moveToNext()) {
                    if (idIdx < 0 || mimeIdx < 0) continue
                    if (c.getString(mimeIdx) == DocumentsContract.Document.MIME_TYPE_DIR) continue
                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) total += c.getLong(sizeIdx).coerceAtLeast(0L)
                }
            }
            total
        }.getOrDefault(0L)
    }

    private fun setTask(key: String, task: Task) {
        _tasks.update { it + (key to task.copy(updatedAt = System.currentTimeMillis())) }
    }

    private fun isCurrentJob(key: String, job: Job?): Boolean =
        job != null && synchronized(lock) { jobs[key] === job }

    private suspend fun runRequest(req: Request) {
        val thisJob = currentCoroutineContext()[Job]
        val key = req.sheet.key
        val total = req.tracks.size
        var completed = 0
        var failed = 0
        var lastQuality = ""
        val preferred = req.quality ?: Quality.of(Prefs(req.context).onlineQuality)
        val library = OnlineLibrary(req.context)
        // 整单下载逐首落盘，每首都会 notifyChanged；合并成批次结束后的单次通知，
        // 否则曲库域会按每首歌各跑一次全量扫描并反复弹「正在刷新列表…」。
        val batchId = DownloadsBus.beginBatch()
        try {
            for ((index, track) in req.tracks.withIndex()) {
                currentCoroutineContext().ensureActive()
                if (req.wifiOnly && !NetworkPolicy.isWifiConnected(req.context)) {
                    throw IllegalStateException("当前不是 Wi-Fi 网络，已暂停整单下载")
                }
                if (DownloadedIndex.isDownloaded(req.context, track.stableKey)) {
                    completed++
                    updateProgress(key, req, thisJob, completed, failed, index, track.title, 1f, lastQuality)
                    continue
                }
                updateProgress(key, req, thisJob, completed, failed, index, track.title, 0f, lastQuality)
                // 单首解析 / 保存异常只记这一首失败，不中断整单任务，之后可「重试失败曲目」
                val ok = try {
                    val resolved = OnlineResolver.resolve(track, preferred)
                    if (resolved == null) {
                        false
                    } else {
                        lastQuality = resolved.quality.id
                        val song = library.upsert(track).copy(
                            uri = Uri.parse(resolved.url).buildUpon().fragment(track.stableKey).build(),
                        )
                        OnlineSongSaver.saveForDownload(req.context, song, req.treeUri) { p ->
                            updateProgress(key, req, thisJob, completed, failed, index, track.title, p, lastQuality)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
                if (ok) completed++ else failed++
                updateProgress(key, req, thisJob, completed, failed, index + 1, "", 0f, lastQuality)
            }
            if (isCurrentJob(key, thisJob)) {
                val state = if (failed == 0) State.COMPLETED else State.FAILED
                setTask(
                    key,
                    Task(
                        sheetKey = key,
                        title = req.sheet.name,
                        total = total,
                        completed = completed,
                        failed = failed,
                        state = state,
                        error = if (failed == 0) null else "有 $failed 首下载失败，可重试",
                        quality = lastQuality,
                        directory = req.treeUri,
                    ),
                )
            }
        } catch (e: CancellationException) {
            if (isCurrentJob(key, thisJob)) {
                setTask(
                    key,
                    Task(
                        sheetKey = key,
                        title = req.sheet.name,
                        total = total,
                        completed = completed,
                        failed = failed,
                        state = State.CANCELED,
                        error = "已取消",
                        quality = lastQuality,
                        directory = req.treeUri,
                    ),
                )
            }
            throw e
        } catch (e: Exception) {
            if (isCurrentJob(key, thisJob)) {
                setTask(
                    key,
                    Task(
                        sheetKey = key,
                        title = req.sheet.name,
                        total = total,
                        completed = completed,
                        failed = total - completed,
                        state = State.FAILED,
                        error = e.message?.take(120) ?: "整单下载失败",
                        quality = lastQuality,
                        directory = req.treeUri,
                    ),
                )
            }
        } finally {
            DownloadsBus.endBatch(batchId)
            synchronized(lock) {
                if (thisJob != null && jobs[key] === thisJob) {
                    jobs.remove(key)
                }
            }
        }
    }

    private fun updateProgress(
        key: String,
        req: Request,
        thisJob: Job?,
        completed: Int,
        failed: Int,
        index: Int,
        title: String,
        itemProgress: Float,
        quality: String,
    ) {
        if (!isCurrentJob(key, thisJob)) return
        _tasks.update { map ->
            val old = map[key] ?: Task(key, req.sheet.name, req.tracks.size)
            if (old.state != State.RUNNING) return@update map
            map + (key to old.copy(
                completed = completed,
                failed = failed,
                currentTitle = title,
                currentProgress = if (index < old.total) itemProgress.coerceIn(0f, 1f) else 0f,
                quality = quality.ifBlank { old.quality },
                directory = req.treeUri,
                updatedAt = System.currentTimeMillis(),
            ))
        }
    }
}
