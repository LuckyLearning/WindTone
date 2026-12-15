package com.luckylearning.windtone.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.ui.theme.Spacing

/** 和本地歌单详情同一道门槛：短列表滚动比调键盘快。 */
private const val TRACK_SEARCH_THRESHOLD = 30

/**
 * 在线歌单 / 排行榜详情共用的曲目列表。
 *
 * 播放全部、歌单内搜索、多选批量加入 / 收藏都在这里。
 * 搜索只在超过 30 首时出现；多选在有歌曲时一直可用。
 * 不提供排序：在线详情的顺序就是平台给的顺序。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OnlineTrackDetail(
    tracks: List<OnlineTrack>,
    loading: Boolean,
    error: String?,
    loadingMore: Boolean,
    hasMore: Boolean,
    morePaused: Boolean,
    listState: LazyListState,
    scrollGen: Int,
    scrolledGen: Int,
    onScrolled: (Int) -> Unit,
    onRetry: () -> Unit,
    onNearEnd: () -> Unit,
    onResumeAuto: () -> Unit,
    favoriteKeys: Set<String>,
    onPlay: (List<OnlineTrack>, Int) -> Unit,
    onFavorite: (OnlineTrack) -> Unit,
    onPlayNext: (OnlineTrack) -> Unit,
    onAddToPlaylist: (OnlineTrack) -> Unit,
    onBatchFavorite: (List<OnlineTrack>) -> Unit,
    onBatchAdd: (List<OnlineTrack>) -> Unit,
    /** 播放当前可见列表（搜索过滤之后的那一份） */
    header: @Composable (playVisible: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    /** 下拉刷新中（保留旧数据时不切骨架） */
    refreshing: Boolean = false,
    /** 下拉刷新回调；null 表示这处详情不支持下拉刷新 */
    onRefresh: (() -> Unit)? = null,
) {
    var query by remember(tracks.firstOrNull()?.stableKey, tracks.size) { mutableStateOf("") }
    var selecting by remember(tracks.firstOrNull()?.stableKey) { mutableStateOf(false) }
    val selected = remember(tracks.firstOrNull()?.stableKey) { mutableStateListOf<String>() }
    val searchable = tracks.size > TRACK_SEARCH_THRESHOLD
    val visible = remember(tracks, query) {
        val q = query.trim()
        if (q.isEmpty()) tracks
        else tracks.filter { track ->
            track.title.contains(q, ignoreCase = true) ||
                track.artist.contains(q, ignoreCase = true) ||
                track.album.orEmpty().contains(q, ignoreCase = true)
        }
    }

    when {
        loading && tracks.isEmpty() -> LxListSkeleton(rows = 8, modifier = modifier)
        tracks.isEmpty() -> LxEmptyPane(
            title = error ?: AppStrings.s(R.string.online_sheet_empty),
            modifier = modifier,
            action = if (error != null) {
                { Button(onClick = onRetry) { Text(AppStrings.s(R.string.online_retry)) } }
            } else {
                null
            },
        )
        else -> {
            LaunchedEffect(scrollGen) {
                if (scrollGen == 0 || scrollGen == scrolledGen) return@LaunchedEffect
                listState.scrollToItem(0)
                onScrolled(scrollGen)
            }
            var pausedAt by remember { mutableIntStateOf(Int.MIN_VALUE) }
            LaunchedEffect(listState, hasMore, morePaused, query, selecting) {
                snapshotFlow {
                    val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                    val total = listState.layoutInfo.totalItemsCount
                    last to total
                }.collect { (last, total) ->
                    if (query.isNotBlank() || selecting) return@collect
                    if (morePaused) {
                        if (pausedAt == Int.MIN_VALUE) pausedAt = last
                        else if (last != pausedAt && last >= 0) {
                            pausedAt = Int.MIN_VALUE
                            onResumeAuto()
                        }
                        return@collect
                    }
                    pausedAt = Int.MIN_VALUE
                    val nearEnd = !loading && !loadingMore && hasMore && total > 0 && last >= total - 4
                    if (nearEnd) onNearEnd()
                }
            }
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = { onRefresh?.invoke() },
                modifier = modifier.fillMaxSize(),
            ) {
            Column(Modifier.fillMaxSize()) {
                // 多选跟搜索同一行。单独占一行会把封面和操作按钮再往下推一截。
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    if (searchable) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text(stringResource(R.string.pl_search_hint)) },
                            singleLine = true,
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            trailingIcon = if (query.isNotEmpty()) {
                                {
                                    IconButton(onClick = { query = "" }) {
                                        Icon(Icons.Filled.Close, contentDescription = null)
                                    }
                                }
                            } else {
                                null
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {}),
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 4.dp),
                        )
                    }
                    TextButton(
                        onClick = {
                            selecting = !selecting
                            if (!selecting) selected.clear()
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            stringResource(
                                if (selecting) R.string.pl_select_exit else R.string.online_sheet_select,
                            ),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                if (selecting) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    ) {
                        Text(
                            stringResource(R.string.pl_selected_count, selected.size),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                        Spacer(Modifier.weight(1f))
                        TextButton(
                            onClick = {
                                val chosen = visible.filter { it.stableKey in selected }
                                if (chosen.isNotEmpty()) onBatchFavorite(chosen)
                                selecting = false
                                selected.clear()
                            },
                            enabled = selected.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(
                                stringResource(R.string.online_sheet_batch_fav),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        TextButton(
                            onClick = {
                                val chosen = visible.filter { it.stableKey in selected }
                                if (chosen.isNotEmpty()) onBatchAdd(chosen)
                                selecting = false
                                selected.clear()
                            },
                            enabled = selected.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(
                                stringResource(R.string.online_sheet_batch_add),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
                val playVisible = { if (visible.isNotEmpty()) onPlay(visible, 0) }
                if (visible.isEmpty()) {
                    Column(Modifier.weight(1f)) {
                        header(playVisible)
                        LxEmptyPane(
                            title = stringResource(R.string.lib_lists_empty_search_title),
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                    LazyColumn(
                        Modifier.weight(1f).padding(horizontal = 12.dp),
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(Spacing.s),
                        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                    ) {
                        item(key = "head") { header(playVisible) }
                        itemsIndexed(visible, key = { _, track -> track.stableKey }) { index, track ->
                            val checked = track.stableKey in selected
                            TrackRow(
                                track = track,
                                favorite = track.stableKey in favoriteKeys,
                                selected = if (selecting) checked else null,
                                onPlay = {
                                    if (selecting) {
                                        if (checked) selected.remove(track.stableKey) else selected.add(track.stableKey)
                                    } else {
                                        onPlay(visible, index)
                                    }
                                },
                                onFavorite = { onFavorite(track) },
                                onPlayNext = if (selecting) null else ({ onPlayNext(track) }),
                                onAddToPlaylist = if (selecting) null else ({ onAddToPlaylist(track) }),
                                staggerMs = (index % 6) * 30L,
                            )
                        }
                        if (loadingMore) {
                            item(key = "more") {
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    CircularProgressIndicator(
                                        Modifier.height(18.dp).width(18.dp),
                                        strokeWidth = 2.dp,
                                    )
                                }
                            }
                        } else if (morePaused && query.isBlank()) {
                            item(key = "more-failed") {
                                Text(
                                    stringResource(R.string.online_more_failed),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                )
                            }
                        }
                    }
                }
            }
            }
        }
    }
}
