package com.luckylearning.windtone.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 帧间隔统计纯函数回归（[FrameStats.compute]）。
 *
 * 诊断页 / 诊断包里的「流畅模式是否真的不卡」全靠这组数字，算错不会崩、只会给出
 * 看起来合理的假数据，所以这里钉死三件事：稳态帧不误报掉帧、卡顿帧能被计数、
 * 异常间隔样本被丢弃而不是把均值拉爆。
 */
class FrameStatsTest {

    private val frame60 = 16_666_667L

    private fun times(vararg intervalsMs: Long): LongArray {
        val out = LongArray(intervalsMs.size + 1)
        for (i in intervalsMs.indices) {
            out[i + 1] = out[i] + intervalsMs[i] * 1_000_000L
        }
        return out
    }

    @Test
    fun steady60HzHasNoDroppedOrJankFrames() {
        val n = 30
        val s = FrameStats.compute(LongArray(n + 1) { it * frame60 }, refreshHz = 60f)
        assertEquals(n, s.frames)
        assertEquals(60f, s.avgFps, 0.2f)
        assertEquals(0, s.droppedFrames)
        assertEquals(0, s.jankFrames)
        assertEquals(16.67f, s.p50Ms, 0.05f)
        assertEquals(16.67f, s.p99Ms, 0.05f)
        assertTrue(s.hasData)
    }

    @Test
    fun steady120HzTargetsDoubleFrameRate() {
        val frame120 = 8_333_333L
        val n = 20
        val s = FrameStats.compute(LongArray(n + 1) { it * frame120 }, refreshHz = 120f)
        assertEquals(n, s.frames)
        assertEquals(120f, s.avgFps, 0.5f)
        assertEquals(0, s.droppedFrames)
        assertEquals(0, s.jankFrames)
    }

    @Test
    fun jankyFrameCountsAsDroppedAndJank() {
        // 9 帧正常 + 1 帧 50ms（跳了 3 帧）
        val times = times(
            17, 16, 17, 16, 17, 17, 16, 17, 16, 50,
        )
        val s = FrameStats.compute(times, refreshHz = 60f)
        assertEquals(10, s.frames)
        assertEquals(1, s.jankFrames)
        // 50ms / 16.67ms ≈ 3 → 丢 2 帧
        assertEquals(2, s.droppedFrames)
        assertEquals(50f, s.maxMs, 0.05f)
        assertEquals(50f, s.p95Ms, 0.05f)
        assertTrue(s.avgFps < 60f)
    }

    @Test
    fun fewerThanTwoFramesHasNoData() {
        assertFalse(FrameStats.compute(LongArray(0), 60f).hasData)
        val one = FrameStats.compute(longArrayOf(123L), 60f)
        assertFalse(one.hasData)
        assertEquals(0, one.frames)
        assertEquals(60f, one.refreshHz, 0.01f)
    }

    @Test
    fun ignoresNonPositiveAndAbsurdIntervals() {
        // 0ms 与 20s 间隔不参与统计，否则均值会被拉爆
        val s = FrameStats.compute(
            longArrayOf(
                0L,
                16_000_000L,        // +16ms 有效
                16_000_000L,        // +0ms 丢弃
                20_016_000_000L,    // +20s 丢弃
                20_032_000_000L,    // +16ms 有效
                20_032_000_000L,    // +0ms 丢弃
            ),
            refreshHz = 60f,
        )
        assertEquals(2, s.frames)
        assertEquals(62.5f, s.avgFps, 0.1f)
        assertEquals(16f, s.maxMs, 0.05f)
        assertEquals(0, s.droppedFrames)
    }
}
