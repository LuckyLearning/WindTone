package com.luckylearning.windtone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.state.LibraryView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luckylearning.windtone.ui.pressScale
import com.luckylearning.windtone.data.LibrarySearch
import com.luckylearning.windtone.data.ScanScope
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.online.OnlineKeys
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.data.online.OnlineTrackStore
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.discForGrouping
import com.luckylearning.windtone.data.shouldShowDiscHeaders
import com.luckylearning.windtone.state.GroupInfo
import com.luckylearning.windtone.state.LibraryUiState
import com.luckylearning.windtone.state.PlayerUiState
import com.luckylearning.windtone.state.PlaylistInfo
import com.luckylearning.windtone.state.VirtualPlaylist
import com.luckylearning.windtone.state.virtualPlaylistInfo
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import com.luckylearning.windtone.R

/**
 * 曲库与歌单的**列表区**（原来长在 `MainScreen.kt` 里）。
 *
 * 拆出来的原因：这些 composable 一共 800 多行，却和「主界面的状态编排、权限申请、
 * 各种弹窗」毫无关系——它们只吃 `LibraryUiState` / `PlayerUiState` 和几个回调。
 * 放在一起会让 MainScreen 涨到 1600 行，加一个多选态都要在几百行里翻找。
 *
 * 迁移原则：**只搬 composable，不搬逻辑**。状态仍由四个 ViewModel 提供，
 * 这里全是无状态的展示组件 + 回调。
 */

// ================================================================ 歌曲列表（含字母索引）

/**
 * 曲库分页渲染的每页条数（P2-1）。
 *
 * 大库里一次把上万首塞进 LazyColumn 并不会全部组合，但列表项数量会影响
 * 滚动测量与「回到当前播放 / 字母索引」的定位成本。首屏只铺 200 首，
 * 滚到底再追加一页；跳远时先把窗口撑到目标下标。
 */
private const val SONG_PAGE_SIZE = 200

