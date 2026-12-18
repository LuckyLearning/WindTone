package com.luckylearning.windtone.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.db.SubscriptionEntity
import com.luckylearning.windtone.data.online.BuiltInSearch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal enum class SubscriptionSortOption(val labelRes: Int) {
    PINNED(R.string.sub_sort_pinned),
    ADDED(R.string.sub_sort_added),
    CHECKED(R.string.sub_sort_checked),
    NAME(R.string.sub_sort_name),
}

internal fun filterAndSortSubscriptions(
    list: List<SubscriptionEntity>,
    source: String,
    query: String,
    sort: SubscriptionSortOption,
): List<SubscriptionEntity> {
    val q = query.trim()
    val filtered = list.filter { s ->
        (source.isBlank() || s.source == source) &&
            (q.isEmpty() || s.name.contains(q, ignoreCase = true) ||
                s.author.contains(q, ignoreCase = true) ||
                s.desc.contains(q, ignoreCase = true))
    }
    return when (sort) {
        SubscriptionSortOption.PINNED -> filtered.sortedWith(
            compareByDescending<SubscriptionEntity> { it.pinnedAt > 0L }
                .thenByDescending { it.pinnedAt }
                .thenByDescending { it.addedAt },
        )
        SubscriptionSortOption.ADDED -> filtered.sortedByDescending { it.addedAt }
        SubscriptionSortOption.CHECKED -> filtered.sortedByDescending { it.lastCheckedAt }
        SubscriptionSortOption.NAME -> filtered.sortedBy { it.name.lowercase() }
    }
}

