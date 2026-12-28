package com.luckylearning.windtone.ui

import androidx.compose.ui.res.stringResource
import com.luckylearning.windtone.R
import com.luckylearning.windtone.voice.BydVoiceBridge

import android.content.Context
import com.luckylearning.windtone.data.DataMaintenance
import com.luckylearning.windtone.data.DownloadRoute
import com.luckylearning.windtone.data.SettingsDefaults
import com.luckylearning.windtone.data.ThemeMode
import com.luckylearning.windtone.data.UpdateChecker
import com.luckylearning.windtone.ui.theme.PerformanceMode
import com.luckylearning.windtone.data.buildLibraryStats
import com.luckylearning.windtone.data.formatByteSize
import com.luckylearning.windtone.overlay.LyricOverlayBridge
import com.luckylearning.windtone.overlay.LyricOverlayBus
import com.luckylearning.windtone.overlay.OverlaySnapshot
import com.luckylearning.windtone.playback.AudioFocusController
import com.luckylearning.windtone.playback.FocusLossMode
import com.luckylearning.windtone.state.LibraryUiState
import com.luckylearning.windtone.state.PlayMode
import com.luckylearning.windtone.state.PlayerUiState
import com.luckylearning.windtone.state.UpdateUiState

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luckylearning.windtone.BuildConfig

/**
 * 设置页六个子页的正文（v1.1.6 从 `SettingsScreen.kt` 拆出）。
 *
 * 拆分理由：`SettingsScreen.kt` 一度 **2165 行**，远超本项目 §8.6 定的「600 行/文件」。
 * 拆法只有一条内聚规则 —— **按页面切**，不按「组件 / 工具」这类横切面切：
 * 每个子页连同它自己那几处弹层一起搬过来，页面内用到的显示状态（哪个弹窗开着）
 * 也留在页面里，父级不再替它持有。
 *
 * 这样做的直接后果是 [SettingsScreen] 里那十几个 `var showXxx by remember`
 * 全部消失 —— 它们本来就是「属于某个页面的私事」，放在顶层只是历史原因。
 *
 * ⚠️ 搬迁是**纯位移**：没有改任何逻辑，参数的对应关系由编译器保证
 * （`SettingsScreenTest` 的六张卡导航用例仍会跑一遍入口）。
 */


// ================================================================ 主页 / 外观 / 播放 / 音乐库 四个子页

// ================================================================ 主页（六张分类卡）

@Composable
internal fun SettingsRootPage(
    player: PlayerUiState,
    minSongDurationSec: Int,
    pages: List<SettingsPage>,
    onNavigate: (SettingsPage) -> Unit,
) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    val catalog = remember { SettingsSearchCatalog.entries() }
    val hits = remember(query, catalog) {
        SettingsSearch.filter(catalog, query) { id ->
            SettingsSearch.resolveTitle(context, id)
        }
    }

    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 4.dp),
        singleLine = true,
        placeholder = { Text(stringResource(R.string.set_search_hint)) },
        leadingIcon = {
            Icon(
                Icons.Filled.Search,
                contentDescription = stringResource(R.string.set_search_cd),
            )
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { query = "" }) {
                    Icon(
                        Icons.Filled.Clear,
                        contentDescription = stringResource(R.string.cd_close_search),
                    )
                }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { /* 即时过滤，无需提交 */ }),
    )

    if (query.trim().isNotEmpty()) {
        if (hits.isEmpty()) {
            Text(
                text = stringResource(R.string.set_search_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 32.dp),
                textAlign = TextAlign.Center,
            )
        } else {
            hits.forEach { entry ->
                // 副标题 = 组名 + 「 · 」+（分区名 或 页面标题），命中即可看出归属
                val group = entry.page.searchGroup()
                val sectionLabel = entry.sectionRes?.let { stringResource(it) }
                    ?: entry.page.title
                val subtitle = if (group != null) {
                    "${stringResource(group.labelRes)} · $sectionLabel"
                } else {
                    sectionLabel
                }
                ActionRow(
                    title = SettingsSearch.resolveTitle(context, entry.titleRes),
                    subtitle = subtitle,
                    onClick = { onNavigate(entry.page) },
                    chevron = true,
                )
            }
        }
        return
    }

    // v1.3.84 P2：首页按「常用 / 在线与设备 / 关于与维护」三组扫读；
    // pages 来自用户自定义排序，分组固定、组内顺序沿用 pages 相对顺序。
    SettingsMenuOrder.grouped(pages).forEach { (group, list) ->
        SectionTitle(stringResource(group.labelRes))
        list.forEach { page ->
            SettingsCategoryRow(
                page = page,
                player = player,
                minSongDurationSec = minSongDurationSec,
                onNavigate = onNavigate,
            )
        }
    }
}

