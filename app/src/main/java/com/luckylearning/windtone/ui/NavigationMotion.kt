package com.luckylearning.windtone.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.LocalSmoothFlags
import com.luckylearning.windtone.ui.theme.MotionPrefs
import com.luckylearning.windtone.ui.theme.PerformanceMode
import kotlin.math.roundToInt

/**
 * 全站页面 / Tab / 覆盖层切换动效的唯一真源（v1.3.94 后补齐）。
 *
 * 设计口径（与 `docs/ui/07-spec.html` 与 `SettingsMotion` 一致）：
 * - **底部四 Tab**：整屏横向滑动，新页从右 / 左推入，旧页只退 1/4 屏宽 + 淡出，
 *   保留前后层次，不做「传送带」式整屏同速平移；
 * - **页内标签 / 分段**：轻量的短距横滑 + 淡入淡出，不抢主导航的戏；
 * - **全屏下钻（设置 / 报告 / 日历 / 下载管理等）**：从右侧推入 + 淡入；
 * - **播放页**：从底部上推 + 淡入；
 * - 所有时长走 [MotionPrefs] 系统动画缩放，用户在系统里关闭动画时自动收敛到 1ms。
 */
internal object NavigationMotion {

    /** 旧页退出的屏宽比例：与 [SettingsMotion] 同口径，让新页盖在旧页上形成层次。 */
    internal const val TrailingRatio = 0.25f

    /** 页内标签的进入位移比例（比整屏轻，避免切标签像切页）。 */
    private const val SectionEnterRatio = 0.18f
    private const val SectionExitRatio = 0.08f

    private fun slideSpec() = MotionPrefs.spec<IntOffset>(
        AppVisual.Motion.BaseMs,
        AppVisual.Motion.Ease,
    )
    private fun fadeSpec() = MotionPrefs.spec<Float>(
        AppVisual.Motion.FastMs,
        AppVisual.Motion.Ease,
    )

    /** 流畅模式「页面即时切换」：默认读进程快照，调用方也可显式传组合内读到的值。 */
    private fun instant(instant: Boolean) = instant || PerformanceMode.flagsNow.navInstant

    private val instantTransform: ContentTransform
        get() = EnterTransition.None togetherWith ExitTransition.None

    /** 页内横向切换（首页四分类 / 「我的」音乐与歌单分段 / 在线分区）。 */
    fun section(forward: Boolean, instant: Boolean = false): ContentTransform {
        if (instant(instant)) return instantTransform
        val enter = slideInHorizontally(slideSpec()) { width ->
            val d = (width * SectionEnterRatio).toInt()
            if (forward) d else -d
        } + fadeIn(fadeSpec())
        val exit = slideOutHorizontally(slideSpec()) { width ->
            val d = (width * SectionExitRatio).toInt()
            if (forward) -d else d
        } + fadeOut(fadeSpec())
        return enter togetherWith exit
    }

    /** 全屏覆盖层「下钻 / 返回」：前进从右推入，返回从左推入；旧层只退 1/4 并淡出。 */
    fun drill(forward: Boolean = true, instant: Boolean = false): ContentTransform =
        if (instant(instant)) instantTransform
        else enterDrill(forward, false) togetherWith exitDrill(forward, false)

    /** 标题只做淡入淡出：与返回键同栏，不横向滑过按钮、不撑动栏宽。 */
    fun titleFade(instant: Boolean = false): ContentTransform {
        if (instant(instant)) return instantTransform
        val spec = MotionPrefs.spec<Float>(AppVisual.Motion.FastMs, AppVisual.Motion.Ease)
        return fadeIn(spec) togetherWith fadeOut(spec)
    }

    fun enterDrill(forward: Boolean = true, instant: Boolean = false): EnterTransition {
        if (instant(instant)) return EnterTransition.None
        return slideInHorizontally(slideSpec()) { width -> if (forward) width else -width } +
            fadeIn(fadeSpec())
    }

    fun exitDrill(forward: Boolean = true, instant: Boolean = false): ExitTransition {
        if (instant(instant)) return ExitTransition.None
        return slideOutHorizontally(slideSpec()) { width ->
            val back = (width * TrailingRatio).toInt()
            if (forward) -back else back
        } + fadeOut(fadeSpec())
    }

    /** 播放页 / 底部弹层：从底部上推并淡入。 */
    fun sheetUp(instant: Boolean = false): ContentTransform =
        if (instant(instant)) instantTransform else enterSheetUp(false) togetherWith exitSheetDown(false)

    fun enterSheetUp(instant: Boolean = false): EnterTransition {
        if (instant(instant)) return EnterTransition.None
        return slideInVertically(
            MotionPrefs.spec<IntOffset>(AppVisual.Motion.BaseMs + 40, AppVisual.Motion.Ease),
        ) { it } + fadeIn(fadeSpec())
    }

    fun exitSheetDown(instant: Boolean = false): ExitTransition {
        if (instant(instant)) return ExitTransition.None
        return slideOutVertically(
            MotionPrefs.spec<IntOffset>(AppVisual.Motion.BaseMs, AppVisual.Motion.Ease),
        ) { it } + fadeOut(fadeSpec())
    }
}

