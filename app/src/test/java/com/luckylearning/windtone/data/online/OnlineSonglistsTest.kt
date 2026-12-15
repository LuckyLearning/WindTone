package com.luckylearning.windtone.data.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 钉死四家歌单接口的**嵌套层级**。
 *
 * 这里每个样本都是从真实接口裁剪出来的结构（2026-11-24 实测），破坏性重构时
 * 只要层级动过就会红 —— 排行榜那边就是靠同样的测试先抓到「少一层 body」的。
 */
@RunWith(RobolectricTestRunner::class)
class OnlineSonglistsTest {

    // ---------------------------------------------------------------- 分类

    @Test
    fun kwTagsUseIdDashDigestAndDropZoneGroups() {
        val json = """
            {"code":200,"data":[
              {"name":"主题","data":[
                {"id":"173","digest":"10000","name":"流行"},
                {"id":"211","digest":"43","name":"经典老歌专区"},
                {"id":"999","digest":"","name":"无digest"}
              ]}
            ]}
        """.trimIndent()
        val groups = OnlineSonglists.parseKwTags(json)
        assertEquals(1, groups.size)
        assertEquals("主题", groups[0].name)
        // digest=43 是「专区」，详情另有接口，收了只会点进去空白
        assertEquals(listOf("173-10000", "999"), groups[0].tags.map { it.id })
    }

    @Test
    fun txTagsSkipAllCategoryZero() {
        val json = """
            {"code":0,"tags":{"data":{"v_group":[
              {"group_name":"热门","v_item":[{"id":0,"name":"全部"},{"id":3317,"name":"官方歌单"}]}
            ]}}}
        """.trimIndent()
        val groups = OnlineSonglists.parseTxTags(json)
        assertEquals(1, groups.size)
        // category_id=0 会让接口返回 subcode 2001（实测），必须过滤
        assertEquals(listOf("3317"), groups[0].tags.map { it.id })
    }

    @Test
    fun kgTagsWalkTagidsGroups() {
        val json = """
            {"status":1,"data":{"tagids":{
              "主题":{"id":1,"data":[{"id":1084,"name":"精选"},{"id":12,"name":"经典"}]},
              "语种":{"id":2,"data":[{"id":20,"name":"英语"}]}
            }}}
        """.trimIndent()
        val groups = OnlineSonglists.parseKgTags(json)
        assertEquals(2, groups.size)
        assertEquals(listOf("1084", "12"), groups[0].tags.map { it.id })
    }

    @Test
    fun mgTagsFlattenSingleGroupFromTexts() {
        val json = """
            {"code":"000000","data":[
              {"content":[{"texts":["流行","1000001672","%E6%B5%81%E8%A1%8C"]}]},
              {"content":[{"texts":["伤感","1000001795","x"]}]}
            ]}
        """.trimIndent()
        val groups = OnlineSonglists.parseMgTags(json)
        assertEquals(1, groups.size)
        assertEquals(listOf("1000001672", "1000001795"), groups[0].tags.map { it.id })
        assertEquals("流行", groups[0].tags[0].name)
    }

    // ---------------------------------------------------------------- 歌单列表

    @Test
    fun kwSheetsOnlyKeepPlatformPlaylists() {
        val json = """
            {"code":200,"data":{"total":158603,"pn":1,"rn":36,"data":[
              {"id":"3741714190","digest":"8","name":"云朵漫过耳畔","uname":"wolf","img":"http://img1.kuwo.cn/x.jpg",
               "listencnt":12000,"total":62,"desc":"轻音乐"},
              {"id":"888","digest":"5","name":"我的收藏夹","uname":"me","img":"","listencnt":1,"total":3}
            ]}}
        """.trimIndent()
        val page = OnlineSonglists.parseKwSheets(json, 1)
        assertEquals(1, page.items.size)
        val sheet = page.items[0]
        assertEquals("3741714190", sheet.id)
        assertEquals("https://img1.kuwo.cn/x.jpg", sheet.cover)
        assertEquals("1.2万", sheet.playCount)
        assertEquals(62, sheet.total)
        assertTrue(page.hasMore)
    }

    @Test
    fun kwcdnCoversAreNotForcedOntoHttps() {
        val json = """
            {"code":200,"data":{"total":2,"pn":1,"rn":36,"data":[
              {"id":"1","digest":"8","name":"甲","uname":"a","img":"http://img1.kwcdn.kuwo.cn/a.jpg","listencnt":1,"total":1},
              {"id":"2","digest":"8","name":"乙","uname":"b","img":"https://img1.kwcdn.kuwo.cn/b.jpg","listencnt":1,"total":1}
            ]}}
        """.trimIndent()
        val covers = OnlineSonglists.parseKwSheets(json, 1).items.map { it.cover }
        assertEquals(
            listOf(
                "http://img1.kwcdn.kuwo.cn/a.jpg",
                "http://img1.kwcdn.kuwo.cn/b.jpg",
            ),
            covers,
        )
    }

