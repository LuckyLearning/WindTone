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
import com.luckylearning.windtone.data.online.OnlineLists
import com.luckylearning.windtone.ui.theme.Spacing

/**
 * 融合后的「我的」分区。
 *
 * 收藏、最近播放、下载、自建与从平台收进的列表共用这一处；本地曲库作为
 * 「本地音乐」子页从这里进入，不再需要切「音源模式」。
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun MyListsPane(
    lists: List<OnlineLists.Summary>,
    loading: Boolean,
    /** 收藏曲目（本地 song_state 的 favorite），与本地模式同一个收藏夹 */
    favoritesCover: List<Song> = emptyList(),
    favoritesCount: Int = 0,
    /** 最近播放的前几首，用来拼封面；空列表时显示占位 */
    recentCover: List<Song> = emptyList(),
    recentCount: Int = 0,
    downloadsConfigured: Boolean = false,
    downloadsCover: List<Song> = emptyList(),
    downloadsCount: Int = 0,
    onOpen: (OnlineLists.Summary) -> Unit,
    onOpenFavorites: () -> Unit = {},
    onOpenRecent: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    onOpenLocal: () -> Unit = {},
    /** 新建自建列表：融合后的唯一新建入口，复用主界面的 NewPlaylistDialog */
    onNewList: () -> Unit = {},
) {
    when {
        // 骨架保持列表形状：加载完成时行原地出现，不再「空白 → 一堆」跳一下
        loading && lists.isEmpty() && favoritesCount == 0 && recentCount == 0 &&
            !downloadsConfigured -> LxListSkeleton(rows = 8)
        // 「本地音乐」入口恒在，所以这里不再有真正的空态。
        else -> LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        ) {
            // 「我的收藏」排第一：红心在任何页面点都会进这里，是用户最常找的入口
            item(key = "favorites") {
                VirtualRow(
                    title = stringResource(R.string.vp_favorites),
                    cover = favoritesCover,
                    count = favoritesCount,
                    onClick = onOpenFavorites,
                )
            }
            // 「最近播放」固定排第二：按时间自动生成，不属于用户自建列表
            item(key = "recent") {
                VirtualRow(
                    title = stringResource(R.string.vp_recent),
                    cover = recentCover,
                    count = recentCount,
                    onClick = onOpenRecent,
                )
            }
            // 下载目录里有什么，列表就有什么；不写曲库，目录在就显示（空也显示）
            if (downloadsConfigured) {
                item(key = "downloads") {
                    VirtualRow(
                        title = stringResource(R.string.vp_downloads),
                        cover = downloadsCover,
                        count = downloadsCount,
                        onClick = onOpenDownloads,
                    )
                }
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
            items(lists, key = { it.id }) { list ->
                Box(Modifier.animateItem()) {
                    MyListRow(list = list, onClick = { onOpen(list) })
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

@Composable
private fun MyListRow(list: OnlineLists.Summary, onClick: () -> Unit) {
    LxCard(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlaylistCoverArt(songs = list.cover, size = 56.dp, cornerRadius = 12.dp)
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
                    pluralStringResource(R.plurals.lib_song_count, list.count, list.count),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            LxCountPill(list.count)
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
