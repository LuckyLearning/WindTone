package com.luckylearning.windtone.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.LocalMotionScale
import com.luckylearning.windtone.ui.theme.LocalSmoothFlags
import com.luckylearning.windtone.ui.theme.motionMs
import com.luckylearning.windtone.ui.theme.motionSpec
import kotlin.math.hypot

/**
 * 轻按压回弹：按下缩到 [pressedScale]，抬起用 spring 弹回 1f。
 *
 * 为什么自己写而不只靠 Material ripple：车机中控与手机上，「点到了没」主要靠涟漪，
 * 但涟漪在深色卡片上很淡、在列表行里又常被下一帧重绘盖掉。加一点尺度回弹后，
 * 卡片 / 歌曲行 / 图标按钮按下去有明确的「物理感」，与规范 07-spec 的「播放键按压回弹」同调。
 *
 * 关键取舍：
 * - **不 consume 事件**：只观察按下/抬起，点击与长按照常交给子级/父级，绝不抢手势；
 * - 观察在 [PointerEventPass.Initial]，且按住期间一直留在手势循环里（与 DrawerSwipe 同理），
 *   避免中途被父级重组掐断后 scale 卡在按下态；
 * - 系统关闭动画时 [snap] 直接跳变，不留「按下去弹不回来」的残影。
 */
internal fun Modifier.pressScale(pressedScale: Float = 0.97f): Modifier = composed {
    // 流畅模式「关闭按压回弹」：直接返回原 Modifier，不挂 pointerInput / graphicsLayer，
    // 连动画状态都不创建。读 CompositionLocal 以支持子开关切换后立即恢复 / 关闭。
    val smooth = LocalSmoothFlags.current
    if (smooth.pressOff) return@composed this
    val navInstant = smooth.navInstant
    val motionScale = LocalMotionScale.current
    var pressed by remember { mutableStateOf(false) }
    // 滚动取消按压时用 snap 回到 1，不能再走 spring：spring 会在手指已经滑走之后
    // 继续把这一行的图层缩放好几帧，列表开头就像粘在手指上。
    var snapBack by remember { mutableStateOf(false) }
    // 按下 90ms 干脆落位、抬起 180ms 无过冲回弹：苹果式克制手感，反复点按也不拖沓。
    // 之前 spring(0.6, 420) 有明显回弹超调，快速连点会叠出「抖一下」。
    // 读 State 而不 `by` 解包：只在 graphicsLayer 阶段读缩放值，按压反馈不触发组合期重组。
    val instant = navInstant || motionScale <= 0f
    val scale = animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = if (instant || snapBack) {
            snap<Float>()
        } else if (pressed) {
            motionSpec<Float>(AppVisual.Motion.TapMs, AppVisual.Motion.Ease)
        } else {
            motionSpec<Float>(AppVisual.Motion.FastMs, AppVisual.Motion.Ease)
        },
        label = "pressScale",
    )
    this
        .pointerInput(Unit) {
            val slop = viewConfiguration.touchSlop
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var path = 0f
                pressed = true
                snapBack = false
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        // 横竖任一方向越过 slop 都算滑动：横向 chip 行同样不能缩着跟手。
                        // 手势循环仍留到手指抬起（与 DrawerSwipe 同理，中途退出会卡住后续滑动）。
                        val delta = change.positionChange()
                        path += hypot(delta.x.toDouble(), delta.y.toDouble()).toFloat()
                        if (path > slop) {
                            snapBack = true
                            pressed = false
                        }
                    }
                } finally {
                    pressed = false
                }
            }
        }
        .graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        }
}
