package com.luckylearning.windtone.ui

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.R
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 歌词时间轴偏移控件（v2）：在 ±0.5s 粗调之外补 ±0.1s 细调，
 * 逐曲偏移 100~300ms 的误差不再只能靠长按歌词行「对表」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LyricOffsetControlTest {

    @get:Rule
    val compose = createComposeRule()

    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun 粗调与细调按钮各自回调对应毫秒数() {
        val steps = mutableListOf<Int>()
        compose.setContent {
            MusicPlayerTheme {
                LyricOffsetControl(offsetMs = 0, onOffset = { steps += it }, onReset = {})
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("-0.5s").performClick()
        compose.onNodeWithText("-0.1s").performClick()
        compose.onNodeWithText("+0.1s").performClick()
        compose.onNodeWithText("+0.5s").performClick()
        compose.waitForIdle()

        assertEquals(listOf(-500, -100, 100, 500), steps)
    }

    @Test
    fun 偏移为零时重置禁用_非零时显示当前值并可重置() {
        val offset = mutableStateOf(0)
        var resets = 0
        compose.setContent {
            MusicPlayerTheme {
                LyricOffsetControl(offsetMs = offset.value, onOffset = {}, onReset = { resets++ })
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText(ctx.getString(R.string.po_reset)).assertIsNotEnabled()

        offset.value = 120
        compose.waitForIdle()
        compose.onNodeWithText(ctx.getString(R.string.po_lyric_offset_sub, 120)).assertExists()
        compose.onNodeWithText(ctx.getString(R.string.po_reset)).performClick()
        compose.waitForIdle()

        assertEquals(1, resets)
    }
}
