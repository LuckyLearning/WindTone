package com.luckylearning.windtone.data.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 封面「有时有、有时没有」对得上的几条地址规则。
 *
 * 不发网络：真正的下载在 [OnlineCover]，这里钉死「什么样的字符串根本不是图片」。
 * 酷狗真实封面解析用到 `org.json.JSONObject`，纯 JVM 下 android.jar 是桩实现，所以走 Robolectric。
 */
@RunWith(RobolectricTestRunner::class)
class OnlineCoverUrlsTest {

    @Test
    fun kuwoPicWebIsNotAnImageUrl() {
        val resolver = "http://artistpicserver.kuwo.cn/pic.web?corp=kuwo&type=rid_pic&pictype=500&size=500&rid=228908"
        assertTrue(OnlineCoverUrls.isKuwoResolver(resolver))
        assertNull(OnlineCoverUrls.normalizeImage(resolver))
        assertNull(OnlineCoverUrls.directImage(resolver, null))
    }

    @Test
    fun rawImageIsUsedWhenCoverUrlIsOnlyTheResolver() {
        val image = "http://img1.kuwo.cn/star/albumcover/500/a.jpg"
        val got = OnlineCoverUrls.directImage(
            "http://artistpicserver.kuwo.cn/pic.web?rid=1",
            image,
        )
        // img*.kuwo.cn 的 http 经常超时，下载前升到 https
        assertEquals("https://img1.kuwo.cn/star/albumcover/500/a.jpg", got)
    }

    @Test
    fun kugouSizeTemplateAndCleartextBecomeHttps() {
        val raw = "http://imge.kugou.com/stdmusic/{size}/20250125/abc.jpg"
        assertEquals(
            "https://imge.kugou.com/stdmusic/480/20250125/abc.jpg",
            OnlineCoverUrls.normalizeImage(raw),
        )
    }

    @Test
    fun miguQqAndKuwoImageHostsUseTheSchemeThatActuallyReturnsBytes() {
        assertEquals(
            "https://d.musicapp.migu.cn/a.jpg",
            OnlineCoverUrls.normalizeImage("http://d.musicapp.migu.cn/a.jpg"),
        )
        assertEquals(
            "https://y.gtimg.cn/music/photo_new/T002R500x500M000abc.jpg",
            OnlineCoverUrls.normalizeImage("http://y.gtimg.cn/music/photo_new/T002R500x500M000abc.jpg"),
        )
        // 2026-11-25：img1.kuwo.cn 的 https 是 JPEG；http 不稳定
        assertEquals(
            "https://img2.kuwo.cn/star/albumcover/500/b.jpg",
            OnlineCoverUrls.normalizeImage("http://img2.kuwo.cn/star/albumcover/500/b.jpg"),
        )
        assertEquals(
            "https://img1.kuwo.cn/star/userpl2015/a.jpg",
            OnlineCoverUrls.normalizeImage("https://img1.kuwo.cn/star/userpl2015/a.jpg"),
        )
    }

    @Test
    fun kwcdnPlaylistCoversStayOnHttpBecauseHttpsCertificateDoesNotMatch() {
        // 歌单列表里大约三分之一是 img1.kwcdn.kuwo.cn。
        // https 报 Hostname mismatch，http 返回 JPEG。解析阶段曾经把 http 一律改成 https。
        val http = "http://img1.kwcdn.kuwo.cn/star/userpl2015/83/89/a.jpg"
        val https = "https://img1.kwcdn.kuwo.cn/star/userpl2015/83/89/a.jpg"
        assertEquals(http, OnlineCoverUrls.normalizeImage(http))
        assertEquals(http, OnlineCoverUrls.normalizeImage(https))
        assertEquals(
            "http://www.kuwo.cn/",
            OnlineCoverUrls.refererFor(https),
        )
    }

