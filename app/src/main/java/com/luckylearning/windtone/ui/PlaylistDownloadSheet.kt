package com.luckylearning.windtone.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.data.formatByteSize
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.online.source.Quality
import com.luckylearning.windtone.playback.OnlineMediaCache
import com.luckylearning.windtone.playback.PlaylistDownloadManager
import com.luckylearning.windtone.ui.theme.glassContainerColor

/**
 * 整单离线下载面板：选择音质 / 仅 Wi-Fi、显示进度与占用、失败重试与取消。
 * 下载任务由 [PlaylistDownloadManager] 持有，关闭面板后继续执行。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlaylistDownloadSheet(
    sheet: OnlineSonglists.Sheet,
    tracks: List<OnlineTrack>,
    onDismiss: () -> Unit,
    onOpenSettings: (() -> Unit)? = null,
    /** 打开「下载管理」全屏页（v1.3.77）；传 null 则不显示入口 */
    onOpenDownloadManager: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    var treeUri by remember { mutableStateOf(prefs.onlineSaveDirectoryUri) }
    var quality by remember { mutableStateOf(Quality.of(prefs.onlineQuality) ?: Quality.Q320) }
    var wifiOnly by remember { mutableStateOf(prefs.onlinePlaylistDownloadWifiOnly) }
    val tasks by PlaylistDownloadManager.tasks.collectAsState()
    val task = tasks[sheet.key]
    var usageBytes by remember { mutableLongStateOf(0L) }
    var cacheBytes by remember { mutableLongStateOf(0L) }

    LaunchedEffect(treeUri, task?.completed, task?.failed, task?.state) {
        treeUri = prefs.onlineSaveDirectoryUri
        usageBytes = PlaylistDownloadManager.directoryUsageBytes(context, treeUri)
        cacheBytes = OnlineMediaCache.sizeBytes(context)
    }

    AppSheet(onDismissRequest = onDismiss, containerColor = glassContainerColor()) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Text(
                stringResource(R.string.dl_title) + " · " + sheet.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            if (treeUri.isBlank()) {
                Text(
                    stringResource(R.string.dl_dir_missing),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                if (onOpenSettings != null) {
                    TextButton(onClick = { onDismiss(); onOpenSettings() }) {
                        Text(stringResource(R.string.dl_open_settings))
                    }
                }
            } else {
                Text(
                    stringResource(R.string.dl_dir_ready),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(R.string.dl_usage, formatByteSize(usageBytes), formatByteSize(cacheBytes)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.dl_quality), style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(4.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Quality.BY_QUALITY.forEach { q ->
                    LxFilterChip(
                        selected = quality == q,
                        onClick = { quality = q },
                        label = { Text(q.shortLabel, style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        wifiOnly = !wifiOnly
                        prefs.onlinePlaylistDownloadWifiOnly = wifiOnly
                    }
                    .padding(vertical = 6.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.dl_wifi), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        stringResource(R.string.online_download_wifi_sub),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = wifiOnly,
                    onCheckedChange = {
                        wifiOnly = it
                        prefs.onlinePlaylistDownloadWifiOnly = it
                    },
                )
            }
            Spacer(Modifier.height(8.dp))
            val downloaded = tracks.count { com.luckylearning.windtone.data.DownloadedIndex.isDownloaded(context, it.stableKey) }
            Text(
                stringResource(R.string.dl_offline_count, downloaded) + " / " + tracks.size,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (task != null) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { task.overallProgress },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.dl_progress, task.completed, task.total, task.failed),
                    style = MaterialTheme.typography.labelMedium,
                )
                if (task.currentTitle.isNotBlank() && task.state == PlaylistDownloadManager.State.RUNNING) {
                    Text(
                        stringResource(R.string.dl_current, task.currentTitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                when (task.state) {
                    PlaylistDownloadManager.State.COMPLETED -> Text(
                        stringResource(R.string.dl_completed),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    PlaylistDownloadManager.State.CANCELED -> Text(
                        stringResource(R.string.dl_canceled),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    PlaylistDownloadManager.State.FAILED -> task.error?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    PlaylistDownloadManager.State.RUNNING -> Unit
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (task?.state == PlaylistDownloadManager.State.RUNNING) {
                    TextButton(onClick = { PlaylistDownloadManager.cancel(sheet.key) }) {
                        Text(stringResource(R.string.dl_cancel))
                    }
                } else {
                    if (task != null) {
                        TextButton(onClick = { PlaylistDownloadManager.dismiss(sheet.key) }) {
                            Text(stringResource(R.string.dl_dismiss))
                        }
                    }
                    if (task?.state == PlaylistDownloadManager.State.FAILED) {
                        TextButton(onClick = { PlaylistDownloadManager.retry(context, sheet.key) }) {
                            Text(stringResource(R.string.dl_retry))
                        }
                    }
                    TextButton(
                        onClick = {
                            prefs.onlineQuality = quality.id
                            prefs.onlinePlaylistDownloadWifiOnly = wifiOnly
                            treeUri = prefs.onlineSaveDirectoryUri
                            PlaylistDownloadManager.start(
                                context = context,
                                sheet = sheet,
                                tracks = tracks,
                                treeUri = prefs.onlineSaveDirectoryUri,
                                wifiOnly = wifiOnly,
                                quality = quality,
                            )
                        },
                        enabled = tracks.isNotEmpty() && treeUri.isNotBlank() &&
                            task?.state != PlaylistDownloadManager.State.RUNNING,
                    ) {
                        Text(
                            if (task == null) stringResource(R.string.dl_start, tracks.size)
                            else stringResource(R.string.dl_retry),
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onOpenDownloadManager != null) {
                    TextButton(onClick = {
                        onDismiss()
                        onOpenDownloadManager()
                    }) {
                        Text(stringResource(R.string.download_manager_title))
                    }
                } else {
                    Spacer(Modifier)
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.dl_close))
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
