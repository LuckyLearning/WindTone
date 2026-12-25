package com.luckylearning.windtone.ui.mine

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.db.SubscriptionEntity
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.data.online.OnlineTrackStore
import com.luckylearning.windtone.data.online.SubscriptionStore
import com.luckylearning.windtone.data.online.script.LxSourceManager
import com.luckylearning.windtone.data.online.source.OnlineSourceRegistry
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.runCatchingCancellable
import com.luckylearning.windtone.ui.AppDialog
import com.luckylearning.windtone.ui.AppStrings
import com.luckylearning.windtone.ui.SubscriptionSection
import com.luckylearning.windtone.ui.onlineErrorMessage
import com.luckylearning.windtone.ui.postNotice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val SUB_DETAIL_TIMEOUT_MS = 12_000L

private fun SubscriptionEntity.asSheet(): OnlineSonglists.Sheet =
    with(SubscriptionStore) { toSheet() }

/**
 * 新「我的」页 · 歌单 Tab 的「订阅歌单」区（V2 框架）。
 *
 * 旧「我的列表」页下线后，订阅歌单的完整能力迁到这里：
 * 列表与搜索 / 平台筛选 / 排序 / 检查全部 / 单条检查更新 / 应用预览 / 取消订阅 / 置顶 / 直接播放。
 * 订阅数据仍只存元信息 + 轻量快照（[SubscriptionStore]），不写入曲库。
 */
