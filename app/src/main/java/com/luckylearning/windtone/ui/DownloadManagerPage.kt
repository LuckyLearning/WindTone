package com.luckylearning.windtone.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.DownloadedIndex
import com.luckylearning.windtone.data.DownloadedSongs
import com.luckylearning.windtone.data.DownloadsBus
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.data.formatByteSize
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.treeDisplayName
import com.luckylearning.windtone.playback.PlaylistDownloadManager
import com.luckylearning.windtone.ui.theme.adaptiveDensity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** 下载管理顶部两页：与主流音乐 App 一致，默认看「已下载」，有任务时自动落到「下载中」。 */
private enum class DmTab { DOWNLOADED, ACTIVE }

/**
 * 下载管理（v1.3.77，按主流音乐 App 的下载管理组织）。
 *
 * 参考主流音乐 App 的下载页结构：
 *  - 顶部「已下载 / 下载中」两页带计数，默认看已下载（有进行中 / 失败任务时自动落下载中）；
 *  - 已下载页：播放全部、搜索已下载歌曲、长按或「管理」进多选批量删除；
 *    每行封面 + 歌名 + 格式角标（FLAC / MP3…）+ 歌手 / 专辑 / 时长 / 大小，右侧更多菜单删本地文件；
 *  - 下载中页：任务进度、当前曲目、失败原因、取消 / 重试 / 清除与「全部取消」，底部保留仅 Wi-Fi 开关；
 *  - 目录行常驻顶部：显示下载目录、已下载首数与占用，点一下即可选择 / 更改目录；右上角进下载设置。
 *
 * 任务来自 [PlaylistDownloadManager.tasks]（歌单整单下载与播放页单曲下载共用同一队列），
 * 已下载列表来自下载目录扫描 [DownloadedSongs.load]，两者都通过 [DownloadsBus] 联动刷新。
 */
