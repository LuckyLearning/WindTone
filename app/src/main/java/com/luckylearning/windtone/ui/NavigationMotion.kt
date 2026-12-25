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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.MotionPrefs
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

    private fun slideSpec() = tween<IntOffset>(
        MotionPrefs.ms(AppVisual.Motion.BaseMs),
        easing = AppVisual.Motion.Ease,
    )
    private fun fadeSpec() = tween<Float>(
        MotionPrefs.ms(AppVisual.Motion.FastMs),
        easing = AppVisual.Motion.Ease,
    )

    /** 页内横向切换（首页四分类 / 「我的」音乐与歌单分段 / 在线分区）。 */
    fun section(forward: Boolean): ContentTransform {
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

    /** 全屏覆盖层「下钻」：从右侧滑入、旧层只退 1/4 并淡出。 */
    fun drill(): ContentTransform = enterDrill() togetherWith exitDrill()

    fun enterDrill(): EnterTransition =
        slideInHorizontally(slideSpec()) { it } + fadeIn(fadeSpec())

    fun exitDrill(): ExitTransition =
        slideOutHorizontally(slideSpec()) { width -> -(width * TrailingRatio).toInt() } +
            fadeOut(fadeSpec())

    /** 播放页 / 底部弹层：从底部上推并淡入。 */
    fun sheetUp(): ContentTransform = enterSheetUp() togetherWith exitSheetDown()

    fun enterSheetUp(): EnterTransition =
        slideInVertically(
            tween(MotionPrefs.ms(AppVisual.Motion.BaseMs + 40), easing = AppVisual.Motion.Ease),
        ) { it } + fadeIn(fadeSpec())

    fun exitSheetDown(): ExitTransition =
        slideOutVertically(
            tween(MotionPrefs.ms(AppVisual.Motion.BaseMs), easing = AppVisual.Motion.Ease),
        ) { it } + fadeOut(fadeSpec())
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
    val progress = remember { Animatable(1f) }
    var currentSlot by remember { mutableIntStateOf(targetSlot) }
    var outgoingSlot by remember { mutableStateOf<Int?>(null) }
    var direction by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(targetSlot) {
        if (targetSlot == currentSlot) return@LaunchedEffect
        val previous = currentSlot
        outgoingSlot = previous
        direction = if (slotOrder.getOrElse(targetSlot) { 0 } >= slotOrder.getOrElse(previous) { 0 }) 1f else -1f
        currentSlot = targetSlot
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween<Float>(
                MotionPrefs.ms(AppVisual.Motion.BaseMs),
                easing = AppVisual.Motion.Ease,
            ),
        )
        outgoingSlot = null
    }

    BoxWithConstraints(modifier.clipToBounds()) {
        val widthPx = with(density) { maxWidth.toPx() }
        val p = progress.value.coerceIn(0f, 1f)
        val out = outgoingSlot

        // 不可见槽位：保留组合（remember 状态不丢），但跳过绘制并清掉无障碍语义。
        for (slot in 0 until slotCount) {
            if (slot == currentSlot || slot == out) continue
            Box(
                Modifier
                    .fillMaxSize()
                    .drawWithContent { }
                    .clearAndSetSemantics { },
                contentAlignment = Alignment.TopStart,
            ) {
                content(slot, false)
            }
        }
        // 退场页在下层：新页从侧边推入时能看到旧页退 1/4 屏宽的层次感。
        if (out != null) {
            val x = -direction * p * widthPx * NavigationMotion.TrailingRatio
            Box(
                Modifier
                    .fillMaxSize()
                    .offset { IntOffset(x.roundToInt(), 0) }
                    .alpha(1f - p),
            ) {
                content(out, true)
            }
        }
        val enterX = direction * (1f - p) * widthPx
        Box(
            Modifier
                .fillMaxSize()
                .offset { IntOffset(enterX.roundToInt(), 0) }
                .alpha(p),
        ) {
            content(currentSlot, true)
        }
    }
}