/** 首页单张分类卡（7 个 when 分支；分组由调用方负责）。 */
@Composable
private fun SettingsCategoryRow(
    page: SettingsPage,
    player: PlayerUiState,
    minSongDurationSec: Int,
    onNavigate: (SettingsPage) -> Unit,
) {
    when (page) {
        SettingsPage.APPEARANCE -> CategoryRow(
            title = stringResource(R.string.appearance),
            subtitle = stringResource(R.string.theme_colors_car_mode),
            icon = AppIcons.Palette,
            onClick = { onNavigate(SettingsPage.APPEARANCE) },
        )
        SettingsPage.PLAYBACK -> CategoryRow(
            title = stringResource(R.string.playback),
            subtitle = stringResource(R.string.playback_category_summary),
            icon = Icons.Filled.PlayArrow,
            onClick = { onNavigate(SettingsPage.PLAYBACK) },
        )
        SettingsPage.LYRICS -> CategoryRow(
            title = stringResource(R.string.lyrics),
            subtitle = stringResource(R.string.text_size_x_bilingual_lyrics, "%.1f".format(player.lyricScale)),
            icon = AppIcons.LyricsBubble,
            onClick = { onNavigate(SettingsPage.LYRICS) },
        )
        // 2026-10-30：音乐库 → 曲库与存储（维护动作从关于页搬回），摘要跟着换
        SettingsPage.LIBRARY -> CategoryRow(
            title = stringResource(R.string.library_and_storage),
            subtitle = if (minSongDurationSec > 0) {
                stringResource(R.string.stats_cleanup_filters_under, minSongDurationSec)
            } else {
                stringResource(R.string.stats_cleanup_short_audio)
            },
            icon = AppIcons.LibraryMusic,
            onClick = { onNavigate(SettingsPage.LIBRARY) },
        )
        // v1.1.80：更新从独立分类卡降为「关于与诊断」里的入口行
        // 2026-10-30：关于与诊断 → 关于与更新（统计与维护已搬去曲库，诊断降为子页）
        SettingsPage.ABOUT -> CategoryRow(
            title = stringResource(R.string.about_updates),
            subtitle = stringResource(R.string.version_check_for_updates_privacy),
            icon = AppIcons.Info,
            onClick = { onNavigate(SettingsPage.ABOUT) },
        )
        // 融合后这里不再显示「当前音源模式」（模式已取消），改为说明卡片里有什么。
        SettingsPage.ONLINE_HUB -> CategoryRow(
            title = stringResource(R.string.set_lab_online_title),
            subtitle = stringResource(R.string.settings_online_subtitle),
            icon = AppIcons.MusicNote,
            onClick = { onNavigate(SettingsPage.ONLINE_HUB) },
        )
        // 实验室功能 —— 实验性入口先放这里，确认稳定后再移出去
        SettingsPage.LAB -> CategoryRow(
            title = stringResource(R.string.set_lab_title),
            subtitle = stringResource(R.string.online_playback_reorder_menu_experimental),
            icon = AppIcons.Science,
            onClick = { onNavigate(SettingsPage.LAB) },
        )
        else -> Unit
    }
}

// ================================================================ 子页：外观

