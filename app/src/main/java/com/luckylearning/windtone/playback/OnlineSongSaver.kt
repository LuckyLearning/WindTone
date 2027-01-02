package com.luckylearning.windtone.playback

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.provider.DocumentsContract
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.exoplayer.offline.Downloader
import androidx.media3.exoplayer.offline.ProgressiveDownloader
import com.luckylearning.windtone.data.DownloadedIndex
import com.luckylearning.windtone.data.DownloadedSongs
import com.luckylearning.windtone.data.DownloadsBus
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.data.docIdOf
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.runCatchingCancellable
import com.luckylearning.windtone.lyrics.Lyrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream
import java.util.Locale

/**
 * 边播边存：在线歌曲在播放缓存补齐后，复制一份完整音频到用户授权的 SAF 目录。
 *
 * 三条硬约束（与「在线缓存」严格分工）：
 *
 *  1. **只读取缓存，不碰播放链路**。保存过程不删缓存分片、不改队列、不替换当前媒体项，
 *     更不会把保存好的文件重新扫进曲库 —— 之后继续播这首歌仍然走原来的在线缓存。
 *  2. **不抢正在播的带宽**。播放中只有「缓存已经完整」时才做纯磁盘复制；缺口留给播放器
 *     自己填。只有切歌后这首不再出声，才用低限速补齐剩余分片再落盘。
 *  3. **失败静默**。目录权限失效、磁盘满、音源 403 都只记日志，播放照旧。默认是关的。
 */
@androidx.annotation.OptIn(UnstableApi::class)
object OnlineSongSaver {

    private const val TAG = "OnlineSongSaver"

    /** 歌词 `.lrc` 旁车的 MIME：不能用 `text/plain`，否则 SAF 会自动补成 `.lrc.txt`。 */
    private const val SIDECAR_MIME = "application/octet-stream"

    /** 文件名非法字符：逐首保存都会用到，编译一次复用 */
    private val UNSAFE_FILE_CHARS = Regex("[\\\\/:*?\"<>|\r\n\t]")

    /** 落盘 / 重写标签时的搬运缓冲：128KB 在顺序 IO 上已经能打满，同时只占一份小内存。 */
    private const val BUFFER_SIZE = 128 * 1024

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()

    @Volatile
    private var job: Job? = null

    @Volatile
    private var downloader: ProgressiveDownloader? = null

    private val _status = MutableStateFlow("空闲")
    val status: StateFlow<String> = _status.asStateFlow()

    /** 开关 + 目录权限都在才真正动手；只有读权限不够，写文件必须有 WRITE 授权。 */
    fun enabled(context: Context, treeUri: String): Boolean {
        if (treeUri.isBlank() || !Prefs(context).onlineSaveToDirectory) return false
        return hasWritePermission(context, treeUri)
    }

    private fun hasWritePermission(context: Context, treeUri: String): Boolean =
        context.contentResolver.persistedUriPermissions.any {
            it.uri.toString() == treeUri && it.isWritePermission
        }

    /** 缓存里已经有整首歌（字节数对得上内容长度）时可以只做磁盘复制，不必再联网。 */
    fun isCacheComplete(context: Context, song: Song): Boolean {
        if (!CachePrefetchPolicy.isRemote(song.uri.scheme)) return false
        val key = OnlineMediaCache.stableKey(song.uri) ?: return false
        return isCacheComplete(context, key)
    }

    private fun isCacheComplete(context: Context, key: String): Boolean {
        if (key.isBlank()) return false
        val cache = OnlineMediaCache.cacheForPrefetch(context) ?: return false
        val total = runCatching {
            ContentMetadata.getContentLength(cache.getContentMetadata(key))
        }.getOrDefault(-1L)
        if (total <= 0L) return false
        val cached = runCatching { cache.getCachedLength(key, 0L, total) }.getOrDefault(-1L)
        return cached >= total
    }

    /**
     * 排队保存一首。
     *
     * [completeCache] = false：只在缓存已完整时复制（播放中走这条）；
     * [completeCache] = true：允许补齐剩余分片后再复制（切歌后走这条）。
     * [releaseCache] = true：落盘确认后把这首歌在**播放缓存**里的分片释放掉。
     * 播放缓存（`cacheDir/online_media`）只是这次保存的中转站，同一份音频在缓存和下载目录
     * 各留一份等于双倍占用；切歌后这首歌不再出声，复制完就该把中转那份腾出来。
     */
    fun enqueue(
        context: Context,
        song: Song,
        treeUri: String,
        completeCache: Boolean,
        lyrics: Lyrics? = null,
        releaseCache: Boolean = false,
    ) {
        if (!enabled(context, treeUri)) return
        if (!CachePrefetchPolicy.isRemote(song.uri.scheme)) return
        val key = OnlineMediaCache.stableKey(song.uri) ?: return
        synchronized(lock) {
            if (job?.isActive == true && currentKey == key) return
            val lastFailure = failedAt[key] ?: 0L
            if (SystemClock.elapsedRealtime() - lastFailure < 30_000L) return
            cancelLocked()
            currentKey = key
            _status.value = "保存中：${song.displayName.ifBlank { song.title }}"
            val app = context.applicationContext
            val fileName = outputFileName(song)
            job = scope.launch {
                val saved = runCatchingCancellable {
                    if (completeCache && !isCacheComplete(app, key)) ensureFullyCached(app, song, key)
                    // 封面与标签内嵌进音频本身；歌词单独写成同目录同名 `.lrc` 文件。
                    // 封面或歌词取不到（网络失败 / 音源没有）也不影响音频落盘。
                    val cover = runCatchingCancellable {
                        com.luckylearning.windtone.data.CoverRepository.loadRaw(
                            app,
                            song,
                            allowOnlineFetch = !com.luckylearning.windtone.ui.theme.PerformanceMode.flagsNow.coverOff,
                        )
                    }.getOrNull()
                    copyToDirectory(app, song, key, treeUri, lyrics, cover)
                }.onFailure {
                    Log.d(TAG, "保存失败（不影响播放）: ${song.displayName}", it)
                    synchronized(lock) { failedAt[key] = SystemClock.elapsedRealtime() }
                }.getOrDefault(null)
                // 只有「音频确实在下载目录里」才释放缓存，失败时保留中转副本以免白下
                val inDirectory = saved != null || isSavedMarker(treeUri, marker(treeUri, fileName))
                if (releaseCache && inDirectory) releaseCacheCopy(app, key)
                synchronized(lock) {
                    if (saved != null) failedAt.remove(key)
                    if (currentKey == key) {
                        currentKey = null
                        _status.value = when {
                            saved != null -> "已保存：$saved"
                            inDirectory -> "已在下载目录"
                            isCacheComplete(app, key) -> "已在下载目录"
                            else -> "保存失败"
                        }
                    }
                }
            }
        }
    }

