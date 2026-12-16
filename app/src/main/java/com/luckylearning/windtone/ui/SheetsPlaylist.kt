@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.luckylearning.windtone.ui

import com.luckylearning.windtone.state.PlaylistInfo
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.ui.theme.glassContainerColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import com.luckylearning.windtone.R

/**
 * 歌单相关的弹层与弹窗：加入歌单、新建歌单、歌单详情菜单。
 *
 * 从 Sheets.kt 按「页面」拆出（v1.1.37）。
 */

// ================================================================ 选择歌单

@Composable
fun AddToPlaylistSheet(
    playlists: List<PlaylistInfo>,
    /**
     * 单曲加入时的来源。多选批量加入时传 null —— 同时传 song 和 count
     * 会出现「把『晴天』加入歌单」这类只说了一半的标题。
     */
    song: Song?,
    /** 多选批量加入的歌曲数（[song] 为 null 时用它生成标题） */
    count: Int = 0,
    onDismiss: () -> Unit,
    onPick: (PlaylistInfo) -> Unit,
    onCreateNew: (String) -> Unit,
) {
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    AppSheet(onDismissRequest = onDismiss, containerColor = glassContainerColor()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            Text(
                song?.let { stringResource(R.string.pl_add_song_title, it.title) }
                    ?: stringResource(R.string.pl_add_selected_title, count),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            Spacer(Modifier.height(6.dp))
            if (creating) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 8.dp),
                ) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        placeholder = { Text(stringResource(R.string.pl_new_name_hint)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = {
                            if (name.isNotBlank()) {
                                onCreateNew(name.trim())
                                onDismiss()
                            }
                        },
                        enabled = name.isNotBlank(),
                    ) { Text(stringResource(R.string.create)) }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { creating = true }
                        .padding(vertical = 12.dp, horizontal = 8.dp),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.pl_new_ellipsis), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyLarge)
                }
                LazyColumn(Modifier.height(300.dp)) {
                    items(playlists, key = { it.id }) { p ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onPick(p); onDismiss() }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                        ) {
                            Text(p.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(pluralStringResource(R.plurals.lib_song_count, p.songCount, p.songCount), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

// ================================================================ 新建歌单

@Composable
fun NewPlaylistDialog(
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pl_new_title)) },
        text = {
            OutlinedTextField(value = name, onValueChange = { name = it }, placeholder = { Text(stringResource(R.string.pl_name_hint)) }, singleLine = true)
        },
        confirmButton = {
            TextButton(onClick = { if (name.isNotBlank()) { onCreate(name.trim()); onDismiss() } }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.create))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

// ================================================================ 歌单详情菜单

@Composable
fun PlaylistActionsMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onDedupe: () -> Unit = {},
    /** 进入多选（批量移除 / 移到另一个列表） */
    onSelect: (() -> Unit)? = null,
    /** 整份歌单插到当前曲之后；null = 不显示（虚拟列表没有固定顺序，不宜"整份插队"） */
    onPlayNextAll: (() -> Unit)? = null,
    /** 整份歌单追加到播放队列尾部 */
    onEnqueueAll: (() -> Unit)? = null,
    /** 整单离线下载（仅含可下载的在线曲目时显示） */
    onDownload: (() -> Unit)? = null,
    /** 自建歌单增强操作；null 时不显示对应项 */
    onEditMeta: (() -> Unit)? = null,
    onPickCover: (() -> Unit)? = null,
    onCopy: (() -> Unit)? = null,
    onMerge: (() -> Unit)? = null,
    onExport: (() -> Unit)? = null,
    onImport: (() -> Unit)? = null,
    onTogglePin: (() -> Unit)? = null,
    pinned: Boolean = false,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (onSelect != null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.pl_select)) },
                onClick = { onDismiss(); onSelect() },
            )
        }
        if (onPlayNextAll != null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.pl_play_next_all)) },
                onClick = { onDismiss(); onPlayNextAll() },
            )
        }
        if (onEnqueueAll != null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.pl_enqueue_all)) },
                onClick = { onDismiss(); onEnqueueAll() },
            )
        }
        if (onDownload != null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.pl_download_all)) },
                onClick = { onDismiss(); onDownload() },
            )
        }
        DropdownMenuItem(text = { Text(stringResource(R.string.pl_rename_ellipsis)) }, onClick = { onDismiss(); onRename() })
        if (onEditMeta != null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.pl_meta_edit)) },
                onClick = { onDismiss(); onEditMeta() },
            )
        }
        if (onPickCover != null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.pl_cover_pick)) },
                onClick = { onDismiss(); onPickCover() },
            )
        }
        if (onTogglePin != null) {
            DropdownMenuItem(
                text = { Text(stringResource(if (pinned) R.string.pl_unpin_short else R.string.pl_pin_short)) },
                onClick = { onDismiss(); onTogglePin() },
            )
        }
        if (onCopy != null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.pl_copy)) },
                onClick = { onDismiss(); onCopy() },
            )
        }
        if (onMerge != null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.pl_merge)) },
                onClick = { onDismiss(); onMerge() },
            )
        }
        if (onExport != null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.pl_export)) },
                onClick = { onDismiss(); onExport() },
            )
        }
        if (onImport != null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.pl_import)) },
                onClick = { onDismiss(); onImport() },
            )
        }
        DropdownMenuItem(
            text = { Text(stringResource(R.string.pl_remove_duplicates)) },
            onClick = { onDismiss(); onDedupe() },
        )
        DropdownMenuItem(text = { Text(stringResource(R.string.pl_delete_playlist)) }, onClick = { onDismiss(); onDelete() })
    }
}
