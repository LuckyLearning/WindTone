package com.luckylearning.windtone.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.data.online.script.LxLoadReport
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 歌单页上方入口都还在，但高度要给网格留出一排封面。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-w360dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SonglistChromeTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun chromeStaysShortAndKeepsEveryEntry() {
        var boards = 0
        var opened: String? = null
        val state = readyState()
        compose.setContent {
            val grid = rememberLazyGridState()
            MusicPlayerTheme {
                Column(Modifier.width(360.dp).height(640.dp)) {
                    SourceStatusBanner(
                        ready = true,
                        report = LxLoadReport(6, List(6) { "s$it" }, emptyList()),
                        onManage = {},
                    )
                    DiscoverShortcuts(
                        onFavorites = {},
                        onRecent = {},
                        onDownloads = {},
                        onLocal = {},
                        onBoards = { boards++ },
                    )
                    SonglistPane(
                        state = state,
                        gridState = grid,
                        onOpen = { opened = it.name },
                        recent = listOf(
                            OnlineSonglists.Sheet("kw", "r1", "最近其一"),
                            OnlineSonglists.Sheet("kw", "r2", "最近其二"),
                        ),
                        gateway = SonglistGateway(
                            tags = { emptyList() },
                            list = { _, _, _, _ -> OnlineSonglists.SheetPage(emptyList(), 1, false) },
                        ),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        compose.waitForIdle()
        listOf("我的收藏", "最近播放", "边播边存", "本地音乐", "排行榜", "搜索歌单", "最近浏览", "夏日歌单").forEach {
            compose.onNodeWithText(it, substring = true).assertIsDisplayed()
        }
        compose.onNodeWithText("排行榜", substring = true).performClick()
        assertTrue(boards == 1)
        compose.onNodeWithText("最近其一").performClick()
        assertTrue(opened == "最近其一")

        val shortcutsPx = compose.onNodeWithTag("discover-shortcuts").fetchSemanticsNode().size.height
        val filtersPx = compose.onNodeWithTag("sheet-filters").fetchSemanticsNode().size.height
        val recentPx = compose.onNodeWithTag("sheet-recent").fetchSemanticsNode().size.height
        val searchPx = compose.onNodeWithTag("sheet-search").fetchSemanticsNode().size.height
        val gridTop = compose.onNodeWithTag("sheet-grid").fetchSemanticsNode().positionInRoot.y
        // xhdpi：1dp = 2px
        assertTrue("快捷入口过高 ${shortcutsPx / 2f}dp", shortcutsPx < 96.dp.value * 2)
        assertTrue("搜索条过高 ${searchPx / 2f}dp", searchPx <= 44.dp.value * 2)
        assertTrue("最近浏览过高 ${recentPx / 2f}dp", recentPx < 120.dp.value * 2)
        assertTrue(
            "筛选区 ${filtersPx / 2f}dp，网格起点 ${gridTop / 2f}dp，首屏看不到一排歌单",
            gridTop < 400.dp.value * 2,
        )
        saveShot("songlist-chrome")
    }

    private fun readyState(): SonglistUiState {
        val state = SonglistUiState()
        state.tagsLoadedFor = state.source
        state.groups = listOf(
            OnlineSonglists.TagGroup("热门", listOf(OnlineSonglists.Tag("9", "流行"))),
        )
        state.sheets = listOf(
            OnlineSonglists.Sheet("kw", "1", "夏日歌单", author = "听风"),
            OnlineSonglists.Sheet("kw", "2", "夜车歌单", author = "听风"),
            OnlineSonglists.Sheet("kw", "3", "公路歌单", author = "听风"),
            OnlineSonglists.Sheet("kw", "4", "城市歌单", author = "听风"),
        )
        state.loadedKey = state.buildKey(state.source, state.tagId, state.sort)
        state.scrolledKey = state.loadedKey
        state.loading = false
        state.hasMore = false
        return state
    }

    private fun saveShot(name: String) {
        @Suppress("UNCHECKED_CAST")
        val rule = compose as AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>
        val view = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bitmap))
        val dir = File("/opt/cursor/artifacts")
        dir.mkdirs()
        File(dir, "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
