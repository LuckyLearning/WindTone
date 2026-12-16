package com.luckylearning.windtone.ui

import android.net.Uri
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import com.luckylearning.windtone.data.online.source.OnlineTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
class OnlineDetailToolsTest {

    private fun track(
        source: String,
        id: String,
        title: String,
        artist: String,
        album: String? = null,
        vip: Boolean = false,
    ) = OnlineTrack(
        sourceId = source,
        songId = id,
        title = title,
        artist = artist,
        album = album,
        vip = vip,
    )

    private fun localSong(title: String, artist: String): Song = Song(
        id = 0L,
        uri = Uri.parse("content://music/$title-$artist"),
        title = title,
        artist = artist,
        album = null,
        displayName = title,
        source = SongSource.FILE,
    )

    @Test
    fun `搜索同时匹配歌名歌手与专辑且忽略大小写`() {
        val list = listOf(
            track("kw", "1", "Yellow", "Coldplay", "Parachutes"),
            track("kw", "2", "晴天", "周杰伦", "叶惠美"),
            track("kw", "3", "夜曲", "周杰伦", "十一月的萧邦"),
        )
        assertEquals(listOf("1"), filterOnlineTracks(list, "cold").map { it.songId })
        assertEquals(listOf("2"), filterOnlineTracks(list, "叶惠美").map { it.songId })
        assertEquals(list, filterOnlineTracks(list, "  "))
    }

    @Test
    fun `按歌手排序未知歌手沉底并保持稳定`() {
        val list = listOf(
            track("kw", "1", "b", ""),
            track("kw", "2", "z", "周杰伦"),
            track("kw", "3", "a", "周杰伦"),
            track("kw", "4", "c", "Adele"),
        )
        val sorted = sortOnlineTracks(list, OnlineDetailSort.ARTIST)
        assertEquals(listOf("4", "3", "2", "1"), sorted.map { it.songId })
        assertEquals(list, sortOnlineTracks(list, OnlineDetailSort.ORIGINAL))
    }

    @Test
    fun `按专辑排序未知专辑沉底`() {
        val list = listOf(
            track("kw", "1", "x", "A", null),
            track("kw", "2", "y", "B", "Zoo"),
            track("kw", "3", "z", "C", "Alpha"),
        )
        val sorted = sortOnlineTracks(list, OnlineDetailSort.ALBUM)
        assertEquals(listOf("3", "2", "1"), sorted.map { it.songId })
    }

    @Test
    fun `分组会聚拢同组曲目并插入组头且下标对应最终顺序`() {
        val list = listOf(
            track("kw", "1", "a", "B", "x"),
            track("kw", "2", "b", "A", "x"),
            track("kw", "3", "c", "B", "y"),
        )
        val ordered = arrangeOnlineTracks(list, "", OnlineDetailSort.ORIGINAL, OnlineDetailGroup.ARTIST)
        assertEquals(listOf("2", "1", "3"), ordered.map { it.songId })
        val entries = groupOnlineEntries(ordered, OnlineDetailGroup.ARTIST)
        assertEquals(5, entries.size)
        assertEquals("A", (entries[0] as OnlineDetailEntry.Header).label)
        val firstTrack = entries[1] as OnlineDetailEntry.Track
        assertEquals(0, firstTrack.index)
        assertEquals("2", firstTrack.track.songId)
        assertEquals("B", (entries[2] as OnlineDetailEntry.Header).label)
        assertEquals(1, (entries[3] as OnlineDetailEntry.Track).index)
        assertEquals("1", (entries[3] as OnlineDetailEntry.Track).track.songId)
        assertEquals(2, (entries[4] as OnlineDetailEntry.Track).index)
    }

    @Test
    fun `不分组时条目为纯曲目且下标连续`() {
        val list = listOf(track("kw", "1", "a", "A"), track("kw", "2", "b", "B"))
        val entries = groupOnlineEntries(list, OnlineDetailGroup.NONE)
        assertTrue(entries.all { it is OnlineDetailEntry.Track })
        assertEquals(listOf(0, 1), entries.map { (it as OnlineDetailEntry.Track).index })
    }

    @Test
    fun `分组排序过滤组合保持只读不改原列表`() {
        val list = mutableListOf(
            track("kw", "1", "b", "B", "z"),
            track("kw", "2", "a", "A", "y"),
            track("kw", "3", "c", "A", "x"),
        )
        val ordered = arrangeOnlineTracks(list, "", OnlineDetailSort.ARTIST, OnlineDetailGroup.ALBUM)
        assertEquals(listOf("3", "2", "1"), ordered.map { it.songId })
        assertEquals(listOf("1", "2", "3"), list.map { it.songId })
    }

    @Test
    fun `随机播放是同一组曲目的置换`() {
        val list = (1..20).map { track("kw", "$it", "t$it", "a$it") }
        val shuffled = shuffledOnlineTracks(list, Random(7))
        assertEquals(list.size, shuffled.size)
        assertEquals(list.map { it.stableKey }.toSet(), shuffled.map { it.stableKey }.toSet())
        assertNotEquals(list, shuffled)
        assertEquals(shuffledOnlineTracks(list, Random(7)), shuffled)
    }

    @Test
    fun `相似歌单关键词拆分多歌手去重并跳过未知`() {
        val list = listOf(
            track("kw", "1", "a", "周杰伦、方文山"),
            track("kw", "2", "b", "周杰伦"),
            track("kw", "3", "c", "未知歌手"),
            track("kw", "4", "d", ""),
            track("kw", "5", "e", "Adele / Coldplay"),
            track("kw", "6", "f", "Someone"),
        )
        assertEquals(listOf("周杰伦", "方文山", "Adele"), similarArtistKeywords(list))
    }

    @Test
    fun `跨平台替换按歌名和歌手匹配并忽略大小写与标点`() {
        val target = track("kw", "1", "Love Story", "Taylor Swift")
        assertTrue(sameTitleAndArtist("Love Story", "Taylor Swift", "love story!", "taylor swift"))
        assertTrue(sameTitleAndArtist("晴天", "周杰伦", "晴天", "周杰伦、杨瑞代"))
        assertFalse(sameTitleAndArtist("Love Story", "Taylor Swift", "Love Story", "Someone"))
        assertFalse(sameTitleAndArtist("晴天", "周杰伦", "晴天娃娃", "周杰伦"))
        assertTrue(sameTitleAndArtist("晴天", "未知歌手", "晴天", "周杰伦"))
        assertFalse(sameTitleAndArtist("晴天", "周杰伦", "晴天", ""))

        val results = listOf(
            track("tx", "9", "Love Story", "Taylor Swift"),
            track("kw", "1", "Love Story", "Taylor Swift"),
            track("wy", "2", "Love Story", "Taylor Swift"),
            track("wy", "3", "Love Story", "Other"),
            track("mg", "4", "Other Song", "Taylor Swift"),
        )
        // 同平台同 id 的 stableKey 与原曲相同，必须排除
        val online = replaceCandidatesFromOnline(target, results)
        assertEquals(listOf("lx:tx:9", "lx:wy:2"), online.map { it.stableKey })

        val locals = listOf(
            localSong("Love Story", "Taylor Swift"),
            localSong("Love Story", "Other"),
        )
        assertEquals(1, replaceCandidatesFromLocal(target, locals).size)
    }
}
