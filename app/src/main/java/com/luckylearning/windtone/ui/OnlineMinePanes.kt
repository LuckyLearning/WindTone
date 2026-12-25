package com.luckylearning.windtone.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.OutlinedTextField

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.state.PlaylistInfo
import com.luckylearning.windtone.ui.theme.Spacing

internal enum class MineListSourceFilter { ALL, CREATED, SAVED }

internal enum class MineListSort(val labelRes: Int) {
    PINNED(R.string.pl_sort_pinned),
    NAME(R.string.pl_sort_name),
    SYNCED(R.string.pl_sort_synced),
}

/** 本地列表排序：置顶 / 名称 / 最近同步，全部为只读投影。 */
internal fun sortMinePlaylists(list: List<PlaylistInfo>, sort: MineListSort): List<PlaylistInfo> = when (sort) {
    MineListSort.PINNED -> list.sortedWith(
        compareByDescending<PlaylistInfo> { it.pinnedAt > 0L }
            .thenByDescending { it.pinnedAt }
            .thenBy { it.name.lowercase() },
    )
    MineListSort.NAME -> list.sortedBy { it.name.lowercase() }
    MineListSort.SYNCED -> list.sortedWith(
        compareByDescending<PlaylistInfo> { it.lastSyncAt }
            .thenByDescending { it.pinnedAt }
            .thenBy { it.name.lowercase() },
    )
}

/**
 * 「我的」列表里的一行**智能列表**：按规则现算的歌曲集合，不是用户自建歌单。
 *
 * 我的收藏 / 最近播放 / 边播边存 / 最近添加 / 最常播放 / 从未播放 / 很久没听
 * 都走这一种行，顺序即显示顺序。`id` 用 `VirtualPlaylist` 的常量。
 */
internal data class MineVirtualRow(
    val id: Long,
    val titleRes: Int,
    val cover: List<Song>,
    val count: Int,
)

