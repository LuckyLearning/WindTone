package com.luckylearning.windtone.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.R
import com.luckylearning.windtone.playback.AudioFx
import com.luckylearning.windtone.playback.SoundSchemes
import com.luckylearning.windtone.playback.StereoBalanceFx
import com.luckylearning.windtone.playback.TrackVolume
import com.luckylearning.windtone.playback.softEq.SoftEqPath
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
 * v1.3.89 按 Ardot《三页调音台重设计》重构的「均衡器与音效」弹层。
 *
 * 锁住四件事：默认页 11 条方案 2 列大卡 + 独立管理入口；频段页竖条拖动与 0.1 dB
 * 步进联动；细节页增强 / 混响 / 播放过渡统一卡片；A/B 旁路离场恢复与顶部重置口径。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h760dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EqSheetThreePageTest {

    @get:Rule
    val compose = createComposeRule()

    private val ctx: Context = ApplicationProvider.getApplicationContext()

    private fun eqState(
        schemeId: String = SoundSchemes.HP_CLIP.id,
        bands: IntArray = IntArray(10),
        available: Boolean = true,
        enabled: Boolean = true,
        unavailable: AudioFx.Unavailable = AudioFx.Unavailable.NONE,
    ) = AudioFx.EqState(
        available = available,
        enabled = enabled,
        bandCount = bands.size,
        bandLevels = bands,
        centerFreqs = listOf("31", "61", "125", "250", "500", "1k", "2k", "4k", "8k", "16k"),
        bandCenterHz = listOf(31, 61, 125, 250, 500, 1000, 2000, 4000, 8000, 16000),
        schemeId = schemeId,
        unavailable = unavailable,
    )

    private fun render(
        state: AudioFx.EqState = eqState(),
        actions: EqSheetActions = EqSheetActions(),
        trackVolume: TrackVolume.State = TrackVolume.State(),
    ) {
        compose.setContent {
            MusicPlayerTheme {
                EqSheetContent(state, trackVolume, StereoBalanceFx.State(), SoftEqPath.State(), actions)
            }
        }
        compose.waitForIdle()
    }

    private fun assertVisible(text: String) {
        assertTrue("未找到文案「$text」", compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun 默认页呈现三页Tab与11条方案大卡及自定义入口() {
        val suffix = ctx.getString(R.string.eq_scheme_car_suffix)
        render()

        assertVisible(ctx.getString(R.string.eq_tab_quick))
        assertVisible(ctx.getString(R.string.eq_tab_bands))
        assertVisible(ctx.getString(R.string.eq_tab_details))
        assertVisible(ctx.getString(R.string.eq_section_scheme))
        assertVisible(ctx.getString(R.string.eq_scheme_manage))
        SoundSchemes.ALL.forEach { scheme ->
            assertVisible(if (scheme.forCar) scheme.name + suffix else scheme.name)
            assertVisible(scheme.desc)
        }
        assertVisible(ctx.getString(R.string.eq_scheme_custom_card))
        assertVisible(ctx.getString(R.string.eq_scheme_custom_card_desc))
        assertVisible(ctx.getString(R.string.eq_quick_presets_label))
        assertVisible(ctx.getString(R.string.eq_next_tune_hint))
        // 预设分组与导入导出已收进「我的预设 / 管理」，不占首屏
        assertEquals(0, compose.onAllNodesWithText(ctx.getString(R.string.eq_user_preset_export)).fetchSemanticsNodes().size)
    }

    @Test
    fun 频段页拖动竖条按0点1dB步进联动并可重置频段() {
        val bands = mutableListOf<Pair<Int, Int>>()
        render(actions = EqSheetActions(onBand = { band, levelMb -> bands += band to levelMb }))

        compose.onNodeWithText(ctx.getString(R.string.eq_tab_bands)).performClick()
        compose.waitForIdle()
        assertVisible(ctx.getString(R.string.eq_band_selected, "31", "0.0"))
        assertVisible(ctx.getString(R.string.eq_bands_canvas_hint))
        compose.onNodeWithText(ctx.getString(R.string.eq_reset_bands)).assertIsNotEnabled()

        compose.onNodeWithTag("eq-curve-canvas").performTouchInput {
            down(Offset(80f, centerY - 30f))
            moveTo(Offset(80f, centerY - 60f))
            up()
        }
        compose.waitForIdle()
        assertTrue("拖动竖条应回调 onBand", bands.isNotEmpty())
        assertTrue("只应改被拖动的频段", bands.all { (band, _) -> band == 0 })
        assertTrue("步进应为 100 mB（0.1 dB）的整数倍", bands.all { (_, level) -> level % 100 == 0 })
        assertTrue("向上拖动应为正增益", bands.any { (_, level) -> level > 0 })
    }

    @Test
    fun 重置频段把全部频段归零() {
        val reset = mutableListOf<Int>()
        val levels = IntArray(10) { 200 }
        render(
            state = eqState(bands = levels),
            actions = EqSheetActions(onBand = { band, levelMb -> if (levelMb == 0) reset += band }),
        )
        compose.onNodeWithText(ctx.getString(R.string.eq_tab_bands)).performClick()
        compose.waitForIdle()

        compose.onNodeWithText(ctx.getString(R.string.eq_reset_bands)).performClick()
        compose.waitForIdle()
        assertEquals(levels.indices.toList(), reset)
    }

    @Test
    fun 细节页汇总增强混响与播放过渡卡片() {
        render(trackVolume = TrackVolume.State(fadeEnabled = true, loudnessBalance = true))
        compose.onNodeWithText(ctx.getString(R.string.eq_tab_details)).performClick()
        compose.waitForIdle()

        listOf(
            R.string.eq_section_enhance, R.string.eq_bass_boost, R.string.eq_virtualizer,
            R.string.eq_loudness_enhance, R.string.eq_reverb, R.string.eq_section_transition,
            R.string.eq_fade_title, R.string.eq_volume_balance_title,
            R.string.eq_stereo_balance_title, R.string.eq_still_available_title,
            R.string.eq_available_info,
        ).forEach { assertVisible(ctx.getString(it)) }
    }

    @Test
    fun 按住对比原声在按钮离场时必定恢复() {
        val bypass = mutableListOf<Boolean>()
        val enabled = mutableStateOf(true)
        compose.setContent {
            val on by enabled
            MusicPlayerTheme {
                EqSheetContent(
                    eqState(enabled = on),
                    TrackVolume.State(),
                    StereoBalanceFx.State(),
                    SoftEqPath.State(),
                    EqSheetActions(onBypassed = { bypass += it }),
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText(ctx.getString(R.string.eq_tab_bands)).performClick()
        compose.waitForIdle()

        compose.onNodeWithTag("eq-ab-compare").performTouchInput { down(center) }
        compose.waitForIdle()
        assertTrue("按下时应旁路", bypass.contains(true))
        assertVisible(ctx.getString(R.string.eq_ab_bypassed))

        // 按住期间关闭总开关 → 按钮离开组合 → DisposableEffect 必须兜底恢复
        compose.runOnUiThread { enabled.value = false }
        compose.waitForIdle()
        assertEquals(false, bypass.last())
    }

    @Test
    fun 出厂态不显示顶部重置() {
        render(state = eqState(available = true, enabled = false, schemeId = "", bands = IntArray(10)))
        compose.onNodeWithContentDescription(ctx.getString(R.string.cd_restore_default)).assertDoesNotExist()
    }

    @Test
    fun 偏离出厂态时顶部重置触发恢复() {
        val resets = mutableListOf<Int>()
        render(
            state = eqState(enabled = true, schemeId = SoundSchemes.HP_CLIP.id),
            actions = EqSheetActions(onReset = { resets += 1 }),
        )
        compose.onNodeWithContentDescription(ctx.getString(R.string.cd_restore_default)).performClick()
        compose.waitForIdle()
        assertEquals(1, resets.size)
    }

    @Test
    fun 曲线绘制层撑满画布且与触摸区同高() {
        render()
        compose.onNodeWithText(ctx.getString(R.string.eq_tab_bands)).performClick()
        compose.waitForIdle()

        val box = compose.onNodeWithTag("eq-curve-canvas").fetchSemanticsNode()
        val draw = compose.onNodeWithTag("eq-curve-draw").fetchSemanticsNode()
        assertEquals("Canvas 应与触摸 Box 同宽", box.size.width, draw.size.width)
        assertEquals("Canvas 应与触摸 Box 同高", box.size.height, draw.size.height)
        compose.onNodeWithTag("eq-curve-draw").assertHeightIsAtLeast(100.dp)
    }

    @Test
    fun 固定高度弹层提供独立滚动区且切页保留() {
        compose.setContent {
            MusicPlayerTheme {
                EqSheetContent(
                    eqState(),
                    TrackVolume.State(),
                    StereoBalanceFx.State(),
                    SoftEqPath.State(),
                    EqSheetActions(),
                    scrollable = true,
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("eq-scroll-content").assertExists()
        compose.onNodeWithText(ctx.getString(R.string.eq_tab_details)).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("eq-scroll-content").assertExists()
        assertVisible(ctx.getString(R.string.eq_fade_title))
    }

    @Test
    fun 仅顶部拖把热区可拉高与下拉收起() {
        var closed = 0
        compose.setContent {
            MusicPlayerTheme {
                EqSheetBody(
                    eqState(),
                    TrackVolume.State(),
                    StereoBalanceFx.State(),
                    SoftEqPath.State(),
                    onClose = { closed += 1 },
                )
            }
        }
        compose.waitForIdle()
        val before = compose.onNodeWithTag("fixed-sheet-container", useUnmergedTree = true)
            .fetchSemanticsNode().size.height

        compose.onNodeWithTag("fixed-sheet-grabber", useUnmergedTree = true).performTouchInput {
            down(center)
            moveBy(Offset(0f, -400f))
            up()
        }
        compose.waitForIdle()
        val after = compose.onNodeWithTag("fixed-sheet-container", useUnmergedTree = true)
            .fetchSemanticsNode().size.height
        assertTrue("顶部拖把上拉应拉高弹层：$before → $after", after > before)
        assertEquals("拉高不应关闭弹层", 0, closed)

        compose.onNodeWithTag("fixed-sheet-grabber", useUnmergedTree = true).performTouchInput {
            down(center)
            moveBy(Offset(0f, 1600f))
            up()
        }
        compose.waitForIdle()
        assertEquals("顶部拖把下拉应收起弹层", 1, closed)
    }

    @Test
    fun 固定底部弹层上下滑动与曲线拖动不触发收起且遮罩可关闭() {
        var closed = 0
        val bands = mutableListOf<Pair<Int, Int>>()
        compose.setContent {
            MusicPlayerTheme {
                EqSheetBody(
                    eqState(),
                    TrackVolume.State(),
                    StereoBalanceFx.State(),
                    SoftEqPath.State(),
                    onClose = { closed += 1 },
                    actions = EqSheetActions(onBand = { band, levelMb -> bands += band to levelMb }),
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("fixed-sheet-container").assertExists()

        compose.onNodeWithTag("eq-scroll-content", useUnmergedTree = true).performTouchInput {
            swipeUp()
            swipeDown()
        }
        compose.waitForIdle()
        assertEquals("内容上下滑动不应收起弹层", 0, closed)

        compose.onNodeWithText(ctx.getString(R.string.eq_tab_bands)).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("eq-curve-canvas", useUnmergedTree = true).performTouchInput {
            down(Offset(80f, centerY - 30f))
            moveTo(Offset(80f, centerY - 80f))
            up()
        }
        compose.waitForIdle()
        assertTrue("曲线拖动仍应生效", bands.isNotEmpty())
        assertEquals("曲线拖动不应收起弹层", 0, closed)

        // 遮罩可见区域在弹层上方（弹层占底部 85%），点该区域应关闭
        compose.onNodeWithTag("fixed-sheet-scrim", useUnmergedTree = true).performTouchInput {
            click(Offset(50f, 20f))
        }
        compose.waitForIdle()
        assertEquals("点击遮罩应关闭弹层", 1, closed)
    }

    @Test
    fun 效果器不可用时按原因分开说且播放过渡仍可用() {
        render(state = eqState(available = false, enabled = false, unavailable = AudioFx.Unavailable.DEVICE_REJECTED))
        assertVisible(ctx.getString(R.string.eq_unavailable_title))
        assertVisible(ctx.getString(R.string.eq_unavailable_device))
        assertVisible(ctx.getString(R.string.eq_still_available_title))
        assertVisible(ctx.getString(R.string.eq_available_info))
        assertVisible(ctx.getString(R.string.eq_fade_title))
        assertVisible(ctx.getString(R.string.eq_stereo_balance_title))
    }
}
