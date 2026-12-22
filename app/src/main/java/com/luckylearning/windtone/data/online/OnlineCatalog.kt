package com.luckylearning.windtone.data.online

import android.util.Log
import com.luckylearning.windtone.data.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext

/**
 * 在线发现页的**动态清单**：音源 / 歌单平台 / 歌单分类 / 榜单全部从接口探测，
 * 不再由 UI 读死列表。哪家的接口暂时不可用，那一家自动不出现在清单里。
 *
 * ## 为什么是探测而不是常量表
 * 平台接口会改版、会下架榜单 / 分类；写死的清单在这些场合只剩「点进去空白」。
 * 这里启动时并行探测一次，结果缓存 15 分钟（分类 / 榜单本身在各自数据层还有缓存）。
 * 全部探测失败才回退 [FALLBACK] —— 断网时界面不能是空的。
 *
 * ## 搜索能力
 * 搜索由 [BuiltInSearch] 的 Kotlin 实现承担，不是脚本能力；它的实现列表就是能力边界，
 * 但 UI 只消费这里的 [Snapshot]，不直接读那个常量。
 */
object OnlineCatalog {

    data class Source(
        val id: String,
        val name: String,
        val search: Boolean,
        val songlist: Boolean,
        val board: Boolean,
    )

    /** 一次探测的完整快照，UI 各页共享同一份，避免同一平台被重复请求多次 */
    data class Snapshot(
        val sources: List<Source>,
        val boards: Map<String, List<OnlineBoards.Board>>,
        val tags: Map<String, List<OnlineSonglists.TagGroup>>,
    ) {
        fun searchIds(): List<String> = sources.filter { it.search }.map { it.id }
        fun songlistIds(): List<String> = sources.filter { it.songlist }.map { it.id }
        /**
         * 有榜单的平台：以**数据**为准而不是能力位 —— 探测失败时 [Snapshot.boards]
         * 已被常量补齐，这里再按能力位过滤会把补齐的那家又丢掉。
         */
        fun boardIds(): List<String> = boards.filterValues { it.isNotEmpty() }.keys.toList()
        fun nameOf(id: String): String = sources.firstOrNull { it.id == id }?.name.orEmpty().ifBlank { id }
    }

    internal data class Detected(
        val source: Source,
        val boards: List<OnlineBoards.Board>,
        val tags: List<OnlineSonglists.TagGroup>,
    )

    private const val TAG = "OnlineCatalog"
    private const val TTL_MS = 15 * 60 * 1000L

    /** 候选集只是「去探测谁」，不是「显示谁」；显示集合永远来自探测结果 */
    private val CANDIDATES = listOf("kw", "kg", "tx", "mg", "wy")
    private val NAMES = mapOf(
        "kw" to "酷我音乐", "kg" to "酷狗音乐", "tx" to "QQ音乐",
        "mg" to "咪咕音乐", "wy" to "网易云音乐",
    )

    @Volatile
    private var snapshot: Snapshot? = null

    @Volatile
    private var fetchedAt = 0L

    /**
     * 测试专用：注入固定快照。
     *
     * 没有它时，UI 用例会**真的去探测线上接口**（Robolectric 允许真实网络），
     * 榜单名字与平台顺序随线上变动，断言时好时坏。生产路径永远不写它（保持 null）。
     */
    @Volatile
    internal var testSnapshot: Snapshot? = null

    /**
     * 只读内存里的已探测清单，不触发任何网络请求。
     *
     * 首页在线发现只需要知道「飙升榜 / 热歌榜是哪家平台的哪个 id」，
     * 拿不到就回退内置清单 —— 不能为了两个榜单名让首页等 10 个探测请求（最长 4s）。
     */
    fun peekCached(): Snapshot? = snapshot

