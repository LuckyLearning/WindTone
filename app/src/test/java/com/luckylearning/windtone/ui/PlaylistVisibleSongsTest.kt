package com.luckylearning.windtone.ui

import android.net.Uri
import com.luckylearning.windtone.data.PinyinIndex
import com.luckylearning.windtone.data.model.Song
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 歌单详情列表投影（[playlistVisibleSongs]）的回归：
 * 搜索必须与曲库主列表同一口径（文本 + 全拼 + 首字母），排序只做只读投影。
 */
@RunWith(RobolectricTestRunner::class)
class PlaylistVisibleSongsTest {

    private var seq = 0

    private fun song(
        title: String,
        artist: String? = "陈屿",
        album: String? = "退潮",
        dbId: Long = 0L,
    ) = Song(
        id = (seq++).toLong(),
        uri = Uri.parse("content://media/external/audio/media/$seq"),
        title = title,
        artist = artist,
        album = album,
        displayName = "$title.flac",
        dbId = dbId,
    )

    @Before
    fun setUp() {
        PinyinIndex.build(emptyList())
    }

    @After
    fun tearDown() {
        PinyinIndex.build(emptyList())
    }

    @Test
    fun `手动顺序下空查询保持原顺序`() {
        val songs = listOf(song("晴天", dbId = 1), song("海阔天空", dbId = 2))
        val out = playlistVisibleSongs(songs, "  ", PlaylistSort.MANUAL, emptyMap())
        assertEquals(listOf("晴天", "海阔天空"), out.map { it.title })
    }

    @Test
    fun `歌单内搜索命中全拼`() {
        val songs = listOf(
            song("海阔天空", artist = "信乐团", dbId = 1),
            song("晴天", artist = "周杰伦", dbId = 2),
        )
        PinyinIndex.build(songs)
        val out = playlistVisibleSongs(songs, "haikuotiankong", PlaylistSort.MANUAL, emptyMap())
        assertEquals(listOf("海阔天空"), out.map { it.title })
    }

    @Test
    fun `歌单内搜索命中首字母`() {
        val songs = listOf(
            song("海阔天空", artist = "信乐团", dbId = 1),
            song("晴天", artist = "周杰伦", dbId = 2),
        )
        PinyinIndex.build(songs)
        val out = playlistVisibleSongs(songs, "hktk", PlaylistSort.MANUAL, emptyMap())
        assertEquals(listOf("海阔天空"), out.map { it.title })
    }

    @Test
    fun `歌单内搜索仍命中标题歌手与专辑文本`() {
        val songs = listOf(
            song("无题", artist = "周杰伦", album = "叶惠美", dbId = 1),
            song("晴天", artist = "周杰伦", album = "叶惠美", dbId = 2),
        )
        PinyinIndex.build(songs)
        assertEquals(
            listOf("晴天"),
            playlistVisibleSongs(songs, "晴天", PlaylistSort.MANUAL, emptyMap()).map { it.title },
        )
        assertEquals(
            listOf("无题", "晴天"),
            playlistVisibleSongs(songs, "周杰伦", PlaylistSort.MANUAL, emptyMap()).map { it.title },
        )
    }

    @Test
    fun `按添加时间排序时新加入的在前`() {
        val a = song("A", dbId = 10)
        val b = song("B", dbId = 11)
        val c = song("C", dbId = 12)
        val addedAt = mapOf(10L to 100L, 11L to 300L, 12L to 200L)
        val out = playlistVisibleSongs(listOf(a, b, c), "", PlaylistSort.ADDED, addedAt)
        assertEquals(listOf("B", "C", "A"), out.map { it.title })
    }

    @Test
    fun `按歌手排序时先歌手后标题`() {
        val a = song("Zed", artist = "beta", dbId = 1)
        val b = song("Apple", artist = "alpha", dbId = 2)
        val c = song("Banana", artist = "alpha", dbId = 3)
        val out = playlistVisibleSongs(listOf(a, b, c), "", PlaylistSort.ARTIST, emptyMap())
        assertEquals(listOf("Apple", "Banana", "Zed"), out.map { it.title })
    }

    @Test
    fun `搜索叠加排序时先过滤再排序`() {
        val a = song("Alpha", artist = "周杰伦", dbId = 1)
        val b = song("Beta", artist = "周杰伦", dbId = 2)
        val c = song("Gamma", artist = "林俊杰", dbId = 3)
        PinyinIndex.build(listOf(a, b, c))
        val addedAt = mapOf(1L to 100L, 2L to 200L, 3L to 300L)
        val out = playlistVisibleSongs(listOf(a, b, c), "zjl", PlaylistSort.ADDED, addedAt)
        assertEquals(listOf("Beta", "Alpha"), out.map { it.title })
    }
}
