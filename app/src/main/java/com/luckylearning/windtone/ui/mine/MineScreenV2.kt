package com.luckylearning.windtone.ui.mine

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.state.LibraryUiState
import com.luckylearning.windtone.state.PlaylistInfo
import com.luckylearning.windtone.state.VirtualPlaylist
import com.luckylearning.windtone.ui.AnimatedTintText
import com.luckylearning.windtone.ui.AppIcons
import com.luckylearning.windtone.ui.NavigationMotion
import com.luckylearning.windtone.ui.pressScale
import com.luckylearning.windtone.ui.theme.AccentPink
import com.luckylearning.windtone.ui.theme.AppTypography
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.LocalSmoothFlags
import com.luckylearning.windtone.ui.theme.Radius
import com.luckylearning.windtone.ui.theme.Spacing
import com.luckylearning.windtone.ui.theme.motionMs
import com.luckylearning.windtone.ui.theme.adaptiveDensity

/**
 * 「我的」页 V2（对应 Ardot 终稿 ② 我的页·音乐 / 歌单）：
 * 深红渐变头部约 168dp，标题 + 实时曲库统计 + 三胶囊；
 * 白色圆角面板内分「音乐 / 歌单」两段，系统音乐列表与个人歌单严格分开。
 * 无账号 / 登录 / 同步入口，不承诺未确认的外部歌单导入。
 */
