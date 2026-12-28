package com.luckylearning.windtone.diag

import android.view.Choreographer
import com.luckylearning.windtone.R
import com.luckylearning.windtone.ui.AppStrings
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * 轻量帧间隔采样（2026-12-28，流畅模式诊断）。
 *
 * 只在诊断页可见时按需采样：用 [Choreographer.FrameCallback] 连续记录 [frames] 帧的
 * vsync 时刻，算平均 FPS、P50/P95/P99 帧间隔与掉帧数，结果写进进程快照，供诊断包和
 * 诊断页读取。**不常驻**：不打开诊断页就不会挂任何帧回调，不影响正常播放。
 *
 * 帧间隔按显示刷新率折算目标帧时长（60Hz → 16.67ms，120Hz → 8.33ms）；掉帧数按
 * `round(interval / target) - 1` 累加，卡顿帧按间隔超过 `1.5 × target` 计数。
 */
object FrameStats {

    data class Snapshot(
        /** 参与统计的帧间隔数量（不是回调次数） */
        val frames: Int = 0,
        val durationMs: Long = 0L,
        val avgFps: Float = 0f,
        val p50Ms: Float = 0f,
        val p95Ms: Float = 0f,
        val p99Ms: Float = 0f,
        val maxMs: Float = 0f,
        val droppedFrames: Int = 0,
        val jankFrames: Int = 0,
        val refreshHz: Float = 60f,
    ) {
        val hasData: Boolean get() = frames > 0
    }

    @Volatile
    private var last: Snapshot = Snapshot()

    /** 最近一次采样结果（未采样时 [Snapshot.hasData] 为 false）。 */
    fun snapshot(): Snapshot = last

    /**
     * 采样 [frames] 个连续帧（至少 2 帧）；需在主线程调用（Choreographer 主 looper）。
     * 失败 / 取消时保留上一次快照。
     */
    suspend fun sample(frames: Int = 90, refreshHz: Float = 60f): Snapshot {
        val count = frames.coerceAtLeast(2)
        val times = LongArray(count)
        val choreographer = Choreographer.getInstance()
        val result = suspendCancellableCoroutine { cont ->
            var index = 0
            val callback = object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    if (!cont.isActive) return
                    times[index++] = frameTimeNanos
                    if (index >= count) {
                        cont.resume(compute(times, refreshHz))
                    } else {
                        choreographer.postFrameCallback(this)
                    }
                }
            }
            cont.invokeOnCancellation { choreographer.removeFrameCallback(callback) }
            choreographer.postFrameCallback(callback)
        }
        last = result
        return result
    }

    internal fun compute(frameTimesNanos: LongArray, refreshHz: Float): Snapshot {
        if (frameTimesNanos.size < 2) return Snapshot(refreshHz = refreshHz)
        val intervals = ArrayList<Float>(frameTimesNanos.size - 1)
        for (i in 1 until frameTimesNanos.size) {
            val ms = (frameTimesNanos[i] - frameTimesNanos[i - 1]) / 1_000_000f
            if (ms > 0f && ms < 10_000f) intervals += ms
        }
        if (intervals.isEmpty()) return Snapshot(refreshHz = refreshHz)
        val sorted = intervals.sorted()
        val total = intervals.sum()
        val n = intervals.size
        val avg = total / n
        val target = 1000f / refreshHz.coerceAtLeast(1f)
        var dropped = 0
        var jank = 0
        for (ms in intervals) {
            dropped += ((ms / target).roundToInt() - 1).coerceAtLeast(0)
            if (ms > target * 1.5f) jank++
        }
        fun pct(p: Float): Float = sorted[((n - 1) * p).roundToInt().coerceIn(0, n - 1)]
        return Snapshot(
            frames = n,
            durationMs = total.roundToInt().toLong(),
            avgFps = if (avg > 0f) 1000f / avg else 0f,
            p50Ms = pct(0.50f),
            p95Ms = pct(0.95f),
            p99Ms = pct(0.99f),
            maxMs = sorted.last(),
            droppedFrames = dropped,
            jankFrames = jank,
            refreshHz = refreshHz,
        )
    }

    fun format(s: Snapshot): String {
        if (!s.hasData) return AppStrings.s(R.string.pf_frame_none)
        return AppStrings.s(
            R.string.pf_frame_sec,
            s.frames,
            s.durationMs,
            s.avgFps,
            s.p50Ms,
            s.p95Ms,
            s.p99Ms,
            s.maxMs,
            s.droppedFrames,
            s.jankFrames,
        )
    }

    fun buildReport(): String = format(last)
}
