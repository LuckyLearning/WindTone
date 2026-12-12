package com.luckylearning.windtone.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 在线歌单 / 榜单详情共用 [OnlineTrackDetail]。
 * 不超过 30 首时不该出现歌单内搜索，但多选必须还能用。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-w360dp-h900dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OnlineTrackDetailTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun shortListCanMultiSelectWithoutASearchField() {
        val added = mutableListOf<String>()
        val favored = mutableListOf<String>()
        compose.setContent {
            val listState = rememberLazyListState()
            MusicPlayerTheme {
                OnlineTrackDetail(
                    tracks = (1..3).map { track(it) },
                    loading = false,
                    error = null,
                    loadingMore = false,
                    hasMore = false,
                    morePaused = false,
                    listState = listState,
                    scrollGen = 0,
                    scrolledGen = 0,
                    onScrolled = {},
                    onRetry = {},
                    onNearEnd = {},
                    onResumeAuto = {},
                    favoriteKeys = emptySet(),
                    onPlay = { _, _ -> },
                    onFavorite = {},
                    onPlayNext = {},
                    onAddToPlaylist = {},
                    onBatchFavorite = { chosen -> favored += chosen.map { it.songId } },
                    onBatchAdd = { chosen -> added += chosen.map { it.songId } },
                    header = {},
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        compose.onNodeWithText("多选").assertIsDisplayed()
        compose.onNodeWithText("在列表中搜索").assertDoesNotExist()
        compose.onNodeWithText("多选").performClick()
        compose.onNodeWithText("歌 2").performClick()
        compose.onNodeWithText("已选 1 首").assertIsDisplayed()
        compose.onNodeWithText("收藏").assertIsDisplayed()
        compose.onNodeWithText("加入列表").performClick()
        assertEquals(listOf("2"), added)
        compose.onNodeWithText("多选").performClick()
        compose.onNodeWithText("歌 1").performClick()
        compose.onNodeWithText("歌 3").performClick()
        compose.onNodeWithText("收藏").performClick()
        assertEquals(listOf("1", "3"), favored)
    }

    @Test
    fun shortDescriptionDoesNotShowExpandUntilItIsTruncated() {
        compose.setContent {
            MusicPlayerTheme {
                SheetDetailPane(
                    sheet = OnlineSonglists.Sheet("kw", "1", "夏日", desc = "一句简介"),
                    tracks = listOf(track(1)),
                    loading = false,
                    error = null,
                    saving = false,
                    onPlay = { _, _ -> },
                    onFavorite = {},
                    onSaveToList = {},
                )
            }
        }
        compose.onNodeWithText("一句简介").assertIsDisplayed()
        compose.onNodeWithText("展开简介").assertDoesNotExist()
    }

    @Test
    fun longDescriptionOffersExpand() {
        val desc = "这是一段需要折行的简介。".repeat(40)
        compose.setContent {
            MusicPlayerTheme {
                SheetDetailPane(
                    sheet = OnlineSonglists.Sheet("kw", "1", "夏日", desc = desc),
                    tracks = listOf(track(1)),
                    loading = false,
                    error = null,
                    saving = false,
                    onPlay = { _, _ -> },
                    onFavorite = {},
                    onSaveToList = {},
                )
            }
        }
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText("展开简介").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("展开简介").assertIsDisplayed()
    }

    private fun track(id: Int) = OnlineTrack(
        sourceId = "kw",
        songId = id.toString(),
        title = "歌 $id",
        artist = "歌手",
    )
}
