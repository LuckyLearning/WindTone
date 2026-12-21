package com.luckylearning.windtone.ui

import android.content.Context
import android.net.Uri
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.SortOrder
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import com.luckylearning.windtone.state.LibraryUiState
import com.luckylearning.windtone.state.LibraryView
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * v1.3.76 曲库顶栏两项改动的交互回归：
 *  1. 搜索提交后输入框清空、关键词作为筛选 chip 留在结果面板；
 *  2. 排序菜单提供升 / 降序切换项，点一下回调一次。
 *
 * 两条都是「看得到的契约」，只测行为不测像素（像素另有截图测试）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryHeaderV1376UiTest {

    @get:Rule
    val compose = createComposeRule()

    private val ctx: Context = ApplicationProvider.getApplicationContext()

    private fun render(
        library: LibraryUiState,
        onQuery: (String) -> Unit = {},
        onSubmit: (String) -> Unit = {},
        onToggleDirection: () -> Unit = {},
        onSelectView: (LibraryView) -> Unit = {},
    ) {
        compose.setContent {
            MusicPlayerTheme {
                LibraryHeader(
                    library = library,
                    granted = true,
                    onOpenDrawer = {},
                    onQuery = onQuery,
                    onSort = {},
                    onToggleSortDirection = onToggleDirection,
                    onFormatFilter = {},
                    onRequestPermission = {},
                    onImportFolder = {},
                    onRescan = {},
                    onRefreshLyrics = {},
                    onDeepScan = {},
                    onSelectView = onSelectView,
                    onSubmitSearch = onSubmit,
                    onClearSearchHistory = {},
                    onOpenScanScope = {},
                    onFullScan = {},
                    onOpenReport = {},
                )
            }
        }
        compose.waitForIdle()
    }

    private fun state(
        query: String = "",
        sortOrder: SortOrder = SortOrder.TITLE,
        sortReversed: Boolean = false,
    ): LibraryUiState {
        val songs = List(3) {
            Song(
                id = it.toLong(),
                uri = Uri.parse("file:///music/$it.mp3"),
                title = "曲$it",
                artist = "歌手",
                album = "专辑",
                source = SongSource.FOLDER,
            )
        }
        return LibraryUiState(
            songs = songs,
            visible = songs,
            query = query,
            sortOrder = sortOrder,
            sortReversed = sortReversed,
            view = LibraryView.SONGS,
            libraryLoaded = true,
        )
    }

    /** 搜索提交后：回调拿到关键词，输入框不再有文字，chip 出现在结果面板 */
    @Test
    fun 搜索提交后输入框清空且关键词成为筛选chip() {
        var submitted = ""
        var queried = ""
        render(
            state(),
            onQuery = { queried = it },
            onSubmit = { submitted = it },
        )

        compose.onNodeWithContentDescription(ctx.getString(R.string.cd_search)).performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextInput("夜航")
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.waitForIdle()

        assertEquals("夜航", submitted)
        assertEquals("夜航", queried)
        compose.onAllNodesWithText("夜航").assertCountEquals(0) // 输入框已清空
    }

    /** 已生效的搜索词以 chip 形式显示在结果面板，文案带「搜索：」前缀 */
    @Test
    fun 生效的搜索词显示在结果筛选面板() {
        render(state(query = "夜航"))
        compose.onNodeWithText(ctx.getString(R.string.lib_search_chip, "夜航")).assertExists()
    }

    /** 顶栏排序文案带上当前实际方向（文本类默认升序） */
    @Test
    fun 顶栏显示排序方向() {
        render(state(sortOrder = SortOrder.TITLE, sortReversed = false))
        compose.onNodeWithText(
            ctx.getString(
                R.string.lib_sort_current_with_direction,
                ctx.getString(R.string.sort_title),
                ctx.getString(R.string.sort_ascending),
            ),
        ).assertExists()
    }

    /** 反转后顶栏方向文案随之变成降序 */
    @Test
    fun 反转后顶栏方向文案变为降序() {
        render(state(sortOrder = SortOrder.TITLE, sortReversed = true))
        compose.onNodeWithText(
            ctx.getString(
                R.string.lib_sort_current_with_direction,
                ctx.getString(R.string.sort_title),
                ctx.getString(R.string.sort_descending),
            ),
        ).assertExists()
    }

    /** 排序菜单里的「切换升序 / 降序」项点击一次，触发一次回调 */
    @Test
    fun 排序菜单提供升降序切换入口() {
        var toggled = 0
        render(state(), onToggleDirection = { toggled++ })

        compose.onNodeWithContentDescription(ctx.getString(R.string.cd_sort)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(
            ctx.getString(R.string.sort_toggle_direction) + " · " +
                ctx.getString(R.string.sort_ascending),
        ).performClick()
        compose.waitForIdle()

        assertEquals(1, toggled)
    }

    /** v1.3.84：视图切换由标题旁下拉改为常驻 chips，点击 chip 直接回调 onSelectView */
    @Test
    fun 视图chips点击直接切换视图且不再有标题下拉() {
        var picked: LibraryView? = null
        render(state(), onSelectView = { picked = it })

        compose.onNodeWithContentDescription(ctx.getString(R.string.cd_switch_view)).assertDoesNotExist()
        compose.onNodeWithTag("lib_view_chips").assertExists()
        compose.onNodeWithTag("lib_view_chip_ALBUM").performClick()
        compose.waitForIdle()

        assertEquals(LibraryView.ALBUM, picked)
    }
}
