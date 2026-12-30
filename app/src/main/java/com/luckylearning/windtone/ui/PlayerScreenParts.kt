package com.luckylearning.windtone.ui

import com.luckylearning.windtone.state.PlaybackProgress
import com.luckylearning.windtone.state.PlayMode
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import com.luckylearning.windtone.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.MotionPrefs
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.TextButton
import androidx.compose.material3.ColorScheme

/**
 * 播放页的自绘零件（PlayerScreen.kt 的拆出文件，2026-10-21）。
 *
 * 收的都是「签名自包含、与播放页主体不共享局部状态」的 composable：
 *  - [PlaybackSlider]：自绘进度条（缓冲 / 拖动气泡 / 风之渐变）；
 *  - [TimeLabel]：时间文字（单独抽是为了让它只在需要的时间刻度上重组）；
 *  - `PlayerPanes.kt` 的封面页：封面 + 当前一句（双击暂停；左右翻页由中部父容器统一处理，纵轴不设手势）；
 *  - [PlayMode.icon]：播放模式 → 图标。
 *
 * 为什么不继续拆：播放页主体（沉浸态计时、三页横滑、顶栏、歌名行、控制行）
 * 共享 20+ 个局部状态，硬抽出来要穿几十个参数，可读性反而更差——
 * 那部分留在 PlayerScreen.kt 里（见 docs/archive/数据层重构规划.md §13）。
 */


/**
 * 播放进度条（自绘）。
 *
 * 相比默认 Slider：
 *  - 能显示缓冲进度（默认 Slider 只有单色轨道）；
 *  - 拖动时轨道与圆点放大，反馈更明确；
 *  - 时间气泡跟随拖动位置。
 */
@Composable
internal fun PlaybackSlider(
    progressState: State<PlaybackProgress>,
    fallbackDurationMs: Long,
    onSeekTo: (Long) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val smoothFraction = rememberSmoothProgress(progressState, fallbackDurationMs)
    val dragVis = remember { Animatable(0f) }
    LaunchedEffect(dragging) {
        dragVis.animateTo(
            targetValue = if (dragging) 1f else 0f,
            animationSpec = MotionPrefs.spec<Float>(AppVisual.Motion.FastMs, AppVisual.Motion.Ease),
        )
    }

    // 进度只在 Canvas 的绘制阶段读取（不在组合期解包）：500ms 一跳的进度被插值成
    // 连续推进；拖动时的轨道变粗、圆点放大与气泡出现走同一条 180ms 曲线，不再瞬跳。
    val durationNow = {
        progressState.value.durationMs.takeIf { it > 0L } ?: fallbackDurationMs
    }
    val seekCommit = rememberUpdatedState<(Float) -> Unit> { f ->
        dragging = false
        val duration = durationNow()
        if (duration > 0L) onSeekTo((f * duration).toLong())
    }
    val seekFraction = rememberUpdatedState<(Float) -> Unit> { f ->
        dragging = true
        dragFraction = f
    }

    Box {
        AnimatedVisibility(
            visible = dragging,
            enter = appearEnter(slideDp = 4, baseMs = AppVisual.Motion.TapMs + 30),
            exit = appearExit(slideDp = 4, baseMs = AppVisual.Motion.TapMs + 20),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            val duration = durationNow()
            Surface(
                shape = MaterialTheme.shapes.small,
                color = scheme.primary,
            ) {
                Text(
                    formatDuration((dragFraction * duration).toLong()),
                    color = scheme.onPrimary,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .seekable(
                    onFraction = { seekFraction.value(it) },
                    onCommit = { seekCommit.value(it) },
                ),
        ) {
            val progress = progressState.value
            val duration = if (progress.durationMs > 0L) progress.durationMs else fallbackDurationMs
            val vis = dragVis.value
            val playedFraction = if (vis > 0.001f) {
                smoothFraction.value + (dragFraction - smoothFraction.value) * vis
            } else {
                smoothFraction.value
            }
            val bufferedFraction = if (duration > 0L)
                (progress.bufferedMs.toFloat() / duration).coerceIn(playedFraction, 1f) else 0f
            val cy = size.height / 2f
            val h = (4f + 2f * vis).dp.toPx()
            val r = h / 2f
            val radius = CornerRadius(r, r)

            drawRoundRect(
                color = scheme.surfaceVariant,
                topLeft = Offset(0f, cy - r),
                size = Size(size.width, h),
                cornerRadius = radius,
            )
            if (bufferedFraction > 0f) {
                drawRoundRect(
                    color = scheme.primary.copy(alpha = 0.30f),
                    topLeft = Offset(0f, cy - r),
                    size = Size(size.width * bufferedFraction, h),
                    cornerRadius = radius,
                )
            }
            if (playedFraction > 0f) {
                drawRoundRect(
                    color = scheme.primary,
                    topLeft = Offset(0f, cy - r),
                    size = Size(size.width * playedFraction, h),
                    cornerRadius = radius,
                )
            }
            val thumbX = size.width * playedFraction
            if (vis > 0.01f) {
                drawCircle(
                    color = scheme.primary.copy(alpha = 0.22f * vis),
                    radius = 15.dp.toPx() * vis,
                    center = Offset(thumbX, cy),
                )
            }
            drawCircle(
                color = scheme.primary,
                radius = (6f + 3f * vis).dp.toPx(),
                center = Offset(thumbX, cy),
            )
            drawCircle(
                color = scheme.onPrimary,
                radius = (2.2f + 1.3f * vis).dp.toPx(),
                center = Offset(thumbX, cy),
            )
        }
    }
}
/**
 * 时间文字。
 * 单独抽出来是为了让它只在需要的时间刻度上重组，而不是让整个播放页跟着进度刷。
 */
@Composable
internal fun TimeLabel(
    progressState: State<PlaybackProgress>,
    fallbackDurationMs: Long,
    showPosition: Boolean,
) {
    // 派生到「显示字符串」：位置 500ms 跳一次，但文字只在秒数变化时才更新，
    // 未变化时 derivedStateOf 不会通知 Text 重组。
    val text by remember(showPosition, fallbackDurationMs) {
        derivedStateOf {
            val progress = progressState.value
            val duration = if (progress.durationMs > 0L) progress.durationMs else fallbackDurationMs
            formatDuration(if (showPosition) progress.positionMs else duration)
        }
    }
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
/** 播放模式 → 图标（顺序 / 列表循环 / 单曲循环 / 随机） */
internal val PlayMode.icon: ImageVector
    get() = when (this) {
        PlayMode.SEQUENTIAL -> AppIcons.Sequential
        PlayMode.REPEAT_ALL -> AppIcons.Repeat
        PlayMode.REPEAT_ONE -> AppIcons.RepeatOne
        PlayMode.SHUFFLE -> AppIcons.Shuffle
    }