package com.luckylearning.windtone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.ui.theme.Radius
import com.luckylearning.windtone.ui.theme.Spacing
import kotlinx.coroutines.launch

/** 和本地歌单详情同一道门槛：短列表滚动比调键盘快。 */
private const val TRACK_SEARCH_THRESHOLD = 30

/**
 * 列表详情头部卡片的操作面。
 *
 * 歌单 / 榜单 / 歌手的头部卡片由调用方自己画（封面、标题、简介各不相同），
 * 但「播放全部 / 随机播放」与列表工具（搜索、多选、排序、分组、定位当前）
 * 归 [OnlineTrackDetail] 管：调用方在卡片里调 [tools]() 就能把这些控件收进
 * 同一张卡片，不再在卡片外另起两行把首屏切碎。
 */
internal class OnlineListHeaderScope(
    /** 播放当前可见列表（搜索过滤 / 排序分组之后的顺序） */
    val playVisible: () -> Unit,
    /** 随机播放当前可见列表 */
    val playShuffled: () -> Unit,
    /** 当前是否有可播曲目 */
    val canPlay: Boolean,
    /** 列表工具：搜索 + 多选 + 排序 / 分组 / 定位当前 */
    val tools: @Composable () -> Unit,
)

/**
 * 在线歌单 / 排行榜详情共用的曲目列表。
 *
 * 播放、歌单内搜索、多选批量加入 / 收藏、排序分组、随机与定位都在这里。
 * 搜索只在超过 30 首时出现；多选在有歌曲时一直可用。
 * 排序与分组全部是只读投影，不改写平台顺序或本地缓存。
 *
 * 这些工具不再自占卡片外的两行：通过 [OnlineListHeaderScope.tools] 嵌进调用方的
 * 头部卡片（歌单卡 / 榜单卡 / 歌手卡），卡片就是列表的「控制台」。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OnlineTrackDetail(
    tracks: List<OnlineTrack>,
    loading: Boolean,
    error: String?,
    loadingMore: Boolean,
    hasMore: Boolean,
    morePaused: Boolean,
    listState: LazyListState,
    scrollGen: Int,
    scrolledGen: Int,
    onScrolled: (Int) -> Unit,
    onRetry: () -> Unit,
    onNearEnd: () -> Unit,
    onResumeAuto: () -> Unit,
    favoriteKeys: Set<String>,
    onPlay: (List<OnlineTrack>, Int) -> Unit,
    onFavorite: (OnlineTrack) -> Unit,
    onPlayNext: (OnlineTrack) -> Unit,
    onAddToPlaylist: (OnlineTrack) -> Unit,
    onBatchFavorite: (List<OnlineTrack>) -> Unit,
    onBatchAdd: (List<OnlineTrack>) -> Unit,
    /** 头部卡片：在卡片里用 [OnlineListHeaderScope.playVisible] / [OnlineListHeaderScope.playShuffled] 接播放按钮，用 [OnlineListHeaderScope.tools] 嵌列表工具 */
    header: @Composable OnlineListHeaderScope.() -> Unit,
    modifier: Modifier = Modifier,
    /** 下拉刷新中（保留旧数据时不切骨架） */
    refreshing: Boolean = false,
    /** 下拉刷新回调；null 表示这处详情不支持下拉刷新 */
    onRefresh: (() -> Unit)? = null,
    /** 当前播放曲目的 stableKey，用于「定位当前」 */
    currentKey: String? = null,
    /** 已离线保存到本地下载目录的曲目键 */
    offlineKeys: Set<String> = emptySet(),
    onBatchQueue: ((List<OnlineTrack>) -> Unit)? = null,
    onBatchNext: ((List<OnlineTrack>) -> Unit)? = null,
    onBatchDownload: ((List<OnlineTrack>) -> Unit)? = null,
    onBatchRemoveOffline: ((List<OnlineTrack>) -> Unit)? = null,
    /** 整单下载入口：由顶栏「更多」菜单调用；歌单详情走自己的 header 按钮也可同时传 */
    onDownloadAll: (() -> Unit)? = null,
    onReplace: ((OnlineTrack) -> Unit)? = null,
    /**
     * 工具状态由 [OnlinePage] 持有，供顶栏「更多」菜单与列表共享。
     * 单独渲染（如单测）时不传，内部自建一份并按列表身份自动重置。
     */
    toolState: OnlineListToolState? = null,
) {
    val ownToolState = remember { OnlineListToolState() }
    val tools = toolState ?: ownToolState
    // 换列表（首曲变了）时清空搜索 / 多选 / 排序，避免上一份列表的状态串到这一份
    LaunchedEffect(tracks.firstOrNull()?.stableKey) { tools.reset() }
    val searchable = tracks.size > TRACK_SEARCH_THRESHOLD
    val ordered = remember(tracks, tools.query, tools.sort, tools.group) {
        arrangeOnlineTracks(tracks, tools.query, tools.sort, tools.group)
    }
    val entries = remember(ordered, tools.group) { groupOnlineEntries(ordered, tools.group) }
    val currentVisible = currentKey != null && ordered.any { it.stableKey == currentKey }
    // 能力回写顶栏菜单：搜索是否够长、能否定位当前
    LaunchedEffect(searchable, currentVisible) {
        tools.searchable = searchable
        tools.canLocate = currentVisible
    }
    val listScope = rememberCoroutineScope()

    fun runBatch(action: (List<OnlineTrack>) -> Unit) {
        val chosen = ordered.filter { it.stableKey in tools.selected }
        if (chosen.isNotEmpty()) action(chosen)
        tools.selecting = false
        tools.selected.clear()
    }

    when {
        loading && tracks.isEmpty() -> LxListSkeleton(rows = 8, modifier = modifier)
        tracks.isEmpty() -> LxEmptyPane(
            title = error ?: AppStrings.s(R.string.online_sheet_empty),
            modifier = modifier,
            action = if (error != null) {
                { Button(onClick = onRetry) { Text(AppStrings.s(R.string.online_retry)) } }
            } else {
                null
            },
        )
        else -> {
            LaunchedEffect(scrollGen) {
                if (scrollGen == 0 || scrollGen == scrolledGen) return@LaunchedEffect
                listState.scrollToItem(0)
                onScrolled(scrollGen)
            }
            var pausedAt by remember { mutableIntStateOf(Int.MIN_VALUE) }
            LaunchedEffect(listState, hasMore, morePaused, tools.query, tools.selecting) {
                snapshotFlow {
                    val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                    val total = listState.layoutInfo.totalItemsCount
                    last to total
                }.collect { (last, total) ->
                    if (tools.query.isNotBlank() || tools.selecting) return@collect
                    if (morePaused) {
                        if (pausedAt == Int.MIN_VALUE) pausedAt = last
                        else if (last != pausedAt && last >= 0) {
                            pausedAt = Int.MIN_VALUE
                            onResumeAuto()
                        }
                        return@collect
                    }
                    pausedAt = Int.MIN_VALUE
                    val nearEnd = !loading && !loadingMore && hasMore && total > 0 && last >= total - 4
                    if (nearEnd) onNearEnd()
                }
            }

            fun toggleSelecting() {
                tools.selecting = !tools.selecting
                if (!tools.selecting) tools.selected.clear()
            }

            fun locateCurrent() {
                val idx = entries.indexOfFirst {
                    it is OnlineDetailEntry.Track && it.track.stableKey == currentKey
                }
                if (idx >= 0) listScope.launch { listState.animateScrollToItem(idx + 1) }
            }

            // 把动作句柄回写顶栏菜单：多选开关 / 定位当前 / 下载全部
            tools.onToggleSelecting = { toggleSelecting() }
            tools.onLocate = { locateCurrent() }
            tools.onDownloadAll = onDownloadAll

            val canPlay = ordered.isNotEmpty()
            val headerScope = OnlineListHeaderScope(
                playVisible = { if (canPlay) onPlay(ordered, 0) },
                playShuffled = { if (canPlay) onPlay(shuffledOnlineTracks(ordered), 0) },
                canPlay = canPlay,
                // 工具已收进顶栏「更多」菜单，卡片内不再渲染工具行。
                tools = {},
            )

            Column(modifier.fillMaxSize()) {
                // 多选操作条只在多选态出现，固定在列表上方：卡片随列表滚走以后，
                // 全选 / 批量操作仍然顺手可点，不必先把列表滚回顶部。
                if (tools.selecting) {
                    OnlineSelectionPanel(
                        selectedCount = tools.selected.size,
                        canRemoveOffline = tools.selected.any { it in offlineKeys },
                        onSelectAll = {
                            tools.selected.clear()
                            tools.selected.addAll(ordered.map { it.stableKey })
                        },
                        onInvert = {
                            val currentKeys = ordered.map { it.stableKey }
                            val next = currentKeys.filter { it !in tools.selected }
                            tools.selected.clear()
                            tools.selected.addAll(next)
                        },
                        onExit = { toggleSelecting() },
                        onBatchFavorite = { runBatch(onBatchFavorite) },
                        onBatchAdd = { runBatch(onBatchAdd) },
                        onBatchQueue = onBatchQueue?.let { cb -> { runBatch(cb) } },
                        onBatchNext = onBatchNext?.let { cb -> { runBatch(cb) } },
                        onBatchDownload = onBatchDownload?.let { cb -> { runBatch(cb) } },
                        onBatchRemoveOffline = onBatchRemoveOffline?.let { cb -> { runBatch(cb) } },
                    )
                }
                PullToRefreshBox(
                    isRefreshing = refreshing,
                    onRefresh = { onRefresh?.invoke() },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) {
                    LazyColumn(
                        Modifier.fillMaxSize().padding(horizontal = 12.dp),
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(Spacing.s),
                        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                    ) {
                        item(key = "head") { headerScope.header() }
                        if (ordered.isEmpty()) {
                            item(key = "empty") {
                                LxEmptyPane(
                                    title = stringResource(R.string.lib_lists_empty_search_title),
                                    modifier = Modifier.fillMaxWidth().height(220.dp),
                                )
                            }
                        } else {
                            items(
                                entries,
                                key = { it.key },
                                contentType = { if (it is OnlineDetailEntry.Header) "header" else "track" },
                            ) { entry ->
                                when (entry) {
                                    is OnlineDetailEntry.Header -> Text(
                                        entry.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 6.dp),
                                    )
                                    is OnlineDetailEntry.Track -> {
                                        val track = entry.track
                                        val index = entry.index
                                        val checked = track.stableKey in tools.selected
                                        TrackRow(
                                            track = track,
                                            favorite = track.stableKey in favoriteKeys,
                                            selected = if (tools.selecting) checked else null,
                                            offline = track.stableKey in offlineKeys,
                                            onPlay = {
                                                if (tools.selecting) {
                                                    if (checked) tools.selected.remove(track.stableKey) else tools.selected.add(track.stableKey)
                                                } else {
                                                    onPlay(ordered, index)
                                                }
                                            },
                                            onFavorite = { onFavorite(track) },
                                            onPlayNext = if (tools.selecting) null else ({ onPlayNext(track) }),
                                            onAddToPlaylist = if (tools.selecting) null else ({ onAddToPlaylist(track) }),
                                            onReplace = if (tools.selecting) null else onReplace?.let { { it(track) } },
                                            // 单曲下载复用批量下载的同一条管线：传一个只有 1 首的列表，
                                            // 进度、取消、重试、音质与 Wi-Fi 偏好全部沿用，不另起下载实现。
                                            onDownload = if (tools.selecting) null else onBatchDownload?.let { cb -> { cb(listOf(track)) } },
                                            onRemoveOffline = if (tools.selecting) null else onBatchRemoveOffline?.let { cb -> { cb(listOf(track)) } },
                                            staggerMs = (index % 6) * 30L,
                                        )
                                    }
                                }
                            }
                            if (loadingMore) {
                                item(key = "more") {
                                    Row(
                                        Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                        horizontalArrangement = Arrangement.Center,
                                    ) {
                                        CircularProgressIndicator(
                                            Modifier.height(18.dp).width(18.dp),
                                            strokeWidth = 2.dp,
                                        )
                                    }
                                }
                            } else if (morePaused && tools.query.isBlank()) {
                                item(key = "more-failed") {
                                    Text(
                                        stringResource(R.string.online_more_failed),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 卡片内的列表工具

/**
 * 嵌在头部卡片里的列表工具面板。
 *
 * 两行：第一行（长列表）歌单内搜索 + 多选；第二行排序 / 分组 / 定位当前。
 * 短列表（≤30 首）不出搜索框，排序与多选并成一行，既不浪费首屏也不缺入口。
 */
@Composable
private fun OnlineListToolsPanel(
    searchable: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    selecting: Boolean,
    onToggleSelecting: () -> Unit,
    showArrange: Boolean,
    sort: OnlineDetailSort,
    onSort: (OnlineDetailSort) -> Unit,
    group: OnlineDetailGroup,
    onGroup: (OnlineDetailGroup) -> Unit,
    canLocate: Boolean,
    onLocate: () -> Unit,
    onDownloadAll: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (searchable) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                InlineListSearchField(
                    query = query,
                    onQuery = onQuery,
                    modifier = Modifier.weight(1f),
                )
                SelectToggleChip(
                    selecting = selecting,
                    onClick = onToggleSelecting,
                )
            }
        }
        if (showArrange || !searchable) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (showArrange) {
                        SortToolChip(sort = sort, onSort = onSort)
                        GroupToolChip(group = group, onGroup = onGroup)
                        ListToolChip(
                            label = stringResource(R.string.online_detail_locate),
                            icon = AppIcons.Locate,
                            active = false,
                            enabled = canLocate,
                            onClick = onLocate,
                        )
                    }
                    if (onDownloadAll != null) {
                        ListToolChip(
                            label = stringResource(R.string.vp_download_all),
                            icon = AppIcons.Download,
                            active = false,
                            onClick = onDownloadAll,
                        )
                    }
                }
                if (!searchable) {
                    SelectToggleChip(selecting = selecting, onClick = onToggleSelecting)
                }
            }
        }
    }
}

@Composable
private fun SelectToggleChip(selecting: Boolean, onClick: () -> Unit) {
    ListToolChip(
        label = stringResource(if (selecting) R.string.pl_select_exit else R.string.online_sheet_select),
        icon = null,
        active = selecting,
        onClick = onClick,
    )
}

@Composable
private fun SortToolChip(sort: OnlineDetailSort, onSort: (OnlineDetailSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val active = sort != OnlineDetailSort.ORIGINAL
    Box {
        ListToolChip(
            label = stringResource(sort.labelRes()),
            icon = AppIcons.Sort,
            active = active,
            dropdown = true,
            onClick = { open = true },
        )
        AppMenu(expanded = open, onDismissRequest = { open = false }) {
            OnlineDetailSort.entries.forEach { mode ->
                DropdownMenuItem(
                    text = { Text(stringResource(mode.labelRes())) },
                    trailingIcon = if (mode == sort) {
                        {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    } else {
                        null
                    },
                    onClick = {
                        onSort(mode)
                        open = false
                    },
                )
            }
        }
    }
}

@Composable
private fun GroupToolChip(group: OnlineDetailGroup, onGroup: (OnlineDetailGroup) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val active = group != OnlineDetailGroup.NONE
    Box {
        ListToolChip(
            label = stringResource(group.labelRes()),
            icon = AppIcons.QueueMusic,
            active = active,
            dropdown = true,
            onClick = { open = true },
        )
        AppMenu(expanded = open, onDismissRequest = { open = false }) {
            OnlineDetailGroup.entries.forEach { mode ->
                DropdownMenuItem(
                    text = { Text(stringResource(mode.labelRes())) },
                    trailingIcon = if (mode == group) {
                        {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    } else {
                        null
                    },
                    onClick = {
                        onGroup(mode)
                        open = false
                    },
                )
            }
        }
    }
}

/** 工具栏小胶囊：36dp 高，和搜索框同高；非默认档用主色淡底标出「当前不是平台顺序 / 没分组」。 */
@Composable
internal fun ListToolChip(
    label: String,
    icon: ImageVector?,
    active: Boolean,
    enabled: Boolean = true,
    dropdown: Boolean = false,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val bg = when {
        !enabled -> scheme.onSurface.copy(alpha = 0.04f)
        active -> scheme.primary.copy(alpha = 0.14f)
        else -> scheme.surfaceContainerHigh
    }
    val fg = when {
        !enabled -> scheme.onSurfaceVariant.copy(alpha = 0.45f)
        active -> scheme.primary
        else -> scheme.onSurface
    }
    Row(
        modifier = Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(Radius.s))
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.width(15.dp).height(15.dp),
                tint = fg,
            )
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            maxLines = 1,
            softWrap = false,
        )
        if (dropdown) {
            Spacer(Modifier.width(1.dp))
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.width(16.dp).height(16.dp),
                tint = fg.copy(alpha = 0.8f),
            )
        }
    }
}

/** 卡片内嵌的歌单搜索框：36dp 高，不用默认 56dp 的 OutlinedTextField 去撑高卡片。 */
@Composable
private fun InlineListSearchField(
    query: String,
    onQuery: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val textStyle = MaterialTheme.typography.bodySmall
    BasicTextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        textStyle = textStyle.copy(color = scheme.onSurface),
        cursorBrush = SolidColor(scheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {}),
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(Radius.s))
            .background(scheme.surfaceContainerHigh)
            .padding(horizontal = 10.dp),
        decorationBox = { inner ->
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = AppIcons.Search,
                    contentDescription = null,
                    modifier = Modifier.width(16.dp).height(16.dp),
                    tint = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(6.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            stringResource(R.string.pl_search_hint),
                            style = textStyle,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
                if (query.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .height(28.dp)
                            .width(28.dp)
                            .clip(CircleShape)
                            .clickable { onQuery("") },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.cd_clear_search),
                            modifier = Modifier.width(14.dp).height(14.dp),
                            tint = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
    )
}

/**
 * 顶栏「更多」菜单里的列表工具内容：搜索 / 多选 / 排序 / 分组 / 定位当前 / 下载全部。
 *
 * 与 [OnlineTrackDetail] 通过 [OnlineListToolState] 共享同一份状态；菜单只改状态，
 * 列表在重组时读取同一份，读写闭环。调用方（OnlinePage）用 AppMenu 包一层即可。
 */
@Composable
internal fun OnlineListToolsMenuContent(
    state: OnlineListToolState,
    showArrange: Boolean,
    onClose: () -> Unit,
) {
    if (state.searchable) {
        InlineListSearchField(
            query = state.query,
            onQuery = { state.query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        )
    }
    DropdownMenuItem(
        text = {
            Text(stringResource(if (state.selecting) R.string.pl_select_exit else R.string.online_sheet_select))
        },
        onClick = { state.onToggleSelecting(); onClose() },
    )
    if (showArrange) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        DropdownMenuItem(
            text = { Text(stringResource(R.string.online_detail_sort_title)) },
            enabled = false,
            onClick = {},
        )
        OnlineDetailSort.entries.forEach { mode ->
            DropdownMenuItem(
                text = { Text(stringResource(mode.labelRes())) },
                trailingIcon = if (mode == state.sort) {
                    { Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary) }
                } else null,
                onClick = { state.sort = mode; onClose() },
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        DropdownMenuItem(
            text = { Text(stringResource(R.string.online_detail_group_title)) },
            enabled = false,
            onClick = {},
        )
        OnlineDetailGroup.entries.forEach { mode ->
            DropdownMenuItem(
                text = { Text(stringResource(mode.labelRes())) },
                trailingIcon = if (mode == state.group) {
                    { Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary) }
                } else null,
                onClick = { state.group = mode; onClose() },
            )
        }
    }
    if (state.canLocate) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        DropdownMenuItem(
            text = { Text(stringResource(R.string.online_detail_locate)) },
            onClick = { state.onLocate(); onClose() },
        )
    }
    if (state.onDownloadAll != null) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.vp_download_all)) },
            onClick = { state.onDownloadAll?.invoke(); onClose() },
        )
    }
}

