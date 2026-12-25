package com.luckylearning.windtone.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.online.BuiltInSearch
import com.luckylearning.windtone.data.online.OnlineBoards
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.diag.HomeLoadTrace
import com.luckylearning.windtone.state.LibraryUiState
import com.luckylearning.windtone.state.PlaylistInfo
import com.luckylearning.windtone.ui.BoardsList
import com.luckylearning.windtone.ui.HomeOnlineUiState
import com.luckylearning.windtone.ui.MyListDetailPane
import com.luckylearning.windtone.ui.NavigationMotion
import com.luckylearning.windtone.ui.SonglistPane
import com.luckylearning.windtone.ui.SonglistUiState
import com.luckylearning.windtone.ui.theme.AppTypography
import com.luckylearning.windtone.ui.theme.Radius
import com.luckylearning.windtone.ui.theme.Spacing
import com.luckylearning.windtone.ui.theme.adaptiveDensity

/**
 * 发现页 V2：个人听歌控制台（先继续听，再访问自己的音乐，最后发现新的音乐）。
 *
 * 顶部四标签（推荐 / 排行榜 / 歌单 / 最近播放）是**页内标签**：切换只换下方内容区，
 * 不压导航栈、不换整页、不重建外壳，标签状态由主界面托管（下钻歌单 / 榜单详情再返回
 * 仍停在原来那个标签）。
 *
 * 严格约束：
 * - 推荐页单一纵向 [LazyColumn]，无嵌套纵向滚动；由调用方持有 [LazyListState] 以在页面切换后保留滚动位置；
 * - 榜单 / 歌单 / 最近播放标签直接复用在线域与曲库域已有组件与状态，不另写一套；
 * - 当前播放曲目统一由底部 `NowPlayingBar` 呈现，本页不再重复放置续播卡片，也不订阅高频播放进度；
 * - 不访问 DAO / 文件 / 网络，也不创建 ViewModel：状态来自 [LibraryUiState]、
 *   [HomeOnlineUiState] 与主界面传入的页内标签数据；
 * - 手机与车机共用同一实现，仅通过 [adaptiveDensity] 调整尺寸与热区；平板内容宽度受 `contentMaxWidth` 约束。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeScreen(
    library: LibraryUiState,
    listState: LazyListState = rememberLazyListState(),
    /** 页内标签：0 推荐 / 1 排行榜 / 2 歌单 / 3 最近播放 */
    tab: Int = 0,
    onSelectTab: (Int) -> Unit = {},
    onOpenDrawer: () -> Unit,
    onSearch: () -> Unit,
    onOpenLocal: () -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenRecent: () -> Unit,
    onOpenMyLists: () -> Unit,
    onOpenRecentAdded: () -> Unit,
    onOpenOnlineSheets: () -> Unit,
    onOpenOnlineBoards: () -> Unit,
    onlineDiscovery: HomeOnlineUiState = HomeOnlineUiState(),
    onOpenOnlineSheet: (OnlineSonglists.Sheet) -> Unit = {},
    onOpenOnlineBoard: (OnlineBoards.Board) -> Unit = {},
    onRetryOnlineSheets: () -> Unit = {},
    onRetryOnlineBoard: (OnlineBoards.Board) -> Unit = {},
    onPlaySongs: (List<Song>, Int, String) -> Unit,
    onSongLongPress: (Song) -> Unit,
    onOpenPlaylist: (PlaylistInfo) -> Unit,
    onRequestScan: () -> Unit,
    onOpenScanScope: () -> Unit,
    /** 顶部「继续播放」：暂停时续播、播放中打开播放页、无队列时随机起播 */
    onContinuePlay: () -> Unit = {},
    onOpenAliyun: () -> Unit = {},
    // ---- 页内标签内容：由主界面从同一份在线状态 / 曲库投影传入 ----
    boardsGroups: List<OnlineBoards.Group> = OnlineBoards.GROUPS,
    boardSource: String = "",
    onBoardSourceChange: (String) -> Unit = {},
    boardsListState: LazyListState = rememberLazyListState(),
    songlistState: SonglistUiState? = null,
    sheetGridState: LazyGridState = rememberLazyGridState(),
    sheetSources: List<String> = OnlineSonglists.SOURCES,
    sheetSourceNames: Map<String, String> = BuiltInSearch.SOURCE_NAMES,
    sheetSearchHistory: List<String> = emptyList(),
    sheetRecent: List<OnlineSonglists.Sheet> = emptyList(),
    sheetSaved: List<OnlineSonglists.Sheet> = emptyList(),
    onSheetSearchSubmitted: (String) -> Unit = {},
    onClearSheetSearchHistory: () -> Unit = {},
    recent: List<Song> = library.extraRecent,
    currentKey: String? = null,
    isPlaying: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val density = adaptiveDensity()
    val recentAdded = library.extraRecentlyAdded
    val recentAddedTop = remember(recentAdded) { recentAdded.take(5) }
    val recentAddedLabel = stringResource(R.string.home_section_recent_added)
    val recentLabel = stringResource(R.string.home_section_recent)
    val bottomSpacing = density.nowPlayingBar + Spacing.l

    LaunchedEffect(Unit) { HomeLoadTrace.once("home:first-compose") }
    val hasEffectiveContent = library.libraryLoaded ||
        recentAdded.isNotEmpty() ||
        onlineDiscovery.sheets.isNotEmpty() ||
        onlineDiscovery.boards.isNotEmpty()
    LaunchedEffect(hasEffectiveContent) {
        if (hasEffectiveContent) {
            HomeLoadTrace.once(
                "home:first-content-shown",
                "songs=${library.songs.size} added=${recentAdded.size} " +
                    "sheets=${onlineDiscovery.sheets.size} boards=${onlineDiscovery.boards.size}",
            )
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // 顶栏与页内标签固定在上方：切标签只替换下方内容区，整页外壳保持不动。
        HomeV2TopBar(
            onOpenDrawer = onOpenDrawer,
            onSearch = onSearch,
            onContinuePlay = onContinuePlay,
        )
        HomeV2CategoryChips(
            active = tab,
            onSelect = onSelectTab,
            modifier = Modifier
                .padding(horizontal = density.horizontalPadding)
                .padding(top = Spacing.xs, bottom = Spacing.s),
        )

        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            // 页内四标签切换走轻量横滑 + 淡入淡出；列表状态由调用方持有，切走不丢滚动位置。
            AnimatedContent(
                targetState = tab,
                transitionSpec = { NavigationMotion.section(forward = targetState > initialState) },
                contentKey = { it },
                label = "home-tab",
            ) { target ->
            when (target) {
                1 -> BoardsList(
                    listState = boardsListState,
                    groups = boardsGroups,
                    source = boardSource.ifBlank { boardsGroups.firstOrNull()?.source.orEmpty() },
                    onSelectSource = onBoardSourceChange,
                    onOpen = onOpenOnlineBoard,
                )

                2 -> {
                    val state = songlistState
                    if (state != null) {
                        SonglistPane(
                            state = state,
                            gridState = sheetGridState,
                            modifier = Modifier.fillMaxSize(),
                            sources = sheetSources,
                            sourceNames = sheetSourceNames,
                            onOpen = onOpenOnlineSheet,
                            recent = sheetRecent,
                            savedSheets = sheetSaved,
                            onOpenSaved = onOpenOnlineSheet,
                            searchHistory = sheetSearchHistory,
                            onSearchSubmitted = onSheetSearchSubmitted,
                            onClearSearchHistory = onClearSheetSearchHistory,
                            onImportSheet = { source, id ->
                                onOpenOnlineSheet(OnlineSonglists.Sheet(source = source, id = id, name = ""))
                            },
                            collapseChrome = true,
                        )
                    }
                }

                3 -> MyListDetailPane(
                    songs = recent,
                    loading = false,
                    favoriteKeys = emptySet(),
                    onPlay = { index -> onPlaySongs(recent, index, recentLabel) },
                    onFavorite = {},
                    emptyTitleRes = R.string.nav2_recent_empty,
                    showFavorite = false,
                    currentKey = currentKey,
                    isPlaying = isPlaying,
                )

                else -> RecommendTab(
                    library = library,
                    onlineDiscovery = onlineDiscovery,
                    listState = listState,
                    recentAdded = recentAdded,
                    recentAddedTop = recentAddedTop,
                    recentAddedLabel = recentAddedLabel,
                    bottomSpacing = bottomSpacing,
                    onContinuePlay = onContinuePlay,
                    onOpenOnlineBoards = onOpenOnlineBoards,
                    onOpenOnlineSheets = onOpenOnlineSheets,
                    onOpenRecentAdded = onOpenRecentAdded,
                    onOpenAliyun = onOpenAliyun,
                    onOpenOnlineSheet = onOpenOnlineSheet,
                    onOpenOnlineBoard = onOpenOnlineBoard,
                    onRetryOnlineSheets = onRetryOnlineSheets,
                    onRetryOnlineBoard = onRetryOnlineBoard,
                    onPlaySongs = onPlaySongs,
                    onSongLongPress = onSongLongPress,
                    onRequestScan = onRequestScan,
                    onOpenScanScope = onOpenScanScope,
                )
            }
            }
        }
    }
}

