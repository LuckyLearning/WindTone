package com.luckylearning.windtone.data.online

import com.luckylearning.windtone.data.online.source.Quality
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
    fun `探测失败的平台不会被从清单里删掉`() {
        // 只有酷我探测成功（真实场景：某家接口抖动 / 被限流）
        val snap = OnlineCatalog.merge(
            listOf(
                OnlineCatalog.Detected(
                    source = OnlineCatalog.Source("kw", "酷我音乐", true, true, true),
                    boards = listOf(OnlineBoards.Board("kw", "93", "飙升榜")),
                    tags = listOf(OnlineSonglists.TagGroup("主题", listOf(OnlineSonglists.Tag("1", "全部")))),
                ),
            ),
        )
        // 五家都还在，顺序固定
        assertEquals(listOf("kw", "kg", "tx", "mg", "wy"), snap.sources.map { it.id })
        // 没探测到的平台用常量榜单补齐，而不是只剩酷我
        assertTrue("网易云榜单应被常量补齐", snap.boards["wy"].orEmpty().isNotEmpty())
        assertEquals(5, snap.boardIds().size)
        // 搜索能力来自内置实现表，与探测结果无关
        assertTrue(snap.searchIds().contains("wy"))
        // 歌单平台同样不能少（探测失败的平台退化成「全部」一档）
        assertEquals(5, snap.songlistIds().size)
        // 分类只有探测成功的那家有
        assertTrue(snap.tags["kg"].orEmpty().isEmpty())
    }

    @Test
    fun `全部探测失败时仍是五家齐全`() {
        val snap = OnlineCatalog.merge(emptyList())
        assertEquals(5, snap.sources.size)
        assertEquals(5, snap.boardIds().size)
        assertEquals(5, snap.songlistIds().size)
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

    // ------------------------------------------------------------ 网易云（明文 api）

    @Test
    fun `网易搜索按result songs解析并标记VIP`() {
        val json = """{"result":{"songs":[
            {"id":2668397359,"name":"晴天","duration":270738,"fee":1,
             "artists":[{"name":"周杰伦"}],
             "album":{"id":260499608,"name":"叶惠美"}},
            {"id":123,"name":"免费歌","duration":1000,"fee":0,
             "artists":[{"name":"A"},{"name":"B"}],
             "album":{"id":9,"name":"合辑"}}
        ],"songCount":2}}"""
        val list = BuiltInSearch.parseWy(json, 30)
        assertEquals(2, list.size)
        assertEquals("2668397359", list[0].songId)
        assertEquals("周杰伦", list[0].artist)
        assertEquals("叶惠美", list[0].album)
        // duration 本身就是毫秒，不能又乘 1000
        assertEquals(270738L, list[0].durationMs)
        assertTrue("fee=1 应标为需会员", list[0].vip)
        assertEquals("A、B", list[1].artist)
        assertTrue("fee=0 不该标会员", !list[1].vip)
    }

    @Test
    fun `网易搜索异常响应返回空而不是抛异常`() {
        assertEquals(0, BuiltInSearch.parseWy("<html>温馨提示</html>", 30).size)
        assertEquals(0, BuiltInSearch.parseWy("""{"code":-460}""", 30).size)
        assertEquals(0, BuiltInSearch.parseWy("", 30).size)
    }

    @Test
    fun `网易歌单分类按categories把编号映射成分组`() {
        val json = """{"code":200,
            "categories":{"0":"语种","1":"风格","4":"主题"},
            "sub":[{"name":"华语","category":0},{"name":"流行","category":1},
                   {"name":"影视","category":4},{"name":"未知组","category":9}]}"""
        val groups = OnlineSonglists.parseWyTags(json)
        val names = groups.map { it.name }
        assertEquals(listOf("语种", "风格", "主题", "其他"), names)
        assertEquals("华语", groups[0].tags[0].name)
    }

    @Test
    fun `网易歌单分类接口异常返回空`() {
        assertEquals(0, OnlineSonglists.parseWyTags("""{"code":-460}""").size)
        assertEquals(0, OnlineSonglists.parseWyTags("not json").size)
    }

    @Test
    fun `网易歌单列表读取playlists与more`() {
        val json = """{"code":200,"more":true,"playlists":[
            {"id":8406939200,"name":"摇滚专属","coverImgUrl":"http://p1.music.126.net/a.jpg",
             "playCount":2141820,"trackCount":31,"creator":{"nickname":"云村"}}
        ]}"""
        val page = OnlineSonglists.parseWySheets(json, 1)
        assertEquals(1, page.items.size)
        assertTrue("more=true 要能继续翻页", page.hasMore)
        assertEquals("https://p1.music.126.net/a.jpg", page.items[0].cover)
        assertEquals(31, page.items[0].total)
        assertEquals("214.2万", page.items[0].playCount)
    }

    @Test
    fun `网易歌单详情一次拉全再按页切片`() {
        val tracks = (1..3).joinToString(",") {
            """{"id":$it,"name":"歌$it","dt":180000,"l":1,"h":1,"sq":1,
                "ar":[{"name":"歌手$it"}],"al":{"id":$it,"name":"专辑$it",
                "picUrl":"http://p1.music.126.net/$it.jpg"}}"""
        }
        val json = """{"code":200,"playlist":{"id":1,"name":"列表","playCount":5,
            "trackCount":3,"coverImgUrl":"http://x/y.jpg","creator":{"nickname":"我"},
            "tracks":[$tracks]}}"""
        val d = OnlineSonglists.parseWyDetail(json, "1", 1)
        assertEquals("列表", d.sheet?.name)
        assertEquals(3, d.tracks.size)
        assertEquals("歌手1", d.tracks[0].artist)
        assertEquals("https://p1.music.126.net/1.jpg", d.tracks[0].coverUrl)
        assertTrue("sq=1 应含无损档", d.tracks[0].qualities.contains(Quality.FLAC))
        // 第 2 页从第 101 首开始，这里只有 3 首 → 空
        assertEquals(0, OnlineSonglists.parseWyDetail(json, "1", 2).tracks.size)
    }

    // ---------------------------------------------------------------- 发现数据缓存

    @Test
    fun `离线时探测失败保留磁盘里的分类和榜单`() {
        val cached = OnlineCatalog.Snapshot(
            sources = OnlineCatalog.merge(emptyList()).sources,
            boards = mapOf(
                "wy" to listOf(OnlineBoards.Board("wy", "19723756", "飙升榜")),
                "kg" to listOf(OnlineBoards.Board("kg", "8888", "TOP500")),
            ),
            tags = mapOf(
                "wy" to listOf(
                    OnlineSonglists.TagGroup("语种", listOf(OnlineSonglists.Tag("华语", "华语"))),
                ),
                "kw" to listOf(
                    OnlineSonglists.TagGroup("旧缓存", listOf(OnlineSonglists.Tag("1", "旧"))),
                ),
            ),
        )
        val detected = listOf(
            OnlineCatalog.Detected(
                source = OnlineCatalog.Source("kw", "酷我音乐", true, true, true),
                boards = listOf(OnlineBoards.Board("kw", "93", "飙升榜")),
                tags = listOf(OnlineSonglists.TagGroup("新分类", listOf(OnlineSonglists.Tag("2", "新")))),
            ),
            OnlineCatalog.Detected(
                source = OnlineCatalog.Source("wy", "网易云音乐", true, true, true),
                boards = emptyList(),
                tags = emptyList(),
            ),
        )
        val merged = OnlineCatalog.mergeWithCached(detected, cached)
        assertEquals("新探测到的平台用新数据", "新分类", merged.tags["kw"]!!.single().name)
        assertEquals("探测失败的平台保留缓存", "语种", merged.tags["wy"]!!.single().name)
        assertEquals("探测失败的榜单保留缓存", "19723756", merged.boards["wy"]!!.single().id)
        assertEquals("榜单常量兜底仍在", 5, merged.boards.size)
        assertEquals(5, merged.sources.size)
    }

    @Test
    fun `发现缓存写入后重启仍能读回并支持坏文件兜底`() {
        val context = androidx.test.core.app.ApplicationProvider
            .getApplicationContext<android.content.Context>()
        OnlineDiscoverCache.attach(context)
        OnlineDiscoverCache.clearForTest()
        try {
            val snap = OnlineCatalog.Snapshot(
                sources = listOf(
                    OnlineCatalog.Source("kw", "酷我音乐", true, true, true),
                    OnlineCatalog.Source("wy", "网易云音乐", true, true, true),
                ),
                boards = mapOf(
                    "kw" to listOf(OnlineBoards.Board("kw", "93", "飙升榜")),
                ),
                tags = mapOf(
                    "wy" to listOf(
                        OnlineSonglists.TagGroup("语种", listOf(OnlineSonglists.Tag("华语", "华语"))),
                    ),
                ),
            )
            OnlineDiscoverCache.saveCatalog(snap)
            val page = OnlineSonglists.SheetPage(
                items = listOf(OnlineSonglists.Sheet("kw", "1", "夏日歌单", author = "听风", total = 20)),
                page = 1,
                hasMore = true,
            )
            val key = OnlineDiscoverCache.sheetPageKey("kw", "9", "NEW", 1)
            OnlineDiscoverCache.saveSheetPage(key, page)

            // 模拟进程重启：重新 attach 后只能从文件恢复
            OnlineDiscoverCache.attach(context)
            val restored = OnlineDiscoverCache.loadCatalog()!!
            assertEquals(listOf("kw", "wy"), restored.sources.map { it.id })
            assertEquals("飙升榜", restored.boards["kw"]!!.single().name)
            assertEquals("华语", restored.tags["wy"]!!.single().tags.single().name)
            val restoredPage = OnlineDiscoverCache.loadSheetPage(key)!!
            assertEquals("夏日歌单", restoredPage.items.single().name)
            assertTrue(restoredPage.hasMore)
            assertEquals("飙升榜", OnlineDiscoverCache.loadBoards("kw")!!.single().name)

            // 坏文件不应抛异常，按缓存未命中处理
            java.io.File(context.filesDir, "online_discover_cache.json").writeText("{ broken")
            OnlineDiscoverCache.attach(context)
            assertEquals(null, OnlineDiscoverCache.loadCatalog())
            assertEquals(null, OnlineDiscoverCache.loadSheetPage(key))
        } finally {
            OnlineDiscoverCache.clearForTest()
        }
    }
}
