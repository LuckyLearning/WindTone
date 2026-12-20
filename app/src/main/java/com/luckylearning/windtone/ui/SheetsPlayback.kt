@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package com.luckylearning.windtone.ui

import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.online.BuiltInSearch
import com.luckylearning.windtone.data.online.OnlineKeys
import com.luckylearning.windtone.data.online.OnlineUrlMemo
import com.luckylearning.windtone.data.online.source.Quality
import androidx.compose.ui.platform.LocalContext
import com.luckylearning.windtone.data.OverlayPreset
import com.luckylearning.windtone.data.OverlayPresetParams
import com.luckylearning.windtone.data.OverlayPresetTracker
import com.luckylearning.windtone.data.OVERLAY_FACTORY_PARAMS
import com.luckylearning.windtone.data.currentOverlayPreset
import com.luckylearning.windtone.data.overlayPresetLabel
import com.luckylearning.windtone.state.QueueEntry
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luckylearning.windtone.playback.SleepTimer
import com.luckylearning.windtone.ui.theme.glassContainerColor

/**
 * 播放相关的底部弹层：播放队列、睡眠定时、播放设置（歌词缩放与偏移等）。
 *
 * 从 Sheets.kt 按「页面」拆出（v1.1.37）：原文件 1015 行混着四类互不相干的面板，
 * 改一处要整份读。拆分后按域分四个文件，本文件只留播放域。
 */

// ================================================================ 播放队列

@Composable
fun QueueSheet(
    queue: List<QueueEntry>,
    /** 队列来源（歌单 / 榜单 / 我的列表名）；空串不显示这一行 */
    origin: String = "",
    /** 当前曲是否正在播放：只影响当前行「三柱」是跳动还是冻结 */
    isPlaying: Boolean = false,
    onClose: () -> Unit,
    onJump: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onSaveAsPlaylist: () -> Unit = {},
    onClear: () -> Unit = {},
    onShuffleOrder: () -> Unit = {},
    /** 本次会话刚听过的曲目（最近在前）；给「刚听过」区恢复误切走的歌 */
    recentPlayed: List<Song> = emptyList(),
    onReplayRecent: (Song) -> Unit = {},
    onPlayNextRecent: (Song) -> Unit = {},
    /** 行车防误触：车机形态下把「清空队列」收进「更多操作」折叠区 */
    carMode: Boolean = false,
) {
    AppSheet(onDismissRequest = onClose, containerColor = glassContainerColor()) {
        QueueSheetBody(
            queue = queue,
            origin = origin,
            isPlaying = isPlaying,
            snapshots = { QueueSnapshotsSection() },
            onJump = onJump,
            onRemove = onRemove,
            onMove = onMove,
            onSaveAsPlaylist = onSaveAsPlaylist,
            onClear = onClear,
            onShuffleOrder = onShuffleOrder,
            recentPlayed = recentPlayed,
            onReplayRecent = onReplayRecent,
            onPlayNextRecent = onPlayNextRecent,
            carMode = carMode,
        )
    }
}

/**
 * 队列弹层的内容本体（不含 `ModalBottomSheet` 外壳）。
 *
 * 抽出来有两个目的：①空队列不再是一片空白，给出明确引导（清空/存为列表保持禁用）；
 * ②能直接在 Robolectric Compose 测试里挂载。[snapshots] 由调用方注入
 * （生产传 `QueueSnapshotsSection`，测试可留空避免读磁盘与 Application 容器）。
 */
