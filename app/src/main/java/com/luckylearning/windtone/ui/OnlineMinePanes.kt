package com.luckylearning.windtone.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
) {
    // 两节分开：自己建的在前、从平台收进的在后。
    // 旧实现的数据源是 `OnlineLists.summaries`（只含在线列表），**纯本地自建列表
    // 根本不会出现在这一页** —— 新建完就「消失」，只能在「加入列表」对话框里再看到。
    val createdLists = playlists.filter { it.origin == null }
    val savedLists = playlists.filter { it.origin != null }
    when {
        // 骨架保持列表形状：加载完成时行原地出现，不再「空白 → 一堆」跳一下
        loading && playlists.isEmpty() && virtuals.all { it.count == 0 } -> LxListSkeleton(rows = 8)
        // 「本地音乐」入口恒在，所以这里不再有真正的空态。
        else -> LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        ) {
            items(virtuals, key = { "v:${it.id}" }) { row ->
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
            if (createdLists.isNotEmpty()) {
                item(key = "h:created") { MineSectionHeader(stringResource(R.string.mine_section_created)) }
                items(createdLists, key = { "p:${it.id}" }) { list ->
                    Box(Modifier.animateItem()) {
                        MyListRow(list = list, onClick = { onOpenPlaylist(list) })
                    }
                }
            }
            if (savedLists.isNotEmpty()) {
                item(key = "h:saved") { MineSectionHeader(stringResource(R.string.mine_section_saved)) }
                items(savedLists, key = { "p:${it.id}" }) { list ->
                    Box(Modifier.animateItem()) {
                        MyListRow(list = list, onClick = { onOpenPlaylist(list) })
                    }
                }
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
private fun MyListRow(list: PlaylistInfo, onClick: () -> Unit) {
    LxCard(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlaylistCoverArt(songs = list.coverSongs, size = 56.dp, cornerRadius = 12.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    list.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    pluralStringResource(R.plurals.lib_song_count, list.songCount, list.songCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            LxCountPill(list.songCount)
        }
    }
}

/** 我的列表详情：点一首从该首连续播放整份列表 */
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
) {
    when {
        loading && songs.isEmpty() -> LxListSkeleton(rows = 8)
        songs.isEmpty() -> LxEmptyPane(title = stringResource(emptyTitleRes))
        else -> LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        ) {
            // 用 itemsIndexed 直接拿下标：旧写法每行 indexOfFirst 全表线性查找，
            // 组合期 O(N²)，Recent 100 首 / 详情数百首时滚动掉帧。
            itemsIndexed(songs, key = { _, song -> song.stableKey }) { index, song ->
                MySongRow(
                    song = song,
                    favorite = song.stableKey in favoriteKeys,
                    showFavorite = showFavorite,
                    onPlay = { onPlay(index) },
                    onFavorite = { onFavorite(song) },
                )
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
) {
    LxCard(
        onClick = onPlay,
        contentPadding = PaddingValues(start = 10.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CoverArt(song = song, size = 48.dp, cornerRadius = 12.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    song.title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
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
