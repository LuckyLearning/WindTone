package com.luckylearning.windtone.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 「边播边存」列表的数据源：扫描用户选定的下载目录（SAF 树），把音频文件直接变成
 * 可播放的 [Song]。
 *
 * 关键取舍：
 *  - **不写曲库**。保存本身不改用户曲库，也不触发扫描；这个列表是一个虚拟列表，
 *    文件在目录里怎么变，它下次刷新就跟着变。
 *  - **只读 SAF**。用 DocumentsProvider 查询，不依赖 MANAGE_EXTERNAL_STORAGE；
 *    拷贝到手机 / 车机后只要目录授权还在就能播。
 *  - 文件名里的身份哈希（`歌名-4e5a647a.mp3`）只用于「同一首不重复落盘」，
 *    展示时剥掉，列表里仍是干净歌名。
 */
object DownloadedSongs {

    private const val TAG = "DownloadedSongs"
    private const val MAX_SONGS = 500
    private const val CACHE_MS = 2_000L

    /** 边播边存追加的身份短哈希后缀；只编译一次（displayTitle 对每个文件都会调） */
    private val HASH_SUFFIX = Regex("-[0-9a-fA-F]{8}$")
    // 歌词旁车是下载目录里唯一的附加文件；.lrc.txt 兼容老版本被 SAF 补后缀的文件。
    private val LRC_EXTENSIONS = listOf(".lrc", ".lrc.txt", ".krc", ".yrc", ".txt")

    private val audioExtensions = setOf(
        "mp3", "flac", "m4a", "aac", "ogg", "oga", "opus", "wav", "wma",
        "ape", "dsf", "dff", "tak", "tta", "alac", "aiff", "aif", "mka",
    )

    /** 单飞锁：并发调用排同一把锁，只扫一次。 */
    private val scanMutex = Mutex()

    @Volatile private var cachedTree: String? = null
    @Volatile private var cachedAt = 0L
    @Volatile private var cached: List<Song> = emptyList()

    /** 代际：invalidate 递增。扫描前记下，写回时变了就丢弃 —— 期间目录刚被改过。 */
    @Volatile private var generation = 0L

    /** 清掉短缓存（保存完成 / 用户在设置里换了目录时调用） */
    fun invalidate() {
        synchronized(this) {
            cachedTree = null
            cachedAt = 0L
            cached = emptyList()
            generation++
        }
    }

    /**
     * 读下载目录。三个稳定性约束（治「数量在 0 和 xx 首之间来回跳」）：
     *  - **单飞**：并发调用排同一把锁只扫一次。车机 SAF + 逐文件读内嵌标签很贵，
     *    多个协程同时扫既慢，又会让旧结果覆盖新结果。
     *  - **失败不覆盖**：扫描异常时沿用同目录的上一次结果，绝不把「读失败」写成
     *    「目录是空的」—— 那正是列表空白、数量跳 0 的根因。
     *  - **代际保护**：扫描期间若被 invalidate（刚存完一首），旧结果不写回缓存。
     */
    suspend fun load(context: Context, treeUri: String): List<Song> = withContext(Dispatchers.IO) {
        if (treeUri.isBlank()) return@withContext emptyList()
        scanMutex.withLock {
            val now = System.currentTimeMillis()
            if (cachedTree == treeUri && now - cachedAt < CACHE_MS) return@withLock cached
            val gen = generation
            val scanned = runCatching { scan(context, Uri.parse(treeUri)) }
                .onFailure { Log.d(TAG, "扫描下载目录失败（沿用上一次结果）", it) }
                .getOrNull()
            val outcome = ScanPolicy.resolve(
                tree = treeUri,
                cachedTree = cachedTree,
                cached = cached,
                scanned = scanned,
                generationChanged = generation != gen,
            )
            if (outcome.cacheable) {
                cachedTree = treeUri
                cachedAt = System.currentTimeMillis()
                cached = outcome.songs
            }
            outcome.songs
        }
    }

    /**
     * 扫描结果与缓存的合成规则（抽成纯函数便于单测）。
     *
     * [scanned] 为 null 表示**扫描失败**：同目录就沿用上一次结果，且不写缓存；
     * 成功时若期间目录被 invalidate 过（[generationChanged]），结果照常返回但不写缓存，
     * 免得旧快照盖住刚存进去的新文件。
     */
    internal object ScanPolicy {
        data class Outcome<T>(val songs: List<T>, val cacheable: Boolean)