internal fun OnlineDetailSort.labelRes(): Int = when (this) {
    OnlineDetailSort.ORIGINAL -> R.string.online_detail_sort_original
    OnlineDetailSort.ARTIST -> R.string.online_detail_sort_artist
    OnlineDetailSort.ALBUM -> R.string.online_detail_sort_album
}

internal fun OnlineDetailGroup.labelRes(): Int = when (this) {
    OnlineDetailGroup.NONE -> R.string.online_detail_group_none
    OnlineDetailGroup.ARTIST -> R.string.online_detail_group_artist
    OnlineDetailGroup.ALBUM -> R.string.online_detail_group_album
}

// ---------------------------------------------------------------- 多选操作条

/** 多选态操作条：固定在列表上方，不受卡片滚走影响。 */
@Composable
private fun OnlineSelectionPanel(
    selectedCount: Int,
    canRemoveOffline: Boolean,
    onSelectAll: () -> Unit,
    onInvert: () -> Unit,
    onExit: () -> Unit,
    onBatchFavorite: () -> Unit,
    onBatchAdd: () -> Unit,
    onBatchQueue: (() -> Unit)?,
    onBatchNext: (() -> Unit)?,
    onBatchDownload: (() -> Unit)?,
    onBatchRemoveOffline: (() -> Unit)?,
) {
    val enabled = selectedCount > 0
    val pad = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.pl_selected_count, selectedCount),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onSelectAll, contentPadding = pad) {
                Text(stringResource(R.string.online_detail_select_all), maxLines = 1, softWrap = false)
            }
            TextButton(onClick = onInvert, contentPadding = pad) {
                Text(stringResource(R.string.online_detail_invert), maxLines = 1, softWrap = false)
            }
            TextButton(onClick = onExit, contentPadding = pad) {
                Text(stringResource(R.string.done), maxLines = 1, softWrap = false)
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            TextButton(
                onClick = onBatchFavorite,
                enabled = enabled,
                contentPadding = pad,
            ) {
                Text(stringResource(R.string.online_sheet_batch_fav), maxLines = 1, softWrap = false)
            }
            TextButton(
                onClick = onBatchAdd,
                enabled = enabled,
                contentPadding = pad,
            ) {
                Text(stringResource(R.string.online_sheet_batch_add), maxLines = 1, softWrap = false)
            }
            if (onBatchQueue != null) {
                TextButton(onClick = onBatchQueue, enabled = enabled, contentPadding = pad) {
                    Text(stringResource(R.string.online_detail_batch_queue), maxLines = 1, softWrap = false)
                }
            }
            if (onBatchNext != null) {
                TextButton(onClick = onBatchNext, enabled = enabled, contentPadding = pad) {
                    Text(stringResource(R.string.online_detail_batch_next), maxLines = 1, softWrap = false)
                }
            }
            if (onBatchDownload != null) {
                TextButton(onClick = onBatchDownload, enabled = enabled, contentPadding = pad) {
                    Text(stringResource(R.string.online_detail_batch_download), maxLines = 1, softWrap = false)
                }
            }
            if (onBatchRemoveOffline != null) {
                TextButton(
                    onClick = onBatchRemoveOffline,
                    enabled = canRemoveOffline,
                    contentPadding = pad,
                ) {
                    Text(stringResource(R.string.online_detail_batch_remove), maxLines = 1, softWrap = false)
                }
            }
        }
    }
}
