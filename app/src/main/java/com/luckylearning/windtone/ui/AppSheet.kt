package com.luckylearning.windtone.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.LocalSmoothFlags
import com.luckylearning.windtone.ui.theme.MotionPrefs
import com.luckylearning.windtone.ui.theme.glassContainerColor
import com.luckylearning.windtone.ui.theme.motionOff

/**
 * 弹窗内部滚动区的限高档（UI v2 · 阶段六）。
 *
 * 重构前 `240 / 320 / 340 / 360 / 380.dp` 五个数值散在 6 个文件 9 处，
 * 同一类内容在不同页面限高还不一样。这里收成唯一出处；**数值保持不变**，
 * 先把出处收敛，观感零回归。新增弹窗一律引用这里，不要再写魔法 dp。
 */
object DialogMaxHeight {
    /** 短列表（3~5 项）。 */
    val compact = 240.dp

    /** 中等列表 / 单选清单。 */
    val small = 320.dp

    /** 说明正文 / 帮助向导。 */
    val regular = 340.dp

    /** 长列表 / 书签。 */
    val large = 360.dp

    /** 诊断 / 日志类最长内容。 */
    val xlarge = 380.dp
}

/**
 * 全 App 唯一的底部弹层入口（UI v2 · 阶段六）。
 *
 * 所有抽屉弹窗均为固定底部弹层：
 *  · 只有顶部拖把热区可上拉 / 下拉，内容区滚动与手势拖动完全隔离，不再带动整层位移；
 *  · 默认高度按内容自适应、最高 [maxFraction] 屏高；上拉可到 0.93 屏高；
 *  · 短弹层保持自然高度，[fixedHeight] 为 true 时固定为 [maxFraction] 屏高
 *    （如均衡器分固定区 + 滚动区，切页高度不跳变）。
 */
@Composable
fun AppSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = glassContainerColor(),
    /** 内容最大高度占屏高比例；列表型弹层可传 0.60f 给底部多留一点。 */
    maxFraction: Float = 0.70f,
    /** 固定为 [maxFraction] 屏高（内容自行分固定区 + 滚动区），避免切页时弹层高度跳变。 */
    fixedHeight: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    FixedBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        containerColor = containerColor,
        maxFraction = maxFraction,
        fixedHeight = fixedHeight,
        content = content,
    )
}

/** 顶部拖把热区高度：整条热区都可上拉 / 下拉，下方内容区不再响应弹层位移手势。 */
private val SHEET_GRABBER_HEIGHT = 28.dp

/**
 * 手势与内容隔离的底部弹层：只有顶部拖把热区（[SHEET_GRABBER_HEIGHT]）能上拉 / 下拉，
 * 内容区滚动与手势拖动只归内容自己，不再带动整层上下位移。
 *
 * 三档锚点：收起（关闭）、默认（自适应高度，最高 [maxFraction] 屏高）、拉高（0.93 屏高）。
 */