        fun <T> resolve(
            tree: String,
            cachedTree: String?,
            cached: List<T>,
            scanned: List<T>?,
            generationChanged: Boolean,
        ): Outcome<T> = when {
            scanned == null -> Outcome(if (cachedTree == tree) cached else emptyList(), cacheable = false)
            else -> Outcome(scanned, cacheable = !generationChanged)
        }
    }

    private data class Entry(
        val docId: String,
        val name: String,
        val mime: String,
        val size: Long,
        val modified: Long,
    )

    private data class Meta(
        val title: String? = null,
        val artist: String? = null,
        val album: String? = null,
        val albumArtist: String? = null,
        val durationMs: Long = 0L,
        val year: Int? = null,
        val genre: String? = null,
        val trackNo: Int = 0,
        val discNumber: Int? = null,
    )

    /**
     * 增量解析缓存：按「目录 + 文档 id + 文件名 + 大小 + 修改时间」记住已经读过的标签。
     *
     * 边播边存连播时目录一直在变，而 `invalidate()` 会把结果缓存清掉 —— 没有这一层的话，
     * 每次落盘都要把目录里几百个文件重新过一遍 MMR（缺字段还要读字节），车机上就是
     * 好几秒的卡顿，也把「列表空白 / 数量跳变」的窗口拉得很长。
     */
    private val parsedCache = java.util.concurrent.ConcurrentHashMap<String, Song>()

    private fun scan(context: Context, tree: Uri): List<Song> {
        val resolver = context.contentResolver
        val rootId = docIdOf(tree.toString()) ?: return emptyList()
        val entries = queryChildren(resolver, tree, rootId)
        val byName = entries.associateBy { it.name }
        val out = ArrayList<Song>()
        val seen = HashSet<String>()
        for (entry in entries) {
            if (out.size >= MAX_SONGS) break
            if (entry.mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
            if (!isAudio(entry.name, entry.mime)) continue

            val key = cacheKey(tree, entry)
            seen += key
            out += parsedCache[key] ?: buildSong(context, tree, entry, byName).also { parsedCache[key] = it }
        }
        // 目录里已经删掉的文件顺手清出缓存，避免无限增长。
        parsedCache.keys.retainAll(seen)
        return out.sortedByDescending { it.dateAdded }
    }

    /** 缓存键：只要文件本身没变（大小 / 修改时间一致）就复用上次的解析结果。 */
    private fun cacheKey(tree: Uri, entry: Entry): String =
        "${tree}|${entry.docId}|${entry.name}|${entry.size}|${entry.modified}"

    private fun buildSong(
        context: Context,
        tree: Uri,
        entry: Entry,
        byName: Map<String, Entry>,
    ): Song {
        val base = entry.name.substringBeforeLast('.', entry.name)
        // 元信息与封面已内嵌进音频本身，统一从音频标签读取（写侧见 AudioTags）。
        // 歌词仍是同目录旁车；.lrc.txt 兼容老版本 SAF 自动补的后缀。
        val lrc = LRC_EXTENSIONS.firstNotNullOfOrNull { ext -> byName["$base$ext"] }
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, entry.docId)
        val embedded = readEmbeddedMeta(context, uri, entry.name, entry.mime)
        return Song(
            id = 0L,
            uri = uri,
            title = embedded?.title ?: displayTitle(entry.name),
            artist = embedded?.artist,
            album = embedded?.album,
            albumArtist = embedded?.albumArtist,
            durationMs = embedded?.durationMs?.takeIf { it > 0 } ?: 0L,
            sizeBytes = entry.size,
            mimeType = entry.mime,
            displayName = entry.name,
            folderPath = entry.docId.substringAfter(':', entry.docId).substringBeforeLast('/', ""),
            source = SongSource.FOLDER,
            trackNo = embedded?.trackNo ?: 0,
            lrcUri = lrc?.let { DocumentsContract.buildDocumentUriUsingTree(tree, it.docId) },
            genre = embedded?.genre,
            year = embedded?.year,
            discNumber = embedded?.discNumber,
            dateAdded = entry.modified,
        )
    }

