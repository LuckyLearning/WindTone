package com.luckylearning.windtone.ui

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.ui.theme.Radius
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.online.OnlineBoards
import com.luckylearning.windtone.data.online.source.OnlineTrack
import kotlinx.coroutines.launch

/** 榜单列表：按平台分组。卡片带主色小标记，不再是三列纯文字按钮。 */
@Composable
internal fun BoardsList(
    /** 由 `OnlinePage` 顶层持有：点进某个榜单再返回，停在上次看到的分组 */
    listState: LazyListState = rememberLazyListState(),
    /** 接口动态探测出的榜单清单；探测全失败时由调用方回退常量表 */
    groups: List<OnlineBoards.Group> = OnlineBoards.GROUPS,
    onOpen: (OnlineBoards.Board) -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 12.dp).testTag("board-list"),
        state = listState,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
    ) {
        groups.forEach { group ->
            item(key = "g_${group.source}") {
                LxSectionTitle(group.name)
            }
            group.boards.chunked(3).forEachIndexed { rowIndex, row ->
                item(key = "r_${group.source}_$rowIndex") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { board ->
                            Surface(
                                shape = RoundedCornerShape(Radius.m),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 64.dp)
                                    .clip(RoundedCornerShape(Radius.m))
                                    .clickable { onOpen(board) },
                            ) {
                                Column(
                                    Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Box(
                                        Modifier
                                            .size(width = 18.dp, height = 3.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary),
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        board.name,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                        // 补空位，避免最后一行按钮被拉宽
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/** 榜单详情：头部信息 + 与搜索结果同一套行样式，点一首从该首开始连续播放整个榜单 */
@Composable
internal fun BoardDetail(
    title: String,
    tracks: List<OnlineTrack>,
    loading: Boolean,
    error: String?,
    favoriteKeys: Set<String> = emptySet(),
    /** 当前播放曲目的稳定键：头部「定位当前播放」据此滚到那一行 */
    currentKey: String? = null,
    listState: LazyListState = rememberLazyListState(),
    /** 换了一个榜才 +1。和 [scrolledGen] 一起避免返回时再滚回顶部。 */
    scrollGen: Int = 0,
    scrolledGen: Int = 0,
    onScrolled: (Int) -> Unit = {},
    onPlay: (Int) -> Unit,
    onFavorite: (OnlineTrack) -> Unit,
) {
    when {
        loading -> LxListSkeleton(rows = 8)
        tracks.isEmpty() -> LxEmptyPane(title = error ?: AppStrings.s(R.string.online_board_empty))
        else -> {
            val locateScope = rememberCoroutineScope()
            fun locateCurrent() {
                val key = currentKey
                if (key.isNullOrBlank()) {
                    postNotice(AppStrings.s(R.string.online_locate_none))
                    return
                }
                // LazyColumn 的第 0 项是榜单头部，曲目从第 1 项开始
                val index = tracks.indexOfFirst { it.stableKey == key }
                if (index < 0) {
                    postNotice(AppStrings.s(R.string.online_locate_missing))
                    return
                }
                locateScope.launch { listState.animateScrollToItem(index + 1) }
            }
            // 列表已经在组合里再滚。骨架还显示时调用会停在「等第一次布局」，
            // 而且那次布局要等骨架撤掉才会发生。
            LaunchedEffect(scrollGen) {
                if (scrollGen == 0 || scrollGen == scrolledGen) return@LaunchedEffect
                listState.scrollToItem(0)
                onScrolled(scrollGen)
            }
            LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        ) {
            item(key = "head") {
                Surface(
                    shape = RoundedCornerShape(Radius.l),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            AppStrings.s(R.string.online_sheet_song_count, tracks.size),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // 48dp 目标：车机上也要一按就中
                        IconButton(
                            onClick = ::locateCurrent,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = AppIcons.Locate,
                                contentDescription = stringResource(R.string.online_locate_current),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
            itemsIndexed(tracks, key = { _, track -> track.stableKey }) { index, track ->
                TrackRow(
                    track = track,
                    favorite = track.stableKey in favoriteKeys,
                    onPlay = { onPlay(index) },
                    onFavorite = { onFavorite(track) },
                    staggerMs = (index % 8) * 30L,
                )
            }
        }
        }
    }
}
