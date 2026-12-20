package com.luckylearning.windtone.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
 *
 * 搜索 / 多选 / 排序 / 分组 / 定位 / 下载全部已收进顶栏「更多」菜单，
 * 通过 [OnlineListToolState] 与列表共享状态。测试验证这条「菜单 → 状态 → 列表」的行为闭环，
 * 而不是死绑卡片里的工具行布局。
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
        val toolState = OnlineListToolState()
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
                    header = { Column { tools() } },
                    modifier = Modifier.fillMaxSize(),
                    toolState = toolState,
                )
            }
        }
        compose.waitForIdle()
        // 短列表（≤30 首）不需要歌单内搜索：顶栏菜单也不会给它搜索入口
        compose.runOnIdle { assertEquals(false, toolState.searchable) }
        // 右上角「更多」→「多选」通过共享状态触发，列表随即进入多选态
        compose.runOnIdle { toolState.onToggleSelecting() }
        compose.onNodeWithText("歌 2").performClick()
        compose.onNodeWithText("已选 1 首").assertIsDisplayed()
        compose.onNodeWithText("收藏").assertIsDisplayed()
        compose.onNodeWithText("加入列表").performClick()
        assertEquals(listOf("2"), added)
        // 批量操作后自动退出多选，再次从菜单进入，选 1 和 3 收藏
        compose.runOnIdle { toolState.onToggleSelecting() }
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
        // 工具已收进顶栏「更多」菜单，卡片内只校验播放 / 更新 / 取消收进不换行、不越界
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
    }

    @Test
    fun toolsMenuDrivesSortAndShufflePlaysVisibleList() {
        var played: List<OnlineTrack> = emptyList()
        var playedIndex = -1
        val toolState = OnlineListToolState()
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
                        toolState = toolState,
                    )
                }
            }
        }
        compose.waitForIdle()
        // 随机播放播的是当前可见的 40 首（工具已在顶栏菜单，卡片只留播放类按钮）
        compose.onNodeWithText("随机播放").performClick()
        assertEquals(40, played.size)
        assertEquals(0, playedIndex)
        assertEquals((1..40).map { it.toString() }.toSet(), played.map { it.songId }.toSet())

        // 顶栏菜单把排序切成「按歌手」：共享状态变了，列表立即按新投影重组
        compose.runOnIdle { toolState.sort = OnlineDetailSort.ARTIST }
        compose.waitForIdle()
        compose.onNodeWithText("随机播放").performClick()
        assertEquals((1..40).map { it.toString() }.toSet(), played.map { it.songId }.toSet())
    }

    @Test
    fun moreMenuExposesAllListToolsAndWritesBackToState() {
        val state = OnlineListToolState()
        var toggles = 0
        var locates = 0
        var downloads = 0
        state.onToggleSelecting = { toggles++ }
        state.onLocate = { locates++ }
        state.onDownloadAll = { downloads++ }
        state.searchable = true
        state.canLocate = true
        compose.setContent {
            MusicPlayerTheme {
                Column {
                    OnlineListToolsMenuContent(
                        state = state,
                        showArrange = true,
                        onClose = {},
                    )
                }
            }
        }
        // 所有列表工具都收在右上角菜单里
        compose.onNodeWithText("在列表中搜索").assertIsDisplayed()
        compose.onNodeWithText("多选").assertIsDisplayed()
        compose.onNodeWithText("排序").assertIsDisplayed()
        compose.onNodeWithText("分组").assertIsDisplayed()
        compose.onNodeWithText("定位当前").assertIsDisplayed()
        compose.onNodeWithText("下载全部").assertIsDisplayed()

        // 菜单点击写回共享状态
        compose.onNodeWithText("多选").performClick()
        assertEquals(1, toggles)
        compose.onNodeWithText("按歌手").performClick()
        assertEquals(OnlineDetailSort.ARTIST, state.sort)
        compose.onNodeWithText("按专辑分组").performClick()
        assertEquals(OnlineDetailGroup.ALBUM, state.group)
        compose.onNodeWithText("定位当前").performClick()
        assertEquals(1, locates)
        compose.onNodeWithText("下载全部").performClick()
        assertEquals(1, downloads)
    }

    private fun track(id: Int) = OnlineTrack(
        sourceId = "kw",
        songId = id.toString(),
        title = "歌 $id",
        artist = "歌手",
    )
}
