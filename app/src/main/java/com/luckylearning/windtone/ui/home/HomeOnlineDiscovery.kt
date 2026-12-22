package com.luckylearning.windtone.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.online.HomeOnlineDiscovery
import com.luckylearning.windtone.data.online.OnlineBoards
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.ui.AppIcons
import com.luckylearning.windtone.ui.HomeOnlineModuleState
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
 * 不造歌单名、榜单名次或播放量。热门歌单与每个榜单独立管理加载状态：
 *  - 有缓存 / 已有数据：立即展示，后台刷新不打扰；
 *  - 缓存缺失：仅该模块显示骨架屏，不影响本地内容与其他在线模块；
 *  - 请求失败：保留旧缓存；无旧内容时显示该模块独立的重试入口。
 */
@Composable
internal fun HomeOnlineDiscovery(
    discovery: HomeOnlineUiState,
    onSearch: () -> Unit,
    onSheets: () -> Unit,
    onBoards: () -> Unit,
    onOpenSheet: (OnlineSonglists.Sheet) -> Unit,
    onOpenBoard: (OnlineBoards.Board) -> Unit,
    onRetrySheets: () -> Unit,
    onRetryBoard: (OnlineBoards.Board) -> Unit,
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

        HomeHotSheetsSection(
            sheets = discovery.sheets,
            state = discovery.sheetsState,
            allLabel = allLabel,
            onOpenSheet = onOpenSheet,
            onShowAll = onSheets,
            onRetry = onRetrySheets,
        )

        val orderedBoards = remember(discovery.expectedBoards, discovery.boards) {
            val seen = HashSet<String>()
            val out = ArrayList<OnlineBoards.Board>()
            discovery.expectedBoards.forEach { board ->
                if (seen.add(HomeOnlineDiscovery.boardKey(board))) out += board
            }
            discovery.boards.forEach { preview ->
                val board = preview.board
                if (seen.add(HomeOnlineDiscovery.boardKey(board))) out += board
            }
            out
        }
        if (orderedBoards.isNotEmpty()) {
            HomeOnlineBoardsSection(
                boards = orderedBoards,
                discovery = discovery,
                allLabel = allLabel,
                onOpenBoard = onOpenBoard,
                onShowAll = onBoards,
                onRetryBoard = onRetryBoard,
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

/** 热门歌单：真实平台歌单横滑卡，点击进入原歌单详情；无缓存时独立骨架，失败时局部重试。 */
@Composable
private fun HomeHotSheetsSection(
    sheets: List<OnlineSonglists.Sheet>,
    state: HomeOnlineModuleState,
    allLabel: String,
    onOpenSheet: (OnlineSonglists.Sheet) -> Unit,
    onShowAll: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = adaptiveDensity()
    val cardWidth = density.coverLarge * 1.75f
    Column(modifier = modifier.fillMaxWidth()) {
        HomeSectionHeader(
            title = stringResource(R.string.home_section_hot_sheets),
            allLabel = allLabel,
            onAll = onShowAll,
        )
        when {
            sheets.isNotEmpty() -> HomeHotSheetsRow(
                sheets = sheets,
                cardWidth = cardWidth,
                onOpenSheet = onOpenSheet,
            )

            state.failed -> HomeOnlineRetryBar(
                label = stringResource(R.string.home_online_load_failed),
                retryLabel = stringResource(R.string.home_online_retry),
                onRetry = onRetry,
                modifier = Modifier.testTag(TAG_RETRY_SHEETS),
            )

            else -> HomeHotSheetsSkeleton(cardWidth = cardWidth)
        }
    }
}

@Composable
private fun HomeHotSheetsRow(
    sheets: List<OnlineSonglists.Sheet>,
    cardWidth: Dp,
    onOpenSheet: (OnlineSonglists.Sheet) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = adaptiveDensity()
    val pxDensity = LocalDensity.current
    val coverPx = with(pxDensity) { (cardWidth - Spacing.s * 2).roundToPx() }
    LazyRow(
        contentPadding = PaddingValues(
            start = density.horizontalPadding,
            end = density.horizontalPadding,
            bottom = Spacing.s,
        ),
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
        modifier = modifier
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

@Composable
private fun HomeHotSheetsSkeleton(
    cardWidth: Dp,
    modifier: Modifier = Modifier,
) {
    val density = adaptiveDensity()
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(Radius.m)
    val block = scheme.surfaceContainerHigh
    LazyRow(
        contentPadding = PaddingValues(
            start = density.horizontalPadding,
            end = density.horizontalPadding,
            bottom = Spacing.s,
        ),
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = cardWidth + density.coverLarge + Spacing.xxl)
            .testTag(TAG_SKELETON_SHEETS),
    ) {
        items(count = 3, key = { "sheet_skeleton_$it" }) {
            Column(
                modifier = Modifier
                    .width(cardWidth)
                    .background(scheme.surfaceContainerLow, shape)
                    .border(1.dp, scheme.outlineVariant, shape)
                    .padding(Spacing.s),
            ) {
                Box(
                    Modifier
                        .size(cardWidth - Spacing.s * 2)
                        .clip(RoundedCornerShape(Radius.s))
                        .background(block),
                )
                Spacer(Modifier.height(Spacing.s))
                Box(
                    Modifier
                        .fillMaxWidth(0.8f)
                        .height(Spacing.m)
                        .clip(RoundedCornerShape(Radius.xs))
                        .background(block),
                )
                Spacer(Modifier.height(Spacing.xs))
                Box(
                    Modifier
                        .fillMaxWidth(0.45f)
                        .height(Spacing.s)
                        .clip(RoundedCornerShape(Radius.xs))
                        .background(block),
                )
            }
        }
    }
}

/** 在线榜单：真实榜单名 + 前 3 首真实曲目，整卡点击进入原榜单详情；每张榜单独立加载与重试。 */
@Composable
private fun HomeOnlineBoardsSection(
    boards: List<OnlineBoards.Board>,
    discovery: HomeOnlineUiState,
    allLabel: String,
    onOpenBoard: (OnlineBoards.Board) -> Unit,
    onShowAll: () -> Unit,
    onRetryBoard: (OnlineBoards.Board) -> Unit,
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
                key = { HomeOnlineDiscovery.boardKey(it) },
            ) { board ->
                val key = HomeOnlineDiscovery.boardKey(board)
                val preview = discovery.previewOf(board)
                val state = discovery.boardState(board)
                when {
                    preview != null -> HomeBoardCard(
                        preview = preview,
                        cardWidth = cardWidth,
                        onOpenBoard = onOpenBoard,
                    )

                    state.failed -> HomeBoardRetryCard(
                        board = board,
                        cardWidth = cardWidth,
                        onRetry = { onRetryBoard(board) },
                    )

                    else -> HomeBoardSkeletonCard(
                        cardWidth = cardWidth,
                        tag = "home_online_skeleton_board_$key",
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeBoardCard(
    preview: HomeOnlineDiscovery.BoardPreview,
    cardWidth: Dp,
    onOpenBoard: (OnlineBoards.Board) -> Unit,
) {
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

@Composable
private fun HomeBoardRetryCard(
    board: OnlineBoards.Board,
    cardWidth: Dp,
    onRetry: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(Radius.m)
    Column(
        modifier = Modifier
            .width(cardWidth)
            .background(scheme.surfaceContainerLow, shape)
            .border(1.dp, scheme.outlineVariant, shape)
            .pressScale()
            .clickable(role = Role.Button, onClick = onRetry)
            .testTag("home_online_retry_${HomeOnlineDiscovery.boardKey(board)}")
            .padding(Spacing.m),
    ) {
        Text(
            text = board.name,
            style = AppTypography.titleMedium,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(Spacing.s))
        Text(
            text = stringResource(R.string.home_online_load_failed),
            style = AppTypography.bodySmall,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(Spacing.s))
        Text(
            text = stringResource(R.string.home_online_retry),
            style = AppTypography.labelLarge,
            color = scheme.primary,
            maxLines = 1,
        )
    }
}

@Composable
private fun HomeBoardSkeletonCard(
    cardWidth: Dp,
    tag: String,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(Radius.m)
    val block = scheme.surfaceContainerHigh
    Column(
        modifier = Modifier
            .width(cardWidth)
            .background(scheme.surfaceContainerLow, shape)
            .border(1.dp, scheme.outlineVariant, shape)
            .testTag(tag)
            .padding(Spacing.m),
    ) {
        Box(
            Modifier
                .fillMaxWidth(0.55f)
                .height(Spacing.l)
                .clip(RoundedCornerShape(Radius.xs))
                .background(block),
        )
        Spacer(Modifier.height(Spacing.s))
        listOf(0.9f, 0.75f, 0.6f).forEach { fraction ->
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .height(Spacing.m)
                    .clip(RoundedCornerShape(Radius.xs))
                    .background(block),
            )
            Spacer(Modifier.height(Spacing.s))
        }
    }
}

@Composable
private fun HomeOnlineRetryBar(
    label: String,
    retryLabel: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = adaptiveDensity()
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(Radius.m)
    Surface(
        color = scheme.surfaceContainerLow,
        shape = shape,
        border = androidx.compose.foundation.BorderStroke(1.dp, scheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = density.horizontalPadding)
            .pressScale()
            .clickable(role = Role.Button, onClick = onRetry),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = Spacing.m, vertical = Spacing.m),
        ) {
            Text(
                text = label,
                style = AppTypography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(Spacing.s))
            Text(
                text = retryLabel,
                style = AppTypography.labelLarge,
                color = scheme.primary,
                maxLines = 1,
            )
        }
    }
}

internal const val TAG_SKELETON_SHEETS = "home_online_skeleton_sheets"
internal const val TAG_RETRY_SHEETS = "home_online_retry_sheets"