/**
 * 底部四 Tab 与主内容区的滑动宿主：**所有槽位常驻组合**，切 Tab 只切可见与动画偏移。
 *
 * 为什么不用裸 `AnimatedContent`：
 * - `OnlinePage` 把歌单 / 榜单详情、滚动位置与缓存放在自己顶层 `remember` 里，
 *   仅靠 `active` 控制是否渲染；一旦被 `AnimatedContent` 移出组合，切回来整页重建。
 * - 这里每帧只组合可见的「当前页 + 退场页」，隐藏页留着 `remember` 但跳过绘制与语义，
 *   既保留状态与滚动位置，又不在后台产生绘制开销。
 *
 * @param targetSlot 当前目标槽位；变化时触发一次滑动过渡。
 * @param slotOrder 槽位在水平导航轴上的次序（值越大越靠右），方向由新旧槽位自动推导，
 *                  避免漏设某个入口的方向标志。
 * @param slotCount 槽位总数；槽位顺序固定，不随路由变化。
 * @param content 槽位渲染：[visible] 为该槽位当前是否参与显示（退场页仍为 true）。
 */
@Composable
internal fun TabTransitionHost(
    targetSlot: Int,
    slotOrder: IntArray,
    slotCount: Int,
    modifier: Modifier = Modifier,
    content: @Composable (slot: Int, visible: Boolean) -> Unit,
) {
    val density = LocalDensity.current
    val navInstant = LocalSmoothFlags.current.navInstant
    val progress = remember { Animatable(1f) }
    var currentSlot by remember { mutableIntStateOf(targetSlot) }
    var outgoingSlot by remember { mutableStateOf<Int?>(null) }
    var direction by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(targetSlot, navInstant) {
        if (navInstant) {
            // 即时切换：不保留退场页、不跑滑动动画，一帧内切到目标槽位。
            outgoingSlot = null
            currentSlot = targetSlot
            progress.snapTo(1f)
            return@LaunchedEffect
        }
        if (targetSlot == currentSlot) return@LaunchedEffect
        val previous = currentSlot
        outgoingSlot = previous
        direction = if (slotOrder.getOrElse(targetSlot) { 0 } >= slotOrder.getOrElse(previous) { 0 }) 1f else -1f
        currentSlot = targetSlot
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = MotionPrefs.spec<Float>(
                AppVisual.Motion.BaseMs,
                AppVisual.Motion.Ease,
            ),
        )
        outgoingSlot = null
    }

    BoxWithConstraints(modifier.clipToBounds()) {
        val widthPx = with(density) { maxWidth.toPx() }
        val out = outgoingSlot

        // 槽位一旦显示过就保持 mounted（传给页面的 visible 恒为 true）：
        // 页面里的 `if (visible)` 只做「首次进入前不组合」的门闩，切走不再卸载整页，
        // 切回来不必重新组合整页、页面内状态也保留。隐藏槽位由外层跳过绘制与触摸。
        val everMounted = remember { BooleanArray(slotCount) }

        // 每个槽位固定在同一个组合位置：不再按「可见 / 退场 / 不可见」换到不同的 Box
        // 分支里（那样页面子树会在分支间搬家、被卸载重建，切 Tab 第一帧要重新组合整页）。
        // 位移在 layout 阶段、透明度在 layer 阶段读 progress —— 动画期间零重组；
        // 之前在组合期读 progress.value，每帧重组整个宿主，且带动两页内容重走组合，
        // 实测切 Tab 有几帧 150~250ms 的长帧。
        for (slot in 0 until slotCount) {
            val active = slot == currentSlot
            val leaving = slot == out
            val shown = active || leaving
            if (shown) everMounted[slot] = true
            val mounted = everMounted[slot]
            Box(
                Modifier
                    .fillMaxSize()
                    .zIndex(if (active) 1f else 0f)
                    .then(
                        if (shown) {
                            // 位移与透明度都走 graphicsLayer（只改图层参数）：
                            // 若位移用 `Modifier.offset { progress.value }`，每帧读状态会让
                            // 整个页面子树重新 layout/measure，切 Tab 会掉十几帧 150ms 长帧。
                            Modifier.graphicsLayer {
                                val p = progress.value.coerceIn(0f, 1f)
                                // 进入页从侧边推入；退场页只退 1/4 屏宽，保有前后层次
                                translationX = if (active) {
                                    direction * (1f - p) * widthPx
                                } else {
                                    -direction * p * widthPx * NavigationMotion.TrailingRatio
                                }
                                alpha = if (active) p else 1f - p
                            }
                        } else {
                            Modifier
                                // 不可见槽位：保留组合（状态与滚动位置不丢），但跳过绘制、
                                // 清掉无障碍语义，并吞掉穿透下来的触摸（不能点到隐藏页的按钮）
                                .drawWithContent { }
                                .clearAndSetSemantics { }
                                .pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            awaitPointerEvent(PointerEventPass.Initial)
                                                .changes.forEach { it.consume() }
                                        }
                                    }
                                }
                        }
                    ),
                contentAlignment = Alignment.TopStart,
            ) {
                content(slot, mounted)
            }
        }
    }
}