    @Test
    fun txSheetsReadBasicNode() {
        val json = """
            {"code":0,"playlist":{"code":0,"data":{"content":{"total_cnt":949,"v_item":[
              {"basic":{"tid":9607499637,"title":"相信音乐官方精选","play_cnt":706046,
                "creator":{"nick":"QQ音乐"},"cover":{"medium_url":"https://p.y.qq.com/m.jpg"},
                "desc":"精选<br>歌单"}}
            ]}}}}
        """.trimIndent()
        val page = OnlineSonglists.parseTxSheets(json, 1)
        assertEquals(1, page.items.size)
        val sheet = page.items[0]
        assertEquals("9607499637", sheet.id)
        assertEquals("QQ音乐", sheet.author)
        assertEquals("70.6万", sheet.playCount)
        assertEquals("精选\n歌单", sheet.desc)
        assertTrue(page.hasMore)
    }

    @Test
    fun kgSheetsReplaceSizePlaceholder() {
        val json = """
            {"status":1,"special_db":[
              {"specialid":4088974,"specialname":"瑜伽纯音","nickname":"一鱼","img":"http://x/{size}.jpg",
               "song_count":20,"total_play_count":"1722万","intro":"安静"}
            ]}
        """.trimIndent()
        val page = OnlineSonglists.parseKgSheets(json, 1)
        assertEquals(1, page.items.size)
        assertEquals("https://x/480.jpg", page.items[0].cover)
        assertEquals("1722万", page.items[0].playCount)
    }

    @Test
    fun mgSheetsParseIdFromActionUrl() {
        val json = """
            {"code":"000000","data":{"nextPageUrl":"x","contentItemList":[
              {"template":"group1","itemList":[
                {"title":"治愈 | 生活的答案","actionUrl":"mgmusic://song-list-info?id=211267917&logId=gd",
                 "imageUrl":"https://d.musicapp.migu.cn/a.webp","barList":[{"title":"134.6万"}]}
              ]}
            ]}}
        """.trimIndent()
        val page = OnlineSonglists.parseMgSheets(json, 1)
        assertEquals(1, page.items.size)
        assertEquals("211267917", page.items[0].id)
        assertEquals("134.6万", page.items[0].playCount)
        assertTrue(page.hasMore)
    }

    // ---------------------------------------------------------------- 排序

    @Test
    fun sortCapabilitiesMatchRealServerSupport() {
        // 酷狗：t 一个参数兼两用，带分类时 t=分类 id，所以排序只在「无分类」档给
        assertEquals(
            listOf(
                OnlineSonglists.Sort.RECOMMEND,
                OnlineSonglists.Sort.HOT,
                OnlineSonglists.Sort.NEW,
                OnlineSonglists.Sort.HOT_COLLECT,
                OnlineSonglists.Sort.RISE,
            ),
            OnlineSonglists.sorts("kg"),
        )
        // 酷我只有最新/最热，且只在无分类推荐档生效
        assertEquals(
            listOf(OnlineSonglists.Sort.NEW, OnlineSonglists.Sort.HOT),
            OnlineSonglists.sorts("kw"),
        )
        // QQ 的 get_category_content 没有排序参数（3/2 是真分类，不是最热/最新），不给入口
        assertTrue(OnlineSonglists.sorts("tx").isEmpty())
        // 咪咕原版没有排序，不放入口
        assertTrue(OnlineSonglists.sorts("mg").isEmpty())
        // 网易云匿名明文接口的 order 不认账：hot 与不传完全相同、new 直接返回空
        // （网页版同类页面也是「暂无数据 + 登录」），跟 QQ 一样不给入口
        assertTrue(OnlineSonglists.sorts("wy").isEmpty())
        assertEquals(OnlineSonglists.Sort.RECOMMEND, OnlineSonglists.defaultSort("wy"))
        assertTrue(OnlineSonglists.sortNeedsNoTag("kw"))
        assertTrue(OnlineSonglists.sortNeedsNoTag("kg"))
        assertFalse(OnlineSonglists.sortNeedsNoTag("wy"))
        assertEquals(OnlineSonglists.Sort.NEW, OnlineSonglists.defaultSort("kw"))
        assertEquals(OnlineSonglists.Sort.RECOMMEND, OnlineSonglists.defaultSort("kg"))
    }

