package com.luckylearning.windtone.ui
import com.luckylearning.windtone.ui.theme.windGradientBrush

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.LocalSmoothFlags
import com.luckylearning.windtone.ui.theme.MotionPrefs
import com.luckylearning.windtone.ui.theme.Radius
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.online.OnlineResolver
import com.luckylearning.windtone.data.online.OnlineUrlMemo
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.online.script.LxLoadReport
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * 详情盖在列表上，列表不离开组合。
 *
 * 歌单和排行榜以前在 [AnimatedContent] 里用 if/else 把列表换成详情。
 * 进详情时列表被移出组合，返回时用原来的滚动状态装回一个新节点。
 * 这一下之后两个列表都不再吃纵向滑动。列表留在底层，详情只盖住它。
 */
@Composable
internal fun LxStackedDetail(
    showDetail: Boolean,
    modifier: Modifier = Modifier,
    list: @Composable () -> Unit,
    detail: @Composable () -> Unit,
) {
    val navInstant = LocalSmoothFlags.current.navInstant
    Box(modifier.fillMaxSize()) {
        list()
        AnimatedVisibility(
            visible = showDetail,
            modifier = Modifier.fillMaxSize(),
            enter = if (navInstant) EnterTransition.None
            else slideInHorizontally(tween(MotionPrefs.ms(SettingsMotion.SlideMs))) { width -> width } +
                fadeIn(tween(MotionPrefs.ms(SettingsMotion.FadeMs))),
            exit = if (navInstant) ExitTransition.None
            else slideOutHorizontally(tween(MotionPrefs.ms(SettingsMotion.SlideMs))) { width -> width } +
                fadeOut(tween(MotionPrefs.ms(SettingsMotion.FadeMs))),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                detail()
            }
        }
    }
}

/**
 * 顶栏里的标题，跟菜单 / 返回按钮同一行。
 *
 * [sourceCount] 非空时把「已加载 N 个音源」放在这一行右侧，不再单独占一行。
 * 手机各分区根页都走这里。加载中、零音源、脚本错误仍用 [SourceStatusBanner]，
 * 那几态要整行文案或能点进去管理，塞不进标题旁边。
 *
 * 标题用 [Modifier.weight] 先让位：左右都有按钮、再加上音源数量时，
 * 长标题省略，数量保持一行不换行。
 */
@Composable
internal fun PhonePinnedTitle(
    title: String,
    sourceCount: Int? = null,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedContent(
            targetState = title,
            modifier = Modifier.weight(1f),
            transitionSpec = { SettingsMotion.titleFade() },
            label = "lx-title",
        ) { text ->
            Text(
                text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleLarge,
            )
        }
        if (sourceCount != null) {
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(AppVisual.StatusOk),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(R.string.online_loaded_sources, sourceCount),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
            )
        }
    }
}

/**
 * 平板（有侧栏、但不是车机那套顶栏）仍把大标题放在按钮行下面。
 * 手机各页已经改到 [PhonePinnedTitle]，跟歌单同一行。
 */
@Composable
internal fun PhoneLargeTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 0.dp, bottom = 2.dp),
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
        color = MaterialTheme.colorScheme.onBackground,
        maxLines = 2,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
    )
}

