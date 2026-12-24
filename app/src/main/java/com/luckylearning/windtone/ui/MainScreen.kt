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
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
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
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.ScanScope
import com.luckylearning.windtone.data.LibraryFormatFilter
import com.luckylearning.windtone.data.applyLibraryFormatFilter
import com.luckylearning.windtone.data.LibrarySearch
import com.luckylearning.windtone.data.buildLibraryStats
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.online.OnlineBoards
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.diag.HomeLoadTrace
import com.luckylearning.windtone.state.GroupInfo
import com.luckylearning.windtone.state.LibraryView
import com.luckylearning.windtone.state.PlaylistInfo
import com.luckylearning.windtone.state.VirtualPlaylist
import com.luckylearning.windtone.state.virtualPlaylistInfo
import com.luckylearning.windtone.ui.home.HomeScreen
import com.luckylearning.windtone.ui.theme.adaptiveDensity
import com.luckylearning.windtone.ui.theme.windGlow

/**
 * 播放页展开动画的时长。
 *
 * 摘除底层内容必须等 slideIn 跑完，否则动画期间会露出背景 —— 这里的取值只要
 * 不小于 `AnimatedVisibility` 的默认动画时长（300ms）即可，稍大一点更安全。
 */
private const val PLAYER_EXPAND_ANIM_MS = 320L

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

