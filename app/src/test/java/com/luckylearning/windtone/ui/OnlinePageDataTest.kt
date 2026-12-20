package com.luckylearning.windtone.ui

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import com.luckylearning.windtone.data.online.OnlineTrackStore
import com.luckylearning.windtone.data.online.source.OnlineTrack
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 「我的收藏 / 自建歌单」→ 下载面板的曲目还原口径：
 *  - 本地曲忽略且不算失败（onlineCount = 0 时收藏页给「没有可下载的在线歌曲」）；
 *  - 在线曲优先取入库时归档的完整 OnlineTrack（含 raw，能直接取址）；
 *  - 只有展示字段的旧在线曲仍按 sourceId + songId 还原，不整单丢弃；
 *  - 身份键损坏的在线曲计入 skipped。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OnlinePageDataTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun localSong() = Song(
        id = 1L,
        uri = Uri.parse("content://media/external/audio/media/1"),
        title = "本地歌",
        artist = "本地歌手",
        album = "本地专辑",
        displayName = "本地歌.mp3",
        source = SongSource.MEDIA_STORE,
    )

    private fun onlineSong(source: String = "kw", id: String = "228908", title: String = "在线歌") = Song(
        id = (source + id).hashCode().toLong(),
        uri = Uri.parse("lx:$source:$id"),
        title = title,
        artist = "在线歌手",
        album = "在线专辑",
        durationMs = 200_000L,
        displayName = title,
        source = SongSource.ONLINE,
    )

    @Test
    fun `local songs are ignored and online songs use archived track with raw`() = runBlocking {
        val track = OnlineTrack(
            sourceId = "kw",
            songId = "228908",
            title = "在线歌",
            artist = "在线歌手",
            album = "在线专辑",
            durationMs = 200_000L,
            raw = """{"rid":"228908"}""",
        )
        OnlineTrackStore(context).put(track)

        val result = resolveDownloadTracks(
            context,
            listOf(localSong(), onlineSong(), onlineSong("wy", "186016", "另一首")),
        )

        assertEquals(2, result.onlineCount)
        assertEquals(2, result.tracks.size)
        assertEquals(0, result.skipped)
        assertEquals("""{"rid":"228908"}""", result.tracks[0].raw)
        // 没归档过的在线曲按基础字段还原，仍能走取址
        assertEquals("186016", result.tracks[1].songId)
        assertEquals("wy", result.tracks[1].sourceId)
        assertEquals("另一首", result.tracks[1].title)
    }

    @Test
    fun `local only list reports zero online count`() = runBlocking {
        val result = resolveDownloadTracks(context, listOf(localSong()))

        assertEquals(0, result.onlineCount)
        assertEquals(0, result.tracks.size)
        assertEquals(0, result.skipped)
    }

    @Test
    fun `online song with broken identity key counts as skipped`() = runBlocking {
        val broken = Song(
            id = 9L,
            uri = Uri.parse("lx:kw"),
            title = "坏键",
            artist = "在线歌手",
            album = "在线专辑",
            displayName = "坏键",
            source = SongSource.ONLINE,
        )

        val result = resolveDownloadTracks(context, listOf(broken))

        assertEquals(1, result.onlineCount)
        assertEquals(0, result.tracks.size)
        assertEquals(1, result.skipped)
    }
}
