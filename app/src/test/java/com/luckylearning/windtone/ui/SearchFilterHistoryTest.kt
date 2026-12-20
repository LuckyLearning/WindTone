package com.luckylearning.windtone.ui

import android.net.Uri
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import com.luckylearning.windtone.data.online.BuiltInSearch
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 搜索页两处交互回归：
 *  1. 平台筛选即时生效——选中某个平台只显示该平台的结果，不再要求再点一次搜索；
 *  2. 搜索历史点按 = 重搜，长按 = 删除（词尾不再挂容易误触的 ×）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-w360dp-h900dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SearchFilterHistoryTest {

    @get:Rule
    val compose = createComposeRule()

    private fun track(source: String, id: String, title: String) =
        OnlineTrack(sourceId = source, songId = id, title = title, artist = "测试歌手")

    private fun results(): List<BuiltInSearch.Result> = listOf(
        BuiltInSearch.Result("kw", listOf(track("kw", "1", "酷我结果甲"))),
        BuiltInSearch.Result("kg", listOf(track("kg", "2", "酷狗结果乙"))),
    )

    private fun localSong() = Song(
        id = 1L,
        uri = Uri.parse("content://media/external/audio/media/1"),
        title = "本地晴天",
        artist = "本地歌手",
        album = "本地专辑",
        durationMs = 80_000L,
        sizeBytes = 1_920_000L,
        displayName = "本地晴天.mp3",
        path = "/storage/emulated/0/Music/本地晴天.mp3",
        source = SongSource.MEDIA_STORE,
    )

    @Test
    fun selectedPlatformFiltersTheAlreadyLoadedResultsWithoutReSearching() {
        var selected by mutableStateOf("all")
        compose.setContent {
            MusicPlayerTheme {
                SearchBody(
                    listState = rememberLazyListState(),
                    keyword = "晴天",
                    onKeyword = {},
                    searching = false,
                    onSearch = {},
                    selectedSource = selected,
                    onSelectSource = {},
                    searched = true,
                    results = results(),
                    loadingMore = emptyMap(),
                    onLoadMore = {},
                    onPlay = { _, _ -> },
                    onFavorite = {},
                )
            }
        }
        compose.waitForIdle()
        // 「全部」：两家结果都在
        compose.onNodeWithText("酷我结果甲").assertIsDisplayed()
        compose.onNodeWithText("酷狗结果乙").assertIsDisplayed()

        selected = "kg"
        compose.waitForIdle()
        // 只选酷狗：酷我结果被过滤掉，无需重新发起搜索
        compose.onNodeWithText("酷狗结果乙").assertIsDisplayed()
        compose.onNodeWithText("酷我结果甲").assertDoesNotExist()

        selected = "kw"
        compose.waitForIdle()
        compose.onNodeWithText("酷我结果甲").assertIsDisplayed()
        compose.onNodeWithText("酷狗结果乙").assertDoesNotExist()
    }

    @Test
    fun selectingLocalHidesOnlineResultsAndShowsLocalHits() {
        var selected by mutableStateOf("all")
        compose.setContent {
            MusicPlayerTheme {
                SearchBody(
                    listState = rememberLazyListState(),
                    keyword = "晴天",
                    onKeyword = {},
                    searching = false,
                    onSearch = {},
                    selectedSource = selected,
                    onSelectSource = {},
                    searched = true,
                    results = results(),
                    loadingMore = emptyMap(),
                    onLoadMore = {},
                    localSongs = listOf(localSong()),
                    onPlay = { _, _ -> },
                    onFavorite = {},
                )
            }
        }
        // 本地命中在防抖 + 后台线程里算，等它出来
        compose.waitUntil(3_000L) {
            compose.onAllNodesWithText("本地晴天").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("本地晴天").assertExists()
        compose.onNodeWithText("酷我结果甲").assertExists()

        selected = "local"
        compose.waitForIdle()
        compose.onNodeWithText("本地晴天").assertIsDisplayed()
        compose.onNodeWithText("酷我结果甲").assertDoesNotExist()
        compose.onNodeWithText("酷狗结果乙").assertDoesNotExist()
    }

    @Test
    fun historyTapSearchesAndLongPressDeletes() {
        val picked = mutableListOf<String>()
        val deleted = mutableListOf<String>()
        compose.setContent {
            MusicPlayerTheme {
                SearchHistoryRow(
                    history = listOf("周杰伦", "晴天"),
                    onPick = { picked += it },
                    onDelete = { deleted += it },
                    onClear = {},
                )
            }
        }
        compose.waitForIdle()
        // 点按（哪怕点在词尾附近）= 搜索，不会被误判成删除
        compose.onNodeWithText("周杰伦").performClick()
        assertEquals(listOf("周杰伦"), picked)
        assertTrue(deleted.isEmpty())

        // 长按才是删除
        compose.onNodeWithText("周杰伦").performTouchInput { longClick() }
        assertEquals(listOf("周杰伦"), deleted)
        assertEquals(listOf("周杰伦"), picked)
    }
}
