package com.luckylearning.windtone.data.online

import com.luckylearning.windtone.data.online.source.OnlineTrack
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** 首页在线榜单选取与分模块加载：用探测到的真实榜单名，探测不到才回退内置清单。 */
class HomeOnlineDiscoveryTest {

    @Test
    fun prefersDetectedBoardsAndKeepsRealNames() {
        val detected = OnlineCatalog.Snapshot(
            sources = emptyList(),
            boards = mapOf(
                "tx" to listOf(
                    OnlineBoards.Board("tx", "62", "飙升榜"),
                    OnlineBoards.Board("tx", "26", "热歌榜"),
                ),
            ),
            tags = emptyMap(),
        )
        val picked = HomeOnlineDiscovery.pickBoards(detected)
        assertEquals(
            listOf(
                OnlineBoards.Board("tx", "62", "飙升榜"),
                OnlineBoards.Board("tx", "26", "热歌榜"),
            ),
            picked,
        )
    }

    @Test
    fun fallsBackToBuiltInBoardsWhenCatalogIsUnavailable() {
        val picked = HomeOnlineDiscovery.pickBoards(null)
        assertEquals(2, picked.size)
        assertEquals("飙升榜", picked[0].name)
        assertEquals("热歌榜", picked[1].name)
        assertEquals("kw", picked[0].source)
    }

    @Test
    fun resolveBoardsKeepsCachedBoardIdentity() {
        val cached = listOf(
            HomeOnlineDiscovery.BoardPreview(
                OnlineBoards.Board("tx", "62", "飙升榜"),
                emptyList(),
            ),
        )
        val previous = OnlineCatalog.testSnapshot
        OnlineCatalog.testSnapshot = null
        try {
            val resolved = HomeOnlineDiscovery.resolveBoards(cached)
            assertEquals("tx", resolved.first { it.name == "飙升榜" }.source)
            assertEquals("62", resolved.first { it.name == "飙升榜" }.id)
            assertEquals(2, resolved.size)
        } finally {
            OnlineCatalog.testSnapshot = previous
        }
    }

    @Test
    fun sheetsFailureReturnsNullWhileBoardsStillLoad() = runBlocking {
        val original = HomeOnlineDiscovery.gateway
        try {
            HomeOnlineDiscovery.gateway = object : HomeOnlineDiscovery.Gateway {
                override suspend fun loadSheets(source: String): List<OnlineSonglists.Sheet> {
                    throw java.io.IOException("sheets down")
                }

                override suspend fun loadBoard(board: OnlineBoards.Board): List<OnlineTrack> =
                    listOf(
                        OnlineTrack(
                            sourceId = board.source,
                            songId = "t1",
                            title = "飙升曲目",
                            artist = "真实歌手",
                        ),
                    )
            }
            assertNull(HomeOnlineDiscovery.loadSheets())
            val preview = HomeOnlineDiscovery.loadBoard(OnlineBoards.Board("kw", "93", "飙升榜"))
            assertNotNull(preview)
            assertEquals(1, preview!!.tracks.size)
        } finally {
            HomeOnlineDiscovery.gateway = original
        }
    }

    @Test
    fun boardFailureReturnsNullWhileSheetsStillLoad() = runBlocking {
        val original = HomeOnlineDiscovery.gateway
        try {
            HomeOnlineDiscovery.gateway = object : HomeOnlineDiscovery.Gateway {
                override suspend fun loadSheets(source: String): List<OnlineSonglists.Sheet> =
                    listOf(OnlineSonglists.Sheet(source = "kw", id = "s1", name = "真实热门歌单"))

                override suspend fun loadBoard(board: OnlineBoards.Board): List<OnlineTrack> {
                    throw java.io.IOException("board down")
                }
            }
            val sheets = HomeOnlineDiscovery.loadSheets()
            assertNotNull(sheets)
            assertEquals("真实热门歌单", sheets!!.single().name)
            assertNull(HomeOnlineDiscovery.loadBoard(OnlineBoards.Board("kw", "93", "飙升榜")))
        } finally {
            HomeOnlineDiscovery.gateway = original
        }
    }
}
