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
        fun boardIds(): List<String> = sources.filter { it.board }.map { it.id }
        fun nameOf(id: String): String = sources.firstOrNull { it.id == id }?.name.orEmpty().ifBlank { id }
    }

    private data class Detected(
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

    suspend fun load(force: Boolean = false): Snapshot = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        snapshot?.takeIf { !force && now - fetchedAt < TTL_MS }?.let { return@withContext it }
        val detected = CANDIDATES.map { id -> async { detect(id) } }.awaitAll().filterNotNull()
        if (detected.isEmpty()) {
            Log.w(TAG, "动态清单全部探测失败，回退常量表")
            FALLBACK
        } else {
            val fresh = Snapshot(
                sources = detected.map { it.source },
                boards = detected.associate { it.source.id to it.boards },
                tags = detected.associate { it.source.id to it.tags },
            )
            snapshot = fresh
            fetchedAt = now
            fresh
        }
    }

    private suspend fun detect(id: String): Detected? {
        val tags = runCatchingCancellable { OnlineSonglists.tags(id) }
            .onFailure { Log.w(TAG, "歌单分类探测失败 $id: ${it.message}") }
            .getOrDefault(emptyList())
        // 榜单也按平台清单动态拉取；接口失败返回空，由 UI 决定要不要显示这一家
        val boards = runCatchingCancellable { OnlineBoards.fetchBoardList(id) }
            .onFailure { Log.w(TAG, "榜单探测失败 $id: ${it.message}") }
            .getOrDefault(emptyList())
        val search = id in BuiltInSearch.SOURCES
        if (!search && tags.isEmpty() && boards.isEmpty()) return null
        val source = Source(
            id = id,
            name = NAMES[id].orEmpty().ifBlank { id },
            search = search,
            songlist = tags.isNotEmpty(),
            board = boards.isNotEmpty(),
        )
        return Detected(source, boards, tags)
    }

    /** 完全离线时的兜底：保证界面可用，联网成功一次后立刻被真实探测结果替换 */
    private val FALLBACK = Snapshot(
        sources = listOf(
            Source("kw", "酷我音乐", true, true, true),
            Source("kg", "酷狗音乐", true, true, true),
            Source("tx", "QQ音乐", true, true, true),
            Source("mg", "咪咕音乐", true, true, true),
            Source("wy", "网易云音乐", false, true, true),
        ),
        boards = OnlineBoards.GROUPS.associate { it.source to it.boards },
        tags = emptyMap(),
    )
}
