package com.luckylearning.windtone.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.luckylearning.windtone.MusicApp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.ScanScope
import com.luckylearning.windtone.data.LibraryFormatFilter
import com.luckylearning.windtone.data.applyLibraryFormatFilter
import com.luckylearning.windtone.data.LibrarySearch
import com.luckylearning.windtone.data.buildLibraryStats
import com.luckylearning.windtone.data.db.MusicDb
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.online.BuiltInSearch
import com.luckylearning.windtone.data.online.OnlineBoards
import com.luckylearning.windtone.data.online.OnlineCatalog
import com.luckylearning.windtone.data.online.OnlineLibrary
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.data.online.RecentSheets
import com.luckylearning.windtone.data.online.SubscriptionStore
import com.luckylearning.windtone.data.online.SubscriptionStore.toSheet
import com.luckylearning.windtone.data.online.script.LxSourceManager
import com.luckylearning.windtone.data.online.source.OnlineSourceRegistry
import com.luckylearning.windtone.data.runCatchingCancellable
import com.luckylearning.windtone.diag.HomeLoadTrace
import com.luckylearning.windtone.state.GroupInfo
import com.luckylearning.windtone.state.LibraryUiState
import com.luckylearning.windtone.state.LibraryView
import com.luckylearning.windtone.state.PlaylistInfo
import com.luckylearning.windtone.state.VirtualPlaylist
import com.luckylearning.windtone.state.virtualPlaylistInfo
import com.luckylearning.windtone.ui.home.HomeScreen
import com.luckylearning.windtone.ui.library.LibraryV2Header
import com.luckylearning.windtone.ui.library.calendarNeedsLoad
import com.luckylearning.windtone.ui.mine.MineScreenV2
import com.luckylearning.windtone.ui.theme.LocalSmoothFlags
import com.luckylearning.windtone.ui.theme.adaptiveDensity
import com.luckylearning.windtone.ui.theme.windGlow

/**
 * 播放页展开动画的时长。
 *
 * 摘除底层内容必须等 slideIn 跑完，否则动画期间会露出背景 —— 这里的取值只要
 * 不小于 `AnimatedVisibility` 的默认动画时长（300ms）即可，稍大一点更安全。
 */
private const val PLAYER_EXPAND_ANIM_MS = 320L

/** 主内容槽位在水平导航轴上的次序：发现(1) → 在线/搜索(0) → 本地曲库(4) → 我的(2) → 云盘(3)。 */
private val CONTENT_SLOT_ORDER = intArrayOf(1, 0, 3, 4, 2)

/**
 * 主界面骨架：状态编排、权限申请、覆盖层与全部弹窗。
 *
 * 列表区 / 顶栏 / 空态已拆到 `LibraryLists.kt` 与 `LibraryHeader.kt`（批次 8.6）——
 * 这里只保留「谁在什么条件下显示什么」以及跨域回调的接线。
 */
private val LxStackSaver = listSaver<List<LxFrame>, String>(
    // 第三段 = 「这一帧本身就是详情页」（跨分区下钻），决定返回是退详情还是退整帧
    save = { frames -> frames.map { "${it.section.name}:${it.detail.name}:${it.detailIsPage}" } },
    restore = { saved ->
        saved.mapNotNull { raw ->
            val parts = raw.split(":")
            if (parts.size < 2) null
            else runCatching {
                LxFrame(
                    LxSection.valueOf(parts[0]),
                    LxDetail.valueOf(parts[1]),
                    detailIsPage = parts.getOrNull(2)?.toBoolean() ?: false,
                )
            }.getOrNull()
        }.ifEmpty { LxBackStack.root() }
    },
)

/** 车载「回到播放页」悬浮按钮：播放页收起后要原路恢复的全屏覆盖层。 */
private enum class PlayerReturnOverlay {
    SETTINGS,
    DOWNLOAD_MANAGER,
    LIBRARY_STATS,
    DUPLICATES,
    CALENDAR,
    REPORT,
}