@Composable
internal fun DownloadManagerPage(
    onClose: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onPlay: (List<Song>, Int) -> Unit = { _, _ -> },
) {
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val prefs = remember { Prefs(app) }
    val density = adaptiveDensity()
    val scheme = MaterialTheme.colorScheme

    var treeUri by remember { mutableStateOf(prefs.onlineSaveDirectoryUri) }
    var wifiOnly by remember { mutableStateOf(prefs.onlinePlaylistDownloadWifiOnly) }
    var downloaded by remember { mutableStateOf<List<Song>>(emptyList()) }
    var usageBytes by remember { mutableLongStateOf(0L) }

    var tab by remember {
        val activeAtOpen = PlaylistDownloadManager.tasks.value.values.any {
            it.state != PlaylistDownloadManager.State.COMPLETED
        }
        mutableStateOf(if (activeAtOpen) DmTab.ACTIVE else DmTab.DOWNLOADED)
    }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var pendingDelete by remember { mutableStateOf<List<Song>>(emptyList()) }

    val tasks by PlaylistDownloadManager.tasks.collectAsState()
    val changes by DownloadsBus.changes.collectAsState()

    val dirPermissionOk = treeUri.isNotBlank() && app.contentResolver.persistedUriPermissions.any {
        it.uri.toString() == treeUri && it.isWritePermission
    }

    BackHandler {
        if (selecting) {
            selecting = false
            selected = emptySet()
        } else {
            onClose()
        }
    }

    // 选目录：与设置页同一套 SAF 持久授权流程
    val pickDir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val granted = runCatching {
            app.contentResolver.takePersistableUriPermission(uri, flags)
        }.isSuccess
        if (!granted) {
            postNotice(AppStrings.s(R.string.online_save_directory_pick_failed))
            return@rememberLauncherForActivityResult
        }
        val previous = treeUri
        if (previous.isNotBlank() && previous != uri.toString()) {
            runCatching {
                app.contentResolver.releasePersistableUriPermission(Uri.parse(previous), flags)
            }
        }
        treeUri = uri.toString()
        prefs.onlineSaveDirectoryUri = treeUri
        DownloadedSongs.invalidate()
        DownloadsBus.notifyChanged()
    }

    // 刷新时机：目录变化 / 有文件落盘或删除（DownloadsBus）/ 任务从运行转为结束（runningCount 变化）
    val runningCount = tasks.values.count { it.state == PlaylistDownloadManager.State.RUNNING }
    LaunchedEffect(treeUri, changes, runningCount) {
        downloaded = withContext(Dispatchers.IO) {
            if (treeUri.isBlank()) emptyList()
            else runCatching { DownloadedSongs.load(app, treeUri) }.getOrDefault(emptyList())
        }
        usageBytes = withContext(Dispatchers.IO) {
            if (treeUri.isBlank()) 0L
            else runCatching { PlaylistDownloadManager.directoryUsageBytes(app, treeUri) }.getOrDefault(0L)
        }
    }

    val filtered = remember(downloaded, query) { filterDownloadedSongs(downloaded, query) }
    val activeTasks = remember(tasks) {
        tasks.values
            .filter { it.state != PlaylistDownloadManager.State.COMPLETED }
            .sortedWith(
                compareBy<PlaylistDownloadManager.Task> { it.state != PlaylistDownloadManager.State.RUNNING }
                    .thenByDescending { it.updatedAt },
            )
    }

    val deleteFailedNotice = stringResource(R.string.dm_delete_failed)
    fun deleteSongs(songs: List<Song>) {
        if (songs.isEmpty()) return
        scope.launch {
            val removed = withContext(Dispatchers.IO) {
                var n = 0
                for (song in songs) {
                    val key = DownloadedIndex.keyForLocalUri(app, song.uri.toString())
                    val r = if (key != null) DownloadedIndex.removeDownloaded(app, setOf(key)) else 0
                    if (r > 0) {
                        n += r
                    } else if (DownloadedIndex.deleteLocalDocument(app, song.uri.toString())) {
                        n += 1
                    }
                }
                n
            }
            DownloadedSongs.invalidate()
            DownloadsBus.notifyChanged()
            postNotice(if (removed > 0) AppStrings.s(R.string.dm_deleted_n, removed) else deleteFailedNotice)
            selecting = false
            selected = emptySet()
        }
    }

    Surface(color = scheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            // ------------------------------------------------ 顶栏
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
            ) {
                IconButton(onClick = onClose) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = scheme.onBackground,
                    )
                }
                Text(
                    stringResource(R.string.download_manager_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        AppIcons.Tune,
                        contentDescription = stringResource(R.string.dm_open_settings),
                        tint = scheme.onSurfaceVariant,
                    )
                }
            }

            // ------------------------------------------------ 下载目录（常驻）
            DirectoryRow(
                treeUri = treeUri,
                permissionOk = dirPermissionOk,
                downloadedCount = downloaded.size,
                usageBytes = usageBytes,
                onClick = { pickDir.launch(null) },
                modifier = Modifier.padding(horizontal = 14.dp).padding(top = 2.dp, bottom = 6.dp),
            )

            // ------------------------------------------------ 已下载 / 下载中
            DmTabRow(
                selected = tab,
                downloadedCount = downloaded.size,
                activeCount = activeTasks.size,
                onSelect = { next ->
                    if (next != tab) {
                        tab = next
                        selecting = false
                        selected = emptySet()
                    }
                },
            )

            Box(Modifier.fillMaxSize().weight(1f)) {
                when (tab) {
                    DmTab.DOWNLOADED -> LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = density.contentMaxWidth)
                            .align(Alignment.TopCenter),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 24.dp),
                    ) {
                        item(key = "bar") {
                            if (selecting) {
                                SelectionBar(
                                    selectedCount = selected.size,
                                    deleteEnabled = selected.isNotEmpty(),
                                    onSelectAll = { selected = filtered.mapTo(LinkedHashSet()) { it.stableKey } },
                                    onDelete = {
                                        val chosen = downloaded.filter { it.stableKey in selected }
                                        if (chosen.isNotEmpty()) pendingDelete = chosen
                                    },
                                    onDone = {
                                        selecting = false
                                        selected = emptySet()
                                    },
                                )
                            } else {
                                ActionBar(
                                    playEnabled = filtered.isNotEmpty(),
                                    searchOpen = searchOpen,
                                    manageEnabled = downloaded.isNotEmpty(),
                                    onPlayAll = { if (filtered.isNotEmpty()) onPlay(filtered, 0) },
                                    onToggleSearch = {
                                        searchOpen = !searchOpen
                                        if (!searchOpen) query = ""
                                    },
                                    onManage = {
                                        selecting = true
                                        selected = emptySet()
                                    },
                                )
                            }
                        }
                        if (searchOpen && !selecting) {
                            item(key = "search") {
                                OutlinedTextField(
                                    value = query,
                                    onValueChange = { query = it },
                                    placeholder = { Text(stringResource(R.string.dm_search_hint)) },
                                    singleLine = true,
                                    leadingIcon = {
                                        Icon(Icons.Filled.Search, contentDescription = null)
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
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        when {
                            downloaded.isEmpty() -> item(key = "empty") {
                                DownloadEmptyState(
                                    title = stringResource(R.string.dm_downloaded_empty_title),
                                    hint = stringResource(R.string.dm_downloaded_empty_hint),
                                )
                            }
                            filtered.isEmpty() -> item(key = "empty-search") {
                                Text(
                                    stringResource(R.string.dm_search_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = scheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 44.dp),
                                )
                            }
                            else -> itemsIndexed(
                                filtered,
                                key = { _, song -> "dl:${song.stableKey}" },
                            ) { index, song ->
                                DownloadedSongRow(
                                    song = song,
                                    selecting = selecting,
                                    selected = song.stableKey in selected,
                                    onPlay = { onPlay(filtered, index) },
                                    onLongSelect = {
                                        selecting = true
                                        selected = setOf(song.stableKey)
                                    },
                                    onToggleSelect = {
                                        selected = if (song.stableKey in selected) {
                                            selected - song.stableKey
                                        } else {
                                            selected + song.stableKey
                                        }
                                    },
                                    onDelete = { pendingDelete = listOf(song) },
                                )
                            }
                        }
                    }

                    DmTab.ACTIVE -> LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = density.contentMaxWidth)
                            .align(Alignment.TopCenter),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 24.dp),
                    ) {
                        item(key = "active-head") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    stringResource(R.string.dm_tasks_title),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = scheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                if (runningCount > 0) {
                                    TextButton(
                                        onClick = {
                                            activeTasks
                                                .filter { it.state == PlaylistDownloadManager.State.RUNNING }
                                                .forEach { PlaylistDownloadManager.cancel(it.sheetKey) }
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    ) {
                                        Text(stringResource(R.string.dm_cancel_all))
                                    }
                                }
                            }
                        }
                        if (activeTasks.isEmpty()) {
                            item(key = "active-empty") {
                                DownloadEmptyState(
                                    title = stringResource(R.string.dm_tasks_empty),
                                    hint = stringResource(R.string.dm_active_empty_hint),
                                )
                            }
                        } else {
                            activeTasks.forEach { task ->
                                item(key = "task:${task.sheetKey}") {
                                    DownloadTaskCard(
                                        task = task,
                                        retryable = PlaylistDownloadManager.canRetry(task.sheetKey),
                                        onCancel = { PlaylistDownloadManager.cancel(task.sheetKey) },
                                        onRetry = { PlaylistDownloadManager.retry(app, task.sheetKey) },
                                        onDismiss = { PlaylistDownloadManager.dismiss(task.sheetKey) },
                                    )
                                }
                                // 与「已下载」同款的歌曲卡片列表：逐首展示状态与当前曲下载进度，
                                // 已完成的自动收起（已在已下载页可见），列表焦点留在进行中 / 等待中的曲目上。
                                val visibleTracks = task.tracks.filter { track ->
                                    task.items[track.stableKey]?.state != PlaylistDownloadManager.ItemState.DONE
                                }
                                itemsIndexed(
                                    visibleTracks,
                                    key = { _, track -> "task-track:${task.sheetKey}:${track.stableKey}" },
                                    contentType = { _, _ -> "track" },
                                ) { _, track ->
                                    DownloadTrackCard(
                                        track = track,
                                        progress = task.items[track.stableKey]
                                            ?: PlaylistDownloadManager.ItemProgress(),
                                        taskState = task.state,
                                        fallbackQuality = task.quality,
                                    )
                                }
                            }
                        }
                        item(key = "wifi") {
                            WifiSwitchCard(
                                wifiOnly = wifiOnly,
                                onChange = {
                                    wifiOnly = it
                                    prefs.onlinePlaylistDownloadWifiOnly = it
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (pendingDelete.isNotEmpty()) {
        val many = pendingDelete.size > 1
        AppDialog(
            onDismissRequest = { pendingDelete = emptyList() },
            title = { Text(stringResource(R.string.dm_delete_title)) },
            text = {
                Text(
                    if (many) {
                        stringResource(R.string.dm_delete_text_many, pendingDelete.size)
                    } else {
                        stringResource(R.string.dm_delete_text, pendingDelete.first().title)
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val songs = pendingDelete
                    pendingDelete = emptyList()
                    deleteSongs(songs)
                }) {
                    Text(stringResource(R.string.dm_delete_confirm), color = scheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = emptyList() }) {
                    Text(stringResource(R.string.dm_cancel))
                }
            },
        )
    }
}

// ---------------------------------------------------------------- 顶部区域

@Composable
private fun DirectoryRow(
    treeUri: String,
    permissionOk: Boolean,
    downloadedCount: Int,
    usageBytes: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    LxCard(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
        modifier = modifier,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                AppIcons.Folder,
                contentDescription = stringResource(R.string.dm_dir_title),
                tint = scheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                if (treeUri.isBlank()) {
                    Text(
                        stringResource(R.string.dm_dir_unset),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        stringResource(R.string.dm_dir_unset_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Text(
                        treeDisplayName(treeUri),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!permissionOk) {
                        Text(
                            stringResource(R.string.dm_permission_missing),
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.error,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        stringResource(R.string.dm_summary_count, downloadedCount, formatByteSize(usageBytes)),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(if (treeUri.isBlank()) R.string.dm_pick_dir else R.string.dm_change_dir),
                style = MaterialTheme.typography.labelMedium,
                color = scheme.primary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun DmTabRow(
    selected: DmTab,
    downloadedCount: Int,
    activeCount: Int,
    onSelect: (DmTab) -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
        DmTabItem(
            label = stringResource(R.string.dm_tab_downloaded),
            count = downloadedCount,
            selected = selected == DmTab.DOWNLOADED,
            onClick = { onSelect(DmTab.DOWNLOADED) },
            modifier = Modifier.weight(1f).testTag("dm-tab-downloaded"),
        )
        DmTabItem(
            label = stringResource(R.string.dm_tab_active),
            count = activeCount,
            selected = selected == DmTab.ACTIVE,
            onClick = { onSelect(DmTab.ACTIVE) },
            modifier = Modifier.weight(1f).testTag("dm-tab-active"),
        )
    }
}

@Composable
private fun DmTabItem(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.clickable(onClick = onClick).padding(top = 8.dp),
    ) {
        Text(
            text = if (count > 0) "$label $count" else label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) scheme.primary else scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .width(if (selected) 28.dp else 0.dp)
                .height(2.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (selected) scheme.primary else Color.Transparent),
        )
        Spacer(Modifier.height(2.dp))
    }
}

// ---------------------------------------------------------------- 已下载页操作条

@Composable
private fun ActionBar(
    playEnabled: Boolean,
    searchOpen: Boolean,
    manageEnabled: Boolean,
    onPlayAll: () -> Unit,
    onToggleSearch: () -> Unit,
    onManage: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        TextButton(
            onClick = onPlayAll,
            enabled = playEnabled,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Icon(
                Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = if (playEnabled) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.dm_play_all))
        }
        Spacer(Modifier.weight(1f))
        IconButton(
            onClick = onToggleSearch,
            enabled = manageEnabled,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                if (searchOpen) Icons.Filled.Close else Icons.Filled.Search,
                contentDescription = stringResource(R.string.dm_search_hint),
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        TextButton(
            onClick = onManage,
            enabled = manageEnabled,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Text(stringResource(R.string.dm_manage))
        }
    }
}

@Composable
private fun SelectionBar(
    selectedCount: Int,
    deleteEnabled: Boolean,
    onSelectAll: () -> Unit,
    onDelete: () -> Unit,
    onDone: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val compact = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.dm_select_count, selectedCount),
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onSelectAll, contentPadding = compact) {
            Text(stringResource(R.string.dm_select_all), maxLines = 1)
        }
        TextButton(onClick = onDelete, enabled = deleteEnabled, contentPadding = compact) {
            Text(
                stringResource(R.string.dm_select_delete),
                color = if (deleteEnabled) scheme.error else scheme.onSurfaceVariant.copy(alpha = 0.5f),
                maxLines = 1,
            )
        }
        TextButton(onClick = onDone, contentPadding = compact) {
            Text(stringResource(R.string.dm_select_done), maxLines = 1)
        }
    }
}

// ---------------------------------------------------------------- 已下载行

@Composable
private fun DownloadedSongRow(
    song: Song,
    selecting: Boolean,
    selected: Boolean,
    onPlay: () -> Unit,
    onLongSelect: () -> Unit,
    onToggleSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember(song.stableKey) { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    Box {
        LxCard(
            onClick = if (selecting) onToggleSelect else onPlay,
            onLongClick = if (selecting) null else onLongSelect,
            color = if (selected) scheme.surfaceContainerHigh else scheme.surfaceContainerLow,
            contentPadding = PaddingValues(
                start = if (selecting) 2.dp else 10.dp,
                end = 2.dp,
                top = 7.dp,
                bottom = 7.dp,
            ),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selecting) {
                    Checkbox(checked = selected, onCheckedChange = null)
                }
                CoverArt(song = song, size = 46.dp, cornerRadius = 10.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            song.title,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        val codec = codecLabelOf(song)
                        if (codec != null) {
                            Spacer(Modifier.width(6.dp))
                            CodecBadge(codec)
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    val subtitle = buildList {
                        add(song.artistOrUnknown)
                        song.album?.takeIf { it.isNotBlank() && it != "<unknown>" && it != "null" }?.let { add(it) }
                        if (song.durationMs > 0) add(formatDuration(song.durationMs))
                        if (song.sizeBytes > 0) add(formatByteSize(song.sizeBytes))
                    }.joinToString(" · ")
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!selecting) {
                    IconButton(
                        onClick = { menu = true },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.dm_more),
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
        AppMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.dm_action_delete)) },
                onClick = {
                    menu = false
                    onDelete()
                },
            )
        }
    }
}

@Composable
private fun CodecBadge(text: String) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = scheme.primary,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(scheme.primary.copy(alpha = 0.12f))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

// ---------------------------------------------------------------- 下载中：任务卡与 Wi-Fi

@Composable
private fun DownloadTaskCard(
    task: PlaylistDownloadManager.Task,
    retryable: Boolean,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val running = task.state == PlaylistDownloadManager.State.RUNNING
    val compactPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
    LxCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                task.title.ifBlank { stringResource(R.string.download_manager_title) },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (task.quality.isNotBlank()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    task.quality.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.primary,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { task.overallProgress },
            modifier = Modifier.fillMaxWidth(),
            color = when (task.state) {
                PlaylistDownloadManager.State.RUNNING, PlaylistDownloadManager.State.COMPLETED -> scheme.primary
                PlaylistDownloadManager.State.FAILED -> scheme.error
                PlaylistDownloadManager.State.CANCELED -> scheme.outline
            },
            trackColor = scheme.surfaceContainerHighest,
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(
                    when (task.state) {
                        PlaylistDownloadManager.State.RUNNING -> R.string.dm_task_running
                        PlaylistDownloadManager.State.COMPLETED -> R.string.dm_task_completed
                        PlaylistDownloadManager.State.CANCELED -> R.string.dm_task_canceled
                        PlaylistDownloadManager.State.FAILED -> R.string.dm_task_failed
                    },
                ),
                style = MaterialTheme.typography.labelMedium,
                color = when (task.state) {
                    PlaylistDownloadManager.State.RUNNING, PlaylistDownloadManager.State.COMPLETED -> scheme.primary
                    PlaylistDownloadManager.State.FAILED -> scheme.error
                    PlaylistDownloadManager.State.CANCELED -> scheme.onSurfaceVariant
                },
            )
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.dm_task_counts, task.completed, task.total, task.failed),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            when {
                running -> TextButton(onClick = onCancel, contentPadding = compactPadding) {
                    Text(stringResource(R.string.dm_action_cancel))
                }
                task.state == PlaylistDownloadManager.State.COMPLETED -> TextButton(
                    onClick = onDismiss,
                    contentPadding = compactPadding,
                ) {
                    Text(stringResource(R.string.dm_action_clear))
                }
                else -> {
                    if (retryable) {
                        TextButton(onClick = onRetry, contentPadding = compactPadding) {
                            Text(stringResource(R.string.dm_action_retry))
                        }
                    }
                    TextButton(onClick = onDismiss, contentPadding = compactPadding) {
                        Text(stringResource(R.string.dm_action_clear))
                    }
                }
            }
        }
        if (running && task.currentTitle.isNotBlank()) {
            Text(
                stringResource(R.string.dm_task_current, task.currentTitle),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!running && task.state == PlaylistDownloadManager.State.FAILED && !task.error.isNullOrBlank()) {
            Text(
                task.error,
                style = MaterialTheme.typography.labelSmall,
                color = scheme.error,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 下载中页的逐首歌曲卡片（对齐「已下载」列表的卡片样式）。
 *
 * 参考主流音乐 App 下载页：封面 + 歌名 + 音质角标 + 歌手/时长，右侧给出当前状态；
 * 正在下载的那一首高亮并在卡片底部画一条实时进度条 + 百分比，等待/失败/已完成都有明确标识。
 */
@Composable
internal fun DownloadTrackCard(
    track: OnlineTrack,
    progress: PlaylistDownloadManager.ItemProgress,
    taskState: PlaylistDownloadManager.State,
    fallbackQuality: String,
) {
    val scheme = MaterialTheme.colorScheme
    val running = progress.state == PlaylistDownloadManager.ItemState.RUNNING
    val percent = (progress.progress * 100f).roundToInt().coerceIn(0, 100)
    val statusText = when (progress.state) {
        PlaylistDownloadManager.ItemState.RUNNING -> stringResource(R.string.dm_item_running, percent)
        PlaylistDownloadManager.ItemState.DONE -> stringResource(R.string.dm_item_done)
        PlaylistDownloadManager.ItemState.FAILED -> stringResource(R.string.dm_item_failed)
        PlaylistDownloadManager.ItemState.PENDING -> stringResource(
            if (taskState == PlaylistDownloadManager.State.CANCELED) R.string.dm_item_canceled
            else R.string.dm_item_pending,
        )
    }
    val statusColor = when (progress.state) {
        PlaylistDownloadManager.ItemState.RUNNING,
        PlaylistDownloadManager.ItemState.DONE -> scheme.primary
        PlaylistDownloadManager.ItemState.FAILED -> scheme.error
        PlaylistDownloadManager.ItemState.PENDING -> scheme.onSurfaceVariant
    }
    val badge = progress.quality.ifBlank { fallbackQuality }
        .takeIf { it.isNotBlank() }?.uppercase()

    LxCard(
        color = if (running) scheme.primaryContainer.copy(alpha = 0.45f) else scheme.surfaceContainerLow,
        contentPadding = PaddingValues(start = 10.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LxTrackCover(
                track = track,
                targetPx = COVER_PX,
                modifier = Modifier.size(46.dp),
                shape = RoundedCornerShape(10.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        track.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (running) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (running) scheme.primary else scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (badge != null) {
                        Spacer(Modifier.width(6.dp))
                        CodecBadge(badge)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        listOf(track.displayArtist, formatDuration(track.durationMs))
                            .filter { it.isNotBlank() && it != "--:--" }
                            .joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        maxLines = 1,
                    )
                }
                if (running) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { progress.progress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = scheme.primary,
                        trackColor = scheme.surfaceContainerHighest,
                    )
                }
            }
        }
    }
}

@Composable
private fun WifiSwitchCard(
    wifiOnly: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    LxCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                Text(stringResource(R.string.dm_wifi_title), style = MaterialTheme.typography.bodyMedium)
                Text(
                    stringResource(R.string.online_download_wifi_sub),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            Switch(checked = wifiOnly, onCheckedChange = onChange)
        }
    }
}

@Composable
private fun DownloadEmptyState(title: String, hint: String) {
    val scheme = MaterialTheme.colorScheme
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 24.dp),
    ) {
        Icon(
            AppIcons.Download,
            contentDescription = null,
            tint = scheme.onSurfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(44.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            title,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            hint,
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

// ---------------------------------------------------------------- 纯函数（可单测）

/** 已下载歌曲按关键词过滤（歌名 / 歌手 / 专辑 / 文件名，忽略大小写）。 */
internal fun filterDownloadedSongs(songs: List<Song>, query: String): List<Song> {
    val q = query.trim()
    if (q.isEmpty()) return songs
    return songs.filter { s ->
        s.title.contains(q, ignoreCase = true) ||
            s.artist.orEmpty().contains(q, ignoreCase = true) ||
            s.album.orEmpty().contains(q, ignoreCase = true) ||
            s.displayName.contains(q, ignoreCase = true)
    }
}

/** 已下载文件的格式角标（取扩展名大写，如 FLAC / MP3 / M4A）；没扩展名或过长返回 null。 */
internal fun codecLabelOf(song: Song): String? {
    val ext = song.displayName.substringAfterLast('.', "").trim().uppercase()
    return ext.takeIf { it.isNotEmpty() && it.length <= 5 }
}