@Composable
internal fun QueueSheetBody(
    queue: List<QueueEntry>,
    origin: String = "",
    isPlaying: Boolean = false,
    snapshots: @Composable () -> Unit = {},
    onJump: (Int) -> Unit = { _ -> },
    onRemove: (Int) -> Unit = { _ -> },
    onMove: (Int, Int) -> Unit = { _, _ -> },
    onSaveAsPlaylist: () -> Unit = {},
    onClear: () -> Unit = {},
    onShuffleOrder: () -> Unit = {},
    recentPlayed: List<Song> = emptyList(),
    onReplayRecent: (Song) -> Unit = {},
    onPlayNextRecent: (Song) -> Unit = {},
    carMode: Boolean = false,
) {
    // A3 清空要二次确认，避免车机误触一把清空
    var confirmClear by remember { mutableStateOf(false) }
    // 车机再折一道：清空队列藏在「更多操作」里，误触概率从两次点击降到三次
    var moreOpen by rememberSaveable { mutableStateOf(false) }
    // 「刚听过」默认收起：不抢队列的位置，要用时展开
    var recentOpen by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp),
        ) {
            Icon(AppIcons.QueueMusic, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    pluralStringResource(R.plurals.queue_sheet_title, queue.size, queue.size),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                // 从歌单 / 榜单 / 我的列表点进来的，这里写清这一串歌是哪来的；
                // 直接点单曲（没有具体集合）时不留空行。
                if (origin.isNotBlank()) {
                    Text(
                        stringResource(R.string.queue_origin_from, origin),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        // A3/A4：清空 / 打乱顺序（改物理序，不是随机播放模式）+ 原有「存为歌单」
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
        ) {
            TextButton(
                onClick = {
                    confirmClear = false
                    onShuffleOrder()
                },
                enabled = queue.size > 1,
            ) { Text(stringResource(R.string.queue_shuffle_order)) }
            TextButton(
                onClick = onSaveAsPlaylist,
                enabled = queue.isNotEmpty(),
            ) { Text(stringResource(R.string.queue_save_as_playlist)) }
            if (carMode) {
                TextButton(onClick = { moreOpen = !moreOpen }) {
                    Text(stringResource(R.string.car_more_actions))
                }
            }
            if (!carMode || moreOpen) {
                if (confirmClear) {
                    TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) }
                    TextButton(
                        onClick = {
                            confirmClear = false
                            onClear()
                        },
                        enabled = queue.isNotEmpty(),
                    ) {
                        Text(stringResource(R.string.queue_confirm_clear), color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    TextButton(
                        onClick = { confirmClear = true },
                        enabled = queue.isNotEmpty(),
                    ) { Text(stringResource(R.string.queue_clear)) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        // 多播放队列快照（竞品借鉴：Musicolet / Symfonium）：保存 / 恢复 / 删除
        snapshots()
        Spacer(Modifier.height(4.dp))
        // 「刚听过」（v1.3.80）：本次会话离开的曲目，点一下重新播放、行尾插到下一首。
        // 当前正在播的那首不进这个列表（它已经在队列里高亮显示了）。
        val currentKey = queue.firstOrNull { it.isCurrent }?.mediaId
        val recent = recentPlayed.filter { it.stableKey != currentKey }.take(20)
        if (recent.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { recentOpen = !recentOpen }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Icon(
                    imageVector = AppIcons.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.queue_recent_title, recent.size),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = if (recentOpen) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (recentOpen) {
                Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                    recent.forEach { song ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onReplayRecent(song) }
                                .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    song.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    song.artistOrUnknown,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { onPlayNextRecent(song) }) {
                                Icon(
                                    imageVector = AppIcons.PlaylistAdd,
                                    contentDescription = stringResource(R.string.queue_recent_play_next),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
        if (queue.isEmpty()) {
            // 空队列不是「坏了」：队列清空 / 尚未开播时给引导，而不是留一块空白；
            // 快照区仍留在上面，用户可以直接恢复之前存下的队列。
            QueueEmptyHint()
        } else {
            // 固定 420dp 在矮屏（平板横屏 / 车机）会连标题一起越过屏高 70%，
            // 改为「上限 = 屏高 60%」，队列短时按内容收缩。
            LazyColumn(Modifier.heightIn(max = sheetMaxHeight(0.60f))) {
                itemsIndexed(queue, key = { _, e -> "${e.index}-${e.mediaId}" }) { _, entry ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onJump(entry.index) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        // 当前曲沿用歌曲列表同一套「三柱」标识（正在播放跳动 / 暂停冻结），
                        // 不再用孤立的「▶」字符；其余条目显示序号。
                        Box(Modifier.width(28.dp), contentAlignment = Alignment.CenterStart) {
                            if (entry.isCurrent) {
                                NowPlayingBars(isPlaying = isPlaying)
                            } else {
                                Text(
                                    text = "${entry.index + 1}",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                entry.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (entry.isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (entry.isCurrent) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                entry.artist,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { onMove(entry.index, entry.index - 1) }, enabled = entry.index > 0) {
                            Icon(
                                Icons.Filled.KeyboardArrowUp, contentDescription = stringResource(R.string.move_up),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { onMove(entry.index, entry.index + 1) }, enabled = entry.index < queue.size - 1) {
                            Icon(
                                Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.move_down),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { onRemove(entry.index) }) {
                            Icon(
                                Icons.Filled.Close, contentDescription = stringResource(R.string.cd_remove),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** 空队列引导：图标 + 一句状态 + 一句下一步（与列表空态「标题 + 说明」同构）。 */
@Composable
private fun QueueEmptyHint() {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(56.dp).clip(CircleShape).background(scheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = AppIcons.QueueMusic,
                contentDescription = null,
                tint = scheme.onPrimaryContainer,
                modifier = Modifier.size(26.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.qm_queue_empty),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.queue_empty_body),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            lineHeight = 18.sp,
        )
    }
}


// ================================================================ 睡眠定时

@Composable
fun SleepSheet(
    onClose: () -> Unit,
    onSet: (Int) -> Unit,
    onEndOfSong: () -> Unit,
    onEndOfAlbum: () -> Unit,
    onEndOfQueue: () -> Unit,
    onAfterSongs: (Int) -> Unit,
    onCancel: () -> Unit,
) {
    val remaining by SleepTimer.remainingMs.collectAsState()
    // G5：自定义分钟输入状态（放 composable 顶层，避免跟 forEach 同层抖动）
    var customMinutesText by remember { mutableStateOf("") }
    var customMinutesError by remember { mutableStateOf(false) }
    // H6：再播 N 首自定义输入（与自定义分钟同形）
    var customSongsText by remember { mutableStateOf("") }
    var customSongsError by remember { mutableStateOf(false) }
    AppSheet(onDismissRequest = onClose, containerColor = glassContainerColor()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Text(stringResource(R.string.sleep_timer_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (remaining > 0) {
                val mins = remaining / 60000
                val secs = (remaining % 60000) / 1000
                Text(
                    stringResource(R.string.sleep_remaining_pause, mins, secs),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            listOf(15, 30, 60, 90).forEach { m ->
                Text(
                    stringResource(R.string.sleep_minutes_pause, m),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSet(m) }
                        .padding(vertical = 12.dp, horizontal = 8.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            // G5：自定义分钟。预设之外任意 1～720；校验失败只标红，不关 Sheet。
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.sleep_custom_minutes),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = customMinutesText,
                    onValueChange = { raw ->
                        customMinutesText = raw.filter { it.isDigit() }.take(4)
                        customMinutesError = false
                    },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text(stringResource(R.string.sleep_minutes_hint)) },
                    isError = customMinutesError,
                    supportingText = if (customMinutesError) {
                        { Text(stringResource(R.string.sleep_minutes_error)) }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Spacer(Modifier.width(8.dp))
                TextButton(
                    onClick = {
                        val parsed = customMinutesText.toIntOrNull()
                        if (parsed == null || parsed !in 1..720) {
                            customMinutesError = true
                        } else {
                            onSet(SleepTimer.clampCustomMinutes(parsed))
                        }
                    },
                ) {
                    Text(stringResource(R.string.ok))
                }
            }
            Text(
                stringResource(R.string.sleep_end_of_song),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onEndOfSong() }
                    .padding(vertical = 12.dp, horizontal = 8.dp),
                style = MaterialTheme.typography.bodyLarge,
            )
            // 倒计时 / 播完当前曲 / 播完当前专辑之外，再补「播完当前队列」。
            // 这一档适合「整张专辑听完」的场景：专辑里的曲目在队列里连排，等最后
            // 一首放完才停；没有专辑信息时按「播完当前曲」处理（见 PlaybackEngine）。
            Text(
                stringResource(R.string.sleep_end_of_album),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onEndOfAlbum() }
                    .padding(vertical = 12.dp, horizontal = 8.dp),
                style = MaterialTheme.typography.bodyLarge,
            )
            // A2：整份队列听完再停。与「播完当前专辑」并列；时长按队列顺序累加到队尾一次。
            Text(
                stringResource(R.string.sleep_end_of_queue),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onEndOfQueue() }
                    .padding(vertical = 12.dp, horizontal = 8.dp),
                style = MaterialTheme.typography.bodyLarge,
            )
            // H6：再播 N 首。当前正在播的算第 1；预设 1/3/5/10 + 自定义 1～100。
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.sleep_after_n_songs_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
            listOf(1, 3, 5, 10).forEach { n ->
                Text(
                    pluralStringResource(R.plurals.sleep_after_n_songs, n, n),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onAfterSongs(n) }
                        .padding(vertical = 12.dp, horizontal = 8.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = customSongsText,
                    onValueChange = { raw ->
                        customSongsText = raw.filter { it.isDigit() }.take(3)
                        customSongsError = false
                    },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text(stringResource(R.string.sleep_songs_hint)) },
                    isError = customSongsError,
                    supportingText = if (customSongsError) {
                        { Text(stringResource(R.string.sleep_songs_error)) }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Spacer(Modifier.width(8.dp))
                TextButton(
                    onClick = {
                        val parsed = customSongsText.toIntOrNull()
                        if (parsed == null || parsed !in 1..100) {
                            customSongsError = true
                        } else {
                            onAfterSongs(SleepTimer.clampSongCount(parsed))
                        }
                    },
                ) {
                    Text(stringResource(R.string.ok))
                }
            }
            if (remaining > 0) {
                Text(
                    stringResource(R.string.sleep_cancel_timer),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onCancel() }
                        .padding(vertical = 12.dp, horizontal = 8.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

// ================================================================ 播放设置（分组抽屉）

/**
 * 播放页的「更多」入口。
 *
 * 原先是一个塞了 13 个条目的下拉菜单，找一项要扫一整个列表。
 * 这里按「音效 / 场景 / 睡眠 / 歌词」分组，需要连续调节的项目直接内嵌滑块。
 */
@Composable
fun PlayerOptionsSheet(
    lyricScale: Float,
    lyricOffsetMs: Int,
    sleepRemainingMs: Long,
    /** 车机：场景芯片用更大触控目标 */
    carMode: Boolean = false,
    onLyricScale: (Float) -> Unit,
    onLyricOffset: (Int) -> Unit,
    onResetOffset: () -> Unit,
    onOpenEq: () -> Unit,
    onOpenSleep: () -> Unit,
    onExportLyrics: () -> Unit,
    onSearchLyrics: () -> Unit = {},
    /** 加入指定列表（播放页内唯一的「存到某个歌单」入口） */
    onAddToPlaylist: () -> Unit = {},
    /** 下载当前歌曲到下载目录（仅在线曲显示；v1.3.76） */
    onDownloadSong: () -> Unit = {},
    showDownload: Boolean = false,
    /** 打开歌曲评论（只读，洛雪同款；车机版同样显示） */
    onOpenComments: () -> Unit = {},
    onAudioInfo: () -> Unit,
    /** 悬浮歌词开关（右侧 ✓ 表示已开启） */
    lyricOverlay: Boolean,
    /** 是否已拿到「显示悬浮窗」授权；未授权时点击会去系统授权页 */
    canDrawOverlay: Boolean,
    onToggleLyricOverlay: () -> Unit,
    /**
     * 当前悬浮歌词「样式预设」展示名（v1.1.78，反推匹配得到：
     * 预设名 / 「默认预设」/「自定义」）。空串时退回「默认预设」。
     */
    overlayPresetLabel: String = "",
    /** 打开「悬浮窗样式」速选面板（FR-02） */
    onOpenOverlayStyle: () -> Unit = {},
    /** 当前播放曲（在线曲时用于显示实际音质 / 来源 / 换源入口） */
    currentSong: Song? = null,
    /** 切换在线起始音质（`""` = 最高可用），立即生效并重载当前在线曲 */
    onOnlineQuality: (String) -> Unit = {},
    /** 换个源重播当前在线曲 */
    onSwitchSource: () -> Unit = {},
    /** C2 A-B 循环：当前 A/B（毫秒，null=未设） */
    abLoopAMs: Long? = null,
    abLoopBMs: Long? = null,
    abLoopFromLyric: Boolean = false,
    onMarkAbLoopA: () -> Unit = {},
    onMarkAbLoopB: () -> Unit = {},
    onClearAbLoop: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    AppSheet(onDismissRequest = onDismiss, containerColor = glassContainerColor()) {
        Column(
            Modifier
                .fillMaxWidth()
                // 2026-10-22 用户要求：最高屏高 70%，内容比这长就内部滚动 ——
                // 平板横屏上这层会被顶到底部控制键底下，最后一项「导出歌词」看不见。
                .heightIn(max = sheetMaxHeight())
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            Text(stringResource(R.string.cd_player_options), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

            SectionLabel(stringResource(R.string.po_section_current_song))
            // 在线曲：实际音质 / 来源一目了然，并可在此直接切起始音质、换源重播（v1.3.80）。
            // 读 revision 订阅备忘录变化：取址完成 / 换源后标签自动变成「实际」档位。
            val current = currentSong
            if (current != null && OnlineKeys.isOnlineKey(current.stableKey)) {
                val context = LocalContext.current
                val prefs = remember { Prefs(context) }
                var qualityPref by remember { mutableStateOf(prefs.onlineQuality) }
                var qualityExpanded by remember { mutableStateOf(false) }
                val revision = OnlineUrlMemo.revision.intValue
                val resolved = remember(current.stableKey, revision) {
                    OnlineUrlMemo.peek(current.stableKey)
                }
                val onlineKey = OnlineKeys.parse(current.stableKey)
                val sourceName = resolved?.sourceName?.takeIf { it.isNotBlank() }
                    ?: BuiltInSearch.SOURCE_NAMES[onlineKey?.sourceId] ?: onlineKey?.sourceId.orEmpty()
                val prefLabel = if (qualityPref.isBlank()) stringResource(R.string.online_quality_auto)
                else Quality.of(qualityPref)?.label ?: qualityPref
                val qualitySubtitle = if (resolved != null) {
                    val requested = resolved.requested
                    val q = if (requested != null && resolved.quality.ordinal < requested.ordinal) {
                        stringResource(R.string.online_quality_downgraded, resolved.quality.label)
                    } else resolved.quality.label
                    stringResource(R.string.po_online_quality_sub, q, sourceName, prefLabel)
                } else {
                    stringResource(R.string.po_online_quality_pending, prefLabel)
                }
                OptionRow(
                    icon = AppIcons.MusicNote,
                    title = stringResource(R.string.po_online_quality),
                    subtitle = qualitySubtitle,
                    onClick = { qualityExpanded = !qualityExpanded },
                )
                if (qualityExpanded) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(start = 12.dp, bottom = 6.dp),
                    ) {
                        (listOf("") + Quality.BY_QUALITY.map { it.id }).forEach { id ->
                            LxFilterChip(
                                selected = qualityPref == id,
                                onClick = {
                                    qualityPref = id
                                    onOnlineQuality(id)
                                },
                                label = {
                                    Text(
                                        if (id.isBlank()) stringResource(R.string.online_quality_auto)
                                        else Quality.of(id)?.label ?: id,
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                },
                            )
                        }
                    }
                }
                OptionRow(
                    icon = AppIcons.Reset,
                    title = stringResource(R.string.po_switch_source),
                    subtitle = stringResource(R.string.po_switch_source_sub),
                    onClick = onSwitchSource,
                )
            }
            OptionRow(
                icon = AppIcons.Info,
                title = stringResource(R.string.po_audio_info),
                subtitle = stringResource(R.string.po_audio_info_sub),
                onClick = onAudioInfo,
            )
            // 想把这歌收进某个歌单：播放页此前只能靠曲库长按菜单，播放中根本走不到
            OptionRow(
                icon = AppIcons.PlaylistAdd,
                title = stringResource(R.string.po_add_to_list),
                subtitle = stringResource(R.string.po_add_to_list_sub),
                onClick = onAddToPlaylist,
            )
            // 下载当前在线曲到下载目录（v1.3.76）：本地曲不需要下载，故仅在在线曲显示。
            if (showDownload) {
                OptionRow(
                    icon = AppIcons.Download,
                    title = stringResource(R.string.po_download_song),
                    subtitle = stringResource(R.string.po_download_song_sub),
                    onClick = onDownloadSong,
                )
            }
            // 当前歌词缺失 / 对不上时的兜底入口：搜索平台歌词并手动选定。
            OptionRow(
                icon = AppIcons.Search,
                title = stringResource(R.string.lyrics_search),
                subtitle = stringResource(R.string.lyrics_search_sub),
                onClick = onSearchLyrics,
            )
            // 评论在洛雪是播放页的独立子页，这里给同位置的入口（车机也显示）
            OptionRow(
                icon = AppIcons.Comment,
                title = stringResource(R.string.comment_entry),
                subtitle = stringResource(R.string.comment_entry_sub),
                onClick = onOpenComments,
            )

            SectionLabel(stringResource(R.string.po_section_effects))
            OptionRow(
                icon = AppIcons.Tune,
                title = stringResource(R.string.po_eq_effects),
                subtitle = stringResource(R.string.po_eq_effects_sub),
                onClick = onOpenEq,
            )

            SectionLabel(stringResource(R.string.scene_section))
            SceneChipsRow(large = carMode, showHint = true)
            Spacer(Modifier.height(8.dp))

            SectionLabel(stringResource(R.string.sleep_timer_title))
            OptionRow(
                icon = AppIcons.Bedtime,
                title = stringResource(R.string.po_stop_playback_timer),
                subtitle = if (sleepRemainingMs > 0) {
                    stringResource(
                        R.string.po_sleep_remaining,
                        sleepRemainingMs / 60000,
                        (sleepRemainingMs % 60000) / 1000,
                    )
                } else {
                    stringResource(R.string.po_sleep_off)
                },
                onClick = onOpenSleep,
            )

            SectionLabel(stringResource(R.string.po_section_ab_loop))
            Text(
                text = when {
                    abLoopFromLyric && abLoopAMs != null && abLoopBMs != null ->
                        stringResource(
                            R.string.po_ab_line_looping,
                            formatAbClock(abLoopAMs),
                            formatAbClock(abLoopBMs),
                        )
                    abLoopAMs != null && abLoopBMs != null ->
                        stringResource(
                            R.string.po_ab_range,
                            formatAbClock(abLoopAMs),
                            formatAbClock(abLoopBMs),
                        )
                    abLoopAMs != null ->
                        stringResource(R.string.po_ab_a_set, formatAbClock(abLoopAMs))
                    else -> stringResource(R.string.po_ab_hint)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp),
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = onMarkAbLoopA, modifier = Modifier.weight(1f)) {
                    Text(if (abLoopAMs != null) stringResource(R.string.po_ab_reset_a) else stringResource(R.string.po_ab_set_a))
                }
                OutlinedButton(onClick = onMarkAbLoopB, modifier = Modifier.weight(1f)) {
                    Text(if (abLoopBMs != null) stringResource(R.string.po_ab_reset_b) else stringResource(R.string.po_ab_set_b))
                }
                if (abLoopAMs != null || abLoopBMs != null) {
                    TextButton(onClick = onClearAbLoop) {
                        Text(if (abLoopFromLyric) stringResource(R.string.po_ab_exit_line) else stringResource(R.string.po_ab_clear))
                    }
                }
            }

            SectionLabel(stringResource(R.string.po_section_lyrics))
            // 悬浮歌词放在「歌词」分组第一位：它是这首歌「往哪儿显示」最常用的一个选择，
            // 比导出歌词高频得多。右侧 ✓ 即"已开启"，与 OptionRow 的规范一致（不带箭头）。
            OptionRow(
                icon = AppIcons.Lyrics,
                title = stringResource(R.string.po_desktop_lyrics),
                subtitle = run {
                    val defaultPreset = stringResource(R.string.po_default_preset)
                    when {
                        lyricOverlay -> stringResource(
                            R.string.po_desktop_lyrics_on,
                            overlayPresetLabel.ifBlank { defaultPreset },
                        )
                        !canDrawOverlay -> stringResource(R.string.po_desktop_lyrics_need_perm)
                        else -> stringResource(R.string.po_desktop_lyrics_off)
                    }
                },
                selected = lyricOverlay,
                onClick = onToggleLyricOverlay,
            )
            // v1.1.78 歌词菜单升级（FR-01，D2 拍板落点=本弹层）：开关副标题报当前预设名，
            // 换样式走下一行的速选面板——播放中完成「开关 / 换样式」不用退出播放页。
            OptionRow(
                icon = AppIcons.Palette,
                title = stringResource(R.string.po_overlay_style),
                subtitle = run {
                    val defaultPreset = stringResource(R.string.po_default_preset)
                    stringResource(
                        R.string.po_overlay_style_sub,
                        overlayPresetLabel.ifBlank { defaultPreset },
                    )
                },
                onClick = onOpenOverlayStyle,
            )
            LyricScaleControl(scale = lyricScale, onScale = onLyricScale)
            LyricOffsetControl(
                offsetMs = lyricOffsetMs,
                onOffset = onLyricOffset,
                onReset = onResetOffset,
            )
            OptionRow(
                icon = AppIcons.Lyrics,
                title = stringResource(R.string.po_export_lrc),
                subtitle = stringResource(R.string.po_export_lrc_sub),
                onClick = onExportLyrics,
            )

            Spacer(Modifier.height(28.dp))
        }
    }
}

/**
 * 弹层里的小节标题（`labelMedium` + primary 色）。
 *
 * `internal` 而不是 `private`：均衡器弹层拆到 `EqSheet.kt` 之后也要用它
 * （同包可见，不必 import）—— 与 [ResetButton] 落在 Common.kt 是同一条理由，
 * 别在第二个文件里再复制一份。
 */

@Composable
private fun LyricScaleControl(scale: Float, onScale: (Float) -> Unit) {
    var local by remember(scale) { mutableFloatStateOf(scale) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.po_lyric_size), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(
                "%.0f%%".format(local * 100),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = local,
            onValueChange = { local = it },
            onValueChangeFinished = { onScale(local) },
            valueRange = 0.7f..1.6f,
        )
    }
}

/** 歌词时间轴偏移：轻点 ±0.5s 粗调、±0.1s 细调；负值表示歌词延后，逐曲记忆 */
@Composable
internal fun LyricOffsetControl(offsetMs: Int, onOffset: (Int) -> Unit, onReset: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.po_lyric_offset), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.po_lyric_offset_sub, offsetMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onReset, enabled = offsetMs != 0) { Text(stringResource(R.string.po_reset)) }
        }
        // 逐曲偏移常见误差是 100~300ms：只给 ±0.5s 永远对不齐，多一排 ±0.1s 细调
        // 比长按隐藏手势更好发现；负向在左、正向在右，中间留空形成对照。
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        ) {
            OffsetStepButton("-0.5s", -500, onOffset)
            OffsetStepButton("-0.1s", -100, onOffset)
            Spacer(Modifier.weight(1f))
            OffsetStepButton("+0.1s", 100, onOffset)
            OffsetStepButton("+0.5s", 500, onOffset)
        }
    }
}

@Composable
private fun OffsetStepButton(label: String, delta: Int, onOffset: (Int) -> Unit) {
    TextButton(
        onClick = { onOffset(delta) },
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
    ) { Text(label, maxLines = 1) }
}

// ================================================================ 悬浮窗样式速选面板（v1.1.78）

/**
 * 「悬浮窗样式」速选面板（FR-02 / FR-03，设计文档 §6.1 / §7）。
 *
 * 车机三套（carOnly）只在车载模式出现（D3）；点任意预设**立即批量写盘并生效**
 * （FR-03，服务每帧读 Prefs，无需重启）。面板内不做二次确认——样式可以随时
 * 一键换回，误触成本为零。
 *
 * 差异参数卡：chips 下方常驻一张卡，展示选中预设的一句话定位 + 关键参数摘要
 * （[OverlayPreset.summary]），让用户在点下去之前就知道这一套长什么样。
 *
 * 「已修改 / 恢复预设原值」（FR-04）：反推匹配失败（自定义）且本会话套用过某套
 * 预设时出现；恢复 = 把那套预设的快照原样重写一遍（R2）。
 */
@Composable
fun OverlayStyleSheet(
    carMode: Boolean,
    /** 调用方的当前悬浮歌词参数（用于反推当前预设与「已修改」判定） */
    currentParams: OverlayPresetParams,
    /** 套用预设（批量写盘 + 生效） */
    onApply: (OverlayPreset) -> Unit,
    /** 「更多设置…」：跳完整设置页（设置 → 歌词 → 桌面悬浮歌词） */
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val current = currentOverlayPreset(currentParams)
    // 差异参数卡高亮哪套：优先当前命中，其次本会话最近套用（改乱了想看原貌时用）
    val highlighted = current
        ?: OverlayPresetTracker.lastAppliedId?.let { OverlayPreset.byId(it) }
        // DEFAULT_ID 是写死的常量，预设表改动时容易漏改导致 byId 返回 null；
        // 再退一层到列表首项，保证这里永远有值。
        ?: OverlayPreset.byId(OverlayPreset.DEFAULT_ID)
        ?: OverlayPreset.ALL.first()
    val modified = current == null &&
        currentParams != OVERLAY_FACTORY_PARAMS &&
        OverlayPresetTracker.lastAppliedId != null
    // chips 选中态跟手：点下去即套用（FR-03），本地立刻高亮，不等状态回流
    var selectedId by remember { mutableStateOf(highlighted.id) }
    if (OverlayPreset.byId(selectedId) == null) selectedId = highlighted.id

    AppSheet(onDismissRequest = onDismiss, containerColor = glassContainerColor()) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = sheetMaxHeight())
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Text(stringResource(R.string.ov_style_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(R.string.ov_style_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
            Spacer(Modifier.height(10.dp))
            val pool = if (carMode) OverlayPreset.ALL else OverlayPreset.PHONE
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pool.forEach { preset ->
                    FilterChip(
                        selected = preset.id == selectedId,
                        onClick = {
                            selectedId = preset.id
                            onApply(preset)
                        },
                        label = { Text(preset.displayName, fontSize = 13.sp) },
                    )
                }
            }
            // 差异参数卡：当前高亮预设的定位 + 关键参数，点之前心里有数
            val shown = OverlayPreset.byId(selectedId) ?: highlighted
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    .padding(12.dp),
            ) {
                Text(shown.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    shown.tagline,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Text(
                    shown.summary(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            // FR-04：参数被改乱（自定义）且本会话套用过 → 给一键还原
            if (modified) {
                OverlayPresetTracker.lastAppliedId?.let { OverlayPreset.byId(it) }?.let { last ->
                    Text(
                        stringResource(R.string.ov_style_modified, last.displayName),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                selectedId = last.id
                                onApply(last)
                            }
                            .padding(vertical = 12.dp, horizontal = 4.dp),
                    )
                }
            }
            Text(
                stringResource(R.string.ov_more_settings),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        onDismiss()
                        onOpenSettings()
                    }
                    .padding(vertical = 12.dp, horizontal = 4.dp),
            )
            Spacer(Modifier.height(20.dp))
        }
    }
}


private fun formatAbClock(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L).toInt()
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}