    @Test
    fun kgListTIsTagWhenBrowsingCategoryOtherwiseSortCode() {
        // 有分类：t 必须是分类 id，排序位没地方放（以前同时传 c，实测被服务端忽略）
        assertEquals("9", OnlineSonglists.kgT("9", OnlineSonglists.Sort.NEW))
        assertEquals("163", OnlineSonglists.kgT("163", OnlineSonglists.Sort.RISE))
        // 无分类：t 是排序位 推荐5 / 最热6 / 最新7 / 热藏3 / 飙升8
        assertEquals("5", OnlineSonglists.kgT("", OnlineSonglists.Sort.RECOMMEND))
        assertEquals("6", OnlineSonglists.kgT("", OnlineSonglists.Sort.HOT))
        assertEquals("7", OnlineSonglists.kgT("", OnlineSonglists.Sort.NEW))
        assertEquals("3", OnlineSonglists.kgT("", OnlineSonglists.Sort.HOT_COLLECT))
        assertEquals("8", OnlineSonglists.kgT("", OnlineSonglists.Sort.RISE))
    }

    @Test
    fun txRecommendSheetsReadFeedRspList() {
        // QQ 推荐档是 FeedRsp.List[].Playlist.basic，与分类档 content.v_item[].basic 不同层
        val json = Fixtures.text("online/tx-recommend-sheets-ok.json")
        val page = OnlineSonglists.parseTxRecommendSheets(json, 1)
        assertEquals(1, page.items.size)
        val sheet = page.items[0]
        assertEquals("7884463000", sheet.id)
        assertEquals("抖音热歌", sheet.name)
        assertEquals("反派大魔王", sheet.author)
        assertEquals("https://p.y.qq.com/r.jpg", sheet.cover)
        assertEquals("4989.6万", sheet.playCount)
        assertEquals("热歌\n精选", sheet.desc)
        assertTrue(page.hasMore)
    }

    // ---------------------------------------------------------------- 歌单详情

    @Test
    fun kwDetailMapsBitrateToQuality() {
        val json = Fixtures.text("online/kw-detail-ok.json")
        val detail = OnlineSonglists.parseKwDetail(json)
        assertEquals("快来听抖音里的儿歌", detail.sheet?.name)
        assertEquals(1, detail.tracks.size)
        val track = detail.tracks[0]
        assertEquals("28513310", track.songId)
        assertEquals(99_000L, track.durationMs)
        // 320 在前：脚本按档位取，顺序即优先级
        assertEquals(listOf("320k", "128k"), track.qualities.map { it.id })
        assertTrue(track.raw.contains("\"songmid\":\"28513310\""))
    }

    @Test
    fun kwDetailAcceptsResponseWithoutResultField() {
        // 推荐池里较新的歌单真的没有 result 字段（2026-12-09 抓包），
        // 以前无条件要求 result=ok，这些歌单点开就是一片空白。
        val json = """
            {"abstime":1796701427,"ctime":1649314937,"id":3704399205,
             "info":"车载必备劲爆DJ","ispub":1,
             "musiclist":[{"id":1,"name":"黑夜中","artist":"梁博","album":"唱作人",
               "duration":180,"albumid":9,"N_MINFO":"bitrate:128,format:mp3,size:4Mb"}]}
        """.trimIndent()
        val detail = OnlineSonglists.parseKwDetail(json)
        assertEquals("3704399205", detail.sheet?.id)
        assertEquals(1, detail.tracks.size)
        assertEquals("黑夜中", detail.tracks[0].title)
    }

    @Test
    fun kwDetailStillFailsWhenNoResultAndNoMusiclist() {
        val detail = OnlineSonglists.parseKwDetail("""{"code":-1}""")
        assertEquals(0, detail.tracks.size)
        assertTrue(detail.error != null)
    }

    @Test
    fun errorStatusIsFailureWhileEmptySuccessIsEmpty() {
        val kwBad = OnlineSonglists.parseKwSheets("""{"code":500,"data":{}}""", 1)
        assertTrue(kwBad.items.isEmpty())
        assertTrue(kwBad.error != null)
        val kwEmpty = OnlineSonglists.parseKwSheets(
            """{"code":200,"data":{"total":0,"data":[]}}""",
            1,
        )
        assertTrue(kwEmpty.items.isEmpty())
        assertTrue(kwEmpty.error == null)

        val mgBad = OnlineSonglists.parseMgSheets("""{"code":"299999","info":"tagId不能为空！"}""", 1)
        assertTrue(mgBad.error != null)
        val kgBad = OnlineSonglists.parseKgSheets("""{"status":0}""", 1)
        assertTrue(kgBad.error != null)
        val txBad = OnlineSonglists.parseTxDetail("""{"code":-1}""")
        assertTrue(txBad.error != null)
        assertTrue(txBad.tracks.isEmpty())
        val wyBad = OnlineSonglists.parseWyDetail("""{"code":-460}""", "1", 1)
        assertTrue(wyBad.error != null)
    }

