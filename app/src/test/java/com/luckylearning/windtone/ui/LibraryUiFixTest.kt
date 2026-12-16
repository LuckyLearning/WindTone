package com.luckylearning.windtone.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.SortOrder
import com.luckylearning.windtone.data.online.source.OnlineTrack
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

/** v1.3.57：车机排序/刷新入口 + 在线单曲下载的 UI 回归。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryUiFixTest {

    @get:Rule
    val compose = createComposeRule()

    private val ctx: android.content.Context = ApplicationProvider.getApplicationContext()

    private fun tools(onRescan: () -> Unit = {}) = LibraryToolsActions(
        onOpenScanScope = {},
        onRescan = onRescan,
        onFullScan = {},
        onImportFolder = {},
        onRequestPermission = {},
        onRefreshLyrics = {},
        onDeepScan = {},
        onOpenReport = {},
    )

    private fun renderCarHeader(
        onRescan: () -> Unit = {},
        onSort: (SortOrder) -> Unit = {},
    ) {
        compose.setContent {
            MusicPlayerTheme {
                CarLibraryHeader(
                    library = LibraryUiState(view = LibraryView.SONGS),
                    onQuery = {},
                    onSubmitSearch = {},
                    toolsActions = tools(onRescan),
                    onSort = onSort,
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `车机排序菜单可选择按大小`() {
        var picked: SortOrder? = null
        renderCarHeader(onSort = { picked = it })

        compose.onNodeWithContentDescription(ctx.getString(R.string.cd_sort)).performClick()
        compose.onNodeWithText(ctx.getString(SortOrder.SIZE.labelRes(LibraryView.SONGS)))
            .assertIsDisplayed()
            .performClick()

        assertEquals(SortOrder.SIZE, picked)
    }

    @Test
    fun `车机刷新按钮可见且可点击`() {
        var refreshes = 0
        renderCarHeader(onRescan = { refreshes++ })

        compose.onNodeWithContentDescription(ctx.getString(R.string.cd_refresh_library)).performClick()

        assertEquals(1, refreshes)
    }

    @Test
    fun `在线单曲长按菜单可下载`() {
        val track = OnlineTrack(sourceId = "kw", songId = "123", title = "单曲下载测试")
        var downloaded = false
        compose.setContent {
            MusicPlayerTheme {
                TrackRow(
                    track = track,
                    onPlay = {},
                    onFavorite = {},
                    onDownload = { downloaded = true },
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag("track-row").performTouchInput {
            down(center)
            advanceEventTime(600L)
            up()
        }
        compose.onNodeWithText(ctx.getString(R.string.online_detail_download_one)).performClick()

        assertEquals(true, downloaded)
    }
}