    /**
     * 释放播放缓存里这首歌的分片（保存完成后的清理）。
     *
     * 缓存与下载目录是两处独立空间：`cacheDir/online_media` 受 128MB 上限约束、系统可回收，
     * 下载目录是用户选的 SAF 目录、永久保留。保存完成后留下的那份缓存既不会被播放命中
     * （下一首已经在播别的键），又会让后面几首更早被 LRU 淘汰，所以这里主动腾空。
     */
    private fun releaseCacheCopy(context: Context, key: String) {
        runCatching {
            OnlineMediaCache.cacheForPrefetch(context)?.removeResource(key)
        }.onFailure { Log.d(TAG, "释放播放缓存分片失败（忽略）", it) }
    }

    /**
     * 整单离线下载使用的独立保存入口：允许补齐缓存、汇报进度，并响应协程取消。
     * 与边播边存共用同一份缓存与 SAF 写入逻辑，但不占用全局 currentKey，也不受
     * 「边播边存」开关限制（整单下载由调用方显式开启并选择目录）。
     */
    suspend fun saveForDownload(
        context: Context,
        song: Song,
        treeUri: String,
        onProgress: ((Float) -> Unit)? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        if (!hasWritePermission(context, treeUri)) return@withContext false
        if (!CachePrefetchPolicy.isRemote(song.uri.scheme)) return@withContext false
        val key = OnlineMediaCache.stableKey(song.uri) ?: return@withContext false
        val app = context.applicationContext
        if (DownloadedIndex.localUriFor(app, song.stableKey) != null) {
            onProgress?.invoke(1f)
            return@withContext true
        }
        val job = currentCoroutineContext()[Job]
        val cancelled = { job?.isActive == false }
        try {
            // 播放缓存已经完整时只做磁盘复制，避免重复下载。
            if (isCacheComplete(app, key)) {
                onProgress?.invoke(1f)
                val cover = runCatchingCancellable {
                    com.luckylearning.windtone.data.CoverRepository.loadRaw(
                        app,
                        song,
                        allowOnlineFetch = !com.luckylearning.windtone.ui.theme.PerformanceMode.flagsNow.coverOff,
                    )
                }.getOrNull()
                val lyrics = runCatchingCancellable { fetchLyricsForSave(app, song) }.getOrNull()
                copyToDirectory(app, song, key, treeUri, lyrics, cover)
                return@withContext DownloadedIndex.localUriFor(app, song.stableKey) != null
            }
            // 整单下载是用户显式发起的任务：直接流式下载到临时文件再写入 SAF。
            // 不再走 ProgressiveDownloader + 播放缓存：预取限速 320KB/s 会让大文件看起来卡死，
            // 缓存上限 / 锁竞争也会让下载停在原地；直连同时能及时响应取消与进度。
            downloadDirectToDirectory(app, song, treeUri, onProgress, cancelled)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "整单下载保存失败: ${song.displayName}", e)
            false
        }
    }

    /**
     * 直接把音频流写入 SAF 下载目录（先写 cacheDir 临时文件，再内嵌标签后复制到目标文档）。
     * 进度按已下载字节 / Content-Length 汇报；取消通过关闭数据源与协程检查尽快生效。
     */
    private suspend fun downloadDirectToDirectory(
        context: Context,
        song: Song,
        treeUri: String,
        onProgress: ((Float) -> Unit)?,
        cancelled: () -> Boolean,
    ): Boolean {
        if (!hasWritePermission(context, treeUri)) return false
        val resolver = context.contentResolver
        val name = outputFileName(song)
        val tree = Uri.parse(treeUri)
        val marker = marker(treeUri, name)
        val meta = metaOf(song)
        context.cacheDir.mkdirs()
        val raw = File.createTempFile("wt_save_", ".tmp", context.cacheDir)
        val tagged = File.createTempFile("wt_save_", ".tmp", context.cacheDir)
        var docUri: Uri? = null
        var createdNew = false
        var ok = false
        val source = CachePrefetcher.httpFactory(song).createDataSource()
        val job = currentCoroutineContext()[Job]
        val closeOnCancel = job?.invokeOnCompletion { cause ->
            if (cause is CancellationException) runCatching { source.close() }
        }
        try {
            if (cancelled()) throw CancellationException("下载已取消")
            val uri = song.uri.buildUpon().fragment(null).build()
            val contentLength = try {
                source.open(DataSpec(uri))
            } catch (e: Exception) {
                if (cancelled()) throw CancellationException("下载已取消")
                throw e
            }
            var bytes = 0L
            raw.outputStream().buffered(BUFFER_SIZE).use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    if (cancelled()) throw CancellationException("下载已取消")
                    val n = try {
                        source.read(buffer, 0, buffer.size)
                    } catch (e: Exception) {
                        if (cancelled()) throw CancellationException("下载已取消")
                        throw e
                    }
                    if (n < 0) break
                    if (n == 0) continue
                    out.write(buffer, 0, n)
                    bytes += n
                    if (contentLength > 0L) {
                        onProgress?.invoke((bytes.toFloat() / contentLength).coerceIn(0f, 1f))
                    }
                }
            }
            if (bytes <= 0L) throw IOException("下载内容为空")
            if (contentLength > 0L && bytes < contentLength) {
                throw IOException("下载不完整：$bytes/$contentLength")
            }
            if (cancelled()) throw CancellationException("下载已取消")
            val cover = runCatchingCancellable {
                com.luckylearning.windtone.data.CoverRepository.loadRaw(
                    context,
                    song,
                    allowOnlineFetch = !com.luckylearning.windtone.ui.theme.PerformanceMode.flagsNow.coverOff,
                )
            }.getOrNull()
            val hasTags = AudioTags.writeFile(raw, tagged, meta, cover)
            val payload = if (hasTags) tagged else raw

            val parentDocId = docIdOf(treeUri) ?: return false
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentDocId)
            val existing = existingNames(resolver, tree)
            val existingId = if (name in existing) findDocId(resolver, children, name) else null
            if (existingId != null) {
                docUri = DocumentsContract.buildDocumentUriUsingTree(tree, existingId)
            } else {
                docUri = runCatching {
                    DocumentsContract.createDocument(
                        resolver,
                        DocumentsContract.buildDocumentUriUsingTree(tree, parentDocId),
                        mimeTypeOf(name, song.mimeType),
                        name,
                    )
                }.getOrNull() ?: runCatching {
                    val values = ContentValues().apply {
                        put(DocumentsContract.Document.COLUMN_DISPLAY_NAME, name)
                        put(DocumentsContract.Document.COLUMN_MIME_TYPE, mimeTypeOf(name, song.mimeType))
                    }
                    resolver.insert(children, values)
                }.getOrNull()
                createdNew = docUri != null
            }
            val target = docUri ?: return false
            val out = resolver.openOutputStream(target, "w") ?: return false
            out.use { sink ->
                payload.inputStream().buffered(BUFFER_SIZE).use { it.copyTo(sink, BUFFER_SIZE) }
            }
            if (cancelled()) throw CancellationException("下载已取消")
            ok = true
            // 歌词单独落成同目录同名 `.lrc`（不再内嵌进音频标签）
            val lyrics = runCatchingCancellable { fetchLyricsForSave(context, song) }.getOrNull()
            val lrcWritten = writeLyricsSidecar(resolver, tree, parentDocId, name, lyrics)
            removeLegacySidecars(resolver, tree, children, existing, name)
            recordSavedMarker(treeUri, marker, hasLyrics = lrcWritten)
            val savedUri = DocumentsContract.buildDocumentUriUsingTree(
                tree, DocumentsContract.getDocumentId(target),
            )
            DownloadedIndex.put(context, song.stableKey, treeUri, savedUri.toString(), name)
            cover?.takeIf { it.isNotEmpty() }?.let { coverBytes ->
                runCatching {
                    com.luckylearning.windtone.data.CoverRepository.rememberRaw(
                        song.copy(uri = savedUri), coverBytes,
                    )
                }
            }
            DownloadedSongs.invalidate()
            DownloadsBus.notifyChanged()
            return true
        } finally {
            runCatching { closeOnCancel?.dispose() }
            runCatching { source.close() }
            raw.delete()
            tagged.delete()
            if (!ok && createdNew) {
                docUri?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
            }
        }
    }

    /** 设置关闭 / 服务退出时停止后台补齐，避免用户关掉功能后还在下载。 */
    fun cancelAll() {
        synchronized(lock) { cancelLocked() }
        _status.value = "空闲"
    }

    /**
     * 歌词晚到时的补写入口（真机反馈：先落盘音频、之后才手动搜到歌词，下载目录里没有歌词）。
     *
     * 与 [enqueue] 的分工：这里不要求播放缓存完整 —— 歌词可能是换歌之后甚至重开应用后
     * 才拿到的，那时缓存里早没有这首的字节了。下载目录的歌词是单独的 `.lrc` 文件：
     * 只在同目录写/覆盖与音频同名的 `.lrc`（UTF-8），不动音频本身。
     * 目录里没有音频文件就直接放弃，交给正常保存链。
     */
    fun updateLyricsIfSaved(context: Context, song: Song, treeUri: String, lyrics: Lyrics?) {
        val parsed = lyrics?.takeIf { !it.isEmpty } ?: return
        if (!enabled(context, treeUri)) return
        if (!CachePrefetchPolicy.isRemote(song.uri.scheme)) return
        val name = outputFileName(song)
        val marker = marker(treeUri, name)
        synchronized(lock) {
            syncTreeCacheLocked(treeUri)
            // 这首正在正常保存链里：那一路会带着歌词一起落盘，别在这里并发抢写同一个 `.lrc`。
            val busyKey = OnlineMediaCache.stableKey(song.uri)
            if (job?.isActive == true && busyKey != null && currentKey == busyKey) return
        }
        val app = context.applicationContext
        scope.launch {
            runCatchingCancellable {
                val resolver = app.contentResolver
                val tree = Uri.parse(treeUri)
                val parentDocId = docIdOf(treeUri) ?: return@runCatchingCancellable
                val existing = existingNames(resolver, tree)
                if (name !in existing) return@runCatchingCancellable
                if (writeLyricsSidecar(resolver, tree, parentDocId, name, parsed)) {
                    recordSavedMarker(treeUri, marker, hasLyrics = true)
                    DownloadedSongs.invalidate()
                    DownloadsBus.notifyChanged()
                    Log.d(TAG, "已写入歌词文件：${name.substringBeforeLast('.')}.lrc")
                }
            }.onFailure { Log.d(TAG, "补写歌词失败（忽略）: ${song.displayName}", it) }
        }
    }

    private fun cancelLocked() {
        job?.cancel()
        job = null
        // 协程取消打断不了阻塞中的网络 read，必须显式 stop 下载器
        downloader?.let { runCatching { it.cancel() } }
        downloader = null
        currentKey = null
    }

    @Volatile
    private var currentKey: String? = null

    /** 失败冷却：目录权限/Provider 不对时，别让 3 秒一次的 ticker 反复刷同一条错误 */
    private val failedAt = HashMap<String, Long>()

    /** 已确认存在的「目录|文件名」：避免同一首循环播放时每 3 秒查一次 SAF 子项（受 [lock] 保护） */
    private var savedNamesTree: String? = null
    private val savedNames = HashSet<String>()

    /**
     * 已写过歌词旁车的「目录|音频文件名」（受 [lock] 保护）。
     *
     * 单独记一份的理由：先落盘音频、之后用户才手动搜到歌词时，音频文件已经在目录里，
     * 旧实现靠 [savedNames] 直接短路返回，永远补不上歌词。现在只有「音频已存 + 歌词旁车已写」
     * 两件都成立才短路，缺歌词就再走一次补写。
     */
    private val lyricsWritten = HashSet<String>()

    private fun syncTreeCacheLocked(treeUri: String) {
        if (savedNamesTree != null && savedNamesTree != treeUri) {
            savedNames.clear()
            lyricsWritten.clear()
        }
        savedNamesTree = treeUri
    }

    private fun isSavedMarker(treeUri: String, marker: String): Boolean = synchronized(lock) {
        syncTreeCacheLocked(treeUri)
        marker in savedNames
    }

    private fun shouldShortCircuitSave(treeUri: String, marker: String, hasLyrics: Boolean): Boolean =
        synchronized(lock) {
            syncTreeCacheLocked(treeUri)
            marker in savedNames && (!hasLyrics || marker in lyricsWritten)
        }

    private fun recordSavedMarker(treeUri: String, marker: String, hasLyrics: Boolean) {
        synchronized(lock) {
            syncTreeCacheLocked(treeUri)
            savedNames += marker
            if (hasLyrics) lyricsWritten += marker
        }
    }

    private fun marker(treeUri: String, name: String): String = "$treeUri|$name"

    /**
     * 把剩余分片补进同一个 SimpleCache。限速复用预取的令牌桶，且用独立的下载器实例：
     * `CachePrefetcher.cancel()` 是给「后面两首」用的，不能顺手停掉这首的保存任务。
     */
    private fun ensureFullyCached(
        context: Context,
        song: Song,
        key: String,
        onProgress: ((Float) -> Unit)? = null,
        cancelled: () -> Boolean = { false },
        trackGlobal: Boolean = true,
    ) {
        val cache = OnlineMediaCache.cacheForPrefetch(context) ?: return
        val uri = song.uri.buildUpon().fragment(null).build()
        val factory = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(
                ThrottledSourceFactory(CachePrefetcher.httpFactory(song), CachePrefetchPolicy.BYTES_PER_SECOND),
            )
            .setCacheKeyFactory(object : CacheKeyFactory {
                override fun buildCacheKey(dataSpec: DataSpec): String = key
            })
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val downloader = ProgressiveDownloader(MediaItem.fromUri(uri), factory)
        if (trackGlobal) this.downloader = downloader
        try {
            downloader.download(Downloader.ProgressListener { contentLength, bytesDownloaded, percent ->
                if (cancelled()) {
                    runCatching { downloader.cancel() }
                }
                if (contentLength > 0L) {
                    onProgress?.invoke((bytesDownloaded.toFloat() / contentLength).coerceIn(0f, 1f))
                } else {
                    onProgress?.invoke((percent / 100f).coerceIn(0f, 1f))
                }
            })
        } finally {
            if (trackGlobal && this.downloader === downloader) this.downloader = null
        }
        if (cancelled()) throw CancellationException("下载已取消")
        check(isCacheComplete(context, key)) { "缓存未补齐完整" }
    }

    /**
     * 从已完整的缓存分片顺序读出整首，写入 SAF 目录。
     *
     * SimpleCache 的分片文件名含起始位置，`span.file` 里的数据从 [CacheSpan.position] 开始；
     * 多个分片必须按位置拼接，直接拿某一个文件当整首会前功尽弃。
     */
    private fun copyToDirectory(
        context: Context,
        song: Song,
        key: String,
        treeUri: String,
        lyrics: Lyrics?,
        cover: ByteArray?,
    ): String? {
        val resolver = context.contentResolver
        if (!hasWritePermission(context, treeUri)) return null
        val name = outputFileName(song)
        val tree = Uri.parse(treeUri)
        val marker = marker(treeUri, name)
        val hasLyrics = lyrics != null && !lyrics.isEmpty
        val meta = metaOf(song)
        // 内存里已确认写过、且歌词也一样 → 直接短路（循环播放时不必每 3 秒查一次 SAF）。
        // 歌词晚到时 hasLyrics 为真但 marker 不在 lyricsWritten 里，会继续往下走补写。
        if (shouldShortCircuitSave(treeUri, marker, hasLyrics)) return null
        val existing = existingNames(resolver, tree)

        val parentDocId = docIdOf(treeUri) ?: return null
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentDocId)
        // createDocument 要的是「父文档 URI」，不能直接丢 tree URI 进去
        // （externalstorage 会报 IllegalArgumentException: Invalid URI）。
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(tree, parentDocId)

        // 音频已经在目录里：只做幂等补写（老文件缺标签 / 歌词晚到），不重复下载。
        // 元信息与封面内嵌在音频本身，歌词是同目录同名的 `.lrc` 旁车。
        if (name in existing) {
            val docId = findDocId(resolver, children, name)
            if (docId != null) {
                val audioUri = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
                retrofitEmbeddedTags(context, resolver, audioUri, name, meta, cover)
                DownloadedIndex.put(context, song.stableKey, treeUri, audioUri.toString(), name)
            }
            val lrcWritten = writeLyricsSidecar(resolver, tree, parentDocId, name, lyrics)
            removeLegacySidecars(resolver, tree, children, existing, name)
            recordSavedMarker(treeUri, marker, lrcWritten)
            return null
        }

        // 缓存不可用要在创建目标文档之前就返回：否则会在下载目录里留下一个 0 字节的同名文件，
        // 下一次保存看到「文件已存在」就把它当已下载，此后一直补标签 / 记索引，用户拿到空文件
        val cache = OnlineMediaCache.cacheForPrefetch(context) ?: return null
        val mime = mimeTypeOf(name, song.mimeType)
        // 临时文件承载「拼接 → 打标签」两步：全程流式，内存占用与文件大小无关。
        // 旧实现把整首读进 ByteArray，超过 maxMemory/8 就整段跳过标签 —— 无损文件
        // （20~50MB）因此全部落成「未知歌手 + 没有封面」，这是 v1.3.38 修的核心 bug。
        context.cacheDir.mkdirs()
        val raw = File.createTempFile("wt_save_", ".tmp", context.cacheDir)
        val tagged = File.createTempFile("wt_save_", ".tmp", context.cacheDir)
        var docUri: Uri? = null
        var ok = false
        try {
            docUri = runCatching {
                DocumentsContract.createDocument(resolver, parentUri, mime, name)
            }.getOrNull() ?: runCatching {
                // 少数 Provider 不支持 createDocument，但接受往 children 里 insert
                val values = ContentValues().apply {
                    put(DocumentsContract.Document.COLUMN_DISPLAY_NAME, name)
                    put(DocumentsContract.Document.COLUMN_MIME_TYPE, mime)
                }
                resolver.insert(children, values)
            }.getOrNull() ?: return null
            val bytes = raw.outputStream().buffered(BUFFER_SIZE).use { out ->
                copyCachedSpans(cache, key, out)
            }
            if (bytes <= 0L) throw IOException("缓存为空")
            val hasTags = AudioTags.writeFile(raw, tagged, meta, cover)
            val payload = if (hasTags) tagged else raw
            val out = resolver.openOutputStream(docUri, "w") ?: return null
            out.use { sink ->
                payload.inputStream().buffered(BUFFER_SIZE).use { it.copyTo(sink, BUFFER_SIZE) }
            }
            ok = true
            val lrcWritten = writeLyricsSidecar(resolver, tree, parentDocId, name, lyrics)
            removeLegacySidecars(resolver, tree, children, existing, name)
            recordSavedMarker(treeUri, marker, lrcWritten)
            // 刚落盘的歌立刻把封面放进内存缓存：下载完点开就能看到封面，
            // 不必等列表重扫 + 再从文件解析。stableKey 与下载列表一致（都是文档 uri）。
            val savedUri = DocumentsContract.buildDocumentUriUsingTree(
                tree, DocumentsContract.getDocumentId(docUri),
            )
            DownloadedIndex.put(context, song.stableKey, treeUri, savedUri.toString(), name)
            cover?.takeIf { it.isNotEmpty() }?.let { coverBytes ->
                runCatching {
                    com.luckylearning.windtone.data.CoverRepository.rememberRaw(
                        song.copy(uri = savedUri), coverBytes,
                    )
                }
            }
            DownloadedSongs.invalidate()
            DownloadsBus.notifyChanged()
            return name
        } finally {
            raw.delete()
            tagged.delete()
            if (!ok) docUri?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
        }
    }

    /** 落盘标签的内容：歌曲字段为主，来源平台进 comment（歌词单独写 `.lrc`，不进标签）。 */
    private fun metaOf(song: Song): AudioTags.Meta = AudioTags.Meta(
        title = song.title.takeIf { it.isNotBlank() },
        artist = song.artist?.takeIf { it.isNotBlank() },
        album = song.album?.takeIf { it.isNotBlank() },
        albumArtist = song.albumArtist?.takeIf { it.isNotBlank() },
        year = song.year?.takeIf { it > 0 },
        genre = song.genre?.takeIf { it.isNotBlank() },
        trackNo = song.trackNo.takeIf { it > 0 },
        discNumber = song.discNumber?.takeIf { it > 0 },
        durationMs = song.durationMs.takeIf { it > 0 },
        comment = sourceComment(song),
        lyrics = null,
    )

    /**
     * 下载时取歌词：手动选定（[com.luckylearning.windtone.data.LyricsOverrideStore]）优先，
     * 在线曲走 [com.luckylearning.windtone.data.online.OnlineLyrics.fetch]，
     * 本地曲按歌名 + 歌手走 [com.luckylearning.windtone.data.online.OnlineLyrics.fetchForLocal]。
     * 取不到返回 null，不影响音频落盘。
     */
    private suspend fun fetchLyricsForSave(context: Context, song: Song): Lyrics? {
        com.luckylearning.windtone.data.LyricsOverrideStore.get(context, song.stableKey)?.let { text ->
            val parsed = com.luckylearning.windtone.data.online.LyricsSearch.parse(text)
            if (!parsed.isEmpty) return parsed
        }
        val lyrics = if (song.isOnline) {
            com.luckylearning.windtone.data.online.OnlineLyrics.fetch(context, song)
        } else {
            com.luckylearning.windtone.data.online.OnlineLyrics.fetchForLocal(context, song)
        }
        return lyrics?.takeIf { !it.isEmpty }
    }

    /**
     * 把歌词写成与音频同目录同名的 `.lrc` 文件（UTF-8）。
     *
     * MIME 用 `application/octet-stream` 而非 `text/plain`：ExternalStorageProvider 会按
     * MIME 自动补后缀，`text/plain` + `歌名.lrc` 会变成 `歌名.lrc.txt`，列表就认不出。
     * 已存在同名 `.lrc` 时直接覆盖（重新匹配歌词后保持最新）。
     *
     * @return 歌词旁车是否写入成功（没有歌词时返回 false）。
     */
    private fun writeLyricsSidecar(
        resolver: android.content.ContentResolver,
        tree: Uri,
        parentDocId: String,
        audioName: String,
        lyrics: Lyrics?,
    ): Boolean {
        val lrc = lyrics?.takeIf { !it.isEmpty }?.let { lyricsToLrc(it) }
        if (lrc.isNullOrBlank()) return false
        val base = audioName.substringBeforeLast('.')
        val sidecarName = "$base.lrc"
        return runCatching {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentDocId)
            val existingId = findDocId(resolver, children, sidecarName)
            val createdNew = existingId == null
            val docUri = if (existingId != null) {
                DocumentsContract.buildDocumentUriUsingTree(tree, existingId)
            } else {
                runCatching {
                    DocumentsContract.createDocument(
                        resolver,
                        DocumentsContract.buildDocumentUriUsingTree(tree, parentDocId),
                        SIDECAR_MIME,
                        sidecarName,
                    )
                }.getOrNull() ?: resolver.insert(
                    children,
                    ContentValues().apply {
                        put(DocumentsContract.Document.COLUMN_DISPLAY_NAME, sidecarName)
                        put(DocumentsContract.Document.COLUMN_MIME_TYPE, SIDECAR_MIME)
                    },
                )
            } ?: return false
            val bytes = lrc.toByteArray(Charsets.UTF_8)
            val wrote = runCatching {
                resolver.openOutputStream(docUri, "w")?.use { it.write(bytes) } != null
            }.getOrDefault(false)
            // 新建的空 .lrc 不能留在目录里：后续「认领已有歌词」会把它当成有效歌词文件
            if (!wrote && createdNew) {
                runCatching { DocumentsContract.deleteDocument(resolver, docUri) }
            }
            wrote
        }.onFailure { Log.d(TAG, "歌词文件写入失败：$sidecarName", it) }.getOrDefault(false)
    }

    /**
     * 幂等补写：给已落盘的文件补标签 / 封面（歌词走 `.lrc` 旁车，不进音频）。
     *
     * 只有「缺字段」才重写（整文件一次 IO 很贵）：
     *  - 读不到标签、标题为空、歌手为空 → 重写
     *  - 调用方给了封面但文件里没有 → 重写
     *
     * 重写走临时文件 + [AudioTags.writeFile]，全程流式，不受文件大小限制。
     * 封面缺省时从文件自身取，避免重写把已有封面抹掉。
     *
     * @return true 表示确实重写过（调用方据此更新去重标记）
     */
    private fun retrofitEmbeddedTags(
        context: Context,
        resolver: android.content.ContentResolver,
        uri: Uri,
        name: String,
        meta: AudioTags.Meta,
        cover: ByteArray?,
    ): Boolean {
        val ext = com.luckylearning.windtone.data.AudioFormats.extensionOf(name)
        val mime = mimeTypeOf(name, null)
        val info = runCatching {
            com.luckylearning.windtone.data.EmbeddedAudioInfo.read(context, uri, ext, mime, true)
        }.getOrNull()
        val effectiveCover = cover?.takeIf { it.isNotEmpty() } ?: info?.picture
        val need = info == null ||
            info.title.isNullOrBlank() ||
            info.artist.isNullOrBlank() ||
            (effectiveCover != null && info.picture == null)
        if (!need) return false
        return rewriteTags(context, resolver, uri, meta, effectiveCover)
    }

    /** 用临时文件承载「整首搬运 → 标签重写 → 写回 SAF」，内存占用与文件大小无关。 */
    private fun rewriteTags(
        context: Context,
        resolver: android.content.ContentResolver,
        uri: Uri,
        meta: AudioTags.Meta,
        cover: ByteArray?,
    ): Boolean {
        context.cacheDir.mkdirs()
        val raw = File.createTempFile("wt_save_", ".tmp", context.cacheDir)
        val tagged = File.createTempFile("wt_save_", ".tmp", context.cacheDir)
        return try {
            val copied = runCatching {
                resolver.openInputStream(uri)?.use { input ->
                    raw.outputStream().buffered(BUFFER_SIZE).use { input.copyTo(it, BUFFER_SIZE) }
                } != null
            }.getOrDefault(false)
            if (!copied || raw.length() <= 0L) return false
            if (!AudioTags.writeFile(raw, tagged, meta, cover)) return false
            runCatching {
                resolver.openOutputStream(uri, "w")?.use { out ->
                    tagged.inputStream().buffered(BUFFER_SIZE).use { it.copyTo(out, BUFFER_SIZE) }
                } != null
            }.getOrDefault(false)
        } finally {
            raw.delete()
            tagged.delete()
        }
    }

    /**
     * 清掉历史旁车，让下载目录只保留音频 + 同名 `.lrc` 歌词。
     *
     * 覆盖：老版本 `.wtmeta.json` / `.cover`，以及 `text/plain` 时期被系统补成
     * `歌名.lrc.txt` 的歌词文件（现在歌词旁车固定为 `application/octet-stream` 的
     * `歌名.lrc`，不再清理）。只删与音频同名的文件，用户自己放进目录的其它歌词不会被碰。
     */
    private fun removeLegacySidecars(
        resolver: android.content.ContentResolver,
        tree: Uri,
        children: Uri,
        existing: Set<String>,
        audioName: String,
    ) {
        val base = audioName.substringBeforeLast('.')
        val legacy = listOf(
            "$base.wtmeta.json", "$base.cover", "$base.wtmeta.json.txt", "$base.cover.txt",
            "$base.lrc.txt",
        )
        for (name in legacy) {
            if (name !in existing) continue
            val docId = findDocId(resolver, children, name) ?: continue
            runCatching {
                DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, docId))
            }
        }
    }

    /** 从目录子项里找某个显示名对应的 docId（清理旁车用）。 */
    private fun findDocId(resolver: android.content.ContentResolver, children: Uri, name: String): String? {
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        )
        resolver.query(children, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            if (idIdx >= 0 && nameIdx >= 0) {
                while (cursor.moveToNext()) {
                    if (cursor.getString(nameIdx) == name) return cursor.getString(idIdx)
                }
            }
        }
        return null
    }

    private fun existingNames(resolver: android.content.ContentResolver, tree: Uri): Set<String> {
        val docId = docIdOf(tree.toString()) ?: return emptySet()
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val projection = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        val names = HashSet<String>()
        resolver.query(children, projection, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            if (idx >= 0) {
                while (cursor.moveToNext() && names.size < 2_000) {
                    cursor.getString(idx)?.let { names += it }
                }
            }
        }
        return names
    }

    private fun copyCachedSpans(
        cache: Cache,
        key: String,
        out: OutputStream,
    ): Long {
        val total = runCatching {
            ContentMetadata.getContentLength(cache.getContentMetadata(key))
        }.getOrDefault(-1L)
        val spans = cache.getCachedSpans(key)
            .filter { it.isCached && !it.isHoleSpan }
        return copySpansTo(spans, total, out)
    }

    /**
     * 按 position 顺序拼接分片；[total] > 0 时顺便校验总长。
     *
     * 抽成 internal 纯函数是为了钉住一个真实踩过的坑：`span.file` 里装的就是从
     * `span.position` 开始的那一段，文件自身从 0 开始；早期实现按 position 去 skip，
     * 结果每个非首分片都被判成「文件不完整」，保存永远失败。
     */
    internal fun copySpansTo(
        spans: Collection<CacheSpan>,
        total: Long,
        out: OutputStream,
    ): Long {
        var expected = 0L
        var copied = 0L
        val buffer = ByteArray(64 * 1024)
        for (span in spans.sortedBy { it.position }) {
            if (span.position != expected) throw IOException("缓存分片不连续：${span.position} != $expected")
            val file = span.file ?: throw IOException("缓存分片文件不存在")
            val available = file.length()
            if (available <= 0L) {
                throw IOException(
                    "缓存分片文件不完整：pos=${span.position} spanLen=${span.length} " +
                        "fileLen=$available open=${span.isOpenEnded} total=$total name=${file.name}",
                )
            }
            val take = if (span.isOpenEnded) available else minOf(span.length, available)
            if (take <= 0L) continue
            FileInputStream(file).use { input ->
                var left = take
                while (left > 0L) {
                    val n = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                    if (n < 0) throw IOException("缓存分片提前结束")
                    out.write(buffer, 0, n)
                    left -= n
                    copied += n
                }
            }
            expected += take
        }
        if (total > 0L && expected < total) throw IOException("缓存未完整：$expected/$total")
        return copied
    }

    // ------------------------------------------------------------ 纯函数（单测覆盖）

    /**
     * 写入音频 `comment` 标签的来源备注：`来源：酷狗音乐`。
     *
     * 只针对在线音源曲（`lx:<源>:<id>`）；本地 / 云盘文件不写，避免污染用户自有标签。
     * 平台名映射与 [com.luckylearning.windtone.data.online.OnlineCatalog] 一致，取不到
     * 就退回源 id 本身 —— 关键是让拿到文件的人知道这首是从哪来的。
     */
    internal fun sourceComment(song: Song): String? {
        val key = com.luckylearning.windtone.data.online.OnlineKeys.parse(song.stableKey) ?: return null
        val label = when (key.sourceId) {
            "kw" -> "酷我音乐"
            "kg" -> "酷狗音乐"
            "tx" -> "QQ音乐"
            "mg" -> "咪咕音乐"
            "wy" -> "网易云音乐"
            else -> key.sourceId
        }
        return "来源：$label"
    }

    /**
     * 把当前歌词写成标准 LRC；无时间轴就写纯文本，交给读取端按纯文本解析。
     */
    internal fun lyricsToLrc(lyrics: Lyrics): String {
        val sb = StringBuilder()
        lyrics.title?.takeIf { it.isNotBlank() }?.let { sb.append("[ti:").append(it).append("]\n") }
        lyrics.artist?.takeIf { it.isNotBlank() }?.let { sb.append("[ar:").append(it).append("]\n") }
        lyrics.album?.takeIf { it.isNotBlank() }?.let { sb.append("[al:").append(it).append("]\n") }
        for (line in lyrics.lines) {
            if (lyrics.synced) sb.append(lrcTime(line.timeMs))
            sb.append(line.text).append('\n')
        }
        return sb.toString()
    }

    private fun lrcTime(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val minutes = safe / 60_000
        val seconds = (safe % 60_000) / 1000
        val hundredths = (safe % 1000) / 10
        // 必须固定 Locale.US：阿拉伯语 / 波斯语等默认语言下 String.format 会把 %02d 输出成
        // 本地数字（٠١٢…），写进 .lrc 后任何 LRC 解析器都认不出时间轴
        return String.format(Locale.US, "[%02d:%02d.%02d]", minutes, seconds, hundredths)
    }

    /** 去掉文件系统与 SAF 都不友好的字符；保留中文，尽量贴近歌名。 */
    internal fun sanitizeFileName(raw: String, maxLength: Int = 80): String {
        val cleaned = raw.replace(UNSAFE_FILE_CHARS, "_")
            .trim()
            .trim('.')
        if (cleaned.isBlank() || cleaned.all { it == '_' || it.isWhitespace() }) return "song"
        return cleaned.take(maxLength)
    }

    /** 文件名后缀：优先原文件名，其次 URL 路径，再退到 mimeType，最后 mp3。 */
    internal fun extensionOf(song: Song): String {
        val fromName = song.displayName.substringAfterLast('.', "")
        if (fromName.length in 2..5 && fromName.all { it.isLetterOrDigit() }) return fromName.lowercase()
        val path = song.uri.buildUpon().fragment(null).build().path.orEmpty()
        val fromPath = path.substringAfterLast('.', "")
        if (fromPath.length in 2..5 && fromPath.all { it.isLetterOrDigit() }) return fromPath.lowercase()
        return when (song.mimeType?.lowercase()) {
            "audio/flac" -> "flac"
            "audio/mp4", "audio/x-m4a" -> "m4a"
            "audio/ogg" -> "ogg"
            "audio/wav", "audio/x-wav" -> "wav"
            "audio/aac" -> "aac"
            "audio/x-ms-wma" -> "wma"
            else -> "mp3"
        }
    }

    /**
     * 稳定文件名 = 歌名 + 后缀。
     *
     * v1.3.38 起**不再追加身份短哈希**（真机反馈：`歌名-4e5a647a.flac` 在文件管理器里
     * 太难看）。同一目录重名由 SAF 自行处理（通常变成 `歌名 (1).flac`）；
     * 「是否已保存」的判断改为看标签是否齐全，而不是靠文件名里的哈希。
     */
    internal fun outputFileName(song: Song): String {
        val base = song.displayName.ifBlank { song.title }
            .substringBeforeLast('.')
            .let { sanitizeFileName(it) }
        return "$base.${extensionOf(song)}"
    }

    internal fun mimeTypeOf(fileName: String, fallback: String?): String =
        when (fileName.substringAfterLast('.', "").lowercase()) {
            "flac" -> "audio/flac"
            "m4a", "mp4" -> "audio/mp4"
            "ogg", "oga" -> "audio/ogg"
            "wav" -> "audio/wav"
            "aac" -> "audio/aac"
            "wma" -> "audio/x-ms-wma"
            "mp3" -> "audio/mpeg"
            else -> fallback?.takeIf { it.startsWith("audio/") } ?: "audio/mpeg"
        }
}