@Composable
internal fun SourceStatusBanner(
    ready: Boolean,
    report: LxLoadReport,
    onManage: () -> Unit,
) {
    if (!ready) {
        Text(
            stringResource(R.string.online_sources_loading),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        return
    }
    if (report.sources.isEmpty()) {
        Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            shape = RoundedCornerShape(Radius.m),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(Radius.m))
                .clickable(onClick = onManage),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Text(
                    stringResource(R.string.online_no_script_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.online_open_sources),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
        return
    }
    // 有音源时不再占一整行：一个小圆点 + 数量，长列表页顶部保持干净
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(AppVisual.StatusOk),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            stringResource(R.string.online_loaded_sources, report.sources.size),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        if (report.errors.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.online_source_errors, report.errors.joinToString("; ")),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun EmptyHint(text: String) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(windGradientBrush()),
            contentAlignment = Alignment.Center,
        ) {
            Icon(AppIcons.MusicNote, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun TrackRow(
    track: OnlineTrack,
    onPlay: () -> Unit,
    onFavorite: () -> Unit,
    /** 已收藏：心形实心 + 主色。以前只有在长按菜单里能收藏、行内没有任何标记，看起来「点了没变」 */
    favorite: Boolean = false,
    /** 非 null 表示正在多选：点按改勾选，不再弹出菜单 */
    selected: Boolean? = null,
    /** 首屏错峰（毫秒）：避免同一帧为整屏行同时发起封面请求 */
    staggerMs: Long = 0L,
    /** 混排列表里的来源角标；单来源页面不传 */
    sourceLabel: String? = null,
    onPlayNext: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    /** 已离线保存到本地下载目录 */
    offline: Boolean = false,
    /** 长按菜单里的跨平台补歌 / 替换入口 */
    onReplace: (() -> Unit)? = null,
    /** 单曲下载：复用整单下载面板的进度/取消/重试；非在线曲目不传 */
    onDownload: (() -> Unit)? = null,
    /** 已离线保存时可移除本地副本 */
    onRemoveOffline: (() -> Unit)? = null,
) {
    var menu by remember { mutableStateOf(false) }
    // 列表标签以「这份音源真能给的最高档」为准；播过之后换成实际档位（补链完成会 +1 计数）
    val revision = OnlineUrlMemo.revision.intValue
    val quality = remember(track.stableKey, revision) { OnlineResolver.displayQuality(track) }
    Box {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(Radius.m),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("track-row")
                .pressScale()
                .clip(RoundedCornerShape(Radius.m))
                .combinedClickable(
                    onClick = onPlay,
                    onLongClick = if (selected == null) ({ menu = true }) else null,
                ),
        ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selected != null) {
                Checkbox(checked = selected, onCheckedChange = null)
                Spacer(Modifier.width(2.dp))
            }
            LxTrackCover(
                track = track,
                targetPx = COVER_PX,
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(Radius.m),
                initialSize = 16.sp,
                staggerMs = staggerMs,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    track.title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    // 时长未知（0）时公共 formatDuration 给 "--:--"，这里当空处理，
                    // 免得每条搜索结果的副行都挂一个占位时长
                    listOf(track.displayArtist, track.album.orEmpty(), formatDuration(track.durationMs))
                        .filter { it.isNotBlank() && it != "--:--" }
                        .joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (sourceLabel != null) {
                    Text(
                        sourceLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (offline || track.vip) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (offline) {
                            Text(
                                stringResource(R.string.online_detail_offline),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (offline && track.vip) Spacer(Modifier.width(6.dp))
                        if (track.vip) {
                            Text(
                                stringResource(R.string.online_detail_viplabel),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
            if (quality != null) {
                Spacer(Modifier.width(6.dp))
                Text(
                    quality.shortLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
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
        AppMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.online_play_this)) },
                onClick = { menu = false; onPlay() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.online_favorite)) },
                onClick = { menu = false; onFavorite() },
            )
            if (onPlayNext != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.ss_play_next)) },
                    onClick = { menu = false; onPlayNext() },
                )
            }
            if (onAddToPlaylist != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.ss_add_to_playlist)) },
                    onClick = { menu = false; onAddToPlaylist() },
                )
            }
            if (onDownload != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.online_detail_download_one)) },
                    onClick = { menu = false; onDownload() },
                )
            }
            if (offline && onRemoveOffline != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.online_detail_remove_offline)) },
                    onClick = { menu = false; onRemoveOffline() },
                )
            }
            if (onReplace != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.online_detail_replace)) },
                    onClick = { menu = false; onReplace() },
                )
            }
        }
    }
}