    @Test
    fun detailHasMoreOnlyWhenPageIsFullAndTotalRemains() {
        assertTrue(OnlineSonglists.detailHasMore(1, 100, 100, 250))
        assertTrue(!OnlineSonglists.detailHasMore(2, 100, 50, 250))
        assertTrue(!OnlineSonglists.detailHasMore(1, 100, 20, 20))
        assertTrue(OnlineSonglists.detailHasMore(1, 100, 100, 0))
    }

    @Test
    fun kwDetailPageReportsHasMoreFromTotal() {
        val songs = (1..100).joinToString(",") {
            """{"id":$it,"name":"歌$it","artist":"a","duration":1,"N_MINFO":"bitrate:128,format:mp3,size:1Mb"}"""
        }
        val json = """{"result":"ok","id":9,"title":"大歌单","total":250,"musiclist":[$songs]}"""
        val page1 = OnlineSonglists.parseKwDetail(json, 1)
        assertEquals(100, page1.tracks.size)
        assertEquals(250, page1.sheet?.total)
        assertTrue(page1.hasMore)
        assertTrue(page1.error == null)
    }

    @Test
    fun searchParsersReadPlaylistFields() {
        val kw = OnlineSonglists.parseKwSearch(
            """{"TOTAL":"40","abslist":[{"playlistid":"9","name":"夜","nickname":"a","pic":"http://img1.kuwo.cn/a.jpg","playcnt":"12000","songnum":"8","intro":"安静"}]}""",
            1,
        )
        assertEquals("9", kw.items[0].id)
        assertEquals(8, kw.items[0].total)
        assertEquals("1.2万", kw.items[0].playCount)
        assertTrue(kw.hasMore)

        val wy = OnlineSonglists.parseWySearch(
            """{"code":200,"result":{"playlistCount":2,"playlists":[{"id":3,"name":"云","coverImgUrl":"http://p1.music.126.net/a.jpg","playCount":10,"trackCount":4,"creator":{"nickname":"我"},"description":"简介"}]}}""",
            1,
        )
        assertEquals("3", wy.items[0].id)
        assertEquals("简介", wy.items[0].desc)
        assertTrue(!wy.hasMore)

        val mg = OnlineSonglists.parseMgSearch(
            """{"code":"000000","end":false,"songListResultData":{"result":[{"id":"7","name":"榜","userName":"山","musicNum":"6","playNum":"100","intro":"文","musicListPicUrl":"https://d.musicapp.migu.cn/a.png"}]}}""",
            1,
        )
        assertEquals("7", mg.items[0].id)
        assertEquals(6, mg.items[0].total)
        assertTrue(mg.hasMore)
        assertTrue(mg.error == null)
    }

    @Test
    fun kwDetailFallsBackTo128WhenBitrateUnmapped() {
        val json = """
            {"result":"ok","musiclist":[{"id":1,"name":"x","artist":"y","duration":10,
              "N_MINFO":"level:p,bitrate:192,format:ogg,size:1.4Mb"}]}
        """.trimIndent()
        val detail = OnlineSonglists.parseKwDetail(json)
        assertEquals(listOf("128k"), detail.tracks[0].qualities.map { it.id })
    }

    @Test
    fun txDetailReadsSingerArrayAndAlbumMid() {
        val json = """
            {"code":0,"cdlist":[{"disstid":7011264340,"dissname":"电子 · 房间里的单人舞池",
              "logo":"https://qpic/music_cover/x.jpg","nickname":"穿着皮鞋跳大神","visitnum":25000,"songnum":76,
              "songlist":[{"name":"雾雨一夜","mid":"004EALe94Pdesa","interval":156,
                "singer":[{"name":"MISFITS文咏曜"},{"name":"法宝"}],
                "album":{"id":100735466,"mid":"002MWx8X1YOeA0","name":"雾雨一夜"}}]}]}
        """.trimIndent()
        val detail = OnlineSonglists.parseTxDetail(json)
        assertEquals("电子 · 房间里的单人舞池", detail.sheet?.name)
        val track = detail.tracks[0]
        assertEquals("004EALe94Pdesa", track.songId)
        assertEquals("MISFITS文咏曜、法宝", track.artist)
        assertEquals(156_000L, track.durationMs)
        assertTrue(track.coverUrl.orEmpty().contains("T002R500x500M000002MWx8X1YOeA0"))
    }

