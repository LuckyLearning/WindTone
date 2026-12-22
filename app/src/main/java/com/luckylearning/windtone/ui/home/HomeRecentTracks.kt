package com.luckylearning.windtone.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.ui.CoverArt
import com.luckylearning.windtone.ui.pressScale
import com.luckylearning.windtone.ui.theme.AppTypography
import com.luckylearning.windtone.ui.theme.Radius
import com.luckylearning.windtone.ui.theme.Spacing
import com.luckylearning.windtone.ui.theme.adaptiveDensity

/** 首页分区标题 + 可选「全部」动作，供各内容区块复用。 */
@Composable
internal fun HomeSectionHeader(
    title: String,
    allLabel: String? = null,
    onAll: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val density = adaptiveDensity()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = density.horizontalPadding, vertical = Spacing.s),
    ) {
        Text(
            text = title,
            style = AppTypography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
        )
        if (allLabel != null && onAll != null) {
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .pressScale()
                    .clickable(role = Role.Button, onClick = onAll)
                    .padding(horizontal = Spacing.s, vertical = Spacing.xs),
            ) {
                Text(
                    text = allLabel,
                    style = AppTypography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 最近播放：3–5 首真实播放历史，横向滚动；无历史时由 [HomeScreen] 整体隐藏本区块。
 *
 * 点击播放复用现有播放动作，入队列表是真实历史全量，长按复用主界面现有的歌曲操作菜单。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeRecentTracks(
    visibleSongs: List<Song>,
    allSongs: List<Song>,
    onPlay: (List<Song>, Int) -> Unit,
    onLongPress: (Song) -> Unit,
    onShowAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = adaptiveDensity()
    Column(modifier = modifier.fillMaxWidth()) {
        HomeSectionHeader(
            title = stringResource(R.string.home_section_recent),
            allLabel = stringResource(R.string.home_action_all),
            onAll = onShowAll,
        )
        HomeHorizontalSongs(
            visibleSongs = visibleSongs,
            allSongs = allSongs,
            onPlay = onPlay,
            onLongPress = onLongPress,
            modifier = Modifier.heightIn(min = density.coverLarge * 1.75f + Spacing.xxxl + Spacing.l),
        )
    }
}

/** 横向曲目卡片：最近播放与最近添加共用，稳定 key = [Song.stableKey]。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeHorizontalSongs(
    visibleSongs: List<Song>,
    allSongs: List<Song>,
    onPlay: (List<Song>, Int) -> Unit,
    onLongPress: (Song) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = adaptiveDensity()
    val scheme = MaterialTheme.colorScheme
    val cardWidth = density.coverLarge * 1.75f
    val coverRadius = Radius.s
    val shape = RoundedCornerShape(Radius.m)

    LazyRow(
        contentPadding = PaddingValues(
            start = density.horizontalPadding,
            end = density.horizontalPadding,
            bottom = Spacing.s,
        ),
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
        modifier = modifier.fillMaxWidth(),
    ) {
        itemsIndexed(
            items = visibleSongs,
            key = { _, song -> song.stableKey },
        ) { index, song ->
            Column(
                modifier = Modifier
                    .width(cardWidth)
                    .background(scheme.surfaceContainerLow, shape)
                    .border(1.dp, scheme.outlineVariant, shape)
                    .pressScale()
                    .combinedClickable(
                        role = Role.Button,
                        onClick = { onPlay(allSongs, index) },
                        onLongClick = { onLongPress(song) },
                    )
                    .padding(Spacing.s),
            ) {
                CoverArt(
                    song = song,
                    size = cardWidth - Spacing.s * 2,
                    cornerRadius = coverRadius,
                )
                Spacer(Modifier.height(Spacing.s))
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
            }
        }
    }
}
