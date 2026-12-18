package com.luckylearning.windtone.data.online

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 「边播边存复用已缓存封面」的字节层验证。
 *
 * [OnlineCover.fetchBytesShared] 入口的短路是 `cachedBytes(url)?.let { return it }`：
 * 只要本文件的三条断言成立，就说明播放 / 列表下载过的封面在保存时会被直接取字节、
 * 不再走网络地址重新下载。真正下载发生在 [OnlineCover]，这里不发任何网络请求。
 *
 * byteCache 是 `android.util.LruCache`；项目的 `returnDefaultValues=true` 会让纯 JVM
 * 下它的 put/get 全是空操作，必须走 Robolectric 才能验证真实命中。
 */
@RunWith(RobolectricTestRunner::class)
class OnlineCoverCacheTest {

    @Before
    fun setUp() = OnlineCover.clearForTest()

    @Test
    fun cachedBytesAreReusedWithoutDownload() {
        val url = "https://y.gtimg.cn/music/photo_new/T002R300x300M000001abc.jpg"
        // looksLikeImage 要求至少 12 字节，样本补齐到阈值以上。
        val jpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
            0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01, 0x01, 0x00,
        )

        OnlineCover.rememberBytesForTest(url, jpeg)

        // fetchBytesShared 入口就是这次查询：命中即 return，不创建 inFlight、不占信号量。
        assertSame(jpeg, OnlineCover.cachedBytes(url))
    }

    @Test
    fun textUrlBytesAreNotServedAsCover() {
        val url = "https://img.example.com/cover.jpg"
        // 酷我 pic.web 的正文是纯文本 URL 或 HTML 错误页；这种字节绝不能内嵌进音频。
        val body = "https://img.example.com/real.jpg".toByteArray()

        OnlineCover.rememberBytesForTest(url, body)

        assertNull(OnlineCover.cachedBytes(url))
    }

    @Test
    fun normalizedUrlVariantsShareOneCacheEntry() {
        // 酷狗明文 http 会被归一到 https（见 OnlineCoverUrls.upgradeKnownCdn）；
        // 播放时按 http 存、保存时按 https 取也应命中同一份字节。
        val httpUrl = "http://img.kugou.com/album/500/abc.jpg"
        val httpsUrl = "https://img.kugou.com/album/500/abc.jpg"
        val jpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02, 0x03, 0x04,
            0x05, 0x06, 0x07, 0x08, 0x09, 0x0A, 0x0B, 0x0C,
        )

        OnlineCover.rememberBytesForTest(httpUrl, jpeg)

        val got = OnlineCover.cachedBytes(httpsUrl)
        assertArrayEquals(jpeg, got)
    }

    @Test
    fun skyDriverPictureTemplateResolvesToOneEntry() {
        // {size} 模板在归一化时替换为 480；带模板与已替换的地址必须命中同一份。
        val templated = "http://img.kugou.com/photo/{size}/xyz.jpg"
        val resolved = "https://img.kugou.com/photo/480/xyz.jpg"
        val png = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        )

        OnlineCover.rememberBytesForTest(templated, png)

        assertArrayEquals(png, OnlineCover.cachedBytes(resolved))
    }

    @Test
    fun sheetCoversUseASeparateDiskDirectoryAndCanBeCleared() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        OnlineCover.attach(context)
        OnlineCover.clearSheetDisk()
        val file = OnlineCover.sheetCoverFile("url:https://img.example/sheet.jpg@320")
        assertNotNull(file)
        assertEquals(OnlineCover.SHEET_DISK_DIR, file!!.parentFile?.name)
        val bmp = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        assertTrue(file.length() > 0)
        // 和歌曲封面目录不是同一个
        assertTrue(file.parentFile?.name != "covers")
        OnlineCover.clearSheetDisk()
        assertTrue(!file.exists())
    }

    @Test
    fun sheetDiskTrimDropsOldestFiles() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        OnlineCover.attach(context)
        OnlineCover.clearSheetDisk()
        val bmp = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        val files = (1..4).map { index ->
            val file = OnlineCover.sheetCoverFile("sheet-$index")!!
            file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            file.setLastModified(index.toLong() * 1_000)
            file
        }
        val total = files.sumOf { it.length() }
        OnlineCover.trimSheetDisk(limitBytes = total / 2)
        val left = files.count { it.exists() }
        assertTrue("超限后应删掉最老的文件，还剩 $left", left in 1..3)
        OnlineCover.clearSheetDisk()
    }

    @Test
    fun nonHttpUrlNeverHitsCache() {
        OnlineCover.rememberBytesForTest("not-a-url", byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        assertNull(OnlineCover.cachedBytes("not-a-url"))
    }

    @Test
    fun chunkedCoverExceedingCapAbortsAndClosesStream() {
        var closed = false
        val body = object : okhttp3.ResponseBody() {
            override fun contentType(): okhttp3.MediaType? = null
            override fun contentLength(): Long = -1L // chunked, unknown length
            override fun source(): okio.BufferedSource = okio.Buffer().apply {
                write(ByteArray(64 * 1024))
            }
            override fun close() {
                closed = true
                super.close()
            }
        }
        val response = okhttp3.Response.Builder()
            .request(okhttp3.Request.Builder().url("https://img.example.com/huge.jpg").build())
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body)
            .build()

        val got = OnlineCover.readCoverBytesCapped(response, "https://img.example.com/huge.jpg", limit = 16 * 1024)
        assertNull(got)
        assertTrue(closed)
    }
}
