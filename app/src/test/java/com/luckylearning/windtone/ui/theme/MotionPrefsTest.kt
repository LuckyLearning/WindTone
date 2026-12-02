package com.luckylearning.windtone.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 减弱动效令牌：系统动画缩放映射到时长。
 *
 * 规范 07-spec 要求 prefers-reduced-motion 兜底；Web 侧靠媒体查询，
 * Compose 侧靠这里。钉住两个容易回归的点：
 *  - 关动画时普通动画压到 1ms（不能是 0，Compose 的 atEnd 会丢）；
 *  - 关动画时**循环动画冻结**成超长周期，绝不能缩到 1ms，否则 infiniteRepeatable
 *    每秒重组上千帧，比不减弱还卡。
 */
class MotionPrefsTest {

    @Test
    fun normalScaleKeepsDesignTokens() {
        assertEquals(180, MotionPrefs.ms(180, 1f))
        assertEquals(260, MotionPrefs.ms(260, 1f))
        assertEquals(120, MotionPrefs.ms(120, 1f))
    }

    @Test
    fun halfScaleHalvesDuration() {
        assertEquals(130, MotionPrefs.ms(260, 0.5f))
    }

    @Test
    fun zeroScaleClampsToOneMillisecond() {
        assertEquals(1, MotionPrefs.ms(260, 0f))
        assertEquals(1, MotionPrefs.ms(260, -1f))
    }

    @Test
    fun zeroScaleFreezesLoopAnimation() {
        val frozen = MotionPrefs.loopMs(2600, 0f)
        assertTrue("循环动画关动画时必须冻结，不能缩到 1ms", frozen > 1_000_000)
        assertEquals(1300, MotionPrefs.loopMs(2600, 0.5f))
    }

    @Test
    fun readScaleClampsInvalidValues() {
        assertEquals(0f, MotionPrefs.readScale(0f))
        assertEquals(0f, MotionPrefs.readScale(Float.NaN))
        assertEquals(10f, MotionPrefs.readScale(99f))
    }
}