/** 「推荐」标签：轮播 Banner、四宫格入口、空库引导、在线发现与最近添加。 */
@Composable
private fun RecommendTab(
    library: LibraryUiState,
    onlineDiscovery: HomeOnlineUiState,
    listState: LazyListState,
    recentAdded: List<Song>,
    recentAddedTop: List<Song>,
    recentAddedLabel: String,
    bottomSpacing: androidx.compose.ui.unit.Dp,
    onContinuePlay: () -> Unit,
    onOpenOnlineBoards: () -> Unit,
    onOpenOnlineSheets: () -> Unit,
    onOpenRecentAdded: () -> Unit,
    onOpenAliyun: () -> Unit,
    onOpenOnlineSheet: (OnlineSonglists.Sheet) -> Unit,
    onOpenOnlineBoard: (OnlineBoards.Board) -> Unit,
    onRetryOnlineSheets: () -> Unit,
    onRetryOnlineBoard: (OnlineBoards.Board) -> Unit,
    onPlaySongs: (List<Song>, Int, String) -> Unit,
    onSongLongPress: (Song) -> Unit,
    onRequestScan: () -> Unit,
    onOpenScanScope: () -> Unit,
) {
    val density = adaptiveDensity()
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "home_content") {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = density.contentMaxWidth),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(Spacing.l),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val hp = Modifier.padding(horizontal = density.horizontalPadding)
                    Spacer(Modifier.height(Spacing.xs))

                    HomeV2Banner(onClick = onContinuePlay, modifier = hp)

                    HomeV2QuickGrid(
                        onBoards = onOpenOnlineBoards,
                        onSheets = onOpenOnlineSheets,
                        onRecentAdded = onOpenRecentAdded,
                        onAliyun = onOpenAliyun,
                        modifier = hp,
                    )

                    // 本地数据尚未给出结论前不显示空库引导（首帧不能误报「还没有本地音乐」）
                    if (library.songs.isEmpty() && (library.libraryLoaded || library.scanning)) {
                        HomeEmptyState(
                            scanning = library.scanning,
                            statusText = library.statusText,
                            onRequestScan = onRequestScan,
                            onOpenScanScope = onOpenScanScope,
                            modifier = hp,
                        )
                    }

                    HomeOnlineDiscovery(
                        discovery = onlineDiscovery,
                        onSheets = onOpenOnlineSheets,
                        onBoards = onOpenOnlineBoards,
                        onOpenSheet = onOpenOnlineSheet,
                        onOpenBoard = onOpenOnlineBoard,
                        onRetrySheets = onRetryOnlineSheets,
                        onRetryBoard = onRetryOnlineBoard,
                        modifier = hp,
                    )

                    if (recentAdded.isNotEmpty()) {
                        HomeRecentAdded(
                            visibleSongs = recentAddedTop,
                            allSongs = recentAdded,
                            onPlay = { songs, index -> onPlaySongs(songs, index, recentAddedLabel) },
                            onLongPress = onSongLongPress,
                            onShowAll = onOpenRecentAdded,
                            modifier = hp,
                        )
                    }

                    Spacer(Modifier.height(bottomSpacing))
                }
            }
        }
    }
}

