package com.luckylearning.windtone.data.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 动态清单的解析与能力筛选回归测试。
 *
 * 平台接口返回的字段各家完全不同（child / info / topList / 递归 contents / list），
 * 解析错一个字段，榜单页就少一整家；这里用真实响应骨架锁住口径。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OnlineCatalogTest {

    @Test
    fun `酷我榜单只收source为1的节点`() {
        val json = """{"child":[
            {"source":"1","sourceid":"93","name":"飙升榜"},
            {"source":"2","sourceid":"999","name":"不属于榜单"}
        ]}"""
        val list = OnlineBoards.parseKwBoardList(json)
        assertEquals(1, list.size)
        assertEquals("93", list[0].id)
        assertEquals("飙升榜", list[0].name)
    }

    @Test
    fun `酷狗榜单只收isvol为1的节点`() {
        val json = """{"data":{"info":[
            {"rankid":"8888","rankname":"TOP500","isvol":1},
            {"rankid":"1","rankname":"专辑","isvol":0}
        ]}}"""
        val list = OnlineBoards.parseKgBoardList(json)
        assertEquals(1, list.size)
        assertEquals("8888", list[0].id)
    }

    @Test
    fun `QQ榜单排除MV榜并补齐榜字`() {
        val json = """{"data":{"topList":[
            {"id":201,"topTitle":"MV榜"},
            {"id":4,"topTitle":"巅峰榜·流行指数"},
            {"id":26,"topTitle":"热歌"}
        ]}}"""
        val list = OnlineBoards.parseTxBoardList(json)
        assertEquals(2, list.size)
        assertEquals("流行指数榜", list[0].name)
        assertEquals("热歌榜", list[1].name)
    }

    @Test
    fun `咪咕榜单递归收集且按id去重`() {
        val json = """{"data":{"contents":[
            {"rankId":"27553319","rankName":"新歌榜"},
            {"contents":[{"rankId":"27553319","rankName":"新歌榜"},
                          {"rankId":"27186466","rankName":"热歌榜"}]}
        ]}}"""
        val list = OnlineBoards.parseMgBoardList(json)
        assertEquals(2, list.size)
    }

    @Test
    fun `网易榜单读取list节点`() {
        val json = """{"code":200,"list":[
            {"id":19723756,"name":"飙升榜"},{"id":3778678,"name":"热歌榜"}
        ]}"""
        val list = OnlineBoards.parseWyBoardList(json)
        assertEquals(2, list.size)
        assertEquals("19723756", list[0].id)
        assertEquals("热歌榜", list[1].name)
    }

    @Test
    fun `动态快照按能力筛选平台`() {
        val snap = OnlineCatalog.Snapshot(
            sources = listOf(
                OnlineCatalog.Source("kw", "酷我音乐", true, true, true),
                OnlineCatalog.Source("wy", "网易云音乐", false, true, true),
            ),
            boards = mapOf("kw" to emptyList(), "wy" to emptyList()),
            tags = emptyMap(),
        )
        assertEquals(listOf("kw"), snap.searchIds())
        assertEquals(listOf("kw", "wy"), snap.songlistIds())
        assertEquals("网易云音乐", snap.nameOf("wy"))
        assertEquals("unknown", snap.nameOf("unknown"))
    }

    @Test
    fun `网易eapi产出大写十六进制参数`() {
        val result = OnlineComments.eapi("/api/v3/playlist/detail", mapOf("id" to "123", "n" to 10))
        val params = result.getValue("params")
        assertTrue(params.isNotBlank())
        assertTrue(params.all { it in '0'..'9' || it in 'A'..'F' })
        // 同一入参的签名固定，params 必须稳定（随机密钥只用在 weapi，不在 eapi）
        assertEquals(params, OnlineComments.eapi(
            "/api/v3/playlist/detail", mapOf("id" to "123", "n" to 10),
        ).getValue("params"))
    }
}
