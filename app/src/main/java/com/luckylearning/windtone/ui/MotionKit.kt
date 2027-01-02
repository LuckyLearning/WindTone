package com.luckylearning.windtone.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.state.PlaybackProgress
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.LocalLowPerformance
import com.luckylearning.windtone.ui.theme.LocalMotionScale
import com.luckylearning.windtone.ui.theme.LocalSmoothFlags
import com.luckylearning.windtone.ui.theme.MotionPrefs
import com.luckylearning.windtone.ui.theme.loopMs
import com.luckylearning.windtone.ui.theme.motionMs
import com.luckylearning.windtone.ui.theme.motionOff
import com.luckylearning.windtone.ui.theme.motionSpec
import kotlin.math.abs

/**
 * 全站「状态变化」的共用动效原语（苹果式统一语言）。
 *
 * 与 [NavigationMotion]（页面 / Tab 级转场）分工：这里管的是**控件级**状态变化 ——
 * 出现 / 消失、展开 / 收起、图标交换、选中变色、加载圈、进度插值。
 * 全部时长走 [motionMs]、曲线走 [AppVisual.Motion]，系统关闭动画或流畅模式即时切换时
 * 自动收敛到 1ms，绝不出现「关了动画还在转」的控件。
 */

/** 出现 / 消失：轻上浮 + 淡入淡出，用于提示条、徽标、迷你播放条、选中操作栏。 */
internal fun appearEnter(
    slideDp: Int = 8,
    instant: Boolean = false,
    baseMs: Int = AppVisual.Motion.FastMs,
): EnterTransition = if (instant) {
    EnterTransition.None
} else {
    fadeIn(MotionPrefs.spec(baseMs, AppVisual.Motion.Ease)) +
        slideInVertically(MotionPrefs.spec(baseMs, AppVisual.Motion.Ease)) { slideDp }
}

internal fun appearExit(
    slideDp: Int = 6,
    instant: Boolean = false,
    baseMs: Int = AppVisual.Motion.FastMs,
): ExitTransition = if (instant) {
    ExitTransition.None
} else {
    fadeOut(MotionPrefs.spec(baseMs, AppVisual.Motion.Ease)) +
        slideOutVertically(MotionPrefs.spec(baseMs, AppVisual.Motion.Ease)) { slideDp }
}

/** 展开 / 收起：高度 + 透明度同步，双向对称（[AppVisual.Motion.EaseInOut]）。 */
internal fun expandEnter(instant: Boolean = false): EnterTransition = if (instant) {
    EnterTransition.None
} else {
    expandVertically(
        MotionPrefs.spec<androidx.compose.ui.unit.IntSize>(AppVisual.Motion.FastMs, AppVisual.Motion.EaseInOut),
        expandFrom = androidx.compose.ui.Alignment.Top,
    ) + fadeIn(MotionPrefs.spec(AppVisual.Motion.FastMs, AppVisual.Motion.Ease))
}

internal fun expandExit(instant: Boolean = false): ExitTransition = if (instant) {
    ExitTransition.None
} else {
    shrinkVertically(
        MotionPrefs.spec<androidx.compose.ui.unit.IntSize>(AppVisual.Motion.FastMs, AppVisual.Motion.EaseInOut),
        shrinkTowards = androidx.compose.ui.Alignment.Top,
    ) + fadeOut(MotionPrefs.spec(AppVisual.Motion.FastMs, AppVisual.Motion.Ease))
}

/** 横向操作项的出现 / 消失：淡入 + 横向展开，不把后面的按钮瞬间推走。 */
internal fun rowRevealEnter(instant: Boolean = false): EnterTransition = if (instant) {
    EnterTransition.None
} else {
    fadeIn(MotionPrefs.spec(AppVisual.Motion.FastMs, AppVisual.Motion.Ease)) +
        expandHorizontally(MotionPrefs.spec<androidx.compose.ui.unit.IntSize>(
            AppVisual.Motion.FastMs,
            AppVisual.Motion.Ease,
        ))
}

internal fun rowRevealExit(instant: Boolean = false): ExitTransition = if (instant) {
    ExitTransition.None
} else {
    fadeOut(MotionPrefs.spec(AppVisual.Motion.FastMs, AppVisual.Motion.Ease)) +
        shrinkHorizontally(MotionPrefs.spec<androidx.compose.ui.unit.IntSize>(
            AppVisual.Motion.FastMs,
            AppVisual.Motion.Ease,
        ))
}

/** 图标 / 短文案交换：交叉淡入淡出 + 轻微缩放，说明「换了一个状态」而不是「闪了一下」。 */
internal fun iconSwapTransform(instant: Boolean = false): ContentTransform {
    if (instant) return EnterTransition.None togetherWith ExitTransition.None
    val spec = MotionPrefs.spec<Float>(AppVisual.Motion.FastMs, AppVisual.Motion.EaseInOut)
    return (fadeIn(spec) + scaleIn(spec, initialScale = 0.86f)) togetherWith
        (fadeOut(spec) + scaleOut(spec, targetScale = 0.86f))
}

