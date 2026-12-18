package com.luckylearning.windtone.data.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 钉死歌手接口的字段层级。样本按 2026-12-12 匿名请求裁过，只留解析要用的字段。
 */
@RunWith(RobolectricTestRunner::class)
class OnlineArtistsTest {

    @Test
    fun filtersFollowWhatEachPlatformActuallyReturns() {
        assertEquals(
            listOf(
                OnlineArtists.Region.CN,
                OnlineArtists.Region.WEST,
                OnlineArtists.Region.JP,
                OnlineArtists.Region.KR,
                OnlineArtists.Region.OTHER,
            ),
            OnlineArtists.regions("wy"),
        )
        assertEquals(
            listOf(OnlineArtists.Region.CN, OnlineArtists.Region.JK, OnlineArtists.Region.WEST),
            OnlineArtists.regions("kw"),
        )
        assertFalse(OnlineArtists.regions("kw").contains(OnlineArtists.Region.JP))
        assertTrue(OnlineArtists.genders("wy", OnlineArtists.Region.CN).contains(OnlineArtists.Gender.ALL))
        assertFalse(OnlineArtists.genders("kw", OnlineArtists.Region.CN).contains(OnlineArtists.Gender.ALL))
        assertTrue(OnlineArtists.genders("tx", OnlineArtists.Region.OTHER).isEmpty())
        assertFalse(OnlineArtists.supportsBrowse("mg"))
        assertFalse(OnlineArtists.supportsAlbums("wy"))
        assertFalse(OnlineArtists.supportsAlbums("mg"))
        assertTrue(OnlineArtists.supportsAlbums("tx"))
    }

    @Test
    fun categoryIdsMatchTheLiveParameters() {
        assertEquals(7, OnlineArtists.wyArea(OnlineArtists.Region.CN))
        assertEquals(96, OnlineArtists.wyArea(OnlineArtists.Region.WEST))
        assertEquals(8, OnlineArtists.wyArea(OnlineArtists.Region.JP))
        assertEquals(16, OnlineArtists.wyArea(OnlineArtists.Region.KR))
        assertEquals(1, OnlineArtists.wyType(OnlineArtists.Gender.MALE))
        assertEquals(-1, OnlineArtists.wyType(OnlineArtists.Gender.ALL))
        assertEquals(5, OnlineArtists.kgArea(OnlineArtists.Region.JP))
        assertEquals(3, OnlineArtists.kgSex(OnlineArtists.Gender.GROUP))
        assertEquals("cn_man_all", OnlineArtists.txKey(OnlineArtists.Region.CN, OnlineArtists.Gender.MALE))
        assertEquals("j_woman_all", OnlineArtists.txKey(OnlineArtists.Region.JP, OnlineArtists.Gender.FEMALE))
        assertEquals("other_other_all", OnlineArtists.txKey(OnlineArtists.Region.OTHER, OnlineArtists.Gender.MALE))
        assertEquals(1, OnlineArtists.kwCategory(OnlineArtists.Region.CN, OnlineArtists.Gender.MALE))
        assertEquals(6, OnlineArtists.kwCategory(OnlineArtists.Region.JK, OnlineArtists.Gender.GROUP))
        assertEquals(8, OnlineArtists.kwCategory(OnlineArtists.Region.WEST, OnlineArtists.Gender.FEMALE))
    }

    @Test
    fun wyArtistListReadsHotSingersAndMore() {
        val page = OnlineArtists.parseWyArtists(
            """{"code":200,"more":true,"artists":[
                {"id":3684,"name":"林俊杰","picUrl":"http://p2.music.126.net/a.jpg"},
                {"id":0,"name":""}
            ]}""",
            1,
        )
        assertNull(page.error)
        assertEquals(1, page.items.size)
        assertEquals("3684", page.items[0].id)
        assertEquals("林俊杰", page.items[0].name)
        assertTrue(page.items[0].avatar.startsWith("https://"))
        assertTrue(page.hasMore)
    }

    @Test
    fun kgArtistListReplacesSizeInAvatar() {
        val page = OnlineArtists.parseKgArtists(
            """{"status":1,"errcode":0,"data":{"total":100,"info":[
                {"singerid":3520,"singername":"周杰伦","imgurl":"http://singerimg.kugou.com/uploadpic/softhead/{size}/a.jpg"}
            ]}}""",
            1,
        )
        assertEquals("周杰伦", page.items.single().name)
        assertEquals("3520", page.items.single().id)
        assertFalse(page.items.single().avatar.contains("{size}"))
        assertTrue(page.items.single().avatar.startsWith("https://"))
    }