/**
 * 融合后的「我的」分区。
 *
 * 这里是**全部列表的家**：收藏、最近播放、下载目录、两个智能列表、自建列表与
 * 从平台收进的列表都在这一页。本地曲库只作为「本地音乐」子页从这里进入，
 * 不再自己带一份「我的列表」（2026-12-08 用户反馈：本地音乐打开看到的是
 * 我的列表，新建的列表也跑到那里去了）。
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun MyListsPane(
    playlists: List<PlaylistInfo>,
    loading: Boolean,
    /** 智能列表（收藏 / 最近 / 下载 / 最近添加 / 最常播放） */
    virtuals: List<MineVirtualRow>,
    onOpenVirtual: (Long) -> Unit,
    /** 打开真实歌单：走 `lib.openPlaylist`，由主界面以全屏覆盖层呈现 */
    onOpenPlaylist: (PlaylistInfo) -> Unit,
    onOpenLocal: () -> Unit = {},
    /** 新建自建列表：融合后的唯一新建入口，复用主界面的 NewPlaylistDialog */
    onNewList: () -> Unit = {},
    /** 订阅歌单（只存元信息 + 快照，不写曲库）与回调 */
    subscriptions: List<com.luckylearning.windtone.data.db.SubscriptionEntity> = emptyList(),
    subscriptionsChecking: Boolean = false,
    subscriptionsProgress: Pair<Int, Int>? = null,
    onOpenSubscription: (com.luckylearning.windtone.data.db.SubscriptionEntity) -> Unit = {},
    onPlaySubscription: (com.luckylearning.windtone.data.db.SubscriptionEntity) -> Unit = {},
    onToggleSubscriptionPin: (com.luckylearning.windtone.data.db.SubscriptionEntity, Boolean) -> Unit = { _, _ -> },
    onCheckSubscription: (com.luckylearning.windtone.data.db.SubscriptionEntity) -> Unit = {},
    onUnsubscribe: (com.luckylearning.windtone.data.db.SubscriptionEntity) -> Unit = {},
    onCheckAllSubscriptions: () -> Unit = {},
    /** 本地列表批量移入分组（folder 为空串 = 取消分组） */
    onMovePlaylistsToFolder: (List<Long>, String) -> Unit = { _, _ -> },
) {
    // 两节分开：自己建的在前、从平台收进的在后。
    // 旧实现的数据源是 `OnlineLists.summaries`（只含在线列表），**纯本地自建列表
    // 根本不会出现在这一页** —— 新建完就「消失」，只能在「加入列表」对话框里再看到。
    val realLists = playlists.filter { !it.virtual }
    val allFolders = realLists.map { it.folder.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
    var folderFilter by remember { mutableStateOf("all") }
    var listQuery by remember { mutableStateOf("") }
    var sourceFilter by remember { mutableStateOf(MineListSourceFilter.ALL) }
    var listSort by remember { mutableStateOf(MineListSort.PINNED) }
    var sortMenu by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    val selectedIds = remember { mutableStateListOf<Long>() }
    var moveGroupDialog by remember { mutableStateOf(false) }
    fun toggleSelect(id: Long) {
        if (id in selectedIds) selectedIds.remove(id) else selectedIds.add(id)
    }
    fun finishSelecting() {
        selecting = false
        selectedIds.clear()
        moveGroupDialog = false
    }
    val q = listQuery.trim()
    fun matchesFilter(p: PlaylistInfo): Boolean {
        val sourceOk = when (sourceFilter) {
            MineListSourceFilter.ALL -> true
            MineListSourceFilter.CREATED -> p.origin == null
            MineListSourceFilter.SAVED -> p.origin != null
        }
        if (!sourceOk) return false
        val folderOk = when (folderFilter) {
            "all" -> true
            "__none__" -> p.folder.isBlank()
            else -> p.folder.trim() == folderFilter
        }
        if (!folderOk) return false
        if (q.isEmpty()) return true
        return p.name.contains(q, ignoreCase = true) ||
            p.description.contains(q, ignoreCase = true) ||
            p.folder.contains(q, ignoreCase = true) ||
            p.tags.any { it.contains(q, ignoreCase = true) }
    }
    val filtered = realLists.filter { matchesFilter(it) }
    val createdLists = sortMinePlaylists(filtered.filter { it.origin == null }, listSort)
    val savedLists = sortMinePlaylists(filtered.filter { it.origin != null }, listSort)
    when {
        // 骨架保持列表形状：加载完成时行原地出现，不再「空白 → 一堆」跳一下
        loading && playlists.isEmpty() && virtuals.all { it.count == 0 } -> LxListSkeleton(rows = 8)
        // 「本地音乐」入口恒在，所以这里不再有真正的空态。
        else -> LazyColumn(
            state = rememberSmoothLazyListState(),
            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        ) {
            items(virtuals, key = { "v:${it.id}" }, contentType = { "virtual" }) { row ->
                VirtualRow(
                    title = stringResource(row.titleRes),
                    cover = row.cover,
                    count = row.count,
                    onClick = { onOpenVirtual(row.id) },
                )
            }
            // 融合后的本地曲库入口：歌曲 / 专辑 / 歌手 / 文件夹都从这里进。
            item(key = "local") {
                LxCard(
                    onClick = onOpenLocal,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            AppIcons.LibraryMusic,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            stringResource(R.string.mine_local_music),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            AppIcons.ChevronRight,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (realLists.isNotEmpty()) {
                item(key = "pl_controls") {
                    Column {
                        if (realLists.size >= 6) {
                            OutlinedTextField(
                                value = listQuery,
                                onValueChange = { listQuery = it },
                                placeholder = { Text(stringResource(R.string.sub_search_hint)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                        ) {
                            val sourceOptions = listOf(
                                MineListSourceFilter.ALL to R.string.pl_filter_all,
                                MineListSourceFilter.CREATED to R.string.pl_filter_created,
                                MineListSourceFilter.SAVED to R.string.pl_filter_saved,
                            )
                            sourceOptions.forEach { (option, labelRes) ->
                                if (option != MineListSourceFilter.ALL) Spacer(Modifier.width(4.dp))
                                LxFilterChip(
                                    selected = sourceFilter == option,
                                    onClick = { sourceFilter = option },
                                    label = {
                                        Text(
                                            stringResource(labelRes),
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    },
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Box {
                                TextButton(onClick = { sortMenu = true }) {
                                    Text(
                                        stringResource(listSort.labelRes),
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                    )
                                }
                                AppMenu(
                                    expanded = sortMenu,
                                    onDismissRequest = { sortMenu = false },
                                ) {
                                    MineListSort.entries.forEach { option ->
                                        DropdownMenuItem(
                                            text = { Text(stringResource(option.labelRes)) },
                                            onClick = {
                                                listSort = option
                                                sortMenu = false
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        if (allFolders.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                            ) {
                                LxFilterChip(
                                    selected = folderFilter == "all",
                                    onClick = { folderFilter = "all" },
                                    label = {
                                        Text(
                                            stringResource(R.string.pl_folder_filter_all),
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    },
                                )
                                Spacer(Modifier.width(4.dp))
                                LxFilterChip(
                                    selected = folderFilter == "__none__",
                                    onClick = { folderFilter = "__none__" },
                                    label = {
                                        Text(
                                            stringResource(R.string.pl_folder_none),
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    },
                                )
                                allFolders.forEach { folder ->
                                    Spacer(Modifier.width(4.dp))
                                    LxFilterChip(
                                        selected = folderFilter == folder,
                                        onClick = { folderFilter = folder },
                                        label = {
                                            Text(folder, style = MaterialTheme.typography.labelMedium)
                                        },
                                    )
                                }
                            }
                        }
                        if (selecting) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    stringResource(R.string.pl_selected_playlists, selectedIds.size),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = { finishSelecting() }) {
                                    Text(stringResource(R.string.cancel))
                                }
                                TextButton(
                                    onClick = { moveGroupDialog = true },
                                    enabled = selectedIds.isNotEmpty(),
                                ) { Text(stringResource(R.string.pl_move_group)) }
                            }
                        }
                    }
                }
            }
            if (realLists.isNotEmpty() && createdLists.isEmpty() && savedLists.isEmpty()) {
                item(key = "pl_none") {
                    Text(
                        stringResource(R.string.lib_lists_empty_search_title),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 8.dp),
                    )
                }
            }
            if (createdLists.isNotEmpty()) {
                item(key = "h:created") { MineSectionHeader(stringResource(R.string.mine_section_created)) }
                items(createdLists, key = { "p:${it.id}" }, contentType = { "playlist" }) { list ->
                    Box(Modifier.animateItem()) {
                        MyListRow(
                            list = list,
                            selected = if (selecting) list.id in selectedIds else null,
                            onClick = {
                                if (selecting) toggleSelect(list.id) else onOpenPlaylist(list)
                            },
                            onLongClick = {
                                if (selecting) {
                                    toggleSelect(list.id)
                                } else {
                                    selecting = true
                                    selectedIds.add(list.id)
                                }
                            },
                        )
                    }
                }
            }
            if (savedLists.isNotEmpty()) {
                item(key = "h:saved") { MineSectionHeader(stringResource(R.string.mine_section_saved)) }
                items(savedLists, key = { "p:${it.id}" }, contentType = { "playlist" }) { list ->
                    Box(Modifier.animateItem()) {
                        MyListRow(
                            list = list,
                            selected = if (selecting) list.id in selectedIds else null,
                            onClick = {
                                if (selecting) toggleSelect(list.id) else onOpenPlaylist(list)
                            },
                            onLongClick = {
                                if (selecting) {
                                    toggleSelect(list.id)
                                } else {
                                    selecting = true
                                    selectedIds.add(list.id)
                                }
                            },
                        )
                    }
                }
            }
            item(key = "subscriptions") {
                SubscriptionSection(
                    subscriptions = subscriptions,
                    checking = subscriptionsChecking,
                    progress = subscriptionsProgress,
                    onOpen = onOpenSubscription,
                    onPlay = onPlaySubscription,
                    onTogglePin = onToggleSubscriptionPin,
                    onCheck = onCheckSubscription,
                    onUnsubscribe = onUnsubscribe,
                    onCheckAll = onCheckAllSubscriptions,
                )
            }
            // 新建列表：放在自建列表末尾，和下面虚拟列表区分开（虚拟列表不能自建）
            item(key = "new_list") {
                LxCard(
                    onClick = onNewList,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            AppIcons.PlaylistAdd,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            stringResource(R.string.pl_new_title),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
    if (moveGroupDialog) {
        MoveGroupDialog(
            folders = allFolders,
            onDismiss = { moveGroupDialog = false },
            onPick = { folder ->
                onMovePlaylistsToFolder(selectedIds.toList(), folder)
                finishSelecting()
            },
        )
    }
}

@Composable
internal fun MoveGroupDialog(
    folders: List<String>,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    var newFolder by remember { mutableStateOf("") }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pl_folder_pick_title)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                TextButton(
                    onClick = { onPick("") },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.pl_folder_ungrouped))
                }
                folders.forEach { folder ->
                    TextButton(
                        onClick = { onPick(folder) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(folder, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = newFolder,
                    onValueChange = { newFolder = it },
                    label = { Text(stringResource(R.string.pl_folder_new_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = { onPick(newFolder.trim()) },
                    enabled = newFolder.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.pl_move_group))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** 与自建列表同一套卡片：最近播放 / 边播边存只是数据来源不同，样式不另起一套 */
@Composable
private fun VirtualRow(title: String, cover: List<Song>, count: Int, onClick: () -> Unit) {
    LxCard(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlaylistCoverArt(songs = cover, size = 56.dp, cornerRadius = 12.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    pluralStringResource(R.plurals.lib_song_count, count, count),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            LxCountPill(count)
        }
    }
}

/** 分节标题：把「我创建的」与「从平台收进」在视觉上分开 */
@Composable
private fun MineSectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 6.dp),
    )
}

@Composable
internal fun MyListRow(
    list: PlaylistInfo,
    selected: Boolean?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    LxCard(
        onClick = onClick,
        onLongClick = onLongClick,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selected != null) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant,
                )
                Spacer(Modifier.width(6.dp))
            }
            PlaylistCover(
                coverUri = list.coverUri,
                songs = list.coverSongs,
                size = 56.dp,
                cornerRadius = 12.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        list.name,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (list.pinnedAt > 0L) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(R.string.pl_pin),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    listOf(
                        pluralStringResource(R.plurals.lib_song_count, list.songCount, list.songCount),
                        list.folder.takeIf { it.isNotBlank() }?.let {
                            stringResource(R.string.pl_group_folder, it)
                        }.orEmpty(),
                        list.tags.take(3).joinToString(" ") { "#$it" },
                    ).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (list.pinnedAt <= 0L) {
                Spacer(Modifier.width(8.dp))
                LxCountPill(list.songCount)
            }
        }
    }
}

/**
 * 我的列表详情：点一首从该首连续播放整份列表。
 *
 * 我的收藏额外支持下载：列表上方给「多选 / 下载全部」，多选态出现全选 / 反选 /
 * 下载所选。下载仍复用整单下载面板（仅在线曲目有效），本地曲目会被自动忽略。
 */
@Composable
internal fun MyListDetailPane(
    songs: List<Song>,
    loading: Boolean,
    favoriteKeys: Set<String>,
    onPlay: (Int) -> Unit,
    onFavorite: (Song) -> Unit,
    emptyTitleRes: Int = R.string.online_mine_empty,
    /** 下载目录的曲目不在曲库里，没有收藏外键；这一列对它无意义 */
    showFavorite: Boolean = true,
    /** 离线下载列表顶部 / 空态的「下载管理」入口（v1.3.77）；其它虚拟列表传 null */
    onOpenDownloadManager: (() -> Unit)? = null,
    /** 当前播放曲目的 stableKey：与曲库 SongRow 同一套「三柱 + 主色加粗」标识 */
    currentKey: String? = null,
    isPlaying: Boolean = false,
    /** 我的收藏：把所选歌曲（含在线曲）交给下载面板；null 则不显示下载入口 */
    onDownload: ((List<Song>) -> Unit)? = null,
    /** 正在解析可下载曲目：期间禁用下载按钮，避免连点重复打开面板 */
    downloadBusy: Boolean = false,
    /** 已离线保存的在线曲目 stableKey：行内标「已下载」 */
    offlineKeys: Set<String> = emptySet(),
) {
    var selecting by remember { mutableStateOf(false) }
    val selectedKeys = remember { mutableStateListOf<String>() }
    // 收藏页取消红心后条目会离队：顺手摘掉已不存在的勾选，保持「已选 N 首」准确
    LaunchedEffect(songs) {
        val alive = songs.mapTo(HashSet()) { it.stableKey }
        selectedKeys.retainAll(alive)
    }
    when {
        loading && songs.isEmpty() -> LxListSkeleton(rows = 8)
        songs.isEmpty() -> LxEmptyPane(
            title = stringResource(emptyTitleRes),
            action = onOpenDownloadManager?.let { open ->
                { TextButton(onClick = open) { Text(stringResource(R.string.download_manager_title)) } }
            },
        )
        else -> LazyColumn(
            state = rememberSmoothLazyListState(),
            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        ) {
            if (onOpenDownloadManager != null) {
                item(key = "download-manager-entry") {
                    LxCard(
                        onClick = onOpenDownloadManager,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.download_manager_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    stringResource(R.string.download_manager_sub),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                AppIcons.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
            if (onDownload != null) {
                item(key = "download-tools") {
                    if (selecting) {
                        FavoritesSelectionBar(
                            selectedCount = selectedKeys.size,
                            downloadBusy = downloadBusy,
                            onSelectAll = {
                                selectedKeys.clear()
                                selectedKeys.addAll(songs.map { it.stableKey })
                            },
                            onInvert = {
                                val current = songs.map { it.stableKey }
                                val next = current.filter { it !in selectedKeys }
                                selectedKeys.clear()
                                selectedKeys.addAll(next)
                            },
                            onExit = {
                                selecting = false
                                selectedKeys.clear()
                            },
                            onDownload = {
                                onDownload(songs.filter { it.stableKey in selectedKeys })
                                selecting = false
                                selectedKeys.clear()
                            },
                        )
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                        ) {
                            Spacer(Modifier.weight(1f))
                            ListToolChip(
                                label = stringResource(R.string.online_sheet_select),
                                icon = null,
                                active = false,
                                onClick = { selecting = true },
                            )
                            ListToolChip(
                                label = stringResource(R.string.vp_download_all),
                                icon = AppIcons.Download,
                                active = false,
                                enabled = !downloadBusy,
                                onClick = { onDownload(songs) },
                            )
                        }
                    }
                }
            }
            // 用 itemsIndexed 直接拿下标：旧写法每行 indexOfFirst 全表线性查找，
            // 组合期 O(N²)，Recent 100 首 / 详情数百首时滚动掉帧。
            itemsIndexed(
                songs,
                key = { _, song -> song.stableKey },
                contentType = { _, _ -> "song" },
            ) { index, song ->
                val checked = selecting && song.stableKey in selectedKeys
                MySongRow(
                    song = song,
                    favorite = song.stableKey in favoriteKeys,
                    showFavorite = showFavorite,
                    onPlay = {
                        if (selecting) {
                            if (checked) selectedKeys.remove(song.stableKey) else selectedKeys.add(song.stableKey)
                        } else {
                            onPlay(index)
                        }
                    },
                    onFavorite = { onFavorite(song) },
                    isCurrent = currentKey != null && currentKey == song.stableKey,
                    isPlaying = isPlaying,
                    selected = if (selecting) checked else null,
                    offline = song.stableKey in offlineKeys,
                )
            }
        }
    }
}

/** 我的收藏多选态工具条：与在线列表详情的多选操作条同一套排布 */
@Composable
private fun FavoritesSelectionBar(
    selectedCount: Int,
    downloadBusy: Boolean,
    onSelectAll: () -> Unit,
    onInvert: () -> Unit,
    onExit: () -> Unit,
    onDownload: () -> Unit,
) {
    val pad = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
    Column(Modifier.fillMaxWidth().padding(horizontal = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.pl_selected_count, selectedCount),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onSelectAll, contentPadding = pad) {
                Text(stringResource(R.string.ms_select_all), maxLines = 1, softWrap = false)
            }
            TextButton(onClick = onInvert, contentPadding = pad) {
                Text(stringResource(R.string.online_detail_invert), maxLines = 1, softWrap = false)
            }
            TextButton(onClick = onExit, contentPadding = pad) {
                Text(stringResource(R.string.done), maxLines = 1, softWrap = false)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                onClick = onDownload,
                enabled = selectedCount > 0 && !downloadBusy,
                contentPadding = pad,
            ) {
                Text(stringResource(R.string.pl_download_selected), maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
internal fun MySongRow(
    song: Song,
    favorite: Boolean,
    showFavorite: Boolean,
    onPlay: () -> Unit,
    onFavorite: () -> Unit,
    /** 混排列表里的来源角标；单来源页面不传 */
    sourceLabel: String? = null,
    /** 当前播放曲：与曲库 SongRow 同一套三柱 + 主色加粗，不靠用户自己对照迷你条 */
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    /** 非 null 表示正在多选：左侧出现勾选框、选中行高亮，点按改勾选 */
    selected: Boolean? = null,
    /** 已离线保存到下载目录（仅在线曲） */
    offline: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    LxCard(
        onClick = onPlay,
        color = when {
            selected == true -> scheme.primaryContainer.copy(alpha = 0.75f)
            isCurrent -> scheme.primaryContainer.copy(alpha = 0.55f)
            else -> scheme.surfaceContainerLow
        },
        contentPadding = PaddingValues(start = 10.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selected != null) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = null,
                    modifier = Modifier.size(34.dp),
                )
                Spacer(Modifier.width(4.dp))
            }
            CoverArt(song = song, size = 48.dp, cornerRadius = 12.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isCurrent) {
                        NowPlayingBars(isPlaying = isPlaying)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        song.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isCurrent) scheme.primary else scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    listOf(song.artistOrUnknown, formatDuration(song.durationMs))
                        .filter { it.isNotBlank() && it != "--:--" }
                        .joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (offline) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.vp_downloaded),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (sourceLabel != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        sourceLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (showFavorite) {
                IconButton(onClick = onFavorite, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = if (favorite) AppIcons.Favorite else AppIcons.FavoriteBorder,
                        contentDescription = stringResource(
                            if (favorite) R.string.cd_unfavorite else R.string.cd_favorite,
                        ),
                        tint = if (favorite) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
