package com.luckylearning.windtone.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.Radius
import com.luckylearning.windtone.ui.theme.Spacing
import com.luckylearning.windtone.ui.theme.glassContainerColor
import com.luckylearning.windtone.ui.theme.isDarkScheme
import com.luckylearning.windtone.ui.theme.windShadow
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.LibrarySearch
import com.luckylearning.windtone.data.online.BuiltInSearch
import com.luckylearning.windtone.data.online.source.OnlineTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext


/**
 * 歌单页头：圆角图标块 + 下面一行「排行榜」。
 *
 * 附图是四块（收藏 / 最近 / 边播边存 / 本地）。歌手是后来加上的入口，留在同一行，
 * 不删。排行榜单独成一行，点整行仍进入榜单。
 *
 * [compact] 只给手机歌单页：内边距和图标收一档，排行榜不再用大标题字号。
 * 车机 / 平板不传，尺寸与原来一致。
 */
@Composable
internal fun DiscoverShortcuts(
    onFavorites: () -> Unit,
    onRecent: () -> Unit,
    onDownloads: () -> Unit,
    onLocal: () -> Unit,
    onArtists: () -> Unit,
    onBoards: () -> Unit,
    compact: Boolean = false,
) {
    val tileVertical = if (compact) 8.dp else 12.dp
    val iconSize = if (compact) 20.dp else 22.dp
    val labelGap = if (compact) 2.dp else 6.dp
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = if (compact) 2.dp else 4.dp)
            .testTag("discover-shortcuts"),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DiscoverTile(stringResource(R.string.vp_favorites), AppIcons.Favorite, Modifier.weight(1f), tileVertical, iconSize, labelGap, onFavorites)
            DiscoverTile(stringResource(R.string.vp_recent), AppIcons.History, Modifier.weight(1f), tileVertical, iconSize, labelGap, onRecent)
            DiscoverTile(stringResource(R.string.vp_downloads), AppIcons.Download, Modifier.weight(1f), tileVertical, iconSize, labelGap, onDownloads)
            DiscoverTile(stringResource(R.string.mine_local_music), AppIcons.MusicNote, Modifier.weight(1f), tileVertical, iconSize, labelGap, onLocal)
            DiscoverTile(
                stringResource(R.string.online_tab_artists),
                AppIcons.Person,
                Modifier.weight(1f).testTag("discover-artists"),
                tileVertical,
                iconSize,
                labelGap,
                onArtists,
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = if (compact) 6.dp else 14.dp)
                .heightIn(min = if (compact) 40.dp else 44.dp)
                .clip(RoundedCornerShape(Radius.s))
                .clickable(onClick = onBoards)
                .testTag("discover-boards"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.online_tab_boards),
                style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            Icon(
                AppIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(if (compact) 20.dp else 22.dp),
            )
        }
    }
}

@Composable
private fun DiscoverTile(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    verticalPadding: Dp = 12.dp,
    iconSize: Dp = 22.dp,
    labelGap: Dp = 6.dp,
    onClick: () -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(Radius.m))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(vertical = verticalPadding, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(iconSize),
            tint = MaterialTheme.colorScheme.primary,
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(top = labelGap),
        )
    }
}

