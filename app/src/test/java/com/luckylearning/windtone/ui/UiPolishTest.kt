package com.luckylearning.windtone.ui

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.data.LibraryFormatFilter
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.lyrics.Lyrics
import com.luckylearning.windtone.state.LibraryUiState
import com.luckylearning.windtone.state.LibraryView
import com.luckylearning.windtone.state.PlaybackProgress
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * UI 打磨批次的交互回归（Robolectric + Compose）：
 *  1. 歌曲行「当前播放」小标识：正在播放 / 已暂停 / 非当前曲三种态；
 *  2. 分组视图与歌曲列表的空结果态都给出**一键清除**出口（清除搜索 / 清除格式筛选）；
 *  3. 无歌词面板保留「搜索歌词」入口（手机为文字按钮，车机为主按钮，文案一致）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UiPolishTest {

    @get:Rule
    val compose = createComposeRule()

    private val ctx: Context = ApplicationProvider.getApplicationContext()

    private fun song(id: Long = 1, title: String = "晴天") = Song(
        id = id,
        uri = Uri.parse("content://media/local/$id.flac"),
        title = title,
        artist = "周杰伦",
        album = "叶惠美",
    )

    // ---------------------------------------------------------------- 正在播放标识

    @Test
    fun 当前曲正在播放时显示动态标识_暂停时改为已暂停() {
        val playing = mutableStateOf(true)
        compose.setContent {
            MusicPlayerTheme {
                SongRow(
                    song = song(),
                    isCurrent = true,
                    isPlaying = playing.value,
                    onClick = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("正在播放").assertExists()

        playing.value = false
        compose.waitForIdle()
        compose.onNodeWithContentDescription("已暂停").assertExists()
    }

    @Test
    fun 非当前曲不显示播放标识() {
        compose.setContent {
            MusicPlayerTheme {
                SongRow(
                    song = song(title = "七里香"),
                    isCurrent = false,
                    isPlaying = true,
                    onClick = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("七里香").assertExists()
        assertEquals(
            0,
            compose.onAllNodesWithContentDescriptionCount("正在播放"),
        )
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule
        .onAllNodesWithContentDescriptionCount(value: String): Int =
        onAllNodes(androidx.compose.ui.test.hasContentDescription(value), useUnmergedTree = true)
            .fetchSemanticsNodes().size

    // ---------------------------------------------------------------- 空态一键清除

    @Test
    fun 分组视图搜索无结果时显示清除搜索并可点击() {
        var cleared = 0
        compose.setContent {
            MusicPlayerTheme {
                GroupListView(
                    library = LibraryUiState(
                        songs = listOf(song()),
                        groups = emptyList(),
                        query = "不存在的歌",
                        view = LibraryView.ALBUM,
                    ),
                    onOpen = {},
                    onClearQuery = { cleared++ },
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("没有匹配的结果").assertExists()
        compose.onNodeWithText("清除搜索").performClick()
        compose.waitForIdle()
        assertEquals(1, cleared)
    }

    @Test
    fun 分组视图格式筛选无结果时显示清除格式筛选并可点击() {
        var cleared = 0
        compose.setContent {
            MusicPlayerTheme {
                GroupListView(
                    library = LibraryUiState(
                        songs = listOf(song()),
                        groups = emptyList(),
                        query = "",
                        formatFilter = LibraryFormatFilter(losslessOnly = true),
                        view = LibraryView.ALBUM,
                    ),
                    onOpen = {},
                    onClearFormatFilter = { cleared++ },
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("当前格式筛选下没有歌曲").assertExists()
        compose.onNodeWithText("清除格式筛选").performClick()
        compose.waitForIdle()
        assertEquals(1, cleared)
    }

    // ---------------------------------------------------------------- 无歌词面板

    @Test
    fun 无歌词面板保留搜索歌词入口() {
        var searched = 0
        compose.setContent {
            MusicPlayerTheme {
                LyricsPane(
                    lyrics = Lyrics(),
                    loading = false,
                    progressState = mutableStateOf(PlaybackProgress()),
                    offsetMs = 0,
                    scale = 1f,
                    onSeekTo = {},
                    onSearchLyrics = { searched++ },
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("暂无歌词").assertExists()
        compose.onNodeWithText("搜索歌词").performClick()
        compose.waitForIdle()
        assertEquals(1, searched)
    }

    @Test
    fun 无歌词面板车机档仍提供搜索歌词按钮() {
        compose.setContent {
            MusicPlayerTheme {
                LyricsPane(
                    lyrics = Lyrics(),
                    loading = false,
                    progressState = mutableStateOf(PlaybackProgress()),
                    offsetMs = 0,
                    scale = 1f,
                    onSeekTo = {},
                    carMode = true,
                    onSearchLyrics = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("暂无歌词").assertExists()
        compose.onNodeWithText("搜索歌词").assertExists()
    }
}