private fun formatSubTime(ms: Long): String =
    if (ms <= 0L) "" else SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ms))

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SubscriptionSection(
    subscriptions: List<SubscriptionEntity>,
    checking: Boolean = false,
    progress: Pair<Int, Int>? = null,
    onOpen: (SubscriptionEntity) -> Unit,
    /** 卡片上的播放按钮：直接拉取曲目并开始播放，不必先进入详情 */
    onPlay: (SubscriptionEntity) -> Unit = {},
    onTogglePin: (SubscriptionEntity, Boolean) -> Unit,
    onCheck: (SubscriptionEntity) -> Unit,
    onUnsubscribe: (SubscriptionEntity) -> Unit,
    onCheckAll: () -> Unit,
) {
    var sourceFilter by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf(SubscriptionSortOption.PINNED) }
    var sourceMenu by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    val sourceNames = BuiltInSearch.SOURCE_NAMES
    val shown = remember(subscriptions, sourceFilter, query, sort) {
        filterAndSortSubscriptions(subscriptions, sourceFilter, query, sort)
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                stringResource(R.string.sub_section_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp),
            )
            Spacer(Modifier.weight(1f))
            if (checking) {
                Text(
                    progress?.let { stringResource(R.string.sub_checking, it.first, it.second) }
                        ?: stringResource(R.string.sub_checking, 0, subscriptions.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else if (subscriptions.isNotEmpty()) {
                TextButton(
                    onClick = onCheckAll,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text(stringResource(R.string.sub_check_all), maxLines = 1)
                }
                IconButton(
                    onClick = {
                        if (searchOpen) {
                            query = ""
                            searchOpen = false
                        } else {
                            searchOpen = true
                        }
                    },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        if (searchOpen) Icons.Filled.Close else Icons.Filled.Search,
                        contentDescription = stringResource(R.string.sub_search_hint),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        if (subscriptions.isEmpty()) {
            Text(
                stringResource(R.string.sub_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            )
            return@Column
        }
        if (searchOpen) {
            CompactSubscriptionSearch(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 2.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box {
                TextButton(
                    onClick = { sourceMenu = true },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text(
                        if (sourceFilter.isBlank()) stringResource(R.string.sub_source_all)
                        else sourceNames[sourceFilter] ?: sourceFilter,
                        maxLines = 1,
                    )
                }
                AppMenu(expanded = sourceMenu, onDismissRequest = { sourceMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.sub_source_all)) },
                        onClick = { sourceFilter = ""; sourceMenu = false },
                    )
                    subscriptions.map { it.source }.distinct().forEach { src ->
                        DropdownMenuItem(
                            text = { Text(sourceNames[src] ?: src) },
                            onClick = { sourceFilter = src; sourceMenu = false },
                        )
                    }
                }
            }
            Box {
                TextButton(
                    onClick = { sortMenu = true },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text(stringResource(sort.labelRes), maxLines = 1)
                }
                AppMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    SubscriptionSortOption.entries.forEach { opt ->
                        DropdownMenuItem(
                            text = { Text(stringResource(opt.labelRes)) },
                            onClick = { sort = opt; sortMenu = false },
                        )
                    }
                }
            }
        }
        if (shown.isEmpty()) {
            Text(
                stringResource(R.string.sub_checked_none),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        shown.forEach { sub ->
            SubscriptionCard(
                sub = sub,
                sourceLabel = sourceNames[sub.source] ?: sub.source.uppercase(Locale.ROOT),
                onOpen = { onOpen(sub) },
                onPlay = { onPlay(sub) },
                onTogglePin = { onTogglePin(sub, sub.pinnedAt <= 0L) },
                onCheck = { onCheck(sub) },
                onUnsubscribe = { onUnsubscribe(sub) },
            )
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun CompactSubscriptionSearch(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = modifier.height(40.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
        ) {
            Icon(
                Icons.Filled.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        stringResource(R.string.sub_search_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
            }
            if (value.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clickable {
                            onValueChange("")
                            keyboard?.hide()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubscriptionCard(
    sub: SubscriptionEntity,
    sourceLabel: String,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    onTogglePin: () -> Unit,
    onCheck: () -> Unit,
    onUnsubscribe: () -> Unit,
) {
    LxCard(onClick = onOpen, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            LxCover(
                url = sub.cover,
                cacheKey = sub.key,
                name = sub.name,
                targetPx = 160,
                modifier = Modifier.size(52.dp),
                shape = RoundedCornerShape(12.dp),
                initialSize = 16.sp,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (sub.pinnedAt > 0L) {
                        Text(
                            stringResource(R.string.pl_pin),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        sub.name.ifBlank { "在线歌单" },
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    listOf(sourceLabel, "${sub.total} 首").filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (sub.author.isNotBlank()) {
                    Spacer(Modifier.height(1.dp))
                    Text(
                        sub.author,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(3.dp))
                val checked = formatSubTime(sub.lastCheckedAt)
                val synced = formatSubTime(sub.lastSyncAt)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (checked.isEmpty()) {
                        Text(
                            stringResource(R.string.sub_never_checked),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            stringResource(R.string.sub_last_checked, checked),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (synced.isNotEmpty()) {
                            Text(
                                stringResource(R.string.sub_last_sync, synced),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                val hasBadge = sub.lastAdded > 0 || sub.lastRemoved > 0
                Text(
                    when {
                        sub.lastCheckedAt <= 0L -> stringResource(R.string.sub_first_sync)
                        hasBadge -> stringResource(R.string.sub_updates_badge, sub.lastAdded, sub.lastRemoved)
                        else -> stringResource(R.string.sub_no_updates)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hasBadge) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onPlay) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = stringResource(R.string.sub_play),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            TextButton(
                onClick = onCheck,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(stringResource(if (sub.syncedOnce) R.string.sub_check else R.string.sub_apply), maxLines = 1)
            }
            TextButton(
                onClick = onTogglePin,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(stringResource(if (sub.pinnedAt > 0L) R.string.sub_unpin else R.string.sub_pin), maxLines = 1)
            }
            TextButton(
                onClick = onUnsubscribe,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(stringResource(R.string.sub_remove), maxLines = 1)
            }
        }
    }
}