@Composable
internal fun MineScreenV2(
    library: LibraryUiState,
    onOpenVirtual: (Long) -> Unit,
    onOpenPlaylist: (PlaylistInfo) -> Unit,
    onOpenDownloadManager: () -> Unit,
    onNewPlaylist: () -> Unit,
    onHeartMode: () -> Unit,
    onOpenDrawer: () -> Unit,
    /** 头部搜索图标：切到统一搜索 Tab */
    onOpenSearch: () -> Unit = {},
    /** 不喜欢的歌曲数量：旧「我的列表」页下线后迁入「音乐」分段 */
    dislikedCount: Int = 0,
    /** 订阅歌单：打开歌单详情（走新的歌单详情页，不经过旧列表页） */
    onOpenSubscription: (OnlineSonglists.Sheet) -> Unit = {},
    /** 订阅卡片直接播放：拉取的在线曲目交给主界面入库并起播 */
    onPlayOnlineTracks: (List<OnlineTrack>, String) -> Unit = { _, _ -> },
    onReloadPlaylists: () -> Unit = {},
    onMovePlaylistsToFolder: (List<Long>, String) -> Unit = { _, _ -> },
    /** 「音乐 / 歌单」分段：由主界面托管，下钻详情再返回仍停留在原分段 */
    segment: Int = 0,
    onSegmentChange: (Int) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val fxOff = LocalSmoothFlags.current.fxOff
    val headerBrush = remember {
        Brush.linearGradient(listOf(Color(0xFF7A0F24), Color(0xFFC21F3D), AccentPink))
    }
    val playlists = remember(library.playlists) { library.playlists.filter { !it.virtual } }
    val stats = listOf(
        "${library.songs.size}" to stringResource(R.string.nav2_unit_songs),
        "${playlists.size}" to stringResource(R.string.nav2_unit_playlists),
        "${library.extraDownloads.size}" to stringResource(R.string.nav2_unit_downloads),
    )

    Column(modifier.fillMaxSize().background(scheme.background)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(204.dp)
                .background(if (fxOff) SolidColor(Color(0xFF7A0F24)) else headerBrush)
                .padding(start = 10.dp, end = 18.dp, top = 10.dp, bottom = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Icon(
                    imageVector = AppIcons.Menu,
                    contentDescription = stringResource(R.string.nav2_open_tools),
                    tint = Color.White,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .pressScale()
                        .clickable(role = Role.Button, onClick = onOpenDrawer)
                        .padding(8.dp),
                )
                Spacer(Modifier.weight(1f))
                // Ardot 终稿头部动作：新建歌单 / 统一搜索
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = stringResource(R.string.nav2_new_playlist),
                    tint = Color.White,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .pressScale()
                        .clickable(role = Role.Button, onClick = onNewPlaylist)
                        .padding(8.dp),
                )
                Icon(
                    imageVector = AppIcons.Search,
                    contentDescription = stringResource(R.string.online_tab_search),
                    tint = Color.White,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .pressScale()
                        .clickable(role = Role.Button, onClick = onOpenSearch)
                        .padding(8.dp),
                )
            }
            Text(
                text = stringResource(R.string.nav2_my_music),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
            Text(
                text = stringResource(R.string.nav2_my_music_sub),
                fontSize = 10.sp,
                color = Color.White.copy(alpha = 0.82f),
            )
            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                stats.forEach { (num, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = num,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = label,
                            fontSize = 10.sp,
                            color = Color.White.copy(alpha = 0.82f),
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            val chips = listOf(
                Triple(R.string.nav2_recent_play, AppIcons.History, { onOpenVirtual(VirtualPlaylist.RECENT) }),
                Triple(R.string.nav2_download_manage, AppIcons.Download, onOpenDownloadManager),
                Triple(R.string.nav2_my_playlists, AppIcons.QueueMusic, { onSegmentChange(1) }),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                chips.forEach { (labelRes, icon, action) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .weight(1f)
                            .height(32.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.16f))
                            .pressScale()
                            .clickable(role = Role.Button, onClick = action)
                            .padding(horizontal = 4.dp),
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(labelRes),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        Surface(
            color = scheme.surface,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(26.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .padding(horizontal = 16.dp),
                ) {
                    listOf(R.string.nav2_tab_music, R.string.nav2_tab_playlists)
                        .forEachIndexed { index, res ->
                            val on = segment == index
                            // State 只在 graphicsLayer 阶段读：切分段时下划线淡入淡出不重组整页
                            val underlineAlpha = animateFloatAsState(
                                targetValue = if (on) 1f else 0f,
                                animationSpec = tween(
                                    motionMs(AppVisual.Motion.FastMs),
                                    easing = AppVisual.Motion.Ease,
                                ),
                                label = "mine-segment-underline",
                            )
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .pressScale()
                                    .clickable(role = Role.Button, onClick = { onSegmentChange(index) }),
                            ) {
                                AnimatedTintText(
                                    text = stringResource(res),
                                    active = on,
                                    activeColor = AccentPink,
                                    inactiveColor = scheme.onSurfaceVariant,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Box(
                                    Modifier
                                        .size(width = 28.dp, height = 2.5.dp)
                                        .graphicsLayer { alpha = underlineAlpha.value }
                                        .clip(CircleShape)
                                        .background(AccentPink),
                                )
                            }
                        }
                }

                val rows = listOf(
                    MineVirtualRow(
                        id = VirtualPlaylist.FAVORITES,
                        title = stringResource(R.string.info_playlist_favorites),
                        sub = stringResource(R.string.nav2_heart_mode_sub),
                        count = library.extraFavorites.size,
                        icon = AppIcons.Favorite,
                    ),
                    MineVirtualRow(
                        id = VirtualPlaylist.RECENT,
                        title = stringResource(R.string.nav2_recent_play),
                        sub = stringResource(R.string.home_section_recent),
                        count = library.extraRecent.size,
                        icon = AppIcons.History,
                    ),
                    MineVirtualRow(
                        id = VirtualPlaylist.DOWNLOADS,
                        title = stringResource(R.string.nav2_download_manage),
                        sub = stringResource(R.string.nav2_unit_downloads),
                        count = library.extraDownloads.size,
                        icon = AppIcons.Download,
                    ),
                    MineVirtualRow(
                        id = VirtualPlaylist.RECENTLY_ADDED,
                        title = stringResource(R.string.nav2_discover_recent_added),
                        sub = stringResource(R.string.nav2_recent_added_card_sub),
                        count = library.extraRecentlyAdded.size,
                        icon = AppIcons.QueueMusic,
                    ),
                    MineVirtualRow(
                        id = VirtualPlaylist.MOST_PLAYED,
                        title = stringResource(R.string.vp_most_played),
                        sub = stringResource(R.string.nav2_tab_music),
                        count = library.extraMostPlayed.size,
                        icon = AppIcons.BarChart,
                    ),
                    MineVirtualRow(
                        id = VirtualPlaylist.DISLIKED,
                        title = stringResource(R.string.vp_disliked),
                        sub = stringResource(R.string.nav2_tab_music),
                        count = dislikedCount,
                        icon = AppIcons.FavoriteBorder,
                    ),
                )
                AnimatedContent(
                    targetState = segment,
                    transitionSpec = { NavigationMotion.section(forward = targetState > initialState) },
                    contentKey = { it },
                    label = "mine-segment",
                    modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds(),
                ) { target ->
                if (target == 0) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = Spacing.l),
                    ) {
                        item {
                            Text(
                                text = stringResource(R.string.nav2_tab_music),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                            )
                        }
                        items(rows, key = { it.id }) { row ->
                            MineVirtualItem(
                                row = row,
                                heartMode = row.id == VirtualPlaylist.FAVORITES,
                                onClick = { onOpenVirtual(row.id) },
                                onHeartMode = onHeartMode,
                            )
                        }
                    }
                } else {
                    // 歌单 Tab：个人歌单管理 + 订阅歌单（旧「我的列表」页下线后全部迁到这里）
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = Spacing.xl),
                    ) {
                        // 新建歌单入口只在头部右上角「+」保留一个，区块标题行不再重复文字按钮
                        Text(
                            text = stringResource(R.string.nav2_my_playlists),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                        )
                        MinePlaylistsSection(
                            playlists = playlists,
                            onOpenPlaylist = onOpenPlaylist,
                            onMovePlaylistsToFolder = onMovePlaylistsToFolder,
                        )
                        Spacer(Modifier.height(Spacing.l))
                        MineSubscriptionsSection(
                            onOpenSheet = onOpenSubscription,
                            onPlayTracks = onPlayOnlineTracks,
                            onReloadPlaylists = onReloadPlaylists,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }
                }
            }
        }
    }
}

private data class MineVirtualRow(
    val id: Long,
    val title: String,
    val sub: String,
    val count: Int,
    val icon: ImageVector,
)

@Composable
private fun MineVirtualItem(
    row: MineVirtualRow,
    heartMode: Boolean,
    onClick: () -> Unit,
    onHeartMode: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val density = adaptiveDensity()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = density.touchMin)
            .pressScale()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(scheme.surfaceContainerLow),
        ) {
            Icon(
                imageVector = row.icon,
                contentDescription = null,
                tint = if (heartMode) AccentPink else scheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = row.title,
                style = AppTypography.titleSmall,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = row.sub,
                fontSize = 10.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (heartMode) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .height(26.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(AccentPink.copy(alpha = 0.12f))
                    .pressScale()
                    .clickable(role = Role.Button, onClick = onHeartMode)
                    .padding(horizontal = 10.dp),
            ) {
                Icon(
                    imageVector = androidx.compose.material.icons.Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = AccentPink,
                    modifier = Modifier.size(12.dp),
                )
                Text(
                    text = stringResource(R.string.nav2_heart_mode),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AccentPink,
                )
            }
        } else {
            Text(
                text = "${row.count}",
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}