    @Test
    fun wyOriginalImagesGetASizeParamSoTheyStayUnderTheByteCap() {
        // 网易云不带 param 时给原图：热门歌手头像 / 新碟封面实测 4.2~10MB，超过单张 4MB 上限
        // 会被判失败 → 歌手页 / 榜单曲目停在占位图。统一补 param=720y720。
        assertEquals(
            "https://p1.music.126.net/78q0jUUJ0h08GxAs2G-tCA==/109951168529051968.jpg?param=720y720",
            OnlineCoverUrls.normalizeImage("http://p1.music.126.net/78q0jUUJ0h08GxAs2G-tCA==/109951168529051968.jpg"),
        )
        // 已经带 param 的原样保留，不重复追加
        assertEquals(
            "https://p2.music.126.net/abc/1.jpg?param=177y177",
            OnlineCoverUrls.normalizeImage("https://p2.music.126.net/abc/1.jpg?param=177y177"),
        )
        // 带其它查询参数时用 & 续接
        assertEquals(
            "https://p2.music.126.net/abc/2.jpg?x=1&param=720y720",
            OnlineCoverUrls.normalizeImage("https://p2.music.126.net/abc/2.jpg?x=1"),
        )
        // 不是网易云的主机不动
        assertEquals(
            "https://y.gtimg.cn/music/photo_new/T002R500x500M000abc.jpg",
            OnlineCoverUrls.normalizeImage("https://y.gtimg.cn/music/photo_new/T002R500x500M000abc.jpg"),
        )
    }

    @Test
    fun refererFollowsTheImageHost() {
        assertEquals("https://y.qq.com/", OnlineCoverUrls.refererFor("https://y.gtimg.cn/a.jpg"))
        assertEquals("https://www.kugou.com/", OnlineCoverUrls.refererFor("https://imge.kugou.com/a.jpg"))
        assertEquals("https://music.migu.cn/", OnlineCoverUrls.refererFor("https://d.musicapp.migu.cn/a.jpg"))
        assertEquals("http://www.kuwo.cn/", OnlineCoverUrls.refererFor("http://img2.kuwo.cn/a.jpg"))
        assertNull(OnlineCoverUrls.refererFor("https://example.com/a.jpg"))
    }