/**
 * 流畅模式「即时切换」或系统关闭动画时，控件级状态变化一律直接落位。
 * 与 [NavigationMotion] 的 navInstant 同源：图标交换、颜色插值、指示条缩放都不该在
 * 流畅模式下仍跑一整段交叉淡入淡出（v1.3.107 明确要求不能有卡顿和拖影）。
 */
@Composable
private fun instantSwap(): Boolean = motionOff() || LocalSmoothFlags.current.navInstant

/** 完成勾选 / 徽标出现：从 0.7 倍弹入，退场只淡出，不反向缩没。 */
internal fun checkEnter(instant: Boolean = false): EnterTransition = if (instant) {
    EnterTransition.None
} else {
    val spec = MotionPrefs.spec<Float>(AppVisual.Motion.FastMs, AppVisual.Motion.Ease)
    fadeIn(spec) + scaleIn(spec, initialScale = 0.7f)
}

internal fun checkExit(instant: Boolean = false): ExitTransition = if (instant) {
    ExitTransition.None
} else {
    fadeOut(MotionPrefs.spec(AppVisual.Motion.TapMs, AppVisual.Motion.Ease))
}

/**
 * 单枚图标的状态交换（播放/暂停、收藏、播放模式、菜单/返回等**单实例**控件）。
 *
 * 只在状态变化瞬间组合两枚图标；不要放进 LazyColumn 行里（列表内改用静态图标 +
 * [AnimatedTintText] 变色），以免长列表滚动时增加组合开销。
 */
@Composable
internal fun AnimatedIcon(
    icon: ImageVector,
    contentDescription: String?,
    tint: Color,
    modifier: Modifier = Modifier,
    instant: Boolean = false,
) {
    val instantNow = instantSwap()
    androidx.compose.animation.AnimatedContent(
        targetState = icon,
        transitionSpec = { iconSwapTransform(instant || instantNow) },
        label = "animatedIcon",
    ) { target ->
        Icon(
            imageVector = target,
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier,
        )
    }
}

/**
 * 选中态文字：只在本叶子组件内插值颜色，不带动父级 Row / 卡片逐帧重组。
 * 字号 / 字重保持恒定，避免切换时文字变宽引起整行重排。
 */
@Composable
internal fun AnimatedTintText(
    text: String,
    active: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Ellipsis,
    style: TextStyle = TextStyle.Default,
) {
    val instantNow = instantSwap()
    val blend by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = if (instantNow) snap() else
            motionSpec<Float>(AppVisual.Motion.FastMs, AppVisual.Motion.Ease),
        label = "tintText",
    )
    val color = lerp(inactiveColor, activeColor, blend)
    androidx.compose.material3.Text(
        text = text,
        modifier = modifier,
        fontSize = fontSize,
        fontWeight = fontWeight,
        color = color,
        maxLines = maxLines,
        overflow = overflow,
        style = style,
    )
}

/**
 * 选中下划线 / 指示条：在图层阶段缩放 + 淡入淡出，不引起父级布局重排。
 */
@Composable
internal fun AnimatedTabIndicator(
    active: Boolean,
    width: Dp,
    height: Dp,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val instantNow = instantSwap()
    val p by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = if (instantNow) snap() else
            motionSpec<Float>(AppVisual.Motion.FastMs, AppVisual.Motion.Ease),
        label = "tabIndicator",
    )
    Box(
        modifier
            .width(width)
            .height(height)
            .graphicsLayer { scaleX = p; alpha = p }
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(color),
    )
}

/**
 * 只变颜色、不变形状的图标（不喜欢、高亮等）：在本叶子组件内插值颜色，
 * 不带动父级 Row / 按钮逐帧重组。
 */
@Composable
internal fun AnimatedTintIcon(
    icon: ImageVector,
    active: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    val instantNow = instantSwap()
    val blend by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = if (instantNow) snap() else
            motionSpec<Float>(AppVisual.Motion.FastMs, AppVisual.Motion.Ease),
        label = "tintIcon",
    )
    Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        tint = lerp(inactiveColor, activeColor, blend),
        modifier = modifier,
    )
}

/**
 * 统一的圆形加载指示：旋转周期走 [loopMs]，系统关闭动画或低性能模式时停在静态弧线，
 * 不再像 M3 默认 `CircularProgressIndicator` 那样关了动画仍以 1333ms 常转。
 * 出现 / 消失走 [appearEnter] / [appearExit]，不突然闪现。
 */
