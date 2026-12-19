package com.luckylearning.windtone

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.luckylearning.windtone.data.online.OnlineCover
import com.luckylearning.windtone.data.online.OnlineCoverUrls
import com.luckylearning.windtone.data.online.source.OnlineTrack
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * v1.3.76 酷狗封面「全部场景统一修复」的 APK 端回归。
 *
 * 单机单测只验证了 URL 拼装字符串，这里在真实网络环境下验证整条链路：
 *  1. [OnlineCover.imageUrl] 对「无 coverUrl、只有 raw.albumId」的酷狗曲目兜底出 URL；
 *  2. 该地址能下到真实 JPEG（不是占位图 / 404）—— Referer 与 UA 走同一份拼装规则；
 *  3. 空 / 非数字 albumId 不拼无效地址。
 */
@RunWith(AndroidJUnit4::class)
class KugouCoverDeviceTest {

    private companion object {
        const val TAG = "KugouCoverDeviceTest"
        // 2026-12-19 实测可下到 JPEG 的酷狗专辑号
        const val KNOWN_ALBUM_ID = "15294699"
    }

    /** 无封面地址时按 albumId 兜底，且真能下到 JPEG */
    @Test
    fun albumIdFallsBackToARealJpeg() = runBlocking {
        withTimeout(30_000L) {
            val track = OnlineTrack(
                sourceId = "kg",
                songId = "ABCDEF1234567890",
                title = "测试曲",
                raw = """{"source":"kg","albumId":"$KNOWN_ALBUM_ID"}""",
            )
            val url = OnlineCover.imageUrl(track)
            assertNotNull("酷狗无封面地址时应按 albumId 兜底出 URL", url)
            Log.i(TAG, "酷狗兜底封面地址: $url")
            assertTrue("兜底地址应指向图床: $url", url!!.contains("imge.kugou.com"))
            assertTrue("兜底地址应含专辑号: $url", url.contains(KNOWN_ALBUM_ID))

            val ok = fetchIsJpeg(url)
            assertTrue("兜底地址应能下到真实 JPEG：$url", ok)
        }
    }

    /** 空 / 非数字 albumId 不拼无效地址 */
    @Test
    fun invalidAlbumIdsAreRejected() {
        assertEquals(null, OnlineCoverUrls.kugouAlbumCover(null))
        assertEquals(null, OnlineCoverUrls.kugouAlbumCover(""))
        assertEquals(null, OnlineCoverUrls.kugouAlbumCover("not-a-number"))
        val url = OnlineCoverUrls.kugouAlbumCover(KNOWN_ALBUM_ID)
        assertNotNull(url)
        assertTrue(url!!.contains(KNOWN_ALBUM_ID))
    }

    /** 直连下载并校验 JPEG 魔数，避免只看 HTTP 200 却拿到占位图 */
    private fun fetchIsJpeg(url: String): Boolean = try {
        val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 10_000
        conn.readTimeout = 10_000
        conn.setRequestProperty("Referer", "https://www.kugou.com/")
        conn.setRequestProperty("User-Agent", "Mozilla/5.0")
        val code = conn.responseCode
        val type = conn.contentType.orEmpty()
        val bytes = conn.inputStream.use { it.readBytes() }
        val jpegMagic = bytes.size > 3 &&
            (bytes[0].toInt() and 0xFF) == 0xFF &&
            (bytes[1].toInt() and 0xFF) == 0xD8
        Log.i(TAG, "酷狗封面响应: code=$code, type=$type, bytes=${bytes.size}, jpeg=$jpegMagic")
        code == 200 && jpegMagic
    } catch (t: Throwable) {
        Log.w(TAG, "酷狗封面下载失败: ${t.message}", t)
        false
    }
}
