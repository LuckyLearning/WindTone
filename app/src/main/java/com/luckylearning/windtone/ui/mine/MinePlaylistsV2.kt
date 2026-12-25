package com.luckylearning.windtone.ui.mine

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.state.PlaylistInfo
import com.luckylearning.windtone.ui.AppMenu
import com.luckylearning.windtone.ui.LxFilterChip
import com.luckylearning.windtone.ui.MineListSort
import com.luckylearning.windtone.ui.MineListSourceFilter
import com.luckylearning.windtone.ui.MoveGroupDialog
import com.luckylearning.windtone.ui.MyListRow
import com.luckylearning.windtone.ui.theme.Spacing
import com.luckylearning.windtone.ui.sortMinePlaylists

/**
 * 新「我的」页 · 歌单 Tab 的个人歌单管理区（V2 框架）。
 *
 * 从旧「我的列表」综合页迁入的全部管理能力：搜索、来源筛选（全部 / 自建 / 收藏）、
 * 分组文件夹筛选、排序（置顶 / 名称 / 最近同步）、长按多选后批量移入分组、置顶与标签展示。
 */
@Composable
internal fun MinePlaylistsSection(
    playlists: List<PlaylistInfo>,
    onOpenPlaylist: (PlaylistInfo) -> Unit,
    onMovePlaylistsToFolder: (List<Long>, String) -> Unit,
    modifier: Modifier = Modifier,
) {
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

    Column(modifier.fillMaxWidth()) {
        if (realLists.size >= 6) {
            OutlinedTextField(
                value = listQuery,
                onValueChange = { listQuery = it },
                placeholder = { Text(stringResource(R.string.sub_search_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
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
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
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
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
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
        if (realLists.isNotEmpty() && createdLists.isEmpty() && savedLists.isEmpty()) {
            Text(
                stringResource(R.string.lib_lists_empty_search_title),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
            )
        }
        if (createdLists.isNotEmpty()) {
            MinePlaylistSectionHeader(stringResource(R.string.mine_section_created))
            createdLists.forEach { list ->
                androidx.compose.runtime.key("p:${list.id}") {
                    Box(Modifier.padding(horizontal = 12.dp)) {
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
                    Spacer(Modifier.height(Spacing.s))
                }
            }
        }
        if (savedLists.isNotEmpty()) {
            MinePlaylistSectionHeader(stringResource(R.string.mine_section_saved))
            savedLists.forEach { list ->
                androidx.compose.runtime.key("p:${list.id}") {
                    Box(Modifier.padding(horizontal = 12.dp)) {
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
                    Spacer(Modifier.height(Spacing.s))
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
private fun MinePlaylistSectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 6.dp, bottom = 4.dp),
    )
}
