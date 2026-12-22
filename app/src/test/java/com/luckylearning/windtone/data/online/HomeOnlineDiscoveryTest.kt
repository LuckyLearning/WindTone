package com.luckylearning.windtone.data.online

import org.junit.Assert.assertEquals
import org.junit.Test

/** 首页在线榜单选取：用探测到的真实榜单名，探测不到才回退内置清单。 */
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
}
