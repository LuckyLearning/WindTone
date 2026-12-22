package com.luckylearning.windtone.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.online.OnlineBoards
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.diag.HomeLoadTrace
import com.luckylearning.windtone.state.LibraryUiState
import com.luckylearning.windtone.state.PlaybackProgress
import com.luckylearning.windtone.state.PlaylistInfo
import com.luckylearning.windtone.state.PlayerUiState
import com.luckylearning.windtone.ui.HomeOnlineUiState
import com.luckylearning.windtone.ui.theme.AppTypography
import com.luckylearning.windtone.ui.theme.Radius
import com.luckylearning.windtone.ui.theme.Spacing
import com.luckylearning.windtone.ui.theme.adaptiveDensity
import kotlinx.coroutines.flow.StateFlow

/**
 * 首页 V2：个人听歌控制台（先继续听，再访问自己的音乐，最后发现新的音乐）。
 *
 * 严格约束：
 * - 单一纵向 [LazyColumn]，无嵌套纵向滚动；由调用方持有 [LazyListState] 以在页面切换后保留滚动位置；
 * - 本组件**不订阅**高频 [PlaybackProgress]，只在 [HomeResumeCard] 的叶子组件内订阅；
 * - 不访问 DAO / 文件 / 网络，也不创建 ViewModel：状态来自 [LibraryUiState]、[PlayerUiState]
 *   与在线域传入的 [HomeOnlineUiState] 投影；
 * - 手机与车机共用同一实现，仅通过 [adaptiveDensity] 调整尺寸与热区；平板内容宽度受 `contentMaxWidth` 约束。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeScreen(
    library: LibraryUiState,
    player: PlayerUiState,
    progressFlow: StateFlow<PlaybackProgress>,
    listState: LazyListState = rememberLazyListState(),
    onOpenDrawer: () -> Unit,
    onSearch: () -> Unit,
    onOpenLocal: () -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenRecent: () -> Unit,
    onOpenMyLists: () -> Unit,
    onOpenRecentAdded: () -> Unit,
    onOpenAllPlaylists: () -> Unit,
    onOpenOnlineSearch: () -> Unit,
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
    onOpenPlayer: () -> Unit,
    onTogglePlay: () -> Unit,
    onRequestScan: () -> Unit,
    onOpenScanScope: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = adaptiveDensity()
    val recent = library.extraRecent
    val recentAdded = library.extraRecentlyAdded
    val recentTop = remember(recent) { recent.take(5) }
    val recentAddedTop = remember(recentAdded) { recentAdded.take(5) }
    val recentLabel = stringResource(R.string.home_section_recent)
    val recentAddedLabel = stringResource(R.string.home_section_recent_added)
    // 置顶优先；其余沿用曲库域既有排序（最近更新 / 加入顺序）
    val myPlaylists = remember(library.playlists) {
        library.playlists.sortedByDescending { it.pinnedAt }.take(4)
    }
    val bottomSpacing = density.nowPlayingBar + Spacing.l

    LaunchedEffect(Unit) { HomeLoadTrace.once("home:first-compose") }
    val hasEffectiveContent = player.current != null ||
        library.libraryLoaded ||
        recent.isNotEmpty() ||
        recentAdded.isNotEmpty() ||
        myPlaylists.isNotEmpty() ||
        onlineDiscovery.sheets.isNotEmpty() ||
        onlineDiscovery.boards.isNotEmpty()
    LaunchedEffect(hasEffectiveContent) {
        if (hasEffectiveContent) {
            HomeLoadTrace.once(
                "home:first-content-shown",
                "songs=${library.songs.size} recent=${recent.size} added=${recentAdded.size} " +
                    "sheets=${onlineDiscovery.sheets.size} boards=${onlineDiscovery.boards.size}",
            )
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
    ) {
        stickyHeader(key = "home_top_bar") {
            HomeTopBar(onOpenDrawer = onOpenDrawer, onSearch = onSearch)
        }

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
                    HomeSearchEntry(
                        onClick = onSearch,
                        modifier = Modifier.padding(horizontal = density.horizontalPadding, vertical = Spacing.s),
                    )

                    // 只在播放域存在有效当前曲目时显示；无队列不显示假「上次播放」
                    player.current?.let { song ->
                        HomeResumeCard(
                            song = song,
                            isPlaying = player.isPlaying,
                            progressFlow = progressFlow,
                            onOpenPlayer = onOpenPlayer,
                            onTogglePlay = onTogglePlay,
                            modifier = Modifier.padding(horizontal = density.horizontalPadding),
                        )
                    }

                    HomeQuickActions(
                        onLocal = onOpenLocal,
                        onFavorites = onOpenFavorites,
                        onRecent = onOpenRecent,
                        onMyLists = onOpenMyLists,
                        modifier = Modifier.padding(horizontal = density.horizontalPadding),
                    )

                    // 本地数据尚未给出结论前不显示空库引导（首帧不能误报「还没有本地音乐」）；
                    // 扫描中或装载完成且确实为空时才展示。
                    if (library.songs.isEmpty() && (library.libraryLoaded || library.scanning)) {
                        HomeEmptyState(
                            scanning = library.scanning,
                            statusText = library.statusText,
                            onRequestScan = onRequestScan,
                            onOpenScanScope = onOpenScanScope,
                            modifier = Modifier.padding(horizontal = density.horizontalPadding),
                        )
                    }

                    if (recent.isNotEmpty()) {
                        HomeRecentTracks(
                            visibleSongs = recentTop,
                            allSongs = recent,
                            onPlay = { songs, index -> onPlaySongs(songs, index, recentLabel) },
                            onLongPress = onSongLongPress,
                            onShowAll = onOpenRecent,
                        )
                    }

                    if (recentAdded.isNotEmpty()) {
                        HomeRecentAdded(
                            visibleSongs = recentAddedTop,
                            allSongs = recentAdded,
                            onPlay = { songs, index -> onPlaySongs(songs, index, recentAddedLabel) },
                            onLongPress = onSongLongPress,
                            onShowAll = onOpenRecentAdded,
                        )
                    }

                    if (myPlaylists.isNotEmpty()) {
                        HomeMyPlaylists(
                            playlists = myPlaylists,
                            onOpenPlaylist = onOpenPlaylist,
                            onShowAll = onOpenAllPlaylists,
                        )
                    }

                    HomeOnlineDiscovery(
                        discovery = onlineDiscovery,
                        onSearch = onOpenOnlineSearch,
                        onSheets = onOpenOnlineSheets,
                        onBoards = onOpenOnlineBoards,
                        onOpenSheet = onOpenOnlineSheet,
                        onOpenBoard = onOpenOnlineBoard,
                        onRetrySheets = onRetryOnlineSheets,
                        onRetryBoard = onRetryOnlineBoard,
                    )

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
