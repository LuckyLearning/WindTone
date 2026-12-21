package com.luckylearning.windtone.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.luckylearning.windtone.state.LibraryView
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * v1.3.84 曲库视图 chips：7 个视图常驻、选中唯一、点击语义、窄屏可滚到第 7 项。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-w360dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryViewChipsTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun 渲染七个视图chip且选中唯一() {
        compose.setContent {
            MusicPlayerTheme {
                LibraryViewChips(selected = LibraryView.SONGS, onSelect = {})
            }
        }
        compose.waitForIdle()

        // LazyRow 只组合可视项：逐个滚入确认 7 个 chip 都存在，且只有当前项带 selected
        LibraryViews.forEach { view ->
            compose.onNodeWithTag("lib_view_chips")
                .performScrollToNode(hasTestTag("lib_view_chip_${view.name}"))
            compose.waitForIdle()
            compose.onNodeWithTag("lib_view_chip_${view.name}").assertExists()
            if (view == LibraryView.SONGS) {
                compose.onNodeWithTag("lib_view_chip_${view.name}").assertIsSelected()
            } else {
                compose.onNodeWithTag("lib_view_chip_${view.name}").assertIsNotSelected()
            }
            // LazyRow 只组合可视项：当前选中项在可视区时，整行最多只有它一个 selected
            val selectedCount = compose
                .onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
                .fetchSemanticsNodes().size
            assertTrue(selectedCount <= 1)
            if (view == LibraryView.SONGS) assertEquals(1, selectedCount)
        }
    }

    @Test
    fun 点未选中项回调一次点选中项不回调() {
        var picked: LibraryView? = null
        var calls = 0
        compose.setContent {
            MusicPlayerTheme {
                LibraryViewChips(
                    selected = LibraryView.SONGS,
                    onSelect = { picked = it; calls++ },
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag("lib_view_chip_SONGS").performClick()
        compose.waitForIdle()
        assertEquals(0, calls)
        assertNull(picked)

        compose.onNodeWithTag("lib_view_chip_ALBUM").performClick()
        compose.waitForIdle()
        assertEquals(1, calls)
        assertEquals(LibraryView.ALBUM, picked)
    }

    @Test
    fun 窄屏横向滚动后第七项可点() {
        var picked: LibraryView? = null
        compose.setContent {
            MusicPlayerTheme {
                LibraryViewChips(
                    selected = LibraryView.SONGS,
                    onSelect = { picked = it },
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag("lib_view_chips")
            .performScrollToNode(hasTestTag("lib_view_chip_FOLDER"))
        compose.waitForIdle()
        compose.onNodeWithTag("lib_view_chip_FOLDER").performClick()
        compose.waitForIdle()
        assertEquals(LibraryView.FOLDER, picked)
    }

    @Test
    fun 选中变化时选中态跟随() {
        var current by mutableStateOf(LibraryView.SONGS)
        compose.setContent {
            MusicPlayerTheme {
                LibraryViewChips(selected = current, onSelect = { current = it })
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("lib_view_chip_ARTIST").performClick()
        compose.waitForIdle()

        assertEquals(LibraryView.ARTIST, current)
        compose.onNodeWithTag("lib_view_chip_ARTIST").assertIsSelected()
        assertEquals(
            1,
            compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
                .fetchSemanticsNodes().size,
        )
        // 原选中项滚出后又出现时不再带 selected
        compose.onNodeWithTag("lib_view_chips")
            .performScrollToNode(hasTestTag("lib_view_chip_SONGS"))
        compose.waitForIdle()
        compose.onNodeWithTag("lib_view_chip_SONGS").assertIsNotSelected()
    }
}
