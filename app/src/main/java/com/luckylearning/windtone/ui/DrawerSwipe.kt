package com.luckylearning.windtone.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs

/**
 * 抽屉手势的稳定状态容器：回调 + **跟手进度**。
 *
 * 挂在页面上的手势如果用 `pointerInput(onOpen)`，父级每次重组都会换一个 lambda，
 * 手势协程跟着重启。播放进度大约每秒重组一次，滑到一半会被掐掉。
 * 回调与进度都放进稳定对象，手势循环里读字段，重组不再拆掉正在进行的滑动。
 *
 * [progress] 是 0..1 的抽屉露出比例，拖动中由 [drawerSwipe] 实时写入，
 * 抽屉本体据此做逐帧位移（真跟手，而不是松手后才弹出来）。松手后：
 *  - 达标（或向右速度够快）→ [onOpen] 被调用，[progress] 归零，改由 `open=true`
 *    的正式 AnimatedVisibility 接管后续展开；
 *  - 不达标 → [progress] 归零，抽屉无声收回去。
 */
internal class DrawerOpener {
    var onOpen: () -> Unit = {}

    /** 跟手进度 0..1；只有拖动中非 0，松手必定归零（展开交给 open 状态）。 */
    var progress by mutableFloatStateOf(0f)

    /** 本次拖动是否处于「已被判定为开抽屉」的方向；YIELD 后立刻归零。 */
    var dragging: Boolean = false
}

/**
 * 右滑开抽屉，和子级纵向列表抢同一根手指时怎么判。
 *
 * 洛雪页把这个手势挂在整页的祖先上。`detectHorizontalDragGestures` 一旦水平位移过了
 * slop 就会 consume 后续事件，排行榜的 LazyColumn 在 Main pass 里再也拿不到这段拖动，
 * 手指不松开列表就停住，松开后再滑又正常 —— 「一卡一卡」。
 * 纵向分量不小于横向时必须让给列表；只有明显向右、并且滑得够长，才打开抽屉。
 */
internal object DrawerSwipe {
    enum class Decision { PENDING, OPEN, YIELD }

    fun decide(dx: Float, dy: Float, slop: Float): Decision {
        val ax = abs(dx)
        val ay = abs(dy)
        if (ax < slop && ay < slop) return Decision.PENDING
        if (ay >= ax) return Decision.YIELD
        return if (dx > 0f) Decision.OPEN else Decision.YIELD
    }
}

/**
 * 挂在纵向列表的**祖先**上。在 Initial pass 里观察，未判定或判定为纵向时不 consume，
 * 子列表照常滚动；只有判定为向右开抽屉之后才 consume。
 *
 * 判定为纵向之后**不能退出**这次手势。[awaitEachGesture] 在块返回时会去等全部手指抬起。
 * 手指还按着就退出，再碰上列表被详情页拆出组合，这次等待会把后面的滑动一起停住。
 * 所以纵向让出后继续看到松手，只是不再 consume。
 */
internal fun Modifier.drawerSwipe(enabled: Boolean, opener: DrawerOpener): Modifier {
    if (!enabled) return this
    return pointerInput(opener) {
        val slop = viewConfiguration.touchSlop
        val openDistance = 72.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var dx = 0f
            var dy = 0f
            // 记「当前」判定，而不是「曾经打开过」：先右滑再转纵向，松手不能开抽屉。
            var decision = DrawerSwipe.Decision.PENDING
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        // 只在「松手瞬间仍是向右」时才真正打开；转向纵向后 progress 已归零。
                        if (decision == DrawerSwipe.Decision.OPEN && dx >= openDistance) opener.onOpen()
                        break
                    }
                    val delta = change.positionChange()
                    dx += delta.x
                    dy += delta.y
                    decision = DrawerSwipe.decide(dx, dy, slop)
                    when (decision) {
                        DrawerSwipe.Decision.PENDING -> Unit
                        // 让给列表：立即清掉跟手进度（否则转纵向后抽屉会卡在半开），
                        // 但手指还按着，循环留到松手（see 上方注释）。
                        DrawerSwipe.Decision.YIELD -> {
                            opener.dragging = false
                            opener.progress = 0f
                        }
                        DrawerSwipe.Decision.OPEN -> {
                            change.consume()
                            opener.dragging = true
                            // 真跟手：按手指位移线性映射到 0..1，滑够 openDistance 时满开。
                            opener.progress = (dx / openDistance).coerceIn(0f, 1f)
                        }
                    }
                }
            } finally {
                // 松手 / 取消一律清掉：后续展开由 open=true 的正式动画接管，
                // 两套动画同时写同一个 offset 会打架。
                opener.dragging = false
                opener.progress = 0f
            }
        }
    }
}

/**
 * 共享的抽屉手势状态：抽屉本体和三个页面（曲库 / 在线 / 云盘）的手势都读同一个实例，
 * 跟手进度才能从手势传到抽屉。默认实例让单测里单独挂 `drawerSwipe` 也能工作。
 */
private val DefaultDrawerOpener = DrawerOpener()
internal val LocalDrawerOpener = compositionLocalOf { DefaultDrawerOpener }

/** 测试和一次性调用。页面上要传 [remember] 过的 [DrawerOpener]，避免重组重启手势。 */
internal fun Modifier.drawerSwipe(enabled: Boolean, onOpen: () -> Unit): Modifier {
    val opener = DrawerOpener()
    opener.onOpen = onOpen
    return drawerSwipe(enabled, opener)
}
