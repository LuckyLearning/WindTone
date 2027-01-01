package com.luckylearning.windtone.playback

import android.net.Uri
import com.luckylearning.windtone.data.db.PlayerStateEntity
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class PlaybackResumptionTest {

    private fun local(id: Long) = Song(
        id = id,
        uri = Uri.parse("content://media/$id"),
        title = "s$id",
        artist = null,
        album = null,
        durationMs = 180_000L,
        dbId = id,
    )

    @Test
    fun onlineSongUsesPendingUriNotIdentityScheme() {
        val song = Song(
            id = 0L,
            uri = Uri.parse("lx:kw:100"),
            title = "在线",
            artist = null,
            album = null,
            source = SongSource.ONLINE,
            dbId = 9L,
        )
        val item = PlaybackResumption.mediaItemFor(song)
        assertEquals("lx:kw:100", item.mediaId)
        assertEquals("lx-pending", item.localConfiguration?.uri?.scheme)
    }

    @Test
    fun aliyunSongUsesPendingUri() {
        val song = Song(
            id = 0L,
            uri = Uri.parse("https://cdn.example/a.mp3#ay=d1/f1"),
            title = "云盘",
            artist = null,
            album = null,
            source = SongSource.REMOTE,
        )
        val item = PlaybackResumption.mediaItemFor(song)
        assertTrue(item.mediaId.startsWith("aliyun:"))
        assertEquals("aliyun-pending", item.localConfiguration?.uri?.scheme)
    }

    @Test
    fun fromSongsKeepsQueueOrderIndexAndPosition() {
        val songs = listOf(local(1), local(2), local(3))
        val state = PlayerStateEntity(currentSongId = 2L, positionMs = 12_000L, shuffle = true, repeatMode = 2)
        val playlist = PlaybackResumption.fromSongs(songs, 2L, 12_000L, state)!!
        assertEquals(3, playlist.items.size)
        assertEquals(1, playlist.startIndex)
        assertEquals(12_000L, playlist.startPositionMs)
        assertTrue(playlist.shuffle)
        assertEquals(2, playlist.repeatMode)
    }

    @Test
    fun serviceDeclaresPlaybackResumption() {
        val text = listOf(
            File("src/main/java/com/luckylearning/windtone/playback/PlaybackService.kt"),
            File("app/src/main/java/com/luckylearning/windtone/playback/PlaybackService.kt"),
        ).first { it.isFile }.readText()
        assertTrue(text.contains("override fun onPlaybackResumption"))
        assertTrue(text.contains("engine.loadResumptionPlaylist()"))
    }
}
