package com.luckylearning.windtone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.Radius
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.online.OnlineBoards
import com.luckylearning.windtone.data.online.OnlineCatalog
import com.luckylearning.windtone.data.online.source.OnlineTrack

/**
 * 从在线目录快照推出榜单平台分组（探测结果优先，全失败回退常量表）。
 *
 * 发现页「排行榜」标签与在线页榜单分区共用这一份推导，避免两处各写一遍后
 * 一个平台顺序对不上、一个少了探测结果。
 */
internal fun onlineBoardGroups(catalog: OnlineCatalog.Snapshot?): List<OnlineBoards.Group> =
    catalog?.let { snap ->
        snap.boardIds().mapNotNull { id ->
            snap.boards[id]?.takeIf { it.isNotEmpty() }
                ?.let { OnlineBoards.Group(id, snap.nameOf(id), it) }
        }
    }?.takeIf { it.isNotEmpty() } ?: OnlineBoards.GROUPS

/**
 * 榜单列表：**只铺当前平台**，平台用顶部下拉切换。
 *
 * 2026-12-09 之前是五家平台纵向平铺（每段一个分组标题 + 三列卡片），
 * 真机上一屏放不下、要滑很久才能看到后面的平台，用户反馈「不要一次性平铺全部」。
 * 现在顶部一行下拉（与曲库标题的视图切换同一套交互），下面只渲染这一家的榜单。
 */
@Composable
internal fun BoardsList(
    /** 由 `OnlinePage` 顶层持有：点进某个榜单再返回，停在上次看到的位置 */
    listState: LazyListState = rememberSmoothLazyListState(),
    /** 接口动态探测出的榜单清单（按平台分组）；探测全失败时由调用方回退常量表 */
    groups: List<OnlineBoards.Group> = OnlineBoards.GROUPS,
    /** 当前平台 id（`kw` / `tx` / …）。不在 [groups] 里时回退到第一组 */
    source: String,
    onSelectSource: (String) -> Unit,
    onOpen: (OnlineBoards.Board) -> Unit,
) {
    val current = groups.firstOrNull { it.source == source } ?: groups.firstOrNull()
    var menu by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        if (groups.size > 1) {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .clickable { menu = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        current?.name.orEmpty(),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
                AppMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    groups.forEach { group ->
                        val selected = group.source == current?.source
                        DropdownMenuItem(
                            text = {
                                Text(
                                    group.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface,
                                )
                            },
                            onClick = {
                                menu = false
                                if (!selected) onSelectSource(group.source)
                            },
                        )
                    }
                }
            }
        }

        if (current == null || current.boards.isEmpty()) {
            LxEmptyPane(
                title = AppStrings.s(R.string.online_board_empty),
                modifier = Modifier.weight(1f),
            )
            return@Column
        }

        // 导航 V2：榜单清单改为双列渐变卡片，与发现页四宫格 / 精选歌单同一套视觉语言。
        LazyColumn(
            Modifier.fillMaxSize().testTag("board-list"),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        ) {
            current.boards.chunked(2).forEachIndexed { rowIndex, row ->
                item(key = "r_${current.source}_$rowIndex") {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { board ->
                            val brush = remember(board.source, board.id) {
                                AppVisual.coverBrush("board-${board.source}-${board.id}")
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(84.dp)
                                    .clip(RoundedCornerShape(Radius.l))
                                    .background(brush)
                                    .clickable { onOpen(board) }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                            ) {
                                Column(
                                    Modifier.align(Alignment.BottomStart),
                                ) {
                                    Text(
                                        board.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        repeat(2 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/** 榜单详情：和在线歌单详情同一套列表交互（播放全部、长按、搜索、多选），不另做一套产品 */
@Composable
internal fun BoardDetail(
    title: String,
    tracks: List<OnlineTrack>,
    loading: Boolean,
    error: String?,
    loadingMore: Boolean = false,
    hasMore: Boolean = false,
    morePaused: Boolean = false,
    songTotal: Int = 0,
    favoriteKeys: Set<String> = emptySet(),
    listState: LazyListState = rememberSmoothLazyListState(),
    /** 换了一个榜才 +1。和 [scrolledGen] 一起避免返回时再滚回顶部。 */
    scrollGen: Int = 0,
    scrolledGen: Int = 0,
    onScrolled: (Int) -> Unit = {},
    onPlay: (List<OnlineTrack>, Int) -> Unit,
    onFavorite: (OnlineTrack) -> Unit,
    onPlayNext: (OnlineTrack) -> Unit = {},
    onAddToPlaylist: (OnlineTrack) -> Unit = {},
    onBatchFavorite: (List<OnlineTrack>) -> Unit = {},
    onBatchAdd: (List<OnlineTrack>) -> Unit = {},
    onNearEnd: () -> Unit = {},
    onResumeAuto: () -> Unit = {},
    /** 榜单取数失败时的重试（与歌单详情同一口径） */
    onRetry: () -> Unit = {},
    /** 已离线曲目键（给每行打「已下载」标记） */
    offlineKeys: Set<String> = emptySet(),
    currentKey: String? = null,
    onBatchDownload: ((List<OnlineTrack>) -> Unit)? = null,
    onBatchRemoveOffline: ((List<OnlineTrack>) -> Unit)? = null,
    onDownloadAll: (() -> Unit)? = null,
    /** 顶栏「更多」菜单共享的工具状态 */
    toolState: OnlineListToolState? = null,
    /** 当前榜单所属平台可用的音源（首项由「自动（按顺序）」表达） */
    sourceOptions: List<Pair<String, String>> = emptyList(),
    selectedSourceOwner: String? = null,
    onChooseSource: ((String?) -> Unit)? = null,
) {
    val count = maxOf(songTotal, tracks.size)
    OnlineTrackDetail(
        tracks = tracks,
        loading = loading,
        error = if (tracks.isEmpty() && !loading) error else null,
        loadingMore = loadingMore,
        hasMore = hasMore,
        morePaused = morePaused,
        listState = listState,
        scrollGen = scrollGen,
        scrolledGen = scrolledGen,
        onScrolled = onScrolled,
        onRetry = onRetry,
        onNearEnd = onNearEnd,
        onResumeAuto = onResumeAuto,
        favoriteKeys = favoriteKeys,
        onPlay = onPlay,
        onFavorite = onFavorite,
        onPlayNext = onPlayNext,
        onAddToPlaylist = onAddToPlaylist,
        onBatchFavorite = onBatchFavorite,
        onBatchAdd = onBatchAdd,
        currentKey = currentKey,
        offlineKeys = offlineKeys,
        onBatchDownload = onBatchDownload,
        onBatchRemoveOffline = onBatchRemoveOffline,
        onDownloadAll = onDownloadAll,
        toolState = toolState,
        header = {
            Surface(
                shape = RoundedCornerShape(Radius.l),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        AppStrings.s(R.string.online_sheet_song_count, count),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TextButton(
                            onClick = { playVisible() },
                            enabled = canPlay,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(stringResource(R.string.play_all), maxLines = 1, softWrap = false)
                        }
                        TextButton(
                            onClick = { playShuffled() },
                            enabled = canPlay,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(stringResource(R.string.online_detail_shuffle), maxLines = 1, softWrap = false)
                        }
                    }
                    // 列表工具已收进顶栏「更多」菜单，卡片内不再留工具行。
                    if (onChooseSource != null || sourceOptions.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        InlineSourcePicker(
                            options = sourceOptions,
                            selected = selectedSourceOwner,
                            onChoose = { ownerId -> onChooseSource?.invoke(ownerId) },
                        )
                    }
                }
            }
        },
    )
}
