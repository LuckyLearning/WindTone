package com.luckylearning.windtone.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.online.HomeOnlineDiscovery
import com.luckylearning.windtone.data.online.OnlineBoards
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.ui.AppIcons
import com.luckylearning.windtone.ui.HomeOnlineUiState
import com.luckylearning.windtone.ui.LxCover
import com.luckylearning.windtone.ui.pressScale
import com.luckylearning.windtone.ui.theme.AppTypography
import com.luckylearning.windtone.ui.theme.IconSize
import com.luckylearning.windtone.ui.theme.Radius
import com.luckylearning.windtone.ui.theme.Spacing
import com.luckylearning.windtone.ui.theme.adaptiveDensity

/**
 * 在线发现：三个既有在线入口 + 真实热门歌单 / 飙升榜等在线榜单预览。
 *
 * 内容全部来自 [HomeOnlineDiscovery]（复用现有目录、歌单与榜单接口及其缓存），
 * 不造歌单名、榜单名次或播放量；任一区块取不到时只隐藏该区块，不影响本地功能与三个入口。
 */
@Composable
internal fun HomeOnlineDiscovery(
    discovery: HomeOnlineUiState,
    onSearch: () -> Unit,
    onSheets: () -> Unit,
    onBoards: () -> Unit,
    onOpenSheet: (OnlineSonglists.Sheet) -> Unit,
    onOpenBoard: (OnlineBoards.Board) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = adaptiveDensity()
    val allLabel = stringResource(R.string.home_action_all)
    Column(
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
        modifier = modifier.fillMaxWidth(),
    ) {
        HomeSectionHeader(title = stringResource(R.string.home_section_online))
        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = density.horizontalPadding),
        ) {
            listOf(
                OnlineEntry(stringResource(R.string.home_online_search), AppIcons.Search, onSearch),
                OnlineEntry(stringResource(R.string.home_online_sheets), AppIcons.QueueMusic, onSheets),
                OnlineEntry(stringResource(R.string.home_online_boards), AppIcons.BarChart, onBoards),
            ).forEach { item ->
                HomeOnlineEntry(item = item, modifier = Modifier.weight(1f))
            }
        }

        if (discovery.loading && discovery.sheets.isEmpty() && discovery.boards.isEmpty()) {
            LinearProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = density.horizontalPadding, vertical = Spacing.s)
                    .clip(RoundedCornerShape(Radius.pill)),
            )
        }

        if (discovery.sheets.isNotEmpty()) {
            HomeHotSheets(
                sheets = discovery.sheets,
                allLabel = allLabel,
                onOpenSheet = onOpenSheet,
                onShowAll = onSheets,
            )
        }

        if (discovery.boards.isNotEmpty()) {
            HomeOnlineBoards(
                boards = discovery.boards,
                allLabel = allLabel,
                onOpenBoard = onOpenBoard,
                onShowAll = onBoards,
            )
        }
    }
}