    suspend fun load(force: Boolean = false): Snapshot = withContext(Dispatchers.IO) {
        testSnapshot?.let { return@withContext it }
        val now = System.currentTimeMillis()
        snapshot?.takeIf { !force && now - fetchedAt < TTL_MS }?.let { return@withContext it }
        val cached = OnlineDiscoverCache.loadCatalog()
        val detected = CANDIDATES.map { id -> async { detect(id) } }.awaitAll()
        val fresh = mergeWithCached(detected, cached)
        OnlineDiscoverCache.saveCatalog(fresh)
        snapshot = fresh
        fetchedAt = now
        fresh
    }

    /**
     * 网络探测结果 + 磁盘缓存合并：某家这次探测不到分类/榜单时保留上次成功的内容，
     * 而不是用常量兜底覆盖掉缓存；全部平台都探测失败时整份清单仍可离线浏览。
     */
    internal fun mergeWithCached(detected: List<Detected>, cached: Snapshot?): Snapshot {
        val fresh = merge(detected)
        if (cached == null) return fresh
        val byId = detected.associateBy { it.source.id }
        val boards = CANDIDATES.associateWith { id ->
            byId[id]?.boards?.takeIf { it.isNotEmpty() }
                ?: cached.boards[id]?.takeIf { it.isNotEmpty() }
                ?: OnlineBoards.GROUPS.firstOrNull { it.source == id }?.boards.orEmpty()
        }
        val tags = CANDIDATES.associateWith { id ->
            byId[id]?.tags?.takeIf { it.isNotEmpty() } ?: cached.tags[id].orEmpty()
        }
        val sources = fresh.sources.map { src ->
            val old = cached.sources.firstOrNull { it.id == src.id } ?: return@map src
            src.copy(
                search = src.search || old.search,
                songlist = src.songlist || old.songlist,
                board = src.board || old.board,
            )
        }
        return Snapshot(sources = sources, boards = boards, tags = tags)
    }

    /**
     * 探测结果 → 快照。
     *
     * ⚠️ 候选平台**始终全部出现**：某家这一次探测失败只降级它的内容
     * （歌单分类为空 → 界面退化成「全部」一档；榜单用常量表），
     * 不能把整家从清单里删掉 —— 否则一次接口抖动就变成「只剩四家」。
     */
    internal fun merge(detected: List<Detected>): Snapshot {
        val byId = detected.associateBy { it.source.id }
        return Snapshot(
            sources = CANDIDATES.map { id ->
                byId[id]?.source ?: Source(
                    id = id,
                    name = NAMES[id].orEmpty().ifBlank { id },
                    search = id in BuiltInSearch.SOURCES,
                    songlist = true,
                    board = true,
                )
            },
            // 探测到的榜单优先，没探测到的用常量补齐，平台之间不互相影响
            boards = CANDIDATES.associateWith { id ->
                byId[id]?.boards?.takeIf { it.isNotEmpty() }
                    ?: OnlineBoards.GROUPS.firstOrNull { it.source == id }?.boards.orEmpty()
            },
            tags = CANDIDATES.associateWith { id -> byId[id]?.tags.orEmpty() },
        )
    }

    private suspend fun detect(id: String): Detected {
        val tags = runCatchingCancellable { OnlineSonglists.tags(id) }
            .onFailure { Log.w(TAG, "歌单分类探测失败 $id: ${it.message}") }
            .getOrDefault(emptyList())
        // 榜单也按平台清单动态拉取；接口失败返回空，由 load 用常量补齐这一家
        val boards = runCatchingCancellable { OnlineBoards.fetchBoardList(id) }
            .onFailure { Log.w(TAG, "榜单探测失败 $id: ${it.message}") }
            .getOrDefault(emptyList())
        val source = Source(
            id = id,
            name = NAMES[id].orEmpty().ifBlank { id },
            search = id in BuiltInSearch.SOURCES,
            // 能搜的平台一定也有歌单接口（五家都是）；探测失败只是这次没分类，
            // 界面会退化成「全部」一档，但平台本身不该消失。
            songlist = tags.isNotEmpty() || id in BuiltInSearch.SOURCES,
            board = boards.isNotEmpty(),
        )
        return Detected(source, boards, tags)
    }
}