@Composable
fun MainScreen(
    lib: LibraryViewModel,
    playerVm: PlayerViewModel,
    updateVm: UpdateViewModel,
    settings: SettingsViewModel,
) {
    // P2-13（流畅模式）：顶层**不再** `by` 解包 PlayerUiState / LibraryUiState。
    // `by` 会在声明处立刻读一次 State 值，把整个 MainScreen 挂成订阅者——歌词加载、
    // 队列变化、扫描状态文本这类与主屏无关的变化都会让整屏（含覆盖层）重组。
    // 这里改成持有 State，并只给主屏真正要读的字段建 derivedStateOf（先做等值比较，
    // 值没变就不触发重组）；其余读取点放在事件回调 / LaunchedEffect 协程体 / 各子页
    // 内容 lambda 里按需读 `.value`，把重组范围收窄到该子作用域。
    val libraryState = lib.library.collectAsStateWithLifecycle()
    val playerState = playerVm.player.collectAsStateWithLifecycle()
    val updateState = updateVm.update.collectAsStateWithLifecycle()
    val playerExpanded by remember { derivedStateOf { playerState.value.playerExpanded } }
    val playerIsPlaying by remember { derivedStateOf { playerState.value.isPlaying } }
    val currentSong by remember { derivedStateOf { playerState.value.current } }
    val currentKey by remember { derivedStateOf { playerState.value.current?.stableKey } }
    val carMode by remember { derivedStateOf { playerState.value.carMode } }
    val audioInfo by remember { derivedStateOf { playerState.value.audioInfo } }
    val audioInfoLoading by remember { derivedStateOf { playerState.value.audioInfoLoading } }
    val playerQueue by remember { derivedStateOf { playerState.value.queue } }
    val queueOrigin by remember { derivedStateOf { playerState.value.queueOrigin } }
    val recentPlayed by remember { derivedStateOf { playerState.value.recentPlayed } }
    val updateMessage by remember { derivedStateOf { updateState.value.message } }
    val librarySongs by remember { derivedStateOf { libraryState.value.songs } }
    val libraryFormatFilter by remember { derivedStateOf { libraryState.value.formatFilter } }
    val libraryScanScope by remember { derivedStateOf { libraryState.value.scanScope } }
    val libraryScanning by remember { derivedStateOf { libraryState.value.scanning } }
    val libraryStatusText by remember { derivedStateOf { libraryState.value.statusText } }
    val libraryLoaded by remember { derivedStateOf { libraryState.value.libraryLoaded } }
    val playlistsLoaded by remember { derivedStateOf { libraryState.value.playlistsLoaded } }
    val libraryView by remember { derivedStateOf { libraryState.value.view } }
    val libraryPlaylists by remember { derivedStateOf { libraryState.value.playlists } }
    val selectedPlaylist by remember { derivedStateOf { libraryState.value.selectedPlaylist } }
    val selecting by remember { derivedStateOf { libraryState.value.selecting } }
    val selectionCount by remember { derivedStateOf { libraryState.value.selection.size } }
    val favoriteUris by remember { derivedStateOf { libraryState.value.favoriteUris } }
    val librarySelectedGroup by remember { derivedStateOf { libraryState.value.selectedGroup } }
    val libraryExtraRecent by remember { derivedStateOf { libraryState.value.extraRecent } }
    val libraryFolders by remember { derivedStateOf { libraryState.value.folders } }
    // 智能列表只依赖这五份内存列表；单独抽出来，扫描进度之类与它无关的字段变化不重算。
    val virtualSource by remember {
        derivedStateOf {
            val s = libraryState.value
            LibraryUiState(
                extraFavorites = s.extraFavorites,
                extraRecent = s.extraRecent,
                extraRecentlyAdded = s.extraRecentlyAdded,
                extraMostPlayed = s.extraMostPlayed,
                extraDownloads = s.extraDownloads,
            )
        }
    }
    // 流畅模式细分标志：主屏只关心「页面即时切换」，读一次即可让所有覆盖层的进入 / 退出
    // 动画参数随子开关实时重组（已挂载的 AnimatedVisibility 也能立即切换）。
    val smooth = LocalSmoothFlags.current
    val navInstant = smooth.navInstant
    LaunchedEffect(Unit) { HomeLoadTrace.once("main:first-compose") }
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val uiScope = rememberCoroutineScope()
    // UI v2 阶段三：底部安全留白 = 系统导航栏 insets 与「形态密度表里的 Dock 让位」取大值。
    // 车机把底部按钮栏当浮层、insets 报 0，光靠 navigationBarsPadding 会让左下角
    // 「设置」被按钮压住点不到（用户实测比亚迪宋 L DM-i）。
    // 旧实现用 `screenWidthDp >= 840` 单独判一次，手机横屏会白让 56dp、车机竖屏反而不让；
    // 现在统一读 LocalUiDensity.dockReserved（PHONE/TABLET = 0，CAR = 56dp）。
    // 只有真正全屏时才让位车机 Dock；7 分屏 / 小窗本身已落在 Dock 上方，底部不再额外留白。
    val navigationBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val activity = remember(context) { context.findActivity() }
    val configuration = LocalConfiguration.current
    val fullScreenWindow = remember(activity, configuration.screenWidthDp, configuration.screenHeightDp) {
        isFullScreenWindow(activity)
    }
    val bottomSafe = bottomSafePadding(
        navigationBottom = navigationBottom,
        dockReserved = adaptiveDensity().dockReserved,
        fullScreen = fullScreenWindow,
    )

    // ---------------------------------------------------------------- 车载模式
    //
    // 开关一拨**立刻**生效：以前 `requestedOrientation` 只在 MainActivity.onCreate 里读一次，
    // 用户在设置里打开车载模式后界面毫无变化（除了几个要等 5 秒才出现的细节），
    // 看起来就像「这个开关没用」——这是本轮重设计的起点，见 docs/design/设计-车载模式.md。
    // 这里直接改 Activity 的方向；Activity 声明了 configChanges，不会重建、不会打断播放。
    LaunchedEffect(carMode) {
        activity?.requestedOrientation = if (carMode) {
            ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    val audioPermission = remember { requiredAudioPermission() }
    var granted by remember { mutableStateOf(hasPermission(context, audioPermission)) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val ok = result[audioPermission] == true || hasPermission(context, audioPermission)
        granted = ok
        // 只有在用户主动选择「扫描全盘」后才会走到这里
        if (ok) lib.startFullScan() else lib.notifyScanPermissionDenied()
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* 拒绝也不打断播放：通知栏控制会降级，音频本身仍可播 */ }

    // 文档口径是「首次播放时」申请通知权限；以前只在扫描全盘时顺带申请，
    // 只导入目录的用户会一直没有通知栏播放控制。
    LaunchedEffect(playerIsPlaying) {
        if (!playerIsPlaying) return@LaunchedEffect
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@LaunchedEffect
        if (hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)) return@LaunchedEffect
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    val writeStorageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { grantedWrite ->
        if (!grantedWrite) {
            lib.notifyLyricsWritePermissionDenied()
        }
        lib.downloadLyrics()
    }

    // 用户是否正在通过「指定目录」路径挑文件夹（挑完要强制切换到目录范围）
    var pendingFolderScope by remember { mutableStateOf(false) }

    val folderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            lib.addFolder(uri, folderScopeOnly = pendingFolderScope)
        }
        pendingFolderScope = false
    }

    // 崩溃日志导出
    val crashExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri -> if (uri != null) settings.exportCrashLog(uri) }

    // 删除歌曲：Android 11+ 媒体库文件由系统弹出确认框，结果在这里回来
    val deleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result -> lib.onSystemDeleteResult(result.resultCode == Activity.RESULT_OK) }

    // 批量删除：媒体库文件同样走一次系统确认（一次请求可带多个 URI）
    val bulkDeleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result -> lib.onSystemBulkDeleteResult(result.resultCode == Activity.RESULT_OK) }

    // 长按 / 更多操作相关状态
    var actionSong by remember { mutableStateOf<Song?>(null) }
    var deleteConfirmSong by remember { mutableStateOf<Song?>(null) }
    var bulkDeleteConfirm by remember { mutableStateOf(false) }
    var folderRemoveConfirmGroup by remember { mutableStateOf<GroupInfo?>(null) }
    var addToPlaylistSong by remember { mutableStateOf<Song?>(null) }
    var showBulkAddToPlaylist by remember { mutableStateOf(false) }
    var saveQueueAsPlaylist by remember { mutableStateOf(false) }
    var editSong by remember { mutableStateOf<Song?>(null) }
    var infoSong by remember { mutableStateOf<Song?>(null) }
    var newPlaylistDialog by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showScanScope by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    // 下载管理全屏页（v1.3.77）：设置 → 在线与下载、我的列表 → 离线下载、整单下载面板都可打开
    var showDownloadManager by remember { mutableStateOf(false) }
    // v1.1.80：设置页打开时落在哪一页。默认主页；播放页「更多设置…」深链到悬浮歌词。
    var settingsEntryPage by remember { mutableStateOf(SettingsPage.ROOT) }
    var showReport by remember { mutableStateOf(false) }
    var showCalendar by remember { mutableStateOf(false) }
    // 听歌日历统一入口：抽屉、收听报告、播放页返回三条路径都必须确保当前月已发起加载，
    // 否则直接进日历时 state?.monthData 为 null，会一直停在「正在统计...」直到手动切月份。
    fun openCalendar(forceReload: Boolean = false) {
        showCalendar = true
        val now = java.util.Calendar.getInstance()
        val y = now.get(java.util.Calendar.YEAR)
        val m = now.get(java.util.Calendar.MONTH) + 1
        if (forceReload || calendarNeedsLoad(libraryState.value.report?.calendar, y, m)) {
            lib.loadCalendar(y, m)
        }
    }
    var showDuplicates by remember { mutableStateOf(false) }
    // 曲库格式与容量（v1.1.17）：纯本地统计，进入时现算，不落库
    var showLibraryStats by remember { mutableStateOf(false) }
    // 左上角工具抽屉开合：仅点击左上角按钮打开，不响应侧滑手势。
    var drawerOpen by remember { mutableStateOf(false) }
    // 侧滑手势已停用，保留 opener 实例给既有调用点（不触发打开）。
    val drawerOpener = remember { DrawerOpener() }
    drawerOpener.onOpen = {}
    // 阿里云盘：从发现页四宫格 / 设置 → 实验室进入的子页。
    var showAliyun by remember { mutableStateOf(false) }

    // ---------------------------------------------------------------- 车载「回到播放页」来源
    //
    // 车载模式除播放页外所有页面都有悬浮「播放页」按钮。播放页本身是覆盖层，底层 Tab 状态
    // 保留，关闭后自然回原页；但设置 / 报告 / 统计等全屏覆盖层在播放页之上，必须先暂时
    // 收起它们才能看到播放页 —— 这里记下来源，播放页收起后按原路恢复。
    var playerReturnOverlay by remember { mutableStateOf<PlayerReturnOverlay?>(null) }
    var playerReturnSettingsPage by remember { mutableStateOf<SettingsPage?>(null) }
    /** 设置页当前停留的子页（由 SettingsScreen 回调上报）；临时恢复设置页时回到这里。 */
    var settingsCurrentPage by remember { mutableStateOf(SettingsPage.ROOT) }
    /** 临时恢复设置页时的一次性初始页：只供重新进入组合时读取。 */
    var settingsRestorePage by remember { mutableStateOf<SettingsPage?>(null) }

    LaunchedEffect(playerExpanded) {
        if (playerExpanded) return@LaunchedEffect
        // 播放页从展开 → 收起（收起箭头 / 返回键 / 系统返回）：回到进来之前的页面。
        val target = playerReturnOverlay ?: return@LaunchedEffect
        playerReturnOverlay = null
        when (target) {
            PlayerReturnOverlay.SETTINGS -> {
                settingsRestorePage = playerReturnSettingsPage
                playerReturnSettingsPage = null
                showSettings = true
            }
            PlayerReturnOverlay.REPORT -> showReport = true
            PlayerReturnOverlay.CALENDAR -> openCalendar()
            PlayerReturnOverlay.DUPLICATES -> showDuplicates = true
            PlayerReturnOverlay.LIBRARY_STATS -> showLibraryStats = true
            PlayerReturnOverlay.DOWNLOAD_MANAGER -> showDownloadManager = true
        }
    }
    // 恢复用的初始页读入后立刻清掉，避免污染下一次正常打开设置。
    LaunchedEffect(showSettings) {
        if (showSettings) settingsRestorePage = null
    }

    // 底部四 Tab 常驻导航（导航 V2，手机与车机同构）。
    // 每个 Tab 各自持有一份分区栈：切 Tab 只切 activeTab，不压栈、不清空内部层级，
    // 于是滚动位置、筛选状态与下钻详情页都能在切回来时原样保留。
    var activeTab by rememberSaveable { mutableStateOf(MainTab.DISCOVER) }
    var discoverStack by rememberSaveable(stateSaver = LxStackSaver) {
        mutableStateOf(listOf(LxFrame(LxSection.HOME)))
    }
    var searchStack by rememberSaveable(stateSaver = LxStackSaver) {
        mutableStateOf(listOf(LxFrame(LxSection.SEARCH)))
    }
    var libraryStack by rememberSaveable(stateSaver = LxStackSaver) {
        mutableStateOf(listOf(LxFrame(LxSection.LOCAL)))
    }
    var mineStack by rememberSaveable(stateSaver = LxStackSaver) {
        mutableStateOf(listOf(LxFrame(LxSection.MINE)))
    }
    // 用 derivedStateOf 委托而不是普通 val：传进各页回调的 lambda 捕获到的是稳定的
    // State 对象（读时取当前 Tab 的栈），切 Tab 时不会因为捕获的栈实例变化而让整个页面失效重组。
    val lxStack: List<LxFrame> by remember {
        derivedStateOf {
            when (activeTab) {
                MainTab.DISCOVER -> discoverStack
                MainTab.SEARCH -> searchStack
                MainTab.LIBRARY -> libraryStack
                MainTab.MINE -> mineStack
            }
        }
    }
    val topSection = lxStack.lastOrNull()?.section ?: LxSection.HOME
    // 发现 Tab 根帧 = 发现页；曲库 Tab 根帧 = 本地曲库；其余（含各 Tab 内下钻）走在线页。
    // 注意曲库 / 我的都要看栈深：跨页下钻（如曲库→在线搜索、发现→我的收藏）会在这两个
    // Tab 的栈上压详情帧，这时必须交给在线页渲染，返回再逐级退回来源页。
    val showHome = !showAliyun && activeTab == MainTab.DISCOVER && topSection == LxSection.HOME
    val showLocalLibrary = !showAliyun && activeTab == MainTab.LIBRARY &&
        libraryStack.size == 1 && libraryStack.last().section == LxSection.LOCAL &&
        libraryStack.last().detail == LxDetail.NONE
    val showMineV2 = !showAliyun && activeTab == MainTab.MINE &&
        mineStack.size == 1 && mineStack.last().detail == LxDetail.NONE
    val showOnline = !showHome && !showAliyun && !showLocalLibrary && !showMineV2
    // 主内容区槽位（给 TabTransitionHost）：0 在线页 / 1 发现页 / 2 我的页 / 3 云盘 / 4 本地曲库。
    // 槽位固定，每个槽位的 remember 状态（在线页详情、滚动位置等）在切 Tab 时不会丢。
    val contentSlot = when {
        showAliyun -> 3
        showMineV2 -> 2
        showHome -> 1
        showLocalLibrary -> 4
        else -> 0
    }
    /** 歌单详情退场动画期间保留的最后一份歌单信息（避免内容先于动画消失）。 */
    var lastPlaylist by remember { mutableStateOf<PlaylistInfo?>(null) }
    LaunchedEffect(selectedPlaylist) {
        selectedPlaylist?.let { lastPlaylist = it }
    }
    // 发现页页内标签（推荐 / 排行榜 / 歌单 / 最近播放）：托管在主界面，
    // 下钻歌单 / 榜单详情再返回仍停在原标签；切标签只换内容区，不压栈、不换整页。
    var homeTab by rememberSaveable { mutableIntStateOf(0) }
    var homeBoardSource by rememberSaveable { mutableStateOf("") }
    val homeBoardListState = rememberLazyListState()
    val homeSheetGridState = rememberLazyGridState()
    var onlineCatalog by remember { mutableStateOf<OnlineCatalog.Snapshot?>(null) }
    var homeRecentSheets by remember { mutableStateOf<List<OnlineSonglists.Sheet>>(emptyList()) }
    var homeSavedSheets by remember { mutableStateOf<List<OnlineSonglists.Sheet>>(emptyList()) }
    // 首页滚动位置由根组合持有：进出详情 / 播放页 / 在线分区再返回都保留原位置
    val homeListState = rememberLazyListState()
    /** 智能列表的待打开请求（小组件快捷方式 / 深链用）：在线页消费后清空 */
    var pendingVirtual by remember { mutableStateOf<Long?>(null) }
    /** 外部分享链接 / 口令 / 首页热门歌单：在线页消费后直接打开详情 */
    var pendingSheet by remember { mutableStateOf<OnlineSonglists.Sheet?>(null) }
    /** 首页在线榜单卡片：在线页消费后直接打开榜单详情 */
    var pendingBoard by remember { mutableStateOf<OnlineBoards.Board?>(null) }
    /** 本地搜索无结果 → 「去在线搜索」带过去的关键词：在线页消费后清空 */
    var pendingOnlineQuery by remember { mutableStateOf<String?>(null) }
    /** 首页在线发现：与在线页共享同一 ViewModel；缓存优先、分模块加载、冷却期内不重复请求 */
    val onlineVm: OnlineViewModel = viewModel()
    val homeOnline = onlineVm.homeOnline
    LaunchedEffect(showHome) {
        if (showHome) onlineVm.loadHomeOnline()
    }
    // 发现页「排行榜 / 歌单」标签的数据：进标签时才拉，目录本身有 15 分钟缓存。
    LaunchedEffect(showHome, homeTab) {
        if (!showHome) return@LaunchedEffect
        if (homeTab in 1..2 && onlineCatalog == null) {
            onlineCatalog = runCatchingCancellable { OnlineCatalog.load() }.getOrNull()
        }
        if (homeTab == 2) {
            homeRecentSheets = withContext(Dispatchers.IO) {
                runCatchingCancellable { RecentSheets.list(context) }.getOrDefault(emptyList())
            }
            homeSavedSheets = withContext(Dispatchers.IO) {
                runCatchingCancellable { SubscriptionStore.list(context) }
                    .getOrDefault(emptyList())
                    .map { it.toSheet() }
            }
        }
    }
    // 导航方向：改栈时按「压栈 / 退栈」算好，传给在线页驱动左右滑动。
    // 必须在写 lxStack 的同一次调用里更新，动画的 targetState 变化和方向才同帧。
    var navForward by remember { mutableStateOf(true) }

    /**
     * 唯一的导航出口：所有改栈都走这里，方向由栈的进退自动推导，不再靠枚举序号猜。
     * 只写当前 Tab 自己的栈，其它 Tab 的层级与滚动位置不受影响。
     */
    fun navigate(next: List<LxFrame>) {
        navForward = LxBackStack.forward(lxStack, next)
        when (activeTab) {
            MainTab.DISCOVER -> discoverStack = next
            MainTab.SEARCH -> searchStack = next
            MainTab.LIBRARY -> libraryStack = next
            MainTab.MINE -> mineStack = next
        }
    }

    /** 切底部 Tab：仅改变当前展示的栈，不压栈、不重载数据。 */
    fun selectTab(tab: MainTab) {
        // 歌单详情（PlaylistDetail）是跨 Tab 的内容区覆盖层：切 Tab 时收掉，
        // 否则切到别的 Tab 后它还盖在上面（从哪进、回哪去就对不上了）。
        if (tab != activeTab && libraryState.value.selectedPlaylist != null) lib.closePlaylist()
        showAliyun = false
        activeTab = tab
    }

    /** 分区 → 所属底部 Tab（深链 / 抽屉切换用）。 */
    fun tabOf(section: LxSection): MainTab = when (section) {
        LxSection.HOME, LxSection.SHEETS, LxSection.BOARDS, LxSection.ARTISTS,
        LxSection.SOURCES -> MainTab.DISCOVER
        LxSection.SEARCH -> MainTab.SEARCH
        LxSection.LOCAL -> MainTab.LIBRARY
        LxSection.MINE -> MainTab.MINE
    }

    /** 跨 Tab 导航：先切到目标 Tab，再改它的栈。 */
    fun navigateInTab(tab: MainTab, transform: (List<LxFrame>) -> List<LxFrame>) {
        val target = when (tab) {
            MainTab.DISCOVER -> discoverStack
            MainTab.SEARCH -> searchStack
            MainTab.LIBRARY -> libraryStack
            MainTab.MINE -> mineStack
        }
        val next = transform(target)
        navForward = LxBackStack.forward(target, next)
        showAliyun = false
        activeTab = tab
        when (tab) {
            MainTab.DISCOVER -> discoverStack = next
            MainTab.SEARCH -> searchStack = next
            MainTab.LIBRARY -> libraryStack = next
            MainTab.MINE -> mineStack = next
        }
    }
    /**
     * 「我的」里的两个按曲库现算的智能列表（最近添加 / 最常播放）。
     *
     * 它们是「曲库内存状态的一个视图」，不是数据库里的歌单；以前只在本地「歌单」视图
     * 里露过面，2026-12-08 把列表全部收进「我的」之后搬到这里，本地音乐只剩曲库浏览。
     * 「从未播放」「很久没听」曾在这里，2026-12-09 用户反馈实际用不上，已删除。
     */
    val recallVirtuals = remember(virtualSource) {
        listOf(
            VirtualPlaylist.RECENTLY_ADDED,
            VirtualPlaylist.MOST_PLAYED,
        ).map { virtualPlaylistInfo(it, virtualSource) }
    }
    /** 智能列表 → 曲目：同样从曲库内存里取，不查库、不发请求 */
    val songsOfVirtual: (Long) -> List<Song> = remember(virtualSource) {
        { id ->
            when (id) {
                VirtualPlaylist.FAVORITES -> virtualSource.extraFavorites
                VirtualPlaylist.RECENT -> virtualSource.extraRecent
                VirtualPlaylist.RECENTLY_ADDED -> virtualSource.extraRecentlyAdded
                VirtualPlaylist.MOST_PLAYED -> virtualSource.extraMostPlayed
                VirtualPlaylist.DOWNLOADS -> virtualSource.extraDownloads
                else -> emptyList()
            }
        }
    }

    /**
     * 打开一份智能列表（收藏 / 最近播放 / 边播边存 / 最近添加 / 最常播放 / 不喜欢）。
     *
     * 「从哪里进入就返回哪里」：不再切到「我的」Tab 并重置它的栈，而是往**当前 Tab 的栈**
     * 压一帧 `MINE + VIRTUAL` 详情：
     *  - 在「我的」页点：同分区改 detail，返回清掉 detail 回新「我的」页；
     *  - 在发现页 / 曲库点：跨分区压详情帧，返回原路回到发现页 / 曲库（不再落到「我的」页）。
     * 在线页只渲染对应列表的曲目页，中间不出现旧的「我的列表」综合页。
     */
    fun openVirtualFromOutside(id: Long) {
        pendingVirtual = id
        navigate(LxBackStack.open(lxStack, LxSection.MINE, LxDetail.VIRTUAL))
    }

    // 新「我的」页「音乐 / 歌单」分段：托管在主界面，下钻歌单详情再返回仍停在原分段
    var mineSegment by rememberSaveable { mutableIntStateOf(0) }
    // 新「我的」页「音乐」分段的不喜欢歌曲数量：旧「我的列表」页下线后迁到这里
    var dislikedCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(activeTab, showMineV2) {
        if (activeTab == MainTab.MINE && showMineV2) {
            dislikedCount = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    (context.applicationContext as? MusicApp)?.container?.dislikes?.count()
                }.getOrNull() ?: 0
            }
        }
    }

    var crashLogText by remember { mutableStateOf<String?>(null) }
    var crashLogCount by remember { mutableIntStateOf(0) }

    // 「出现在其他应用上」授权状态。用户在系统设置里授权后返回本应用时
    // 会重新读取一次（见下方 ON_RESUME），设置页据此决定开关能否打开。
    var canDrawOverlay by remember { mutableStateOf(playerVm.canDrawOverlay()) }

    // 桌面悬浮窗的运行状态：服务起没起来、失败在哪一步（见 LyricOverlayService 的上报）
    val overlayHealthState = playerVm.overlayHealth.collectAsStateWithLifecycle()

    LaunchedEffect(showSettings) {
        if (showSettings) crashLogCount = settings.crashLogCount()
    }

    /**
     * 「扫描全盘」入口：先要媒体读取权限，授权成功后由 VM 启动全盘扫描。
     * 注意安装后不再自动申请任何权限，一律由用户点按钮触发。
     */
    val requestFullScan: () -> Unit = {
        if (granted) {
            lib.startFullScan()
        } else {
            val perms = mutableListOf(audioPermission)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                perms.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            permissionLauncher.launch(perms.toTypedArray())
        }
    }

    /** 选择目录并把扫描范围切成「指定目录」 */
    val pickFolderAsScope: () -> Unit = {
        pendingFolderScope = true
        folderLauncher.launch(null)
    }

    /** 单纯追加一个目录（当前是全盘扫描时保持全盘，目录内容合并进来） */
    val importFolder: () -> Unit = {
        pendingFolderScope = false
        folderLauncher.launch(null)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    lib.updateDeepScanFlag()
                    // 悬浮歌词授权是走系统设置页的，回来后必须重新读一次；
                    // 权限刚被授予时顺手把开关打开并起服务，省掉用户再点一次。
                    val nowCanDraw = playerVm.canDrawOverlay()
                    val changed = nowCanDraw != canDrawOverlay
                    canDrawOverlay = nowCanDraw
                    if (changed && nowCanDraw && !playerVm.overlay.value.lyricOverlay) {
                        playerVm.setLyricOverlay(true)
                    } else if (!nowCanDraw && playerVm.overlay.value.lyricOverlay) {
                        playerVm.setLyricOverlay(false)
                    }
                    // 安装权限同理：从「安装未知应用」授权页回来若已授权，直接续上装包，
                    // 不再要求用户重新点一次（旧版这里断掉，用户只能杀进程重来）。
                    updateVm.onAppForeground()
                }

                // 悬浮窗只在 App 退到后台时显示：回到前台立刻隐藏，
                // 离开前台再放出来。用 START/STOP 而不是 RESUME/PAUSE，
                // 因为系统权限弹窗等短暂遮挡不该让字幕闪一下又消失。
                Lifecycle.Event.ON_START -> playerVm.setAppForeground(true)
                Lifecycle.Event.ON_STOP -> playerVm.setAppForeground(false)

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 全局一次性提示（曲库 / 播放 / 维护都会往这条总线上发）
    LaunchedEffect(lib) {
        lib.messages.collect { notice ->
            val result = snackbarHostState.showSnackbar(
                message = notice.text,
                actionLabel = notice.actionLabel,
                duration = if (notice.actionLabel != null)
                    SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) notice.action?.invoke()
        }
    }

    // 更新流程的提示（已是最新 / 检查失败 / 下载失败）复用同一条顶部 Snackbar
    LaunchedEffect(updateMessage) {
        updateMessage?.takeIf { it.isNotBlank() }?.let {
            snackbarHostState.showSnackbar(it)
            updateVm.consumeUpdateMessage()
        }
    }

    // 桌面入口（9.4 启动器快捷方式 / 9.5 小组件深链）：播放全部 / 随机播放 / 我的收藏 /
    // 进播放页 / 进曲库 / 进歌单。
    //
    // 不能一收到就执行 —— 从桌面入口冷启动时，曲库还在从 Room 缓存异步装载，
    // 此刻 `songs` 是空的，而 `playQueue` 遇到空列表会**静默返回**（见
    // `PlaybackEngine.startQueue` 的 `if (queue.isEmpty()) return`），
    // 用户看到的就是"点了快捷方式、应用开了、但没播"，而且连句提示都没有。
    //
    // 所以等曲库自己报出结论再动手：判据在 [AppShortcut.canRun]（纯函数，有单测）。
    // 这里**绝不能**自己看 `scanning` / `scanScope` 判断就绪 —— 那三个信号在冷启动
    // 第一帧全都"看着像"已就绪，正是 v1.1.3 ~ v1.1.12 那个隐藏故障的成因。
    val shortcutAction by AppShortcut.pending.collectAsStateWithLifecycle()
    LaunchedEffect(
        shortcutAction,
        libraryLoaded,
        playlistsLoaded,
        librarySongs.size,
        libraryScanning,
    ) {
        val action = shortcutAction ?: return@LaunchedEffect
        val libNow = libraryState.value
        val ready = AppShortcut.canRun(
            action = action,
            songsLoaded = libNow.libraryLoaded,
            hasSongs = libNow.songs.isNotEmpty(),
            scanning = libNow.scanning,
            playlistsLoaded = libNow.playlistsLoaded,
        )
        if (!ready) return@LaunchedEffect
        AppShortcut.consumePending()
        if (libNow.songs.isEmpty()) snackbarHostState.showSnackbar(context.getString(R.string.ms_shortcut_empty_library))
        when (action) {
            AppShortcut.PLAY_ALL -> {
                val queue = applyLibraryFormatFilter(libNow.songs, libNow.formatFilter)
                playerVm.playQueue(queue, 0)
            }

            AppShortcut.SHUFFLE -> {
                val queue = applyLibraryFormatFilter(libNow.songs, libNow.formatFilter)
                playerVm.playShuffled(queue)
            }

            // 收藏 / 列表 / 曲库三个深链都落到「我的」或「本地音乐」这一层，
            // 与界面上点进去的路径完全一致（同一个栈、同一层返回）。
            AppShortcut.FAVORITES -> openVirtualFromOutside(VirtualPlaylist.FAVORITES)

            // 小组件深链：不依赖曲库，随时都能跳
            AppShortcut.OPEN_PLAYER -> playerVm.openPlayer()
            AppShortcut.OPEN_LIBRARY -> {
                lib.closePlaylist()
                lib.closeGroup()
                lib.setView(LibraryView.SONGS)
                selectTab(MainTab.LIBRARY)
            }
            AppShortcut.OPEN_PLAYLISTS -> {
                lib.closeGroup()
                selectTab(MainTab.MINE)
            }
        }
    }

    if (showReport) {
        // 进入报告页时按当前档位拉一次数据（切 7/30 天时由页面内部再拉）。
        // 必须每次进入都拉：否则听完歌再打开，还是进页时那份空数据。
        LaunchedEffect(Unit) { lib.loadReport() }
    }

    // ---------------------------------------------------------------- 外部播放入口
    //
    // 文件管理器点歌（ACTION_VIEW audio/*）与系统语音点歌（MEDIA_PLAY_FROM_SEARCH）。
    // 与快捷方式同一套「先登记、等曲库就绪再执行」的理由，但这里**不禁**在最开始执行：
    //  · 点歌（OpenUri）其实不依赖曲库 —— 不在库里就走临时曲，所以立刻可执行；
    //  · 语音搜索必须在曲库装载完之后才有得搜，否则搜出来是空，用户以为没这首歌。
    val externalRequest by ExternalMedia.pending.collectAsStateWithLifecycle()
    LaunchedEffect(externalRequest, libraryLoaded, librarySongs.size) {
        val request = externalRequest ?: return@LaunchedEffect
        when (request) {
            is ExternalRequest.OpenUri -> {
                ExternalMedia.consumePending()
                // 曲库里已有同一首（同一个 uri）就用库里的那份 —— 它有封面缓存、
                // 歌词、收藏状态；找不到才退化成临时曲。
                val hit = libraryState.value.songs.firstOrNull { it.uri.toString() == request.uri }
                    ?: withContext(Dispatchers.IO) {
                        ExternalMedia.transientSong(context, request.uri)
                    }
                if (hit != null) {
                    playerVm.playQueue(listOf(hit), 0)
                }
            }

            is ExternalRequest.SearchSong -> {
                // 曲库还没装载完就等（结论没出来之前搜索必然为空）
                val libNow = libraryState.value
                if (!libNow.libraryLoaded) return@LaunchedEffect
                ExternalMedia.consumePending()
                // 全库搜索是几十毫秒级的过滤，别堵在 LaunchedEffect 的主线程上
                val hits = withContext(Dispatchers.Default) {
                    LibrarySearch.search(libNow.songs, request.query)
                }
                if (hits.isEmpty()) {
                    snackbarHostState.showSnackbar(context.getString(R.string.ms_search_not_found, request.query))
                } else {
                    playerVm.playQueue(hits, 0)
                }
            }

            is ExternalRequest.OpenSheet -> {
                ExternalMedia.consumePending()
                showAliyun = false
                pendingSheet = OnlineSonglists.Sheet(
                    source = request.source,
                    id = request.sheetId,
                    name = "",
                )
                navigateInTab(MainTab.DISCOVER) {
                    // 外部深链从发现页根起算：返回先回发现页，而不是退回上次的历史层级
                    LxBackStack.open(listOf(LxFrame(LxSection.HOME)), LxSection.SHEETS, LxDetail.SHEET)
                }
            }
        }
    }

    // ---------------------------------------------------------------- 返回层级
    //
    // Compose 的 BackHandler **后注册者优先**，所以这里的顺序 = 从下到上的页面栈，
    // 越靠后的越「上层」：
    //   内容页（在线 tab / 本地音乐 / 云盘）→ 曲库详情与多选 → 抽屉 → 覆盖层 → 播放页
    // 每层的 handler 一律带 !playerExpanded（覆盖层例外，它们本就能盖在播放页上）。
    //
    // 融合后的内容页只有一份：三个 tab 共用在线页 + 同一个 lxStack。
    //   · 「本地音乐」「云盘」都是「我的」里临时打开的子页 → 返回关掉子页回「我的」；
    //   · tab 根上返回回桌面（不 finish，前台播放服务还在）；
    //   · 分区栈与子页（歌单/榜单/搜索结果/我的列表详情）由 OnlinePage 内部
    //     后注册的 BackHandler 逐级消费，不会一次退穿到桌面。
    // 本地音乐是一帧：退栈就是返回上一层（「我的」或点开它的那个分区）。
    // 曲库内部的详情（歌单 / 分组）注册得更晚，先由它们消费，最后才退这一帧。
    BackHandler(enabled = !playerExpanded && showLocalLibrary && LxBackStack.canPop(lxStack)) {
        LxBackStack.back(lxStack)?.let { navigate(it) }
    }
    BackHandler(enabled = !playerExpanded && showAliyun) { showAliyun = false }
    val tabAtRoot = (showHome || showOnline || showLocalLibrary || showMineV2) &&
        !LxBackStack.canPop(lxStack)
    BackHandler(enabled = tabAtRoot && !playerExpanded && !drawerOpen) {
        (context as? Activity)?.moveTaskToBack(true)
    }

    // 抽屉在覆盖层之下：先注册；设置 / 报告等盖在它上面时，后注册者优先把返回收走。
    // 2026-11-25：旧顺序把抽屉写在设置之后，导致「从抽屉进设置再按返回」先收抽屉、
    // 设置页还盖着 —— 看起来就是返回没反应。顺序按真实层级排。
    BackHandler(enabled = !playerExpanded && drawerOpen) { drawerOpen = false }

    BackHandler(enabled = !playerExpanded && selecting) { lib.exitSelection() }
    BackHandler(enabled = !playerExpanded && !selecting && selectedPlaylist != null) { lib.closePlaylist() }
    BackHandler(
        enabled = !playerExpanded && !selecting && selectedPlaylist == null &&
            librarySelectedGroup != null,
    ) { lib.closeGroup() }

    // 覆盖层（设置 / 报告 / 日历 / 重复清理 / 统计）可以在播放页之上打开
    // （播放页悬浮窗速选里就有「更多设置」），所以它们不能因为 playerExpanded 而让位。
    BackHandler(enabled = showSettings) {
        showSettings = false
        crashLogText = null
    }
    BackHandler(enabled = showReport) { showReport = false }
    BackHandler(enabled = showCalendar) { showCalendar = false }
    BackHandler(enabled = showDuplicates) { showDuplicates = false }
    BackHandler(enabled = showLibraryStats) { showLibraryStats = false }
    BackHandler(enabled = showDownloadManager) { showDownloadManager = false }

    // 播放页：只有它上面**没有任何覆盖层**时才消费返回，避免「关掉播放页、设置还盖着」。
    val overlayAbovePlayer = showSettings || showReport || showCalendar || showDuplicates ||
        showLibraryStats || showDownloadManager
    BackHandler(enabled = playerExpanded && !overlayAbovePlayer) { playerVm.closePlayer() }

    // 一级列表的滚动位置托管：按视图各存一份，切视图（歌曲↔专辑↔歌手↔文件夹↔歌单）
    // 或进详情再返回时，列表都回到用户之前滚动到的位置。
    //
    // ⚠️ 必须声明在**本函数最外层**，不能放进 `listArea` 的 lambda，也不能放进 `when`：
    //   · 进详情时 `when` 的其它分支会离开组合；
    //   · 展开播放页 320ms 后 `underlyingVisible` 会把整个 `listArea()` 摘掉。
    // 两种情况只要让 holder 一起被 forget，它存下的 `LazyListState` 就一起没了 ——
    // 用户看到的是「关掉播放页，曲库跳回顶部」，并伴随整页重新组合与封面重新解码。
    val listStateHolder = rememberSaveableStateHolder()

    /** 一级列表 + 详情：手机与宽屏左栏共用同一份内容 */
    val listArea: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize()) {
            // P2-4：主内容区的分支收敛到纯函数（MainNavigation.kt），便于单测与扩展。
            when (
                mainRouteOf(
                    scanScope = libraryScanScope,
                    songsEmpty = librarySongs.isEmpty(),
                    scanning = libraryScanning,
                    hasSelectedGroup = librarySelectedGroup != null,
                )
            ) {
                // 首次进入 / 移除全部目录后：等待用户指定扫描范围，不自动扫任何位置
                MainRoute.SCAN_SETUP ->
                    ScanSetupView(
                        scanning = libraryScanning,
                        statusText = libraryStatusText,
                        onFullScan = requestFullScan,
                        onPickFolder = pickFolderAsScope,
                        modifier = Modifier.fillMaxSize(),
                        carMode = carMode,
                    )

                MainRoute.SCANNING -> ScanningState(libraryStatusText)

                // 歌单详情不在主内容区里：它是覆盖层（见文件下方），
                // 这样「我的」页与曲库页两个入口都能打开同一份实现。

                MainRoute.GROUP_DETAIL -> GroupDetail(
                    playerVm = playerVm,
                    library = libraryState.value,
                    player = playerState.value,
                    onBack = lib::closeGroup,
                    onSongLongPress = { actionSong = it },
                    carMode = carMode,
                )

                // 一级列表：用 view 作为 key，每个视图各记一份滚动位置，互不干扰。
                // 详情页（PlaylistDetail / GroupDetail）刻意留在这层之外 —— 每次进
                // 详情都从顶部开始，符合「打开一个新的分组 / 歌单」的预期。
                MainRoute.LIBRARY -> listStateHolder.SaveableStateProvider(libraryView.name) {
                    // 本地音乐只做曲库浏览：「歌单」这个视图已经移出（列表全部在「我的」）。
                    // 旧会话里若还停在 PLAYLIST，按歌曲列表渲染，并顺手把状态归位。
                    val browserView = if (libraryView == LibraryView.PLAYLIST) LibraryView.SONGS else libraryView
                    when (browserView) {
                        LibraryView.SONGS -> SongsList(
                            playerVm = playerVm,
                            library = libraryState.value,
                            player = playerState.value,
                            granted = granted,
                            onSongLongPress = { actionSong = it },
                            onEnterSelection = lib::enterSelection,
                            onToggleSelect = lib::toggleSelected,
                            onImportFolder = importFolder,
                            onFullScan = requestFullScan,
                            onOpenScanScope = { showScanScope = true },
                            // 车载：行高 / 字号 / 触控目标放大，且**禁用长按多选**（车机手势不可靠）
                            carMode = carMode,
                            onClearQuery = { lib.setQuery("") },
                            onClearFormatFilter = { lib.setFormatFilter(LibraryFormatFilter.NONE) },
                            onSearchOnline = { q ->
                                // 曲库本地搜不到 → 直接在线搜：结果页压在当前（曲库）栈上，
                                // 返回原路回到曲库，不再切到「搜索」Tab 让返回落在空搜索框。
                                pendingOnlineQuery = q
                                navigate(LxBackStack.open(lxStack, LxSection.SEARCH, LxDetail.RESULTS))
                            },
                        )

                        else -> GroupListView(
                            library = libraryState.value,
                            onOpen = lib::openGroup,
                            canRemove = libraryView == LibraryView.FOLDER,
                            onRemove = { folderRemoveConfirmGroup = it },
                            carMode = carMode,
                            granted = granted,
                            onImportFolder = importFolder,
                            onFullScan = requestFullScan,
                            onOpenScanScope = { showScanScope = true },
                            onClearQuery = { lib.setQuery("") },
                            onClearFormatFilter = { lib.setFormatFilter(LibraryFormatFilter.NONE) },
                            onSearchOnline = { q ->
                                // 曲库本地搜不到 → 直接在线搜：结果页压在当前（曲库）栈上，
                                // 返回原路回到曲库，不再切到「搜索」Tab 让返回落在空搜索框。
                                pendingOnlineQuery = q
                                navigate(LxBackStack.open(lxStack, LxSection.SEARCH, LxDetail.RESULTS))
                            },
                        )
                    }
                }
            }
        }
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        // 抽屉手势状态在根处提供一次：曲库 / 在线 / 云盘三页的右滑手势与抽屉本体
        // 共用同一个实例，跟手进度才能从手指传到抽屉面板（逐帧位移）。
        CompositionLocalProvider(LocalDrawerOpener provides drawerOpener) {
        // 整块内容抬到底部安全线之上：车机 Dock 会把它压住，也顺带修好手机三键导航
        // 盖住迷你播放条的老问题（surface 背景仍铺满全屏，不会露出黑边）。
        //
        // windGlow 铺在这一层而不是外层 Surface：Surface 自己会在 modifier 之后画
        // 底色，光晕画在它下面会被整块盖掉。
        Box(Modifier.fillMaxSize().padding(bottom = bottomSafe).windGlow()) {
            // 导航 V2：手机与车机统一底部四 Tab + 左上角点击工具抽屉，不再渲染车机常驻侧栏。
            Row(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
            ) {
                // 2026-10-31：播放页是不透明的全屏覆盖层，但 Compose **不做遮挡
                // 剔除** —— 展开后底下这一整棵子树（车机导航、曲库 LazyColumn 每行
                // 一张封面、底部大播放条里那条每 500ms 重绘的进度条）依然每帧被
                // 组合、测量、绘制。而车机启动即进播放页，`playerExpanded` 长期为真，
                // 这份浪费是常驻的。
                //
                // 延迟一个动画时长再隐藏：直接隐藏会让 slideIn 期间露出背景。
                // 收起时立刻恢复，动画一开始底层就在，不会有空档。
                //
                // v1.3.78 修复「从播放页回播放条时卡一下」：以前隐藏时直接把整棵
                // 子树**摘出组合**，收起瞬间再整页重新挂载 —— 可见的 LazyColumn 行、
                // 封面、列表状态在同帧重走组合+测量+解码，正好压在收起动画第一帧上。
                // 现在改为只停画（drawWithContent 跳过 drawContent），组合与已测量的
                // 列表节点保留；重新露出只是把缓存的绘制结果再画一遍，不再重挂。
                var underlyingHidden by remember { mutableStateOf(false) }
                LaunchedEffect(playerExpanded, navInstant) {
                    if (playerExpanded) {
                        // 再次进入播放页：当前曲歌词为空时补一次（在线曲首屏最容易落空）
                        playerVm.ensureLyrics()
                        if (navInstant) {
                            // 流畅模式（4a）：播放页一帧铺满，底层同帧停画，不等展开动画。
                            underlyingHidden = true
                            return@LaunchedEffect
                        }
                        underlyingHidden = false
                        delay(PLAYER_EXPAND_ANIM_MS)
                        underlyingHidden = true
                    } else {
                        underlyingHidden = false
                    }
                }
                // 收起时用 `!playerExpanded` 当场放行，不等上面 effect 回来再写一次状态：
                // 否则退出动画第一帧仍按「被盖住」跳过绘制，会在顶部露一帧底色。
                // 即时模式下展开态直接判不可见，不经过 320ms 延迟。
                val underlyingVisible = !playerExpanded || (!navInstant && !underlyingHidden)

                // 在线页槽位（0）是四个 Tab 下钻共用的实例：只在它可见时跟随当前 Tab 的栈，
                // 切到发现 / 我的 / 曲库根页时冻结在最后展示的那一帧。这样退场动画画的是原页，
                // 不必在隐藏时跟着主 Tab 栈变化整页重组（也不触发页面内的分区切换副作用）。
                val heldOnlineStack = remember { mutableStateOf(lxStack) }
                SideEffect { if (showOnline) heldOnlineStack.value = lxStack }
                val onlineStack = if (showOnline) lxStack else heldOnlineStack.value
                val onlinePlace = onlineStack.lastOrNull() ?: LxFrame(LxSection.SEARCH)

                Column(Modifier.weight(1f)) {
                // 导航 V2：底部四 Tab 与主内容区由 TabTransitionHost 统一驱动横向滑动。
                // 五个槽位常驻组合，切 Tab 不重建在线页 / 首页 / 曲库的状态与滚动位置；
                // 迷你播放条与底部 Tab 栏在宿主之外，滑动时保持固定。
                TabTransitionHost(
                    targetSlot = contentSlot,
                    slotOrder = CONTENT_SLOT_ORDER,
                    slotCount = 5,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) { slot, visible ->
                    when (slot) {
                        0 -> {
                    // ---- 在线页：常驻组合，勿挪到条件分支里 ----
                    OnlinePage(
                        place = onlinePlace,
                        canPop = LxBackStack.canPop(onlineStack),
                        onBack = {
                            LxBackStack.back(lxStack)?.let { navigate(it) }
                        },
                        onOpenDetail = { detail ->
                            navigate(LxBackStack.openDetail(lxStack, detail))
                        },
                        onSelectSection = { section ->
                            when (section) {
                                LxSection.HOME -> selectTab(MainTab.DISCOVER)
                                LxSection.SEARCH -> navigateInTab(MainTab.SEARCH) { listOf(LxFrame(LxSection.SEARCH)) }
                                LxSection.LOCAL -> selectTab(MainTab.LIBRARY)
                                LxSection.MINE -> navigateInTab(MainTab.MINE) { listOf(LxFrame(LxSection.MINE)) }
                                else -> navigate(LxBackStack.select(lxStack, section))
                            }
                        },
                        onDeepLink = { section, detail ->
                            navigate(LxBackStack.open(lxStack, section, detail))
                        },
                        // 「我的」里那两个按曲库现算的智能列表（最近添加 / 最常播放）。
                        // 曲目直接从内存里的曲库取，不落库、不请求。
                        localVirtuals = recallVirtuals,
                        songsOfVirtual = songsOfVirtual,
                        // 「我的」页的真实歌单（自建 + 从平台收进）：以前这一页只读
                        // `OnlineLists.summaries`，纯本地自建列表根本不出现。
                        localPlaylists = libraryPlaylists,
                        playlistsLoaded = playlistsLoaded,
                        onReloadPlaylists = lib::reloadPlaylists,
                        // 点开走全屏 PlaylistDetail：改名 / 删除 / 拖动 / 去重因此重新可达
                        onOpenPlaylist = { lib.openPlaylist(it) },
                        navForward = navForward,
                        // 队列标题记下来源：歌单名 / 榜单名 / 我的列表名由在线页给出
                        onPlay = { songs, index, origin ->
                            playerVm.setQueueOrigin(origin)
                            playerVm.playQueue(songs, index)
                        },
                        onPlayNext = { playerVm.playNext(it) },
                        onPlayNextAll = { playerVm.playNextAll(it) },
                        onEnqueueAll = { playerVm.enqueue(it) },
                        onReloadOnlineSource = playerVm::reloadOnlineSource,
                        currentKey = currentKey,
                        isPlaying = playerIsPlaying,
                        onOpenDrawer = { drawerOpen = true },
                        playerExpanded = playerExpanded,
                        // 详情打开时必须让位给 closePlaylist（见 onlineBackEnabled 注释）
                        backEnabled = onlineBackEnabled(
                            drawerOpen = drawerOpen,
                            settingsOpen = showSettings || showDownloadManager,
                            playerExpanded = playerExpanded,
                            playlistDetailOpen = selectedPlaylist != null,
                        ),
                        favoriteKeys = favoriteUris,
                        onOpenLocal = { selectTab(MainTab.LIBRARY) },
                        onNewPlaylist = { newPlaylistDialog = true },
                        requestedVirtual = pendingVirtual,
                        onConsumeVirtual = { pendingVirtual = null },
                        requestedSheet = pendingSheet,
                        onConsumeRequestedSheet = { pendingSheet = null },
                        requestedBoard = pendingBoard,
                        onConsumeRequestedBoard = { pendingBoard = null },
                        requestedQuery = pendingOnlineQuery,
                        onConsumeQuery = { pendingOnlineQuery = null },
                        // 在线页常驻组合：切 Tab 只把可见性置 false，页面级状态全部保留
                        active = visible,
                        onOpenSettings = { showSettings = true },
                        onOpenDownloadManager = { showDownloadManager = true },
                        localSongs = librarySongs,
                        onPlayLocal = { songs, index ->
                            playerVm.setQueueOrigin(context.getString(R.string.lib_title_local_music))
                            playerVm.playQueue(songs, index)
                        },
                        onFavoriteLocal = lib::toggleFavorite,
                        modifier = Modifier.fillMaxSize(),
                    )
                    }
                    2 -> if (visible) {
                    MineScreenV2(
                        library = libraryState.value,
                        onOpenVirtual = ::openVirtualFromOutside,
                        onOpenPlaylist = lib::openPlaylist,
                        onOpenDownloadManager = { showDownloadManager = true },
                        onNewPlaylist = { newPlaylistDialog = true },
                        onHeartMode = {
                            val favs = libraryState.value.extraFavorites
                            if (favs.isNotEmpty()) {
                                playerVm.setQueueOrigin(context.getString(R.string.info_playlist_favorites))
                                playerVm.playShuffled(favs)
                            } else {
                                uiScope.launch {
                                    snackbarHostState.showSnackbar(context.getString(R.string.pl_empty_virtual_body))
                                }
                            }
                        },
                        onOpenDrawer = { drawerOpen = true },
                        onOpenSearch = { selectTab(MainTab.SEARCH) },
                        segment = mineSegment,
                        onSegmentChange = { mineSegment = it },
                        dislikedCount = dislikedCount,
                        onOpenSubscription = { sheet ->
                            // 在「我的」Tab 内下钻到歌单详情：返回直接回新的「我的」页，不经过旧列表页
                            pendingSheet = sheet
                            navigate(LxBackStack.open(mineStack, LxSection.SHEETS, LxDetail.SHEET))
                        },
                        onPlayOnlineTracks = { tracks, origin ->
                            if (tracks.isNotEmpty()) {
                                uiScope.launch {
                                    if (OnlineSourceRegistry.isEmpty) {
                                        withContext(Dispatchers.IO) {
                                            LxSourceManager.ensureLoaded(context.applicationContext)
                                        }
                                    }
                                    val songs = withContext(Dispatchers.IO) {
                                        runCatchingCancellable {
                                            OnlineLibrary(context.applicationContext).upsertAll(tracks)
                                        }.getOrDefault(emptyList())
                                    }
                                    if (songs.isEmpty()) {
                                        snackbarHostState.showSnackbar(context.getString(R.string.online_error_title))
                                    } else {
                                        playerVm.setQueueOrigin(origin)
                                        playerVm.playQueue(songs, 0)
                                    }
                                }
                            }
                        },
                        onReloadPlaylists = lib::reloadPlaylists,
                        onMovePlaylistsToFolder = { ids, folder ->
                            uiScope.launch {
                                val moved = withContext(Dispatchers.IO) {
                                    runCatchingCancellable {
                                        val norm = folder.trim().take(60)
                                        MusicDb.get(context.applicationContext).playlistDao().setFolder(ids, norm)
                                        ids.size
                                    }.getOrDefault(0)
                                }
                                if (moved > 0) {
                                    lib.reloadPlaylists()
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.pl_move_group_done, moved),
                                    )
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                    }
                    1 -> if (visible) {
                        // 首页 V2：手机与车机共用同一个 HomeScreen；顶部四标签（推荐 / 排行榜 /
                        // 歌单 / 最近播放）是页内标签，切换只换内容区、不换整页、不压栈。
                        val tabGroups = remember(onlineCatalog) { onlineBoardGroups(onlineCatalog) }
                        HomeScreen(
                            library = libraryState.value,
                            listState = homeListState,
                            tab = homeTab,
                            onSelectTab = { homeTab = it },
                            onOpenDrawer = { drawerOpen = true },
                            onSearch = { selectTab(MainTab.SEARCH) },
                            onOpenLocal = {
                                lib.closePlaylist()
                                lib.closeGroup()
                                lib.setView(LibraryView.SONGS)
                                selectTab(MainTab.LIBRARY)
                            },
                            onOpenFavorites = { openVirtualFromOutside(VirtualPlaylist.FAVORITES) },
                            onOpenRecent = { homeTab = 3 },
                            onOpenMyLists = { selectTab(MainTab.MINE) },
                            onOpenRecentAdded = { openVirtualFromOutside(VirtualPlaylist.RECENTLY_ADDED) },
                            // 四宫格 / 「全部」：留在发现页内切到对应标签，不再跳整页
                            onOpenOnlineSheets = { homeTab = 2 },
                            onOpenOnlineBoards = { homeTab = 1 },
                            onlineDiscovery = homeOnline,
                            onRetryOnlineSheets = onlineVm::retryHomeSheets,
                            onRetryOnlineBoard = onlineVm::retryHomeBoard,
                            onOpenOnlineSheet = { sheet ->
                                pendingSheet = sheet
                                navigate(LxBackStack.open(lxStack, LxSection.SHEETS, LxDetail.SHEET))
                            },
                            onOpenOnlineBoard = { board ->
                                pendingBoard = board
                                navigate(LxBackStack.open(lxStack, LxSection.BOARDS, LxDetail.BOARD))
                            },
                            onPlaySongs = { songs, index, origin ->
                                playerVm.setQueueOrigin(origin)
                                playerVm.playQueue(songs, index)
                            },
                            onSongLongPress = { actionSong = it },
                            onOpenPlaylist = lib::openPlaylist,
                            onRequestScan = requestFullScan,
                            onOpenScanScope = { showScanScope = true },
                            onContinuePlay = {
                                val playerNow = playerState.value
                                if (playerNow.current == null) {
                                    val libNow = libraryState.value
                                    val queue = applyLibraryFormatFilter(libNow.songs, libNow.formatFilter)
                                    if (queue.isNotEmpty()) playerVm.playShuffled(queue) else playerVm.openPlayer()
                                } else if (!playerNow.isPlaying) {
                                    playerVm.togglePlay()
                                } else {
                                    playerVm.openPlayer()
                                }
                            },
                            onOpenAliyun = { showAliyun = true },
                            // 排行榜 / 歌单 / 最近播放标签的真实数据：与在线页共用同一份状态
                            boardsGroups = tabGroups,
                            boardSource = homeBoardSource.ifEmpty { onlineVm.discoverSource },
                            onBoardSourceChange = { homeBoardSource = it },
                            boardsListState = homeBoardListState,
                            songlistState = onlineVm.songlistState,
                            sheetGridState = homeSheetGridState,
                            // remember：否则每次主界面重组都会生成新的 List / Map，
                            // 参数按引用比较不相等，把隐藏的发现页也一起拖进重组。
                            sheetSources = remember(onlineCatalog) {
                                onlineCatalog?.songlistIds()?.takeIf { it.isNotEmpty() }
                                    ?: OnlineSonglists.SOURCES
                            },
                            sheetSourceNames = remember(onlineCatalog) {
                                onlineCatalog?.sources?.associate { it.id to it.name }
                                    ?: BuiltInSearch.SOURCE_NAMES
                            },
                            sheetSearchHistory = onlineVm.sheetSearchHistory,
                            sheetRecent = homeRecentSheets,
                            sheetSaved = homeSavedSheets,
                            onSheetSearchSubmitted = { q -> onlineVm.rememberQuery(q) },
                            onClearSheetSearchHistory = { onlineVm.clearSearchHistory() },
                            recent = libraryExtraRecent,
                            currentKey = currentKey,
                            isPlaying = playerIsPlaying,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    3 -> if (visible) {
                    // 阿里云盘一级页（v1.1.75）：自带头部（返回/标题/菜单），顶替
                    // LibraryHeader + 曲库列表的位置；迷你播放条保留在下面，播云盘歌
                    // 时照常显示。选曲库视图会自动退出云盘页（见抽屉的 onSelectView）。
                    AliyunPanPage(
                        onPlay = { songs, index ->
                            playerVm.setQueueOrigin(context.getString(R.string.drawer_aliyun))
                            playerVm.playQueue(songs, index)
                        },
                        // 云盘是「我的」里临时打开的子页：返回一律关掉它回「我的」，
                        // 与上层 showAliyun 的 BackHandler 同一口径。
                        onClose = { showAliyun = false },
                        onOpenDrawer = { drawerOpen = true },
                        // 抽屉开着时云盘页不拦返回键：返回键优先收抽屉（云盘页在子目录
                        // 里会拦返回逐级回上级，两个 BackHandler 后注册者优先，必须让位）
                        backEnabled = !drawerOpen && !showSettings && !playerExpanded,
                        modifier = Modifier.fillMaxSize(),
                    )
                    }
                    4 -> if (visible) {
                        Column(Modifier.fillMaxSize()) {
                // UI v2 阶段四：工具菜单一套动作，手机与车机共用同一个 LibraryToolsMenu。
                val tools = LibraryToolsActions(
                    onOpenScanScope = { showScanScope = true },
                    onRescan = { lib.scan() },
                    onFullScan = requestFullScan,
                    onImportFolder = importFolder,
                    onRequestPermission = { permissionLauncher.launch(arrayOf(audioPermission)) },
                    onRefreshLyrics = lib::refreshLyrics,
                    onDownloadLyrics = {
                        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                            !hasPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        ) {
                            writeStorageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        } else {
                            lib.downloadLyrics()
                        }
                    },
                    onDeepScan = {
                        // 部分车机 ROM 裁掉「所有文件访问」系统页：直接 startActivity 抛
                        // ActivityNotFoundException 会把界面直接崩掉。打不开时退回应用详情页。
                        lib.deepScanSettingsIntent()?.let { intent ->
                            val opened = runCatching {
                                context.startActivity(
                                    intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }.isSuccess
                            if (!opened) {
                                runCatching {
                                    context.startActivity(
                                        android.content.Intent(
                                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        )
                                            .setData(
                                                android.net.Uri.fromParts("package", context.packageName, null),
                                            )
                                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            }
                        }
                    },
                    onOpenReport = { showReport = true },
                )
                LibraryV2Header(
                    library = libraryState.value,
                    granted = granted,
                    tools = tools,
                    onQuery = lib::setQuery,
                    onSubmitSearch = lib::submitSearch,
                    onSelectView = lib::setView,
                    onRandomPlay = {
                        val libNow = libraryState.value
                        val queue = applyLibraryFormatFilter(libNow.songs, libNow.formatFilter)
                        if (queue.isNotEmpty()) playerVm.playShuffled(queue)
                    },
                    onOpenRecentlyAdded = {
                        openVirtualFromOutside(VirtualPlaylist.RECENTLY_ADDED)
                    },
                    onOpenDrawer = { drawerOpen = true },
                )

                // 停画而不摘除：组合保留 → 收起时不重挂整页；隐藏期间 drawContent 直接
                // 跳过 → 被播放页盖住时不产生任何绘制（车机常驻播放页的收益不丢）。
                // 底部迷你播放条仍在下面按 `underlyingVisible` 摘除，它才是每 500ms
                // 跟着进度重绘的那一个。
                Box(
                    Modifier
                        .weight(1f)
                        .drawWithContent {
                            if (underlyingVisible) drawContent()
                        }
                        // 被播放页盖住时清掉无障碍语义：否则 TalkBack 仍能聚焦到看不见的
                        // 曲库条目（以前整棵子树被摘出组合自然不存在这个问题）。
                        .then(
                            if (underlyingVisible) Modifier
                            else Modifier.clearAndSetSemantics { }
                        )
                ) {
                    // 曲库主内容（含 LazyColumn 与列表状态）不参与进场/退场动效：
                    // v1.3.110 曾用 AnimatedContent 包住整棵 listArea，切换选择态时
                    // 过渡期会同时组合两份重内容树，掉帧与状态冲突风险都不可控。
                    // 回到硬切，符合流畅模式「即时切换、不留拖影」的目标。
                    if (selecting) {
                        SelectionBar(
                            count = selectionCount,
                            onExit = lib::exitSelection,
                            onSelectAll = lib::selectAllVisible,
                            onInvert = lib::invertSelection,
                            onAddToPlaylist = { showBulkAddToPlaylist = true },
                            onFavorite = { lib.bulkSetFavorite(true) },
                            onEnqueue = lib::bulkAddToQueue,
                            onRemoveFromLibrary = { lib.bulkRemoveFromLibrary() },
                            onDeleteFiles = { bulkDeleteConfirm = true },
                            carMode = carMode,
                        )
                    } else {
                        listArea()
                    }
                }
                        }
                    }
                    }
                    }
                    // 个人歌单详情：在 Tab 内容区内下钻（盖在当前页之上），
                    // 底部四 Tab 与迷你播放条保持常驻；返回直接回到打开它的那一页。
                    // 退场动画期间 library.selectedPlaylist 已置 null，用 lastPlaylist
                    // 让详情内容留到滑出结束，避免动画中先闪成空白。
                    AnimatedVisibility(
                        visible = selectedPlaylist != null,
                        enter = NavigationMotion.enterDrill(instant = navInstant),
                        exit = NavigationMotion.exitDrill(instant = navInstant),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        val info = selectedPlaylist ?: lastPlaylist
                        if (info != null) {
                            Box(Modifier.fillMaxSize()) {
                                PlaylistDetail(
                                    lib = lib,
                                    playerVm = playerVm,
                                    library = libraryState.value,
                                    player = playerState.value,
                                    playlist = info,
                                    onBack = lib::closePlaylist,
                                    carMode = carMode,
                                )
                            }
                        }
                    }

                if (!selecting && underlyingVisible) {
                    // UI v2 阶段四：一套播放回调、一个统一入口；手机也拿到收藏键，
                    // 平板按密度表启用大尺寸呈现态。放进 Column 而不是浮在最上层，
                    // 这样列表不会被它遮住，Snackbar 也不会和它打架。
                    NowPlayingBar(
                        song = currentSong,
                        isPlaying = playerIsPlaying,
                        progressFlow = playerVm.progress,
                        isFavorite = currentSong?.let { it.stableKey in favoriteUris } == true,
                        onToggleFavorite = { playerState.value.current?.let { lib.toggleFavorite(it) } },
                        onExpand = playerVm::openPlayer,
                        onToggle = playerVm::togglePlay,
                        onNext = playerVm::next,
                        onPrevious = playerVm::previous,
                        onSeek = playerVm::seekTo,
                        onShowQueue = {
                            playerVm.refreshQueue()
                            showQueue = true
                        },
                    )
                }
                // 底部四 Tab 常驻；迷你播放条悬浮在 Tab 上方，与 Ardot 终稿一致。
                if (underlyingVisible) {
                    BottomTabBar(
                        active = activeTab,
                        onSelect = ::selectTab,
                    )
                }
                }
            }

            // 车载「回到播放页」：记下进来前处于哪个全屏覆盖层并暂时收起它，
            // 播放页收起时由上面的 LaunchedEffect 原路恢复；底层 Tab / 歌单详情保持不动。
            val openPlayerFromAnywhere: () -> Unit = {
                val target = when {
                    showSettings -> PlayerReturnOverlay.SETTINGS
                    showDownloadManager -> PlayerReturnOverlay.DOWNLOAD_MANAGER
                    showLibraryStats -> PlayerReturnOverlay.LIBRARY_STATS
                    showDuplicates -> PlayerReturnOverlay.DUPLICATES
                    showCalendar -> PlayerReturnOverlay.CALENDAR
                    showReport -> PlayerReturnOverlay.REPORT
                    else -> null
                }
                playerReturnOverlay = target
                playerReturnSettingsPage = if (target == PlayerReturnOverlay.SETTINGS) settingsCurrentPage else null
                when (target) {
                    PlayerReturnOverlay.SETTINGS -> showSettings = false
                    PlayerReturnOverlay.DOWNLOAD_MANAGER -> showDownloadManager = false
                    PlayerReturnOverlay.LIBRARY_STATS -> showLibraryStats = false
                    PlayerReturnOverlay.DUPLICATES -> showDuplicates = false
                    PlayerReturnOverlay.CALENDAR -> showCalendar = false
                    PlayerReturnOverlay.REPORT -> showReport = false
                    null -> Unit
                }
                playerVm.openPlayer()
            }

            // 左上角工具抽屉：仅点击左上角按钮打开，贴左全高、设置固定底部，
            // 内容只放低频工具与系统设置，与其它四个 Tab 零重复。
            ToolDrawer(
                open = drawerOpen,
                actions = ToolDrawerActions(
                    onOpenCalendar = { openCalendar() },
                    onOpenReport = { showReport = true },
                    onOpenLibraryStats = { showLibraryStats = true },
                    onOpenDuplicates = { showDuplicates = true },
                    onOpenScanScope = { showScanScope = true },
                    onOpenSettings = {
                        settingsEntryPage = SettingsPage.ROOT
                        showSettings = true
                    },
                ),
                onClose = { drawerOpen = false },
                modifier = Modifier.statusBarsPadding(),
            )

            // ---------------------------------------------------------------- 播放页 / 设置页 / 报告 / 重复清理覆盖在最上层（v1.1.14 起没有双栏，播放页一律全屏覆盖）
            AnimatedVisibility(
                visible = playerExpanded,
                enter = NavigationMotion.enterSheetUp(instant = navInstant),
                exit = NavigationMotion.exitSheetDown(instant = navInstant),
                modifier = Modifier.fillMaxSize(),
            ) {
                PlayerPane(
                    playerVm = playerVm,
                    player = playerState.value,
                    library = libraryState.value,
                    lib = lib,
                    canDrawOverlay = canDrawOverlay,
                    onShowQueue = { playerVm.refreshQueue(); showQueue = true },
                    onShowAudioInfo = { playerState.value.current?.let { infoSong = it; playerVm.inspectAudio(it) } },
                    // 播放页「加入列表…」：与曲库长按菜单同一个弹层
                    onAddToPlaylist = { addToPlaylistSong = it },
                    // 信息页「所在列表」标签：收起播放页后跳到那份列表（收藏 / 本地歌单 / 在线订阅）
                    onOpenSongList = { target ->
                        // 这是主动跳到列表页，不该在收起播放页后恢复进来前的覆盖层。
                        playerReturnOverlay = null
                        playerReturnSettingsPage = null
                        playerVm.closePlayer()
                        when (target) {
                            SongListTarget.Favorites -> {
                                showAliyun = false
                                openVirtualFromOutside(VirtualPlaylist.FAVORITES)
                            }
                            is SongListTarget.LocalPlaylist -> {
                                val info = libraryState.value.playlists.firstOrNull { it.id == target.id }
                                    ?: PlaylistInfo(id = target.id, name = target.name, songCount = 0)
                                lib.openPlaylist(info)
                            }
                            is SongListTarget.OnlineSubscription -> {
                                showAliyun = false
                                pendingSheet = OnlineSonglists.Sheet(
                                    source = target.source,
                                    id = target.sheetId,
                                    name = target.name,
                                    cover = target.cover,
                                )
                                navigate(LxBackStack.open(lxStack, LxSection.SHEETS, LxDetail.SHEET))
                            }
                        }
                    },
                    onResolveOnlineTrack = playerVm::onlineTrackOf,
                    onExportLyrics = { uri -> playerVm.exportLyrics(uri) },
                    // 悬浮窗样式速选面板的「更多设置…」：直接掀开设置覆盖层
                    onOpenSettings = { settingsEntryPage = SettingsPage.OVERLAY; drawerOpen = false; showSettings = true },
                    backEnabled = !overlayAbovePlayer,
                )
            }

            AnimatedVisibility(
                visible = showSettings,
                enter = NavigationMotion.enterDrill(instant = navInstant),
                exit = NavigationMotion.exitDrill(instant = navInstant),
                modifier = Modifier.fillMaxSize(),
            ) {
                // 这两个偏好只写 SharedPreferences、不走 StateFlow，直接读方法
                // 拿到的是一次性快照，开关点了 UI 也不动（用户看起来就是"关不掉"）。
                // 用本地 state 兜住显示，回调里同步写回。
                var dynamicThemeOn by remember { mutableStateOf(playerVm.dynamicThemeEnabled()) }
                var materialYouOn by remember { mutableStateOf(playerVm.materialYouEnabled()) }
                var autoCheckUpdateOn by remember { mutableStateOf(updateVm.autoCheckUpdateEnabled()) }
                // 悬浮窗状态只在本层可见时订阅：离开设置页就取消，改字号不会波及主界面
                val overlayStyle by playerVm.overlay.collectAsStateWithLifecycle()
                // 明暗模式与「数据与存储」快照同样移进设置层再订阅，主界面不再跟着重组
                // （明暗模式设置页改档立刻反映到选中态，读同一条流）。
                val themeMode by playerVm.themeMode.collectAsStateWithLifecycle()
                val maintenanceReport by settings.maintenanceReport.collectAsStateWithLifecycle()
                // 下载线路同样只存在 SharedPreferences 里，用本地 state 兜住显示
                var downloadRouteOn by remember { mutableStateOf(updateVm.downloadRoute()) }
                SettingsScreen(
                    library = libraryState.value,
                    player = playerState.value,
                    overlay = overlayStyle,
                    update = updateState.value,
                    themeMode = themeMode,
                    dynamicTheme = dynamicThemeOn,
                    materialYou = materialYouOn,
                    autoCheckUpdate = autoCheckUpdateOn,
                    crashLogCount = crashLogCount,
                    crashLogText = crashLogText,
                    initialPage = settingsRestorePage ?: settingsEntryPage,
                    // 只有车载需要记住设置子页以便从播放页原路返回；手机端不写状态，避免多余重组。
                    onPageChange = { if (carMode) settingsCurrentPage = it },
                    onClose = {
                        showSettings = false
                        crashLogText = null
                    },
                    // 音源管理唯一入口：关掉设置层，压入音源管理分区。
                    onOpenSources = {
                        playerReturnOverlay = null
                        showSettings = false
                        navigate(LxBackStack.select(lxStack, LxSection.SOURCES))
                    },
                    onOpenDownloads = {
                        playerReturnOverlay = null
                        showSettings = false
                        crashLogText = null
                        showDownloadManager = true
                    },
                    // 云盘唯一入口：设置 → 实验室功能；关掉设置层后展示云盘页
                    onOpenAliyun = {
                        playerReturnOverlay = null
                        showSettings = false
                        crashLogText = null
                        showAliyun = true
                    },
                    onDynamicTheme = { dynamicThemeOn = it; playerVm.setDynamicTheme(it) },
                    onMaterialYou = { materialYouOn = it; playerVm.setMaterialYou(it) },
                    onThemeMode = playerVm::setThemeMode,
                    onCarMode = playerVm::setCarMode,
                    onLyricOverlay = playerVm::setLyricOverlay,
                    onTestBootPlayback = playerVm::startPlaybackInBackground,
                    onLyricOverlayLines = playerVm::setLyricOverlayLines,
                    onLyricOverlayHandles = playerVm::setOverlayHandles,
                    onOverlayHandle = playerVm::setOverlayHandle,
                    onOverlayHandleOrder = playerVm::setOverlayHandleOrder,
                    onLyricOverlayFullHeight = playerVm::setLyricOverlayFullHeight,
                    onLyricOverlayFullWidthPercent = playerVm::setLyricOverlayFullWidthPercent,
                    onLyricOverlayFullOffsetPercent = playerVm::setLyricOverlayFullOffsetPercent,
                    onLyricOverlayShowTitle = playerVm::setLyricOverlayShowTitle,
                    onLyricOverlayTitleSp = playerVm::setLyricOverlayTitleSp,
                    onLyricOverlayTextSp = playerVm::setLyricOverlayTextSp,
                    onLyricOverlayAlign = playerVm::setLyricOverlayAlign,
                    onLyricOverlayPauseMode = playerVm::setLyricOverlayPauseMode,
                    onLyricOverlayWidthPercent = playerVm::setLyricOverlayWidthPercent,
                    onLyricOverlayTextColor = playerVm::setLyricOverlayTextColor,
                    onLyricOverlayBoxHeightPercent = playerVm::setLyricOverlayBoxHeightPercent,
                    onLyricOverlayFullHeightPercent = playerVm::setLyricOverlayFullHeightPercent,
                    onLyricOverlayXPercent = playerVm::setLyricOverlayXPercent,
                    onLyricOverlayYPercent = playerVm::setLyricOverlayYPercent,
                    onLyricOverlayFullYPercent = playerVm::setLyricOverlayFullYPercent,
                    onLyricOverlayBgColor = playerVm::setLyricOverlayBgColor,
                    onLyricOverlayBgAlphaPercent = playerVm::setLyricOverlayBgAlphaPercent,
                    onLyricOverlayCornerRadiusDp = playerVm::setLyricOverlayCornerRadiusDp,
                    onLyricOverlayBorderWidthDp = playerVm::setLyricOverlayBorderWidthDp,
                    onLyricOverlayBorderColor = playerVm::setLyricOverlayBorderColor,
                    onLyricOverlayLineSpacingDp = playerVm::setLyricOverlayLineSpacingDp,
                    onLyricOverlayCurrentColor = playerVm::setLyricOverlayCurrentColor,
                    onLyricOverlayDimPercent = playerVm::setLyricOverlayDimPercent,
                    onLyricOverlayStrokeWidthDp = playerVm::setLyricOverlayStrokeWidthDp,
                    onLyricOverlayStrokeEnabled = playerVm::setLyricOverlayStrokeEnabled,
                    onLyricOverlayStrokeColor = playerVm::setLyricOverlayStrokeColor,
                    onLyricOverlayFadeMs = playerVm::setLyricOverlayFadeMs,
                    onLyricOverlayTitleMode = playerVm::setLyricOverlayTitleMode,
                    // v1.2.54：标题块（位置 / 对齐 / 颜色 / 描边）与分角色样式
                    onLyricOverlayTitlePos = playerVm::setLyricOverlayTitlePos,
                    onLyricOverlayTitleAlign = playerVm::setLyricOverlayTitleAlign,
                    onLyricOverlayTitleColor = playerVm::setLyricOverlayTitleColor,
                    onLyricOverlayTitleStrokeEnabled = playerVm::setLyricOverlayTitleStrokeEnabled,
                    onLyricOverlayTitleStrokeWidthDp = playerVm::setLyricOverlayTitleStrokeWidthDp,
                    onLyricOverlayTitleStrokeColor = playerVm::setLyricOverlayTitleStrokeColor,
                    onLyricOverlayCurrentSp = playerVm::setLyricOverlayCurrentSp,
                    onLyricOverlayContextSp = playerVm::setLyricOverlayContextSp,
                    onLyricOverlayContextColor = playerVm::setLyricOverlayContextColor,
                    onWordByWord = playerVm::setWordByWord,
                    onWordSungColor = playerVm::setWordSungColor,
                    onWordUnsungAlpha = playerVm::setWordUnsungAlpha,
                    onLyricOverlayHiddenApps = playerVm::setLyricOverlayHiddenApps,
                    onLyricOverlayHideWhenPano = playerVm::setLyricOverlayHideWhenPano,
                    onApplyOverlayPreset = playerVm::applyOverlayPreset,
                    onOverlayDisplayId = playerVm::setLyricOverlayDisplayId,
                    onCopyOverlayStyleToDark = playerVm::copyOverlayStyleToDark,
                    onClearOverlayDarkStyle = playerVm::clearOverlayDarkStyle,
                    onForegroundLogEnabled = playerVm::setForegroundLogEnabled,
                    onDebugUnlocked = playerVm::setDebugUnlocked,
                    onOverlayEditing = playerVm::setOverlayEditing,
                    onOverlayPreview = playerVm::previewOverlay,
                    canDrawOverlay = canDrawOverlay,
                    overlayHealth = overlayHealthState.value,
                    onLyricScale = playerVm::setLyricScale,
                    onLyricTapSeeks = playerVm::setLyricTapSeeks,
                    onCarHideVinyl = playerVm::setCarHideVinyl,
                    onLyricAutoHide = playerVm::setLyricAutoHide,
                    onAutoResume = playerVm::setAutoResume,
                    onAutoPlayOnBoot = playerVm::setAutoPlayOnBoot,
                    onQueueEndPause = playerVm::setQueueEndPause,
                    onMuteAutoPause = playerVm::setMuteAutoPause,
                    onDefaultPlayMode = playerVm::setDefaultPlayMode,
                    onSkipDisliked = playerVm::setSkipDisliked,
                    onOpenPlayerOnLaunch = playerVm::setOpenPlayerOnLaunch,
                    onDefaultLyricsPane = playerVm::setDefaultLyricsPane,
                    onClearStats = lib::clearPlayStats,
                    maintenance = maintenanceReport,
                    onRefreshMaintenance = settings::refreshMaintenanceReport,
                    onCleanupMissingSongs = {
                        settings.cleanupMissingSongs(onDone = lib::reloadAll)
                    },
                    onClearCoverCache = settings::clearCoverCache,
                    onResetUserData = {
                        settings.resetAllUserData(onDone = lib::reloadAll)
                    },
                    onResetLibrary = {
                        // 注意不是 reloadAll()：范围还停在「全盘」时会立刻重扫，
                        // 刚清空的曲库会被填回来（见 LibraryViewModel.onLibraryCleared）
                        settings.resetLibrary(onDone = lib::onLibraryCleared)
                    },
                    onRestoreExcluded = lib::restoreExcludedSongs,
                    onOpenReport = { showReport = true },
                    onOpenDuplicates = { showDuplicates = true },
                    onOpenStats = { showLibraryStats = true },
                    minSongDurationSec = lib.minSongDurationSec(),
                    onMinSongDurationSec = lib::setMinSongDurationSec,
                    scanBlocklist = lib.scanBlocklist(),
                    onScanBlocklist = lib::setScanBlocklist,
                    onLoadCrashLog = { crashLogText = settings.crashLogText() },
                    onExportCrashLog = { crashExportLauncher.launch("music-player-crash-${System.currentTimeMillis()}.txt") },
                    onClearCrashLog = {
                        settings.clearCrashLog()
                        crashLogText = null
                        crashLogCount = settings.crashLogCount()
                    },
                    onCheckUpdate = updateVm::checkUpdate,
                    onDownloadUpdate = updateVm::downloadUpdate,
                    onInstallUpdate = updateVm::installUpdate,
                    onGrantInstallPermission = updateVm::grantInstallPermission,
                    onAutoCheckUpdate = { autoCheckUpdateOn = it; updateVm.setAutoCheckUpdate(it) },
                    downloadRoute = downloadRouteOn,
                    onDownloadRoute = { downloadRouteOn = it; updateVm.setDownloadRoute(it) },
                    onSwitchDownloadRoute = updateVm::switchDownloadRoute,
                    onPingRoutes = updateVm::pingRoutes,
                    onOpenReleasePage = updateVm::openReleasePage,
                    onIgnoreUpdate = updateVm::ignoreUpdate,
                    onDismissUpdateDialog = updateVm::dismissUpdateDialog,
                )
            }

            AnimatedVisibility(
                visible = showReport,
                enter = NavigationMotion.enterDrill(instant = navInstant),
                exit = NavigationMotion.exitDrill(instant = navInstant),
                modifier = Modifier.fillMaxSize(),
            ) {
                ListeningReportScreen(
                    state = libraryState.value.report,
                    onClose = { showReport = false },
                    onSetDays = lib::setReportDays,
                    onSetFilter = lib::setReportFilter,
                    onPlayTop = { songs -> if (songs.isNotEmpty()) playerVm.playQueue(songs, 0) },
                    onOpenCalendar = { openCalendar(forceReload = true) },
                )
            }


            AnimatedVisibility(
                visible = showCalendar,
                enter = NavigationMotion.enterDrill(instant = navInstant),
                exit = NavigationMotion.exitDrill(instant = navInstant),
                modifier = Modifier.fillMaxSize(),
            ) {
                ListenCalendarScreen(
                    state = libraryState.value.report?.calendar,
                    onClose = { showCalendar = false },
                    onLoadMonth = lib::loadCalendar,
                )
            }

            AnimatedVisibility(
                visible = showDuplicates,
                enter = NavigationMotion.enterDrill(instant = navInstant),
                exit = NavigationMotion.exitDrill(instant = navInstant),
                modifier = Modifier.fillMaxSize(),
            ) {
                DuplicateCleanupScreen(
                    state = libraryState.value,
                    onClose = { showDuplicates = false },
                    onScan = lib::scanDuplicates,
                    onClean = lib::cleanDuplicates,
                    onClear = lib::clearDuplicateScan,
                )
            }

            // 曲库格式与容量：与收听报告 / 重复清理同级的全屏子页。
            // 统计在组合期现算（remember 只跟曲库变），没有异步、没有 loading 态 ——
            // 曲库本来就在内存里，几百到几万首的聚合是毫秒级的事。
            AnimatedVisibility(
                visible = showLibraryStats,
                enter = NavigationMotion.enterDrill(instant = navInstant),
                exit = NavigationMotion.exitDrill(instant = navInstant),
                modifier = Modifier.fillMaxSize(),
            ) {
                LibraryStatsScreen(
                    stats = remember(librarySongs) { buildLibraryStats(librarySongs) },
                    onClose = { showLibraryStats = false },
                )
            }

            AnimatedVisibility(
                visible = showDownloadManager,
                enter = NavigationMotion.enterDrill(instant = navInstant),
                exit = NavigationMotion.exitDrill(instant = navInstant),
                modifier = Modifier.fillMaxSize(),
            ) {
                DownloadManagerPage(
                    onClose = { showDownloadManager = false },
                    onOpenSettings = {
                        showDownloadManager = false
                        settingsEntryPage = SettingsPage.ONLINE_HUB
                        showSettings = true
                    },
                    onPlay = { songs, index ->
                        if (songs.isNotEmpty()) {
                            playerVm.setQueueOrigin("下载管理")
                            playerVm.playQueue(songs, index)
                        }
                        showDownloadManager = false
                    },
                )
            }

            // 车载「回到播放页」悬浮按钮：只给**没有播放条**的页面用（设置 / 报告 / 下载管理 /
            // 统计等全屏覆盖层）。底层 Tab、歌单详情等页面底部已有迷你播放条，点播放条即可进
            // 播放页，再放一个按钮就是重复入口。悬浮在内容之上不占布局；横屏时底部 Tab 已收窄
            // 居中让出左下角。收起播放页按进来前的来源原路返回（见 openPlayerFromAnywhere）。
            val fullOverlayOpen = showSettings || showReport || showCalendar || showDuplicates ||
                showLibraryStats || showDownloadManager
            // 与上面 NowPlayingBar 的渲染条件对齐：有歌 + 非多选 + 没有全屏覆盖层，才会真的露出播放条
            val hasMiniPlayerBar = currentSong != null && !fullOverlayOpen
            if (carMode && !playerExpanded && !drawerOpen && !selecting && !hasMiniPlayerBar) {
                Button(
                    onClick = openPlayerFromAnywhere,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 16.dp, bottom = 8.dp)
                        .height(48.dp),
                ) {
                    Icon(
                        imageVector = AppIcons.Lyrics,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.player))
                }
            }

            // Snackbar 移到顶部：底部已经被迷你条 + 导航栏占满
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 6.dp),
            ) { data ->
                CompactSnackbar(data)
            }

            // ------------------------------------------------ 抽屉与对话框
            actionSong?.let { song ->
                SongActionsSheet(
                    song = song,
                    isFavorite = song.stableKey in favoriteUris,
                    carMode = carMode,
                    // 删除文件入口只在文件夹视图开放（歌曲视图的操作以播放管理为主，避免误删）
                    canDelete = libraryView == LibraryView.FOLDER,
                    onDismiss = { actionSong = null },
                    onToggleFavorite = { lib.toggleFavorite(song) },
                    onPlayNext = { playerVm.playNext(song) },
                    onAddToPlaylist = { addToPlaylistSong = song },
                    onEdit = { editSong = song },
                    // 「查看专辑 / 查看歌手」是从当前视图跳出去的：返回要回到原视图
                    onViewAlbum = {
                        lib.openGroupFrom(
                            LibraryView.ALBUM,
                            GroupInfo(song.albumOrUnknown, song.albumOrUnknown, "", 0, song),
                        )
                    },
                    onViewArtist = {
                        lib.openGroupFrom(
                            LibraryView.ARTIST,
                            GroupInfo(song.artistOrUnknown, song.artistOrUnknown, "", 0, song),
                        )
                    },
                    onAudioInfo = { infoSong = song; playerVm.inspectAudio(song) },
                    onDelete = {
                        actionSong = null
                        deleteConfirmSong = song
                    },
                )
            }

            // 点播已标记不喜欢的歌曲（自动跳过开启时）：询问是否取消不喜欢并播放
            val pendingDislike by playerVm.pendingDislikePlay.collectAsStateWithLifecycle()
            pendingDislike?.let { pending ->
                AppDialog(
                    onDismissRequest = playerVm::cancelPendingDislikePlay,
                    title = { Text(stringResource(R.string.dislike_already_prompt)) },
                    text = { Text(pending.title) },
                    confirmButton = {
                        TextButton(onClick = playerVm::confirmPlayDisliked) {
                            Text(stringResource(R.string.dislike_restore_and_play))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = playerVm::cancelPendingDislikePlay) {
                            Text(stringResource(R.string.dislike_cancel))
                        }
                    },
                )
            }

            deleteConfirmSong?.let { song ->
                AppDialog(
                    onDismissRequest = { deleteConfirmSong = null },
                    title = { Text(stringResource(R.string.ms_delete_song_title)) },
                    text = {
                        Text(
                            stringResource(
                                R.string.ms_delete_song_body,
                                song.title,
                                song.displayName,
                            ),
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                deleteConfirmSong = null
                                lib.deleteSong(song) { sender ->
                                    deleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
                                }
                            },
                        ) {
                            Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { deleteConfirmSong = null }) {
                            Text(stringResource(R.string.cancel))
                        }
                    },
                )
            }

            if (bulkDeleteConfirm) {
                val count = selectionCount
                AppDialog(
                    onDismissRequest = { bulkDeleteConfirm = false },
                    title = { Text(stringResource(R.string.ms_bulk_delete_title, count)) },
                    text = {
                        Text(stringResource(R.string.ms_bulk_delete_body, count))
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                bulkDeleteConfirm = false
                                lib.bulkDeleteFiles { sender ->
                                    bulkDeleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
                                }
                            },
                        ) {
                            Text(
                                stringResource(R.string.ms_delete_files),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { bulkDeleteConfirm = false }) {
                            Text(stringResource(R.string.cancel))
                        }
                    },
                )
            }

            infoSong?.let { song ->
                SongInfoSheet(
                    song = song,
                    info = audioInfo,
                    loading = audioInfoLoading,
                    onDismiss = {
                        infoSong = null
                        playerVm.clearAudioInfo()
                    },
                )
            }

            addToPlaylistSong?.let { song ->
                AddToPlaylistSheet(
                    playlists = libraryPlaylists,
                    song = song,
                    onDismiss = { addToPlaylistSong = null },
                    onPick = { lib.addToPlaylist(it.id, song) },
                    onCreateNew = { name -> lib.createPlaylist(name, listOf(song)) },
                )
            }

            if (showBulkAddToPlaylist) {
                AddToPlaylistSheet(
                    playlists = libraryPlaylists,
                    song = null,
                    count = selectionCount,
                    onDismiss = { showBulkAddToPlaylist = false },
                    onPick = {
                        lib.bulkAddToPlaylist(it.id, it.name)
                        showBulkAddToPlaylist = false
                    },
                    onCreateNew = { name ->
                        lib.createPlaylist(name)
                        showBulkAddToPlaylist = false
                    },
                )
            }

            folderRemoveConfirmGroup?.let { group ->
                AppDialog(
                    onDismissRequest = { folderRemoveConfirmGroup = null },
                    title = { Text(stringResource(R.string.ms_remove_folder_title)) },
                    text = {
                        Text(
                            stringResource(
                                R.string.ms_remove_folder_body,
                                group.title,
                                group.count,
                            ),
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                folderRemoveConfirmGroup = null
                                lib.removeFolderScanResults(group)
                            },
                        ) {
                            Text(stringResource(R.string.ms_remove), color = MaterialTheme.colorScheme.error)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { folderRemoveConfirmGroup = null }) {
                            Text(stringResource(R.string.cancel))
                        }
                    },
                )
            }

            editSong?.let { song ->
                EditSongDialog(
                    song = song,
                    onDismiss = { editSong = null },
                    onSave = { t, a, al -> lib.updateSongInfo(song, t, a, al) },
                )
            }

            if (newPlaylistDialog) {
                NewPlaylistDialog(
                    onDismiss = { newPlaylistDialog = false },
                    onCreate = { lib.createPlaylist(it) },
                )
            }

            if (saveQueueAsPlaylist) {
                SaveQueueAsPlaylistDialog(
                    count = playerQueue.size,
                    onDismiss = { saveQueueAsPlaylist = false },
                    onSave = { name ->
                        lib.createPlaylistFromQueue(name, playerQueue.map { it.mediaId })
                        saveQueueAsPlaylist = false
                    },
                )
            }

            if (showScanScope) {
                ScanScopeSheet(
                    current = libraryScanScope,
                    folders = libraryFolders,
                    onFullScan = { showScanScope = false; requestFullScan() },
                    onPickFolder = { showScanScope = false; pickFolderAsScope() },
                    onUseFolders = { showScanScope = false; lib.setScanScope(ScanScope.FOLDERS) },
                    onRemoveFolder = { lib.removeFolder(it) },
                    onToggleExcluded = { uri, excluded -> lib.setFolderExcluded(uri, excluded) },
                    onDismiss = { showScanScope = false },
                )
            }

            if (showQueue) {
                QueueSheet(
                    queue = playerQueue,
                    origin = queueOrigin,
                    isPlaying = playerIsPlaying,
                    onClose = { showQueue = false },
                    onJump = { playerVm.jumpToQueue(it) },
                    onRemove = { playerVm.removeQueueItem(it) },
                    onMove = { from, to -> playerVm.moveQueueItem(from, to) },
                    onSaveAsPlaylist = {
                        showQueue = false
                        saveQueueAsPlaylist = true
                    },
                    onClear = { playerVm.clearQueue() },
                    onShuffleOrder = { playerVm.shuffleQueueOrder() },
                    recentPlayed = recentPlayed,
                    onReplayRecent = playerVm::replayRecent,
                    onPlayNextRecent = { showQueue = false; playerVm.playNext(it) },
                    carMode = carMode,
                )
            }
        }
        } // CompositionLocalProvider
    }
}

/**
 * 紧凑提示条：只按文案宽度占一小块，不再像默认 Material Snackbar 那样占满一整行。
 * 有操作按钮（如「撤销」）时按钮紧随文案右侧。
 */
@Composable
private fun CompactSnackbar(data: SnackbarData) {
    val hasAction = data.visuals.actionLabel != null
    val fxOff = LocalSmoothFlags.current.fxOff
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        tonalElevation = if (fxOff) 0.dp else 4.dp,
        shadowElevation = if (fxOff) 0.dp else 6.dp,
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .widthIn(max = 340.dp),
    ) {
        Row(
            modifier = Modifier.padding(
                start = 16.dp,
                end = if (hasAction) 6.dp else 16.dp,
                top = if (hasAction) 4.dp else 10.dp,
                bottom = if (hasAction) 4.dp else 10.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = data.visuals.message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f, fill = false),
            )
            data.visuals.actionLabel?.let { label ->
                TextButton(
                    onClick = { data.performAction() },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = label,
                        color = MaterialTheme.colorScheme.inversePrimary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