@Composable
private fun FixedBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier,
    containerColor: Color,
    maxFraction: Float,
    fixedHeight: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val defaultHeightPx = with(density) { sheetMaxHeight(maxFraction).toPx() }
    // 拉高档：贴近状态栏下方，略小于全屏
    val expandedHeightPx = with(density) {
        (config.screenHeightDp * 0.93f).dp.toPx()
    }.coerceAtLeast(defaultHeightPx)

    // 自适应内容高度（非 fixedHeight 时测量自然高度，最高 defaultHeightPx）
    var naturalHeightPx by remember { mutableFloatStateOf(-1f) }
    // 拖拽 / 展开时的手动高度；null 表示回落到默认（fixedHeight 或自适应）
    var manualHeightPx by remember { mutableStateOf<Float?>(null) }
    val restingHeightPx = when {
        fixedHeight -> defaultHeightPx
        naturalHeightPx > 0f -> naturalHeightPx.coerceAtMost(defaultHeightPx)
        else -> -1f
    }
    val activeHeightPx = manualHeightPx ?: restingHeightPx
    val smooth = LocalSmoothFlags.current
    val navInstant = smooth.navInstant || motionOff()
    val dragDismissMs = AppVisual.Motion.FastMs
    val dragSettleMs = AppVisual.Motion.FastMs + 20

    // 弹层进入 / 退出都走同一套动效：以前只有 enter、没有 exit，返回键或点遮罩时
    // Dialog 被直接移除，面板与遮罩在同一帧凭空消失。现在先播退场，再通知外部卸载。
    var shown by remember { mutableStateOf(false) }
    val dismissLatest = rememberUpdatedState(onDismissRequest)
    LaunchedEffect(Unit) { shown = true }
    // 只以 shown 为 key：若把 navInstant 也放进 key，退场动画途中切换流畅开关
    // 会重启这条协程，再次 delay 后重复回调 onDismissRequest。
    LaunchedEffect(shown) {
        if (!shown) {
            delay(MotionPrefs.ms(AppVisual.Motion.BaseMs + 40).toLong())
            dismissLatest.value()
        }
    }
    val dismiss: () -> Unit = {
        if (navInstant) dismissLatest.value() else shown = false
    }

    Dialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val scrimAlpha = 0.32f
        Box(Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = shown,
                enter = fadeIn(MotionPrefs.spec(AppVisual.Motion.FastMs, AppVisual.Motion.Ease)),
                exit = fadeOut(MotionPrefs.spec(AppVisual.Motion.FastMs, AppVisual.Motion.Ease)),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = scrimAlpha))
                        .semantics { testTag = "fixed-sheet-scrim" }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = dismiss,
                        ),
                )
            }
            AnimatedVisibility(
                visible = shown,
                enter = NavigationMotion.enterSheetUp(instant = navInstant),
                exit = NavigationMotion.exitSheetDown(instant = navInstant),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                val sheetModifier = if (activeHeightPx > 0f) {
                    modifier
                        .fillMaxWidth()
                        .height(with(density) { activeHeightPx.toDp() })
                } else {
                    modifier
                        .fillMaxWidth()
                        .heightIn(max = sheetMaxHeight(maxFraction))
                }
                Column(
                    modifier = sheetModifier
                        .onSizeChanged { size ->
                            // 拖拽中的高度不覆盖自然高度；回落默认后重新测量
                            if (manualHeightPx == null && !fixedHeight) {
                                naturalHeightPx = size.height.toFloat()
                            }
                        }
                        .navigationBarsPadding()
                        .background(containerColor, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                        .semantics { testTag = "fixed-sheet-container" }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // 顶部拖把热区：仅此区域响应上拉 / 下拉，内容区手势不会被抢
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(SHEET_GRABBER_HEIGHT)
                            .semantics { testTag = "fixed-sheet-grabber" }
                            .draggable(
                                state = rememberDraggableState { delta ->
                                    val current = manualHeightPx ?: restingHeightPx
                                    if (current <= 0f) return@rememberDraggableState
                                    manualHeightPx = (current - delta).coerceIn(0f, expandedHeightPx)
                                },
                                orientation = Orientation.Vertical,
                                onDragStarted = {
                                    if (manualHeightPx == null && restingHeightPx > 0f) {
                                        manualHeightPx = restingHeightPx
                                    }
                                },
                                onDragStopped = { velocity ->
                                    val current = manualHeightPx ?: return@draggable
                                    val base = restingHeightPx.coerceAtLeast(0f)
                                    val collapsedThreshold = base * 0.70f
                                    val target = when {
                                        current <= collapsedThreshold ||
                                            (velocity > 900f && current < base) -> 0f
                                        current >= (base + expandedHeightPx) / 2f ||
                                            velocity < -900f -> expandedHeightPx
                                        else -> base
                                    }
                                    val dismissAfter = target == 0f
                                    if (navInstant) {
                                        // 流畅模式：松手直接落位 / 关闭，不逐帧重写高度。
                                        if (dismissAfter) {
                                            dismiss()
                                        } else if (target == base) {
                                            manualHeightPx = null
                                        } else {
                                            manualHeightPx = target
                                        }
                                    } else {
                                        animate(
                                            initialValue = current,
                                            targetValue = target,
                                            animationSpec = MotionPrefs.spec(
                                                if (dismissAfter) dragDismissMs else dragSettleMs,
                                                AppVisual.Motion.Ease,
                                            ),
                                        ) { value, _ -> manualHeightPx = value }
                                        if (dismissAfter) {
                                            dismiss()
                                        } else if (target == base) {
                                            // 回落到默认高度：fixedHeight 回到固定高度，其余回到自适应
                                            manualHeightPx = null
                                        } else {
                                            manualHeightPx = target
                                        }
                                    }
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .width(32.dp)
                                .height(4.dp)
                                .background(
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                    RoundedCornerShape(2.dp),
                                ),
                        )
                    }
                    val fillRemaining = activeHeightPx > 0f
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (fillRemaining) Modifier.weight(1f) else Modifier)
                            .padding(bottom = 8.dp),
                        content = content,
                    )
                }
            }
        }
    }
}