    private fun queryChildren(resolver: ContentResolver, tree: Uri, dirDocId: String): List<Entry> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val out = ArrayList<Entry>()
        // query 返回 null = 查询失败（provider 忙 / 授权失效），与「目录真的是空的」是两件事。
        // 抛出去让 load 沿用上一次结果，否则 UI 会把一次读失败当成「0 首」。
        val cursor = resolver.query(children, projection, null, null, null)
            ?: throw IOException("下载目录查询返回空游标")
        cursor.use { c ->
            val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val timeIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            if (idIdx < 0 || nameIdx < 0 || mimeIdx < 0) return@use
            while (c.moveToNext() && out.size < 2_000) {
                val docId = c.getString(idIdx) ?: continue
                out += Entry(
                    docId = docId,
                    name = c.getString(nameIdx).orEmpty(),
                    mime = c.getString(mimeIdx).orEmpty(),
                    size = if (sizeIdx >= 0) c.getLong(sizeIdx) else 0L,
                    modified = if (timeIdx >= 0) c.getLong(timeIdx) else 0L,
                )
            }
        }
        return out
    }

    /**
     * 元信息从音频内嵌标签读取（写侧见 AudioTags）。
     *
     * MMR 对 SAF 文档 uri 的内嵌标签支持很弱（尤其 FLAC），缺关键字段时退回
     * [EmbeddedAudioInfo] 的字节级解析 —— 与写入侧同一套容器格式，读回的才是
     * 下载时真正写进去的歌名/歌手/专辑（v1.3.15）。
     * 只读文字不取封面，且仅在 MMR 缺字段时才读字节，避免扫描 500 首时反复读全文件。
     */
    private fun readEmbeddedMeta(context: Context, uri: Uri, name: String, mime: String): Meta? = runCatching {
        val mmr = android.media.MediaMetadataRetriever()
        val fromMmr = try {
            mmr.setDataSource(context, uri)
            fun value(key: Int): String? = mmr.extractMetadata(key)?.takeIf { it.isNotBlank() }
            Meta(
                title = value(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE),
                artist = value(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST),
                album = value(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUM),
                albumArtist = value(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                durationMs = value(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L,
                year = value(android.media.MediaMetadataRetriever.METADATA_KEY_YEAR)
                    ?.toIntOrNull()?.takeIf { it > 0 },
                genre = value(android.media.MediaMetadataRetriever.METADATA_KEY_GENRE),
                trackNo = value(android.media.MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
                    ?.substringBefore('/')?.toIntOrNull() ?: 0,
                discNumber = value(android.media.MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER)
                    ?.substringBefore('/')?.toIntOrNull()?.takeIf { it > 0 },
            )
        } finally {
            runCatching { mmr.release() }
        }
        val needFallback = fromMmr.title.isNullOrBlank() ||
            fromMmr.artist.isNullOrBlank() || fromMmr.album.isNullOrBlank()
        val fromBytes = if (needFallback) {
            runCatching {
                EmbeddedAudioInfo.read(
                    context, uri, AudioFormats.extensionOf(name), mime, wantPicture = false,
                )
            }.getOrNull()
        } else null
        Meta(
            title = fromBytes?.title ?: fromMmr.title,
            artist = fromBytes?.artist ?: fromMmr.artist,
            album = fromBytes?.album ?: fromMmr.album,
            albumArtist = fromMmr.albumArtist,
            durationMs = fromMmr.durationMs,
            year = fromMmr.year,
            genre = fromMmr.genre,
            trackNo = fromMmr.trackNo,
            discNumber = fromMmr.discNumber,
        )
    }.getOrNull()

    internal fun isAudio(name: String, mime: String): Boolean {
        if (mime.startsWith("audio/", ignoreCase = true)) return true
        return name.substringAfterLast('.', "").lowercase() in audioExtensions
    }

    /**
     * 展示名：去掉扩展名，再去掉边播边存追加的身份短哈希（`歌名-4e5a647a`）。
     * 用户选中的本地歌词或其他文件没有这种后缀，原样保留。
     */
    internal fun displayTitle(name: String): String {
        val base = name.substringBeforeLast('.', name).trim()
        return base.replace(HASH_SUFFIX, "").trim().ifBlank { base.ifBlank { name } }
    }
}