    @Test
    fun kgDetailParsesEmbeddedHtmlData() {
        val html = """
            <html><script>
            var global = {
              name: "瑜伽纯音：生活也需要呼吸",
              pic: "http://c1.kgimg.com/custom/240/20210809/x.jpg",
            };
            global.data = [{"songname":"晨钟暮鼓","singername":"一鱼","hash":"DDEFE677",
              "filesize":3962297,"hash_320":"AAA320","filesize_320":9000000,
              "duration":247614,"album_id":46770650,"album_name":"晨钟暮鼓"}];
            </script></html>
        """.trimIndent()
        val detail = OnlineSonglists.parseKgDetail(html)
        assertEquals("瑜伽纯音：生活也需要呼吸", detail.sheet?.name)
        val track = detail.tracks[0]
        assertEquals("DDEFE677", track.songId)
        assertEquals(247_614L, track.durationMs)
        assertEquals(listOf("128k", "320k"), track.qualities.map { it.id })
        // 酷狗 duration 是毫秒，raw 里必须换算成秒（脚本按洛雪习惯乘 1000）
        assertTrue(track.raw.contains("\"duration\":247"))
    }

    @Test
    fun kgDetailWithoutEmbeddedDataReturnsEmpty() {
        val detail = OnlineSonglists.parseKgDetail("<html>404</html>")
        assertTrue(detail.tracks.isEmpty())
    }

    @Test
    fun mgDetailReadsSongListAndBuildsCover() {
        val json = """
            {"code":"000000","data":{"totalCount":12,"songList":[
              {"songName":"世界上不存在的歌","copyrightId":"6005666R1DB","album":"一首歌一个故事",
               "duration":233,"img3":"/data/oss/resource/00/5u/x.webp",
               "singerList":[{"name":"陈奕迅"},{"name":"另一位"}]}
            ]}}
        """.trimIndent()
        val detail = OnlineSonglists.parseMgDetail(json)
        val track = detail.tracks[0]
        assertEquals("6005666R1DB", track.songId)
        assertEquals("陈奕迅、另一位", track.artist)
        assertEquals(233_000L, track.durationMs)
        assertEquals("https://d.musicapp.migu.cn/data/oss/resource/00/5u/x.webp", track.coverUrl)
    }

    // ---------------------------------------------------------------- 容错与工具

    @Test
    fun htmlErrorPageNeverThrows() {
        val bad = "<html><body>502 Bad Gateway</body></html>"
        assertTrue(OnlineSonglists.parseKwSheets(bad, 1).items.isEmpty())
        assertTrue(OnlineSonglists.parseTxSheets(bad, 1).items.isEmpty())
        assertTrue(OnlineSonglists.parseKgSheets(bad, 1).items.isEmpty())
        assertTrue(OnlineSonglists.parseMgSheets(bad, 1).items.isEmpty())
        assertTrue(OnlineSonglists.parseKwDetail(bad).tracks.isEmpty())
        assertTrue(OnlineSonglists.parseTxDetail(bad).tracks.isEmpty())
        assertTrue(OnlineSonglists.parseMgDetail(bad).tracks.isEmpty())
        assertTrue(OnlineSonglists.parseKwTags(bad).isEmpty())
    }

    @Test
    fun formatCountUsesChineseUnits() {
        assertEquals("", OnlineSonglists.formatCount(0))
        assertEquals("999", OnlineSonglists.formatCount(999))
        assertEquals("1.2万", OnlineSonglists.formatCount(12_000))
        assertEquals("1万", OnlineSonglists.formatCount(10_000))
        assertEquals("1.3亿", OnlineSonglists.formatCount(130_000_000))
        assertFalse(OnlineSonglists.formatCount(99_999).contains(".0"))
    }

    // ---------------------------------------------------------------- 真机实测暴露的回归

    /**
     * QQ 推荐档 body 必须是合法 JSON，且 `playlist` 是对象而非字符串。
     * 三段字符串拼接时漏过 `{`，真机走默认推荐档一直失败 —— 这条钉死不再回归。
     */
    @Test
    fun txRecommendBodyIsValidJsonWithCorrectPaging() {
        val body1 = OnlineSonglists.txRecommendBody(1)
        val root = org.json.JSONObject(body1)
        val playlist = root.getJSONObject("playlist")
        assertEquals("music.playlist.PlaylistSquare", playlist.getString("module"))
        assertEquals("GetRecommendWhole", playlist.getString("method"))
        val feedReq = playlist.getJSONObject("param").getJSONObject("FeedReq")
        assertEquals(0, feedReq.getInt("From"))
        assertEquals(36, feedReq.getInt("Size"))

        val body3 = OnlineSonglists.txRecommendBody(3)
        assertEquals(72, org.json.JSONObject(body3)
            .getJSONObject("playlist").getJSONObject("param").getJSONObject("FeedReq")
            .getInt("From"))
    }