    @Test
    fun txArtistListUsesSingerMidAsId() {
        val page = OnlineArtists.parseTxArtists(
            """{"code":0,"data":{"total":200,"list":[
                {"Fsinger_mid":"002J4UUk29y8BY","Fsinger_name":"薛之谦","Fsinger_id":"5062"}
            ]}}""",
            1,
        )
        assertEquals("002J4UUk29y8BY", page.items.single().id)
        assertTrue(page.items.single().avatar.contains("002J4UUk29y8BY"))
        assertTrue(page.hasMore)
    }

    @Test
    fun kwArtistListReadsPic300() {
        val page = OnlineArtists.parseKwArtists(
            """{"code":200,"data":{"total":"90","artistList":[
                {"id":336,"name":"周杰伦","pic300":"http://img1.kuwo.cn/a.jpg"}
            ]}}""",
            1,
        )
        assertEquals("336", page.items.single().id)
        assertTrue(page.items.single().avatar.startsWith("https://"))
        assertTrue(page.hasMore)
    }

    @Test
    fun mgSearchReadsSingerResult() {
        val page = OnlineArtists.parseMgArtists(
            """{"code":"000000","end":false,"singerResultData":{"result":[
                {"id":"112","name":"周杰伦","songCount":407,"albumCount":41,
                 "singerPicUrl":[{"img":"http://d.musicapp.migu.cn/a.webp","imgSizeType":"01"}]}
            ]}}""",
            1,
        )
        assertEquals("112", page.items.single().id)
        assertEquals(407, page.items.single().songCount)
        assertTrue(page.items.single().avatar.startsWith("https://"))
        assertTrue(page.hasMore)
    }

    @Test
    fun wySongsKeepDurationInMilliseconds() {
        val page = OnlineArtists.parseWySongs(
            """{"code":200,"total":602,"songs":[
                {"id":108254,"name":"一眼万年","duration":258115,"fee":1,
                 "artists":[{"name":"林俊杰"}],
                 "album":{"id":999,"name":"编号89757","picUrl":"http://p.music.126.net/a.jpg"},
                 "lMusic":{},"hMusic":{}}
            ]}""",
            1,
        )
        val track = page.tracks.single()
        assertEquals("108254", track.songId)
        assertEquals(258115L, track.durationMs)
        assertEquals("林俊杰", track.artist)
        assertTrue(track.vip)
        assertTrue(track.raw.contains("\"songmid\":\"108254\""))
        assertTrue(page.hasMore)
    }

    @Test
    fun kgSongsSplitFilenameAndKeepHash() {
        val page = OnlineArtists.parseKgSongs(
            """{"status":1,"data":{"total":10,"info":[
                {"hash":"ABC","audio_id":339589,"filename":"周杰伦 - 发如雪","album_name":"十一月的萧邦",
                 "album_id":958909,"filesize":100,"320hash":"H320","320filesize":200,"duration":299}
            ]}}""",
            1,
        )
        val track = page.tracks.single()
        assertEquals("发如雪", track.title)
        assertEquals("周杰伦", track.artist)
        assertEquals("339589", track.songId)
        assertTrue(track.raw.contains("H320"))
        assertEquals(299_000L, track.durationMs)
    }

    @Test
    fun txSongsReadSongInfo() {
        val page = OnlineArtists.parseTxSongs(
            """{"req":{"code":0,"data":{"totalNum":544,"songList":[
                {"songInfo":{"id":1,"mid":"004VBMk71TdUuR","title":"我好像在哪见过你","interval":200,
                  "singer":[{"name":"薛之谦"}],
                  "album":{"mid":"ALB","name":"初学者"},
                  "file":{"media_mid":"MED","size_128mp3":1,"size_320mp3":2}}}
            ]}}}""",
            1,
        )
        val track = page.tracks.single()
        assertEquals("004VBMk71TdUuR", track.songId)
        assertEquals("薛之谦", track.artist)
        assertTrue(track.coverUrl.orEmpty().contains("ALB"))
        assertTrue(page.hasMore)
    }

    @Test
    fun kwSongsUseRid() {
        val page = OnlineArtists.parseKwSongs(
            """{"code":200,"data":{"total":1707,"list":[
                {"rid":228908,"name":"晴天","artist":"周杰伦","album":"叶惠美","albumid":1,"duration":269,"hasLossless":true}
            ]}}""",
            1,
        )
        val track = page.tracks.single()
        assertEquals("228908", track.songId)
        assertEquals(269_000L, track.durationMs)
        assertTrue(track.coverUrl.orEmpty().contains("rid=228908"))
        assertTrue(page.hasMore)
    }

