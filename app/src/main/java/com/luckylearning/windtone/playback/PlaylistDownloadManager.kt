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

    /** 单首曲目在整单下载里的状态（下载中页逐首歌曲卡片据此画进度） */
    enum class ItemState { PENDING, RUNNING, DONE, FAILED }

    data class ItemProgress(
        val state: ItemState = ItemState.PENDING,
        val progress: Float = 0f,
        val quality: String = "",
    )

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
        /**
         * 本任务的曲目清单（同一份列表引用，进度更新只 copy Task 不复制元素）。
         * 下载中页按它渲染与「已下载」同款的歌曲卡片列表。
         */
        val tracks: List<OnlineTrack> = emptyList(),
        /** 每首曲目的实时状态，键为 [OnlineTrack.stableKey] */
        val items: Map<String, ItemProgress> = emptyMap(),
    ) {
        val overallProgress: Float
            get() = if (total <= 0) 0f else ((completed + failed + currentProgress) / total).coerceIn(0f, 1f)
    }

    private fun initialItems(tracks: List<OnlineTrack>): Map<String, ItemProgress> =
        tracks.associate { it.stableKey to ItemProgress() }

    /** 取消 / 异常中止时把正在下的那首退回等待态，已完成的保持完成 */
    private fun settleRunning(items: Map<String, ItemProgress>): Map<String, ItemProgress> =
        items.mapValues { (_, p) ->
            if (p.state == ItemState.RUNNING) p.copy(state = ItemState.PENDING, progress = 0f) else p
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
        val items = initialItems(tracks)
        if (treeUri.isBlank()) {
            setTask(sheet.key, Task(sheet.key, sheet.name, tracks.size, state = State.FAILED, error = "请先在设置中选择下载目录", tracks = tracks, items = items))
            return
        }
        val hasPermission = app.contentResolver.persistedUriPermissions.any {
            it.uri.toString() == treeUri && it.isWritePermission
        }
        if (!hasPermission) {
            setTask(sheet.key, Task(sheet.key, sheet.name, tracks.size, state = State.FAILED, error = "下载目录没有写入权限，请重新选择目录", tracks = tracks, items = items))
            return
        }
        if (wifiOnly && !NetworkPolicy.isWifiConnected(app)) {
            setTask(sheet.key, Task(sheet.key, sheet.name, tracks.size, state = State.FAILED, error = "当前不是 Wi-Fi 网络，已暂停整单下载", tracks = tracks, items = items))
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
                    tracks = tracks,
                    items = items,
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
            val current = taskOf(sheetKey)
            val doneItems = current?.items.orEmpty().mapValues { (_, p) ->
                ItemProgress(ItemState.DONE, 1f, p.quality)
            }
            setTask(
                sheetKey,
                (current ?: Task(sheetKey, req.sheet.name, req.tracks.size, tracks = req.tracks))
                    .copy(state = State.COMPLETED, failed = 0, items = doneItems),
            )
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
            map + (sheetKey to t.copy(
                state = State.CANCELED,
                error = "已取消",
                currentProgress = 0f,
                items = settleRunning(t.items),
                updatedAt = System.currentTimeMillis(),
            ))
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
                    updateProgress(
                        key, req, thisJob, completed, failed, index, track.title, 1f, lastQuality,
                        itemKey = track.stableKey,
                        item = ItemProgress(ItemState.DONE, 1f, lastQuality),
                    )
                    continue
                }
                updateProgress(
                    key, req, thisJob, completed, failed, index, track.title, 0f, lastQuality,
                    itemKey = track.stableKey,
                    item = ItemProgress(ItemState.RUNNING, 0f, lastQuality),
                )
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
                            updateProgress(
                                key, req, thisJob, completed, failed, index, track.title, p, lastQuality,
                                itemKey = track.stableKey,
                                item = ItemProgress(ItemState.RUNNING, p.coerceIn(0f, 1f), lastQuality),
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
                if (ok) completed++ else failed++
                val itemQuality = if (ok) lastQuality else ""
                updateProgress(
                    key, req, thisJob, completed, failed, index + 1, "", 0f, lastQuality,
                    itemKey = track.stableKey,
                    item = ItemProgress(
                        if (ok) ItemState.DONE else ItemState.FAILED,
                        if (ok) 1f else 0f,
                        itemQuality,
                    ),
                )
            }
            if (isCurrentJob(key, thisJob)) {
                val state = if (failed == 0) State.COMPLETED else State.FAILED
                val prev = taskOf(key)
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
                        tracks = req.tracks,
                        items = prev?.items ?: initialItems(req.tracks),
                    ),
                )
            }
        } catch (e: CancellationException) {
            if (isCurrentJob(key, thisJob)) {
                val prev = taskOf(key)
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
                        tracks = req.tracks,
                        items = settleRunning(prev?.items.orEmpty()),
                    ),
                )
            }
            throw e
        } catch (e: Exception) {
            if (isCurrentJob(key, thisJob)) {
                val prev = taskOf(key)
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
                        tracks = req.tracks,
                        items = settleRunning(prev?.items.orEmpty()),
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
        itemKey: String? = null,
        item: ItemProgress? = null,
    ) {
        if (!isCurrentJob(key, thisJob)) return
        _tasks.update { map ->
            val old = map[key] ?: Task(key, req.sheet.name, req.tracks.size, tracks = req.tracks)
            if (old.state != State.RUNNING) return@update map
            val items = if (itemKey != null && item != null) old.items + (itemKey to item) else old.items
            map + (key to old.copy(
                completed = completed,
                failed = failed,
                currentTitle = title,
                currentProgress = if (index < old.total) itemProgress.coerceIn(0f, 1f) else 0f,
                quality = quality.ifBlank { old.quality },
                directory = req.treeUri,
                items = items,
                updatedAt = System.currentTimeMillis(),
            ))
        }
    }
}