    /** 网易云补齐曲目走旧字段名（album/artists/hMusic…），别错用 v6 的 al/ar/h */
    @Test
    fun wyDetailSongParsesLegacyFields() {
        val json = """
            {"id":1996929972,"name":"可愛くてごめん",
             "album":{"id":123,"name":"专辑A","picUrl":"http://p.qpic.cn/x.jpg"},
             "artists":[{"name":"歌手甲"},{"name":"歌手乙"}],
             "duration":219892,"fee":1,
             "lMusic":{"bitrate":128000},"hMusic":{"bitrate":320000}}
        """.trimIndent()
        val track = OnlineSonglists.wyDetailSongToTrack(org.json.JSONObject(json))!!
        assertEquals("1996929972", track.songId)
        assertEquals("可愛くてごめん", track.title)
        assertEquals("歌手甲、歌手乙", track.artist)
        assertEquals("专辑A", track.album)
        assertEquals(219_892L, track.durationMs)
        assertTrue(track.vip)
        assertTrue(track.coverUrl!!.startsWith("https://"))
        assertTrue(track.qualities.contains(com.luckylearning.windtone.data.online.source.Quality.Q128))
        assertTrue(track.qualities.contains(com.luckylearning.windtone.data.online.source.Quality.Q320))
        val raw = org.json.JSONObject(track.raw)
        assertEquals("wy", raw.getString("source"))
        assertEquals("1996929972", raw.getString("songmid"))
    }

    @Test
    fun wyDetailSongRejectsMissingId() {
        val json = """{"name":"无id"}"""
        assertEquals(null, OnlineSonglists.wyDetailSongToTrack(org.json.JSONObject(json)))
    }

    // ---------------------------------------------------------------- 健壮性 / 新功能

    @Test
    fun classifyFailureSeparatesNetworkTimeoutParseAndUnknown() {
        assertEquals(
            OnlineSonglists.Errors.OFFLINE,
            OnlineSonglists.classifyFailure(java.net.UnknownHostException("offline")),
        )
        assertEquals(
            OnlineSonglists.Errors.TIMEOUT,
            OnlineSonglists.classifyFailure(java.net.SocketTimeoutException("timeout")),
        )
        assertEquals(
            OnlineSonglists.Errors.OFFLINE,
            OnlineSonglists.classifyFailure(java.io.IOException("reset")),
        )
        assertEquals(
            OnlineSonglists.Errors.PARSE,
            OnlineSonglists.classifyFailure(org.json.JSONException("bad json")),
        )
        assertEquals(
            OnlineSonglists.Errors.UNKNOWN,
            OnlineSonglists.classifyFailure(IllegalStateException("?")),
        )
    }

    @Test
    fun kyDataRegexFallsBackToVarAndJsonArrayForms() {
        val legacy = """global.data = [{"hash":"H1"}];"""
        val variable = """<script>var data = [{"hash":"H2"}];</script>"""
        val json = """{"data":[{"hash":"H3"}],"status":1}"""
        assertEquals("H1", OnlineSonglists.extractKgData(legacy)!!.getJSONObject(0).getString("hash"))
        assertEquals("H2", OnlineSonglists.extractKgData(variable)!!.getJSONObject(0).getString("hash"))
        assertEquals("H3", OnlineSonglists.extractKgData(json)!!.getJSONObject(0).getString("hash"))
    }

    @Test
    fun kgHtmlDetailFallsBackToOgMetaAndVariableData() {
        val html = """
            <html><head>
              <meta property="og:title" content="夜跑歌单" />
              <meta property="og:image" content="http://imge.kugou.com/cover.jpg" />
              <title>忽略的标题</title>
            </head><body>
            <script>var data = [{"hash":"ABC","songname":"晴天","singername":"周杰伦",
              "album_name":"叶惠美","duration":269000,"filesize":1000,"hash_320":"ABC320","filesize_320":2000}];</script>
            </body></html>
        """.trimIndent()
        val detail = OnlineSonglists.parseKgDetail(html)
        assertEquals(null, detail.error)
        assertEquals("夜跑歌单", detail.sheet!!.name)
        assertEquals("https://imge.kugou.com/cover.jpg", detail.sheet!!.cover)
        val track = detail.tracks.single()
        assertEquals("ABC", track.songId)
        assertEquals("晴天", track.title)
        assertTrue(track.qualities.any { it.id == "320k" })
    }

