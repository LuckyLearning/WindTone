package com.luckylearning.windtone.playback

import com.luckylearning.windtone.data.UserFacingCopy
import com.luckylearning.windtone.data.StorageHotplugBus
import com.luckylearning.windtone.data.StorageHotplugPolicy
import com.luckylearning.windtone.ui.AppStrings
import com.luckylearning.windtone.R
import android.app.Application
import android.content.ComponentCallbacks
import android.content.res.Configuration
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.luckylearning.windtone.data.AudioInspector
import com.luckylearning.windtone.data.BootStatus
import com.luckylearning.windtone.data.CrashLog
import com.luckylearning.windtone.data.LyricsLoader
import com.luckylearning.windtone.data.MessageBus
import com.luckylearning.windtone.data.OverlayPreset
import com.luckylearning.windtone.data.PlayerPane
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.data.QUALITY_IDS
import com.luckylearning.windtone.data.SettingsDefaults
import com.luckylearning.windtone.data.CurrentSongDislikeUseCase
import com.luckylearning.windtone.data.SettingsRepository
import com.luckylearning.windtone.data.SongIndex
import com.luckylearning.windtone.data.ThemeMode
import com.luckylearning.windtone.data.runCatchingCancellable
import com.luckylearning.windtone.data.db.PlayerStateEntity
import com.luckylearning.windtone.data.aliyun.AliyunTrackStore
import com.luckylearning.windtone.data.LyricsOverrideStore
import com.luckylearning.windtone.data.online.LyricsSearch
import com.luckylearning.windtone.data.online.OnlineKeys
import com.luckylearning.windtone.data.online.OnlineUrlMemo
import com.luckylearning.windtone.data.online.source.Quality
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.TrackFragment
import com.luckylearning.windtone.lyrics.Lyrics
import com.luckylearning.windtone.lyrics.LockScreenLyricPublisher
import com.luckylearning.windtone.overlay.LyricOverlayBridge
import com.luckylearning.windtone.overlay.LyricOverlayBus
import com.luckylearning.windtone.state.OverlayUiState
import com.luckylearning.windtone.state.PlayMode
import com.luckylearning.windtone.state.PlaybackProgress
import com.luckylearning.windtone.state.PlayerUiState
import com.luckylearning.windtone.state.QueueEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


/**
 * 播放域状态持有者（**不是** ViewModel）。
 *
 * 为什么独立于界面：播放这件事的生命周期比任何界面都长——
 * `MediaSessionService` 在后台一直放歌，界面退出重建、旋转、进车载主页都不该影响它。
 * 以前这些状态全塞在 `MusicViewModel` 里，于是「播放」和「曲库」两个毫不相干的域
 * 被绑在同一个 2600 行的类里，还被迫共用 `pushMessage`、`idByUri` 这类私有设施。
 *
 * 现在它住在 [com.luckylearning.windtone.AppContainer]（应用级单例）：
 *  - 对外只暴露 [player] / [progress] / [themeSeed] 三个流 + [PlayerActions] 上的动作；
 *  - 依赖只有偏好、数据库、歌词加载器、曲库索引、消息总线，**完全不认识界面**。
 *
 * 线程约定：所有公开动作都从主线程调用（Compose 事件回调），
 * 内部副作用统一投递到 [scope]（`Dispatchers.Main.immediate`），IO 再切 IO 线程。
 */
