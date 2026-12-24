package com.luckylearning.windtone.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 语音点歌的本地曲库排序：歌手 + 歌名双命中优先、只给歌手、整句「X的Y」拆分、别名歌手。
 */
class VoiceSearchTest {

    private data class Track(val title: String, val artist: String)

    private val library = listOf(
        Track("稻香", "周杰伦"),
        Track("稻香", "翻唱歌手"),
        Track("晴天", "周杰伦"),
        Track("夜曲", "周杰伦"),
        Track("七里香", "周杰伦"),
        Track("青花瓷", "周杰伦、费玉清"),
        Track("夜的第七章", "周杰伦"),
        Track("我的歌声里", "曲婉婷"),
        Track("一路向北", "周杰伦"),
    )

    private fun rank(keyword: String?, artist: String? = null): List<Track> =
        VoiceSearch.rank(library, keyword, artist, Track::title, Track::artist)

    @Test
    fun `歌名与歌手都命中时原唱排在翻唱前面`() {
        val hits = rank("稻香", "周杰伦")
        assertEquals(2, hits.size)
        assertEquals("稻香", hits[0].title)
        assertEquals("周杰伦", hits[0].artist)
        assertEquals("翻唱歌手", hits[1].artist)
    }

    @Test
    fun `只给歌名时命中同名歌曲并保持曲库顺序`() {
        val hits = rank("稻香")
        assertEquals(listOf("周杰伦", "翻唱歌手"), hits.map { it.artist })
    }

    @Test
    fun `只给歌手时返回该歌手的全部歌曲`() {
        val hits = rank(null, "周杰伦")
        // 完整等于歌手的排在「多歌手标签（周杰伦、费玉清）」之前
        assertEquals(
            listOf("稻香", "晴天", "夜曲", "七里香", "夜的第七章", "一路向北", "青花瓷"),
            hits.map { it.title },
        )
    }

    @Test
    fun `多歌手标签可以按拆分后的歌手名命中`() {
        val hits = rank(null, "费玉清")
        assertEquals(listOf("青花瓷"), hits.map { it.title })
    }

    @Test
    fun `关键词本身就是歌手名时按歌手返回`() {
        val hits = rank("周杰伦")
        assertEquals(7, hits.size)
        assertTrue(hits.all { it.artist.contains("周杰伦") })
    }

    @Test
    fun `整句 X的Y 会先拆成歌手与歌名`() {
        val hits = rank("周杰伦的稻香")
        assertEquals("稻香", hits.first().title)
        assertEquals("周杰伦", hits.first().artist)
        assertEquals(2, hits.size)
    }

    @Test
    fun `歌名本身带 的 时不会拆错`() {
        assertEquals("夜的第七章", rank("夜的第七章").first().title)
        assertEquals("我的歌声里", rank("我的歌声里").first().title)
        assertEquals("一路向北", rank("一路向北").first().title)
    }

    @Test
    fun `空格分隔的歌手与歌名也能正确排序`() {
        val a = rank("周杰伦 稻香")
        assertEquals("稻香", a.first().title)
        assertEquals("周杰伦", a.first().artist)

        // 顺序反过来（「稻香 周杰伦」）也应命中
        val b = rank("稻香 周杰伦")
        assertEquals("稻香", b.first().title)
        assertEquals("周杰伦", b.first().artist)
    }

    @Test
    fun `关键词与歌手字段相同不会重复约束`() {
        val hits = rank("周杰伦", "周杰伦")
        assertEquals(7, hits.size)
    }

    @Test
    fun `归一化忽略空格与中英文标点`() {
        assertEquals("稻香", rank("  稻香 ").first().title)
        assertEquals("稻香", rank("《稻香》").first().title)
        assertEquals("周杰伦", rank("周 杰 伦").first().artist)
    }

    @Test
    fun `空查询与无命中返回空列表`() {
        assertTrue(rank(null).isEmpty())
        assertTrue(rank("  ").isEmpty())
        assertTrue(rank("不存在的歌曲").isEmpty())
        assertTrue(rank(null, "不存在歌手").isEmpty())
    }
}