@Composable
fun MainScreen(
    lib: LibraryViewModel,
    playerVm: PlayerViewModel,
    updateVm: UpdateViewModel,
    settings: SettingsViewModel,
) {
    val library by lib.library.collectAsStateWithLifecycle()
    val player by playerVm.player.collectAsStateWithLifecycle()
    val update by updateVm.update.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { HomeLoadTrace.once("main:first-compose") }
    // 明暗模式（v1.2.5）：设置页里改档要立刻反映到选中态，所以读同一条流，
    // 而不是像其它只写 SharedPreferences 的偏好那样用一次性快照 + 本地 state 兜。
    val themeMode by playerVm.themeMode.collectAsStateWithLifecycle()
    // 诊断页的「数据与存储」快照：null 表示尚未刷新过，进诊断子页时才拉一次
    val maintenanceReport by settings.maintenanceReport.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    // UI v2 阶段三：底部安全留白 = 系统导航栏 insets 与「形态密度表里的 Dock 让位」取大值。
    // 车机把底部按钮栏当浮层、insets 报 0，光靠 navigationBarsPadding 会让左下角
    // 「设置」被按钮压住点不到（用户实测比亚迪宋 L DM-i）。
    // 旧实现用 `screenWidthDp >= 840` 单独判一次，手机横屏会白让 56dp、车机竖屏反而不让；
    // 现在统一读 LocalUiDensity.dockReserved（PHONE/TABLET = 0，CAR = 56dp）。
    val navigationBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomSafe = maxOf(navigationBottom, adaptiveDensity().dockReserved)

    // ---------------------------------------------------------------- 车载模式
    //
    // 开关一拨**立刻**生效：以前 `requestedOrientation` 只在 MainActivity.onCreate 里读一次，
    // 用户在设置里打开车载模式后界面毫无变化（除了几个要等 5 秒才出现的细节），
    // 看起来就像「这个开关没用」——这是本轮重设计的起点，见 docs/design/设计-车载模式.md。
    // 这里直接改 Activity 的方向；Activity 声明了 configChanges，不会重建、不会打断播放。
    val carMode = player.carMode
    val activity = remember(context) { context.findActivity() }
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
    var showDuplicates by remember { mutableStateOf(false) }
    // 曲库格式与容量（v1.1.17）：纯本地统计，进入时现算，不落库
    var showLibraryStats by remember { mutableStateOf(false) }
    // 侧边抽屉开合（v1.1.3：取代底部五视图导航）。只在曲库页出现，
    // 播放页 / 设置页这类全屏覆盖层在效果图里各有自己的返回按钮，没有汉堡入口。
    var drawerOpen by remember { mutableStateOf(false) }
    // 抽屉手势的共享状态：三个页面（曲库 / 在线 / 云盘）与抽屉本体读同一个实例，
    // 右滑时逐帧更新 progress，抽屉本体据此跟手位移。
    val drawerOpener = remember { DrawerOpener() }
    drawerOpener.onOpen = { drawerOpen = true }
    // 阿里云盘：从「我的」进入的一个入口，不再是独立模式。
    var showAliyun by remember { mutableStateOf(false) }
    // 分区栈是唯一的一级导航源（2026-12-08 去掉底部 tab）：抽屉 / 车机左导航 /
    // 发现页快捷入口 / 返回，全部只改这一份栈，不再有第二套 tab 状态。
    //
    // 「我的 → 本地音乐」也是这张栈里的一帧（[LxSection.LOCAL]），不再另开布尔：
    // 布尔与栈并存时，从本地音乐进专辑详情再返回会跳穿到别的分区 ——
    // 页面层级只有一个来源，返回才可能「从哪进回哪」。
    var lxStack by rememberSaveable(stateSaver = LxStackSaver) {
        mutableStateOf(LxBackStack.root())
    }
    val topSection = lxStack.lastOrNull()?.section ?: LxSection.HOME
    // 云盘页优先于首页 / 本地曲库：从设置 → 实验室打开时，即使当前停在首页也能立刻展示
    val showHome = !showAliyun && topSection == LxSection.HOME
    val showLocalLibrary = !showAliyun && topSection == LxSection.LOCAL
    val showOnline = !showHome && !showAliyun && !showLocalLibrary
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
    // 导航方向：改栈时按「压栈 / 退栈」算好，传给在线页驱动左右滑动。
    // 必须在写 lxStack 的同一次调用里更新，动画的 targetState 变化和方向才同帧。
    var navForward by remember { mutableStateOf(true) }

    /** 唯一的导航出口：所有改栈都走这里，方向由栈的进退自动推导，不再靠枚举序号猜。 */
    fun navigate(next: List<LxFrame>) {
        navForward = LxBackStack.forward(lxStack, next)
        lxStack = next
    }
    /**
     * 「我的」里的两个按曲库现算的智能列表（最近添加 / 最常播放）。
     *
     * 它们是「曲库内存状态的一个视图」，不是数据库里的歌单；以前只在本地「歌单」视图
     * 里露过面，2026-12-08 把列表全部收进「我的」之后搬到这里，本地音乐只剩曲库浏览。
     * 「从未播放」「很久没听」曾在这里，2026-12-09 用户反馈实际用不上，已删除。
     */
    val recallVirtuals = remember(library) {
        listOf(
            VirtualPlaylist.RECENTLY_ADDED,
            VirtualPlaylist.MOST_PLAYED,
        ).map { virtualPlaylistInfo(it, library) }
    }
    /** 智能列表 → 曲目：同样从曲库内存里取，不查库、不发请求 */
    val songsOfVirtual: (Long) -> List<Song> = remember(library) {
        { id ->
            when (id) {
                VirtualPlaylist.FAVORITES -> library.extraFavorites
                VirtualPlaylist.RECENT -> library.extraRecent
                VirtualPlaylist.RECENTLY_ADDED -> library.extraRecentlyAdded
                VirtualPlaylist.MOST_PLAYED -> library.extraMostPlayed
                VirtualPlaylist.DOWNLOADS -> library.extraDownloads
                else -> emptyList()
            }
        }
    }

    /**
     * 从外部（桌面小组件 / 深链）打开一份智能列表。
     *
     * 两步：先把栈切到「我的 + 智能列表」，再让在线页消费 `pendingVirtual`
     * 把具体是哪一份列表填进去 —— 栈里只有一个 [LxDetail.VIRTUAL]，
     * 具体 id 归页面所有，这样返回栈不需要为七份列表各开一个枚举值。
     */
    fun openVirtualFromOutside(id: Long) {
        pendingVirtual = id
        navigate(LxBackStack.open(lxStack, LxSection.MINE, LxDetail.VIRTUAL))
    }

    var crashLogText by remember { mutableStateOf<String?>(null) }
    var crashLogCount by remember { mutableIntStateOf(0) }

    // 「出现在其他应用上」授权状态。用户在系统设置里授权后返回本应用时
    // 会重新读取一次（见下方 ON_RESUME），设置页据此决定开关能否打开。
    var canDrawOverlay by remember { mutableStateOf(playerVm.canDrawOverlay()) }

    // 桌面悬浮窗的运行状态：服务起没起来、失败在哪一步（见 LyricOverlayService 的上报）
    val overlayHealth by playerVm.overlayHealth.collectAsStateWithLifecycle()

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
    LaunchedEffect(update.message) {
        update.message?.takeIf { it.isNotBlank() }?.let {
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
        library.libraryLoaded,
        library.playlistsLoaded,
        library.songs.size,
        library.scanning,
    ) {
        val action = shortcutAction ?: return@LaunchedEffect
        val ready = AppShortcut.canRun(
            action = action,
            songsLoaded = library.libraryLoaded,
            hasSongs = library.songs.isNotEmpty(),
            scanning = library.scanning,
            playlistsLoaded = library.playlistsLoaded,
        )
        if (!ready) return@LaunchedEffect
        AppShortcut.consumePending()
        if (library.songs.isEmpty()) snackbarHostState.showSnackbar(context.getString(R.string.ms_shortcut_empty_library))
        when (action) {
            AppShortcut.PLAY_ALL -> {
                val queue = applyLibraryFormatFilter(library.songs, library.formatFilter)
                playerVm.playQueue(queue, 0)
            }

            AppShortcut.SHUFFLE -> {
                val queue = applyLibraryFormatFilter(library.songs, library.formatFilter)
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
                navigate(LxBackStack.open(lxStack, LxSection.LOCAL))
            }
            AppShortcut.OPEN_PLAYLISTS -> {
                lib.closeGroup()
                navigate(LxBackStack.open(lxStack, LxSection.MINE))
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
    LaunchedEffect(externalRequest, library.libraryLoaded, library.songs.size) {
        val request = externalRequest ?: return@LaunchedEffect
        when (request) {
            is ExternalRequest.OpenUri -> {
                ExternalMedia.consumePending()
                // 曲库里已有同一首（同一个 uri）就用库里的那份 —— 它有封面缓存、
                // 歌词、收藏状态；找不到才退化成临时曲。
                val hit = library.songs.firstOrNull { it.uri.toString() == request.uri }
                    ?: withContext(Dispatchers.IO) {
                        ExternalMedia.transientSong(context, request.uri)
                    }
                if (hit != null) {
                    playerVm.playQueue(listOf(hit), 0)
                }
            }

            is ExternalRequest.SearchSong -> {
                // 曲库还没装载完就等（结论没出来之前搜索必然为空）
                if (!library.libraryLoaded) return@LaunchedEffect
                ExternalMedia.consumePending()
                // 全库搜索是几十毫秒级的过滤，别堵在 LaunchedEffect 的主线程上
                val hits = withContext(Dispatchers.Default) {
                    LibrarySearch.search(library.songs, request.query)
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
                navigate(LxBackStack.open(lxStack, LxSection.SHEETS, LxDetail.SHEET))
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
    BackHandler(enabled = !player.playerExpanded && showLocalLibrary) {
        LxBackStack.back(lxStack)?.let { navigate(it) }
    }
    BackHandler(enabled = !player.playerExpanded && showAliyun) { showAliyun = false }
    val tabAtRoot = (showHome || showOnline) && !LxBackStack.canPop(lxStack)
    BackHandler(enabled = tabAtRoot && !player.playerExpanded && !drawerOpen) {
        (context as? Activity)?.moveTaskToBack(true)
    }

    // 抽屉在覆盖层之下：先注册；设置 / 报告等盖在它上面时，后注册者优先把返回收走。
    // 2026-11-25：旧顺序把抽屉写在设置之后，导致「从抽屉进设置再按返回」先收抽屉、
    // 设置页还盖着 —— 看起来就是返回没反应。顺序按真实层级排。
    BackHandler(enabled = !player.playerExpanded && drawerOpen) { drawerOpen = false }

    BackHandler(enabled = !player.playerExpanded && library.selecting) { lib.exitSelection() }
    BackHandler(enabled = !player.playerExpanded && !library.selecting && library.selectedPlaylist != null) { lib.closePlaylist() }
    BackHandler(
        enabled = !player.playerExpanded && !library.selecting && library.selectedPlaylist == null &&
            library.selectedGroup != null,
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
    BackHandler(enabled = player.playerExpanded && !overlayAbovePlayer) { playerVm.closePlayer() }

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
        Box(
            Modifier
                .fillMaxSize()
                // 右滑开抽屉：在内容区**任意位置**向右滑即可。
                // 刻意不做成「从左边缘往右拖」：边缘带只有十几 dp，车机单手够不着；
                // 而且屏幕左缘是系统返回手势区，抢不过它。
                // 统一走 drawerSwipe：纵向滚动自然赢下手势竞争，且拖动中抽屉逐帧跟手。
                // 与在线 / 云盘页共用同一套跟手抽屉手势（含逐帧 progress）。
                // 覆盖层（播放页 / 设置页）或车机形态下不接管：车机触摸板误触率高，
                // 且车机版本来就没有抽屉入口（视图切换走顶部横向 Tab）。
                .drawerSwipe(
                    enabled = !carMode && !drawerOpen && !showSettings && !showDownloadManager && !player.playerExpanded,
                    opener = drawerOpener,
                )
        ) {
            // P2-4：主内容区的分支收敛到纯函数（MainNavigation.kt），便于单测与扩展。
            when (
                mainRouteOf(
                    scanScope = library.scanScope,
                    songsEmpty = library.songs.isEmpty(),
                    scanning = library.scanning,
                    hasSelectedGroup = library.selectedGroup != null,
                )
            ) {
                // 首次进入 / 移除全部目录后：等待用户指定扫描范围，不自动扫任何位置
                MainRoute.SCAN_SETUP ->
                    ScanSetupView(
                        scanning = library.scanning,
                        statusText = library.statusText,
                        onFullScan = requestFullScan,
                        onPickFolder = pickFolderAsScope,
                        modifier = Modifier.fillMaxSize(),
                        carMode = carMode,
                    )

                MainRoute.SCANNING -> ScanningState(library.statusText)

                // 歌单详情不在主内容区里：它是覆盖层（见文件下方），
                // 这样「我的」页与曲库页两个入口都能打开同一份实现。

                MainRoute.GROUP_DETAIL -> GroupDetail(
                    playerVm = playerVm,
                    library = library,
                    player = player,
                    onBack = lib::closeGroup,
                    onSongLongPress = { actionSong = it },
                    carMode = carMode,
                )

                // 一级列表：用 view 作为 key，每个视图各记一份滚动位置，互不干扰。
                // 详情页（PlaylistDetail / GroupDetail）刻意留在这层之外 —— 每次进
                // 详情都从顶部开始，符合「打开一个新的分组 / 歌单」的预期。
                MainRoute.LIBRARY -> listStateHolder.SaveableStateProvider(library.view.name) {
                    // 本地音乐只做曲库浏览：「歌单」这个视图已经移出（列表全部在「我的」）。
                    // 旧会话里若还停在 PLAYLIST，按歌曲列表渲染，并顺手把状态归位。
                    val browserView = if (library.view == LibraryView.PLAYLIST) LibraryView.SONGS else library.view
                    when (browserView) {
                        LibraryView.SONGS -> SongsList(
                            playerVm = playerVm,
                            library = library,
                            player = player,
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
                                pendingOnlineQuery = q
                                navigate(LxBackStack.open(lxStack, LxSection.SEARCH, LxDetail.RESULTS))
                            },
                        )

                        else -> GroupListView(
                            library = library,
                            onOpen = lib::openGroup,
                            canRemove = library.view == LibraryView.FOLDER,
                            onRemove = { folderRemoveConfirmGroup = it },
                            carMode = carMode,
                            granted = granted,
                            onImportFolder = importFolder,
                            onFullScan = requestFullScan,
                            onOpenScanScope = { showScanScope = true },
                            onClearQuery = { lib.setQuery("") },
                            onClearFormatFilter = { lib.setFormatFilter(LibraryFormatFilter.NONE) },
                            onSearchOnline = { q ->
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
            // UI v2 阶段四：一级导航的**动作集合只组装一次**，常驻栏（Row 内）与
            // 抽屉（Row 外的覆盖层）共用。定义在 Box 层，两端作用域都覆盖得到。
            // 旧实现两端各写一遍回调，云盘 / 扫描范围曾因「车机没抽屉」漏补入口。
            val navActions = AdaptiveNavActions(
                // 选曲库视图时退出云盘页（与抽屉 onSelectView 同一口径）
                // 选曲库视图 = 进「我的 → 本地音乐」，不再算切换音源模式。
                onSelectView = {
                    showAliyun = false
                    lib.setView(it)
                    navigate(LxBackStack.open(lxStack, LxSection.LOCAL))
                },
                onOpenSettings = { settingsEntryPage = SettingsPage.ROOT; drawerOpen = false; showSettings = true },
                onOpenOnline = { navigate(LxBackStack.select(lxStack, LxSection.SHEETS)) },
                onSelectLx = { section ->
                    // 分区切换统一走 navigate：抽屉 / 车机左导航与发现页快捷入口同一路径。
                    // 云盘页打开时切换分区也要退出云盘，否则点了菜单界面看起来没反应。
                    showAliyun = false
                    navigate(LxBackStack.select(lxStack, section))
                },
                onOpenScanScope = { showScanScope = true },
                onClose = { drawerOpen = false },
            )
            // v1.1.14：双栏（车载两栏 / 平板双栏）整体停用 —— 车机上底部固定按钮栏会
            // 压住左下角「设置」，且用户明确不要双栏；统一走单栏（抽屉导航 + 迷你播放条）。
            // v3（2026-10-20）：车机改「左常驻导航 + 右内容区」，播放条只铺内容区；
            // 手机无左导航，仍是单列（抽屉 + 迷你播放条）。
            Row(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
            ) {
                AdaptiveNavRail(
                    current = library.view,
                    aliyunActive = showAliyun,
                    actions = navActions,
                    onlineActive = showOnline,
                    lxSection = lxStack.lastOrNull()?.section ?: LxSection.SEARCH,
                )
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
                LaunchedEffect(player.playerExpanded) {
                    if (player.playerExpanded) {
                        // 再次进入播放页：当前曲歌词为空时补一次（在线曲首屏最容易落空）
                        playerVm.ensureLyrics()
                        underlyingHidden = false
                        delay(PLAYER_EXPAND_ANIM_MS)
                        underlyingHidden = true
                    } else {
                        underlyingHidden = false
                    }
                }
                // 收起时用 `!playerExpanded` 当场放行，不等上面 effect 回来再写一次状态：
                // 否则退出动画第一帧仍按「被盖住」跳过绘制，会在顶部露一帧底色。
                val underlyingVisible = !player.playerExpanded || !underlyingHidden

                Column(Modifier.weight(1f)) {
                if (showHome) {
                    // 首页 V2：手机与车机共用同一个 HomeScreen，所有数据与动作复用既有分域
                    // ViewModel 状态；在线发现由共享的 OnlineViewModel 加载一次真实数据。
                    HomeScreen(
                        library = library,
                        listState = homeListState,
                        onOpenDrawer = { drawerOpen = true },
                        onSearch = { navigate(LxBackStack.open(lxStack, LxSection.SEARCH)) },
                        onOpenLocal = {
                            lib.closePlaylist()
                            lib.closeGroup()
                            lib.setView(LibraryView.SONGS)
                            navigate(LxBackStack.open(lxStack, LxSection.LOCAL))
                        },
                        onOpenFavorites = { openVirtualFromOutside(VirtualPlaylist.FAVORITES) },
                        onOpenRecent = { openVirtualFromOutside(VirtualPlaylist.RECENT) },
                        onOpenMyLists = { navigate(LxBackStack.select(lxStack, LxSection.MINE)) },
                        onOpenRecentAdded = { openVirtualFromOutside(VirtualPlaylist.RECENTLY_ADDED) },
                        onOpenOnlineSheets = { navigate(LxBackStack.select(lxStack, LxSection.SHEETS)) },
                        onOpenOnlineBoards = { navigate(LxBackStack.select(lxStack, LxSection.BOARDS)) },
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
                        modifier = Modifier.weight(1f),
                    )
                } else if (showOnline) {
                    val lxPlace = lxStack.lastOrNull() ?: LxFrame(LxSection.SEARCH)
                    OnlinePage(
                        place = lxPlace,
                        canPop = LxBackStack.canPop(lxStack),
                        onBack = {
                            LxBackStack.back(lxStack)?.let { navigate(it) }
                        },
                        onOpenDetail = { detail ->
                            navigate(LxBackStack.openDetail(lxStack, detail))
                        },
                        onSelectSection = { section ->
                            navigate(LxBackStack.select(lxStack, section))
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
                        localPlaylists = library.playlists,
                        playlistsLoaded = library.playlistsLoaded,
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
                        currentKey = player.current?.stableKey,
                        isPlaying = player.isPlaying,
                        onOpenDrawer = { drawerOpen = true },
                        playerExpanded = player.playerExpanded,
                        // 详情打开时必须让位给 closePlaylist（见 onlineBackEnabled 注释）
                        backEnabled = onlineBackEnabled(
                            drawerOpen = drawerOpen,
                            settingsOpen = showSettings || showDownloadManager,
                            playerExpanded = player.playerExpanded,
                            playlistDetailOpen = library.selectedPlaylist != null,
                        ),
                        favoriteKeys = library.favoriteUris,
                        onOpenLocal = { navigate(LxBackStack.open(lxStack, LxSection.LOCAL)) },
                        onNewPlaylist = { newPlaylistDialog = true },
                        requestedVirtual = pendingVirtual,
                        onConsumeVirtual = { pendingVirtual = null },
                        requestedSheet = pendingSheet,
                        onConsumeRequestedSheet = { pendingSheet = null },
                        requestedBoard = pendingBoard,
                        onConsumeRequestedBoard = { pendingBoard = null },
                        requestedQuery = pendingOnlineQuery,
                        onConsumeQuery = { pendingOnlineQuery = null },
                        onOpenSettings = { showSettings = true },
                        onOpenDownloadManager = { showDownloadManager = true },
                        localSongs = library.songs,
                        onPlayLocal = { songs, index ->
                            playerVm.setQueueOrigin(context.getString(R.string.lib_title_local_music))
                            playerVm.playQueue(songs, index)
                        },
                        onFavoriteLocal = lib::toggleFavorite,
                        modifier = Modifier.weight(1f),
                    )
                } else if (showAliyun) {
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
                        backEnabled = !drawerOpen && !showSettings && !player.playerExpanded,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                // UI v2 阶段四：工具菜单一套动作，手机与车机共用同一个 LibraryToolsMenu。
                val tools = LibraryToolsActions(
                    onOpenScanScope = { showScanScope = true },
                    onRescan = { lib.scan() },
                    onFullScan = requestFullScan,
                    onImportFolder = importFolder,
                    onRequestPermission = { permissionLauncher.launch(arrayOf(audioPermission)) },
                    onRefreshLyrics = lib::refreshLyrics,
                    onDeepScan = { lib.deepScanSettingsIntent()?.let { context.startActivity(it) } },
                    onOpenReport = { showReport = true },
                )
                AdaptiveHeader(
                    library = library,
                    granted = granted,
                    tools = tools,
                    onOpenDrawer = { drawerOpen = true },
                    onQuery = lib::setQuery,
                    onSort = lib::setSort,
                    onToggleSortDirection = lib::toggleSortDirection,
                    onFormatFilter = lib::setFormatFilter,
                    onSubmitSearch = lib::submitSearch,
                    onClearSearchHistory = lib::clearSearchHistory,
                    // 点标题切视图：与抽屉 / 车机左导航进的是同一条路径（都是 lib.setView）
                    onSelectView = { lib.setView(it) },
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
                    if (library.selecting) {
                        SelectionBar(
                            count = library.selection.size,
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
                } // else（曲库页）：阿里云盘一级页时不渲染曲库头部与列表

                if (!library.selecting && underlyingVisible) {
                    // UI v2 阶段四：一套播放回调、一个统一入口；手机也拿到收藏键，
                    // 平板按密度表启用大尺寸呈现态。放进 Column 而不是浮在最上层，
                    // 这样列表不会被它遮住，Snackbar 也不会和它打架。
                    NowPlayingBar(
                        song = player.current,
                        isPlaying = player.isPlaying,
                        progressFlow = playerVm.progress,
                        isFavorite = player.current?.let { it.stableKey in library.favoriteUris } == true,
                        onToggleFavorite = { player.current?.let { lib.toggleFavorite(it) } },
                        onExpand = playerVm::openPlayer,
                        onToggle = playerVm::togglePlay,
                        onNext = playerVm::next,
                        onPrevious = playerVm::previous,
                        onSeek = playerVm::seekTo,
                    )
                }
                }
            }

            // 侧边抽屉：盖住曲库内容与迷你播放条（遮罩吃掉下层触摸）。
            // 挂在主内容之上、且放在播放页与设置页**之前** —— 那两个是全屏覆盖层，
            // 各有自己的返回按钮，抽屉不该压在其上（效果图里它们也没有汉堡入口）。
            // statusBarsPadding：效果图的抽屉在状态栏**之下**（.app 的坐标系起点），
            // 不是盖住状态栏。
            AdaptiveNavDrawer(
                open = drawerOpen,
                current = library.view,
                aliyunActive = showAliyun,
                actions = navActions,
                lxSection = lxStack.lastOrNull()?.section ?: LxSection.SEARCH,
                modifier = Modifier.statusBarsPadding(),
            )

            // ---------------------------------------------------------------- 歌单详情
            // **全屏覆盖层，而不是内容区里的一条路由**（v1.3.39）：
            // 曲库页与「我的」页两种入口都要能打开同一份详情，而「我的」页在
            // OnlinePage 里、不经过主内容区的 `listArea`。放在这里还带来两个好处：
            //  · 打开歌单不会把底层列表移出组合，返回时滚动位置还在；
            //  · 改名 / 删除 / 去重 / 拖动全部回到同一份实现（此前 `openPlaylist`
            //    没有任何调用方，`PlaylistDetail` 实际是死代码）。
            // 层级：在抽屉之上、播放页之下 —— 播放页展开时仍然盖住它。
            if (library.selectedPlaylist != null) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    // v1.3.39 把详情改成全屏覆盖层后漏了顶部留白：主内容区外层 Row 有
                    // statusBarsPadding，但这条覆盖层不在那条 Row 里，标题栏因此顶进
                    // 状态栏、与时间/信号重叠且点不到。这里补上与主内容区一致的留白。
                    modifier = Modifier.fillMaxSize().statusBarsPadding(),
                ) {
                    PlaylistDetail(
                        lib = lib,
                        playerVm = playerVm,
                        library = library,
                        player = player,
                        onBack = lib::closePlaylist,
                        carMode = carMode,
                    )
                }
            }

            // 播放页 / 设置页 / 报告 / 重复清理覆盖在最上层（v1.1.14 起没有双栏，播放页一律全屏覆盖）
            AnimatedVisibility(
                visible = player.playerExpanded,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
                modifier = Modifier.fillMaxSize(),
            ) {
                PlayerPane(
                    playerVm = playerVm,
                    player = player,
                    library = library,
                    lib = lib,
                    canDrawOverlay = canDrawOverlay,
                    onShowQueue = { playerVm.refreshQueue(); showQueue = true },
                    onShowAudioInfo = { player.current?.let { infoSong = it; playerVm.inspectAudio(it) } },
                    // 播放页「加入列表…」：与曲库长按菜单同一个弹层
                    onAddToPlaylist = { addToPlaylistSong = it },
                    // 信息页「所在列表」标签：收起播放页后跳到那份列表（收藏 / 本地歌单 / 在线订阅）
                    onOpenSongList = { target ->
                        playerVm.closePlayer()
                        when (target) {
                            SongListTarget.Favorites -> {
                                showAliyun = false
                                openVirtualFromOutside(VirtualPlaylist.FAVORITES)
                            }
                            is SongListTarget.LocalPlaylist -> {
                                val info = library.playlists.firstOrNull { it.id == target.id }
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
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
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
                // 下载线路同样只存在 SharedPreferences 里，用本地 state 兜住显示
                var downloadRouteOn by remember { mutableStateOf(updateVm.downloadRoute()) }
                SettingsScreen(
                    library = library,
                    player = player,
                    overlay = overlayStyle,
                    update = update,
                    themeMode = themeMode,
                    dynamicTheme = dynamicThemeOn,
                    materialYou = materialYouOn,
                    autoCheckUpdate = autoCheckUpdateOn,
                    crashLogCount = crashLogCount,
                    crashLogText = crashLogText,
                    initialPage = settingsEntryPage,
                    onClose = {
                        showSettings = false
                        crashLogText = null
                    },
                    // 音源管理唯一入口：关掉设置层，压入音源管理分区。
                    onOpenSources = {
                        showSettings = false
                        navigate(LxBackStack.select(lxStack, LxSection.SOURCES))
                    },
                    onOpenDownloads = {
                        showSettings = false
                        crashLogText = null
                        showDownloadManager = true
                    },
                    // 云盘唯一入口：设置 → 实验室功能；关掉设置层后展示云盘页
                    onOpenAliyun = {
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
                    overlayHealth = overlayHealth,
                    onLyricScale = playerVm::setLyricScale,
                    onLyricTapSeeks = playerVm::setLyricTapSeeks,
                    onAutoResume = playerVm::setAutoResume,
                    onAutoPlayOnBoot = playerVm::setAutoPlayOnBoot,
                    onQueueEndPause = playerVm::setQueueEndPause,
                    onMuteAutoPause = playerVm::setMuteAutoPause,
                    onDefaultPlayMode = playerVm::setDefaultPlayMode,
                    onSkipDisliked = playerVm::setSkipDisliked,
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
                    // 车载设置页（与手机同一套）顶栏的一步回播放：先收起设置再展开播放页，
                    // 否则播放页会被设置覆盖层压在下面（层级顺序在 Box 里是固定的）。
                    onOpenPlayer = {
                        showSettings = false
                        crashLogText = null
                        playerVm.openPlayer()
                    },
                )
            }

            AnimatedVisibility(
                visible = showReport,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
                modifier = Modifier.fillMaxSize(),
            ) {
                ListeningReportScreen(
                    state = library.report,
                    onClose = { showReport = false },
                    onSetDays = lib::setReportDays,
                    onSetFilter = lib::setReportFilter,
                    onPlayTop = { songs -> if (songs.isNotEmpty()) playerVm.playQueue(songs, 0) },
                    onOpenCalendar = {
                        showCalendar = true
                        val z = java.util.Calendar.getInstance()
                        lib.loadCalendar(z.get(java.util.Calendar.YEAR), z.get(java.util.Calendar.MONTH) + 1)
                    },
                )
            }


            AnimatedVisibility(
                visible = showCalendar,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
                modifier = Modifier.fillMaxSize(),
            ) {
                ListenCalendarScreen(
                    state = library.report?.calendar,
                    onClose = { showCalendar = false },
                    onLoadMonth = lib::loadCalendar,
                )
            }

            AnimatedVisibility(
                visible = showDuplicates,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
                modifier = Modifier.fillMaxSize(),
            ) {
                DuplicateCleanupScreen(
                    state = library,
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
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
                modifier = Modifier.fillMaxSize(),
            ) {
                LibraryStatsScreen(
                    stats = remember(library.songs) { buildLibraryStats(library.songs) },
                    onClose = { showLibraryStats = false },
                )
            }

            AnimatedVisibility(
                visible = showDownloadManager,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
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

            // Snackbar 移到顶部：底部已经被迷你条 + 导航栏占满
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 6.dp),
            )

            // ------------------------------------------------ 抽屉与对话框
            actionSong?.let { song ->
                SongActionsSheet(
                    song = song,
                    isFavorite = song.stableKey in library.favoriteUris,
                    carMode = carMode,
                    // 删除文件入口只在文件夹视图开放（歌曲视图的操作以播放管理为主，避免误删）
                    canDelete = library.view == LibraryView.FOLDER,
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
                val count = library.selection.size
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
                    info = player.audioInfo,
                    loading = player.audioInfoLoading,
                    onDismiss = {
                        infoSong = null
                        playerVm.clearAudioInfo()
                    },
                )
            }

            addToPlaylistSong?.let { song ->
                AddToPlaylistSheet(
                    playlists = library.playlists,
                    song = song,
                    onDismiss = { addToPlaylistSong = null },
                    onPick = { lib.addToPlaylist(it.id, song) },
                    onCreateNew = { name -> lib.createPlaylist(name, listOf(song)) },
                )
            }

            if (showBulkAddToPlaylist) {
                AddToPlaylistSheet(
                    playlists = library.playlists,
                    song = null,
                    count = library.selection.size,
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
                    count = player.queue.size,
                    onDismiss = { saveQueueAsPlaylist = false },
                    onSave = { name ->
                        lib.createPlaylistFromQueue(name, player.queue.map { it.mediaId })
                        saveQueueAsPlaylist = false
                    },
                )
            }

            if (showScanScope) {
                ScanScopeSheet(
                    current = library.scanScope,
                    folders = library.folders,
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
                    queue = player.queue,
                    origin = player.queueOrigin,
                    isPlaying = player.isPlaying,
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
                    recentPlayed = player.recentPlayed,
                    onReplayRecent = playerVm::replayRecent,
                    onPlayNextRecent = { showQueue = false; playerVm.playNext(it) },
                    carMode = carMode,
                )
            }
        }
        } // CompositionLocalProvider
    }
}
