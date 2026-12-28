package com.luckylearning.windtone.ui.theme

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.data.Prefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 「流畅模式」的存储与状态回归。
 *
 * 这里守三条容易悄悄坏掉、但坏了不报错的契约：
 *  - 默认关（`SettingsDefaults.SMOOTH_MODE`）——没写过键时不能凭空把高配设备降级；
 *  - 首次安装由设备判定写入，**写过之后**再 attach 不能覆盖用户的手动选择
 *    （否则用户关掉流畅模式，下次冷启动又被自动打开）；
 *  - 开关要同时落到 `Prefs`、[PerformanceMode.lowNow] 与 [MotionPrefs] 时长，
 *    UI 层（`LocalLowPerformance`）与 Modifier 工厂读的是不同快照，缺一个就有一半不生效。
 *
 * ⚠️ 键名用字面量 `"smooth_mode"`：兼容性依赖的正是磁盘上的键名，改名时这里要一起红。
 */
@RunWith(RobolectricTestRunner::class)
class PerformanceModeTest {

    private lateinit var context: Context
    private lateinit var prefs: Prefs

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        rawPreferences().edit().clear().commit()
        Prefs.clearCacheForTest()
        prefs = Prefs(context)
    }

    @After
    fun tearDown() {
        PerformanceMode.setUserSmooth(context, false)
        MotionPrefs.setLowPerformance(false)
        rawPreferences().edit().clear().commit()
        Prefs.clearCacheForTest()
    }

    @Test
    fun defaultsOffUntilWritten() {
        assertFalse(prefs.hasSmoothMode)
        assertEquals(false, prefs.smoothMode)
        assertEquals(false, PerformanceMode.lowNow)
    }

    @Test
    fun firstInstallSeedsFromDeviceTier() {
        rawPreferences().edit().remove("smooth_mode").commit()
        Prefs.clearCacheForTest()
        PerformanceMode.attach(context)
        val detected = PerformanceMode.detectLow(context)
        assertEquals(detected, Prefs(context).smoothMode)
        assertEquals(detected, PerformanceMode.lowNow)
        assertEquals(detected, PerformanceMode.low.value)
    }

    @Test
    fun userChoiceIsNotOverwrittenByLaterAttach() {
        val detected = PerformanceMode.detectLow(context)
        val opposite = !detected
        prefs.smoothMode = opposite
        PerformanceMode.attach(context)
        assertEquals(opposite, Prefs(context).smoothMode)
        assertEquals(opposite, PerformanceMode.lowNow)
    }

    @Test
    fun setUserSmoothUpdatesPrefsAndSnapshots() {
        PerformanceMode.setUserSmooth(context, true)
        assertTrue(Prefs(context).smoothMode)
        assertTrue(PerformanceMode.lowNow)
        assertTrue(PerformanceMode.low.value)
        assertEquals("true", rawPreferences().getAll()["smooth_mode"].toString())

        PerformanceMode.setUserSmooth(context, false)
        assertFalse(Prefs(context).smoothMode)
        assertFalse(PerformanceMode.lowNow)
        assertFalse(PerformanceMode.low.value)
    }

    @Test
    fun lowPerformanceShortensTransitionsButNotLoops() {
        MotionPrefs.setLowPerformance(false)
        assertEquals(200, MotionPrefs.ms(200, 1f))
        assertEquals(2600, MotionPrefs.loopMs(2600, 1f))

        MotionPrefs.setLowPerformance(true)
        // 0.65 倍：200 -> 130
        assertEquals(130, MotionPrefs.ms(200, 1f))
        // 循环动画不缩短（缩短反而转得更快）
        assertEquals(2600, MotionPrefs.loopMs(2600, 1f))
        // 系统关闭动画时仍保持最小 1ms
        assertEquals(1, MotionPrefs.ms(200, 0f))
    }

    @Test
    fun subSwitchesDefaultOnAndUnfoldIntoFlags() {
        // 总开关关闭时所有降级项都不生效（哪怕子开关默认是开）
        PerformanceMode.setUserSmooth(context, false)
        assertEquals(SmoothFlags.Off, PerformanceMode.flags.value)
        assertEquals(SmoothFlags.Off, PerformanceMode.flagsNow)

        // 打开总开关：五项固定降级与封面默认全部生效
        PerformanceMode.setUserSmooth(context, true)
        val all = PerformanceMode.flags.value
        assertTrue(all.low)
        assertTrue(all.coverOff)
        assertTrue(all.pressOff)
        assertTrue(all.navInstant)
        assertTrue(all.lyricAnimOff)
        assertTrue(all.swipeInstant)
        assertTrue(all.fxOff)
        assertEquals(all, PerformanceMode.flagsNow)

        // 旧版遗留的五个子开关键（例如关掉视觉特效）不再影响结果：五项始终跟随总开关
        rawPreferences().edit()
            .putBoolean("smooth_no_press", false)
            .putBoolean("smooth_instant_nav", false)
            .putBoolean("smooth_no_lyric_anim", false)
            .putBoolean("smooth_instant_swipe", false)
            .putBoolean("smooth_no_fx", false)
            .commit()
        PerformanceMode.attach(context)
        val legacy = PerformanceMode.flags.value
        assertTrue(legacy.pressOff)
        assertTrue(legacy.navInstant)
        assertTrue(legacy.lyricAnimOff)
        assertTrue(legacy.swipeInstant)
        assertTrue(legacy.fxOff)

        // 唯一可单独放回的「不加载封面」：关掉只影响 coverOff，其余降级仍在
        PerformanceMode.setUserNoCover(context, false)
        assertFalse(Prefs(context).smoothNoCover)
        val noCover = PerformanceMode.flags.value
        assertFalse(noCover.coverOff)
        assertTrue(noCover.navInstant)
        assertTrue(noCover.fxOff)
        assertEquals(noCover, PerformanceMode.flagsNow)

        // 关总开关后所有降级立即退出（不会残留任何一层降级）
        PerformanceMode.setUserSmooth(context, false)
        assertEquals(SmoothFlags.Off, PerformanceMode.flags.value)
        assertEquals(SmoothFlags.Off, PerformanceMode.flagsNow)
        assertFalse(PerformanceMode.lowNow)
    }

    @Test
    fun coverSwitchSetterWritesRawKey() {
        PerformanceMode.setUserSmooth(context, true)
        PerformanceMode.setUserNoCover(context, false)
        assertFalse(Prefs(context).smoothNoCover)
        assertEquals("false", rawPreferences().getAll()["smooth_no_cover"].toString())
        assertTrue(PerformanceMode.flags.value.low)
        assertFalse(PerformanceMode.flags.value.coverOff)
        assertTrue(PerformanceMode.flags.value.pressOff)
        assertTrue(PerformanceMode.flags.value.fxOff)
    }

    private fun rawPreferences() =
        context.getSharedPreferences("music_player_prefs", Context.MODE_PRIVATE)
}
