package com.luckylearning.windtone.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 下载目录列表的纯规则：文件名剥离身份哈希、音频后缀识别。 */
class DownloadedSongsTest {

    @Test
    fun `展示名去掉扩展名与身份哈希`() {
        assertEquals("晴天", DownloadedSongs.displayTitle("晴天-4e5a647a.mp3"))
        assertEquals("Hello - Adele", DownloadedSongs.displayTitle("Hello - Adele-0A1B2C3D.flac"))
        assertEquals("本地文件", DownloadedSongs.displayTitle("本地文件.lrc"))
    }

    @Test
    fun `普通文件名不被误删`() {
        assertEquals("abc-def", DownloadedSongs.displayTitle("abc-def.mp3"))
        assertEquals("abc-1234567", DownloadedSongs.displayTitle("abc-1234567.mp3"))
    }

    @Test
    fun `音频按 mime 或后缀识别`() {
        assertTrue(DownloadedSongs.isAudio("a.MP3", "application/octet-stream"))
        assertTrue(DownloadedSongs.isAudio("a.unknown", "audio/flac"))
        assertTrue(DownloadedSongs.isAudio("a.opus", ""))
        assertFalse(DownloadedSongs.isAudio("cover.jpg", "image/jpeg"))
        assertFalse(DownloadedSongs.isAudio("lyrics.lrc", "text/plain"))
    }

    // ---- 扫描结果与缓存的合成：治「数量在 0 和 xx 首之间来回跳」 ----

    private fun resolve(
        tree: String = "tree://a",
        cachedTree: String? = "tree://a",
        cached: List<String> = listOf("a", "b"),
        scanned: List<String>? = null,
        generationChanged: Boolean = false,
    ) = DownloadedSongs.ScanPolicy.resolve(tree, cachedTree, cached, scanned, generationChanged)

    @Test
    fun `扫描失败时沿用同目录的上一次结果`() {
        val out = resolve(scanned = null)
        assertEquals(listOf("a", "b"), out.songs)
        assertFalse("失败结果不能写缓存，否则下一次也读到空", out.cacheable)
    }

    @Test
    fun `扫描失败且换了目录则回退空列表`() {
        val out = resolve(tree = "tree://b", cachedTree = "tree://a", scanned = null)
        assertTrue(out.songs.isEmpty())
        assertFalse(out.cacheable)
    }

    @Test
    fun `扫描成功照常写缓存`() {
        val out = resolve(scanned = listOf("a", "b", "c"))
        assertEquals(listOf("a", "b", "c"), out.songs)
        assertTrue(out.cacheable)
    }

    @Test
    fun `扫描期间目录被改动则结果不写缓存`() {
        // invalidate 之后才扫完的旧快照不能盖住刚存进去的新文件
        val out = resolve(scanned = listOf("a"), generationChanged = true)
        assertEquals(listOf("a"), out.songs)
        assertFalse(out.cacheable)
    }

    @Test
    fun `目录真的空也照常写缓存`() {
        val out = resolve(scanned = emptyList())
        assertTrue(out.songs.isEmpty())
        assertTrue("空目录是有效结果，不是失败", out.cacheable)
    }
}
