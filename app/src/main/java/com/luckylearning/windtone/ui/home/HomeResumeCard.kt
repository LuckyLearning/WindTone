package com.luckylearning.windtone.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.state.PlaybackProgress
import com.luckylearning.windtone.ui.AppIcons
import com.luckylearning.windtone.ui.CoverArt
import com.luckylearning.windtone.ui.pressScale
import com.luckylearning.windtone.ui.theme.AppTypography
import com.luckylearning.windtone.ui.theme.IconSize
import com.luckylearning.windtone.ui.theme.Radius
import com.luckylearning.windtone.ui.theme.Spacing
import com.luckylearning.windtone.ui.theme.adaptiveDensity
import kotlinx.coroutines.flow.StateFlow

/**
 * 「继续听」卡片：只在播放域存在有效当前曲目时显示。
 *
 * 去重规则（视觉真源已固定）：
 * - **正在播放**：折叠为轻量「正在播放」入口，不复制迷你播放条的完整控制栏；
 * - **已暂停**：显示真实曲目元数据、暂停标签与单一播放键，点击主体打开原播放页。
 *
 * 队列恢复仍只由 PlaybackEngine 负责；这里不新增任何队列逻辑。
 */
@Composable
internal fun HomeResumeCard(
    song: Song,
    isPlaying: Boolean,
    progressFlow: StateFlow<PlaybackProgress>,
    onOpenPlayer: () -> Unit,
    onTogglePlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = adaptiveDensity()
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(Radius.l)
    val statusLabel = stringResource(
        if (isPlaying) R.string.home_resume_playing else R.string.home_resume_paused,
    )

    Surface(
        color = scheme.surfaceContainerLow,
        shape = shape,
        border = androidx.compose.foundation.BorderStroke(1.dp, scheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .pressScale()
            .clickable(role = Role.Button, onClick = onOpenPlayer)
            .padding(Spacing.m),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CoverArt(
                song = song,
                size = density.coverSmall,
                cornerRadius = Radius.xs,
            )
            Spacer(Modifier.width(Spacing.m))
            Column(Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    style = AppTypography.bodyMedium,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = song.artistOrUnknown,
                    style = AppTypography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!isPlaying) {
                    // 250ms 高频进度只在这一片叶子组件内订阅，不触发首页其它模块重组
                    HomeResumeProgress(progressFlow)
                }
            }
            Spacer(Modifier.width(Spacing.s))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(Radius.pill))
                    .background(scheme.primaryContainer)
                    .padding(horizontal = Spacing.s, vertical = Spacing.xxs),
            ) {
                Text(
                    text = statusLabel,
                    style = AppTypography.labelSmall,
                    color = scheme.onPrimaryContainer,
                    maxLines = 1,
                )
            }
            if (!isPlaying) {
                IconButton(
                    onClick = onTogglePlay,
                    modifier = Modifier.size(density.touchMin),
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = stringResource(R.string.home_resume_continue),
                        tint = scheme.primary,
                        modifier = Modifier.size(IconSize.base),
                    )
                }
            }
        }
    }
}

/**
 * 继续听进度条叶子：唯一订阅 [PlaybackProgress] 的首页组件，无可用时长时完全隐藏。
 */
@Composable
private fun HomeResumeProgress(progressFlow: StateFlow<PlaybackProgress>) {
    val progress by progressFlow.collectAsStateWithLifecycle()
    if (progress.durationMs <= 0L) return
    val ratio = (progress.positionMs.toFloat() / progress.durationMs.toFloat()).coerceIn(0f, 1f)
    Spacer(Modifier.height(Spacing.xs))
    LinearProgressIndicator(
        progress = { ratio },
        modifier = Modifier
            .fillMaxWidth()
            .height(3.dp)
            .clip(RoundedCornerShape(Radius.pill)),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        strokeCap = StrokeCap.Round,
    )
}