/** 空曲库 / 扫描中引导：复用现有扫描动作与权限流程，不在首帧自动扫描。 */
@Composable
private fun HomeEmptyState(
    scanning: Boolean,
    statusText: String,
    onRequestScan: () -> Unit,
    onOpenScanScope: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = scheme.surfaceContainerLow,
        shape = RoundedCornerShape(Radius.l),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(Spacing.xxl),
        ) {
            Text(
                text = if (scanning) {
                    statusText.ifBlank { stringResource(R.string.home_scanning) }
                } else {
                    stringResource(R.string.home_empty_title)
                },
                style = AppTypography.titleMedium,
                color = scheme.onSurface,
                textAlign = TextAlign.Center,
            )
            if (scanning) {
                Spacer(Modifier.height(Spacing.m))
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Radius.pill)),
                    color = scheme.primary,
                    trackColor = scheme.surfaceContainerHigh,
                )
            } else {
                Spacer(Modifier.height(Spacing.s))
                Text(
                    text = stringResource(R.string.home_empty_body),
                    style = AppTypography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(Spacing.l))
                Button(onClick = onRequestScan) {
                    Text(stringResource(R.string.home_empty_scan))
                }
                TextButton(onClick = onOpenScanScope) {
                    Text(stringResource(R.string.home_empty_scan_scope))
                }
            }
        }
    }
}
