package com.luckylearning.windtone.ui

import androidx.compose.ui.res.stringResource
import com.luckylearning.windtone.R

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.data.DownloadedSongs
import com.luckylearning.windtone.data.DownloadsBus
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.data.SettingsDefaults
import com.luckylearning.windtone.data.formatByteSize
import com.luckylearning.windtone.data.treeDisplayName
import com.luckylearning.windtone.data.online.BuiltInSearch
import com.luckylearning.windtone.data.online.OnlineDiscoverConfig
import com.luckylearning.windtone.data.online.source.Quality
import com.luckylearning.windtone.playback.OnlineMediaCache

@Composable
internal fun SettingsOnlinePage(
    onOpenSources: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
) {
    val context = LocalContext.current
    var limit by remember { mutableLongStateOf(OnlineMediaCache.limitBytes(context)) }
    var used by remember { mutableLongStateOf(OnlineMediaCache.sizeBytes(context)) }
    var pickingLimit by remember { mutableStateOf(false) }
    val prefs = remember { Prefs(context) }
    var prefetch by remember { mutableStateOf(prefs.onlineCachePrefetch) }
    var parallel by remember { mutableStateOf(prefs.onlineParallelDownload) }
    var saving by remember { mutableStateOf(prefs.onlineSaveToDirectory) }
    var saveDir by remember { mutableStateOf(prefs.onlineSaveDirectoryUri) }
    var autoUpdate by remember { mutableStateOf(prefs.onlineAutoUpdateSubscriptions) }
    var autoUpdateWifi by remember { mutableStateOf(prefs.onlineAutoUpdateWifiOnly) }
    var downloadWifi by remember { mutableStateOf(prefs.onlinePlaylistDownloadWifiOnly) }
    val saveDirLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val granted = runCatching {
            context.contentResolver.takePersistableUriPermission(uri, flags)
        }.isSuccess
        if (!granted) {
            postNotice(AppStrings.s(R.string.online_save_directory_pick_failed))
            return@rememberLauncherForActivityResult
        }
        val previous = saveDir
        if (previous.isNotBlank() && previous != uri.toString()) {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    android.net.Uri.parse(previous),
                    flags,
                )
            }
        }
        saveDir = uri.toString()
        prefs.onlineSaveDirectoryUri = saveDir
        DownloadedSongs.invalidate()
        DownloadsBus.notifyChanged()
    }
    val saveDirPermissionOk = saveDir.isNotBlank() && context.contentResolver.persistedUriPermissions.any {
        it.uri.toString() == saveDir && it.isWritePermission
    }

    // 音源模式开关已移除：本地与在线融合后，「从哪来」只是曲目的属性，
    // 不再有一个全局开关把界面切成三个平行世界。

    // 在线音质：只决定取址的**起点档位**，取不到仍会逐级下降，所以选高档位不会「播不了」。
    var quality by remember { mutableStateOf(prefs.onlineQuality) }
    var qualityExpanded by remember { mutableStateOf(false) }
    SectionTitle(stringResource(R.string.online_quality_title))
    PickerField(
        label = stringResource(R.string.online_quality_subtitle),
        value = qualityLabel(quality),
        expanded = qualityExpanded,
        onExpandChange = { qualityExpanded = it },
        options = listOf("") + Quality.BY_QUALITY.map { it.id },
        optionLabel = { qualityLabel(it) },
        onSelect = {
            quality = it
            prefs.onlineQuality = it
            qualityExpanded = false
        },
    )
    if (quality != SettingsDefaults.ONLINE_QUALITY) {
        TextButton(onClick = {
            quality = SettingsDefaults.ONLINE_QUALITY
            prefs.onlineQuality = SettingsDefaults.ONLINE_QUALITY
        }) { Text(stringResource(R.string.default_label)) }
    }

    // 在线歌单 / 排行榜默认平台：首页热门歌单与榜单槽位、歌单页与榜单页的初始平台。
    // 选择后立即广播给在线域 ViewModel 重新加载；页内仍可临时切换查看其他平台。
    val discoverPlatforms = remember { BuiltInSearch.SOURCES }
    var discoverSource by remember { mutableStateOf(prefs.onlineDiscoverSource) }
    ChoiceRow(
        title = stringResource(R.string.online_discover_source_title),
        subtitle = stringResource(R.string.online_discover_source_sub),
        options = discoverPlatforms.map { BuiltInSearch.SOURCE_NAMES[it] ?: it },
        selectedIndex = discoverPlatforms.indexOf(discoverSource).coerceAtLeast(0),
        onSelect = { index ->
            discoverPlatforms.getOrNull(index)?.let { picked ->
                discoverSource = picked
                prefs.onlineDiscoverSource = picked
                OnlineDiscoverConfig.publish(picked)
            }
        },
        onReset = resetAction(discoverSource != SettingsDefaults.ONLINE_DISCOVER_SOURCE) {
            discoverSource = SettingsDefaults.ONLINE_DISCOVER_SOURCE
            prefs.onlineDiscoverSource = SettingsDefaults.ONLINE_DISCOVER_SOURCE
            OnlineDiscoverConfig.publish(SettingsDefaults.ONLINE_DISCOVER_SOURCE)
        },
    )

    SectionTitle(stringResource(R.string.sources))
    // 音源管理的唯一入口（2026-12-08 用户拍板）：导航里不再单列，统一从这里进。
    ActionRow(
        title = stringResource(R.string.online_manage_sources),
        subtitle = stringResource(R.string.online_open_sources),
        onClick = onOpenSources,
        chevron = true,
    )
    SectionTitle(stringResource(R.string.playback_cache))
    Text(
        stringResource(R.string.used, formatByteSize(used)),
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(bottom = 8.dp),
    )
    LinearProgressIndicator(
        progress = { if (limit <= 0L) 0f else (used.toFloat() / limit).coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
    )
    ActionRow(
        title = stringResource(R.string.cache_limit),
        subtitle = stringResource(R.string.replays_read_the_downloaded_part),
        trailing = cacheStepLabel(limit),
        chevron = true,
        onReset = if (limit != OnlineMediaCache.MAX_BYTES) {
            {
                OnlineMediaCache.setLimitBytes(context, OnlineMediaCache.MAX_BYTES)
                limit = OnlineMediaCache.limitBytes(context)
                used = OnlineMediaCache.sizeBytes(context)
            }
        } else {
            null
        },
        onClick = { pickingLimit = true },
    )
    ActionRow(
        title = stringResource(R.string.clear_cache),
        subtitle = stringResource(R.string.cleared_played_songs_will_be),
        onClick = {
            val ok = OnlineMediaCache.clear(context)
            used = OnlineMediaCache.sizeBytes(context)
            postNotice(if (ok) AppStrings.s(R.string.online_cache_cleared) else AppStrings.s(R.string.nothing_to_clear))
        },
    )
    SwitchRow(
        title = stringResource(R.string.online_cache_prefetch),
        subtitle = stringResource(R.string.online_cache_prefetch_sub),
        checked = prefetch,
        onCheckedChange = {
            prefetch = it
            prefs.onlineCachePrefetch = it
        },
        onReset = resetAction(prefetch != SettingsDefaults.ONLINE_CACHE_PREFETCH) {
            prefetch = SettingsDefaults.ONLINE_CACHE_PREFETCH
            prefs.onlineCachePrefetch = SettingsDefaults.ONLINE_CACHE_PREFETCH
        },
    )
    SwitchRow(
        title = stringResource(R.string.online_parallel_download),
        subtitle = stringResource(R.string.online_parallel_download_sub),
        checked = parallel,
        onCheckedChange = {
            parallel = it
            prefs.onlineParallelDownload = it
        },
        onReset = resetAction(parallel != SettingsDefaults.ONLINE_PARALLEL_DOWNLOAD) {
            parallel = SettingsDefaults.ONLINE_PARALLEL_DOWNLOAD
            prefs.onlineParallelDownload = SettingsDefaults.ONLINE_PARALLEL_DOWNLOAD
        },
    )

    SectionTitle(stringResource(R.string.download_manager_title))
    ActionRow(
        title = stringResource(R.string.download_manager_title),
        subtitle = stringResource(R.string.download_manager_sub),
        onClick = onOpenDownloads,
        chevron = true,
    )
    ActionRow(
        title = stringResource(R.string.online_save_directory),
        subtitle = when {
            saveDir.isBlank() -> stringResource(R.string.online_save_directory_sub)
            !saveDirPermissionOk -> stringResource(R.string.online_save_directory_no_permission)
            else -> stringResource(R.string.online_save_directory_picked, treeDisplayName(saveDir))
        },
        trailing = if (saveDir.isBlank()) stringResource(R.string.online_save_directory_not_set) else null,
        chevron = true,
        onReset = if (saveDir.isNotBlank() || saving) {
            {
                if (saveDir.isNotBlank()) {
                    runCatching {
                        context.contentResolver.releasePersistableUriPermission(
                            android.net.Uri.parse(saveDir),
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                        )
                    }
                }
                saveDir = SettingsDefaults.ONLINE_SAVE_DIRECTORY_URI
                prefs.onlineSaveDirectoryUri = saveDir
                saving = SettingsDefaults.ONLINE_SAVE_TO_DIRECTORY
                prefs.onlineSaveToDirectory = saving
                DownloadedSongs.invalidate()
                DownloadsBus.notifyChanged()
            }
        } else {
            null
        },
        onClick = { saveDirLauncher.launch(null) },
    )
    SwitchRow(
        title = stringResource(R.string.online_save_to_directory),
        subtitle = stringResource(R.string.online_save_to_directory_sub),
        checked = saving && saveDirPermissionOk,
        onCheckedChange = {
            if (it && !saveDirPermissionOk) {
                postNotice(AppStrings.s(R.string.online_save_directory_no_permission))
            }
            saving = it
            prefs.onlineSaveToDirectory = it
        },
        onReset = resetAction(saving != SettingsDefaults.ONLINE_SAVE_TO_DIRECTORY) {
            saving = SettingsDefaults.ONLINE_SAVE_TO_DIRECTORY
            prefs.onlineSaveToDirectory = saving
        },
    )

    SwitchRow(
        title = stringResource(R.string.online_auto_update_title),
        subtitle = stringResource(R.string.online_auto_update_sub),
        checked = autoUpdate,
        onCheckedChange = {
            autoUpdate = it
            prefs.onlineAutoUpdateSubscriptions = it
        },
        onReset = resetAction(autoUpdate != SettingsDefaults.ONLINE_AUTO_UPDATE_SUBSCRIPTIONS) {
            autoUpdate = SettingsDefaults.ONLINE_AUTO_UPDATE_SUBSCRIPTIONS
            prefs.onlineAutoUpdateSubscriptions = autoUpdate
        },
    )
    SwitchRow(
        title = stringResource(R.string.online_auto_update_wifi_title),
        subtitle = stringResource(R.string.online_auto_update_wifi_sub),
        checked = autoUpdateWifi,
        onCheckedChange = {
            autoUpdateWifi = it
            prefs.onlineAutoUpdateWifiOnly = it
        },
        onReset = resetAction(autoUpdateWifi != SettingsDefaults.ONLINE_AUTO_UPDATE_WIFI_ONLY) {
            autoUpdateWifi = SettingsDefaults.ONLINE_AUTO_UPDATE_WIFI_ONLY
            prefs.onlineAutoUpdateWifiOnly = autoUpdateWifi
        },
    )
    SwitchRow(
        title = stringResource(R.string.online_download_wifi_title),
        subtitle = stringResource(R.string.online_download_wifi_sub),
        checked = downloadWifi,
        onCheckedChange = {
            downloadWifi = it
            prefs.onlinePlaylistDownloadWifiOnly = it
        },
        onReset = resetAction(downloadWifi != SettingsDefaults.ONLINE_PLAYLIST_DOWNLOAD_WIFI_ONLY) {
            downloadWifi = SettingsDefaults.ONLINE_PLAYLIST_DOWNLOAD_WIFI_ONLY
            prefs.onlinePlaylistDownloadWifiOnly = downloadWifi
        },
    )

    if (pickingLimit) {
        AppDialog(
            onDismissRequest = { pickingLimit = false },
            title = { Text(stringResource(R.string.cache_limit)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.lowering_the_limit_immediately_drops),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    OnlineMediaCache.LIMIT_STEPS.forEach { step ->
                        val selected = step == limit
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    OnlineMediaCache.setLimitBytes(context, step)
                                    limit = OnlineMediaCache.limitBytes(context)
                                    used = OnlineMediaCache.sizeBytes(context)
                                    pickingLimit = false
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    cacheStepLabel(step),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                                Text(
                                    when {
                                        step == OnlineMediaCache.MAX_BYTES -> stringResource(R.string.default_label)
                                        step < OnlineMediaCache.MAX_BYTES -> stringResource(R.string.uses_less_storage)
                                        else -> stringResource(R.string.uses_more_storage)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (selected) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = stringResource(R.string.selected),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pickingLimit = false }) { Text(stringResource(R.string.off)) }
            },
        )
    }
}

@Composable
internal fun SettingsMenuOrderPage(
    order: List<String>,
    onChange: (List<String>) -> Unit,
) {
    SectionTitle(stringResource(R.string.category_order))
    Text(
        stringResource(R.string.move_cards_on_the_settings),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    // v1.3.84 P2：三组固定，这里只调整组内先后；提示文案先行说明，避免用户疑惑为何拖不出组
    Text(
        stringResource(R.string.set_menu_order_group_hint),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
    val pages = SettingsMenuOrder.pages(order)
    Column(Modifier.fillMaxWidth()) {
        SettingsMenuOrder.grouped(pages).forEach { (group, list) ->
            GroupLabel(stringResource(group.labelRes))
            list.forEachIndexed { localIndex, page ->
                val globalIndex = pages.indexOf(page)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(page.title, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
                    TextButton(enabled = localIndex > 0, onClick = {
                        val other = pages.indexOf(list[localIndex - 1])
                        onChange(swapOrder(pages, globalIndex, other))
                    }) { Text(stringResource(R.string.move_up)) }
                    TextButton(enabled = localIndex < list.lastIndex, onClick = {
                        val other = pages.indexOf(list[localIndex + 1])
                        onChange(swapOrder(pages, globalIndex, other))
                    }) { Text(stringResource(R.string.move_down)) }
                }
            }
        }
    }
}

/** 交换 `pages` 中两个位置的 id，保持其余位置不变（组内上移 / 下移只交换相邻组内项）。 */
private fun swapOrder(pages: List<SettingsPage>, a: Int, b: Int): List<String> {
    val ids = pages.map { it.name }.toMutableList()
    if (a !in ids.indices || b !in ids.indices) return ids
    val tmp = ids[a]
    ids[a] = ids[b]
    ids[b] = tmp
    return ids
}

/** 缓存档位的短标签。容量统计用的「512.0 MB」放不进弹窗选项。 */
private fun cacheStepLabel(bytes: Long): String = when {    bytes >= 1024L * 1024 * 1024 -> "${bytes / (1024L * 1024 * 1024)}GB"
    bytes >= 1024L * 1024 -> "${bytes / (1024L * 1024)}MB"
    else -> formatByteSize(bytes)
}

/** 音质标签：空串表示「最高可用」（不限制档位） */
private fun qualityLabel(id: String): String =
    if (id.isBlank()) AppStrings.s(R.string.online_quality_auto)
    else Quality.of(id)?.label ?: id

/**
 * 下拉选择项。
 *
 * **为什么不用 `OutlinedTextField + Modifier.clickable`**：`readOnly` 的 TextField 依然
 * 会自己消费 pointer 事件去拿焦点，外层 `clickable` 收不到点击 —— 真机上表现就是
 * 「点了没任何反应」（v1.2.61 用户实测）。这里改成纯装饰的 Box：
 * 外观与带 label 的输入框一致，但点击由 Box 自己处理，不再和 TextField 抢事件。
 */
@Composable
private fun <T> PickerField(
    label: String,
    value: String,
    expanded: Boolean,
    onExpandChange: (Boolean) -> Unit,
    options: List<T>,
    optionLabel: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    Box(Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .border(
                    1.dp,
                    if (expanded) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outline,
                    RoundedCornerShape(4.dp),
                )
                .clickable { onExpandChange(!expanded) }
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = if (expanded) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(2.dp))
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
        AppMenu(
            expanded = expanded,
            onDismissRequest = { onExpandChange(false) },
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(optionLabel(option)) },
                    onClick = { onSelect(option) },
                )
            }
        }
    }
}