    @Test
    fun kgHtmlDetailWithFieldOrderAndNoGlobalStillParses() {
        val html = """
            <html><head><title>纯标题歌单</title></head>
            <body><script>global = { pic: "http://a/b.jpg", name: "字段顺序反了" };</script>
            global.data = [{"hash":"H1","songname":"歌","singername":"手","filesize":10,"duration":1000}];</body></html>
        """.trimIndent()
        val detail = OnlineSonglists.parseKgDetail(html)
        assertEquals("字段顺序反了", detail.sheet!!.name)
        assertEquals("https://a/b.jpg", detail.sheet!!.cover)
        assertEquals(1, detail.tracks.size)
    }

    @Test
    fun wyOrderTracksFollowsTrackIdsAndMarksPartial() {
        fun track(id: String) = com.luckylearning.windtone.data.online.source.OnlineTrack(
            sourceId = "wy",
            songId = id,
            title = "歌$id",
            artist = "手",
        )
        val byId = mapOf("2" to track("2"), "1" to track("1"), "3" to track("3"))
        val base = OnlineSonglists.Detail(
            sheet = OnlineSonglists.Sheet("wy", "p", "歌单", total = 2),
            tracks = listOf(track("3")),
        )
        val ordered = OnlineSonglists.orderWyTracks(listOf("1", "2", "3"), byId, base, batchFailed = false)
        assertEquals(listOf("1", "2", "3"), ordered.tracks.map { it.songId })
        assertFalse(ordered.partial)
        assertEquals(3, ordered.sheet!!.total)

        val missing = OnlineSonglists.orderWyTracks(listOf("1", "2", "9"), byId, base, batchFailed = false)
        assertEquals(listOf("1", "2"), missing.tracks.map { it.songId })
        assertTrue("缺曲必须标 partial，不能静默少歌", missing.partial)

        val failed = OnlineSonglists.orderWyTracks(listOf("1", "2"), byId, base, batchFailed = true)
        assertTrue(failed.partial)
        assertEquals(listOf("1", "2"), failed.tracks.map { it.songId })

        val allMissing = OnlineSonglists.orderWyTracks(listOf("9"), emptyMap(), base, batchFailed = true)
        assertTrue("全缺也必须标 partial", allMissing.partial)
    }

    @Test
    fun collectFromPagesDedupesReportsProgressAndKeepsCollectedOnFailure() = kotlinx.coroutines.runBlocking {
        fun track(id: String) = com.luckylearning.windtone.data.online.source.OnlineTrack(
            sourceId = "kw",
            songId = id,
            title = "歌$id",
            artist = "手",
        )
        val progress = mutableListOf<Pair<Int, Int>>()
        val info = OnlineSonglists.Sheet("kw", "p", "大歌单", total = 5)
        val detail = OnlineSonglists.collectFromPages(
            fetch = { page ->
                when (page) {
                    1 -> OnlineSonglists.Detail(info, listOf(track("1"), track("2"), track("1")), hasMore = true)
                    2 -> OnlineSonglists.Detail(info, listOf(track("2"), track("3")), hasMore = true)
                    else -> throw java.net.UnknownHostException("offline")
                }
            },
            onProgress = { collected, total -> progress += collected to total },
        )
        assertEquals(listOf("1", "2", "3"), detail.tracks.map { it.songId })
        assertEquals(OnlineSonglists.Errors.OFFLINE, detail.error)
        assertTrue("已有曲目必须随结果返回以便部分保存", detail.tracks.isNotEmpty())
        assertTrue(detail.partial)
        assertEquals(listOf(2 to 5, 3 to 5), progress)
        assertEquals(5, detail.sheet!!.total)
    }

    @Test
    fun collectFromPagesStopsWhenAPageAddsNothingNew() = kotlinx.coroutines.runBlocking {
        fun track(id: String) = com.luckylearning.windtone.data.online.source.OnlineTrack(
            sourceId = "kw",
            songId = id,
            title = "歌$id",
            artist = "手",
        )
        var calls = 0
        val info = OnlineSonglists.Sheet("kw", "p", "重复接口", total = 10)
        val result = OnlineSonglists.collectFromPages(
            fetch = { page ->
                calls++
                if (page == 1) {
                    OnlineSonglists.Detail(info, listOf(track("1"), track("2")), hasMore = true)
                } else {
                    OnlineSonglists.Detail(info, listOf(track("1"), track("2")), hasMore = true)
                }
            },
        )
        assertEquals(2, calls)
        assertEquals(listOf("1", "2"), result.tracks.map { it.songId })
        assertEquals(null, result.error)
        assertFalse(result.partial)
    }