@Composable
internal fun ShortcutCard(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    LxCard(onClick = onClick, modifier = modifier, contentPadding = PaddingValues(vertical = 6.dp, horizontal = 2.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
internal fun SearchBody(
    listState: LazyListState,
    keyword: String,
    onKeyword: (String) -> Unit,
    searching: Boolean,
    onSearch: () -> Unit,
    selectedSource: String,
    onSelectSource: (String) -> Unit,
    /** 接口动态探测出的可搜索平台；界面不再写死四家 */
    sourceIds: List<String> = BuiltInSearch.SOURCES,
    sourceNames: Map<String, String> = BuiltInSearch.SOURCE_NAMES,
    searched: Boolean,
    results: List<BuiltInSearch.Result>,
    loadingMore: Map<String, Boolean>,
    onLoadMore: (BuiltInSearch.Result) -> Unit,
    /** 搜索历史（最新在前）；未搜索或输入框为空时展示 */
    history: List<String> = emptyList(),
    onPickHistory: (String) -> Unit = {},
    onDeleteHistory: (String) -> Unit = {},
    onClearHistory: () -> Unit = {},
    favoriteKeys: Set<String> = emptySet(),
    /** 本地曲库：与在线结果混排显示，不再需要切模式单独搜一次 */
    localSongs: List<Song> = emptyList(),
    onPlayLocal: (List<Song>, Int) -> Unit = { _, _ -> },
    onFavoriteLocal: (Song) -> Unit = {},
    onPlay: (List<OnlineTrack>, Int) -> Unit,
    onFavorite: (OnlineTrack) -> Unit,
    /** 搜索结果里的单曲下载；复用整单下载面板 */
    onDownload: ((OnlineTrack) -> Unit)? = null,
) {
    // 本地命中与在线结果同屏；「本地」chip 时只有这一段。
    // 全库过滤在 Default 线程做（万首库是几十毫秒的活），放 remember 里会卡主线程组合；
    // 用 LaunchedEffect + 短防抖，输入时即时回显、列表晚一帧跟上，且自动丢弃过期结果。
    var localHits by remember { mutableStateOf(emptyList<Song>()) }
    LaunchedEffect(keyword, searched, localSongs) {
        localHits = if (!searched || keyword.isBlank() || localSongs.isEmpty()) {
            emptyList()
        } else {
            delay(120L)
            withContext(Dispatchers.Default) {
                LibrarySearch.search(localSongs, keyword).take(50)
            }
        }
    }
    // 平台筛选即时生效：不重新请求，直接按所选平台过滤已拿到的结果。
    // 「全部」= 本地 + 各在线平台混排；「本地」= 只有本地曲库；单平台 = 只看这一家。
    val showLocal = selectedSource == "all" || selectedSource == "local"
    val visibleGroups = when (selectedSource) {
        "all" -> results
        "local" -> emptyList()
        else -> results.filter { it.source == selectedSource }
    }
    val visibleLocal = if (showLocal) localHits else emptyList()
    Column(Modifier.fillMaxSize()) {
        // 搜索区做成一张卡：输入框与按钮同属一个容器，避免两个控件各自为政
        Surface(
            shape = RoundedCornerShape(Radius.l),
            color = glassContainerColor(),
            border = BorderStroke(1.dp, AppVisual.glassBorder(isDarkScheme())),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .windShadow(level = 2, shape = RoundedCornerShape(Radius.l)),
        ) {
            Row(
                Modifier.padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = keyword,
                    onValueChange = onKeyword,
                    placeholder = { Text(stringResource(R.string.online_search_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(Radius.m),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = onSearch,
                    enabled = !searching,
                    shape = RoundedCornerShape(Radius.l),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                ) {
                    Text(if (searching) stringResource(R.string.online_searching) else stringResource(R.string.online_search))
                }
            }
        }
        // 历史只在「还没搜」或「输入框已清空」时出现：搜完就让位给结果，不长期占屏。
        if (history.isNotEmpty() && (keyword.isBlank() || !searched)) {
            SearchHistoryRow(
                history = history,
                onPick = onPickHistory,
                onDelete = onDeleteHistory,
                onClear = onClearHistory,
            )
        }
        SourceFilterRow(
            selected = selectedSource,
            sourceIds = sourceIds,
            sourceNames = sourceNames,
            onSelect = onSelectSource,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                // 搜索是「等一屏结果」，用骨架保持列表的形状，结果回来时不会整页跳一下
                searching -> LxListSkeleton(rows = 6)
                !searched -> LxEmptyPane(title = stringResource(R.string.online_idle_hint))
                visibleGroups.all { it.tracks.isEmpty() } && visibleLocal.isEmpty() -> {
                    val errors = visibleGroups.mapNotNull { it.error }
                    if (errors.isNotEmpty() && errors.size == visibleGroups.size) {
                        LxEmptyPane(
                            title = stringResource(R.string.online_all_sources_failed),
                            hint = errors.joinToString("\n"),
                        )
                    } else {
                        LxEmptyPane(title = stringResource(R.string.online_no_result))
                    }
                }
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    // 本地曲与在线曲同屏：同名同歌手在各自分区里都能看到，用来源角标区分。
                    if (visibleLocal.isNotEmpty()) {
                        item(key = "head_local") {
                            LxSectionTitle(
                                text = stringResource(R.string.source_local),
                                count = visibleLocal.size,
                            )
                        }
                        itemsIndexed(
                            visibleLocal,
                            key = { _, song -> "local:${song.stableKey}" },
                            contentType = { _, _ -> "local" },
                        ) { index, song ->
                            MySongRow(
                                song = song,
                                favorite = song.stableKey in favoriteKeys,
                                showFavorite = true,
                                onPlay = { onPlayLocal(visibleLocal, index) },
                                onFavorite = { onFavoriteLocal(song) },
                                sourceLabel = stringResource(R.string.source_local),
                            )
                        }
                    }
                    visibleGroups.forEach { group ->
                        // UI 层最后一道防线：即使数据层漏了重复，也不把重复 key 交给 LazyColumn。
                        // 播放列表与 itemsIndexed 必须用同一份去重后的 tracks，否则索引会错位。
                        val tracks = group.tracks.distinctBy { it.stableKey }
                        if (tracks.isEmpty()) return@forEach
                        item(key = "head_${group.source}") {
                            LxSectionTitle(
                                text = BuiltInSearch.SOURCE_NAMES[group.source] ?: group.source,
                                count = tracks.size,
                            )
                        }
                        itemsIndexed(
                            tracks,
                            key = { _, track -> "${group.source}:${track.stableKey}" },
                            contentType = { _, _ -> "track" },
                        ) { index, track ->
                            TrackRow(
                                track = track,
                                favorite = track.stableKey in favoriteKeys,
                                onPlay = { onPlay(tracks, index) },
                                onFavorite = { onFavorite(track) },
                                staggerMs = (index % 8) * 30L,
                                sourceLabel = (BuiltInSearch.SOURCE_NAMES[group.source] ?: group.source)
                                    .removeSuffix("音乐"),
                                onDownload = onDownload?.let { cb -> { cb(track) } },
                            )
                        }
                        item(key = "more_${group.source}") {
                            val loading = loadingMore[group.source] == true
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                TextButton(onClick = { onLoadMore(group) }, enabled = !loading) {
                                    if (loading) {
                                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    Text(
                                        if (loading) stringResource(R.string.online_searching)
                                        else stringResource(R.string.online_load_more),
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

/**
 * 搜索历史：标题 + 清空，下面按 `FlowRow` 自适应折行。
 *
 * 每一项是「文字 + 独立 ×」：整块点 = 用这个词重搜，× 只删这一条。
 * 不能整块长按删除 —— 搜索页的主要动作是「再搜一次」，长按会把这件事藏起来。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun SearchHistoryRow(
    history: List<String>,
    onPick: (String) -> Unit,
    onDelete: (String) -> Unit,
    onClear: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.online_search_history),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.online_history_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = onClear,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Text(stringResource(R.string.common_clear), style = MaterialTheme.typography.labelSmall)
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            history.forEach { query ->
                // 整块只有「点按 = 重搜」一个动作；删除改成更费力的长按（删了还能撤销），
                // 不在词尾挂 ×：小标签里 × 的点击区紧贴文字，点词十有八九变成误删。
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.s))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .combinedClickable(
                            onClick = { onPick(query) },
                            onLongClick = { onDelete(query) },
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        query,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 200.dp),
                    )
                }
            }
        }
    }
}

/** 源筛选：全部 / 本地 + 各在线平台。切换即时生效：直接过滤当前结果，未搜过的平台由调用方补搜 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SourceFilterRow(
    selected: String,
    sourceIds: List<String>,
    sourceNames: Map<String, String>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = listOf("all", "local") + sourceIds
    LazyRow(
        state = rememberSmoothLazyListState(nestedPrefetchItemCount = 8),
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        items(options, contentType = { "source" }) { id ->
            LxFilterChip(
                selected = selected == id,
                onClick = { onSelect(id) },
                label = {
                    Text(
                        when (id) {
                            "all" -> stringResource(R.string.online_filter_all)
                            "local" -> stringResource(R.string.source_local)
                            else -> sourceNames[id]?.removeSuffix("音乐") ?: id
                        },
                        style = MaterialTheme.typography.labelMedium,
                    )
                },
            )
        }
    }
}
