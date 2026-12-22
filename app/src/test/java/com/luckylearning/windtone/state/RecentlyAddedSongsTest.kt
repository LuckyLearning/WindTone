package com.luckylearning.windtone.state

import android.net.Uri
import com.luckylearning.windtone.data.db.SongStateEntity
import com.luckylearning.windtone.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 首页「最近添加」与冷启动首帧「最近播放」纯函数：
 * [recentlyAddedSongs] 与 [recentSongsFromStates]。
 *
 * 钉住：按 dateAdded / lastPlayedAt 倒序、丢掉 0、尊重 limit、空库不崩，
 * 以及首帧最近播放只保留内存里已有的曲目。
 */
@RunWith(RobolectricTestRunner::class)
class RecentlyAddedSongsTest {

    private fun song(id: Long, title: String, dateAdded: Long) = Song(
        id = id,
        uri = Uri.parse("content://song/$id"),
        title = title,
        artist = "a",
        album = "b",
        durationMs = 1000L,
        dateAdded = dateAdded,
        dbId = id,
    )

    @Test
    fun sortsByDateAddedDescendingAndDropsZero() {
        val old = song(1, "旧", 100L)
        val mid = song(2, "中", 200L)
        val fresh = song(3, "新", 300L)
        val unknown = song(4, "未知", 0L)
        assertEquals(
            listOf(fresh, mid, old),
            recentlyAddedSongs(listOf(old, unknown, fresh, mid)),
        )
    }

    @Test
    fun respectsLimit() {
        val songs = (1L..5L).map { song(it, "g$it", it * 10) }
        assertEquals(
            listOf("g5", "g4", "g3"),
            recentlyAddedSongs(songs, limit = 3).map { it.title },
        )
    }

    @Test
    fun emptyOrNonPositiveLimit() {
        assertTrue(recentlyAddedSongs(emptyList()).isEmpty())
        assertTrue(recentlyAddedSongs(listOf(song(1, "x", 9L)), limit = 0).isEmpty())
    }

    @Test
    fun recentSongsFromStatesSortsByLastPlayedAndIgnoresUnknownIds() {
        val a = song(1, "A", 10L)
        val b = song(2, "B", 20L)
        val c = song(3, "C", 30L)
        val states = listOf(
            SongStateEntity(songId = 1, lastPlayedAt = 300L),
            SongStateEntity(songId = 2, lastPlayedAt = 0L),
            SongStateEntity(songId = 3, lastPlayedAt = 500L),
            SongStateEntity(songId = 99, lastPlayedAt = 900L), // 在线曲：不在内存曲库里
        )
        assertEquals(
            listOf(c, a),
            recentSongsFromStates(listOf(a, b, c), states),
        )
        assertEquals(
            listOf("C"),
            recentSongsFromStates(listOf(a, b, c), states, limit = 1).map { it.title },
        )
    }

    @Test
    fun recentSongsFromStatesHandlesEmptyInputs() {
        assertTrue(recentSongsFromStates(emptyList(), emptyList()).isEmpty())
        assertTrue(recentSongsFromStates(listOf(song(1, "x", 9L)), emptyList()).isEmpty())
        assertTrue(recentSongsFromStates(listOf(song(1, "x", 9L)), listOf(), limit = 0).isEmpty())
    }
}
