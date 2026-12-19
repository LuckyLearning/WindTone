package com.luckylearning.windtone.ui

import android.content.Context
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.R
import com.luckylearning.windtone.state.LibraryUiState
import com.luckylearning.windtone.state.LibraryView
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
 * 车机顶栏搜索（v2）：输入即时过滤、历史词速选与清空历史与手机端共用同一份状态。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CarSearchHistoryUiTest {

    @get:Rule
    val compose = createComposeRule()

    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun 车机搜索态显示历史并可点击回填与清空() {
        var queried = ""
        var submitted = ""
        var cleared = false
        compose.setContent {
            MusicPlayerTheme {
                CarLibraryHeader(
                    library = LibraryUiState(
                        view = LibraryView.SONGS,
                        searchHistory = listOf("夜航", "晴天"),
                    ),
                    onQuery = { queried = it },
                    onSubmitSearch = { submitted = it },
                    onClearSearchHistory = { cleared = true },
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithContentDescription(ctx.getString(R.string.cd_search)).performClick()
        compose.waitForIdle()

        compose.onNodeWithText(ctx.getString(R.string.lib_search_history)).assertExists()
        compose.onNodeWithText(ctx.getString(R.string.common_clear)).performClick()
        compose.waitForIdle()
        assertTrue(cleared)

        compose.onNodeWithText("夜航").performClick()
        compose.waitForIdle()

        assertEquals("夜航", queried)
        assertEquals("夜航", submitted)
    }

    @Test
    fun 车机搜索输入即触发过滤回调() {
        var queried = ""
        compose.setContent {
            MusicPlayerTheme {
                CarLibraryHeader(
                    library = LibraryUiState(view = LibraryView.SONGS),
                    onQuery = { queried = it },
                    onSubmitSearch = {},
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithContentDescription(ctx.getString(R.string.cd_search)).performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextInput("海阔")
        compose.waitForIdle()

        assertEquals("海阔", queried)
    }
}
