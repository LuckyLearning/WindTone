package com.luckylearning.windtone.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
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
 * 抽屉跟手松手后必须落位。
 *
 * 短滑不到 84dp 时不该打开。以前 [DrawerOpener.dragging] 是普通字段，松手不改
 * [DrawerOpener.progress]，组合不重组，spring 不跑。抽屉停在半开，遮罩继续吃触摸，
 * 歌单页看起来整块右移而且点不动。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-w360dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DrawerSettleTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun shortRightSwipeSettlesClosed() {
        var opener: DrawerOpener? = null
        var opened = 0
        compose.setContent {
            val shared = remember { DrawerOpener().also { it.onOpen = { opened++ } } }
            opener = shared
            MusicPlayerTheme {
                CompositionLocalProvider(LocalDrawerOpener provides shared) {
                    Box(Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .drawerSwipe(enabled = true, opener = shared),
                        )
                        LibraryDrawer(
                            open = false,
                            currentView = LibraryView.SONGS,
                            onSelectView = {},
                            onOpenScanScope = {},
                            onOpenSettings = {},
                            onClose = {},
                            lxSection = LxSection.SHEETS,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNode(hasTestTag("drawer_brand") and hasText("听风")).assertDoesNotExist()
        compose.onRoot().performTouchInput {
            down(center)
            // 120px = 60dp。满开要 200dp（400px），松手判定 84dp（168px）。
            moveBy(Offset(120f, 0f))
            up()
        }
        assertTrue(
            "短滑应该留下未提交的跟手进度，实际 ${opener?.progress}",
            (opener?.progress ?: 0f) > 0.1f,
        )
        assertEquals("没滑过判定线不能开抽屉", 0, opened)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onNode(hasTestTag("drawer_brand") and hasText("听风")).assertDoesNotExist()
    }

    @Test
    fun committedSwipeOpens() {
        var open by mutableStateOf(false)
        compose.setContent {
            val shared = remember { DrawerOpener().also { it.onOpen = { open = true } } }
            MusicPlayerTheme {
                CompositionLocalProvider(LocalDrawerOpener provides shared) {
                    Box(Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .drawerSwipe(enabled = true, opener = shared),
                        )
                        LibraryDrawer(
                            open = open,
                            currentView = LibraryView.SONGS,
                            onSelectView = {},
                            onOpenScanScope = {},
                            onOpenSettings = {},
                            onClose = { open = false },
                            lxSection = LxSection.SHEETS,
                        )
                    }
                }
            }
        }
        compose.onRoot().performTouchInput {
            down(center)
            moveBy(Offset(300f, 0f))
            up()
        }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertTrue(open)
        compose.onNode(hasTestTag("drawer_brand") and hasText("听风")).assertIsDisplayed()
        // 滑开后再关（遮罩 / 返回都是把 open 写成 false）：收回要能看见，最后停在关上。
        compose.mainClock.autoAdvance = false
        open = false
        compose.mainClock.advanceTimeBy(32)
        compose.onNode(hasTestTag("drawer_brand") and hasText("听风")).assertIsDisplayed()
        compose.mainClock.advanceTimeBy(1_500)
        compose.onNode(hasTestTag("drawer_brand") and hasText("听风")).assertDoesNotExist()
    }

    @Test
    fun buttonOpenThenCloseKeepsTheSpring() {
        // 汉堡打开不写 progress，progress 停在 0。收回时不能因为 progress==0 直接 snap 掉。
        var open by mutableStateOf(false)
        compose.setContent {
            MusicPlayerTheme {
                LibraryDrawer(
                    open = open,
                    currentView = LibraryView.SONGS,
                    onSelectView = {},
                    onOpenScanScope = {},
                    onOpenSettings = {},
                    onClose = { open = false },
                    lxSection = LxSection.SHEETS,
                )
            }
        }
        compose.waitForIdle()
        compose.onNode(hasTestTag("drawer_brand") and hasText("听风")).assertDoesNotExist()
        open = true
        compose.waitForIdle()
        compose.onNode(hasTestTag("drawer_brand") and hasText("听风")).assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        open = false
        compose.mainClock.advanceTimeBy(32)
        compose.onNode(hasTestTag("drawer_brand") and hasText("听风")).assertIsDisplayed()
        compose.mainClock.advanceTimeBy(1_500)
        compose.onNode(hasTestTag("drawer_brand") and hasText("听风")).assertDoesNotExist()
    }
}