    @Test
    fun textBodyThatIsASingleUrlIsFollowedAndImageMagicIsNot() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()) + ByteArray(16)
        assertTrue(OnlineCoverUrls.looksLikeImage(jpeg))
        assertNull(OnlineCoverUrls.textUrl(jpeg))

        val pointer = "http://img2.kuwo.cn/star/albumcover/500/c.jpg".toByteArray(Charsets.ISO_8859_1)
        assertFalse(OnlineCoverUrls.looksLikeImage(pointer))
        assertEquals("https://img2.kuwo.cn/star/albumcover/500/c.jpg", OnlineCoverUrls.textUrl(pointer))

        val html = "<html>denied</html>".toByteArray()
        assertNull(OnlineCoverUrls.textUrl(html))
    }

    @Test
    fun kuwoRidIsExtractedForSheetCovers() {
        // 歌单封面只给 pic.web 解析端点，没有 OnlineTrack.songId 可借，必须能从 URL 自取 rid
        assertEquals(
            "228908",
            OnlineCoverUrls.kuwoRid(
                "http://artistpicserver.kuwo.cn/pic.web?corp=kuwo&type=rid_pic&pictype=500&size=500&rid=228908",
            ),
        )
        assertEquals(
            "42",
            OnlineCoverUrls.kuwoRid("https://artistpicserver.kuwo.cn/pic.web?rid=42&x=1"),
        )
        assertNull(OnlineCoverUrls.kuwoRid("https://img1.kuwo.cn/a.jpg"))
        assertNull(OnlineCoverUrls.kuwoRid("https://artistpicserver.kuwo.cn/pic.web?rid="))
        assertNull(OnlineCoverUrls.kuwoRid("https://artistpicserver.kuwo.cn/pic.web?rid=abc"))
        assertNull(OnlineCoverUrls.kuwoRid(null))
    }

    @Test
    fun kugouAlbumInfoJsonYieldsRealCoverUrl() {
        // v1.3.77：stdmusic/480/{albumId}.jpg 实测是酷狗默认黑胶占位图（任何专辑同图）。
        // 真实封面路径带日期目录，只能从 album/info 的 imgurl 拿，{size} 展开成 480 并升 https。
        val json = """{"data":{"albumid":217524132,"imgurl":"http:\/\/imge.kugou.com\/stdmusic\/{size}\/20261211\/20261211171143496789.jpg"}}"""
        assertEquals(
            "https://imge.kugou.com/stdmusic/480/20261211/20261211171143496789.jpg",
            OnlineCoverUrls.parseKugouAlbumCover(json),
        )
    }

    @Test
    fun kugouSongInfoAlbumImgIsTheSecondFallback() {
        val json = """{"hash":"7D6CA6D87811E878E88FBD6B34F6D7CD","album_img":"http:\/\/imge.kugou.com\/stdmusic\/{size}\/20260901\/20260901162016206731.jpg"}"""
        assertEquals(
            "https://imge.kugou.com/stdmusic/480/20260901/20260901162016206731.jpg",
            OnlineCoverUrls.parseKugouSongCover(json),
        )
    }

    @Test
    fun kugouCoverParsersRejectEmptyOrGarbage() {
        assertNull(OnlineCoverUrls.parseKugouAlbumCover(null))
        assertNull(OnlineCoverUrls.parseKugouAlbumCover(""))
        assertNull(OnlineCoverUrls.parseKugouAlbumCover("not json"))
        assertNull(OnlineCoverUrls.parseKugouAlbumCover("""{"data":{}}"""))
        assertNull(OnlineCoverUrls.parseKugouAlbumCover("""{"status":1}"""))
        // 无专辑号的歌返回空 album_img
        assertNull(OnlineCoverUrls.parseKugouSongCover("""{"hash":"x","album_img":""}"""))
        assertNull(OnlineCoverUrls.parseKugouSongCover("""{"err_code":1}"""))
        assertNull(OnlineCoverUrls.parseKugouSongCover("not json"))
    }

    @Test
    fun kugouInfoUrlsRejectInvalidIds() {
        // 专辑号只接受纯数字且非 0；hash 只接受十六进制
        assertEquals(
            "http://mobilecdn.kugou.com/api/v3/album/info?albumid=217524132&version=9108",
            OnlineCoverUrls.kugouAlbumInfoUrl("217524132"),
        )
        assertEquals(
            "http://mobilecdn.kugou.com/api/v3/album/info?albumid=217524132&version=9108",
            OnlineCoverUrls.kugouAlbumInfoUrl(" 217524132 "),
        )
        assertNull(OnlineCoverUrls.kugouAlbumInfoUrl(null))
        assertNull(OnlineCoverUrls.kugouAlbumInfoUrl(""))
        assertNull(OnlineCoverUrls.kugouAlbumInfoUrl("0"))
        assertNull(OnlineCoverUrls.kugouAlbumInfoUrl("abc"))
        assertNull(OnlineCoverUrls.kugouAlbumInfoUrl("15294699.jpg"))

        assertEquals(
            "http://m.kugou.com/app/i/getSongInfo.php?cmd=playInfo&hash=7D6CA6D87811E878E88FBD6B34F6D7CD",
            OnlineCoverUrls.kugouSongInfoUrl("7D6CA6D87811E878E88FBD6B34F6D7CD"),
        )
        assertNull(OnlineCoverUrls.kugouSongInfoUrl(null))
        assertNull(OnlineCoverUrls.kugouSongInfoUrl(""))
        assertNull(OnlineCoverUrls.kugouSongInfoUrl("short"))
        assertNull(OnlineCoverUrls.kugouSongInfoUrl("not-a-hex-hash-at-all-xxxxxxxx"))
    }

    @Test
    fun webpMagicCountsAsAnImage() {
        val bytes = ByteArray(16)
        "RIFF".toByteArray().copyInto(bytes, 0)
        "WEBP".toByteArray().copyInto(bytes, 8)
        assertTrue(OnlineCoverUrls.looksLikeImage(bytes))
    }
}
