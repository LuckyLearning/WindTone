package com.luckylearning.windtone.ui

import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 「我的收藏」下载入口回归：
 *  - 有下载回调时才显示「多选 / 下载全部」，其它虚拟列表（最近播放等）不显示；
 *  - 下载全部把整份收藏交给下载解析；
 *  - 多选态点歌勾选、全选 / 反选、下载所选只交选中的歌，完成后回到默认工具条；
 *  - 已离线保存的在线曲在行内标「已下载」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-w360dp-h900dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FavoritesDownloadTest {

    @get:Rule
    val compose = createComposeRule()

    private fun localSong() = Song(
        id = 1L,
        uri = Uri.parse("content://media/external/audio/media/1"),
        title = "本地收藏",
        artist = "本地歌手",
        album = "本地专辑",
        durationMs = 180_000L,
        displayName = "本地收藏.mp3",
        source = SongSource.MEDIA_STORE,
    )

    private fun onlineSong(id: String = "228908", title: String = "在线收藏") = Song(
        id = id.hashCode().toLong(),
        uri = Uri.parse("lx:kw:$id"),
        title = title,
        artist = "在线歌手",
        album = "在线专辑",
        durationMs = 200_000L,
        displayName = title,
        source = SongSource.ONLINE,
    )

    private fun render(
        songs: List<Song>,
        onDownload: ((List<Song>) -> Unit)?,
        offlineKeys: Set<String> = emptySet(),
    ) {
        compose.setContent {
            MusicPlayerTheme {
                MyListDetailPane(
                    songs = songs,
                    loading = false,
                    favoriteKeys = songs.map { it.stableKey }.toSet(),
                    onPlay = {},
                    onFavorite = {},
                    onDownload = onDownload,
                    offlineKeys = offlineKeys,
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun downloadAllPassesWholeFavoritesList() {
        val songs = listOf(localSong(), onlineSong())
        val got = mutableListOf<List<Song>>()
        render(songs, onDownload = { got += it })

        compose.onNodeWithText("多选").assertIsDisplayed()
        compose.onNodeWithText("下载全部").assertIsDisplayed().performClick()
        compose.waitForIdle()

        assertEquals(listOf("本地收藏", "在线收藏"), got.single().map { it.title })
    }

    @Test
    fun multiSelectDownloadsOnlyCheckedSongsAndExitsSelecting() {
        val songs = listOf(localSong(), onlineSong())
        val got = mutableListOf<List<Song>>()
        render(songs, onDownload = { got += it })

        compose.onNodeWithText("多选").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("已选 0 首").assertIsDisplayed()
        // 未选任何歌时「下载所选」不可用；先勾一首在线歌
        compose.onNodeWithText("在线收藏").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("已选 1 首").assertIsDisplayed()
        compose.onNodeWithText("下载所选").performClick()
        compose.waitForIdle()

        assertEquals(listOf("在线收藏"), got.single().map { it.title })
        // 下载后退出多选，工具条回到默认的「多选 / 下载全部」
        compose.onNodeWithText("下载全部").assertIsDisplayed()
        compose.onNodeWithText("已选 1 首").assertDoesNotExist()
    }

    @Test
    fun selectAllAndInvertUpdateSelectedCount() {
        val songs = listOf(localSong(), onlineSong("1", "在线甲"), onlineSong("2", "在线乙"))
        render(songs, onDownload = {})

        compose.onNodeWithText("多选").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("全选").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("已选 3 首").assertIsDisplayed()

        compose.onNodeWithText("反选").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("已选 0 首").assertIsDisplayed()

        compose.onNodeWithText("完成").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("下载全部").assertIsDisplayed()
    }

    @Test
    fun noDownloadCallbackMeansNoDownloadTools() {
        render(listOf(localSong()), null)

        compose.onNodeWithText("下载全部").assertDoesNotExist()
        compose.onNodeWithText("多选").assertDoesNotExist()
    }

    @Test
    fun offlineTrackShowsDownloadedBadge() {
        val online = onlineSong()
        render(listOf(online), onDownload = {}, offlineKeys = setOf(online.stableKey))

        compose.onNodeWithText("已下载").assertIsDisplayed()
    }
}
