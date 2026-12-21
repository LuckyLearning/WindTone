package com.luckylearning.windtone.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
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
 * v1.3.84 P3 车机头部 7 视图 Tab：全部渲染、选中唯一、点击语义、窄宽可滑到末项。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h720dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CarViewTabsTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun 渲染七个视图Tab且选中唯一() {
        compose.setContent {
            MusicPlayerTheme {
                CarViewTabs(selected = LibraryView.SONGS, onSelect = {})
            }
        }
        compose.waitForIdle()

        assertEquals(7, LibraryViews.size)
        compose.onNodeWithTag("car_view_tab_SONGS").assertIsSelected()
        compose.onNodeWithTag("car_view_tab_ALBUM").assertIsNotSelected()
        assertEquals(
            1,
            compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
                .fetchSemanticsNodes().size,
        )
        LibraryViews.forEach { view ->
            compose.onNodeWithTag("car_view_tabs")
                .performScrollToNode(hasTestTag("car_view_tab_${view.name}"))
            compose.onNodeWithTag("car_view_tab_${view.name}").assertExists()
        }
    }

    @Test
    fun 点未选中Tab回调一次_点选中Tab不回调() {
        val clicks = mutableListOf<LibraryView>()
        compose.setContent {
            MusicPlayerTheme {
                CarViewTabs(selected = LibraryView.SONGS, onSelect = { clicks += it })
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag("car_view_tab_ALBUM").performClick()
        compose.onNodeWithTag("car_view_tab_SONGS").performClick()
        compose.waitForIdle()

        assertEquals(listOf(LibraryView.ALBUM), clicks)
    }

    @Test
    fun 窄宽横向滚动后第七项可点() {
        var picked: LibraryView? = null
        compose.setContent {
            MusicPlayerTheme {
                Box(Modifier.width(280.dp)) {
                    CarViewTabs(selected = LibraryView.SONGS, onSelect = { picked = it })
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag("car_view_tabs")
            .performScrollToNode(hasTestTag("car_view_tab_${LibraryView.FOLDER.name}"))
        compose.onNodeWithTag("car_view_tab_${LibraryView.FOLDER.name}").performClick()
        compose.waitForIdle()
        assertEquals(LibraryView.FOLDER, picked)
    }

    @Test
    fun 选中变化时选中态跟随() {
        var selected by mutableStateOf(LibraryView.SONGS)
        compose.setContent {
            MusicPlayerTheme {
                CarViewTabs(selected = selected, onSelect = { selected = it })
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag("car_view_tab_ALBUM").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("car_view_tab_ALBUM").assertIsSelected()
        compose.onNodeWithTag("car_view_tab_SONGS").assertIsNotSelected()
    }
}
