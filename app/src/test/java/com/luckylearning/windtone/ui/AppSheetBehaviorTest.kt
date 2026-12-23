package com.luckylearning.windtone.ui

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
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
 * 统一底部弹层行为：所有绘制器弹窗只允许顶部拖把热区上拉 / 下拉，
 * 短内容保持自适应高度，内容区滚动与手势拖动不触发整层位移或收起。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h760dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppSheetBehaviorTest {

    @get:Rule
    val compose = createComposeRule()

    private val ctx: Context = ApplicationProvider.getApplicationContext()

    private fun renderSheet(
        fixedHeight: Boolean = false,
        onClose: () -> Unit = {},
        tall: Boolean = false,
    ) {
        compose.setContent {
            MusicPlayerTheme {
                AppSheet(
                    onDismissRequest = onClose,
                    maxFraction = 0.70f,
                    fixedHeight = fixedHeight,
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .then(if (tall) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                            .semantics { testTag = "test-sheet-content" }
                            .padding(20.dp),
                    ) {
                        Text("测试弹层内容")
                        if (tall) Box(Modifier.height(1200.dp))
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun containerHeight(): Int =
        compose.onNodeWithTag("fixed-sheet-container", useUnmergedTree = true)
            .fetchSemanticsNode().size.height

    @Test
    fun 短内容弹层保持自适应高度不铺满限高() {
        renderSheet()
        val h = containerHeight()
        // 屏高 760dp × 2(xhdpi) = 1520px；70% 限高 1064px，短内容应远小于限高
        assertTrue("短内容应自适应高度，实际 $h px", h in 1..500)
    }

    @Test
    fun 固定高度弹层铺满限高() {
        renderSheet(fixedHeight = true)
        val h = containerHeight()
        // 760dp × 0.70 = 532dp ≈ 1064px
        assertTrue("固定高度应约等于 70% 屏高，实际 $h px", h in 1000..1100)
    }

    @Test
    fun 长内容仅在顶部拖把热区拖动才触发整层或收起() {
        var closed = 0
        renderSheet(tall = true, onClose = { closed += 1 })
        val before = containerHeight()

        // 在内容区（避开顶部拖把热区）上下滑动：只应滚动内容，不应收起或改变弹层高度
        compose.onNodeWithTag("test-sheet-content", useUnmergedTree = true)
            .performTouchInput {
                down(center)
                moveBy(Offset(0f, -300f))
                up()
            }
        compose.waitForIdle()
        assertEquals("内容区上滑不应收起弹层", 0, closed)
        assertEquals("内容区上滑不应改变弹层高度", before, containerHeight())

        compose.onNodeWithTag("test-sheet-content", useUnmergedTree = true)
            .performTouchInput {
                down(center)
                moveBy(Offset(0f, 300f))
                up()
            }
        compose.waitForIdle()
        assertEquals("内容区下滑不应收起弹层", 0, closed)
        assertEquals("内容区下滑不应改变弹层高度", before, containerHeight())

        compose.onNodeWithTag("fixed-sheet-grabber", useUnmergedTree = true)
            .performTouchInput {
                down(center)
                moveBy(Offset(0f, -400f))
                up()
            }
        compose.waitForIdle()
        assertTrue("顶部把手上拉应拉高弹层", containerHeight() > before)
        assertEquals(0, closed)

        compose.onNodeWithTag("fixed-sheet-grabber", useUnmergedTree = true)
            .performTouchInput {
                down(center)
                moveBy(Offset(0f, 1800f))
                up()
            }
        compose.waitForIdle()
        assertEquals("顶部把手下拉应收起弹层", 1, closed)
    }

    @Test
    fun 点击遮罩关闭弹层() {
        var closed = 0
        renderSheet(onClose = { closed += 1 })
        compose.onNodeWithTag("fixed-sheet-scrim", useUnmergedTree = true)
            .performTouchInput { click(Offset(40f, 20f)) }
        compose.waitForIdle()
        assertEquals(1, closed)
    }
}
