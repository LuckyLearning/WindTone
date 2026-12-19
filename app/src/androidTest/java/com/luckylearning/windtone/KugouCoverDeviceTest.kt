package com.luckylearning.windtone

import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.luckylearning.windtone.data.online.OnlineCover
import com.luckylearning.windtone.data.online.OnlineCoverUrls
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.data.online.source.OnlineTrack
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * v1.3.77 酷狗封面「真实封面接口」的 APK 端回归。
 *
 * 背景：v1.3.76 曾用 `imge.kugou.com/stdmusic/480/{albumId}.jpg` 兜底，实测它对任何专辑号
 * 都返回同一张 17853 字节的**黑胶默认占位图** —— 看起来「有图」，实际还是占位。
 * 现在改为向官方接口换真实图床地址（album/info 的 `imgurl`，无专辑号时 getSongInfo 的 `album_img`）。
 *
 * 本测试在真实网络环境下验证：
 *  1. albumId 兜底得到的是真实路径地址（`stdmusic/480/{日期}/{文件名}.jpg`），下载下来不是占位图；
 *  2. 只有 hash 没有 albumId 时，走歌曲接口 `album_img` 兜底；
 *  3. 真实酷狗歌单（抖音歌曲最火的歌）曲目能批量解析并解码出缩略图。
 */
@RunWith(AndroidJUnit4::class)
class KugouCoverDeviceTest {

    private companion object {
        const val TAG = "KugouCoverDeviceTest"
        // 「悟人生」（祁隆）——用户截图歌单「抖音歌曲最火的歌【持续更新】」首曲
        const val ALBUM_ID = "217524132"
        const val SONG_HASH = "7D6CA6D87811E878E88FBD6B34F6D7CD"
        const val SHEET_ID = "636158"
        // stdmusic/480/{albumId}.jpg 无论传什么专辑号都返回这张 17853 字节黑胶占位图
        const val PLACEHOLDER_BYTES = 17853
    }

    @Test
    fun albumIdResolvesRealCoverNotTheBlackVinylPlaceholder() = runBlocking {
        withTimeout(40_000L) {
            val track = OnlineTrack(
                sourceId = "kg",
                songId = SONG_HASH,
                title = "悟人生",
                raw = """{"source":"kg","albumId":"$ALBUM_ID"}""",
            )
            val url = OnlineCover.imageUrl(track)
            assertNotNull("酷狗无封面地址时应从专辑接口换出真实封面", url)
            Log.i(TAG, "专辑封面地址: $url")
            assertTrue("真实封面应指向 imge.kugou.com 图床: $url", url!!.startsWith("https://imge.kugou.com/stdmusic/480/"))
            assertFalse(
                "不能是已证实为占位图的 stdmusic/480/{albumId}.jpg: $url",
                url == "https://imge.kugou.com/stdmusic/480/$ALBUM_ID.jpg",
            )

            val bytes = fetch(url)
            assertNotNull("真实封面地址应可下载", bytes)
            val isJpeg = bytes!!.size > 4 &&
                (bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xFF) == 0xD8
            val isPng = bytes.size > 4 &&
                (bytes[0].toInt() and 0xFF) == 0x89 && bytes[1].toInt() == 0x50 &&
                bytes[2].toInt() == 0x4E && bytes[3].toInt() == 0x47
            assertTrue(
                "应拿到真实图片（JPEG / PNG；实际 ${bytes.size} 字节，头 ${bytes.take(4).joinToString { "%02x".format(it) }}）",
                isJpeg || isPng,
            )
            assertTrue("不能下到 17853 字节黑胶占位图（实际 ${bytes.size}）", bytes.size != PLACEHOLDER_BYTES)
            Log.i(TAG, "真实封面下载: bytes=${bytes.size} ✅")
            Unit
        }
    }

    @Test
    fun hashFallsBackToSongInfoCoverWhenAlbumIdMissing() = runBlocking {
        withTimeout(40_000L) {
            val track = OnlineTrack(
                sourceId = "kg",
                songId = SONG_HASH,
                title = "悟人生",
                raw = """{"source":"kg","hash":"$SONG_HASH"}""",
            )
            val url = OnlineCover.imageUrl(track)
            assertNotNull("只有 hash 时也应从歌曲接口换出封面", url)
            Log.i(TAG, "hash 兜底封面地址: $url")
            assertTrue("应指向 imge.kugou.com: $url", url!!.startsWith("https://imge.kugou.com/stdmusic/480/"))
            val bytes = fetch(url)
            assertNotNull("hash 兜底封面应可下载", bytes)
            assertTrue("hash 兜底不能是占位图（实际 ${bytes!!.size}）", bytes.size != PLACEHOLDER_BYTES)
        }
    }

    @Test
    fun realKugouSheetTracksAllGetRealCovers() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Context>()
        withTimeout(120_000L) {
            val detail = OnlineSonglists.detail("kg", SHEET_ID)
            assertTrue("歌单应取到曲目（实际 ${detail.tracks.size}）", detail.tracks.size > 20)
            val sample = detail.tracks.take(12)
            var urlOk = 0
            var thumbOk = 0
            var placeholder = 0
            for (t in sample) {
                val url = OnlineCover.imageUrl(t)
                if (url != null) {
                    urlOk++
                    if (url == "https://imge.kugou.com/stdmusic/480/${albumIdOf(t)}.jpg") placeholder++
                }
                if (OnlineCover.thumb(app, t, 96) != null) thumbOk++
            }
            Log.i(TAG, "歌单样本 ${sample.size} 首：urlOk=$urlOk thumbOk=$thumbOk placeholderPath=$placeholder")
            assertTrue("绝大多数曲目应解析出真实封面（$urlOk/${sample.size}）", urlOk >= sample.size - 1)
            assertTrue("缩略图应能解码（$thumbOk/${sample.size}）", thumbOk >= sample.size - 2)
            assertEquals("不应再拼出占位图路径", 0, placeholder)
        }
    }

    @Test
    fun invalidIdsAreRejected() {
        assertNull(OnlineCoverUrls.kugouAlbumInfoUrl(null))
        assertNull(OnlineCoverUrls.kugouAlbumInfoUrl("0"))
        assertNull(OnlineCoverUrls.kugouAlbumInfoUrl("abc"))
        assertNull(OnlineCoverUrls.kugouSongInfoUrl("short"))
        assertNull(OnlineCoverUrls.parseKugouAlbumCover("""{"data":{}}"""))
    }

    private fun albumIdOf(t: OnlineTrack): String = runCatching {
        org.json.JSONObject(t.raw).optString("albumId")
    }.getOrDefault("")

    /** 直连下载并校验字节数（占位图 17853 字节） */
    private fun fetch(url: String): ByteArray? = try {
        val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.setRequestProperty("Referer", "https://www.kugou.com/")
        conn.setRequestProperty("User-Agent", "Mozilla/5.0")
        val code = conn.responseCode
        if (code != 200) {
            Log.w(TAG, "封面下载 HTTP $code：$url")
            null
        } else {
            conn.inputStream.use { it.readBytes() }
        }
    } catch (t: Throwable) {
        Log.w(TAG, "封面下载失败: ${t.message}", t)
        null
    }
}
