package com.luckylearning.windtone.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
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
                    header = {
                        androidx.compose.foundation.layout.Column { tools() }
                    },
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

    @Test
    fun savedActionsStayOnOneLineOnANarrowPhone() {
        compose.setContent {
            MusicPlayerTheme {
                Box(Modifier.width(320.dp).height(640.dp)) {
                    SheetDetailPane(
                        sheet = OnlineSonglists.Sheet(
                            "kw",
                            "1",
                            "开口即惊艳！好评如潮的神仙歌曲",
                            author = "夏末·微凉",
                            total = 261,
                            playCount = "344.1万",
                            desc = "有些歌曲很容易走进大众的口味之中。",
                        ),
                        tracks = (1..40).map { track(it) },
                        loading = false,
                        error = null,
                        saving = false,
                        saved = true,
                        songTotal = 261,
                        onPlay = { _, _ -> },
                        onFavorite = {},
                        onSaveToList = {},
                        onUnsave = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("在列表中搜索").assertIsDisplayed()
        compose.onNodeWithText("多选").assertIsDisplayed()
        listOf("播放全部", "更新", "取消收进").forEach { label ->
            val node = compose.onNodeWithText(label).fetchSemanticsNode()
            val heightDp = node.size.height / 2f
            assertTrue("$label 被拆成了两行，高度 ${heightDp}dp", heightDp <= 48f)
            assertTrue(
                "$label 超出 320dp 窄屏 right=${node.boundsInRoot.right}",
                node.boundsInRoot.right <= 320f * 2f + 1f,
            )
            assertTrue("$label 左边被裁掉", node.boundsInRoot.left >= 0f)
        }
        val searchTop = compose.onNodeWithText("在列表中搜索").fetchSemanticsNode().boundsInRoot.top
        val selectTop = compose.onNodeWithText("多选").fetchSemanticsNode().boundsInRoot.top
        assertTrue(
            "多选应该和搜索同一行 search=$searchTop select=$selectTop",
            kotlin.math.abs(searchTop - selectTop) < 40f,
        )
    }

    @Test
    fun saveToListStaysOnOneLine() {
        compose.setContent {
            MusicPlayerTheme {
                Box(Modifier.width(320.dp).height(480.dp)) {
                    SheetDetailPane(
                        sheet = OnlineSonglists.Sheet("kw", "1", "夏日"),
                        tracks = listOf(track(1)),
                        loading = false,
                        error = null,
                        saving = false,
                        saved = false,
                        onPlay = { _, _ -> },
                        onFavorite = {},
                        onSaveToList = {},
                    )
                }
            }
        }
        val node = compose.onNodeWithText("收进我的列表").fetchSemanticsNode()
        val heightDp = node.size.height / 2f
        assertTrue("收进我的列表被拆成了两行，高度 ${heightDp}dp", heightDp <= 48f)
        assertTrue(node.boundsInRoot.right <= 320f * 2f + 1f)
    }

    @Test
    fun partialAndSavingProgressAreVisible() {
        compose.setContent {
            MusicPlayerTheme {
                Box(Modifier.width(360.dp).height(640.dp)) {
                    SheetDetailPane(
                        sheet = OnlineSonglists.Sheet("wy", "1", "大歌单"),
                        tracks = (1..3).map { track(it) },
                        loading = false,
                        error = null,
                        saving = true,
                        saved = false,
                        partial = true,
                        savingCollected = 5,
                        songTotal = 100,
                        onPlay = { _, _ -> },
                        onFavorite = {},
                        onSaveToList = {},
                    )
                }
            }
        }
        compose.onNodeWithText("保存中 5 首…").assertIsDisplayed()
        compose.onNodeWithText("部分曲目未加载，下拉可刷新重试。").assertIsDisplayed()
    }

    @Test
    fun boardPlayAllStaysOnOneLine() {
        compose.setContent {
            MusicPlayerTheme {
                Box(Modifier.width(320.dp).height(480.dp)) {
                    BoardDetail(
                        title = "热歌榜",
                        tracks = (1..40).map { track(it) },
                        loading = false,
                        error = null,
                        onPlay = { _, _ -> },
                        onFavorite = {},
                    )
                }
            }
        }
        val play = compose.onNodeWithText("播放全部").fetchSemanticsNode()
        assertTrue(play.size.height / 2f <= 48f)
        val searchTop = compose.onNodeWithText("在列表中搜索").fetchSemanticsNode().boundsInRoot.top
        val selectTop = compose.onNodeWithText("多选").fetchSemanticsNode().boundsInRoot.top
        assertTrue(kotlin.math.abs(searchTop - selectTop) < 40f)
    }

    @Test
    fun listToolsLiveInsideTheHeaderCardAndShufflePlaysVisibleList() {
        var played: List<OnlineTrack> = emptyList()
        var playedIndex = -1
        compose.setContent {
            MusicPlayerTheme {
                Box(Modifier.width(360.dp).height(820.dp)) {
                    SheetDetailPane(
                        sheet = OnlineSonglists.Sheet("kw", "1", "热歌合集", author = "测试", total = 40),
                        tracks = (1..40).map { track(it) },
                        loading = false,
                        error = null,
                        saving = false,
                        onPlay = { list, index ->
                            played = list
                            playedIndex = index
                        },
                        onFavorite = {},
                        onSaveToList = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        // 搜索 / 多选 / 排序 / 分组 / 定位全部收进卡片：位于卡片操作之下、曲目列表之上
        val saveBottom = compose.onNodeWithText("收进我的列表").fetchSemanticsNode().boundsInRoot.bottom
        val searchTop = compose.onNodeWithText("在列表中搜索").fetchSemanticsNode().boundsInRoot.top
        val selectTop = compose.onNodeWithText("多选").fetchSemanticsNode().boundsInRoot.top
        val sortTop = compose.onNodeWithText("平台顺序").fetchSemanticsNode().boundsInRoot.top
        val locateTop = compose.onNodeWithText("定位当前").fetchSemanticsNode().boundsInRoot.top
        val firstTrackTop = compose.onNodeWithText("歌 1").fetchSemanticsNode().boundsInRoot.top
        assertTrue("搜索应在卡片操作之下 save=$saveBottom search=$searchTop", searchTop > saveBottom)
        assertTrue("搜索与多选同一行 search=$searchTop select=$selectTop", kotlin.math.abs(searchTop - selectTop) < 40f)
        assertTrue("排序在搜索行之下 sort=$sortTop search=$searchTop", sortTop > searchTop)
        assertTrue("定位当前与排序同一行 sort=$sortTop locate=$locateTop", kotlin.math.abs(sortTop - locateTop) < 40f)
        assertTrue("工具应在曲目列表之上 tools=$sortTop track=$firstTrackTop", firstTrackTop > sortTop)

        // 随机播放挪进卡片操作行：点击后播放的是当前可见的 40 首（打乱顺序）
        compose.onNodeWithText("随机播放").performClick()
        assertEquals(40, played.size)
        assertEquals(0, playedIndex)
        assertEquals((1..40).map { it.toString() }.toSet(), played.map { it.songId }.toSet())

        // 排序下拉默认停在平台顺序，切到按歌手后胶囊文案跟着变
        compose.onNodeWithText("平台顺序").performClick()
        compose.onNodeWithText("按歌手").performClick()
        compose.onNodeWithText("按歌手").assertIsDisplayed()
        compose.onNodeWithText("平台顺序").assertDoesNotExist()
    }

    private fun track(id: Int) = OnlineTrack(
        sourceId = "kw",
        songId = id.toString(),
        title = "歌 $id",
        artist = "歌手",
    )
}
