package com.luckylearning.windtone.data.online

import android.content.Context
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.online.source.Quality
import com.luckylearning.windtone.data.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 首页「在线发现」的真实内容投影：热门歌单 + 飙升榜 / 热歌榜预览。
 *
 * 只读现有在线数据链路，不新增接口、不造歌单 / 榜单 / 播放量：
 * - 歌单来自 [OnlineSonglists.list]（自带内存与磁盘缓存，失败回落上次缓存）；
 * - 榜单清单优先用 [OnlineCatalog.peekCached] 的内存结果，**不触发网络探测**，
 *   拿不到时回退 [OnlineBoards.GROUPS] 中已核对的内置榜单；
 * - 榜单曲目来自 [OnlineBoards.fetch]。
 *
 * 每一项独立请求、独立超时、独立容错：某一家平台不可用只让那一张卡失败重试，
 * 不影响其余首页内容。并发上限由 [requestGate] 控制（最多 3 个在线请求同时进行），
 * 避免首页启动时对音源接口形成突发压力。
 */
object HomeOnlineDiscovery {

    data class BoardPreview(
        val board: OnlineBoards.Board,
        val tracks: List<OnlineTrack>,
    )

    data class Snapshot(
        val sheets: List<OnlineSonglists.Sheet> = emptyList(),
        val boards: List<BoardPreview> = emptyList(),
    )

    /** 磁盘缓存读出的内容 + 上次成功写入的时间（毫秒），用于判断是否还在新鲜期内。 */
    data class Cached(val snapshot: Snapshot, val savedAtMs: Long)

    /** 网络取数接缝：生产走在线接口，单测可替换以验证失败隔离 / 并发 / 重试。 */
    internal interface Gateway {
        suspend fun loadSheets(source: String = DEFAULT_SHEET_SOURCE): List<OnlineSonglists.Sheet>
        suspend fun loadBoard(board: OnlineBoards.Board): List<OnlineTrack>
    }

    private object RemoteGateway : Gateway {
        override suspend fun loadSheets(source: String): List<OnlineSonglists.Sheet> {
            val sort = if (OnlineSonglists.Sort.HOT in OnlineSonglists.sorts(source)) {
                OnlineSonglists.Sort.HOT
            } else {
                OnlineSonglists.defaultSort(source)
            }
            return OnlineSonglists.list(source, "", 1, sort).items
        }

        override suspend fun loadBoard(board: OnlineBoards.Board): List<OnlineTrack> =
            OnlineBoards.fetch(board, limit = BOARD_TRACK_COUNT).tracks
    }

    @Volatile
    internal var gateway: Gateway = RemoteGateway

    internal fun resetGatewayForTest() {
        gateway = RemoteGateway
    }

    private const val CATALOG_TIMEOUT_MS = 4_000L
    private const val SHEETS_TIMEOUT_MS = 6_000L
    private const val BOARD_TIMEOUT_MS = 6_000L
    private const val SHEET_COUNT = 6
    private const val BOARD_TRACK_COUNT = 3
    private const val DEFAULT_SHEET_SOURCE = "kw"
    private val BOARD_NAMES = listOf("飙升榜", "热歌榜")

    /** 首页最多 3 个在线请求同时进行（1 个歌单 + 2 个榜单），避免对音源瞬时限流。 */
    private val requestGate = Semaphore(3)

    fun boardKey(board: OnlineBoards.Board): String = "${board.source}:${board.id}"

    fun sameBoard(a: OnlineBoards.Board, b: OnlineBoards.Board): Boolean =
        a.source == b.source && a.id == b.id

    /**
     * 只拉热门歌单（按指定平台）。失败 / 超时 / 空结果返回 null，由调用方决定保留旧缓存还是显示重试。
     */
    suspend fun loadSheets(source: String = DEFAULT_SHEET_SOURCE): List<OnlineSonglists.Sheet>? {
        val items = withTimeoutOrNull(SHEETS_TIMEOUT_MS) {
            requestGate.withPermit {
                runCatchingCancellable { gateway.loadSheets(source) }.getOrNull()
            }
        } ?: return null
        return items
            .filter { it.name.isNotBlank() }
            .take(SHEET_COUNT)
            .ifEmpty { null }
    }

    /**
     * 只拉一个榜单的前几首真实曲目。失败 / 超时 / 空结果返回 null。
     */
    suspend fun loadBoard(board: OnlineBoards.Board): BoardPreview? {
        val tracks = withTimeoutOrNull(BOARD_TIMEOUT_MS) {
            requestGate.withPermit {
                runCatchingCancellable { gateway.loadBoard(board) }.getOrNull()
            }
        } ?: return null
        val filtered = tracks
            .filter { it.title.isNotBlank() }
            .take(BOARD_TRACK_COUNT)
        return if (filtered.isEmpty()) null else BoardPreview(board, filtered)
    }

