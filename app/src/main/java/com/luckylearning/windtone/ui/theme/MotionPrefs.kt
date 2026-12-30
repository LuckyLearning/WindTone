package com.luckylearning.windtone.ui.theme

import android.provider.Settings
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import kotlin.math.roundToInt

/**
 * 全站动效的「减弱开关」（对齐 `docs/ui/07-spec.html` 的 `prefers-reduced-motion` 兜底）。
 *
 * 设计规范在 Web 侧用媒体查询把所有 transition/animation 压到 .001ms；Compose 侧此前完全没有
 * 对应实现 —— 系统在「开发者选项 → 动画缩放」调到 0（或无障碍里关闭动画）时，App 仍然全速播放，
 * 对前庭敏感用户是实打实的不适。这里把系统动画时长缩放系数读出来，作为所有时长的统一乘数：
 *
 * - 系统 1.0（默认）：完全按 [AppVisual.Motion] 三档走，行为不变；
 * - 系统 0.5：所有动效减半；
 * - 系统 0（关闭动画）：所有 tween 时长压到 1ms（保留一帧，避免 Compose 动画状态机出现 0 时长边界问题）。
 *
 * 两条读取通道，覆盖两种调用点：
 * - [LocalMotionScale] 给组合内使用（`tween(motionMs(…))`）；
 * - [scale] 是进程级快照，给**非组合上下文**用（播放页 `pointerInput` 的动画协程、
 *   `SettingsMotion.slide()` 这类在 `transitionSpec` lambda 里构造的 ContentTransform）。
 *   快照在每次主题重组时同步，用户改系统设置后回到前台即可生效。
 */
object MotionPrefs {
    /** 进程级缩放快照；默认 1，读不到系统设置时按正常速度。 */
    @Volatile
    var scale: Float = 1f
        private set

    /**
     * 低性能模式的时长系数（2026-12-27）：转场整体压到 65%，减少动画期间要画的帧数，
     * 也更快落位到可操作的静止画面。循环动画（[loopMs]）不乘这个系数。
     */
    private const val LOW_PERF_FACTOR = 0.65f

    @Volatile
    private var lowPerformance: Boolean = false

    /** 由 [PerformanceMode] 调用：低性能设备 / 流畅模式下缩短非循环动画时长。 */
    internal fun setLowPerformance(low: Boolean) {
        lowPerformance = low
    }

    /** 读系统动画时长缩放。0 → 归到最小，避免 0 时长动画在 Compose 里的边界行为。 */
    fun readScale(animatorDurationScale: Float): Float =
        if (animatorDurationScale <= 0f || animatorDurationScale.isNaN()) 0f
        else animatorDurationScale.coerceIn(0f, 10f)

    /** 把缩放值发布给非组合上下文（主题根部调用）。 */
    internal fun publish(value: Float) {
        scale = value
    }

    /**
     * 缩放后的时长。**最少 1ms**：0ms 会让部分动画的 `atEnd` 回调在同一帧丢失，
     * 表现为「回弹没落位」「翻页卡在中间」，比慢一点更糟。
     */
    fun ms(base: Int, value: Float = scale): Int {
        val effective = if (lowPerformance) value * LOW_PERF_FACTOR else value
        return (base * effective).roundToInt().coerceAtLeast(1)
    }

    /**
     * 循环动画专用时长。**关闭动画时不能缩到 1ms**：`infiniteRepeatable` 会以每秒上千帧
     * 反复重组，比不减弱更耗电、更卡。这里改成超长周期（视觉上静止在起点），
     * 一次动画跑一整天，等于冻结。
     *
     * 注意这里直接用原始 `value` 而不是 [ms]：低性能模式已经会按 [LocalLowPerformance]
     * 停掉常驻循环动画，没停的那些也不该被缩短周期（缩短反而转得更快）。
     */
    fun loopMs(base: Int, value: Float = scale): Int =
        if (value <= 0f) 86_400_000 else (base * value).roundToInt().coerceAtLeast(1)

    /**
     * 非组合上下文的统一动画规格（`transitionSpec` / 手势回调里用；时长走进程快照）。
     * 业务屏不应再手写 `tween(motionMs(...))` + 各自曲线。
     */
    fun <T> spec(
        baseMs: Int,
        easing: Easing = AppVisual.Motion.Ease,
        value: Float = scale,
    ): FiniteAnimationSpec<T> = tween(ms(baseMs, value), easing = easing)
}

/** 组合内的缩放系数；在 `MusicPlayerTheme` 根部注入，子屏只读这一份。 */
val LocalMotionScale = staticCompositionLocalOf { 1f }

/**
 * 在主题根部读一次系统动画缩放，并同步到进程快照。
 *
 * 用 `remember` 而非每次重组都读 Settings：系统设置变化不会触发本重组，
 * 但 Activity 回到前台会走生命周期状态变化，足以覆盖实际场景。
 */
@Composable
fun rememberMotionScale(): Float {
    val context = LocalContext.current
    val value = remember {
        val raw = runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
        }.getOrDefault(1f)
        MotionPrefs.readScale(raw)
    }
    MotionPrefs.publish(value)
    return value
}

/** 组合内取缩放后的时长；所有 `tween(motionMs(…))` 统一走这里。 */
@Composable
fun motionMs(base: Int): Int = MotionPrefs.ms(base, LocalMotionScale.current)

/** 组合内取循环动画时长：关动画时冻结而非高频重组。 */
@Composable
fun loopMs(base: Int): Int = MotionPrefs.loopMs(base, LocalMotionScale.current)

/** 组合内取缩放后的 tween（Float 专用，歌词透明度 / 呼吸等）。 */
@Composable
fun motionTweenFloat(
    durationMs: Int,
    easing: Easing = AppVisual.Motion.Ease,
) = tween<Float>(motionMs(durationMs), easing = easing)

/** 组合内取统一动画规格：时长走 [motionMs]，曲线走 [AppVisual.Motion]。 */
@Composable
fun <T> motionSpec(
    baseMs: Int = AppVisual.Motion.FastMs,
    easing: Easing = AppVisual.Motion.Ease,
): FiniteAnimationSpec<T> = MotionPrefs.spec(baseMs, easing, LocalMotionScale.current)

/** 系统「关闭动画」时为 true；所有循环 / 常驻动画都应据此冻结。 */
@Composable
fun motionOff(): Boolean = LocalMotionScale.current <= 0f