@Composable
internal fun SettingsAppearancePage(
    player: PlayerUiState,
    themeMode: ThemeMode,
    onThemeMode: (ThemeMode) -> Unit,
    dynamicTheme: Boolean,
    onDynamicTheme: (Boolean) -> Unit,
    materialYou: Boolean,
    onMaterialYou: (Boolean) -> Unit,
    onCarMode: (Boolean) -> Unit,
) {
    // 车载模式的长说明从副标题搬进弹窗，副标题只留一行摘要
    var showCarModeInfo by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val lowPerf by PerformanceMode.low.collectAsStateWithLifecycle()
    val smoothFlags by PerformanceMode.flags.collectAsStateWithLifecycle()

    // ------------------------------------------------ 主题
    SectionTitle(stringResource(R.string.theme))

    // 明暗模式（v1.2.4）：跟随系统 / 浅色 / 深色。
    // 顺序与 `ThemeMode` 枚举一致，选中态直接用 ordinal 比 —— 中间不要插排序逻辑，
    // 否则「点浅色却选中深色」这种错位只能靠肉眼发现。
    val modes = ThemeMode.entries
    ChoiceRow(
        title = stringResource(R.string.theme_mode),
        subtitle = stringResource(R.string.theme_mode_desc),
        options = modes.map { it.displayName() },
        selectedIndex = modes.indexOf(themeMode),
        onSelect = { onThemeMode(modes[it]) },
        onReset = resetAction(themeMode != SettingsDefaults.THEME_MODE) {
            onThemeMode(SettingsDefaults.THEME_MODE)
        },
    )

    SwitchRow(
        title = stringResource(R.string.theme_follows_cover_colors),
        subtitle = stringResource(R.string.extracts_the_dominant_color_from),
        checked = dynamicTheme,
        onCheckedChange = onDynamicTheme,
        onReset = resetAction(dynamicTheme != SettingsDefaults.DYNAMIC_THEME) {
            onDynamicTheme(SettingsDefaults.DYNAMIC_THEME)
        },
    )

    // Material You（跟随壁纸取色，Android 12+）；与封面取色并存时封面优先。
    // 优先级在 MusicPlayerTheme 的取色分支里定死：种子色非空一定走封面派生。
    SwitchRow(
        title = stringResource(R.string.material_you),
        subtitle = stringResource(R.string.material_you_sub),
        checked = materialYou,
        onCheckedChange = onMaterialYou,
        onReset = resetAction(materialYou != SettingsDefaults.MATERIAL_YOU) {
            onMaterialYou(SettingsDefaults.MATERIAL_YOU)
        },
    )

    // ------------------------------------------------ 性能与流畅度
    // 流畅模式：低性能设备/车机自动开启（首次安装写入默认值），这里随时可手动开关。
    SectionTitle(stringResource(R.string.smooth_section))
    SwitchRow(
        title = stringResource(R.string.smooth_mode),
        subtitle = stringResource(
            if (PerformanceMode.autoLow) R.string.smooth_mode_sub_auto else R.string.smooth_mode_sub,
        ),
        checked = lowPerf,
        onCheckedChange = { PerformanceMode.setUserSmooth(context, it) },
        onReset = resetAction(lowPerf != SettingsDefaults.SMOOTH_MODE) {
            PerformanceMode.setUserSmooth(context, SettingsDefaults.SMOOTH_MODE)
        },
    )
    // 流畅模式的子开关：只在总开关打开时出现（关闭时整组隐藏，不在页面上堆无意义的项）。
    if (lowPerf) {
        SwitchRow(
            title = stringResource(R.string.smooth_no_cover),
            subtitle = stringResource(R.string.smooth_no_cover_sub),
            checked = smoothFlags.coverOff,
            onCheckedChange = { PerformanceMode.setUserNoCover(context, it) },
            onReset = resetAction(smoothFlags.coverOff != SettingsDefaults.SMOOTH_NO_COVER) {
                PerformanceMode.setUserNoCover(context, SettingsDefaults.SMOOTH_NO_COVER)
            },
        )
        SwitchRow(
            title = stringResource(R.string.smooth_no_press),
            subtitle = stringResource(R.string.smooth_no_press_sub),
            checked = smoothFlags.pressOff,
            onCheckedChange = { PerformanceMode.setUserNoPress(context, it) },
            onReset = resetAction(smoothFlags.pressOff != SettingsDefaults.SMOOTH_NO_PRESS) {
                PerformanceMode.setUserNoPress(context, SettingsDefaults.SMOOTH_NO_PRESS)
            },
        )
        SwitchRow(
            title = stringResource(R.string.smooth_instant_nav),
            subtitle = stringResource(R.string.smooth_instant_nav_sub),
            checked = smoothFlags.navInstant,
            onCheckedChange = { PerformanceMode.setUserInstantNav(context, it) },
            onReset = resetAction(smoothFlags.navInstant != SettingsDefaults.SMOOTH_INSTANT_NAV) {
                PerformanceMode.setUserInstantNav(context, SettingsDefaults.SMOOTH_INSTANT_NAV)
            },
        )
        SwitchRow(
            title = stringResource(R.string.smooth_no_lyric_anim),
            subtitle = stringResource(R.string.smooth_no_lyric_anim_sub),
            checked = smoothFlags.lyricAnimOff,
            onCheckedChange = { PerformanceMode.setUserNoLyricAnim(context, it) },
            onReset = resetAction(smoothFlags.lyricAnimOff != SettingsDefaults.SMOOTH_NO_LYRIC_ANIM) {
                PerformanceMode.setUserNoLyricAnim(context, SettingsDefaults.SMOOTH_NO_LYRIC_ANIM)
            },
        )
        SwitchRow(
            title = stringResource(R.string.smooth_instant_swipe),
            subtitle = stringResource(R.string.smooth_instant_swipe_sub),
            checked = smoothFlags.swipeInstant,
            onCheckedChange = { PerformanceMode.setUserInstantSwipe(context, it) },
            onReset = resetAction(smoothFlags.swipeInstant != SettingsDefaults.SMOOTH_INSTANT_SWIPE) {
                PerformanceMode.setUserInstantSwipe(context, SettingsDefaults.SMOOTH_INSTANT_SWIPE)
            },
        )
        SwitchRow(
            title = stringResource(R.string.smooth_no_fx),
            subtitle = stringResource(R.string.smooth_no_fx_sub),
            checked = smoothFlags.fxOff,
            onCheckedChange = { PerformanceMode.setUserNoFx(context, it) },
            onReset = resetAction(smoothFlags.fxOff != SettingsDefaults.SMOOTH_NO_FX) {
                PerformanceMode.setUserNoFx(context, SettingsDefaults.SMOOTH_NO_FX)
            },
        )
    }

    // ------------------------------------------------ 车载
    SectionTitle(stringResource(R.string.car))
    // 副标题原文 180 字，一条设置项就占掉大半屏；详细说明移到标题旁的「?」弹窗
    SwitchRow(
        title = stringResource(R.string.car_mode),
        subtitle = stringResource(R.string.opens_on_the_player_large),
        checked = player.carMode,
        onCheckedChange = onCarMode,
        onInfo = { showCarModeInfo = true },
        onReset = resetAction(player.carMode != SettingsDefaults.CAR_MODE) {
            onCarMode(SettingsDefaults.CAR_MODE)
        },
    )

    // G7 蓝牙自动车机
    BtAutoCarSettingsSection()

    // 车载模式的长说明：副标题只留一行摘要（原来 180 字把一条设置项撑成大半屏）
    if (showCarModeInfo) {
        AppDialog(
            onDismissRequest = { showCarModeInfo = false },
            title = { Text(stringResource(R.string.car_mode)) },
            text = {
                Text(
                    stringResource(R.string.opens_the_player_directly_and),
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(onClick = { showCarModeInfo = false }) { Text(stringResource(R.string.got_it)) }
            },
        )
    }
}

// ================================================================ 子页：播放

/** 音频焦点丢失策略的档位展示名（顺序与 FocusLossMode 枚举一致） */
@Composable
private fun focusLossModeLabel(mode: FocusLossMode): String = stringResource(
    when (mode) {
        FocusLossMode.STANDARD -> R.string.focus_loss_standard
        FocusLossMode.DUCK -> R.string.focus_loss_duck
        FocusLossMode.KEEP_PLAYING -> R.string.focus_loss_keep
    },
)

/** 音频焦点丢失策略各档的效果说明（顺序与 FocusLossMode 枚举一致） */
@Composable
private fun focusLossModeDesc(mode: FocusLossMode): String = stringResource(
    when (mode) {
        FocusLossMode.STANDARD -> R.string.focus_loss_standard_desc
        FocusLossMode.DUCK -> R.string.focus_loss_duck_desc
        FocusLossMode.KEEP_PLAYING -> R.string.focus_loss_keep_desc
    },
)

/** 默认播放方式各档的效果说明（顺序与 PlayMode 枚举一致） */
@Composable
private fun defaultPlayModeDesc(mode: PlayMode): String = stringResource(
    when (mode) {
        PlayMode.SEQUENTIAL -> R.string.default_play_mode_sequential_desc
        PlayMode.REPEAT_ALL -> R.string.default_play_mode_repeat_all_desc
        PlayMode.REPEAT_ONE -> R.string.default_play_mode_repeat_one_desc
        PlayMode.SHUFFLE -> R.string.default_play_mode_shuffle_desc
    },
)

@Composable
internal fun SettingsPlaybackPage(
    player: PlayerUiState,
    onAutoResume: (Boolean) -> Unit,
    /** 开机后台起播（v1.1.24） */
    onAutoPlayOnBoot: (Boolean) -> Unit,
    /** 队列播完暂停（列表循环 / 随机走过一轮也停在队尾） */
    onQueueEndPause: (Boolean) -> Unit,
    /** 静音时自动暂停（媒体音量为 0 时自动暂停） */
    onMuteAutoPause: (Boolean) -> Unit,
    /** 起播新队列时的默认播放方式 */
    onDefaultPlayMode: (PlayMode) -> Unit = {},
    /** 播放时自动跳过不喜欢的歌曲（默认开） */
    onSkipDisliked: (Boolean) -> Unit = {},
    /** 打开应用默认进入播放页（默认关） */
    onOpenPlayerOnLaunch: (Boolean) -> Unit = {},
    /** 播放页默认进入歌词页（默认关） */
    onDefaultLyricsPane: (Boolean) -> Unit = {},
) {
    var showEq by remember { mutableStateOf(false) }

    // ------------------------------------------------ 播放行为
    SectionTitle(stringResource(R.string.playback_behavior))
    val playModes = PlayMode.entries
    ChoiceRow(
        title = stringResource(R.string.default_play_mode_title),
        subtitle = stringResource(R.string.default_play_mode_sub),
        options = playModes.map { it.label },
        descriptions = playModes.map { defaultPlayModeDesc(it) },
        selectedIndex = playModes.indexOf(player.defaultPlayMode).coerceAtLeast(0),
        onSelect = { onDefaultPlayMode(playModes[it]) },
        onReset = resetAction(player.defaultPlayMode != SettingsDefaults.DEFAULT_PLAY_MODE) {
            onDefaultPlayMode(SettingsDefaults.DEFAULT_PLAY_MODE)
        },
    )
    SwitchRow(
        title = stringResource(R.string.resume_last_playback_on_launch),
        subtitle = stringResource(R.string.continues_from_the_last_position),
        checked = player.autoResume,
        onCheckedChange = onAutoResume,
        onReset = resetAction(player.autoResume != SettingsDefaults.AUTO_RESUME) {
            onAutoResume(SettingsDefaults.AUTO_RESUME)
        },
    )
    // 开机自启（v1.1.24）：车机上「通电就播」但不弹界面。
    // 放在这里而不是「外观 → 车载」，因为它是播放行为，跟车载模式是否打开无关。
    SwitchRow(
        title = stringResource(R.string.play_in_background_after_boot),
        subtitle = if (player.autoPlayOnBoot) {
            stringResource(R.string.after_boot_restores_the_last)
        } else {
            stringResource(R.string.when_off_boot_does_nothing)
        },
        checked = player.autoPlayOnBoot,
        onCheckedChange = onAutoPlayOnBoot,
        onReset = resetAction(player.autoPlayOnBoot != SettingsDefaults.AUTO_PLAY_ON_BOOT) {
            onAutoPlayOnBoot(SettingsDefaults.AUTO_PLAY_ON_BOOT)
        },
    )
    SwitchRow(
        title = stringResource(R.string.queue_end_pause_title),
        subtitle = stringResource(R.string.queue_end_pause_sub),
        checked = player.queueEndPause,
        onCheckedChange = onQueueEndPause,
        onReset = resetAction(player.queueEndPause != SettingsDefaults.QUEUE_END_PAUSE) {
            onQueueEndPause(SettingsDefaults.QUEUE_END_PAUSE)
        },
    )
    SwitchRow(
        title = stringResource(R.string.mute_auto_pause_title),
        subtitle = stringResource(R.string.mute_auto_pause_sub),
        checked = player.muteAutoPause,
        onCheckedChange = onMuteAutoPause,
        onReset = resetAction(player.muteAutoPause != SettingsDefaults.MUTE_AUTO_PAUSE) {
            onMuteAutoPause(SettingsDefaults.MUTE_AUTO_PAUSE)
        },
    )
    SwitchRow(
        title = stringResource(R.string.dislike_skip_title),
        subtitle = stringResource(R.string.dislike_skip_sub),
        checked = player.skipDisliked,
        onCheckedChange = onSkipDisliked,
        onReset = resetAction(player.skipDisliked != SettingsDefaults.SKIP_DISLIKED) {
            onSkipDisliked(SettingsDefaults.SKIP_DISLIKED)
        },
    )
    SwitchRow(
        title = stringResource(R.string.open_player_on_launch_title),
        subtitle = stringResource(R.string.open_player_on_launch_sub),
        checked = player.openPlayerOnLaunch,
        onCheckedChange = onOpenPlayerOnLaunch,
        onReset = resetAction(player.openPlayerOnLaunch != SettingsDefaults.OPEN_PLAYER_ON_LAUNCH) {
            onOpenPlayerOnLaunch(SettingsDefaults.OPEN_PLAYER_ON_LAUNCH)
        },
    )
    SwitchRow(
        title = stringResource(R.string.default_lyrics_pane_title),
        subtitle = stringResource(R.string.default_lyrics_pane_sub),
        checked = player.defaultLyricsPane,
        onCheckedChange = onDefaultLyricsPane,
        onReset = resetAction(player.defaultLyricsPane != SettingsDefaults.DEFAULT_LYRICS_PANE) {
            onDefaultLyricsPane(SettingsDefaults.DEFAULT_LYRICS_PANE)
        },
    )
    // 音频焦点丢失策略（竞品借鉴：Salt Player）：导航播报 / 来电时音乐怎么办。
    // 档位与 FocusLossMode 枚举同序；状态与切换直接走 AudioFocusController
    // （同进程单例，与 EqSheet 调 TrackVolume 同一先例），不穿透 PlayerUiState。
    val focusModes = FocusLossMode.entries
    val focusMode by AudioFocusController.mode.collectAsState()
    ChoiceRow(
        title = stringResource(R.string.focus_loss_mode),
        subtitle = stringResource(R.string.focus_loss_mode_desc),
        options = focusModes.map { focusLossModeLabel(it) },
        descriptions = focusModes.map { focusLossModeDesc(it) },
        selectedIndex = focusModes.indexOf(focusMode).coerceAtLeast(0),
        onSelect = { AudioFocusController.setMode(focusModes[it]) },
        onReset = resetAction(focusMode.name != SettingsDefaults.FOCUS_LOSS_MODE) {
            AudioFocusController.setMode(SettingsDefaults.FOCUS_LOSS_MODE.let { m ->
                runCatching { FocusLossMode.valueOf(m) }.getOrDefault(FocusLossMode.STANDARD)
            })
        },
    )
    // 暂停时保留焦点：车机默认开，防止一暂停就被车机默认音乐软件接管媒体会话
    val holdFocusWhenPaused by AudioFocusController.holdFocusWhenPaused.collectAsState()
    SwitchRow(
        title = stringResource(R.string.pause_hold_focus_title),
        subtitle = stringResource(R.string.pause_hold_focus_sub),
        checked = holdFocusWhenPaused,
        onCheckedChange = { AudioFocusController.setHoldFocusWhenPaused(it) },
        onReset = resetAction(holdFocusWhenPaused != SettingsDefaults.HOLD_FOCUS_WHEN_PAUSED) {
            AudioFocusController.setHoldFocusWhenPaused(SettingsDefaults.HOLD_FOCUS_WHEN_PAUSED)
        },
    )

    // 音效按输出设备自动挂档（竞品借鉴：Salt Player / Symfonium）：
    // 自包含分区，直接读 Prefs + 引擎（与 BtAutoCarSettingsSection 同先例）
    DeviceSchemeSettingsSection()
    ActionRow(
        title = stringResource(R.string.equalizer_and_effects),
        // 「（需先开始播放）」太绝对：有些车机即使正在播放也建不出效果器，
        // 那句话会把人引去反复点播放（2026-10-18 真机反馈）。改成说清依赖什么。
        subtitle = stringResource(R.string.scheme_presets_band_curve_bass),
        onClick = { showEq = true },
        chevron = true,
    )


    // 车机语音调试：仅车机版（-PbydIot=true）显示，普通包没有这个入口
    BydVoiceDebugSection()

    if (showEq) EqSheet(onClose = { showEq = false })
}

/**
 * 车机语音（小迪）调试区（仅 `BuildConfig.BYD_IOT` 构建渲染）。
 *
 * 车机上没法接 logcat，这里提供一个自检面板（参考公开的洛雪音乐车机版做法）：
 *  - 显示当前伪装包名，确认装的是车机包；
 *  - 「模拟点歌」发一条与真实车机同构的 `AUTOVOICE_SEARCH` 广播（只发给自己），
 *    走完整「接收器 → 解析 → 服务 → 播放器」链路；
 *  - 「重新注册」重发 `FUNCTION_UPDATE`；
 *  - 日志区按环节（收到 / 参数 / 解析 / 执行 / 未找到 / 状态）定位断在哪一步。
 */
@Composable
private fun BydVoiceDebugSection() {
    if (!BuildConfig.BYD_IOT) return
    val context = LocalContext.current
    var input by rememberSaveable { mutableStateOf("") }
    // 开关默认关：关闭时不记录任何语音调试日志、不附加音量采样；开启后才收集日志。
    var debugEnabled by rememberSaveable { mutableStateOf(BydVoiceBridge.isDebugLoggingEnabled()) }
    var logs by remember { mutableStateOf(BydVoiceBridge.recentLogs()) }

    SectionTitle(stringResource(R.string.car_voice_debug_title))
    SwitchRow(
        title = stringResource(R.string.car_voice_debug_switch_title),
        subtitle = stringResource(R.string.car_voice_debug_switch_sub),
        checked = debugEnabled,
        onCheckedChange = { on ->
            debugEnabled = on
            BydVoiceBridge.setDebugLoggingEnabled(context, on)
            logs = BydVoiceBridge.recentLogs()
        },
    )
    if (!debugEnabled) {
        Text(
            text = stringResource(R.string.car_voice_debug_off_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
        )
        Spacer(Modifier.height(8.dp))
        return
    }
    Text(
        text = stringResource(R.string.car_voice_debug_pkg, context.packageName),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
    )
    OutlinedTextField(
        value = input,
        onValueChange = { input = it },
        singleLine = true,
        label = { Text(stringResource(R.string.car_voice_debug_input_label)) },
        placeholder = { Text(stringResource(R.string.car_voice_debug_placeholder)) },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TextButton(onClick = {
            BydVoiceBridge.sendTestSearch(context, input)
            logs = BydVoiceBridge.recentLogs()
        }) { Text(stringResource(R.string.car_voice_simulate)) }
        TextButton(onClick = {
            BydVoiceBridge.register(context)
            logs = BydVoiceBridge.recentLogs()
        }) { Text(stringResource(R.string.car_voice_reregister)) }
        TextButton(onClick = { logs = BydVoiceBridge.recentLogs() }) {
            Text(stringResource(R.string.car_voice_refresh))
        }
        TextButton(onClick = {
            BydVoiceBridge.clearLogs()
            logs = BydVoiceBridge.recentLogs()
        }) { Text(stringResource(R.string.car_voice_clear_logs)) }
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(8.dp)) {
            if (logs.isEmpty()) {
                Text(
                    text = stringResource(R.string.car_voice_logs_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                logs.forEach { line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
}



// ================================================================ 子页：曲库与存储

/**
 * 「曲库与存储」（2026-10-30，由「音乐库」改名并扩容）。
 *
 * 改名的理由：原来这一页只有两行（格式与存储 / 短音频过滤），撑不起一张分类卡；
 * 而**同属曲库的维护动作**（清理失效 / 恢复移除 / 查重 / 清封面缓存）却挂在
 * 「关于与诊断」里 —— 曲库的「管」被劈成两半。
 *
 * ⚠️ **本函数只做组合**：每个分区是 `SettingsLibrarySections.kt` 里一个自包含的
 * composable（自带标题、行与弹窗），这里只按顺序调用。所以
 * **加功能 = 加一个 Section + 这里加一行**，**调顺序 = 这里挪一行**，
 * 不用在几百行里找边界 —— 用户 2026-10-30 明确要求的口径。
 */
@Composable
internal fun SettingsLibraryPage(
    minSongDurationSec: Int,
    onMinSongDurationSec: (Int) -> Unit,
    /** 扫描黑名单（竞品借鉴：Salt Player）；空集 = 不过滤 */
    scanBlocklist: Set<String>,
    onScanBlocklist: (Set<String>) -> Unit,
    onRestoreExcluded: () -> Unit,
    onOpenReport: () -> Unit,
    onOpenDuplicates: () -> Unit,
    onOpenStats: () -> Unit,
    library: LibraryUiState,
    maintenance: DataMaintenance.Report?,
    onRefreshMaintenance: () -> Unit,
    onCleanupMissingSongs: () -> Unit,
    onClearCoverCache: () -> Unit,
    onResetUserData: () -> Unit,
    onResetLibrary: () -> Unit,
    onClearStats: () -> Unit,
) {
    // 分区顺序表（自上而下）：
    //   ① 统计 —— 播放统计 / 曲库统计，两个入口并排
    //   ② 本地曲库 —— 短音频过滤
    //   ③ 数据与存储 —— 实时占用 + 四条维护动作
    //   ④ 危险操作 —— 三个不可撤销的清空，固定页尾
    LibraryStatsSection(
        songs = library.songs,
        playStats = library.playStats,
        onOpenPlaybackStats = onOpenReport,
        onOpenLibraryStats = onOpenStats,
    )
    LocalLibrarySection(
        minSongDurationSec = minSongDurationSec,
        onMinSongDurationSec = onMinSongDurationSec,
    )
    ScanBlocklistSection(
        entries = scanBlocklist,
        onUpdate = onScanBlocklist,
    )
    DataStorageSection(
        maintenance = maintenance,
        onRefreshMaintenance = onRefreshMaintenance,
        onCleanupMissingSongs = onCleanupMissingSongs,
        onRestoreExcluded = onRestoreExcluded,
        onOpenDuplicates = onOpenDuplicates,
        onClearCoverCache = onClearCoverCache,
    )
    LibraryDangerZoneSection(
        onClearStats = onClearStats,
        onResetUserData = onResetUserData,
        onResetLibrary = onResetLibrary,
    )
}