    @Test
    fun collectFromPagesPropagatesPartialFlagFromPages() = kotlinx.coroutines.runBlocking {
        val track = com.luckylearning.windtone.data.online.source.OnlineTrack(
            sourceId = "wy",
            songId = "1",
            title = "歌",
            artist = "手",
        )
        val result = OnlineSonglists.collectFromPages(
            fetch = {
                OnlineSonglists.Detail(
                    sheet = OnlineSonglists.Sheet("wy", "p", "缺歌", total = 2),
                    tracks = listOf(track),
                    hasMore = false,
                    partial = true,
                )
            },
        )
        assertTrue(result.partial)
        assertEquals(1, result.tracks.size)
    }

    @Test
    fun sheetImportRecognizesLinksIdsAndShareText() {
        fun ref(input: String, source: String = "kw") = SheetImport.parse(input, source)

        assertEquals(
            SheetImport.Ref("kw", "3741714190"),
            ref("https://www.kuwo.cn/playlist_detail/3741714190?shareUid=1"),
        )
        assertEquals(
            SheetImport.Ref("kw", "12345"),
            ref("http://m.kuwo.cn/newh5/app/mylist_detail?id=12345&from=share"),
        )
        assertEquals(
            SheetImport.Ref("kg", "123456"),
            ref("https://www.kugou.com/yy/special/single/123456.html"),
        )
        assertEquals(
            SheetImport.Ref("kg", "888"),
            ref("https://www.kugou.com/yy/html/special.html?specialid=888"),
        )
        assertEquals(
            SheetImport.Ref("tx", "987654321"),
            ref("https://y.qq.com/n/ryqq/playlist/987654321"),
        )
        assertEquals(
            SheetImport.Ref("tx", "555666"),
            ref("https://i.y.qq.com/n2/m/share/details/taoge.html?id=555666&ADTAG=share"),
        )
        assertEquals(
            SheetImport.Ref("wy", "123456789"),
            ref("分享歌单《夏日》 https://music.163.com/#/playlist?id=123456789 (来自@网易云音乐)"),
        )
        assertEquals(
            SheetImport.Ref("wy", "42"),
            ref("https://music.163.com/playlist?id=42&userid=9"),
        )
        assertEquals(
            SheetImport.Ref("mg", "20240101"),
            ref("https://music.migu.cn/v3/music/playlist/20240101"),
        )
        assertEquals(SheetImport.Ref("kw", "123"), ref("kw:123"))
        assertEquals(SheetImport.Ref("wy", "456"), ref("sheet:wy:456"))
        assertEquals(SheetImport.Ref("tx", "789"), ref("tx：789"))
        assertEquals(SheetImport.Ref("mg", "10086"), ref("10086", "mg"))
        assertEquals(
            SheetImport.Ref("kg", "666888"),
            ref("【酷狗音乐】分享歌单《夜跑》 歌单id: 666888 快来听"),
        )
        assertEquals(
            SheetImport.Ref("wy", "13579"),
            ref("网易云音乐 分享歌单 编号：13579"),
        )
        // 普通关键词 / 未知链接不能被误当成歌单
        assertEquals(null, ref("周杰伦 晴天"))
        assertEquals(null, ref("https://example.com/playlist?id=1"))
        assertEquals(null, ref("  "))
    }

    @Test
    fun sheetBrowseStorePersistsSelectionAndHistory() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val sp = context.getSharedPreferences("online_sheet_browse", android.content.Context.MODE_PRIVATE)
        sp.edit().clear().commit()
        try {
            SheetBrowseStore.saveSelection(context, "kg", "12", "HOT")
            SheetBrowseStore.saveSelection(context, "kw", "", "NEW")
            val loaded = SheetBrowseStore.load(context)
            assertEquals("kw", loaded.source)
            assertEquals("12", loaded.tagBySource["kg"])
            assertEquals("HOT", loaded.sortBySource["kg"])
            assertEquals("NEW", loaded.sortBySource["kw"])

            assertEquals(listOf("晴天"), SheetBrowseStore.rememberQuery(context, " 晴天 "))
            assertEquals(listOf("周杰伦", "晴天"), SheetBrowseStore.rememberQuery(context, "周杰伦"))
            // 大小写无关去重置顶
            val history = SheetBrowseStore.rememberQuery(context, "晴天")
            assertEquals(listOf("晴天", "周杰伦"), history)
            (1..20).forEach { SheetBrowseStore.rememberQuery(context, "词$it") }
            assertEquals(SheetBrowseStore.HISTORY_LIMIT, SheetBrowseStore.history(context).size)
            assertEquals("词20", SheetBrowseStore.history(context).first())

            assertEquals(emptyList<String>(), SheetBrowseStore.clearHistory(context))
            assertEquals(emptyList<String>(), SheetBrowseStore.history(context))
        } finally {
            sp.edit().clear().commit()
        }
    }
}