private data class OnlineEntry(
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

@Composable
private fun HomeOnlineEntry(
    item: OnlineEntry,
    modifier: Modifier = Modifier,
) {
    val density = adaptiveDensity()
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(Radius.m)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .heightIn(min = density.touchMin + Spacing.m)
            .background(scheme.surfaceContainerLow, shape)
            .border(1.dp, scheme.outlineVariant, shape)
            .pressScale()
            .clickable(role = Role.Button, onClick = item.onClick)
            .padding(horizontal = Spacing.xs, vertical = Spacing.m),
    ) {
        Icon(
            imageVector = item.icon,
            contentDescription = null,
            tint = scheme.onSurfaceVariant,
            modifier = Modifier.size(IconSize.m),
        )
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = item.label,
            style = AppTypography.labelLarge,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 热门歌单：真实平台歌单横滑卡，点击进入原歌单详情。 */
@Composable
private fun HomeHotSheets(
    sheets: List<OnlineSonglists.Sheet>,
    allLabel: String,
    onOpenSheet: (OnlineSonglists.Sheet) -> Unit,
    onShowAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = adaptiveDensity()
    val pxDensity = LocalDensity.current
    val cardWidth = density.coverLarge * 1.75f
    val coverPx = with(pxDensity) { (cardWidth - Spacing.s * 2).roundToPx() }
    Column(modifier = modifier.fillMaxWidth()) {
        HomeSectionHeader(
            title = stringResource(R.string.home_section_hot_sheets),
            allLabel = allLabel,
            onAll = onShowAll,
        )
        LazyRow(
            contentPadding = PaddingValues(
                start = density.horizontalPadding,
                end = density.horizontalPadding,
                bottom = Spacing.s,
            ),
            horizontalArrangement = Arrangement.spacedBy(Spacing.m),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = cardWidth + density.coverLarge + Spacing.xxl),
        ) {
            items(items = sheets, key = { it.key }) { sheet ->
                val scheme = MaterialTheme.colorScheme
                val shape = RoundedCornerShape(Radius.m)
                Column(
                    modifier = Modifier
                        .width(cardWidth)
                        .background(scheme.surfaceContainerLow, shape)
                        .border(1.dp, scheme.outlineVariant, shape)
                        .pressScale()
                        .clickable(role = Role.Button, onClick = { onOpenSheet(sheet) })
                        .padding(Spacing.s),
                ) {
                    LxCover(
                        url = sheet.cover,
                        cacheKey = sheet.key,
                        name = sheet.name,
                        targetPx = coverPx,
                        shape = RoundedCornerShape(Radius.s),
                        modifier = Modifier.size(cardWidth - Spacing.s * 2),
                    )
                    Spacer(Modifier.height(Spacing.s))
                    Text(
                        text = sheet.name,
                        style = AppTypography.bodyMedium,
                        color = scheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val meta = sheet.playCount.ifBlank {
                        if (sheet.total > 0) "${sheet.total}" else ""
                    }
                    if (meta.isNotBlank()) {
                        Text(
                            text = meta,
                            style = AppTypography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** 在线榜单：真实榜单名 + 前 3 首真实曲目，整卡点击进入原榜单详情。 */
@Composable
private fun HomeOnlineBoards(
    boards: List<HomeOnlineDiscovery.BoardPreview>,
    allLabel: String,
    onOpenBoard: (OnlineBoards.Board) -> Unit,
    onShowAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = adaptiveDensity()
    val cardWidth = density.coverLarge * 2.6f
    Column(modifier = modifier.fillMaxWidth()) {
        HomeSectionHeader(
            title = stringResource(R.string.home_section_online_boards),
            allLabel = allLabel,
            onAll = onShowAll,
        )
        LazyRow(
            contentPadding = PaddingValues(
                start = density.horizontalPadding,
                end = density.horizontalPadding,
                bottom = Spacing.s,
            ),
            horizontalArrangement = Arrangement.spacedBy(Spacing.m),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = density.touchMin * 3 + Spacing.xxl),
        ) {
            items(
                items = boards,
                key = { "${it.board.source}:${it.board.id}" },
            ) { preview ->
                val scheme = MaterialTheme.colorScheme
                val shape = RoundedCornerShape(Radius.m)
                Column(
                    modifier = Modifier
                        .width(cardWidth)
                        .background(scheme.surfaceContainerLow, shape)
                        .border(1.dp, scheme.outlineVariant, shape)
                        .pressScale()
                        .clickable(role = Role.Button, onClick = { onOpenBoard(preview.board) })
                        .padding(Spacing.m),
                ) {
                    Text(
                        text = preview.board.name,
                        style = AppTypography.titleMedium,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(Spacing.s))
                    preview.tracks.forEachIndexed { index, track ->
                        Text(
                            text = "${index + 1}. ${track.title} · ${track.artist}",
                            style = AppTypography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(vertical = Spacing.xs),
                        )
                    }
                }
            }
        }
    }
}