    /**
     * 一次性拉全部（保留给非首页调用 / 兼容）。首页实际走 [loadSheets] + [loadBoard]
     * 分模块加载，单个模块完成即可先上屏。
     *
     * 不再等待 [OnlineCatalog.load] 的网络探测：榜单名内存里有就用，没有直接用内置清单。
     */
    suspend fun load(source: String = DEFAULT_SHEET_SOURCE): Snapshot = coroutineScope {
        val boards = resolveBoards(source = source)
        val sheets = async { loadSheets(source) }
        val previews = boards.map { board ->
            async { loadBoard(board) }
        }.awaitAll().filterNotNull()
        Snapshot(sheets.await().orEmpty(), previews)
    }

    /** 首页内置的两个榜单槽位（不联网，首帧即可确定骨架数量）。 */
    fun fallbackBoards(source: String = DEFAULT_SHEET_SOURCE): List<OnlineBoards.Board> =
        pickBoards(null, source)

    /**
     * 解析首页要展示的两个榜单槽位：
     * - 指定 [source] 时只取该平台的榜单（没有同名榜单时按该平台清单取前两个）；
     * - 未指定平台（旧调用/测试）时缓存里已有同名榜单就沿用它的平台 / id，
     *   否则用内存目录或内置清单。
     */
    fun resolveBoards(
        cachedBoards: List<BoardPreview> = emptyList(),
        source: String? = null,
    ): List<OnlineBoards.Board> {
        if (source != null) {
            val base = pickBoards(OnlineCatalog.peekCached(), source)
            return base.map { board ->
                cachedBoards.firstOrNull { sameBoard(it.board, board) }?.board ?: board
            }.distinctBy(::boardKey)
        }
        val base = pickBoards(OnlineCatalog.peekCached())
        return BOARD_NAMES.mapNotNull { name ->
            cachedBoards.firstOrNull { it.board.name == name }?.board
                ?: base.firstOrNull { it.name == name }
        }.distinctBy(::boardKey)
    }

    /**
     * 榜单名字保持平台原样；优先用探测清单，探测不到时回退已核对的内置清单。
     * [source] 非空时限定该平台：有「飙升榜 / 热歌榜」就取它们，否则取该平台前两个榜单。
     */
    internal fun pickBoards(
        catalog: OnlineCatalog.Snapshot?,
        source: String? = null,
    ): List<OnlineBoards.Board> {
        val detected = catalog?.boards?.values?.flatten().orEmpty()
        val fallback = OnlineBoards.GROUPS.flatMap { it.boards }
        if (source != null) {
            val pool = (detected + fallback)
                .filter { it.source == source }
                .distinctBy { "${it.source}:${it.id}" }
            val named = BOARD_NAMES.mapNotNull { name -> pool.firstOrNull { it.name == name } }
            if (named.size == BOARD_NAMES.size) return named
            if (pool.isNotEmpty()) return pool.take(BOARD_NAMES.size)
        }
        return BOARD_NAMES.mapNotNull { name ->
            detected.firstOrNull { it.name == name } ?: fallback.firstOrNull { it.name == name }
        }.distinctBy { "${it.source}:${it.id}" }
    }

    // ------------------------------------------------------------ 磁盘缓存（打开即有内容）

    private const val CACHE_FILE = "home_online_discover.json"
    private const val CACHE_VERSION = 1

    /**
     * 读上次成功缓存的首页在线内容 + 写入时间；首次安装 / 文件损坏 / 结构不合法返回 null。
     *
     * 只能在 IO 线程调用（ViewModel 初始化时异步读取，不阻塞首页首帧）。
     */
    fun cachedWithTime(context: Context): Cached? = runCatching {
        val f = File(context.applicationContext.filesDir, CACHE_FILE)
        if (!f.isFile) return null
        decodeWithTime(f.readText())
    }.getOrNull()

    fun cached(context: Context): Snapshot? = cachedWithTime(context)?.snapshot

    /**
     * 兜底复用现有 [OnlineDiscoverCache]：用户之前在线页浏览过热门歌单时，
     * 首页缓存即使缺失也能立刻拿到那份真实歌单列表。只能在 IO 线程调用。
     */
    fun cachedSheetsFromDiscoverCache(source: String = DEFAULT_SHEET_SOURCE): List<OnlineSonglists.Sheet> =
        OnlineDiscoverCache.loadSheetPage(
            OnlineDiscoverCache.sheetPageKey(
                source,
                "",
                OnlineSonglists.Sort.HOT.name,
                1,
            ),
        )?.items.orEmpty()
            .filter { it.name.isNotBlank() }
            .take(SHEET_COUNT)

    /** 保存本次成功结果（先写临时文件再改名，进程被杀不会留下半个 JSON）。 */
    @Synchronized
    fun save(context: Context, snapshot: Snapshot, savedAtMs: Long = System.currentTimeMillis()) {
        if (snapshot.sheets.isEmpty() && snapshot.boards.isEmpty()) return
        // 改名 / 覆盖偶发被外部占用打断（杀毒扫描、文件刚被读）时重试两次，避免这次结果白取
        repeat(3) { attempt ->
            val ok = runCatching {
                val dir = context.applicationContext.filesDir
                val text = encode(snapshot, savedAtMs)
                val f = File(dir, CACHE_FILE)
                val tmp = File(dir, "$CACHE_FILE.tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(f)) {
                    f.writeText(text)
                    tmp.delete()
                }
            }.isSuccess
            if (ok) return
            if (attempt < 2) Thread.sleep(50L * (attempt + 1))
        }
    }