class PlaybackEngine(
    internal val app: Application,
    internal val prefs: Prefs,
    private val settings: SettingsRepository,
    internal val store: PlaybackStore,
    internal val lyricsLoader: LyricsLoader,
    internal val index: SongIndex,
    internal val messages: MessageBus,
    internal val dislikes: CurrentSongDislikeUseCase,
) : PlayerActions {

    private val btAutoCarMonitor = BtAutoCarMonitor(
        app = app,
        prefs = prefs,
        onEnterCar = { setCarMode(true) },
        onExitCar = { setCarMode(false) },
    )

    /** 音效按输出设备自动挂档：设备增删 → AudioFx.applyForDevice */
    private val deviceSchemeMonitor = DeviceSchemeMonitor(app, prefs)

    private val connection = PlaybackConnection(app)

    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // ------------------------------------------------------------------ 对外状态

    internal val _player = MutableStateFlow(
        PlayerUiState(
            lyricScale = prefs.lyricScale,
            lyricTapSeeks = prefs.lyricTapSeeks,
            carHideVinyl = prefs.carHideVinyl,
            lyricAutoHide = prefs.lyricAutoHide,
            playerPane = if (prefs.defaultLyricsPane) PlayerPane.LYRICS.index else prefs.playerPane,
            carMode = prefs.carMode,
            openPlayerOnLaunch = prefs.openPlayerOnLaunch,
            defaultLyricsPane = prefs.defaultLyricsPane,
            foregroundLogEnabled = prefs.foregroundLogEnabled,
            debugUnlocked = prefs.debugUnlocked,
            // 首页 V2：冷启动统一落 HOME；「打开应用默认进入播放页」开关打开时直接展开播放页
            playerExpanded = prefs.openPlayerOnLaunch,
            autoResume = prefs.autoResume,
            autoPlayOnBoot = prefs.autoPlayOnBoot,
            queueEndPause = prefs.queueEndPause,
            muteAutoPause = prefs.muteAutoPause,
            defaultPlayMode = prefs.defaultPlayMode,
            skipDisliked = prefs.skipDisliked,
        )
    )
    val player: StateFlow<PlayerUiState> = _player.asStateFlow()

    /**
     * 悬浮窗那一整块的状态（50 个开关 / 外观字段）。
     *
     * 与 [player] 分开是 v1.3.35 的结构性改动：这些值只是 Prefs 的 UI 镜像，
     * 合并成一条流时「改一个字号」会把播放页与主界面一起叫醒。见 [OverlayUiState] 的类注释。
     */
    internal val _overlay = MutableStateFlow(
        OverlayUiState(
            overlayHandles = prefs.overlayHandles,
            overlayHandleCollapse = prefs.overlayHandleCollapse,
            overlayHandlePlayPause = prefs.overlayHandlePlayPause,
            overlayHandlePlayer = prefs.overlayHandlePlayer,
            overlayHandleOrder = prefs.overlayHandleOrder,
            lyricOverlay = prefs.lyricOverlay,
            lyricOverlayLines = prefs.lyricOverlayLines,
            lyricOverlayFullHeight = prefs.lyricOverlayFullHeight,
            lyricOverlayFullWidthPercent = prefs.lyricOverlayFullWidthPercent,
            lyricOverlayFullOffsetPercent = prefs.lyricOverlayFullOffsetPercent,
            lyricOverlayShowTitle = prefs.lyricOverlayShowTitle,
            lyricOverlayTitleSp = prefs.lyricOverlayTitleSp,
            lyricOverlayTextSp = prefs.lyricOverlayTextSp,
            lyricOverlayPauseMode = prefs.lyricOverlayPauseMode,
            lyricOverlayHiddenApps = prefs.lyricOverlayHiddenApps,
            lyricOverlayHideWhenPano = prefs.lyricOverlayHideWhenPano,
            lyricOverlayAlign = prefs.lyricOverlayAlign,
            lyricOverlayWidthPercent = prefs.lyricOverlayWidthPercent,
            lyricOverlayTextColor = prefs.lyricOverlayTextColor,
            lyricOverlayBoxHeightPercent = prefs.lyricOverlayBoxHeightPercent,
            lyricOverlayFullHeightPercent = prefs.lyricOverlayFullHeightPercent,
            // -1 = 还没从旧像素坐标迁移过：界面先按默认值显示，服务挂窗后会写回真实值
            lyricOverlayXPercent = prefs.lyricOverlayXPercent
                .takeIf { it >= 0 } ?: SettingsDefaults.OVERLAY_X_PERCENT,
            lyricOverlayYPercent = prefs.lyricOverlayYPercent
                .takeIf { it >= 0 } ?: SettingsDefaults.OVERLAY_Y_PERCENT,
            lyricOverlayFullYPercent = prefs.lyricOverlayFullYPercent,
            lyricOverlayBgColor = prefs.lyricOverlayBgColor,
            lyricOverlayBgAlphaPercent = prefs.lyricOverlayBgAlphaPercent,
            lyricOverlayCornerRadiusDp = prefs.lyricOverlayCornerRadiusDp,
            lyricOverlayBorderWidthDp = prefs.lyricOverlayBorderWidthDp,
            lyricOverlayBorderColor = prefs.lyricOverlayBorderColor,
            lyricOverlayLineSpacingDp = prefs.lyricOverlayLineSpacingDp,
            lyricOverlayCurrentColor = prefs.lyricOverlayCurrentColor,
            lyricOverlayDimPercent = prefs.lyricOverlayDimPercent,
            lyricOverlayStrokeWidthDp = prefs.lyricOverlayStrokeWidthDp,
            lyricOverlayStrokeColor = prefs.lyricOverlayStrokeColor,
            lyricOverlayStrokeEnabled = prefs.lyricOverlayStrokeEnabled,
            lyricOverlayFadeMs = prefs.lyricOverlayFadeMs,
            lyricOverlayTitleMode = prefs.lyricOverlayTitleMode,
            lyricOverlayTitlePos = prefs.lyricOverlayTitlePos,
            lyricOverlayTitleAlign = prefs.lyricOverlayTitleAlign,
            lyricOverlayTitleColor = prefs.lyricOverlayTitleColor,
            lyricOverlayTitleStrokeEnabled = prefs.lyricOverlayTitleStrokeEnabled,
            lyricOverlayTitleStrokeWidthDp = prefs.lyricOverlayTitleStrokeWidthDp,
            lyricOverlayTitleStrokeColor = prefs.lyricOverlayTitleStrokeColor,
            lyricOverlayCurrentSp = prefs.lyricOverlayCurrentSp,
            lyricOverlayContextSp = prefs.lyricOverlayContextSp,
            lyricOverlayContextColor = prefs.lyricOverlayContextColor,
            wordByWord = prefs.wordByWord,
            wordSungColor = prefs.wordSungColor,
            wordUnsungAlpha = prefs.wordUnsungAlpha,
        )
    )
    val overlay: StateFlow<OverlayUiState> = _overlay.asStateFlow()

    /** 高频播放进度：独立于 [player]，避免每 200ms 触发整界面重组 */
    internal val _progress = MutableStateFlow(PlaybackProgress())
    val progress: StateFlow<PlaybackProgress> = _progress.asStateFlow()

    /** 主题取色（当前封面主色；dynamicTheme 关闭时为 null） */
    internal val _themeSeed = MutableStateFlow<Int?>(null)
    val themeSeed: StateFlow<Int?> = _themeSeed.asStateFlow()

    /**
     * 界面明暗模式（v1.2.5）。
     *
     * 为什么要一条流而不是像其它偏好那样「用时再读 prefs」：换肤发生在**最外层**
     * 的组合（`MainActivity` 的 `MusicPlayerTheme`），设置页里点一下必须立刻让整棵树
     * 重组。一次性读快照的话，用户点完只看到开关变了、界面没变，只能重启应用。
     */
    private val _themeMode = MutableStateFlow(prefs.themeMode)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    /**
     * 悬浮歌词 / 外观设置：整簇动作委托给它，引擎只提供 [OverlaySettings.Host] 的窄接口。
     * 见 `playback/OverlaySettings.kt`。
     */
    private val overlaySettings = OverlaySettings(
        app = app,
        settings = settings,
        messages = messages,
        scope = scope,
        state = _player,
        overlay = _overlay,
        themeSeed = _themeSeed,
        host = object : OverlaySettings.Host {
            override val hasController: Boolean get() = controller != null
            override val currentPositionMs: Long
                get() = controller?.currentPosition?.coerceAtLeast(0L) ?: 0L
            override val isPlaying: Boolean get() = controller?.isPlaying ?: false

            override fun publishOverlay(positionMs: Long, playing: Boolean) =
                OverlayTickHelper.publishLyric(positionMs, playing, _player.value, _overlay.value.wordByWord)

            override fun startTicker() = startPositionTicker()

            override fun setAppForegroundFlag(foreground: Boolean) {
                appForeground = foreground
            }
        },
    )

    /**
     * 播放队列的所有增删 / 跳转 / 乱序 / 模式操作。
     * 只认窄接口 [QueuePlayer]，状态同步 / 落库 / 提示通过 [QueueHostImpl] 交回引擎，
     * 自身不持有任何 Android / 引擎状态，可完全单测。见 `playback/QueueManager.kt`。
     */
    private val queueManager = QueueManager(
        scope = scope,
        connect = { ensureController()?.let { MediaControllerQueuePlayer(it) } },
        toMediaItem = { PlaybackConnection.toMediaItem(it) },
        host = QueueHostImpl(),
    )

    /**
     * 「不喜欢」状态查询与自动跳过的统一控制器。
     * 所有播放入口与外部媒体控制都经 MediaController 汇聚，因此只需在此处拦截。
     */
    internal val dislikeSkip: DislikeSkipController =
        DislikeSkipController(this, dislikes, messages)

    /** 当前歌曲的不喜欢状态（独立 StateFlow；与高频 progress 完全分离）。 */
    val dislikeState: StateFlow<CurrentDislikeState> get() = dislikeSkip.state

    /** [QueueManager.QueueHost] 的引擎实现：把状态同步 / 落库 / 提示交回引擎自身。 */
    private inner class QueueHostImpl : QueueManager.QueueHost {
        override fun knownQueue(): List<Song> = currentQueue
        override fun setCurrentQueue(queue: List<Song>) { currentQueue = queue }
        override fun notifyQueueSize(size: Int) = _player.update { it.copy(queueSize = size) }
        override fun notifyQueueEntries(entries: List<QueueEntry>) =
            _player.update { it.copy(queue = entries, queueSize = entries.size) }
        override fun updateProgress(positionMs: Long) = _progress.update { it.copy(positionMs = positionMs) }
        override fun beginQueueSwitch() {
            // 新队列起播：旧队列在途的滑窗补链 / 续取直链一律作废（代次递增 + 取消作业），
            // 否则它们可能在新队列显示后继续改播放器、seek/play，甚至因取址失败把新歌暂停。
            queueEpoch++
            onlineWindowJob?.cancel()
            onlineWindowJob = null
            aliyunWindowJob?.cancel()
            aliyunWindowJob = null
            nextTransitionIsSameItemReplace = false
        }
        override fun postMessage(text: String) = messages.post(text)
        override fun persistQueue() = saveQueue()
        override fun onPlaybackStarted(currentIndex: Int, durationMs: Long, queueSize: Int) {
            val c = controller
            LockScreenLyricPublisher.reset()
            aliyunUrlRetried = false
            _progress.value = PlaybackProgress(0L, durationMs, 0L)
            // 新队列起播：上一轮遗留的队尾守卫先恢复原循环模式，避免临时 OFF 污染新队列
            val pendingSavedRepeat = queueEndSavedRepeat
            queueEndSavedRepeat = null
            if (pendingSavedRepeat != null && c != null && c.repeatMode == Player.REPEAT_MODE_OFF) {
                runCatching { c.repeatMode = pendingSavedRepeat }
            }
            shuffleRemainingTransitions =
                QueueEndGuardPolicy.initialShuffleRemaining(c?.mediaItemCount ?: queueSize)
            _player.update {
                it.copy(
                    queueSize = queueSize,
                    // 显式写回：onShuffleModeEnabledChanged 只在真正变化时回调，
                    // 「本来就是随机又点一次随机」不会触发，图标会停在上一档。
                    repeatMode = pendingSavedRepeat ?: c?.repeatMode ?: Player.REPEAT_MODE_OFF,
                    shuffle = c?.shuffleModeEnabled ?: false,
                )
            }
            syncCurrentSong(force = true)
            dislikeSkip.invalidate(DislikeInvalidateReason.QUEUE_CHANGED)
            schedulePendingWindow()
            startPositionTicker()
            c?.let { armQueueEndIfNeeded(it) }
        }
        override fun currentLibrary(): List<Song> = librarySongs
        override fun startLibraryPlayback() = this@PlaybackEngine.playQueue(librarySongs, 0)
        override fun defaultPlayMode(): PlayMode = prefs.defaultPlayMode
    }

    /** 桌面悬浮窗运行状态（设置页展示；失败时由 init 里的收集器做回退） */
    val overlayHealth: StateFlow<LyricOverlayBus.Health> = LyricOverlayBridge.health

    // ------------------------------------------------------------------ 内部状态

    @Volatile
    internal var controller: MediaController? = null

    /** 正在播放的队列（`playQueue` / 恢复时设定） */
    internal var currentQueue: List<Song> = emptyList()

    /** 曲库当前列表：解析 mediaId → Song 时的兜底来源，由曲库域推过来 */
    internal var librarySongs: List<Song> = emptyList()

    internal var lyricsJob: Job? = null

    /** 断点续播后的歌词自愈协程（见 [scheduleLyricsHeal]） */
    internal var healLyricsJob: Job? = null
    internal var artworkJob: Job? = null
    internal var positionJob: Job? = null

    /**
     * 上一次 `onMediaItemTransition` 收到的 mediaId。
     *
     * 用来区分「真的换歌」与「同一首歌换包装」：封面回填 / 云盘直链补链 / 内嵌图回填
     * 都是 `replaceMediaItem` + `reason == PLAYLIST_CHANGED`，mediaId 不变。
     * 只有后者才允许跳过切歌逻辑（重载歌词 / 复位标记等）。
     */
    private var lastTransitionMediaId: String? = null

    /** 队列播完守卫：非 null 表示已把底层循环临时收成 OFF，值 = 用户原本的模式 */
    internal var queueEndSavedRepeat: Int? = null

    /** 随机模式下距离本轮队列最后一首还差几次切歌（见 [QueueEndGuardPolicy]） */
    internal var shuffleRemainingTransitions: Int = -1

    /**
     * 下一次 `onMediaItemTransition` 属于「同曲替换」。
     *
     * 由四处 `replaceMediaItem`（云盘补链 / 直链刷新 / 内嵌图回填 / 封面回填）在调用前置位，
     * 回调里消费一次。**不能只靠 `reason == PLAYLIST_CHANGED` 判断**：用户从列表重新点
     * 同一首歌时 `setMediaItems` 同样报 PLAYLIST_CHANGED 且 mediaId 相同，那种情况必须
     * 照旧走切歌逻辑（重新开始播放）—— 所以需要调用点显式声明「这是换包装不是换歌」。
     */
    internal var nextTransitionIsSameItemReplace = false

    /** `ensureController()` 的单飞锁：并发进入只允许建一个 controller（见该方法注释） */
    private val controllerLock = Mutex()

    /** 本次恢复是否**强制**起播（开机后台播放用；不受「打开应用继续上次播放」开关限制） */
    private var forceAutoplayOnRestore = false

    /** `play()` 之后等多久再确认「真的播起来了」—— 车机音频链路起振慢，800ms 常不够 */
    private val BOOT_PLAY_CONFIRM_MS = 1_200L
    internal var currentLyricsSong: String? = null

    /**
     * 最近一次解析出来的**原始**歌词（含双语副行，未经「双语歌词」过滤）。
     *
     * 存在的理由有两条：
     *  - 切换「双语歌词」模式时不必重新读文件，直接拿它重算一遍（读歌词要走
     *    文件系统 / SAF，慢且可能失败）；
     *  - 导出 LRC 必须用它 —— 用户选了「只显示中文」，导出时把译文丢掉并不是他想要的。
     */
    internal var rawLyrics: Lyrics = Lyrics.EMPTY

    /** 歌词加载序号：晚到的旧请求不许覆盖新歌的歌词（取消会把 CancellationException 吞掉） */
    internal var lyricsSeq = 0
    private var consecutiveErrors = 0

    /**
     * 这次切歌是「上一个文件播放失败」触发的（v1.1.45）。
     *
     * 之前 `onMediaItemTransition` 无条件把 [consecutiveErrors] 清零，而失败跳曲本身也会
     * 触发一次过渡 —— 于是计数永远回到 0，队列里每一首都被试一遍、循环往复，用户看到的是
     * 「一直自动切歌、完全播不了」。这个标记让「因失败而跳」不计入清零。
     */
    private var skippingAfterError = false

    internal var queueRestored = false

    /**
     * 队列代次：每次切到新队列（起播 / 清空）递增。
     *
     * 在线 / 云盘滑窗补链是耗时网络任务，跨代次的旧任务回来时绝不能碰当前控制器
     * （replaceMediaItem / seekTo / pause）—— 否则新歌刚显示就被旧队列回调打断或暂停。
     */
    internal var queueEpoch = 0

    /** 恢复动作正在进行中：防止两次调用并发各恢复一遍（曲库缓存与扫描完成各调一次） */
    private var queueRestoreRunning = false
    internal var appForeground = true

    /** 播放统计（次数 / 收听时长 / 去重）——已抽出，可独立单测 */
    internal val aliyunTracks = AliyunTrackStore(app)
    internal val stats = PlaybackStats(
        store,
        index,
        scope,
        object : OnlinePlayLedger {
            override fun recordPlay(mediaId: String, now: Long) = aliyunTracks.recordPlay(mediaId, now)
            override fun addListenTime(mediaId: String, ms: Long, now: Long) =
                aliyunTracks.addListenTime(mediaId, ms, now)
        },
        onRecorded = { onPlayRecorded?.invoke() },
    )
    private var aliyunUrlRetried = false
    internal var aliyunWindowJob: Job? = null

    /** 在线音源的滑窗补链作业，与云盘各自独立，互不取消（一次切歌可能两类都要补） */
    internal var onlineWindowJob: Job? = null

    /**
     * 在线补链连续失败次数（stableKey → 次数）。
     *
     * 占位地址加载失败会被 `onPlayerError` 当成「还没补链」而无限重排补链作业 ——
     * 没有这张表时，取址一直失败的表现是「点了播放，界面纹丝不动、也没有任何提示」，
     * 日志里则是同一条补链在空转（v1.2.61 用户实测：「搜索后无法播放没反应」）。
     */
    internal val onlineFillFailures = HashMap<String, Int>()

    /** 在线播放失败自动换源：本首已尝试过的媒体项（切歌时清空，避免对同一首反复换源） */
    internal val onlineFailoverTried = HashSet<String>()

    /** 换源进行中：防止同一次失败被并发触发多轮搜索 */
    internal var onlineFailoverRunning = false

    /** 「刚听过」保留条数 */
    internal val MAX_RECENT_PLAYED = 20

    /** 上一次「取不到播放地址」提示的时间，用于节流，避免补链重试时刷屏 */
    internal var lastOnlineHintAt = 0L

    /** 上一次尝试把悬浮窗服务拉回来的时间，用于 30 秒节流（见 [OverlayTickHelper.shouldReviveOverlay]） */
    internal var lastOverlayReviveAt = 0L

    /** 上一次规划后台预取的时间（ticker 每 200ms 走一次，靠它节流到 3 秒） */
    internal var lastPrefetchPlanAt = 0L

    /** 边播边存的上次开关状态：只在「开→关」时取消在途补齐，别每 200ms 都叫一次 cancel */
    internal var lastSaveEnabled = false

    /**
     * 上一首「可保存的远程歌」。
     *
     * 不能直接用 `_player.value.current`：在线曲在补链前是 `lx-pending://`，补链后媒体项
     * 已换成 https，但队列里的 Song 仍可能保留占位 URI。保存要以**媒体项真实 URI**为准，
     * 所以在每次 syncCurrentSong 时算好一份，切歌时拿它落盘。
     */
    internal var lastSavableSong: Song? = null

    /**
     * 上一次应用到悬浮窗的「是不是夜间那套」（v1.2.52）。
     *
     * 只用来判断「系统明暗这次变了没有」。不能每次配置变更都重读 + bump ——
     * 车机上转屏、语言、字体缩放都会触发 `onConfigurationChanged`，
     * 每次重读外观会让悬浮窗在无关变更时也闪一下。
     */
    private var lastOverlayStyleDark = false

    init {
        dislikeSkip.start()
        connection.onDisconnected = {
            controller = null
            stopPositionTicker()
            _player.update { it.copy(isPlaying = false) }
        }
        AudioFx.init(app)
        // 悬浮窗外观分白天 / 夜间两套（v1.2.52）：系统到点换深色，就要换另一套
        registerOverlayThemeWatcher()
        SceneMode.init(prefs)
        SceneMode.setHooks(
            SceneMode.Hooks(
                startSleepMs = { SleepTimer.start(it) },
                cancelSleep = { SleepTimer.cancel() },
                sleepRemainingMs = { SleepTimer.remainingMs.value },
            ),
        )
        // 杀进程再开：sceneId 已落盘则按档重套听感（不重拍 stash）
        SceneMode.restoreOnColdStart()
        // G7：按 Prefs 决定是否挂蓝牙音频设备监听（默认关，不耗电）
        btAutoCarMonitor.syncRegistration()
        // 音效按设备自动挂档：同上，默认关不注册（省电）
        deviceSchemeMonitor.syncRegistration()
        // 存储卸载：若正在播的曲落在已卸卷上，按 ErrorSkip 同口径跳下一首或停住。
        scope.launch {
            StorageHotplugBus.unmountEvents.collect { volumePath ->
                handleStorageUnmounted(volumePath)
            }
        }
        TrackVolume.init(app)
        StereoBalanceFx.init(app) // #9
        registerNetworkRetry()
        scope.launch {
            SleepTimer.remainingMs.collect { ms ->
                _player.update { it.copy(sleepRemainingMs = ms) }
                // 到点前的淡出：兜住「进度计时器没在跑」的情况（暂停态 / 刚切后台），
                // 正常播放中则由 200ms 的 ticker 负责把曲线走得更细。
                applySleepFade(ms)
            }
        }
        // 悬浮窗起不来时（挂窗被 ROM 拒绝 / 前台服务被系统拦）：
        // 回置开关与状态，别让设置页显示「已开启」而桌面什么都没有，
        // 并用一次性提示把原因说出来（详见 LyricOverlayService 的失败上报）。
        scope.launch {
            LyricOverlayBridge.health.collect { h ->
                if (h.status == LyricOverlayBus.Status.FAILED) {
                    if (prefs.lyricOverlay) setLyricOverlay(false)
                    messages.post(UserFacingCopy.ensureNext(
                        AppStrings.s(R.string.pe_overlay_start_failed, h.detail),
                        AppStrings.s(R.string.pe_overlay_start_failed_next),
                    ))
                }
            }
        }
        // 悬浮窗服务请求「退出调整态」（长时间无操作，见 LyricOverlayService.armEditingTimeout）。
        // 状态归播放域所有，所以由服务发请求、这里来收——顺手提示一句，
        // 否则用户会以为是自己点错了什么。
        // 悬浮窗上的播放 / 暂停键（v1.2.0）：服务只发意图，这里统一走 togglePlay，
        // 保证与界面按钮、耳机键的行为完全一致（含"队列空时什么都不做"）。
        scope.launch {
            LyricOverlayBridge.togglePlayRequests.collect {
                if (_player.value.current != null) togglePlay()
            }
        }
        scope.launch {
            LyricOverlayBridge.exitEditingRequests.collect {
                if (_overlay.value.overlayEditing) {
                    setOverlayEditing(false)
                    messages.post(AppStrings.s(R.string.pe_overlay_auto_locked))
                }
            }
        }
        // 桌面上左右拖动全屏歌词后，服务把新位置写进 Prefs —— 这里回读一次，
        // 否则设置页的「水平位置」滑块还停在拖动之前的值，看着像没保存。
        scope.launch {
            LyricOverlayBridge.positionSaves.collect {
                val s = _overlay.value
                val offset = prefs.lyricOverlayFullOffsetPercent
                val fullY = prefs.lyricOverlayFullYPercent
                // 单条形态的位置可能存在 -1（未迁移）；-1 时保留界面上的当前值
                val xPct = prefs.lyricOverlayXPercent.takeIf { it >= 0 } ?: s.lyricOverlayXPercent
                val yPct = prefs.lyricOverlayYPercent.takeIf { it >= 0 } ?: s.lyricOverlayYPercent
                if (s.lyricOverlayFullOffsetPercent != offset ||
                    s.lyricOverlayFullYPercent != fullY ||
                    s.lyricOverlayXPercent != xPct ||
                    s.lyricOverlayYPercent != yPct
                ) {
                    _overlay.update {
                        it.copy(
                            lyricOverlayFullOffsetPercent = offset,
                            lyricOverlayFullYPercent = fullY,
                            lyricOverlayXPercent = xPct,
                            lyricOverlayYPercent = yPct,
                        )
                    }
                }
            }
        }
    }

    // ================================================================ 曲库 → 播放

    /** 曲库刷新后推过来：用于解析 mediaId → Song（收藏标记、统计写入都靠它） */
    fun setLibrarySongs(songs: List<Song>) {
        librarySongs = songs
    }

    /** 起播队列里已入库的歌：曲库侧据此合并进内存列表，避免报告/最近播放对不上 */
    var onQueueSongs: ((List<Song>) -> Unit)? = null

    /** 播放次数或收听时长刚落库：曲库侧据此刷新最近播放与统计 */
    var onPlayRecorded: (() -> Unit)? = null

    /**
     * 结算尚未落库的收听时长（服务销毁 / 任务被划掉时调用）。
     *
     * ticker 每 30 秒才 flush 一次，听歌不足 30 秒就熄火/被回收会永久丢这段时长。
     * 落库本身由 [PlaybackStats.flushListen] 投递到 Main scope；进程被杀时无法保证
     * 写完，但正常 onDestroy（车机熄火、用户退出）能救回绝大多数场景。
     */
    fun flushPendingListen() {
        stats.flushListen()
    }

    /**
     * 立刻把队列、当前曲和进度落盘。
     *
     * 进度平时 15 秒才写一次；暂停、退后台、服务销毁、车机熄火前如果不再刷一次，
     * 重启后续播会回到十几秒前，甚至丢掉刚切过的队列。
     */
    fun persistPlaybackNow() {
        val c = controller ?: return
        val mediaIds = (0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaId }
        val stateSnapshot = playerStateSnapshot(c)
        val currentMediaId = stateSnapshot.currentMediaId
        scope.launch {
            withContext(Dispatchers.IO) {
                val idOf = idResolverFor(mediaIds + listOfNotNull(currentMediaId))
                val rows = mediaIds.mapIndexedNotNull { i, mid ->
                    idOf(mid)?.let { com.luckylearning.windtone.data.db.QueueSongEntity(position = i, songId = it) }
                }
                val state = stateSnapshot.toEntity(idOf)
                if (!(mediaIds.isNotEmpty() && rows.isEmpty() &&
                        mediaIds.none { TrackFragment.cacheKeyOfMediaId(it) })
                ) {
                    runCatchingCancellable { store.saveQueueAndState(rows, state) }
                } else {
                    runCatchingCancellable { store.saveState(state) }
                }
                runCatchingCancellable { QueueKeyStore(app).save(mediaIds) }
            }
        }
    }

    /**
     * 给 Media3 `onPlaybackResumption` 用：从数据库重建整队列、当前下标和进度。
     * 不在这里起播——是否播放由系统回调的 `isForPlayback` 决定。
     */
    internal suspend fun loadResumptionPlaylist(): ResumptionPlaylist? {
        val state = withContext(Dispatchers.IO) { store.loadPlayerState() }
        val queueIds = withContext(Dispatchers.IO) { store.loadQueueSongIds() }
        val songs = withContext(Dispatchers.IO) { store.loadSongsByIdsForRestore(queueIds) }
        PlaybackResumption.fromSongs(songs, state?.currentSongId, state?.positionMs ?: 0L, state)
            ?.let { return it }
        val keys = withContext(Dispatchers.IO) { QueueKeyStore(app).load() }
        if (keys.isEmpty()) return null
        val rebuilt = rebuildSongsFromKeys(keys)
        return PlaybackResumption.fromSongs(rebuilt, state?.currentSongId, state?.positionMs ?: 0L, state)
    }

    /** 起播前把已入库的歌记进曲库索引，否则播放次数和最近播放都写不进去。 */
    private fun rememberForStats(songs: List<Song>) {
        index.remember(songs)
        onQueueSongs?.invoke(songs)
    }

    /** 歌曲被彻底删除（曲库侧已清库并级联清理）：把它们从队列与曲库副本里摘掉 */
    fun onSongsRemoved(songs: Collection<Song>) {
        val keys = songs.map { it.stableKey }.toSet()
        if (keys.isEmpty()) return
        currentQueue = currentQueue.filterNot { it.stableKey in keys }
        librarySongs = librarySongs.filterNot { it.stableKey in keys }
    }

    /**
     * 从**已连接的**播放队列里摘掉这些歌（删除文件 / 移除目录时调用）。
     *
     * 刻意不调 [ensureController]：队列都没连上，自然也没东西可摘，
     * 没必要为了删几行去把播放服务拉起来。删的是当前曲目时 ExoPlayer 会自行接续下一首。
     */
    fun removeFromQueue(songs: Collection<Song>) {
        val c = controller ?: return
        val keys = songs.map { it.stableKey }.toSet()
        if (keys.isEmpty()) return
        var i = c.mediaItemCount - 1
        while (i >= 0) {
            if (c.getMediaItemAt(i).mediaId in keys) c.removeMediaItem(i)
            i--
        }
        saveQueue()
    }

    /** 歌曲标签被本地覆盖后，同步正在播放的那一首（标题变了播放页要跟着变） */
    fun renameCurrentSong(stableKey: String, title: String) {
        _player.update { p ->
            val cur = p.current
            if (cur != null && cur.stableKey == stableKey) p.copy(current = cur.copy(title = title)) else p
        }
    }

    // ================================================================ Player.Listener

    private val playerListener = object : Player.Listener {

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _player.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) startPositionTicker()
            else persistPlaybackNow()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val c = controller ?: return
            if (playbackState == Player.STATE_READY) {
                consecutiveErrors = 0
            }
            if (playbackState == Player.STATE_ENDED) {
                // 单曲队列播完不会切歌：也把这首交给边播边存补齐并落盘。
                savableSongOf(c)?.let { ended ->
                    runCatching {
                        OnlineSongSaver.enqueue(
                            app,
                            ended,
                            prefs.onlineSaveDirectoryUri,
                            completeCache = true,
                            lyrics = rawLyrics,
                        )
                    }
                }
                // 队列播完暂停：恢复被临时收掉的循环模式并明确停在暂停态
                finishQueueEndGuard(c)
            }
            _player.update { it.copy(durationMs = c.duration.coerceAtLeast(0L)) }
            _progress.update { it.copy(bufferedMs = c.bufferedPosition.coerceAtLeast(0L)) }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // H4：锁屏歌词只改 metadata 的 replaceMediaItem 也会触发本回调；
            // 若照常重载歌词，等于每换一行歌词就「切歌」一次。
            if (LockScreenLyricPublisher.isUpdating) return
            // 同曲替换（封面回填 / 云盘补链 / 内嵌图回填 / 锁屏歌词跨会话回声）走 PLAYLIST_CHANGED，
            // 且 mediaId 不变 —— 这是「换包装不换歌」，不该按切歌处理（重载歌词、记历史等）。
            val explicitSameItem = consumeSameItemReplace()
            val structuralSameItem =
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED &&
                    mediaItem != null &&
                    (mediaItem.mediaId == _player.value.current?.stableKey ||
                        mediaItem.mediaId == lastTransitionMediaId)
            val sameItem = explicitSameItem || structuralSameItem
            lastTransitionMediaId = mediaItem?.mediaId
            if (!sameItem) {
                onlineFailoverTried.clear()
                // 「刚听过」：把离开的这一首记进会话历史（同曲替换不算切歌，不记）
                _player.value.current?.let { leaving ->
                    pushRecentPlayed(leaving)
                    // 长音频逐曲断点：离开时记住听到哪（短歌由 store 内阈值跳过）
                    rememberLeavingTrackPosition(
                        leaving,
                        _progress.value.positionMs,
                        maxOf(_player.value.durationMs, leaving.durationMs),
                    )
                }
                LockScreenLyricPublisher.reset()
                // 边播边存：这首不再出声后才允许补齐剩余分片（补齐走独立低限速通道，
                // 不动队列；保存失败也不影响下一首）。同曲换封面等替换不算切歌。
                // releaseCache：落盘确认后释放这首在播放缓存里的分片，避免同一份音频
                // 在「缓存 + 下载目录」各留一份（缓存只有 128MB，白占会挤掉后面几首）。
                lastSavableSong?.let { previous ->
                    runCatching {
                        OnlineSongSaver.enqueue(
                            app,
                            previous,
                            prefs.onlineSaveDirectoryUri,
                            completeCache = true,
                            lyrics = rawLyrics,
                            releaseCache = true,
                        )
                    }
                }
            }

            val c = controller ?: return
            _player.update {
                it.copy(
                    durationMs = c.duration.coerceAtLeast(0L),
                    queueSize = c.mediaItemCount,
                )
            }
            _progress.update {
                it.copy(
                    positionMs = c.currentPosition.coerceAtLeast(0L),
                    durationMs = c.duration.coerceAtLeast(0L),
                )
            }
            // 因失败而跳曲时**不能**清零：否则「失败 → 跳下一首 → 清零 → 再失败」会无限循环
            if (skippingAfterError) {
                skippingAfterError = false
            } else if (!sameItem) {
                consecutiveErrors = 0
            }
            syncCurrentSong()
            // 自动切歌 / 上一曲下一曲 / 车机媒体键同样要让队列弹窗里的当前行高亮跟随
            if (!sameItem) queueManager.refreshQueue()
            if (!sameItem) {
                mediaItem?.mediaId?.takeIf { stats.shouldCountPlay(it) }?.let { stats.recordPlay(it) }
                aliyunUrlRetried = false
                // 长音频续播：新曲若记过进度且当前位置在起点附近，跳到上次位置
                val fresh = mediaItem?.mediaId?.let { id ->
                    currentQueue.firstOrNull { it.stableKey == id }
                        ?: librarySongs.firstOrNull { it.stableKey == id }
                }
                if (fresh != null) applySavedTrackResume(fresh, c.currentMediaItemIndex)
                schedulePendingWindow()
                // 队列播完暂停：切歌时推进/判定是否到达本轮队尾
                onQueueEndTransition(c, reason)
            }
            // 不喜欢自动跳过：统一在此拦截所有来源的切歌（同曲替换不算切歌）
            dislikeSkip.onTransition(c, sameItem)
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            // 队尾守卫自己把循环临时收成 OFF：界面继续显示用户原本选中的模式，也不落盘
            if (QueueEndGuardPolicy.isTransientRepeatOff(queueEndSavedRepeat != null, repeatMode)) return
            _player.update { it.copy(repeatMode = repeatMode) }
            savePlayerState()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            _player.update { it.copy(shuffle = shuffleModeEnabled) }
            val c = controller
            if (c != null) {
                // 随机开关变化：之前按旧顺序算出的队尾位置作废；若已挂守卫先恢复再按新顺序重算
                disarmQueueEndGuard(c)
                shuffleRemainingTransitions =
                    QueueEndGuardPolicy.initialShuffleRemaining(c.mediaItemCount)
                armQueueEndIfNeeded(c)
            }
            savePlayerState()
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            // 占位地址（还没取到直链）加载失败是预期内的：等窗口补链换上真直链。
            // 除了看界面状态里的歌，还要看**控制器当前项**——上一曲 / 跳转刚落到
            // 未填项时，界面状态可能还停在上一首歌上，漏判会把占位错误当成真失败，
            // 触发「失败跳下一首」，表现就是「上一曲回不去、反而往前跳」（v1.1.72 真机）。
            val pendingNow = PendingUrls.isPending(_player.value.current?.uri) ||
                PendingUrls.isPending(controller?.currentMediaItem?.localConfiguration?.uri)
            if (pendingNow) {
                // 同一条在线曲已经补链失败到上限：不再重排，直接落到下面的失败分支。
                // 否则 `schedulePendingWindow → 加载失败 → 再排` 会无限空转，
                // 用户看到的就是「点了播放完全没反应」（v1.2.61 实机反馈）。
                val pendingKey = controller?.currentMediaItem?.mediaId
                val fails = pendingKey?.let { onlineFillFailures[it] } ?: 0
                if (fails < MAX_ONLINE_FILL_ATTEMPTS) {
                    schedulePendingWindow()
                    return
                }
            }
            val code = generateSequence<Throwable>(error) { it.cause }
                .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>()
                .firstOrNull()
                ?.responseCode ?: 0
            // 直链过期重试的身份也以**控制器当前项**为准（稳定键就是 mediaId），
            // 不能用界面状态里可能滞后的歌去解析，否则会刷错歌的地址
            val currentMediaId = controller?.currentMediaItem?.mediaId
            val cloudId = currentMediaId
                ?.let { TrackFragment.parse(it.removePrefix("aliyun:")) }
            if ((code == 401 || code == 403) && !aliyunUrlRetried && cloudId != null) {
                aliyunUrlRetried = true
                scope.launch { refreshAliyunUrl(cloudId.first, cloudId.second) }
                return
            }
            // 在线直链过期（各家的有效期从几十分钟到几小时不等）：备忘录里那条已经废了，
            // 清掉再走一次补链，由 OnlineResolver 按音质链重新取。若换源仍失败，
            // fillOnlineWindow 会保持占位地址，下一轮 error 走正常的失败跳曲。
            if ((code == 401 || code == 403) && currentMediaId != null && OnlineKeys.isOnlineKey(currentMediaId)) {
                OnlineUrlMemo.forget(currentMediaId)
                schedulePendingWindow()
                return
            }
            // 在线曲真实链接播不了（CDN 404 / 源侧风控 / 无版权）：先换源再播一次，
            // 成功就原地继续当前这首，失败才走下面的计错 / 跳下一首。
            val failKey = currentMediaId?.takeIf { OnlineKeys.isOnlineKey(it) }
            if (failKey != null && !onlineFailoverRunning && onlineFailoverTried.add(failKey)) {
                onlineFailoverRunning = true
                scope.launch {
                    val ok = runCatchingCancellable { failoverOnlineTrack(failKey) }.getOrDefault(false)
                    onlineFailoverRunning = false
                    if (!ok) handlePlaybackFailure(error, expectedMediaId = failKey)
                }
                return
            }
            handlePlaybackFailure(error)
        }

        /** 播放失败的后续处理（计连续错误、跳下一首 / 暂停并提示） */
        private fun handlePlaybackFailure(
            error: androidx.media3.common.PlaybackException,
            expectedMediaId: String? = null,
        ) {
            // 换源搜索期间用户可能已经切走 / 换成功：旧失败不能再把新曲跳掉
            if (expectedMediaId != null && controller?.currentMediaItem?.mediaId != expectedMediaId) return
            Log.w(TAG, "播放错误: ${error.errorCodeName}", error)
            logPlaybackError(error)
            val name = _player.value.current?.displayName ?: ""
            _player.update { it.copy(isPlaying = false) }
            consecutiveErrors++
            val reason = describePlaybackError(error)
            val c = controller
            val count = c?.mediaItemCount ?: 0
            // 连续失败到上限就停：一路静默跳完整张队列，用户只会看到「一直在切歌、播不了」，
            // 反而看不到真正的原因（v1.1.45）
            if (ErrorSkipPolicy.shouldSkip(count, consecutiveErrors)) {
                skippingAfterError = true
                messages.post(
                    UserFacingCopy.ensureNext(
                        "播放失败：$name（$reason），已跳到下一首",
                        "若连续失败会暂停；云盘歌可到设置 → 在线服务重新授权",
                    ),
                )
                c?.seekToNextMediaItem()
                c?.play()
            } else {
                messages.post(
                    if (count > 1) ErrorSkipPolicy.stopMessage(consecutiveErrors, reason)
                    else "播放失败：$name（$reason）",
                )
            }
        }
    }

    /**
     * 可移动存储被卸：若当前曲在该卷上，主动跳下一首 / 停住（不等 Media3 报 FileNotFound）。
     * 无 path 的 MediaStore content:// 曲无法判定归属 → 交给随后的重扫软删 + 播放错误跳过。
     */
    private fun handleStorageUnmounted(volumePath: String) {
        if (volumePath.isBlank()) return
        val current = _player.value.current ?: return
        val onVol = StorageHotplugPolicy.songOnVolume(
            songPath = current.path,
            songUriString = current.uri.toString(),
            volumeRoot = volumePath,
        )
        val action = StorageHotplugPolicy.decideUnmountPlayback(
            currentOnGoneVolume = onVol,
            queueSize = currentQueue.size,
        )
        val name = current.displayName.ifBlank { current.title }
        when (action) {
            StorageHotplugPolicy.UnmountPlaybackAction.None -> Unit
            StorageHotplugPolicy.UnmountPlaybackAction.SkipNext -> {
                messages.post(
                    UserFacingCopy.ensureNext(
                        AppStrings.s(R.string.storage_unmount_skip, name),
                        AppStrings.s(R.string.storage_unmount_next_hint),
                    ),
                )
                val c = controller
                c?.seekToNextMediaItem()
                c?.play()
            }
            StorageHotplugPolicy.UnmountPlaybackAction.StopAndNotify -> {
                runCatching { controller?.pause() }
                _player.update { it.copy(isPlaying = false) }
                messages.post(
                    UserFacingCopy.ensureNext(
                        AppStrings.s(R.string.storage_unmount_stop, name),
                        AppStrings.s(R.string.storage_unmount_stop_hint),
                    ),
                )
            }
        }
    }

    /**
     * 把播放失败的**技术细节**写进崩溃日志（设置 → 关于与诊断 → 崩溃日志可见）。
     *
     * 为什么需要它：提示条只能给一句人话（「网络连接失败」/`ERROR_CODE_IO_UNSPECIFIED`），
     * 而排障真正需要的是「哪一层抛的、什么异常、打的哪个主机」。以前这些只进 logcat，
     * 用户在车机上根本取不到 —— v1.1.59 用户反馈「网盘歌单 3 首都 IO_UNSPECIFIED」时，
     * 手上除了这一个错误码什么都没有。
     *
     * 只记 host + path 前缀，**不记 query**：阿里直链的 query 是签名，等于临时凭据。
     */

    private fun logPlaybackError(error: androidx.media3.common.PlaybackException) {
        runCatching {
            val uri = controller?.currentMediaItem?.localConfiguration?.uri
                ?: _player.value.current?.uri
            val chain = generateSequence<Throwable>(error) { it.cause }
                .joinToString(" <- ") { "${it.javaClass.simpleName}: ${it.message}" }
            val target = uri?.let { u ->
                buildString {
                    append(u.scheme).append("://").append(u.host)
                    u.path?.take(80)?.let { append(it) }
                    if (!u.query.isNullOrBlank()) append(" ?(query 已隐藏)")
                }
            } ?: "未知"
            CrashLog.record(
                app,
                "playback-error",
                buildString {
                    appendLine("code=${error.errorCodeName}")
                    appendLine("target=$target")
                    appendLine("chain=$chain")
                },
            )
        }
    }

    /**
     * 把 [androidx.media3.common.PlaybackException] 翻成一句能截图反馈的话。
     *
     * 规则在 [PlaybackErrorMessages]：HTTP 状态码优先；并行分片 / 缓存 / 本地 IO
     * 不再一律写成「网络连接失败」（歌词旁路成功、音频失败时尤其容易误导）。
     */
    private fun describePlaybackError(error: androidx.media3.common.PlaybackException): String =
        PlaybackErrorMessages.describe(error)

    // ================================================================ 播放统计

    /** 丢弃尚未落库的累计收听时长（「清空统计」前必须调用，否则它会被写回去） */
    fun resetListenAccumulator() = stats.resetListenAccumulator()

    // ================================================================ 连接与恢复

    /**
     * 拿到（必要时建立）与播放服务的控制器。
     *
     * **必须单飞**：冷启动时至少有两条路径会同时进来 —— `restoreQueueIfNeeded()`
     * （恢复队列 / 断点续播）以及用户或界面触发的 `playQueue()`。
     * 原先的 `controller?.let { return it }` 与 `connection.connect()` 之间没有任何互斥，
     * 而 `connect()` 内部同样无并发保护，于是两次 `buildAsync()` 都会走完：
     * 后完成的那份覆盖 `controller` 字段，先完成的那份既没有 `releaseFuture` 也没
     * `removeListener` —— 多一个绑定的会话连接（把 `PlaybackService` 钉住不放），
     * 而且它的监听器仍在往 `_player` 写状态。
     */
    private fun consumeSameItemReplace(): Boolean {
        val v = nextTransitionIsSameItemReplace
        nextTransitionIsSameItemReplace = false
        return v
    }

    internal fun stopPositionTicker() {
        positionJob?.cancel()
        positionJob = null
    }

    private suspend fun ensureController(): MediaController? {
        controller?.takeIf { it.isConnected }?.let { return it }
        return controllerLock.withLock {
            // 进锁后再看一眼：并发的另一条路径可能已经建好了；若已断开则先拆除旧监听
            controller?.let { existing ->
                if (existing.isConnected) return@withLock existing
                runCatching { existing.removeListener(playerListener) }
                controller = null
            }
            runCatchingCancellable { connection.connect() }.onFailure { Log.e(TAG, "连接播放服务失败", it) }
                .getOrNull()
                ?.also {
                    controller = it
                    queueEndSavedRepeat = null
                    shuffleRemainingTransitions = -1
                    it.addListener(playerListener)
                    _player.update { s ->
                        s.copy(
                            isPlaying = it.isPlaying,
                            repeatMode = it.repeatMode,
                            shuffle = it.shuffleModeEnabled,
                            durationMs = it.duration.coerceAtLeast(0L),
                            queueSize = it.mediaItemCount,
                        )
                    }
                }
        }
    }

    /**
     * 断点续播：恢复**整个队列**（含顺序、当前曲目、进度与播放模式）。
     *
     * 是否顺手开始播由设置「打开应用继续上次播放」决定（v1.1.16，见 [resumeIfWanted]）；
     * 关掉时行为与老版本完全一致：摆好队列与进度，停在暂停态等用户点。
     *
     * 这个方法会被调用**多次**（曲库缓存装载后一次、扫描完成后再一次），语义是
     * 「尽力恢复，条件不具备就等下一次」—— 只有真的把队列摆上去了才置 [queueRestored]。
     * v1.1.16 之前它一进门就把标志置真，于是「曲库还没推给引擎」的那一次调用
     * 会让恢复永久失效：界面看起来只是「没恢复」，没有任何报错（详见 [restoreQueue]）。
     */
    override fun restoreQueueIfNeeded() {
        dislikeSkip.invalidate(DislikeInvalidateReason.QUEUE_CHANGED)
        if (queueRestored || queueRestoreRunning) return
        queueRestoreRunning = true
        scope.launch {
            try {
                restoreQueue()
            } finally {
                queueRestoreRunning = false
            }
        }
    }

    /**
     * 开机后台起播（v1.1.24）：不经界面，把上次队列摆上并**直接开播**。
     *
     * 与 [restoreQueueIfNeeded] 的差别只有两点：
     *  - 曲库通常还没被界面推过来（开机时界面根本没建），所以先从数据库读一次；
     *  - 起播不看「打开应用继续上次播放」（那条开关的语义是「点开 App 时」），
     *    开机自启本身就是用户明确要求「通电就播」。用 [forceAutoplayOnRestore] 表达。
     *
     * 兜底再播一次：部分车机在 `setMediaItems` 后立刻 `play()` 会被忽略
     * （音频设备还没初始化完），等 800ms 再确认一遍能救回这一类。
     */
    override fun startPlaybackInBackground() {
        scope.launch {
            // 开机这一路有**三个竞速**，任何一个没赢都会静默失败：
            //  ① `MediaController` 还没连上（服务刚起，绑定是异步的）；
            //  ② 曲库还没从数据库读出来（冷启动时 IO 最慢）；
            //  ③ 音频设备还没就绪，`play()` 被 HAL 吞掉（车机最常见）。
            // 一次不成就放弃的话，用户看到的就是「开关打开了，开机没反应」。
            // 所以按 0s / 4s / 10s 三次重试 —— 三次的总时长仍在 20 秒内，
            // 不会让「开机没播」变成「开机十几秒后才突然出声」这种更糟的体验。
            // 重试时机抽到 BootRetryPolicy，便于单测覆盖与失败兜底判定。
            var lastReason = ""
            for ((attempt, waitMs) in BootRetryPolicy.DELAYS.withIndex()) {
                if (waitMs > 0) delay(waitMs)
                val result = runCatchingCancellable { attemptBootPlayback() }
                    .getOrElse {
                        BootAttempt(it.javaClass.simpleName + ": " + (it.message ?: ""))
                    }
                if (result.failure == null) {
                    val note = listOf(
                        result.note,
                        if (attempt > 0) "第 ${attempt + 1} 次尝试成功" else "",
                    ).filter { it.isNotBlank() }.joinToString("；")
                    BootStatus.markResult(app, true, note)
                    PlaybackService.onBootPlaybackFinished(true)
                    return@launch
                }
                lastReason = result.failure
                Log.i(TAG, "开机后台播放：第 ${attempt + 1} 次未成功（${result.failure}）")
            }
            BootStatus.markResult(app, false, lastReason)
            PlaybackService.onBootPlaybackFinished(false)
        }
    }

    /**
     * 一次完整的开机起播尝试。返回 `null` 表示成功，否则返回**人话原因**。
     *
     * 之所以把原因当返回值而不是抛异常：这些原因最终要出现在设置页的诊断卡上
     * （用户没法接 adb，只能靠界面告诉他断在哪一环），异常类型对他的价值是零。
     */
    private suspend fun attemptBootPlayback(): BootAttempt {
        val songs = withContext(Dispatchers.IO) {
            runCatchingCancellable { store.loadVisibleSongs() }.getOrNull()
        } ?: return BootAttempt("读曲库失败（数据库还没就绪）")
        if (librarySongs.isEmpty()) setLibrarySongs(songs)

        forceAutoplayOnRestore = true
        try {
            restoreQueue()
        } finally {
            forceAutoplayOnRestore = false
        }

        val c = controller ?: return BootAttempt("播放服务还没连上")
        // 本地曲库为空时仍可能恢复了只含在线曲的持久化队列；两者都为空才算无法起播。
        if (c.mediaItemCount == 0 && songs.isEmpty()) {
            return BootAttempt("曲库是空的（可能还没扫描完，或歌曲都在未挂载的存储上）")
        }
        // 从没播过任何东西的机器（刚装好就打开「开机后台播放」）：没有队列也没有
        // 「上次那一首」，恢复无从谈起。但用户要的是「通电就有歌」——此时退化成
        // 「从曲库第一首开始」比什么都不做合理；否则新装机的第一次开机永远是
        // 「未起播」，而用户根本不知道该先手动播一次。
        var note = ""
        if (c.mediaItemCount == 0) {
            currentQueue = songs
            c.setMediaItems(songs.map { PlaybackConnection.toMediaItem(it) }, 0, 0L)
            c.prepare()
            syncCurrentSong(force = true)
            note = "从曲库第一首开始（之前没有播放记录）"
        }

        if (!c.isPlaying) c.play()
        delay(BOOT_PLAY_CONFIRM_MS)

        val c2 = controller ?: return BootAttempt("播放会话中途断开")
        // IDLE 在 Media3 里表示「没有可播的内容 / 解码器没建起来」，
        // 与「正在缓冲」是两回事 —— 文件所在 U 盘还没挂载完就是这一档。
        if (c2.playbackState == Player.STATE_IDLE) {
            return BootAttempt("播放器没接受这首歌（存储可能还没挂载完）")
        }
        if (!c2.playWhenReady) return BootAttempt("起播被系统拒绝（音频焦点被别的应用占着？）")
        return BootAttempt(failure = null, note = note)
    }

    /** 一次开机起播的结果：[failure] 为 `null` 表示成功，[note] 是成功时的补充说明 */
    private data class BootAttempt(val failure: String?, val note: String = "")

    /** [restoreQueueIfNeeded] 的实际工作体；成功恢复后置 [queueRestored]。 */
    private suspend fun restoreQueue() {
        val c = ensureController() ?: return
        // 播放服务本来就活着（只是界面进程被系统回收，或用户从后台切回来）：
        // 队列与位置都是真的，不用重建，只按开关决定要不要把暂停态接着播下去。
        // ⚠️ 这条分支在老版本是直接 return —— 于是「开关打开但没续播」最容易
        // 出现在这里：服务活着，看起来什么都不缺，可它正暂停着。
        if (c.mediaItemCount > 0) {
            queueRestored = true
            Log.i(TAG, "断点续播：服务里已有 ${c.mediaItemCount} 首，不重建")
            // 状态不齐就补齐：引擎单例活着时 current/歌词都在，这里什么都不做；
            // 万一 current 缺失（状态被清过 / 未来重构换了归属），补一次同步。
            if (_player.value.current == null) syncCurrentSong(force = true)
            _player.value.current?.let { scheduleLyricsHeal(it.stableKey) }
            // 上一次已经播到队尾（STATE_ENDED）：要续播就先回到当前曲开头，
            // 否则 play() 停在末尾态，表现与「没继续播」一样。
            val willPlay = forceAutoplayOnRestore ||
                shouldAutoResume(prefs.autoResume, c.mediaItemCount, c.isPlaying)
            if (willPlay && c.playbackState == Player.STATE_ENDED) {
                runCatching { c.seekTo(0) }
            }
            resumeIfWanted(c)
            return
        }
        val state = withContext(Dispatchers.IO) { store.loadPlayerState() }
        val queueIds = withContext(Dispatchers.IO) { store.loadQueueSongIds() }
        val orderedKeys = withContext(Dispatchers.IO) { QueueKeyStore(app).load() }
        if (orderedKeys.any { TrackFragment.cacheKeyOfMediaId(it) }) {
            if (restoreOrderedQueue(c, orderedKeys, state)) return
        }
        // 本地内存曲库只装本地歌，但持久化队列可能混有 ONLINE 曲：只把内存里没有的
        // 主键回表补齐，避免曲库快照只有本地行时把在线队列/当前曲误判成已失效。
        val memoryById = librarySongs.associateBy { it.dbId }
        val missingQueueIds = queueIds.filterNot { it in memoryById }
        val queuedSongs = if (missingQueueIds.isEmpty()) emptyList() else withContext(Dispatchers.IO) {
            store.loadSongsByIdsForRestore(missingQueueIds)
        }
        val currentId = state?.currentSongId
        val currentSong = if (currentId != null && currentId !in memoryById &&
            queuedSongs.none { it.dbId == currentId }
        ) {
            withContext(Dispatchers.IO) { store.loadSongsByIdsForRestore(listOf(currentId)) }
        } else {
            emptyList()
        }
        val restorePool = (librarySongs + queuedSongs + currentSong).distinctBy { it.dbId }
        // 曲库还没推过来（冷启动时曲库域的装载与这里是一条竞速链）。
        // **不置 queueRestored**：下一次调用（扫描完成后）还要再来一遍。
        if (restorePool.isEmpty()) {
            if (restoreAliyunQueue(c)) return
            Log.i(TAG, "断点续播：曲库尚未就绪，等下一次调用")
            return
        }

        // 决策交给纯函数（见 RestorePlan.kt），这里只负责把计划落到播放器上。
        when (val plan = planRestore(restorePool, queueIds, state)) {
            RestorePlan.WaitForLibrary -> Log.i(TAG, "断点续播：曲库尚未就绪，等下一次调用")
            RestorePlan.NothingToRestore -> {
                if (!restoreAliyunQueue(c)) Log.i(TAG, "断点续播：没有可恢复的播放态")
            }
            RestorePlan.StaleState -> {
                if (queueIds.isEmpty() && restoreAliyunQueue(c)) return@restoreQueue
                queueRestored = true
                Log.i(TAG, "断点续播：上次的歌曲已不在曲库（id=${state?.currentSongId}）")
            }
            is RestorePlan.Restore -> {
                val song = plan.songs[plan.index]
                currentQueue = plan.songs
                // 开机时内存 SongIndex 是空的，恢复出来的在线曲必须先记进索引，
                // 否则后续切模式 / 切歌落盘会因 idOf 落空把队列与当前曲抹掉。
                index.remember(plan.songs)
                c.setMediaItems(
                    plan.songs.map { PlaybackConnection.toMediaItem(it) },
                    plan.index,
                    plan.positionMs,
                )
                applyPersistedPlayMode(c, plan.state)
                c.prepare()
                _progress.value = PlaybackProgress(plan.positionMs, song.durationMs, 0L)
                syncCurrentSong(force = true)
                scheduleLyricsHeal(song.stableKey)
                schedulePendingWindow()
                queueRestored = true
                val how = if (plan.fromQueue) "恢复队列" else "单曲恢复（整库当队列）"
                Log.i(
                    TAG,
                    "断点续播：$how ${plan.songs.size} 首，第 ${plan.index + 1} 首，位置 ${plan.positionMs}ms",
                )
                resumeIfWanted(c)
            }
        }
    }

    /**
     * 恢复完队列后按设置决定要不要自动起播（v1.1.16）。
     *
     * 判定本身在 [shouldAutoResume]（纯函数、可单测）；这里只负责把「决定要播」落成 `play()`。
     */
    internal fun resumeIfWanted(c: MediaController) {
        if (!forceAutoplayOnRestore &&
            !shouldAutoResume(prefs.autoResume, c.mediaItemCount, c.isPlaying)
        ) return
        c.play()
    }

    /** 恢复上次的随机 / 循环模式（界面状态由 Player.Listener 回调自动跟随） */
    internal fun applyPersistedPlayMode(c: MediaController, state: PlayerStateEntity?) {
        if (state == null) return
        c.repeatMode = state.repeatMode
        c.shuffleModeEnabled = state.shuffle
    }

    // ================================================================ 播放动作

    override fun setQueueOrigin(origin: String) {
        _player.update { it.copy(queueOrigin = origin.trim()) }
    }

    override fun playQueue(queue: List<Song>, startIndex: Int) {
        dislikeSkip.invalidate(DislikeInvalidateReason.QUEUE_CHANGED)
        disarmQueueEndGuard()
        rememberForStats(queue)
        queueManager.playQueue(queue, startIndex)
    }
    override fun playShuffled(songs: List<Song>) {
        dislikeSkip.invalidate(DislikeInvalidateReason.QUEUE_CHANGED)
        disarmQueueEndGuard()
        rememberForStats(songs)
        queueManager.playShuffled(songs)
    }
    override fun togglePlay() = queueManager.togglePlay()

    override fun play() = queueManager.play()

    override fun pause() {
        // 语音 / 车机下发暂停与手动暂停同口径：取消焦点等待与静音自动续播，避免之后被自动拉起
        AudioFocusController.cancelPendingResume("语音暂停")
        queueManager.pause()
    }
    override fun next() {
        // 用户最新显式切歌优先于在途自动跳过任务
        dislikeSkip.invalidate(DislikeInvalidateReason.USER_ACTION)
        disarmQueueEndGuard()
        queueManager.next()
    }
    override fun previous() {
        dislikeSkip.invalidate(DislikeInvalidateReason.USER_ACTION)
        disarmQueueEndGuard()
        queueManager.previous()
    }
    override fun seekTo(ms: Long) = queueManager.seekTo(ms)
    override fun seekBy(deltaMs: Long) = queueManager.seekBy(deltaMs)
    override fun cyclePlayMode() {
        // 队尾守卫期间底层 repeatMode 被临时收成 OFF：以保存的原模式为起点轮换
        dislikeSkip.invalidate(DislikeInvalidateReason.USER_ACTION)
        val saved = queueEndSavedRepeat
        if (saved != null) {
            queueEndSavedRepeat = null
            queueManager.cyclePlayMode(repeatModeOverride = saved)
        } else {
            queueManager.cyclePlayMode()
        }
    }
    override fun playNext(song: Song) {
        dislikeSkip.invalidate(DislikeInvalidateReason.QUEUE_CHANGED)
        rememberForStats(listOf(song))
        queueManager.playNext(song)
    }
    override fun playNextAll(songs: List<Song>) {
        if (songs.isEmpty()) return
        dislikeSkip.invalidate(DislikeInvalidateReason.QUEUE_CHANGED)
        rememberForStats(songs)
        queueManager.playNextAll(songs)
    }
    override fun enqueue(songs: List<Song>) {
        dislikeSkip.invalidate(DislikeInvalidateReason.QUEUE_CHANGED)
        rememberForStats(songs)
        queueManager.enqueue(songs)
    }
    override fun refreshQueue() = queueManager.refreshQueue()
    override fun jumpToQueue(index: Int) {
        dislikeSkip.invalidate(DislikeInvalidateReason.USER_ACTION)
        disarmQueueEndGuard()
        queueManager.jumpToQueue(index)
    }
    override fun removeQueueItem(index: Int) {
        dislikeSkip.invalidate(DislikeInvalidateReason.QUEUE_CHANGED)
        queueManager.removeQueueItem(index)
    }
    override fun moveQueueItem(from: Int, to: Int) {
        dislikeSkip.invalidate(DislikeInvalidateReason.QUEUE_CHANGED)
        queueManager.moveQueueItem(from, to)
    }
    override fun clearQueue() {
        dislikeSkip.invalidate(DislikeInvalidateReason.QUEUE_CHANGED)
        disarmQueueEndGuard()
        queueManager.clearQueue()
    }
    override fun shuffleQueueOrder() {
        dislikeSkip.invalidate(DislikeInvalidateReason.QUEUE_CHANGED)
        queueManager.shuffleQueueOrder()
    }

    // ---------------------------------------------------------------- 多播放队列快照

    /**
     * 保存当前队列：顺序取界面同源的 [PlayerUiState.queue]（mediaId 就是 stableKey），
     * 主键经 [SongIndex] 换出来；「当前曲 + 进度」一起存，切回去能接着听。
     */
    override fun saveQueueSnapshot(name: String) {
        val state = _player.value
        val entries = state.queue
        if (entries.isEmpty()) return
        val ids = entries.mapNotNull { index.idOf(it.mediaId) }
        if (ids.isEmpty()) return
        val currentIndex = entries.firstOrNull { it.isCurrent }?.index ?: 0
        val snapshot = QueueSnapshots.Snapshot(
            name = name.trim(),
            songIds = ids,
            index = currentIndex.coerceIn(0, ids.size - 1),
            positionMs = _progress.value.positionMs.coerceAtLeast(0L),
            savedAt = System.currentTimeMillis(),
        )
        val next = QueueSnapshots.upsert(QueueSnapshots.decode(prefs.queueSnapshots), snapshot)
        prefs.queueSnapshots = QueueSnapshots.encode(next)
    }

    /**
     * 恢复快照：按主键回表（[PlaybackStore.loadSongsByIds] 已过滤已删/丢失的歌），
     * 再走与平常完全相同的 [playQueue] 路径 —— 队列、随机/循环模式、通知、持久化
     * 都跟手动播一张歌单一致，不新增第二条起播通道。
     */
    override fun restoreQueueSnapshot(name: String) {
        dislikeSkip.invalidate(DislikeInvalidateReason.QUEUE_CHANGED)
        val snapshot = QueueSnapshots.decode(prefs.queueSnapshots).firstOrNull { it.name == name } ?: return
        scope.launch {
            val songs = withContext(Dispatchers.IO) { store.loadSongsByIds(snapshot.songIds) }
            if (songs.isEmpty()) return@launch
            // 旧下标是保存时的位置。回表会丢掉已删的歌，直接拿旧下标会从后一首开始，
            // 进度也必须跟 setMediaItems 一起交给播放器：紧跟着 seek 时时长还是 TIME_UNSET，
            // 会被夹成 0。
            val start = QueueSnapshots.startIndex(
                snapshot.songIds,
                snapshot.index,
                songs.map { it.dbId },
            )
            disarmQueueEndGuard()
            queueManager.playQueue(songs, start, snapshot.positionMs)
        }
    }

    override fun deleteQueueSnapshot(name: String) {
        val next = QueueSnapshots.remove(QueueSnapshots.decode(prefs.queueSnapshots), name)
        prefs.queueSnapshots = QueueSnapshots.encode(next)
    }

    // ---------------------------------------------------------------- 定时 / 音效

    override fun sleepAfter(minutes: Int) = SleepTimer.start(minutes * 60_000L)

    override fun sleepEndOfSong() {
        // 直接问控制器要真实的进度与总长，避免依赖已从 PlayerUiState 移除的字段
        val c = controller
        val position = c?.currentPosition ?: _progress.value.positionMs
        val duration = c?.duration?.takeIf { it > 0 } ?: _progress.value.durationMs
        SleepTimer.startEndOfSong(position, duration)
    }

    /**
     * 「播完当前专辑」：把当前曲的剩余时长 + 队列里**后续同专辑**曲目的时长加起来。
     *
     * 为什么按 playlist 顺序「走到不同专辑为止」而不是全队列扫描：专辑内的曲目在队列里
     * 天然连排（用户从专辑详情页点「播放全部」时就是连续的），一旦遇到不同专辑说明这张
     * 专辑已经放完了。扫全队列会把"后面偶然又出现同一张专辑"也算进来，反而把定时拉长。
     *
     * 兜底：拿不到专辑信息（曲库里没有专辑标签的散装歌）时退化成「播完当前曲」——
     * 与其悄悄按一个错的时长定时，不如退回语义明确的那一档。
     */
    override fun sleepEndOfAlbum() {
        val c = controller
        val playlist = currentQueue
        val idx = c?.currentMediaItemIndex ?: -1
        val album = playlist.getOrNull(idx)?.album
        if (c == null || idx < 0 || album.isNullOrBlank()) {
            sleepEndOfSong()
            return
        }
        SleepTimer.start(
            SleepTimer.albumRemainingMs(
                playlist = playlist,
                index = idx,
                positionMs = c.currentPosition.coerceAtLeast(0L),
                durationMs = c.duration.takeIf { it > 0 } ?: _progress.value.durationMs,
            ),
        )
    }

    /**
     * 「播完当前队列」：当前曲剩余 + 队列里**当前索引之后全部**曲目时长。
     * 列表循环时也只算到队尾一次（与 SleepTimer.queueRemainingMs 注释一致）。
     * 控制器或索引不可用时退化为「播完当前曲」。
     */
    override fun sleepEndOfQueue() {
        val c = controller
        val playlist = currentQueue
        val idx = c?.currentMediaItemIndex ?: -1
        if (c == null || idx < 0 || playlist.isEmpty()) {
            sleepEndOfSong()
            return
        }
        SleepTimer.start(
            SleepTimer.queueRemainingMs(
                playlist = playlist,
                index = idx,
                positionMs = c.currentPosition.coerceAtLeast(0L),
                durationMs = c.duration.takeIf { it > 0 } ?: _progress.value.durationMs,
            ),
        )
    }

    /**
     * 「再播 N 首」：当前曲剩余 + 随后最多 N−1 首时长（当前曲算第 1）。
     * 控制器或索引不可用时退化为「播完当前曲」。
     */
    override fun sleepAfterSongs(count: Int) {
        val n = SleepTimer.clampSongCount(count)
        val c = controller
        val playlist = currentQueue
        val idx = c?.currentMediaItemIndex ?: -1
        if (c == null || idx < 0 || playlist.isEmpty()) {
            sleepEndOfSong()
            return
        }
        SleepTimer.start(
            SleepTimer.songsRemainingMs(
                playlist = playlist,
                index = idx,
                positionMs = c.currentPosition.coerceAtLeast(0L),
                durationMs = c.duration.takeIf { it > 0 } ?: _progress.value.durationMs,
                count = n,
            ),
        )
    }

    override fun cancelSleep() = SleepTimer.cancel()

    /**
     * 「打开应用继续上次播放」开关（v1.1.16）。
     *
     * 只落盘、不立即起播：这个开关描述的是**下次冷启动**的行为，
     * 用户此刻正在听的那首歌不该因为拨了一下开关就跳位置。
     */
    /** 开机后台起播（v1.1.24）：只落盘 + 更新界面状态，实际动作在开机广播里 */
    override fun setAutoPlayOnBoot(enabled: Boolean) {
        settings.setAutoPlayOnBoot(enabled)
        _player.update { it.copy(autoPlayOnBoot = enabled) }
    }

    override fun setAutoResume(enabled: Boolean) {
        settings.setAutoResume(enabled)
        _player.update { it.copy(autoResume = enabled) }
    }

    /**
     * 队列播完暂停开关。只改偏好 + 界面状态；
     * 若关闭时正处于「临时收掉循环」的守卫态，立即恢复原循环模式继续循环。
     */
    override fun setQueueEndPause(enabled: Boolean) {
        settings.setQueueEndPause(enabled)
        _player.update { it.copy(queueEndPause = enabled) }
        val c = controller
        if (c != null) {
            if (!enabled) {
                disarmQueueEndGuard(c)
            } else {
                if (c.shuffleModeEnabled) {
                    shuffleRemainingTransitions =
                        QueueEndGuardPolicy.initialShuffleRemaining(c.mediaItemCount)
                }
                armQueueEndIfNeeded(c)
            }
        }
    }

    /**
     * 静音时自动暂停开关：落盘 + 更新状态 + 立即通知服务层监听器。
     *
     * 服务未启动时控制器里没有 watcher，下次 [PlaybackService.onCreate] 会从偏好读取初始值；
     * 正在播放时切换开关由 [MuteAutoPauseController] 当场启停轮询并清理状态。
     */
    override fun setMuteAutoPause(enabled: Boolean) {
        settings.setMuteAutoPause(enabled)
        _player.update { it.copy(muteAutoPause = enabled) }
        MuteAutoPauseController.setEnabled(enabled)
    }

    /**
     * 设置「起播新队列时的默认播放方式」。
     *
     * 落盘 + 更新设置页状态 + **立即应用到当前控制器**：用户改完不用重启或重新点歌，
     * 当前队列立刻按新模式走，同时写入播放状态持久化（冷启动恢复也沿用这一模式；
     * 之后在播放页手动轮换模式仍按既有逻辑持久化，不改写这里的默认值）。
     * 队尾守卫若处于临时收掉循环的形态，先撤掉再落定，避免把 OFF 当成用户选择。
     */
    override fun setDefaultPlayMode(mode: PlayMode) {
        val normalized = settings.setDefaultPlayMode(mode)
        _player.update { it.copy(defaultPlayMode = normalized) }
        val (repeatMode, shuffle) = normalized.targets()
        val c = controller
        if (c == null) {
            // 服务尚未连接：不为一个设置项提前拉起服务，只把已有持久化播放态里的模式字段
            // 补成新默认（不动当前曲与进度），下次冷启动恢复队列即按新默认落定。
            scope.launch {
                withContext(Dispatchers.IO) {
                    val current = runCatchingCancellable { store.loadPlayerState() }.getOrNull() ?: return@withContext
                    runCatchingCancellable {
                        store.saveState(
                            current.copy(
                                repeatMode = repeatMode,
                                shuffle = shuffle,
                                updatedAt = System.currentTimeMillis(),
                            ),
                        )
                    }
                }
            }
            return
        }
        disarmQueueEndGuard(c)
        MediaControllerQueuePlayer(c).applyPlayMode(normalized)
        // 与当前模式相同时 Player.Listener 不会回调，显式写回界面状态
        _player.update { it.copy(repeatMode = repeatMode, shuffle = shuffle) }
        shuffleRemainingTransitions = QueueEndGuardPolicy.initialShuffleRemaining(c.mediaItemCount)
        armQueueEndIfNeeded(c)
        savePlayerState()
    }

    override fun setSkipDisliked(enabled: Boolean) {
        settings.setSkipDisliked(enabled)
        _player.update { it.copy(skipDisliked = enabled) }
        if (!enabled) {
            dislikeSkip.invalidate(DislikeInvalidateReason.USER_ACTION)
        }
    }

    override fun setOpenPlayerOnLaunch(enabled: Boolean) {
        settings.setOpenPlayerOnLaunch(enabled)
        _player.update { it.copy(openPlayerOnLaunch = enabled) }
    }

    override fun setDefaultLyricsPane(enabled: Boolean) {
        settings.setDefaultLyricsPane(enabled)
        _player.update { it.copy(defaultLyricsPane = enabled) }
        // 打开时立即生效：当前若停在其它页，切到歌词页（设置页盖在上面，关掉就能看到）
        if (enabled && _player.value.playerPane != PlayerPane.LYRICS.index) {
            setPlayerPane(PlayerPane.LYRICS)
        }
    }

    // ---------------------------------------------------------------- 播放界面

    override fun openPlayer() {
        // 点播放栏进播放页固定落在默认页：默认是中间的封面页（PlayerPane.DEFAULT）；
        // 打开「播放页默认进入歌词页」后改为歌词页。不归位的话，用户上次滑到别的页
        // 再关掉、下次点开还停在那页，看起来就像「播放页没有封面」。
        val entry = PlayerPane.entry(prefs.defaultLyricsPane)
        if (_player.value.playerPane != entry.index) setPlayerPane(entry)
        _player.update { it.copy(playerExpanded = true) }
        refreshQueue()
    }

    override fun closePlayer() = _player.update { it.copy(playerExpanded = false) }

    // ---------------------------------------------------------------- 歌词偏移（逐曲）

    override fun setLyricOffset(deltaMs: Int) {
        val song = _player.value.current ?: return
        val songId = index.idOf(song) ?: return
        val next = (index.lyricOffsetOf(song) + deltaMs).coerceIn(-20_000, 20_000)
        persistLyricOffset(songId, next)
        _player.update { it.copy(lyricOffsetMs = next) }
    }

    override fun resetLyricOffset() {
        val song = _player.value.current ?: return
        val songId = index.idOf(song) ?: return
        persistLyricOffset(songId, 0)
        _player.update { it.copy(lyricOffsetMs = 0) }
    }

    /**
     * 把当前曲的歌词偏移直接设为某个值（「以本行为准」）。
     *
     * 与 [setLyricOffset]（增量）的区别：用户长按某一行说"我唱到这句了"时，
     * 依据是「该行时间戳」与「当前播放位置」两个绝对值，直接算出偏移比
     * 让他自己按十几次 ±100ms 靠谱得多。偏移定义见 `Lyrics.indexAt(position + offset)`。
     */
    override fun setLyricOffsetAbsolute(offsetMs: Int) {
        val song = _player.value.current ?: return
        val songId = index.idOf(song) ?: return
        val next = offsetMs.coerceIn(-20_000, 20_000)
        persistLyricOffset(songId, next)
        _player.update { it.copy(lyricOffsetMs = next) }
    }

    override fun applySearchedLyrics(stableKey: String, text: String): Boolean {
        val song = _player.value.current ?: return false
        // 搜索期间可能已经自动切歌：不把 A 的歌词套到 B 上，交给界面提示重选。
        if (song.stableKey != stableKey) return false
        val parsed = LyricsSearch.parse(text)
        if (parsed.isEmpty) return false
        LyricsOverrideStore.put(app, stableKey, text)
        lyricsJob?.cancel()
        lyricsSeq++
        rawLyrics = parsed
        _player.update { it.copy(lyrics = parsed, lyricsLoading = false) }
        // 这首可能早在「无歌词」状态下已经落盘（下载目录只有音频）：歌词一到就补旁车，
        // 否则用户会在目录里看到「有歌无词」。
        val saveDir = prefs.onlineSaveDirectoryUri
        if (saveDir.isNotBlank()) {
            runCatching { OnlineSongSaver.updateLyricsIfSaved(app, song, saveDir, parsed) }
        }
        return true
    }

    override fun clearSearchedLyrics(stableKey: String) {
        LyricsOverrideStore.clear(app, stableKey)
        val song = _player.value.current ?: return
        if (song.stableKey != stableKey) return
        loadLyrics(song)
    }

    /** 逐曲歌词偏移：写进 `song_state`（旧实现是 Prefs 里按 hashCode 拼的散列键） */
    private fun persistLyricOffset(songId: Long, offsetMs: Int) {
        index.bump(songId) { it.copy(lyricOffsetMs = offsetMs) }
        scope.launch {
            val now = System.currentTimeMillis()
            withContext(Dispatchers.IO) {
                runCatchingCancellable { store.setLyricOffset(songId, offsetMs, now) }
            }
        }
    }

    override fun setLyricScale(scale: Float) {
        val s = scale.coerceIn(0.7f, 1.6f)
        prefs.lyricScale = s
        _player.update { it.copy(lyricScale = s) }
    }

    /**
     * 点歌词行是否跳转（v1.1.23，默认关）。
     *
     * 关掉后歌词区只认滚动与长按（长按校准偏移仍然可用），
     * 手指在歌词上滑一下不会再被当成「点这一句」而跳走。
     */
    override fun setLyricTapSeeks(enabled: Boolean) {
        prefs.lyricTapSeeks = enabled
        _player.update { it.copy(lyricTapSeeks = enabled) }
    }

    /** 车机播放页歌词页隐藏右侧旋转封面（默认关）：只影响歌词页布局，不改播放状态 */
    override fun setCarHideVinyl(hidden: Boolean) {
        settings.setCarHideVinyl(hidden)
        _player.update { it.copy(carHideVinyl = hidden) }
    }

    /** 歌词页自动隐藏开关（默认开）：只影响播放页沉浸态计时，不改播放状态 */
    override fun setLyricAutoHide(enabled: Boolean) {
        settings.setLyricAutoHide(enabled)
        _player.update { it.copy(lyricAutoHide = enabled) }
    }

    /** 导出用的原始歌词：带双语副行（v1.2.2 起显示也固定为中英都显示） */
    override fun lyricsForExport(): Lyrics = rawLyrics

    /** 播放页停在第几页：落盘，下次进播放页保持这一状态 */
    override fun setPlayerPane(pane: PlayerPane) {
        // 相同值直接返回：切歌时**每次**都会把页面拨回图片页，若已在图片页就没必要
        // 为一次没变化的值写盘。
        if (_player.value.playerPane == pane.index) return
        prefs.playerPane = pane.index
        _player.update { it.copy(playerPane = pane.index) }
    }

    /**
     * 车载模式：启动直进播放页 + 播放页 5 秒无操作进入沉浸态。
     *
     * v1.1.19：**打开时立刻展开播放页**。以前 `playerExpanded` 只在构造 `PlayerUiState`
     * 时按 `prefs.carMode` 读一次，用户拨完开关当次什么都不会发生（必须杀进程重开），
     * 是「车载模式开关感觉没用」的主要来源之一。关闭时不强行退出播放页 —— 正在听着歌
     * 被弹回列表页更突兀，只让「下次启动回库页」生效。
     */
    override fun setThemeMode(mode: ThemeMode) {
        // 先落盘再更新流：`MainActivity` 收流后立刻重画整棵树，
        // 流里必须是已经写进去的那个值，避免「画的是新主题、读回来是旧值」。
        settings.setThemeMode(mode)
        _themeMode.value = mode
        // 悬浮窗外观分白天 / 夜间两套（v1.2.52）：换主题等于换一整组外观参数。
        // 手动切档（而不是等下次 onConfigurationChanged）是必须的 —— 系统明暗没变，
        // 那条回调根本不会来；而用户点「深色」的这一刻悬浮窗就该变成夜间那套。
        lastOverlayStyleDark = prefs.overlayStyleIsDark()
        overlaySettings.reloadOverlayStyle()
        LyricOverlayBridge.bumpAppearance()
    }

    /**
     * 盯住系统明暗（v1.2.52）：外观分两套后，「跟随系统」的语义才真正成立。
     *
     * 为什么挂在**引擎**上而不是 Activity：
     *  - 悬浮窗是独立进程级的长寿服务，App 退到后台时界面早没了，但系统到点换深色
     *    照样得换那套参数 —— 只有进程级、且与界面生命周期无关的监听才兜得住；
     *  - `MainActivity` 声明了 `configChanges="uiMode"`，系统明暗变化**不会**重建 Activity，
     *    所以也别指望走「重建 → 重新读一次 Prefs」这条路。
     *
     * ⚠️ 必须读 `newConfig`：`onConfigurationChanged` 早于 `Resources` 更新，
     * 这时候读 `app.resources.configuration.uiMode` 拿到的还是**旧值**，
     * 判「变了没有」永远为 false，表现为「系统切了深色，悬浮窗还是白天的样子」。
     * 所以把 newConfig 里的 uiMode **显式喂给 Prefs**（`setOverlayUiMode`），
     * 让「该用哪套」只认这一份权威值，不再从 Resources 里猜。
     * （AnyLyric 那边踩过同一个坑，两边刻意保持同一口径。）
     */
    private fun registerOverlayThemeWatcher() {
        lastOverlayStyleDark = prefs.overlayStyleIsDark()
        app.registerComponentCallbacks(
            object : ComponentCallbacks {
                override fun onConfigurationChanged(newConfig: Configuration) {
                    prefs.setOverlayUiMode(newConfig.uiMode)
                    val dark = prefs.overlayStyleIsDark()
                    if (dark == lastOverlayStyleDark) return
                    lastOverlayStyleDark = dark
                    overlaySettings.reloadOverlayStyle()
                    LyricOverlayBridge.bumpAppearance()
                }

                override fun onLowMemory() = Unit
            },
        )
    }

    override fun setCarMode(enabled: Boolean) {
        prefs.carMode = enabled
        // 车载音效档案（v1.1.52）：进车先快照手机侧音效值再套车载方案，出车原样还原。
        // 没选过车载方案（carSchemeId 空）时两边都不动 —— 方案在「均衡器与音效」弹层里选。
        if (enabled) AudioFx.enterCarProfile() else AudioFx.exitCarProfile()
        _player.update {
            it.copy(
                carMode = enabled,
                // 只在打开的那一下展开；关闭时保持用户当前所在页面
                playerExpanded = if (enabled) true else it.playerExpanded,
            )
        }
    }

    // ---------------------------------------------------------------- G7 蓝牙自动车机

    fun setBtAutoCarEnabled(enabled: Boolean) {
        prefs.btAutoCarEnabled = enabled
        btAutoCarMonitor.syncRegistration()
    }

    fun setBtAutoCarAnyDevice(anyDevice: Boolean) {
        prefs.btAutoCarAnyDevice = anyDevice
        btAutoCarMonitor.syncRegistration()
    }

    fun setBtAutoCarRestore(restore: Boolean) {
        prefs.btAutoCarRestore = restore
    }


    fun addConnectedBtDevicesToRemembered() {
        val cur = BtAutoCarPolicy.decodeDevices(prefs.btAutoCarDevices).toMutableList()
        val have = cur.map { it.id }.toHashSet()
        for (d in btAutoCarMonitor.connectedBluetoothRefs()) {
            if (d.id !in have) {
                cur.add(d)
                have.add(d.id)
            }
        }
        prefs.btAutoCarDevices = BtAutoCarPolicy.encodeDevices(cur)
        btAutoCarMonitor.syncRegistration()
    }

    fun removeBtAutoCarDevice(id: String) {
        val next = BtAutoCarPolicy.decodeDevices(prefs.btAutoCarDevices).filter { it.id != id }
        prefs.btAutoCarDevices = BtAutoCarPolicy.encodeDevices(next)
        btAutoCarMonitor.syncRegistration()
    }

    // ------------------------------------------------- 音效按输出设备自动挂档

    fun setDeviceSchemeEnabled(enabled: Boolean) {
        prefs.deviceSchemeEnabled = enabled
        deviceSchemeMonitor.syncRegistration()
    }

    /** 更新绑定表；开着时立刻按当前设备重新评估（改完马上生效，不用拔插一次耳机） */
    fun setDeviceSchemeBindingsRaw(raw: String) {
        prefs.deviceSchemeBindings = raw
        if (prefs.deviceSchemeEnabled) {
            // 清会话标记后让监视器重新评估：键未变也会因 current 被清而触发一次
            prefs.deviceSchemeCurrent = ""
            deviceSchemeMonitor.syncRegistration()
        }
    }


    // ---------------------------------------------------------------- 悬浮窗设置（转发）
    //
    // 实现全部在 OverlaySettings；这里只保留接口形状。Kotlin 的接口委托表达式不能
    // 引用类体属性（构造期尚未初始化），所以用显式转发而不是 `by overlaySettings`。

    override fun setLyricOverlay(enabled: Boolean) = overlaySettings.setLyricOverlay(enabled)
    override fun setLyricOverlayLines(lines: Int) = overlaySettings.setLyricOverlayLines(lines)
    override fun setOverlayHandles(enabled: Boolean) = overlaySettings.setOverlayHandles(enabled)
    override fun setOverlayHandle(kind: Int, enabled: Boolean) =
        overlaySettings.setOverlayHandle(kind, enabled)

    override fun setOverlayHandleOrder(orderCsv: String) =
        overlaySettings.setOverlayHandleOrder(orderCsv)
    override fun setLyricOverlayFullHeight(enabled: Boolean) =
        overlaySettings.setLyricOverlayFullHeight(enabled)

    override fun setLyricOverlayFullWidthPercent(percent: Int) =
        overlaySettings.setLyricOverlayFullWidthPercent(percent)

    override fun setLyricOverlayFullOffsetPercent(percent: Int) =
        overlaySettings.setLyricOverlayFullOffsetPercent(percent)

    override fun setLyricOverlayShowTitle(show: Boolean) =
        overlaySettings.setLyricOverlayShowTitle(show)

    override fun setLyricOverlayTitleSp(titleSp: Int) =
        overlaySettings.setLyricOverlayTitleSp(titleSp)

    override fun setLyricOverlayTextSp(textSp: Int) = overlaySettings.setLyricOverlayTextSp(textSp)

    override fun setLyricOverlayPauseMode(mode: Int) = overlaySettings.setLyricOverlayPauseMode(mode)
    override fun setLyricOverlayAlign(align: Int) = overlaySettings.setLyricOverlayAlign(align)

    override fun setLyricOverlayHiddenApps(apps: Set<String>) =
        overlaySettings.setLyricOverlayHiddenApps(apps)

    override fun setLyricOverlayHideWhenPano(enabled: Boolean) =
        overlaySettings.setLyricOverlayHideWhenPano(enabled)

    override fun setForegroundLogEnabled(enabled: Boolean) =
        overlaySettings.setForegroundLogEnabled(enabled)

    override fun setDebugUnlocked(enabled: Boolean) = overlaySettings.setDebugUnlocked(enabled)

    override fun setLyricOverlayWidthPercent(percent: Int) =
        overlaySettings.setLyricOverlayWidthPercent(percent)

    override fun setLyricOverlayTextColor(color: Int) = overlaySettings.setLyricOverlayTextColor(color)

    override fun applyOverlayPreset(preset: OverlayPreset) =
        overlaySettings.applyOverlayPreset(preset)

    // v1.2.52：输出屏幕与白天 / 夜间两套外观
    override fun setLyricOverlayDisplayId(displayId: Int) =
        overlaySettings.setLyricOverlayDisplayId(displayId)

    override fun copyOverlayStyleToDark() = overlaySettings.copyOverlayStyleToDark()

    override fun clearOverlayDarkStyle() = overlaySettings.clearOverlayDarkStyle()

    // v1.1.48：自定义尺寸 / 位置 / 背景
    override fun setLyricOverlayBoxHeightPercent(percent: Int) =
        overlaySettings.setLyricOverlayBoxHeightPercent(percent)

    override fun setLyricOverlayFullHeightPercent(percent: Int) =
        overlaySettings.setLyricOverlayFullHeightPercent(percent)

    override fun setLyricOverlayXPercent(percent: Int) =
        overlaySettings.setLyricOverlayXPercent(percent)

    override fun setLyricOverlayYPercent(percent: Int) =
        overlaySettings.setLyricOverlayYPercent(percent)

    override fun setLyricOverlayFullYPercent(percent: Int) =
        overlaySettings.setLyricOverlayFullYPercent(percent)

    override fun setLyricOverlayBgColor(color: Int) = overlaySettings.setLyricOverlayBgColor(color)
    override fun setLyricOverlayBgAlphaPercent(percent: Int) =
        overlaySettings.setLyricOverlayBgAlphaPercent(percent)

    // v1.1.52：样式补全 10 项（圆角 / 边框 / 行距 / 当前行颜色 / 压暗 / 描边 / 动画 / 标题内容）
    override fun setLyricOverlayCornerRadiusDp(value: Int) =
        overlaySettings.setLyricOverlayCornerRadiusDp(value)
    override fun setLyricOverlayBorderWidthDp(value: Int) =
        overlaySettings.setLyricOverlayBorderWidthDp(value)
    override fun setLyricOverlayBorderColor(value: Int) =
        overlaySettings.setLyricOverlayBorderColor(value)
    override fun setLyricOverlayLineSpacingDp(value: Int) =
        overlaySettings.setLyricOverlayLineSpacingDp(value)
    override fun setLyricOverlayCurrentColor(value: Int) =
        overlaySettings.setLyricOverlayCurrentColor(value)
    override fun setLyricOverlayDimPercent(value: Int) =
        overlaySettings.setLyricOverlayDimPercent(value)
    override fun setLyricOverlayStrokeWidthDp(value: Int) =
        overlaySettings.setLyricOverlayStrokeWidthDp(value)
    override fun setLyricOverlayStrokeEnabled(value: Boolean) =
        overlaySettings.setLyricOverlayStrokeEnabled(value)
    override fun setLyricOverlayStrokeColor(value: Int) =
        overlaySettings.setLyricOverlayStrokeColor(value)
    override fun setLyricOverlayFadeMs(value: Int) =
        overlaySettings.setLyricOverlayFadeMs(value)
    override fun setLyricOverlayTitleMode(value: Int) =
        overlaySettings.setLyricOverlayTitleMode(value)

    // v1.2.54：标题块（位置 / 对齐 / 颜色 / 描边）与「当前行 / 其他行」分角色样式
    override fun setLyricOverlayTitlePos(value: Int) =
        overlaySettings.setLyricOverlayTitlePos(value)
    override fun setLyricOverlayTitleAlign(value: Int) =
        overlaySettings.setLyricOverlayTitleAlign(value)
    override fun setLyricOverlayTitleColor(value: Int) =
        overlaySettings.setLyricOverlayTitleColor(value)
    override fun setLyricOverlayTitleStrokeEnabled(value: Boolean) =
        overlaySettings.setLyricOverlayTitleStrokeEnabled(value)
    override fun setLyricOverlayTitleStrokeWidthDp(value: Int) =
        overlaySettings.setLyricOverlayTitleStrokeWidthDp(value)
    override fun setLyricOverlayTitleStrokeColor(value: Int) =
        overlaySettings.setLyricOverlayTitleStrokeColor(value)
    override fun setLyricOverlayCurrentSp(value: Int) =
        overlaySettings.setLyricOverlayCurrentSp(value)
    override fun setLyricOverlayContextSp(value: Int) =
        overlaySettings.setLyricOverlayContextSp(value)
    override fun setLyricOverlayContextColor(value: Int) =
        overlaySettings.setLyricOverlayContextColor(value)
    override fun setWordByWord(enabled: Boolean) = overlaySettings.setWordByWord(enabled)
    override fun setWordSungColor(value: Int) = overlaySettings.setWordSungColor(value)
    override fun setWordUnsungAlpha(value: Float) = overlaySettings.setWordUnsungAlpha(value)

    override fun canDrawOverlay(): Boolean = overlaySettings.canDrawOverlay()
    override fun setOverlayEditing(editing: Boolean) = overlaySettings.setOverlayEditing(editing)
    override fun setAppForeground(foreground: Boolean) {
        overlaySettings.setAppForeground(foreground)
        if (!foreground) persistPlaybackNow()
    }
    override fun restoreLyricOverlay() = overlaySettings.restoreLyricOverlay()
    override fun previewOverlay() = overlaySettings.previewOverlay()
    override fun setDynamicTheme(enabled: Boolean) = overlaySettings.setDynamicTheme(enabled)
    override fun dynamicThemeEnabled(): Boolean = overlaySettings.dynamicThemeEnabled()

    /**
     * Material You 跟随壁纸取色（Android 12+）。
     *
     * 与 [themeMode] 同理需要一条流：开关在设置页里点，换肤发生在最外层组合，
     * 一次性读 prefs 会让用户点完只看到开关变了、界面没变。
     */
    private val _materialYou = MutableStateFlow(prefs.materialYou)
    val materialYouEnabled: StateFlow<Boolean> = _materialYou.asStateFlow()

    override fun setMaterialYou(enabled: Boolean) {
        overlaySettings.setMaterialYou(enabled)
        _materialYou.value = enabled
    }

    override fun materialYouEnabled(): Boolean = _materialYou.value

    // ---------------------------------------------------------------- 音频技术信息

    override fun replayRecent(song: Song) {
        disarmQueueEndGuard()
        rememberForStats(listOf(song))
        queueManager.playSongNow(song)
    }

    /** 把一首歌记进「刚听过」（最近在前，去重，上限 20） */
    internal fun pushRecentPlayed(song: Song) {
        _player.update { st ->
            val next = (listOf(song) + st.recentPlayed.filter { it.stableKey != song.stableKey })
                .take(MAX_RECENT_PLAYED)
            if (next == st.recentPlayed) st else st.copy(recentPlayed = next)
        }
    }

    override fun switchOnlineSource() {
        val mediaId = controller?.currentMediaItem?.mediaId ?: _player.value.current?.stableKey ?: return
        if (!OnlineKeys.isOnlineKey(mediaId)) {
            messages.post(AppStrings.s(R.string.online_no_alternate))
            return
        }
        if (onlineFailoverRunning) return
        onlineFailoverRunning = true
        // 手动换源不受「自动换源只试一次」限制：每次点都可能想换一家
        onlineFailoverTried.remove(mediaId)
        scope.launch {
            val ok = runCatching { failoverOnlineTrack(mediaId, announceStart = true) }.getOrDefault(false)
            onlineFailoverRunning = false
            if (!ok) messages.post(AppStrings.s(R.string.online_no_alternate))
        }
    }

    override fun reloadOnlineSource() {
        val mediaId = controller?.currentMediaItem?.mediaId ?: _player.value.current?.stableKey ?: return
        if (!OnlineKeys.isOnlineKey(mediaId)) return
        scope.launch {
            runCatching { reloadCurrentOnlineAtQuality(mediaId, prefs.onlineQuality) }
        }
    }

    override fun setOnlineQuality(qualityId: String) {
        val normalized = qualityId.takeIf { it in QUALITY_IDS } ?: ""
        prefs.onlineQuality = normalized
        val mediaId = controller?.currentMediaItem?.mediaId ?: _player.value.current?.stableKey
        if (mediaId == null || !OnlineKeys.isOnlineKey(mediaId)) {
            val label = if (normalized.isBlank()) AppStrings.s(R.string.online_quality_auto)
            else Quality.of(normalized)?.label ?: normalized
            messages.post(AppStrings.s(R.string.online_quality_set, label))
            return
        }
        scope.launch {
            val ok = runCatching { reloadCurrentOnlineAtQuality(mediaId, normalized) }.getOrDefault(false)
            if (!ok) messages.post(AppStrings.s(R.string.online_quality_switch_failed))
        }
    }

    override fun inspectAudio(song: Song) {
        _player.update { it.copy(audioInfo = null, audioInfoLoading = true) }
        scope.launch {
            val info = withContext(Dispatchers.IO) { AudioInspector.inspect(app, song) }
            _player.update { it.copy(audioInfo = info, audioInfoLoading = false) }
        }
    }

    override fun clearAudioInfo() = _player.update { it.copy(audioInfo = null, audioInfoLoading = false) }


    /**
     * 播放页展开 / 再次进入时的歌词兜底。
     *
     * 只补「当前曲歌词为空且不在加载中」这一种情况：已有歌词不重复请求，
     * 正在加载的也不叠加一次。首次播放、切歌后的自愈已经由 [loadLyrics] 负责；
     * 这里是「关掉播放页再打开」时的第二道保险。
     */
    fun ensureLyrics() {
        val st = _player.value
        if (st.lyricsLoading) return
        if (st.lyrics.lines.isNotEmpty()) return
        val song = st.current ?: return
        loadLyrics(song)
    }

    /**
     * 车机开机后 4G / Wi-Fi 往往晚于应用启动。在线 / 云盘占位曲在断网时补链失败，
     * 网络回来后必须再补一次，否则队列恢复了却一直停在未播放。
     */
    private fun registerNetworkRetry() {
        val cm = app.getSystemService(android.content.Context.CONNECTIVITY_SERVICE)
            as? android.net.ConnectivityManager ?: return
        val callback = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) {
                scope.launch {
                    onlineFillFailures.clear()
                    schedulePendingWindow()
                    val c = controller ?: return@launch
                    if (c.playWhenReady && !c.isPlaying) runCatching { c.play() }
                }
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(callback) }
            .onFailure { Log.w(TAG, "注册网络恢复回调失败", it) }
    }

}