@Composable
internal fun AppProgressIndicator(
    modifier: Modifier = Modifier.size(20.dp),
    visible: Boolean = true,
    color: Color = MaterialTheme.colorScheme.primary,
    strokeWidth: Dp = 2.dp,
    instant: Boolean = false,
) {
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        enter = appearEnter(slideDp = 0, instant = instant, baseMs = AppVisual.Motion.TapMs + 30),
        exit = appearExit(slideDp = 0, instant = instant, baseMs = AppVisual.Motion.TapMs + 20),
    ) {
        val lowPerf = LocalLowPerformance.current
        val fxOff = LocalSmoothFlags.current.fxOff
        val frozen = motionOff() || lowPerf || fxOff
        val angle = if (frozen) {
            remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
        } else {
            val transition = rememberInfiniteTransition(label = "appProgress")
            transition.animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(
                    animation = tween(loopMs(1200), easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "appProgressAngle",
            )
        }
        Canvas(modifier) {
            val stroke = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round)
            val inset = strokeWidth.toPx() / 2f + 1f
            val arcSize = androidx.compose.ui.geometry.Size(
                (size.width - inset * 2f).coerceAtLeast(1f),
                (size.height - inset * 2f).coerceAtLeast(1f),
            )
            drawArc(
                color = color.copy(alpha = 0.22f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = stroke,
            )
            drawArc(
                color = color,
                startAngle = angle.value,
                sweepAngle = 95f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = stroke,
            )
        }
    }
}

/**
 * 统一的线性进度条：
 * - 定量进度用 [animateFloatAsState] 平滑追赶，避免下载百分比一格格跳；
 * - 不定量进度走 [loopMs] 的往返扫光，关闭动画时冻结为静态条。
 */
@Composable
internal fun AppLinearProgress(
    modifier: Modifier = Modifier,
    progress: Float? = null,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    testTag: String? = null,
) {
    val animated by animateFloatAsState(
        targetValue = progress?.coerceIn(0f, 1f) ?: 0f,
        animationSpec = motionSpec<Float>(AppVisual.Motion.FastMs, AppVisual.Motion.Ease),
        label = "appLinearProgress",
    )
    val frozen = motionOff() || LocalLowPerformance.current || LocalSmoothFlags.current.fxOff
    val sweep = if (frozen || progress != null) {
        remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    } else {
        val transition = rememberInfiniteTransition(label = "appLinearSweep")
        transition.animateFloat(
            initialValue = 0.15f,
            targetValue = 0.85f,
            animationSpec = infiniteRepeatable(
                animation = tween(loopMs(1400), easing = AppVisual.Motion.EaseInOut),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "appLinearSweepValue",
        )
    }
    // Canvas 底层是 Spacer，其高度等于约束的 minHeight。调用点普遍只传
    // Modifier.fillMaxWidth()（minHeight = 0），不补默认高度进度条会被压成 0 高、
    // 完全不可见 —— 下载更新弹窗的进度条就是这么「消失」的。
    // 用 Box 承载尺寸与语义标签，再让 Canvas 填满它：defaultMinSize 只在调用方
    // 未指定高度时生效，显式 .height(3.dp) 等仍以调用方为准。
    Box(
        modifier
            .defaultMinSize(minHeight = 4.dp)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
    ) {
        Canvas(Modifier.matchParentSize()) {
            val h = size.height.coerceAtMost(4.dp.toPx())
            val y = (size.height - h) / 2f
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(0f, y),
                size = androidx.compose.ui.geometry.Size(size.width, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2f, h / 2f),
            )
            val fraction = progress?.let { animated } ?: sweep.value
            val w = size.width * fraction
            if (w > 0.5f) {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(0f, y),
                    size = androidx.compose.ui.geometry.Size(w, h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2f, h / 2f),
                )
            }
        }
    }
}

/**
 * 把 500ms 一跳的播放进度插值成连续平滑的比例，供进度条在**绘制阶段**读取。
 *
 * 自动区分「正常推进」与「拖动跳转」：小于阈值按一个刷新周期匀速补齐，
 * 大于阈值（seek / 切歌）直接 snap，不出现进度条倒着爬回去的假动作。
 * 全程 [snapshotFlow] + [Animatable]，不触发任何组合期重组。
 */
@Composable
internal fun rememberSmoothProgress(
    progressState: State<PlaybackProgress>,
    fallbackDurationMs: Long = 0L,
): State<Float> {
    val smooth = remember { Animatable(0f) }
    val motionScale = LocalMotionScale.current
    LaunchedEffect(progressState, fallbackDurationMs, motionScale) {
        snapshotFlow {
            val p = progressState.value
            val duration = if (p.durationMs > 0L) p.durationMs else fallbackDurationMs
            if (duration <= 0L) 0f else (p.positionMs.toFloat() / duration).coerceIn(0f, 1f)
        }.collect { target ->
            val current = smooth.value
            if (motionScale <= 0f || abs(target - current) >= 0.08f) {
                smooth.snapTo(target)
            } else {
                smooth.animateTo(target, MotionPrefs.spec(520, LinearEasing, motionScale))
            }
        }
    }
    return smooth.asState()
}
