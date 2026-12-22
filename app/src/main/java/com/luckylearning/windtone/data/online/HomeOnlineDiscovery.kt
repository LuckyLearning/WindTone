package com.luckylearning.windtone.data.online

import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 首页「在线发现」的真实内容投影：热门歌单 + 飙升榜 / 热歌榜预览。
 *
 * 只读现有在线数据链路，不新增接口、不造歌单 / 榜单 / 播放量：
 * - 歌单来自 [OnlineSonglists.list]（自带内存与磁盘缓存，失败回落上次缓存）；
 * - 榜单清单来自 [OnlineCatalog.load]（15 分钟内存缓存 + 磁盘快照），探测失败回退
 *   [OnlineBoards.GROUPS] 中已核对的内置榜单；
 * - 榜单曲目来自 [OnlineBoards.fetch]。
 *
 * 每一项独立容错：某一家平台不可用只让那一张卡消失，不影响其余首页内容。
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

    private const val CATALOG_TIMEOUT_MS = 4_000L
    private const val SHEETS_TIMEOUT_MS = 6_000L
    private const val BOARD_TIMEOUT_MS = 6_000L
    private const val SHEET_COUNT = 6
    private const val BOARD_TRACK_COUNT = 3
    private val BOARD_NAMES = listOf("飙升榜", "热歌榜")

    suspend fun load(): Snapshot = withContext(Dispatchers.IO) {
        val catalog = withTimeoutOrNull(CATALOG_TIMEOUT_MS) {
            runCatchingCancellable { OnlineCatalog.load() }.getOrNull()
        }
        val sheetSource = catalog?.songlistIds()?.firstOrNull { it == "kw" }
            ?: catalog?.songlistIds()?.firstOrNull()
            ?: "kw"
        val sheets = withTimeoutOrNull(SHEETS_TIMEOUT_MS) {
            runCatchingCancellable {
                OnlineSonglists.list(sheetSource, "", 1, OnlineSonglists.Sort.HOT)
            }.getOrNull()
        }?.items.orEmpty()
            .filter { it.name.isNotBlank() }
            .take(SHEET_COUNT)

        val boards = pickBoards(catalog).mapNotNull { board ->
            val result = withTimeoutOrNull(BOARD_TIMEOUT_MS) {
                runCatchingCancellable { OnlineBoards.fetch(board, limit = BOARD_TRACK_COUNT) }.getOrNull()
            }
            val tracks = result?.tracks.orEmpty()
                .filter { it.title.isNotBlank() }
                .take(BOARD_TRACK_COUNT)
            if (tracks.isEmpty()) null else BoardPreview(board, tracks)
        }
        Snapshot(sheets, boards)
    }

    /** 榜单名字保持平台原样；优先用探测清单，探测不到时回退已核对的内置清单。 */
    internal fun pickBoards(catalog: OnlineCatalog.Snapshot?): List<OnlineBoards.Board> {
        val detected = catalog?.boards?.values?.flatten().orEmpty()
        val fallback = OnlineBoards.GROUPS.flatMap { it.boards }
        return BOARD_NAMES.mapNotNull { name ->
            detected.firstOrNull { it.name == name } ?: fallback.firstOrNull { it.name == name }
        }.distinctBy { "${it.source}:${it.id}" }
    }
}