    @Test
    fun mgSongsSkipBannersAndKeepSongItems() {
        val page = OnlineArtists.parseMgSongs(
            """{"code":"000000","data":{"header":{"nextPageUrl":"http://app.c.nf.migu.cn/next"},
              "contents":[
                {"view":"ZJ-Img-Scroll","contents":[{"txt":"数专"}]},
                {"view":"ZJ-Singer-Song-Scroll","contents":[
                  {"txt":"晴天","txt2":"周杰伦","txt3":"叶惠美","img":"http://d.musicapp.migu.cn/c.jpg",
                   "songItem":{"songId":"228","songName":"晴天","contentId":"6009",
                     "audioFormats":[{"formatType":"PQ"},{"formatType":"HQ"}]}}
                ]}
              ]}}""",
            1,
        )
        assertEquals(1, page.tracks.size)
        assertEquals("228", page.tracks[0].songId)
        assertEquals("周杰伦", page.tracks[0].artist)
        assertTrue(page.tracks[0].raw.contains("6009"))
        assertTrue(page.hasMore)
    }

    @Test
    fun albumListsKeepIdsNeededToOpenSongs() {
        val kw = OnlineArtists.parseKwAlbums(
            """{"code":200,"data":{"total":3,"albumList":[
                {"albumid":87758985,"album":"太阳之子","artist":"周杰伦","pic":"http://img.kuwo.cn/a.jpg","releaseDate":"2026-03-19"}
            ]}}""",
            1,
        )
        assertEquals("87758985", kw.items.single().id)
        val tx = OnlineArtists.parseTxAlbums(
            """{"req":{"code":0,"data":{"total":2,"albumList":[
                {"albumMid":"002vfBmm41fIRe","albumName":"媚人","singerName":"薛之谦","publishDate":"2026","totalNum":1}
            ]}}}""",
            1,
        )
        assertEquals("002vfBmm41fIRe", tx.items.single().id)
        assertTrue(tx.items.single().cover.contains("002vfBmm41fIRe"))
        assertTrue(tx.hasMore)
    }

    // ------------------------------------------------------------ 按名搜索歌手

    @Test
    fun wyArtistSearchReadsArtistCountAndAvatar() {
        val page = OnlineArtists.parseWyArtistSearch(
            """{"code":200,"result":{"artistCount":36,"artists":[
                {"id":3684,"name":"林俊杰","picUrl":"http://p2.music.126.net/a.jpg","albumSize":13},
                {"id":0,"name":""}
            ]}}""",
            1,
        )
        assertNull(page.error)
        assertEquals("3684", page.items.single().id)
        assertEquals("林俊杰", page.items.single().name)
        assertEquals(13, page.items.single().albumCount)
        assertTrue(page.items.single().avatar.startsWith("https://"))
        assertTrue(page.hasMore)
    }

    @Test
    fun kwArtistSearchReadsListWithCounts() {
        val page = OnlineArtists.parseKwArtistSearch(
            """{"code":200,"data":{"total":90,"list":[
                {"id":336,"name":"周杰伦","pic300":"http://img1.kuwo.cn/a.jpg","songCount":407,"albumCount":41}
            ]}}""",
            1,
        )
        assertNull(page.error)
        assertEquals("336", page.items.single().id)
        assertEquals(407, page.items.single().songCount)
        assertEquals(41, page.items.single().albumCount)
        assertTrue(page.items.single().avatar.startsWith("https://"))
        assertTrue(page.hasMore)
    }

    @Test
    fun kgArtistSearchReplacesSizeInAvatar() {
        val page = OnlineArtists.parseKgArtistSearch(
            """{"status":1,"errcode":0,"data":{"total":50,"info":[
                {"singerid":3520,"singername":"周杰伦","imgurl":"http://singerimg.kugou.com/uploadpic/softhead/{size}/a.jpg"}
            ]}}""",
            1,
        )
        assertNull(page.error)
        assertEquals("3520", page.items.single().id)
        assertFalse(page.items.single().avatar.contains("{size}"))
        assertTrue(page.hasMore)
    }

    @Test
    fun txArtistSearchAcceptsBothSingerListShapes() {
        val snake = OnlineArtists.parseTxArtistSearch(
            """{"req":{"code":0,"data":{"total":60,"singer_list":[
                {"singer_mid":"002J4UUk29y8BY","singer_name":"薛之谦"}
            ]}}}""",
            1,
        )
        assertEquals("002J4UUk29y8BY", snake.items.single().id)
        assertEquals("薛之谦", snake.items.single().name)
        assertTrue(snake.hasMore)

        // browse 名单用的 Fsinger_* 字段也要认（与 parseTxArtists 同构）
        val camel = OnlineArtists.parseTxArtistSearch(
            """{"req":{"code":0,"data":{"list":[
                {"Fsinger_mid":"005MpNQy2eZS1e","Fsinger_name":"陈奕迅"}
            ]}}}""",
            1,
        )
        assertEquals("005MpNQy2eZS1e", camel.items.single().id)
        assertEquals("陈奕迅", camel.items.single().name)
    }