@Composable
internal fun SongsList(
    playerVm: PlayerViewModel,
    library: LibraryUiState,
    player: PlayerUiState,
    granted: Boolean,
    onSongLongPress: (Song) -> Unit,
    onEnterSelection: (Song) -> Unit,
    onToggleSelect: (Song) -> Unit,
    onImportFolder: () -> Unit,
    onFullScan: () -> Unit,
    onOpenScanScope: () -> Unit,
    /**
     * 车载模式：行高与字号放大（封面 64dp / 标题 22sp），并**关闭长按多选**。
     *
     * 车机触摸板误触率高，「长按进多选」在车上会变成随机触发；批量操作留给手机。
     * 单曲的「更多」仍然在行尾 ⋮ 上。
     */
    carMode: Boolean = false,
    /** 空结果态的一键清除：清空搜索词（与顶栏搜索 chip 同一入口） */
    onClearQuery: () -> Unit = {},
    /** 空结果态的一键清除：清掉格式筛选（仅无损 / 扩展名） */
    onClearFormatFilter: () -> Unit = {},
    /** 搜索时「去在线搜索」：带当前关键词跳到在线聚合搜索（v1.3.80） */
    onSearchOnline: (String) -> Unit = {},
) {
    // 队列来源：整表播放时记「本地音乐」，队列弹层据此显示「来自 · 本地音乐」
    val localOrigin = stringResource(R.string.lib_title_local_music)
    val listState = rememberSmoothLazyListState()
    val scope = rememberCoroutineScope()

    // P2-1：分页窗口。列表内容 / 视图变化时重置到第一页。
    var renderedCount by rememberSaveable(library.view, library.visible.size) {
        mutableIntStateOf(minOf(SONG_PAGE_SIZE, library.visible.size))
    }
    val renderedSongs = remember(library.visible, renderedCount) {
        library.visible.take(renderedCount)
    }

    if (library.visible.isEmpty()) {
        val emptyLibrary = library.songs.isEmpty()
        if (emptyLibrary) {
            LibraryEmptyHint(
                scanScope = library.scanScope,
                granted = granted,
                onImportFolder = onImportFolder,
                onFullScan = onFullScan,
                onOpenScanScope = onOpenScanScope,
                modifier = Modifier.fillMaxSize(),
                carMode = carMode,
            )
        } else if (library.query.isBlank() && library.formatFilter.isActive) {
            // 空态给一键出口：此前只有一句「去上方点清除」，用户还得自己找图标
            EmptyHint(
                title = stringResource(R.string.lib_lists_empty_format_title),
                subtitle = stringResource(R.string.lib_lists_empty_format_body),
                actionLabel = stringResource(R.string.lib_lists_action_clear_format),
                onAction = onClearFormatFilter,
                modifier = Modifier.fillMaxSize(),
                carMode = carMode,
            )
        } else {
            val hasQuery = library.query.isNotBlank()
            if (hasQuery) {
                // 本地搜不到：主按钮直接去在线搜同一个词，次按钮清除搜索
                EmptyHint(
                    title = stringResource(R.string.lib_lists_empty_search_title),
                    subtitle = stringResource(R.string.lib_lists_empty_search_body),
                    actionLabel = stringResource(R.string.lib_lists_action_search_online),
                    onAction = { onSearchOnline(library.query) },
                    secondaryActionLabel = stringResource(R.string.lib_lists_action_clear_search),
                    onSecondaryAction = onClearQuery,
                    modifier = Modifier.fillMaxSize(),
                    carMode = carMode,
                )
            } else {
                EmptyHint(
                    title = stringResource(R.string.lib_lists_empty_search_title),
                    subtitle = stringResource(R.string.lib_lists_empty_search_body),
                    modifier = Modifier.fillMaxSize(),
                    carMode = carMode,
                )
            }
        }
        return
    }

    // 窗口末尾还差十几行就先铺下一页。等 footer 进视口再加，甩动会在分页边界顿一下，
    // footer 出现又消失还会把最后一行顶走。
    LaunchedEffect(listState, library.visible.size) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { last ->
                val total = library.visible.size
                if (renderedCount < total && last >= renderedCount - 16) {
                    renderedCount = minOf(renderedCount + SONG_PAGE_SIZE, total)
                }
            }
    }

    // 当前播放曲目在列表中的位置（缓存计算结果，避免每次重组都扫一遍列表）
    val currentIndex = remember(library.visible, player.current?.stableKey) {
        val key = player.current?.stableKey ?: return@remember -1
        library.visible.indexOfFirst { it.stableKey == key }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp),
        ) {
            itemsIndexed(
                items = renderedSongs,
                key = { _, item -> item.stableKey },
                contentType = { _, _ -> "song" },
            ) { index, song ->
                val selected = library.selecting && song.stableKey in library.selection
                SongRow(
                    song = song,
                    isCurrent = player.current?.stableKey == song.stableKey,
                    isPlaying = player.isPlaying,
                    large = carMode,
                    // 多选态下点行 = 勾选，不再触发播放（误播一整张列表很恼人）
                    onClick = {
                        if (library.selecting) onToggleSelect(song)
                        else {
                            playerVm.setQueueOrigin(localOrigin)
                            playerVm.playQueue(library.visible, index)
                        }
                    },
                    // 长按 = **进入多选并选中这一首**（列表类界面的通用手势），
                    // 单曲的"更多"动作仍然在右侧的 ⋯ 里，两条路各司其职。
                    // 注意：多选态的入口只有这一处（外加全选/反选），
                    // 改动前务必确认 `LibraryViewModel.enterSelection` 仍有调用者——
                    // 它一旦没人调，`selecting` 永远是 false，整个批量操作就此"隐身"。
                    // UI v2 阶段八：长按多选全端开放。车机此前因「车机手势不可靠」整块禁用，
                    // 但车机行高 ≥62dp、⋮ 56dp，长按本来就有足够大的目标；禁用反而让
                    // 批量操作在车机完全不可达。手势语义表见 PlayerLayoutSpec.PlayerGestureSemantics。
                    onLongClick = {
                        if (library.selecting) onToggleSelect(song) else onEnterSelection(song)
                    },
                    onMore = if (library.selecting) null else ({ onSongLongPress(song) }),
                    selected = if (library.selecting) selected else null,
                )
            }

            // P2-1：滚到分页窗口末尾时自动追加一页（footer 被组合即触发）
            if (renderedCount < library.visible.size) {
                item(key = "__song_load_more__") {
                    LaunchedEffect(renderedCount, library.visible.size) {
                        renderedCount = minOf(renderedCount + SONG_PAGE_SIZE, library.visible.size)
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            stringResource(R.string.lib_lists_loading_more),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 搜索词非空时，结果末尾给「去在线搜同一个词」的第二条路
            if (library.query.isNotBlank()) {
                item(key = "__online_search_footer__", contentType = "online-search-footer") {
                    val q = library.query
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSearchOnline(q) }
                            .padding(vertical = if (carMode) 18.dp else 12.dp),
                    ) {
                        Icon(
                            imageVector = AppIcons.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(if (carMode) 22.dp else 18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.lib_lists_search_online_footer, q),
                            style = if (carMode) MaterialTheme.typography.titleMedium
                            else MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // 字母索引导航条（车载模式不画：9sp 的小字在车上点不中，靠 Tab 与搜索更快）
        val letters = library.letterIndex.keys.toList()
        if (!carMode && letters.size > 4) {
            Column(
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 2.dp),
            ) {
                letters.forEach { letter ->
                    Text(
                        text = letter.toString(),
                        fontSize = 9.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                library.letterIndex[letter]?.let { idx ->
                                    // 目标可能在尚未渲染的后续页：先把窗口撑到它之后
                                    renderedCount = maxOf(
                                        renderedCount,
                                        (idx + SONG_PAGE_SIZE).coerceAtMost(library.visible.size),
                                    )
                                    scope.launch {
                                        yield()
                                        listState.scrollToItem(idx.coerceIn(0, library.visible.size - 1))
                                    }
                                }
                            }
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }
        }

        // 正在播放的歌曲滚出屏幕后，一键跳回（多选态下让位给底部操作栏）
        if (currentIndex > 0 && !library.selecting) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 16.dp)
                    .clip(CircleShape)
                    .clickable {
                        scope.launch {
                            if (currentIndex >= renderedCount) {
                                renderedCount = minOf(
                                    currentIndex + SONG_PAGE_SIZE,
                                    library.visible.size,
                                )
                                yield()
                            }
                            listState.animateScrollToItem(currentIndex.firstVisibleSafe())
                        }
                    },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(R.string.lib_lists_jump_current),
                        color = MaterialTheme.colorScheme.onPrimary,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

/** 让「回到当前播放」上移一点，避免贴在最顶部 */
internal fun Int.firstVisibleSafe(): Int = (this - 3).coerceAtLeast(0)

// ================================================================ 分组列表（专辑/歌手/文件夹）

@Composable
internal fun GroupListView(
    library: LibraryUiState,
    onOpen: (GroupInfo) -> Unit,
    canRemove: Boolean = false,
    onRemove: (GroupInfo) -> Unit = {},
    /** 车载模式：分组行同样放大（封面 64dp、标题 22sp、触控目标 56dp） */
    carMode: Boolean = false,
    granted: Boolean = true,
    onImportFolder: () -> Unit = {},
    onFullScan: () -> Unit = {},
    onOpenScanScope: () -> Unit = {},
    /** 空结果态的一键清除（搜索词 / 格式筛选），与歌曲列表同一套口径 */
    onClearQuery: () -> Unit = {},
    onClearFormatFilter: () -> Unit = {},
    /** 搜索无结果时的「去在线搜索」 */
    onSearchOnline: (String) -> Unit = {},
) {
    if (library.groups.isEmpty()) {
        if (library.songs.isEmpty()) {
            LibraryEmptyHint(
                scanScope = library.scanScope,
                granted = granted,
                onImportFolder = onImportFolder,
                onFullScan = onFullScan,
                onOpenScanScope = onOpenScanScope,
                modifier = Modifier.fillMaxSize(),
                carMode = carMode,
            )
        } else if (library.formatFilter.isActive && library.query.isBlank()) {
            EmptyHint(
                stringResource(R.string.lib_lists_empty_format_title),
                stringResource(R.string.lib_lists_empty_format_body),
                actionLabel = stringResource(R.string.lib_lists_action_clear_format),
                onAction = onClearFormatFilter,
                modifier = Modifier.fillMaxSize(),
                carMode = carMode,
            )
        } else if (library.query.isNotBlank()) {
            // 分组是由筛选后的曲目聚合出来的：搜索无命中时此前显示「暂无分组」，
            // 用户会以为分组功能坏了 —— 这里与歌曲列表统一成「搜索无结果 + 清除搜索」
            EmptyHint(
                stringResource(R.string.lib_lists_empty_search_title),
                stringResource(R.string.lib_lists_empty_search_body),
                actionLabel = stringResource(R.string.lib_lists_action_search_online),
                onAction = { onSearchOnline(library.query) },
                secondaryActionLabel = stringResource(R.string.lib_lists_action_clear_search),
                onSecondaryAction = onClearQuery,
                modifier = Modifier.fillMaxSize(),
                carMode = carMode,
            )
        } else {
            EmptyHint(
                stringResource(R.string.lib_lists_group_empty_title),
                stringResource(R.string.lib_lists_group_empty_body),
                modifier = Modifier.fillMaxSize(),
                carMode = carMode,
            )
        }
        return
    }
    val albumView = library.view == LibraryView.ALBUM && !carMode
    if (albumView) {
        val context = LocalContext.current
        val prefs = remember { Prefs(context) }
        var albumGrid by remember { mutableStateOf(prefs.libraryAlbumGrid) }
        GroupAlbumArea(
            library = library,
            canRemove = canRemove,
            onOpen = onOpen,
            onRemove = onRemove,
            grid = albumGrid,
            onToggleGrid = {
                albumGrid = !albumGrid
                prefs.libraryAlbumGrid = albumGrid
            },
        )
        return
    }
    GroupRowsColumn(
        library = library,
        canRemove = canRemove,
        onOpen = onOpen,
        onRemove = onRemove,
        carMode = carMode,
        modifier = Modifier.fillMaxSize(),
    )
}

/** 分组行列表（专辑 / 歌手 / 文件夹等共用；两种专辑版式都复用这一份行） */
@Composable
private fun GroupRowsColumn(
    library: LibraryUiState,
    canRemove: Boolean,
    onOpen: (GroupInfo) -> Unit,
    onRemove: (GroupInfo) -> Unit,
    carMode: Boolean,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        state = rememberSmoothLazyListState(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp),
        modifier = modifier,
    ) {
        items(library.groups, key = { it.key }, contentType = { "group" }) { group ->
            var showMenu by remember { mutableStateOf(false) }
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .pressScale()
                    .clickable { onOpen(group) },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(if (carMode) 14.dp else 10.dp),
                ) {
                    CoverArt(
                        song = group.sample,
                        size = if (carMode) 64.dp else 52.dp,
                        cornerRadius = if (carMode) 14.dp else 12.dp,
                    )
                    Spacer(Modifier.width(if (carMode) 18.dp else 12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            group.title,
                            style = if (carMode) MaterialTheme.typography.titleLarge
                            else MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            group.subtitle.ifBlank { pluralStringResource(R.plurals.lib_song_count, group.count, group.count) },
                            style = if (carMode) MaterialTheme.typography.bodyLarge
                            else MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    CountPill("${group.count}")
                    if (canRemove) {
                        Box {
                            IconButton(onClick = { showMenu = true }) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = stringResource(R.string.cd_more_actions),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            AppMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.lib_lists_remove_folder)) },
                                    onClick = {
                                        showMenu = false
                                        onRemove(group)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 专辑视图的列表 / 封面网格双版式（v1.3.80）。网格用两列封面墙，适合大曲库一眼扫封面；
 * 默认仍是列表，切换后写进偏好。
 */
@Composable
private fun GroupAlbumArea(
    library: LibraryUiState,
    canRemove: Boolean,
    onOpen: (GroupInfo) -> Unit,
    onRemove: (GroupInfo) -> Unit,
    grid: Boolean,
    onToggleGrid: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 2.dp),
        ) {
            Text(
                pluralStringResource(R.plurals.lib_stat_total, library.groups.size, library.groups.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onToggleGrid) {
                Text(stringResource(if (grid) R.string.lib_album_list_toggle else R.string.lib_album_grid_toggle))
            }
        }
        if (grid) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                gridItems(library.groups, key = { it.key }) { group ->
                    AlbumGridCard(group = group, onClick = { onOpen(group) })
                }
            }
        } else {
            GroupRowsColumn(
                library = library,
                canRemove = canRemove,
                onOpen = onOpen,
                onRemove = onRemove,
                carMode = false,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** 专辑封面网格卡片：1:1 封面 + 标题 + 曲数 */
@Composable
private fun AlbumGridCard(group: GroupInfo, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .pressScale()
            .padding(2.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f)) {
            CoverArt(song = group.sample, size = maxWidth, cornerRadius = 14.dp)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            group.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            group.subtitle.ifBlank { pluralStringResource(R.plurals.lib_song_count, group.count, group.count) },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ================================================================ 分组详情

@Composable
internal fun GroupDetail(
    playerVm: PlayerViewModel,
    library: LibraryUiState,
    player: PlayerUiState,
    onBack: () -> Unit,
    onSongLongPress: (Song) -> Unit,
    /** 车载模式：详情里的歌曲行同样放大（与一级列表一致） */
    carMode: Boolean = false,
) {
    // 队列来源 = 这一组叫什么（专辑名 / 歌手名 / 文件夹名），直接取自分组标题
    val groupOrigin = library.selectedGroup?.title.orEmpty()
    Column(Modifier.fillMaxSize()) {
        DetailHeader(
            title = library.selectedGroup?.title.orEmpty(),
            subtitle = pluralStringResource(R.plurals.lib_song_count, library.detailSongs.size, library.detailSongs.size),
            onBack = onBack,
            onPlayAll = {
                playerVm.setQueueOrigin(groupOrigin)
                playerVm.playQueue(library.detailSongs, 0)
            },
        )
        val detail = library.detailSongs
        // 两处聚合都不该每次重组重算：`shouldShowDiscHeaders` 内部是 O(n) 的
        // mapNotNull + toSet，`groupBy + toSortedMap` 也是 O(n) —— 而这个组件
        // 会因为切歌 / 播放暂停 / 歌词加载反复重组。
        val showDiscs = remember(detail) { shouldShowDiscHeaders(detail) }
        // 多碟时「碟内下标 → 完整列表下标」的映射：旧的 `indexOfFirst` 写在
        // item 的 content lambda 里，滚动时每个进入视口的行都要做一次 O(n) 扫描
        // （3000 首的分组一屏滚下来就是几万次 String.equals）。
        val indexInDetail = remember(detail) {
            detail.withIndex().associate { it.value.stableKey to it.index }
        }
        // 只在真的要多碟分区时才建这个 Map（单碟分组占绝大多数）
        val groupsByDisc = remember(detail, showDiscs) {
            if (!showDiscs) emptyMap() else detail.groupBy { it.discForGrouping() }.toSortedMap()
        }
        LazyColumn(
            state = rememberSmoothLazyListState(),
            contentPadding = PaddingValues(top = 2.dp, bottom = 16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (!showDiscs) {
                itemsIndexed(
                    detail,
                    key = { _, s -> s.stableKey },
                    contentType = { _, _ -> "song" },
                ) { index, song ->
                    SongRow(
                        song = song,
                        isCurrent = player.current?.stableKey == song.stableKey,
                        isPlaying = player.isPlaying,
                        large = carMode,
                        onClick = {
                            playerVm.setQueueOrigin(groupOrigin)
                            playerVm.playQueue(detail, index)
                        },
                        onLongClick = { onSongLongPress(song) },
                        onMore = { onSongLongPress(song) },
                    )
                }
            } else {
                // 多碟：按碟分区；播放索引仍对完整 detail 列表
                val byDisc = groupsByDisc
                byDisc.forEach { (disc, songs) ->
                    item(key = "disc-$disc", contentType = "disc-header") {
                        DiscSectionHeader(disc = disc, carMode = carMode)
                    }
                    itemsIndexed(
                        songs,
                        key = { _, s -> s.stableKey },
                        contentType = { _, _ -> "song" },
                    ) { _, song ->
                        val index = indexInDetail[song.stableKey] ?: 0
                        SongRow(
                            song = song,
                            isCurrent = player.current?.stableKey == song.stableKey,
                            isPlaying = player.isPlaying,
                            large = carMode,
                            onClick = {
                                playerVm.setQueueOrigin(groupOrigin)
                                playerVm.playQueue(detail, index)
                            },
                            onLongClick = { onSongLongPress(song) },
                            onMore = { onSongLongPress(song) },
                        )
                    }
                }
            }
        }
    }
}



@Composable
private fun DiscSectionHeader(disc: Int, carMode: Boolean) {
    val padV = if (carMode) 10.dp else 6.dp
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = stringResource(R.string.lib_disc_n, disc),
            style = if (carMode) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = padV),
        )
    }
}


/** 歌单内排序视图：只有「手动顺序」允许拖动，另外两种是只读投影（不改库）。 */
internal enum class PlaylistSort { MANUAL, ADDED, ARTIST }

/** 歌单内搜索的显示阈值：低于这个数量时肉眼扫比调键盘快。 */
private const val PLAYLIST_SEARCH_THRESHOLD = 30

/**
 * 歌单详情列表的纯投影：搜索（与曲库主列表同一套 [LibrarySearch] 三路口径）→ 排序。
 * 抽成 internal 纯函数，便于单测直接验证拼音 / 排序组合，而不必起 Compose 组合树。
 */
internal fun playlistVisibleSongs(
    songs: List<Song>,
    query: String,
    sort: PlaylistSort,
    addedAt: Map<Long, Long>,
): List<Song> {
    val q = query.trim()
    val filtered = if (q.isEmpty()) songs else LibrarySearch.search(songs, q)
    return when (sort) {
        PlaylistSort.MANUAL -> filtered
        // 新加入的排前面；极端情况下没有 addedAt（理论上不该有）按 0 落底
        PlaylistSort.ADDED -> filtered.sortedByDescending { s ->
            addedAt[s.dbId] ?: 0L
        }
        PlaylistSort.ARTIST -> filtered.sortedWith(
            compareBy<Song> { it.artist.orEmpty().lowercase() }.thenBy { it.title.lowercase() }
        )
    }
}

@Composable
private fun sortLabel(mode: PlaylistSort): String = when (mode) {
    PlaylistSort.MANUAL -> stringResource(R.string.pl_sort_manual)
    PlaylistSort.ADDED -> stringResource(R.string.pl_sort_added_desc)
    PlaylistSort.ARTIST -> stringResource(R.string.pl_sort_artist)
}

@Composable
internal fun PlaylistDetail(
    lib: LibraryViewModel,
    playerVm: PlayerViewModel,
    library: LibraryUiState,
    player: PlayerUiState,
    onBack: () -> Unit,
    /** 行车防误触（v1.3.83）：车机形态下隐藏行尾移除，批量移除折进「更多操作」 */
    carMode: Boolean = false,
) {
    val info = library.selectedPlaylist ?: return
    // 队列来源 = 歌单名（含「我的收藏 / 边播边存」这类虚拟列表）
    val playlistOrigin = info.name
    val songs = library.playlistSongs

    var menuOpen by remember { mutableStateOf(false) }
    var renameDialog by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf(info.name) }
    // 以下状态按歌单重置：换一个歌单不该继承上一个的搜索词 / 排序 / 勾选
    var query by rememberSaveable(info.id) { mutableStateOf("") }
    var sort by remember(info.id) { mutableStateOf(PlaylistSort.MANUAL) }
    var sortMenu by remember { mutableStateOf(false) }
    var selecting by remember(info.id) { mutableStateOf(false) }
    var removeMoreOpen by remember(info.id) { mutableStateOf(false) }
    val selectedKeys = remember(info.id) { mutableStateListOf<String>() }
    var moveDialog by remember { mutableStateOf(false) }
    // 删除列表仍要过一次确认：菜单里点错一下就把整份列表（含几百首关联）删掉，
    // 而本工程不提供撤销。
    var deleteConfirm by remember { mutableStateOf(false) }
    // 去重同样不可撤销（只摘歌单关联、不删文件），点菜单立即执行前先确认
    var dedupeConfirm by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val detailScope = rememberCoroutineScope()
    var metaDialog by remember { mutableStateOf(false) }
    var coverDialog by remember { mutableStateOf(false) }
    var copyDialog by remember { mutableStateOf(false) }
    var mergeDialog by remember { mutableStateOf(false) }
    var importDialog by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<String?>(null) }
    // 本地/转存列表的整单离线下载：把可识别的在线曲目从 OnlineTrackStore 恢复成 OnlineTrack 后复用在线下载面板
    var downloadSheet by remember { mutableStateOf<OnlineSonglists.Sheet?>(null) }
    var downloadTracks by remember { mutableStateOf<List<OnlineTrack>>(emptyList()) }
    var downloadPreparing by remember { mutableStateOf(false) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val json = pendingExport
        pendingExport = null
        if (uri != null && json != null) {
            detailScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray(Charsets.UTF_8))
                        } != null
                    }.getOrDefault(false)
                }
                postNotice(
                    context.getString(if (ok) R.string.pl_export_ready else R.string.pl_backup_failed),
                )
            }
        }
    }
    LaunchedEffect(pendingExport) {
        if (pendingExport != null) exportLauncher.launch("windtone-playlists.json")
    }

    val canEdit = !info.virtual
    // 长列表才给搜索框：三四十首以下，滚动比调键盘更快
    val searchable = songs.size > PLAYLIST_SEARCH_THRESHOLD

    // 过滤 + 排序都是**只读投影**：不改 `playlist_songs`，切回「手动顺序」还是用户拖出来的那一个。
    val visible = remember(songs, query, sort, library.playlistAddedAt) {
        playlistVisibleSongs(songs, query, sort, library.playlistAddedAt)
    }

    fun chosen(): List<Song> = songs.filter { it.stableKey in selectedKeys }
    fun stopSelecting() {
        selecting = false
        selectedKeys.clear()
    }

    fun openDownload(target: List<Song>) {
        if (downloadPreparing || target.isEmpty()) return
        val onlineSongs = target.filter { it.isOnline || OnlineKeys.parse(it.stableKey) != null }
        if (onlineSongs.isEmpty()) {
            postNotice(context.getString(R.string.pl_download_local_only))
            return
        }
        downloadPreparing = true
        detailScope.launch {
            val resolved = withContext(Dispatchers.IO) {
                val store = OnlineTrackStore(context.applicationContext)
                onlineSongs.mapNotNull { song ->
                    val parsed = OnlineKeys.parse(song.stableKey) ?: return@mapNotNull null
                    val cached = runCatching { store.get(song.stableKey) }.getOrNull()
                    if (cached != null && cached.raw.isNotBlank()) {
                        cached
                    } else {
                        // 旧数据可能只留下展示字段：仍按基础信息尝试取址，避免整单直接消失
                        OnlineTrack(
                            sourceId = parsed.sourceId,
                            songId = parsed.songId,
                            title = song.title,
                            artist = song.artist.orEmpty(),
                            album = song.album,
                            durationMs = song.durationMs,
                        )
                    }
                }
            }
            downloadPreparing = false
            if (resolved.isEmpty()) {
                postNotice(context.getString(R.string.pl_download_unavailable))
                return@launch
            }
            val skipped = onlineSongs.size - resolved.size
            if (skipped > 0) {
                postNotice(context.getString(R.string.pl_download_skipped, skipped))
            }
            val sheet = OnlineSonglists.Sheet(
                source = "local",
                id = "playlist-${info.id}",
                name = info.name,
                total = resolved.size,
            )
            downloadTracks = resolved
            downloadSheet = sheet
        }
    }

    // 拖动排序只在「手动顺序 + 无搜索 + 非多选」时成立：其它两种视图是排序后的投影，
    // 拖了也无法回写成用户顺序，索性不给拖。
    val draggable = canEdit && sort == PlaylistSort.MANUAL && query.isBlank() && !selecting

    val trailing: (@Composable () -> Unit)? = if (canEdit) {
        if (selecting) {
            { TextButton(onClick = { stopSelecting() }) { Text(stringResource(R.string.pl_select_exit)) } }
        } else {
            {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        IconButton(onClick = { sortMenu = true }) {
                            Icon(
                                AppIcons.Sort,
                                contentDescription = stringResource(R.string.pl_sort_label),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        AppMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            PlaylistSort.values().forEach { mode ->
                                DropdownMenuItem(
                                    text = { Text(sortLabel(mode)) },
                                    trailingIcon = if (sort == mode) {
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
                                        sort = mode
                                        sortMenu = false
                                        stopSelecting()
                                    },
                                )
                            }
                        }
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(
                                Icons.Filled.MoreVert,
                                contentDescription = stringResource(R.string.pl_cd_playlist_actions),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        PlaylistActionsMenu(
                            expanded = menuOpen,
                            onDismiss = { menuOpen = false },
                            onRename = { renameDialog = true },
                            onDelete = { deleteConfirm = true },
                            onDedupe = { dedupeConfirm = true },
                            onSelect = { selecting = true },
                            onPlayNextAll = { playerVm.playNextAll(songs) },
                            onEnqueueAll = { playerVm.enqueue(songs) },
                            onDownload = { openDownload(songs) },
                            onEditMeta = { metaDialog = true },
                            onPickCover = { coverDialog = true },
                            onCopy = { copyDialog = true },
                            onMerge = { mergeDialog = true },
                            onExport = {
                                lib.exportPlaylistsJson { json ->
                                    if (json != null) {
                                        pendingExport = json
                                    } else {
                                        postNotice(context.getString(R.string.pl_backup_failed))
                                    }
                                }
                            },
                            onImport = { importDialog = true },
                            onTogglePin = { lib.setPlaylistPinned(info.id, info.pinnedAt == 0L) },
                            pinned = info.pinnedAt > 0L,
                        )
                    }
                }
            }
        }
    } else {
        null
    }

    Column(Modifier.fillMaxSize()) {
        DetailHeader(
            title = info.name,
            subtitle = when {
                info.virtual -> pluralStringResource(
                    R.plurals.lib_song_count, songs.size, songs.size,
                )
                sort != PlaylistSort.MANUAL ->
                    stringResource(R.string.pl_detail_count_sort, songs.size, sortLabel(sort))
                else -> stringResource(R.string.pl_detail_reorder_hint, songs.size)
            },
            onBack = onBack,
            onPlayAll = {
                playerVm.setQueueOrigin(playlistOrigin)
                playerVm.playQueue(visible, 0)
            },
            playAllEnabled = visible.isNotEmpty(),
            trailing = trailing,
        )

        if (canEdit && (
                info.coverUri.isNotBlank() || info.description.isNotBlank() ||
                    info.tags.isNotEmpty() || info.folder.isNotBlank()
                )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
            ) {
                PlaylistCover(
                    coverUri = info.coverUri,
                    songs = info.coverSongs,
                    size = 64.dp,
                    cornerRadius = 14.dp,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    if (info.description.isNotBlank()) {
                        Text(
                            info.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (info.tags.isNotEmpty()) {
                        Text(
                            info.tags.joinToString(" · ") { "#$it" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (info.folder.isNotBlank()) {
                        Text(
                            stringResource(R.string.pl_group_folder, info.folder),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (info.lastSyncAt > 0L) {
                        Text(
                            stringResource(R.string.sub_last_sync, formatOnlineTime(info.lastSyncAt)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (searchable) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.pl_search_hint)) },
                singleLine = true,
                leadingIcon = {
                    Icon(
                        Icons.Filled.Search,
                        contentDescription = stringResource(R.string.cd_search),
                    )
                },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        IconButton(onClick = { query = "" }) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(R.string.cd_clear_search),
                            )
                        }
                    }
                } else {
                    null
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
            )
        }

        // 排序视图是只读投影：提示用户「拖不动」是预期行为，不是坏了
        if (canEdit && sort != PlaylistSort.MANUAL && query.isBlank()) {
            Text(
                stringResource(R.string.pl_manual_only_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 4.dp),
            )
        }

        // 多选操作条：勾中才可用，动作一次事务落到库里（见 PlaylistStore）
        if (selecting) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
            ) {
                Text(
                    stringResource(R.string.pl_selected_count, selectedKeys.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                if (carMode) {
                    TextButton(onClick = { removeMoreOpen = !removeMoreOpen }) {
                        Text(stringResource(R.string.car_more_actions))
                    }
                }
                if (!carMode || removeMoreOpen) {
                    TextButton(
                        onClick = {
                            lib.removeSongsFromPlaylist(info.id, chosen())
                            stopSelecting()
                        },
                        enabled = selectedKeys.isNotEmpty(),
                    ) { Text(stringResource(R.string.pl_remove_selected)) }
                }
                TextButton(
                    onClick = { moveDialog = true },
                    enabled = selectedKeys.isNotEmpty(),
                ) { Text(stringResource(R.string.pl_move_to)) }
                TextButton(
                    onClick = {
                        openDownload(chosen())
                        stopSelecting()
                    },
                    enabled = selectedKeys.isNotEmpty(),
                ) { Text(stringResource(R.string.pl_download_selected)) }
            }
        }

        when {
            songs.isEmpty() -> EmptyHint(
                if (info.virtual) stringResource(R.string.pl_empty_virtual_title) else stringResource(R.string.pl_empty_user_title),
                if (info.virtual) stringResource(R.string.pl_empty_virtual_body)
                else stringResource(R.string.pl_empty_user_body),
                modifier = Modifier.fillMaxSize(),
            )
            // 搜不到 / 排序后为空：与曲库搜索同一套空态文案，并给一键清除搜索
            visible.isEmpty() -> EmptyHint(
                stringResource(R.string.lib_lists_empty_search_title),
                stringResource(R.string.lib_lists_empty_search_body),
                actionLabel = if (query.isNotBlank()) stringResource(R.string.lib_lists_action_clear_search) else null,
                onAction = if (query.isNotBlank()) ({ query = "" }) else null,
                modifier = Modifier.fillMaxSize(),
            )
            draggable -> ReorderablePlaylist(
                songs = visible,
                currentKey = player.current?.stableKey,
                isPlaying = player.isPlaying,
                onPlay = { index ->
                    playerVm.setQueueOrigin(playlistOrigin)
                    playerVm.playQueue(visible, index)
                },
                onRemove = { song -> lib.removeFromPlaylist(info.id, song) },
                onCommit = { ordered -> lib.reorderPlaylist(info.id, ordered) },
                allowRemove = !carMode,
            )
            else -> LazyColumn(
                state = rememberSmoothLazyListState(),
                contentPadding = PaddingValues(top = 2.dp, bottom = 16.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(
                    visible,
                    key = { _, s -> s.stableKey },
                    contentType = { _, _ -> "song" },
                ) { index, song ->
                    val checked = song.stableKey in selectedKeys
                    SongRow(
                        song = song,
                        isCurrent = player.current?.stableKey == song.stableKey,
                        isPlaying = player.isPlaying,
                        onClick = {
                            if (selecting) {
                                if (checked) selectedKeys.remove(song.stableKey) else selectedKeys.add(song.stableKey)
                            } else {
                                playerVm.setQueueOrigin(playlistOrigin)
                                playerVm.playQueue(visible, index)
                            }
                        },
                        onLongClick = null,
                        selected = if (selecting) checked else null,
                        // 多选态不给行尾移除（会绕开批量条）；虚拟列表也不能移除
                        // —— 它不是 playlist_songs 的行，删除只会静默无效。
                        // 车机形态同样隐藏行尾移除（防误触）：改走「选择 → 更多操作」或歌单菜单。
                        onRemove = if (selecting || !canEdit || carMode) null
                        else ({ lib.removeFromPlaylist(info.id, song) }),
                    )
                }
            }
        }
    }

    if (renameDialog) {
        AppDialog(
            onDismissRequest = { renameDialog = false },
            title = { Text(stringResource(R.string.pl_rename_title)) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    placeholder = { Text(stringResource(R.string.pl_name_hint)) },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (renameText.isNotBlank()) lib.renamePlaylist(info.id, renameText)
                        renameDialog = false
                    },
                    enabled = renameText.isNotBlank(),
                ) { Text(stringResource(R.string.pl_confirm)) }
            },
            dismissButton = { TextButton(onClick = { renameDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (deleteConfirm) {
        AppDialog(
            onDismissRequest = { deleteConfirm = false },
            title = { Text(stringResource(R.string.pl_delete_playlist)) },
            text = { Text(stringResource(R.string.online_list_delete_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteConfirm = false
                        lib.deletePlaylist(info.id)
                    },
                ) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirm = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (dedupeConfirm) {
        AppDialog(
            onDismissRequest = { dedupeConfirm = false },
            title = { Text(stringResource(R.string.pl_remove_duplicates)) },
            text = { Text(stringResource(R.string.pl_dedupe_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        dedupeConfirm = false
                        lib.dedupePlaylist(info.id)
                    },
                ) { Text(stringResource(R.string.pl_dedupe_confirm_action)) }
            },
            dismissButton = {
                TextButton(onClick = { dedupeConfirm = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (moveDialog) {
        val targets = library.playlists.filter { it.id != info.id }
        val moving = chosen()
        AppDialog(
            onDismissRequest = { moveDialog = false },
            title = { Text(stringResource(R.string.pl_move_title)) },
            text = {
                if (targets.isEmpty()) {
                    Text(stringResource(R.string.pl_move_no_target))
                } else {
                    LazyColumn(
                        state = rememberSmoothLazyListState(),
                        modifier = Modifier.heightIn(max = 320.dp),
                    ) {
                        items(targets, key = { it.id }) { target ->
                            TextButton(
                                onClick = {
                                    lib.moveSongsToPlaylist(info.id, target.id, moving)
                                    moveDialog = false
                                    stopSelecting()
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(target.name) }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { moveDialog = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (metaDialog) {
        PlaylistMetaDialog(
            info = info,
            onDismiss = { metaDialog = false },
            onSave = { description, tags, folder ->
                lib.updatePlaylistMetadata(info.id, description, tags, folder)
            },
        )
    }
    if (coverDialog) {
        PlaylistCoverDialog(
            info = info,
            songs = songs,
            onDismiss = { coverDialog = false },
            onPick = { cover -> lib.setPlaylistCover(info.id, cover) },
        )
    }
    if (copyDialog) {
        PlaylistCopyDialog(
            info = info,
            onDismiss = { copyDialog = false },
            onCopy = { name -> lib.copyPlaylist(info.id, name) },
        )
    }
    if (mergeDialog) {
        PlaylistMergeDialog(
            sourceId = info.id,
            targets = library.playlists,
            onDismiss = { mergeDialog = false },
            onMerge = { target -> lib.mergePlaylistInto(info.id, target.id) },
        )
    }
    if (importDialog) {
        PlaylistImportDialog(
            onDismiss = { importDialog = false },
            onImport = { json -> lib.importPlaylistsJson(json) },
        )
    }
    val pendingDownload = downloadSheet
    if (pendingDownload != null) {
        PlaylistDownloadSheet(
            sheet = pendingDownload,
            tracks = downloadTracks,
            onDismiss = {
                downloadSheet = null
                downloadTracks = emptyList()
            },
        )
    }
}

/**
 * 可拖动排序的歌单列表。
 *
 * 实现要点（长按即拖，松手落盘）：
 *  - 拖动中的行用 `graphicsLayer.translationY` 跟随手指，**不吃 LazyColumn 的布局**，
 *    所以不会引发整列表重排（否则每帧都要重组几十行）；
 *  - 位移超过半行高就与相邻行交换位置（每次只换一格，避免快速拖动时跳过好几行）；
 *  - 交换发生在内存副本上，手指抬起时才把新顺序一次性写库（`reorder`），
 *    拖动过程中不产生任何 IO；
 *  - 行高从 `layoutInfo` 里取当前可见项的真实高度，不写死 dp——字体缩放 / 车机大行高都不会错位。
 */
@Composable
private fun ReorderablePlaylist(
    songs: List<Song>,
    currentKey: String?,
    isPlaying: Boolean,
    onPlay: (Int) -> Unit,
    onRemove: (Song) -> Unit,
    onCommit: (List<Long>) -> Unit,
    allowRemove: Boolean = true,
) {
    val listState = rememberSmoothLazyListState()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val currentOnCommit by rememberUpdatedState(onCommit)
    // 内存副本保持单一稳定 SnapshotStateList 实例，手势闭包始终读写同一对象；
    // 非拖拽态由 LaunchedEffect(songs) 原地同步外部数据变化（增删 / 重排 / 元数据刷新）。
    val order = remember { mutableStateListOf<Song>().also { it.addAll(songs) } }
    var draggingKey by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var draggingIndex by remember { mutableIntStateOf(-1) }

    LaunchedEffect(songs) {
        if (draggingIndex < 0 &&
            (order.size != songs.size ||
                order.indices.any { order[it].stableKey != songs[it].stableKey || order[it] != songs[it] })
        ) {
            order.clear()
            order.addAll(songs)
        }
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = 2.dp, bottom = 16.dp),
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(listState) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { offset ->
                        val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                            offset.y.toInt() in info.offset..(info.offset + info.size)
                        } ?: return@detectDragGesturesAfterLongPress
                        if (item.index !in order.indices) return@detectDragGesturesAfterLongPress
                        draggingIndex = item.index
                        draggingKey = order.getOrNull(item.index)?.stableKey
                        dragOffset = 0f
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    },
                    onDrag = { change, drag ->
                        val from = draggingIndex
                        if (from !in order.indices) return@detectDragGesturesAfterLongPress
                        change.consume()
                        dragOffset += drag.y
                        val rowHeight = listState.layoutInfo.visibleItemsInfo
                            .firstOrNull { it.index == from }?.size
                            ?.toFloat()
                            ?.takeIf { it > 0f }
                            ?: with(density) { 72.dp.toPx() }
                        val (next, nextOffset) = stepPlaylistDrag(order, from, dragOffset, rowHeight)
                        draggingIndex = next
                        dragOffset = nextOffset
                    },
                    onDragEnd = {
                        if (draggingIndex >= 0) {
                            currentOnCommit(order.mapNotNull { it.dbId.takeIf { id -> id != 0L } })
                        }
                        draggingKey = null
                        draggingIndex = -1
                        dragOffset = 0f
                    },
                    onDragCancel = {
                        draggingKey = null
                        draggingIndex = -1
                        dragOffset = 0f
                    },
                )
            },
    ) {
        itemsIndexed(order, key = { _, s -> s.stableKey }, contentType = { _, _ -> "song" }) { index, song ->
            val dragging = song.stableKey == draggingKey
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        if (dragging) {
                            translationY = dragOffset
                            scaleX = 1.02f
                            scaleY = 1.02f
                        }
                    },
            ) {
                Box(Modifier.weight(1f)) {
                    SongRow(
                        song = song,
                        isCurrent = currentKey == song.stableKey,
                        isPlaying = isPlaying,
                        onClick = { if (draggingIndex < 0) onPlay(index) },
                        onRemove = if (allowRemove) ({ onRemove(song) }) else null,
                    )
                }
                Icon(
                    imageVector = AppIcons.DragHandle,
                    contentDescription = stringResource(R.string.cd_drag_reorder),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .size(22.dp),
                )
            }
        }
    }
}

// ================================================================ 详情页共用标题栏

/** 详情页（分组 / 歌单）共用的标题栏 */
@Composable
internal fun DetailHeader(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    playAllEnabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back), tint = MaterialTheme.colorScheme.onSurface)
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onPlayAll, enabled = playAllEnabled) { Text(stringResource(R.string.play_all)) }
        trailing?.invoke()
    }
}
