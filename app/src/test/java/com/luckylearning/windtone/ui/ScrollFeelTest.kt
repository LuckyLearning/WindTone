package com.luckylearning.windtone.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.exp

/**
 * 预取窗口的纯计算，加上一次样条衰减甩动：
 * 默认只准备下一行，快速甩动时每一帧都会有行赶不上组合。
 */
class ScrollFeelTest {

    @Test
    fun lookaheadMatchesDeltaOverStrideAndStaysInsideCap() {
        assertEquals(0, prefetchLookahead(0f, 200f, ScrollPrefetchMaxAhead))
        assertEquals(1, prefetchLookahead(40f, 200f, ScrollPrefetchMaxAhead))
        assertEquals(3, prefetchLookahead(600f, 200f, ScrollPrefetchMaxAhead))
        assertEquals(ScrollPrefetchMaxAhead, prefetchLookahead(5_000f, 200f, ScrollPrefetchMaxAhead))
        assertEquals(0, prefetchLookahead(100f, 0f, ScrollPrefetchMaxAhead))
    }

    @Test
    fun fastFlingComposesFewerRowsOnTheCriticalFrame() {
        // 60Hz 上一次很快的甩动：初速 36000 px/s ≈ 第一帧 600px。
        // 紧凑歌曲行约 160px，开头几帧能跨过三行以上。默认预取只准备下一行。
        // 指数衰减只用来生成逐帧位移，比较的是预取窗口，不是 Android 私有样条表。
        val stride = 160f
        val deltas = exponentialFlingDeltas(
            initialVelocityPxPerSec = 36_000f,
            tauSeconds = 0.22,
            frameSeconds = 1.0 / 60.0,
        )
        val defaultLate = lateRows(deltas, stride, maxAhead = 1)
        val urgentLate = lateRows(deltas, stride, maxAhead = ScrollPrefetchMaxUrgent)
        val scheduledLate = lateRows(deltas, stride, maxAhead = ScrollPrefetchMaxAhead)
        val report = buildString {
            appendLine("{")
            appendLine("  \"model\": \"exponential fling, tau 220ms, 60fps, 160px row\",")
            appendLine("  \"initialVelocityPxPerSec\": 36000,")
            appendLine("  \"firstFramePx\": ${deltas.firstOrNull() ?: 0f},")
            appendLine("  \"frames\": ${deltas.size},")
            appendLine("  \"distancePx\": ${"%.1f".format(deltas.sum())},")
            appendLine("  \"lateRowsDefaultAhead1\": $defaultLate,")
            appendLine("  \"lateRowsUrgentAhead${ScrollPrefetchMaxUrgent}\": $urgentLate,")
            appendLine("  \"lateRowsScheduledAhead${ScrollPrefetchMaxAhead}\": $scheduledLate")
            appendLine("}")
        }
        val out = File("/opt/cursor/artifacts")
        if (out.isDirectory || out.mkdirs()) {
            File(out, "scroll-fling-simulation.json").writeText(report)
        }
        assertTrue("第一帧应跨过不止一行，实际 ${deltas.firstOrNull()} px", (deltas.firstOrNull() ?: 0f) > stride)
        assertTrue(
            "紧急预取（$urgentLate）应少于默认只看下一行（$defaultLate）",
            urgentLate < defaultLate,
        )
        assertTrue(
            "按帧位移排满的预取（$scheduledLate）应少于只紧急准备 ${ScrollPrefetchMaxUrgent} 行（$urgentLate）",
            scheduledLate < urgentLate,
        )
    }
}

/** 这一帧新进入视口、但上一帧没排上预取的行数。 */
internal fun lateRows(deltas: List<Float>, stride: Float, maxAhead: Int): Int {
    var pos = 0f
    var preparedThrough = 0
    var late = 0
    for (delta in deltas) {
        if (delta <= 0f) continue
        val next = pos + delta
        val firstEntered = (pos / stride).toInt() + 1
        val lastEntered = (next / stride).toInt()
        for (index in firstEntered..lastEntered) {
            if (index > preparedThrough) late++
        }
        val anchor = (next / stride).toInt()
        preparedThrough = maxOf(preparedThrough, anchor + prefetchLookahead(delta, stride, maxAhead))
        pos = next
    }
    return late
}

private fun exponentialFlingDeltas(
    initialVelocityPxPerSec: Float,
    tauSeconds: Double,
    frameSeconds: Double,
): List<Float> {
    val deltas = ArrayList<Float>()
    var velocity = initialVelocityPxPerSec.toDouble()
    while (velocity > 40.0 && deltas.size < 180) {
        deltas += (velocity * frameSeconds).toFloat()
        velocity *= exp(-frameSeconds / tauSeconds)
    }
    return deltas
}