    @Test
    fun searchAllSourcesAreWired() {
        // 五个音源都进了 search 的分发表：supportsBrowse 只管 browse，不影响搜索。
        assertTrue(OnlineArtists.SOURCES.containsAll(listOf("wy", "kw", "kg", "tx", "mg")))
        assertFalse(OnlineArtists.supportsBrowse("mg"))
        // 咪咕也一样能搜（走 fetchMgSearch → parseMgArtists）
        val page = OnlineArtists.parseMgArtists(
            """{"code":"000000","end":true,"singerResultData":{"result":[
                {"id":"112","name":"周杰伦"}
            ]}}""",
            1,
        )
        assertEquals("周杰伦", page.items.single().name)
        assertFalse(page.hasMore)
    }

    @Test
    fun mergeSearchPagesDedupsAndKeepsFirstOrder() {
        // 五个音源的返回里，wy 的「周杰伦」出现两次（同 key）应只留一条；顺序按首次出现。
        val pages = listOf(
            OnlineArtists.ArtistPage(
                listOf(
                    OnlineArtists.Artist("wy", "1", "林俊杰"),
                    OnlineArtists.Artist("wy", "2", "周杰伦"),
                ),
                1, false,
            ),
            OnlineArtists.ArtistPage(
                listOf(OnlineArtists.Artist("wy", "2", "周杰伦")), // 重复 key
                1, false,
            ),
            OnlineArtists.ArtistPage(
                listOf(OnlineArtists.Artist("mg", "3", "周杰伦")), // 不同源同名的要保留
                1, false,
            ),
        )
        val merged = OnlineArtists.mergeSearchPages(pages, sourceCount = 5)
        assertNull(merged.error)
        assertFalse(merged.hasMore) // 一次性给全，不分页
        assertEquals(3, merged.items.size)
        assertEquals(
            listOf("wy:1", "wy:2", "mg:3"),
            merged.items.map { it.key },
        )
        // 相同 key 保留第一次出现的那条
        assertEquals("周杰伦", merged.items[1].name)
    }

    @Test
    fun mergeSearchPagesPartialFailureStillSucceeds() {
        // 部分音源失败（null 或带 error）不影响其余结果。
        val pages = listOf(
            null,
            OnlineArtists.ArtistPage(emptyList(), 1, false, error = "timeout"),
            OnlineArtists.ArtistPage(
                listOf(OnlineArtists.Artist("tx", "9", "陈奕迅")),
                1, false,
            ),
        )
        val merged = OnlineArtists.mergeSearchPages(pages, sourceCount = 5)
        assertNull(merged.error)
        assertEquals(1, merged.items.size)
        assertEquals("陈奕迅", merged.items.single().name)
    }

    @Test
    fun mergeSearchPagesAllFailedReturnsError() {
        val pages = listOf(
            null,
            OnlineArtists.ArtistPage(emptyList(), 1, false, error = "failed"),
            OnlineArtists.ArtistPage(emptyList(), 1, false), // 成功但空结果也算没全军覆没
        )
        // 第三个虽空但成功 → 不报错
        assertNull(OnlineArtists.mergeSearchPages(pages, sourceCount = 5).error)

        val allFailed = listOf(
            null,
            OnlineArtists.ArtistPage(emptyList(), 1, false, error = "failed"),
        )
        assertEquals("failed", OnlineArtists.mergeSearchPages(allFailed, sourceCount = 2).error)
    }

    @Test
    fun badPayloadIsAnErrorNotAnEmptySuccess() {
        assertEquals("bad", OnlineArtists.parseWyArtists("not-json", 1).error)
        assertEquals("code", OnlineArtists.parseKwArtists("""{"code":500}""", 1).error)
        assertEquals("code", OnlineArtists.parseWySongs("""{"code":-460}""", 1).error)
        assertEquals("bad", OnlineArtists.parseWyArtistSearch("not-json", 1).error)
        assertEquals("code", OnlineArtists.parseTxArtistSearch("""{"req":{"code":1}}""", 1).error)
    }

    @Test
    fun txRequestBodiesEscapeSpecialCharactersInIds() {
        val trickyId = """mid"with\quotes"""
        val songJson = org.json.JSONObject(OnlineArtists.txSongBody(trickyId, 0, 50))
        assertEquals(trickyId, songJson.getJSONObject("req").getJSONObject("param").getString("singerMid"))

        val albumListJson = org.json.JSONObject(OnlineArtists.txAlbumListBody(trickyId, 30, 30))
        assertEquals(trickyId, albumListJson.getJSONObject("req").getJSONObject("param").getString("singerMid"))

        val albumSongsJson = org.json.JSONObject(OnlineArtists.txAlbumSongsBody(trickyId, 0, 50))
        assertEquals(trickyId, albumSongsJson.getJSONObject("req").getJSONObject("param").getString("albumMid"))
    }
}