@Composable
internal fun MineSubscriptionsSection(
    onOpenSheet: (OnlineSonglists.Sheet) -> Unit,
    onPlayTracks: (List<OnlineTrack>, String) -> Unit,
    onReloadPlaylists: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf(false) }
    var subscriptions by remember { mutableStateOf(emptyList<SubscriptionEntity>()) }
    var checking by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var applying by remember { mutableStateOf(false) }
    var previewLoading by remember { mutableStateOf(false) }
    var subPreview by remember { mutableStateOf<Pair<SubscriptionEntity, SubscriptionStore.Preview>?>(null) }
    var subAllPreviews by remember {
        mutableStateOf<List<Pair<SubscriptionEntity, SubscriptionStore.Preview>>?>(null)
    }
    var unsubTarget by remember { mutableStateOf<SubscriptionEntity?>(null) }

    suspend fun reload() {
        subscriptions = withContext(Dispatchers.IO) {
            runCatchingCancellable { SubscriptionStore.list(context) }.getOrDefault(emptyList())
        }
        loaded = true
    }

    LaunchedEffect(Unit) { reload() }

    fun checkOne(sub: SubscriptionEntity) {
        if (previewLoading) return
        previewLoading = true
        scope.launch {
            val preview = try {
                withContext(Dispatchers.IO) {
                    runCatchingCancellable { SubscriptionStore.preview(context, sub.asSheet()) }.getOrNull()
                }
            } finally {
                previewLoading = false
            }
            reload()
            if (preview == null) {
                postNotice(AppStrings.s(R.string.sub_update_failed))
                return@launch
            }
            subPreview = sub to preview
            if (preview.error != null) {
                postNotice(AppStrings.s(R.string.sub_error, onlineErrorMessage(preview.error)))
            }
        }
    }

    fun applyOne(pair: Pair<SubscriptionEntity, SubscriptionStore.Preview>) {
        if (applying) return
        applying = true
        scope.launch {
            val ok = try {
                withContext(Dispatchers.IO) {
                    runCatchingCancellable { SubscriptionStore.applyPreview(context, pair.second) }.getOrDefault(false)
                }
            } finally {
                applying = false
            }
            if (ok) {
                subPreview = null
                reload()
                onReloadPlaylists()
                postNotice(AppStrings.s(R.string.sub_updated, pair.second.sheet.name))
            } else {
                postNotice(AppStrings.s(R.string.sub_update_failed))
            }
        }
    }

    fun checkAll() {
        if (checking) return
        if (subscriptions.isEmpty()) {
            postNotice(AppStrings.s(R.string.sub_checked_none))
            return
        }
        checking = true
        progress = 0 to subscriptions.size
        scope.launch {
            val result = try {
                withContext(Dispatchers.IO) {
                    runCatchingCancellable {
                        SubscriptionStore.previewAll(context) { done, total ->
                            scope.launch { progress = done to total }
                        }
                    }.getOrDefault(emptyList())
                }
            } finally {
                checking = false
                progress = null
            }
            subAllPreviews = result
            reload()
        }
    }

    fun applyAll(list: List<Pair<SubscriptionEntity, SubscriptionStore.Preview>>) {
        val valid = list.filter { it.second.error == null && it.second.incoming.isNotEmpty() }
        if (valid.isEmpty()) {
            postNotice(AppStrings.s(R.string.sub_all_nothing))
            return
        }
        if (applying) return
        applying = true
        scope.launch {
            val okCount = try {
                withContext(Dispatchers.IO) {
                    valid.count { pair ->
                        runCatchingCancellable { SubscriptionStore.applyPreview(context, pair.second) }.getOrDefault(false)
                    }
                }
            } finally {
                applying = false
            }
            subAllPreviews = null
            reload()
            onReloadPlaylists()
            postNotice(AppStrings.s(R.string.sub_all_applied, okCount))
        }
    }

    fun playSub(sub: SubscriptionEntity) {
        val sheet = sub.asSheet()
        scope.launch {
            if (OnlineSourceRegistry.isEmpty) {
                LxSourceManager.ensureLoaded(context.applicationContext)
            }
            val tracks = withContext(Dispatchers.IO) {
                val detail = runCatchingCancellable {
                    withTimeoutOrNull(SUB_DETAIL_TIMEOUT_MS) {
                        OnlineSonglists.detail(sheet.source, sheet.id)
                    }
                }.getOrNull()
                val fetched = detail?.tracks.orEmpty()
                if (fetched.isNotEmpty()) {
                    runCatchingCancellable { OnlineTrackStore(context.applicationContext).putAll(fetched) }
                    fetched
                } else {
                    runCatchingCancellable { SubscriptionStore.tracksAsOnline(context.applicationContext, sub.key) }
                        .getOrDefault(emptyList())
                }
            }
            if (tracks.isEmpty()) {
                postNotice(AppStrings.s(R.string.sub_play_failed))
                return@launch
            }
            onPlayTracks(tracks, sub.name)
        }
    }

    if (!loaded) return

    Column(modifier.fillMaxWidth()) {
    SubscriptionSection(
        subscriptions = subscriptions,
        checking = checking,
        progress = progress,
        onOpen = { sub -> onOpenSheet(sub.asSheet()) },
        onPlay = ::playSub,
        onTogglePin = { sub, pin ->
            scope.launch {
                withContext(Dispatchers.IO) { SubscriptionStore.setPinned(context, sub.key, pin) }
                reload()
            }
        },
        onCheck = ::checkOne,
        onUnsubscribe = { unsubTarget = it },
        onCheckAll = ::checkAll,
    )
    }

    subPreview?.let { pair ->
        val preview = pair.second
        AppDialog(
            onDismissRequest = { if (!applying) subPreview = null },
            title = {
                Text(stringResource(R.string.sub_preview_title, preview.sheet.name.ifBlank { pair.first.name }))
            },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    if (preview.error != null) {
                        Text(stringResource(R.string.sub_error, onlineErrorMessage(preview.error)))
                    } else {
                        Text(
                            stringResource(
                                R.string.sub_preview_body,
                                preview.added.size.takeIf { pair.first.syncedOnce } ?: preview.incoming.size,
                                preview.removed.size,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (preview.partial) {
                            Text(
                                stringResource(R.string.sub_partial),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        if (preview.added.isNotEmpty()) {
                            Text(
                                stringResource(R.string.sub_added_section) + " (${preview.added.size})",
                                style = MaterialTheme.typography.labelLarge,
                            )
                            preview.added.take(12).forEach { t ->
                                Text(
                                    "${t.title} · ${t.displayArtist}",
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (preview.added.size > 12) {
                                Text("…", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (preview.removed.isNotEmpty()) {
                            Text(
                                stringResource(R.string.sub_removed_section) + " (${preview.removed.size})",
                                style = MaterialTheme.typography.labelLarge,
                            )
                            preview.removed.take(12).forEach { t ->
                                Text(
                                    "${t.title} · ${t.artist.ifBlank { "未知歌手" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (preview.removed.size > 12) {
                                Text("…", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (preview.error == null) {
                    TextButton(onClick = { applyOne(pair) }, enabled = !applying) {
                        Text(
                            if (applying) stringResource(R.string.sub_applying)
                            else stringResource(R.string.sub_apply),
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        subPreview = null
                        checkOne(pair.first)
                    },
                    enabled = !applying && !previewLoading,
                ) { Text(stringResource(R.string.online_retry)) }
            },
        )
    }

    subAllPreviews?.let { list ->
        val failed = list.count { it.second.error != null }
        AppDialog(
            onDismissRequest = { if (!applying) subAllPreviews = null },
            title = { Text(stringResource(R.string.sub_all_title)) },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.sub_all_summary, list.size, failed))
                    LazyColumn(Modifier.height(260.dp)) {
                        items(list.size) { index ->
                            val (sub, preview) = list[index]
                            Text(
                                sub.name.ifBlank { "在线歌单" } + " · " + when {
                                    preview.error != null -> stringResource(R.string.sub_update_failed)
                                    preview.incoming.isEmpty() -> stringResource(R.string.sub_no_updates)
                                    else -> stringResource(
                                        R.string.sub_updates_badge,
                                        if (sub.syncedOnce) preview.added.size else preview.incoming.size,
                                        preview.removed.size,
                                    )
                                },
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { applyAll(list) },
                    enabled = !applying && list.any { it.second.error == null && it.second.incoming.isNotEmpty() },
                ) {
                    Text(
                        if (applying) stringResource(R.string.sub_applying)
                        else stringResource(R.string.sub_apply_all),
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { subAllPreviews = null }, enabled = !applying) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    unsubTarget?.let { sub ->
        AppDialog(
            onDismissRequest = { unsubTarget = null },
            title = { Text(stringResource(R.string.sub_remove_title)) },
            text = { Text(stringResource(R.string.sub_unsubscribe_confirm, sub.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        unsubTarget = null
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                SubscriptionStore.unsubscribe(context, sub.key)
                            }
                            reload()
                            postNotice(
                                AppStrings.s(
                                    if (ok) R.string.sub_unsubscribed else R.string.sub_update_failed,
                                    sub.name,
                                ),
                            )
                        }
                    },
                ) { Text(stringResource(R.string.sub_remove)) }
            },
            dismissButton = {
                TextButton(onClick = { unsubTarget = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}
