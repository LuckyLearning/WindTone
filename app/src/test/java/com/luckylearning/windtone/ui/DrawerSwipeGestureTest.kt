package com.luckylearning.windtone.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.ScrollState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 抽屉手势的状态机回归。
 *
 * [DrawerSwipeTest] 只测了纯函数 `decide`；这里补「一次手势里的方向会变」这条：
 * 先明显右滑（判定 OPEN 并 consume），再转成纵向（判定 YIELD），松手时不能开抽屉。
 * 以前用 `opening` 记住「曾经打开过」，这种手势会被误判成开抽屉。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
class DrawerSwipeGestureTest {

    @get:Rule
    val compose = createComposeRule()

    private var opened = 0

    private fun content() {
        compose.setContent {
            val opener = remember {
                DrawerOpener().also { it.onOpen = { opened++ } }
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .drawerSwipe(enabled = true, opener = opener),
            )
        }
    }

    @Test
    fun rightSwipeThenVerticalReleaseDoesNotOpen() {
        content()
        compose.onRoot().performTouchInput {
            down(center)
            // 向右超过 touchSlop，判定 OPEN；但还不到 84dp 的松手判定线（168px）
            moveBy(Offset(120f, 0f))
            // 手指转向纵向，判定 YIELD；松手不应开抽屉
            moveBy(Offset(0f, 500f))
            up()
        }
        compose.waitForIdle()
        assertEquals("转成纵向后松手不能开抽屉", 0, opened)
    }

    @Test
    fun cleanRightSwipeOpens() {
        content()
        compose.onRoot().performTouchInput {
            down(center)
            // 300px = 150dp，已过 84dp 判定线（168px）
            moveBy(Offset(300f, 0f))
            up()
        }
        compose.waitForIdle()
        assertEquals("明显右滑应当开抽屉", 1, opened)
    }

    @Test
    fun rightSwipeOnScrolledChipRowDoesNotOpenDrawer() {
        opened = 0
        lateinit var chips: ScrollState
        compose.setContent {
            val opener = remember {
                DrawerOpener().also { it.onOpen = { opened++ } }
            }
            chips = rememberScrollState(initial = 600)
            Box(
                Modifier
                    .fillMaxSize()
                    .drawerSwipe(enabled = true, opener = opener),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(chips)
                        .testTag("chips"),
                ) {
                    repeat(12) {
                        Box(Modifier.size(120.dp))
                    }
                }
            }
        }
        compose.waitForIdle()
        val before = chips.value
        compose.onNodeWithTag("chips").performTouchInput {
            down(center)
            // 向右：横向行已经离开起点，这一下是把它滑回去，不是开抽屉。
            moveBy(Offset(280f, 0f))
            up()
        }
        compose.waitForIdle()
        assertEquals("横向子滚动接住的右滑不能开抽屉", 0, opened)
        assertTrue(
            "横向行应该跟着手指往回走，之前 $before 之后 ${chips.value}",
            chips.value < before,
        )
    }
}