    /**
     * 合并刷新结果：某个区块这次没取到（平台临时不可用）时保留上次内容，
     * 避免网络抖动把首页已经显示的歌单 / 榜单清空。
     */
    internal fun merge(previous: Snapshot, fresh: Snapshot): Snapshot = Snapshot(
        sheets = fresh.sheets.ifEmpty { previous.sheets },
        boards = fresh.boards.ifEmpty { previous.boards },
    )

    internal fun encode(snapshot: Snapshot, savedAtMs: Long = 0L): String = JSONObject().apply {
        put("v", CACHE_VERSION)
        put("savedAt", savedAtMs)
        put("sheets", JSONArray().apply { snapshot.sheets.forEach { put(writeSheet(it)) } })
        put("boards", JSONArray().apply {
            snapshot.boards.forEach { preview ->
                put(JSONObject().apply {
                    put("source", preview.board.source)
                    put("id", preview.board.id)
                    put("name", preview.board.name)
                    put("tracks", JSONArray().apply { preview.tracks.forEach { put(writeTrack(it)) } })
                })
            }
        })
    }.toString()

    internal fun decodeWithTime(text: String): Cached? {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return null
        if (root.optInt("v", 0) != CACHE_VERSION) return null
        val sheets = mutableListOf<OnlineSonglists.Sheet>()
        root.optJSONArray("sheets")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { o -> readSheet(o)?.let { sheets += it } }
            }
        }
        val boards = mutableListOf<BoardPreview>()
        root.optJSONArray("boards")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val source = o.optString("source")
                val id = o.optString("id")
                if (source.isBlank() || id.isBlank()) continue
                val tracks = mutableListOf<OnlineTrack>()
                o.optJSONArray("tracks")?.let { ta ->
                    for (j in 0 until ta.length()) {
                        ta.optJSONObject(j)?.let { t -> readTrack(t)?.let { tracks += it } }
                    }
                }
                if (tracks.isNotEmpty()) {
                    boards += BoardPreview(OnlineBoards.Board(source, id, o.optString("name")), tracks)
                }
            }
        }
        if (sheets.isEmpty() && boards.isEmpty()) return null
        return Cached(Snapshot(sheets, boards), root.optLong("savedAt", 0L))
    }

    internal fun decode(text: String): Snapshot? = decodeWithTime(text)?.snapshot

    private fun writeSheet(s: OnlineSonglists.Sheet): JSONObject = JSONObject().apply {
        put("source", s.source)
        put("id", s.id)
        put("name", s.name)
        put("cover", s.cover)
        put("author", s.author)
        put("playCount", s.playCount)
        put("total", s.total)
        put("desc", s.desc)
        if (s.updateTimeMs > 0L) put("updateTimeMs", s.updateTimeMs)
        if (s.tags.isNotEmpty()) put("tags", JSONArray().apply { s.tags.forEach { put(it) } })
    }

    private fun readSheet(o: JSONObject): OnlineSonglists.Sheet? {
        val source = o.optString("source")
        val id = o.optString("id")
        if (source.isBlank() || id.isBlank()) return null
        return OnlineSonglists.Sheet(
            source = source,
            id = id,
            name = o.optString("name"),
            cover = o.optString("cover"),
            author = o.optString("author"),
            playCount = o.optString("playCount"),
            total = o.optInt("total", 0),
            desc = o.optString("desc"),
            updateTimeMs = o.optLong("updateTimeMs", 0L),
            tags = o.optJSONArray("tags")?.let { ta ->
                (0 until ta.length()).mapNotNull { ta.optString(it).takeIf { s -> s.isNotBlank() } }
            }.orEmpty(),
        )
    }

    private fun writeTrack(t: OnlineTrack): JSONObject = JSONObject().apply {
        put("s", t.sourceId)
        put("i", t.songId)
        put("t", t.title)
        put("a", t.artist)
        t.album?.let { put("al", it) }
        put("d", t.durationMs)
        put("q", JSONArray().apply { t.qualities.forEach { put(it.id) } })
        put("raw", t.raw)
        t.coverUrl?.let { put("img", it) }
        put("vip", t.vip)
    }

    private fun readTrack(o: JSONObject): OnlineTrack? {
        val s = o.optString("s")
        val id = o.optString("i")
        if (s.isBlank() || id.isBlank()) return null
        val qualities = o.optJSONArray("q")?.let { qa ->
            (0 until qa.length()).mapNotNull { Quality.of(qa.optString(it)) }
        }.orEmpty()
        return OnlineTrack(
            sourceId = s,
            songId = id,
            title = o.optString("t"),
            artist = o.optString("a"),
            album = o.optString("al").takeIf { it.isNotBlank() },
            durationMs = o.optLong("d"),
            qualities = qualities,
            raw = o.optString("raw"),
            coverUrl = o.optString("img").takeIf { it.isNotBlank() },
            vip = o.optBoolean("vip", false),
        )
    }
}
