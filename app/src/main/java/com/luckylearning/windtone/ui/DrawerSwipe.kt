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
import androidx.compose.runtime.mutableStateOf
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
 * 抽屉本体据此做逐帧位移（真跟手）。松手后 [dragging] 归零但**保留最后的 progress**，
 * 由 `open` 状态的 spring 动画从手指离开的位置继续走到终点 —— 不回跳、不瞬移。
 *
 * [dragging] 必须是可观察状态。它只在手势协程里改，松手时 progress 往往不变，
 * 如果它是普通字段，组合不会重组，`LibraryDrawer` 的落位动画就不会启动。
 * 抽屉停在半开、遮罩还在吃触摸，页面看起来整块偏到右边而且点不动。
 *
 * 行程刻意分成两档：视觉满开 [FullDragDistance] 接近抽屉宽度（拉的过程看得见），
 * 松手判定 [CommitDistance] 只需约三成（短滑也能开，剩余行程交给 spring 补足）。
 */
internal class DrawerOpener {
    var onOpen: () -> Unit = {}

    /** 跟手进度 0..1；松手后保留给落位动画，下一次手势按下时才归零。 */
    var progress by mutableFloatStateOf(0f)

    /** 本次拖动是否处于「已被判定为开抽屉」的方向；YIELD 或松手后立刻归零。 */
    var dragging by mutableStateOf(false)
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

    /** 视觉满开所需位移：接近抽屉宽度，手指划一小段就把整块弹出来的「死快」由此消除。 */
    val FullDragDistance = 200.dp

    /** 松手判定：滑过约三成抽屉宽即算「要打开」，剩余行程交给 spring 自然走完。 */
    val CommitDistance = 84.dp

    /** 手指位移 → 跟手进度；线性映射，滑够 [FullDragDistance] 才满开。 */
    fun progressFor(dx: Float, fullDistancePx: Float): Float =
        (dx / fullDistancePx).coerceIn(0f, 1f)

    /** 松手是否算「要打开」；方向已在 [decide] 里判过，这里只看距离。 */
    fun shouldCommit(dx: Float, commitDistancePx: Float): Boolean = dx >= commitDistancePx

    fun decide(dx: Float, dy: Float, slop: Float): Decision {
        val ax = abs(dx)
        val ay = abs(dy)
        if (ax < slop && ay < slop) return Decision.PENDING
        if (ay >= ax) return Decision.YIELD
        return if (dx > 0f) Decision.OPEN else Decision.YIELD
    }
}

/**
 * 挂在纵向列表的**祖先**上。
 *
 * 位移在 Initial pass 里累计（此时子级还没 consume，横向、纵向都能看到）。
 * 是否抢走手势要等 Final pass：子级的横向滚动（筛选 chip、最近浏览封面、
 * 搜索源切换）在 Main pass 里会 consume。它们已经接住的右滑不能再拿来开抽屉，
 * 否则 chip 行滑到一半被抽屉截走，松手后列表也停住。
 * 子级没接的右滑（曲库、榜单、歌单网格的空白处）才 consume，抽屉跟手。
 *
 * 判定为纵向、或子级已经接住之后**不能退出**这次手势。
 * [awaitEachGesture] 在块返回时会去等全部手指抬起。手指还按着就退出，
 * 再碰上列表被详情页拆出组合，这次等待会把后面的滑动一起停住。
 * 所以让出后继续看到松手，只是不再 consume。
 */
internal fun Modifier.drawerSwipe(enabled: Boolean, opener: DrawerOpener): Modifier {
    if (!enabled) return this
    return pointerInput(opener) {
        val slop = viewConfiguration.touchSlop
        val fullDistancePx = DrawerSwipe.FullDragDistance.toPx()
        val commitDistancePx = DrawerSwipe.CommitDistance.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // 新手势从 0 开始；此时 dragging=false，不会打断上一次的落位动画。
            opener.progress = 0f
            var dx = 0f
            var dy = 0f
            // 记「当前」判定，而不是「曾经打开过」：先右滑再转纵向，松手不能开抽屉。
            var decision = DrawerSwipe.Decision.PENDING
            // 子级一旦在越过 slop 之后接住了这次手势，后面整段都归它。
            // 否则横向行滚到边缘、不再 consume 的那几像素会把抽屉重新拉出来。
            var childClaimed = false
            try {
                while (true) {
                    val initial = awaitPointerEvent(PointerEventPass.Initial)
                    val change = initial.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        // 只在「松手瞬间仍是向右、且没有被子级接走」时才打开。
                        if (!childClaimed &&
                            decision == DrawerSwipe.Decision.OPEN &&
                            DrawerSwipe.shouldCommit(dx, commitDistancePx)
                        ) opener.onOpen()
                        break
                    }
                    // Initial 时子级还没 consume，positionChange 是完整位移。
                    val delta = change.positionChange()
                    dx += delta.x
                    dy += delta.y
                    decision = DrawerSwipe.decide(dx, dy, slop)
                    val finalEvent = awaitPointerEvent(PointerEventPass.Final)
                    val finalChange = finalEvent.changes.firstOrNull { it.id == down.id }
                    if (decision != DrawerSwipe.Decision.PENDING && finalChange?.isConsumed == true) {
                        childClaimed = true
                    }
                    if (!childClaimed && decision == DrawerSwipe.Decision.OPEN) {
                        finalChange?.consume()
                        opener.dragging = true
                        // 真跟手：位移线性映射到 0..1，滑够 fullDistancePx 才满开。
                        opener.progress = DrawerSwipe.progressFor(dx, fullDistancePx)
                    } else if (decision != DrawerSwipe.Decision.PENDING) {
                        // 让给列表或横向子滚动：立即清掉跟手进度（否则会卡在半开），
                        // 但手指还按着，循环留到松手。
                        opener.dragging = false
                        opener.progress = 0f
                    }
                }
            } finally {
                // 只清 dragging，**不把 progress 归零**：保留手指离开时的位置，
                // 让 open 状态的 spring 从那里继续落位，而不是先缩回再弹出。
                opener.dragging = false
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
