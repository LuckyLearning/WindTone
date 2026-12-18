package com.luckylearning.windtone.overlay

import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.CrashLog
import com.luckylearning.windtone.data.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt
import com.luckylearning.windtone.ui.AppStrings

/**
 * 桌面悬浮歌词服务。
 *
 * ## 形态
 * 一至三行文字（外加可选的「双语副行」），配一层底板。
 *
 * 底板不是装饰，而是**可读性保险**。最初的设计是「纯白字 + 深色投影」，
 * 假设投影足以在亮色桌面上把字托起来。实测在亮色壁纸 / 桌面白色搜索框上，
 * 白字直接糊掉——投影半径按像素算，高密度屏上几乎看不见，
 * 于是用户侧的表现就是「服务在跑、窗口挂着、就是什么都看不到」。
 * 现在底板可配（无 / 半透明 / 实底），默认半透明。
 *
 * ## 两种模式
 *  - **锁定态（日常）**：`FLAG_NOT_TOUCHABLE`，手指划过去直接穿透到桌面，
 *    不会误挡导航操作。这是绝大多数时间的状态。
 *  - **调整态（拖动）**：从设置页点「调整位置」进入。此时摘掉 `NOT_TOUCHABLE`，
 *    窗口吃触摸，可拖动到任意位置；四周显示蓝色描边提示「现在可以拖了」。
 *    点设置页的「完成」退出，位置落盘，窗口恢复穿透。
 *    ⚠️ **超时会自动锁定**（[EDITING_TIMEOUT_MS]）：用户在桌面上拖动后忘了回去点
 *    「完成」的话，窗口会一直吃触摸、挡桌面操作。超时后由服务发一条
 *    [LyricOverlayBus.requestExitEditing] 让播放域把状态收回去。
 *
 * ## 显示时机
 * **只在 App 退到后台时显示**。App 在前台时（用户正看着播放页歌词），
 * 桌面字幕纯属重复，直接隐藏。三个例外：设置页的「调整位置」模式、
 * 刚打开开关时的几秒前台预览、以及改外观设置后的即时预览。
 * 灭屏时也直接隐藏（看不见还画是白耗电，见 [screenReceiver]）。
 *
 * ## 失败必须留痕
 * 挂窗失败 / 前台服务被系统拒绝都会被 catch 到。这类失败没有可自动恢复的手段，
 * 但**不能静默**：否则用户侧就是「开关开了、什么都没发生」，无从排查。
 * 失败时统一走 [CrashLog.record] + [LyricOverlayBus.report] 两条路：
 * 前者落到设置页 → 关于与诊断 → 崩溃日志，后者让设置页直接显示原因并回退开关。
 *
 * ## 内容由谁决定
 * 服务**不做任何歌词判断**——「该显示哪一句、有没有上下文、是不是间奏」
 * 全部由 [com.luckylearning.windtone.lyrics.OverlayContentResolver] 算好后经
 * [LyricOverlayBus] 送进来；这里只把 [OverlayTextComposer] 组装出的几行画出来。
 * 这样「显示什么」可单测，「怎么画」可调样式，两件事不相干。
 *
 * ## 为什么用 `WindowManager` 手搓 View 而不是 Compose
 * 悬浮窗不需要 Compose 运行时，一个 [TextView] 足够，省掉 `ComposeView` 的
 * 生命周期挂载与重组开销；车机 CPU 本就吃紧，越轻越好。
 *
 * ## 关于前台服务
 * Android 8.0+ 后台服务的存活时间受限，必须提为前台服务。
 * 目标车机（比亚迪宋 L DM-i 26 款，DiLink 100 / Android 12）用 `mediaPlayback`
 * 类型即可，不需要 Android 14 才引入的 `specialUse`。
 */
class LyricOverlayService : Service(), OverlayStateBinder.Host {

    internal var windowManager: WindowManager? = null

    // ------------------------------------------------ 多屏输出（v1.2.52）
    //
    // 车机上常见「中控 + 副驾 / 头枕屏」，用户要把歌词放到另一块屏上。
    // 关键事实：**WindowManager 绑定在 Display 上**，窗口加到哪个 WM 就在哪块屏显示；
    // 换屏不能改 params，只能把窗口摘下来、换 WM、重新 addView（见 rebuildWindowsForDisplay）。

    /** 当前窗口挂在哪块屏上（`Display.getDisplayId()`，0 = 主屏） */
    internal var attachedDisplayId = 0

    /** 目标屏的密度：副屏可能与主屏不同（1080p 中控 + 720p 头枕），dp 必须按它换算 */
    internal var displayDensity = 0f

    /** 目标屏的像素尺寸；0 = 还没解析出来，此时退回 WindowMetrics / displayMetrics */
    internal var displayWidthPx = 0
    internal var displayHeightPx = 0

    /** 屏幕热插拔监听（拔掉正在用的副屏 / 副屏分辨率变化） */
    internal var displayListener: DisplayManager.DisplayListener? = null

    /**
     * 输出屏的 `Context`（v1.2.53，仅副屏时非空）。
     *
     * 它的 `Resources` 绑在那块 Display 的 `Configuration` 上，因此可以在它身上注册
     * `ComponentCallbacks` 收到**该屏**的配置变化 —— 应用跑在中控上时，
     * 副驾屏 / 头枕屏的明暗切换不会触发应用的 `onConfigurationChanged`，
     * 只靠引擎那条回调永远等不到（这就是「投到副屏后配色不跟车机切换」的根因）。
     */
    internal var displayContext: Context? = null

    /**
     * 当前输出屏解析出的 UI `Context`（副屏时指向副屏 DisplayContext，主屏或回退时为 `null`）。
     * 构建悬浮窗 View 与换算 `sp` 时优先取 `(overlayDisplayContext ?: this)`，保证副屏 DPI 准确。
     */
    internal var overlayDisplayContext: Context? = null

    /**
     * 输出屏的配置回调：把该屏 uiMode 喂给 [Prefs]，并重算尺寸后重绘。
     *
     * 与引擎那条 `registerOverlayThemeWatcher` 的区别只在「哪块屏」：那条看应用所在屏，
     * 这条看悬浮窗实际画在上面的屏。两条都喂，`Prefs` 按输出屏幕决定信哪个。
     */
    internal val displayConfigCallbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            val prefs = Prefs(this@LyricOverlayService)
            // 必须用 newConfig：回调早于 Resources 更新
            prefs.setOverlayDisplayUiMode(newConfig.uiMode)
            val metrics = displayContext?.resources?.displayMetrics
            if (metrics != null && metrics.widthPixels > 0 && metrics.heightPixels > 0) {
                displayDensity = metrics.density
                displayWidthPx = metrics.widthPixels
                displayHeightPx = metrics.heightPixels
            }
            LyricOverlayBridge.bumpAppearance()
        }

        override fun onLowMemory() = Unit
    }

    /**
     * 上一次应用的悬浮窗外观属于白天还是夜间（v1.2.52）。
     *
     * `null` = 还没应用过。用来在系统明暗变化时判断「要不要重绘」——
     * 外观每帧都要对账，但明暗切换只在 `onConfigurationChanged` 里发生一次。
     */
    internal var appliedStyleDark: Boolean? = null

    /** 外层容器：拖动时整体移动，虚线边框画在它身上 */
    override var container: FrameLayout? = null

    /** 真正显示歌词的子 View */
    override var lyricView: TextView? = null

    /**
     * 最近一次真正写进 TextView 的行（逐字轻量重绘用）。
     * 60ms 定时器拿它重建 span —— 只换字色，不重新组装角色 / 不走过淡入淡出。
     */
    private var lastRenderedLines: List<OverlayTextComposer.StyledLine> = emptyList()
    private var lastRenderedFullHeight: Boolean = false

    /** 顶部「歌名 / 歌手」两行小字（v1.1.15，可选显示） */
    internal var titleView: TextView? = null

    override var layoutParams: WindowManager.LayoutParams? = null

    // ---------------------------------------------------------------- 收起钮（v1.1.91）
    //
    // 为什么是**独立窗口**而不是窗口里的一个按钮：非编辑态整块歌词窗是
    // FLAG_NOT_TOUCHABLE（否则会挡住下面的桌面应用），窗口内的按钮永远点不到。
    // 所以收起钮必须自己是一个可触摸的小悬浮窗，贴在屏幕左缘、与歌词窗垂直居中。
    internal var collapseHandleView: android.view.View? = null
    internal var collapseHandleParams: WindowManager.LayoutParams? = null

    // v1.1.95：第二颗钮 —— 打开播放页
    internal var playHandleView: android.view.View? = null
    internal var playHandleParams: WindowManager.LayoutParams? = null

    // v1.2.0：第三颗钮 —— 播放 / 暂停（图标自绘，不依赖系统字体里的符号）
    internal var pauseHandleView: PlayPauseIconView? = null
    internal var pauseHandleParams: WindowManager.LayoutParams? = null

    /**
     * 播放/暂停钮的状态订阅（v1.2.40 起有名字）。
     *
     * 之前是个裸 `scope.launch`，没有 Job 引用 —— 而 `detachHandles()` 只做
     * `removeView` + 置 null，**不会**取消它。于是每次侧钮重建（车载模式进出、
     * 无障碍掉线重连、用户改侧钮开关或顺序都会改掩码）就多挂一条永不返回的
     * `content.collect`，订阅者只增不减。这条必须能被取消。
     */
    internal var pauseHandleJob: Job? = null

    /**
     * 钮的纵向锚点（v1.1.95）。
     *
     * 之前每次重算都用「当前测量高度」居中，而歌词行数一变窗口高度就变，
     * 钮就跟着上下跳 —— 用户原话「位置不要变来变去」。
     * 现在只在**窗口顶边移动**或**首次放置**时重算，内容高度变化不再影响。
     */
    internal var handleAnchorY = -1

    /**
     * 已挂出的是「哪几颗」钮（v1.3.0）。
     *
     * 三颗钮各有开关，配置一变就必须**整组重建** —— 单独增删会让锚点与序号错位，
     * 出现"点第二颗其实是第三颗"这种问题。用位掩码比较，最省事也最不容易错。
     */
    internal var appliedHandleMask = -1
    internal var appliedHandleOrder: String = ""
    internal var anchorFromWindowY = Int.MIN_VALUE

    /** 歌词内容列（收起时整列隐藏，只留窗口宽度的一点点） */
    internal var contentColumn: android.view.View? = null

    /** 是否处于「收起」态：窗口收成左侧一条，点钮还原 */
    internal var collapsed = false

    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** 状态接线（内容/编辑/前台/预览/外观 → 窗口外观与可见性），见 [OverlayStateBinder] */
    private val stateBinder = OverlayStateBinder(this, scope)

    /** 调整态的超时任务：长时间没人动，就请播放域把「调整位置」收回去 */
    private var editingTimeoutJob: Job? = null

    /** 当前是否处于调整（拖动）模式；拖动逻辑里高频读，用普通字段 */
    override var editing = false

    /** 屏幕是否亮着。灭屏时窗口整体隐藏——看不见还继续画纯属白耗电。 */
    override var screenInteractive = true

    /** 上一次算出来的「该不该显示」，亮屏 / 前台切换时据此立刻恢复，不必等下一句歌词 */
    override var desiredVisible = false

    /** 窗口首次测量完成后是否需要补一次位置夹取（挂载瞬间拿不到自身宽高） */
    internal var pendingMeasureClamp = false

    /**
     * 已应用的外观档位。
     *
     * 服务不随设置页刷新（它是独立存活的），所以每帧读一次 Prefs 并和自己记的比，
     * 变了就地重绘。用 Int 比较，开销可以忽略。
     */
    /** 已应用的正文字号（sp，v1.1.51） */
    internal var appliedTextSp = -1

    /** 已应用的歌词行数 / 标题占正文百分比（v1.1.15）；-1 = 还没应用过 */
    internal var appliedLines = -1
    internal var appliedTitleSp = -1

    /**
     * 标题块的「已应用」快照（v1.2.54）：位置（上/下）、对齐（三档）、颜色、描边。
     *
     * 位置变化要**动视图层级**（LinearLayout 里的下标），所以必须单独记一份；
     * 颜色 / 描边合成一个键，和歌词描边同口径。
     */
    internal var appliedTitlePos = -1
    internal var appliedTitleAlign = -1
    internal var appliedTitleColor = Int.MIN_VALUE
    internal var appliedTitleStrokeKey = Int.MIN_VALUE

    /** 已应用的背景不透明度 / 暂停表现 / 对齐 */
    internal var appliedBgAlpha = -1
    internal var appliedPauseMode = -1
    internal var appliedAlign = -1

    /** 已应用的窗口宽度百分比（v1.1.4）；-1 = 还没应用过 */
    internal var appliedWidthPercent = -1

    // 自定义尺寸 / 位置 / 背景（v1.1.48）：「已应用」快照，避免每帧 updateViewLayout
    internal var appliedBoxHeightPercent = -1
    internal var appliedFullHeightPercent = -1
    internal var appliedFullYPercent = -1
    internal var appliedXPct = -1
    internal var appliedYPct = -1
    internal var appliedBgKey = Int.MIN_VALUE

    /** 已应用的底板档位（决定文字描边强度） */
    internal var appliedLegibility = Int.MIN_VALUE

    /** 已应用的文字描边（宽度×31+颜色，v1.1.52）；0 宽 = 自动描边 */
    internal var appliedStrokeKey = Int.MIN_VALUE

    /** 已应用的单条行距 dp（v1.1.52）；-1 = 还没应用过 */
    internal var appliedLineSpacingDp = -1

    /** 已应用的「全屏高度」开关（v1.1.19）；-1 = 还没应用过 */
    internal var appliedFullHeight = -1

    /** 已应用的全屏宽度 / 水平位置（v1.1.20）；-1 = 还没应用过 */
    internal var appliedFullWidthPercent = -1
    internal var appliedFullOffsetPercent = -1

    /**
     * 上一次渲染的「角色 + 文字」签名。
     *
     * 为什么不能只比文字：全屏模式下同一句在「在唱 / 间奏」之间切换时文字不变、
     * 只有角色变（主角 vs 压暗），只比对 `tv.text` 的话这次重绘会被整个跳过，
     * 屏幕上就停在旧的强调状态。签名里带上角色即可。
     */
    private val renderDeduper = OverlayRenderDeduper()

    /** 已应用的正文色（ARGB）；哨兵值 = 还没应用过 */
    internal var appliedTextColor = COLOR_NOT_APPLIED

    /** 行切换淡入淡出是否正在进行——动画期间不许别处再改 alpha，否则两处打架 */
    internal var fading = false

    private var screenReceiverRegistered = false

    /**
     * 灭屏广播：灭屏即隐藏，亮屏即恢复。
     *
     * `ACTION_SCREEN_OFF` 只能在代码里注册（清单里注册收不到），所以跟着服务的
     * 生命周期走。为什么值得做：车机导航时经常整段灭屏，而悬浮窗的可见性判断
     * 只看「App 在不在前台」——灭屏时播放还在继续，窗口会一直被绘制。
     */
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenInteractive = false
                    applyVisibility()
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenInteractive = true
                    applyVisibility()
                }
            }
        }
    }

    private fun ensureForeground(): Boolean = try {
        val notification = OverlayNotification.build(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                OverlayNotification.ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } else {
            startForeground(OverlayNotification.ID, notification)
        }
        true
    } catch (t: Throwable) {
        val detail = AppStrings.s(R.string.los_start_fail, t.javaClass.simpleName, t.message ?: "")
            .ifEmpty { "启动悬浮窗服务失败：${t.javaClass.simpleName}: ${t.message}" }
        if (!isBackgroundFgsRestriction(t)) {
            CrashLog.record(this, "LyricOverlay", detail + "\n\n" + t.stackTraceToString())
        }
        false
    }

    private fun initRuntimeIfNeeded() {
        if (serviceAlive) return
        serviceAlive = true
        windowManager = resolveOverlayWindowManager()
        registerDisplayListener()
        // 灭屏 / 亮屏：只在代码里注册才收得到（清单注册 Android 不会派发）
        if (!screenReceiverRegistered) {
            runCatching {
                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_SCREEN_ON)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    registerReceiver(screenReceiver, filter)
                }
                screenReceiverRegistered = true
            }
        }
        observeState()
    }

    override fun onCreate() {
        super.onCreate()
        if (!ensureForeground()) {
            serviceAlive = false
            LyricOverlayBridge.report(
                LyricOverlayBus.Status.IDLE,
                "后台启动前台服务受限，待回到前台后恢复",
            )
            stopSelf()
            return
        }
        initRuntimeIfNeeded()
        LyricOverlayBridge.report(LyricOverlayBus.Status.RUNNING, AppStrings.s(R.string.los_svc_started).ifEmpty { "服务已启动" })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 必须在任何提前 stopSelf() 之前先调 startForeground，满足 Android 的 5 秒契约，
        // 防止重复 startForegroundService 后提前退出触发 ForegroundServiceDidNotStartInTimeException。
        if (!ensureForeground()) {
            serviceAlive = false
            LyricOverlayBridge.report(
                LyricOverlayBus.Status.IDLE,
                "后台启动前台服务受限，待回到前台后恢复",
            )
            stopSelf()
            return START_NOT_STICKY
        }
        // 每次被拉起都对齐一次开关状态：关闭了就地退出，打开着就补挂窗口。
        val enabled = OverlayPrefs.enabled(this)
        if (!enabled) {
            LyricOverlayBridge.report(LyricOverlayBus.Status.IDLE, AppStrings.s(R.string.los_switch_off).ifEmpty { "开关已关闭" })
            stopSelf()
            return START_NOT_STICKY
        }
        if (!canDraw()) {
            // 授权被系统撤掉：开关由播放域回置，这里只负责把原因说清楚
            LyricOverlayBridge.report(LyricOverlayBus.Status.FAILED, AppStrings.s(R.string.los_no_overlay_perm).ifEmpty { "未获得「出现在其他应用上」权限" })
            stopSelf()
            return START_NOT_STICKY
        }
        initRuntimeIfNeeded()
        if (container == null) attachWindow()
        if (intent?.action == ACTION_TOGGLE_COLLAPSE) {
            // v1.1.93：通知栏的「收起 / 展开」入口 —— 万一屏上那个小钮在车机上
            // 点不到（触摸被系统吞 / 被别的窗口盖住），用户仍有一条可靠的路。
            toggleCollapsed()
        }
        if (intent?.action == ACTION_RESET_POSITION) {
            // 自检里的「重置位置」：清掉存下来的坐标，回到默认位置
            pendingPositionSave = false
            appliedXPct = -1
            appliedYPct = -1
            appliedFullOffsetPercent = -1
            appliedFullYPercent = -1
            applyPosition()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // 悬浮窗外观分白天 / 夜间两套（v1.2.52）：系统明暗一变就要换另一套。
        // 用 `newConfig.uiMode` 判，别读 resources —— 回调早于 Resources 更新，
        // 读 resources 拿到的还是旧值（详见 Prefs.setOverlayUiMode）。
        val prefs = Prefs(this)
        prefs.setOverlayUiMode(newConfig.uiMode)
        val nowDark = prefs.overlayStyleIsDark()
        if (appliedStyleDark != null && appliedStyleDark != nowDark) {
            appliedStyleDark = nowDark
            LyricOverlayBridge.bumpAppearance()
        }
        // 横竖屏切换后屏幕宽度变了，已存的绝对坐标可能落到屏幕外，
        // 直接按新尺寸重新夹取一次最省事。拖动中不打扰——那会把窗口弹回旧坐标。
        // 全屏模式没有坐标可夹，但**尺寸要跟着新屏幕重算**，否则竖屏时窗口还是横屏的高。
        if (container != null && Prefs(this).lyricOverlayFullHeight) {
            applyFullHeightChrome(true)
        } else if (container != null && !editing) {
            applyPosition()
        }
    }

    override fun onDestroy() {
        serviceAlive = false
        windowAttached = false
        windowVisible = false
        windowGeometry = OverlayGeometryMarks.NOT_ATTACHED
        stateBinder.dispose()
        editingTimeoutJob?.cancel()
        foregroundJob?.cancel()
        panoJob?.cancel()
        panoJob = null
        PanoState.reset()
        pauseHandleJob?.cancel()
        displayListener?.let { l ->
            runCatching {
                (getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
                    ?.unregisterDisplayListener(l)
            }
        }
        displayListener = null
        unbindDisplayConfigCallbacks()
        overlayDisplayContext = null
        if (screenReceiverRegistered) {
            screenReceiverRegistered = false
            runCatching { unregisterReceiver(screenReceiver) }
        }
        scope.cancel()
        // 侧钮是**独立窗口**，四颗（收起 / 播放 / 暂停 / 无障碍）都必须显式摘掉。
        // detachWindow() 只负责歌词窗与前三颗（v1.1.91 的历史代码），第 4 颗无障碍钮是
        // v1.2.38 才加的，只登记在 detachHandles() 里 —— 这里不调 detachHandles 就是
        // 「关掉悬浮窗后那颗钮永久留在桌面最上层 + 整个 Service 被 WindowManagerGlobal 拖住」。
        detachHandles()
        detachWindow()
        LyricOverlayBus.clear()
        ForegroundAppState.reset()
        LyricOverlayBridge.report(LyricOverlayBus.Status.IDLE, AppStrings.s(R.string.los_svc_stopped).ifEmpty { "服务已停止" })
        super.onDestroy()
    }

    // ------------------------------------------------------------------ 定位

    /**
     * 把窗口摆到当前位置。
     *
     * **窗口位置完全由拖动决定**（2026-10-16 用户拍板，推翻「横向归对齐」）：
     * 横向存 `lyricOverlayX`、纵向存 `lyricOverlayY`，都没拖过时
     * 横向水平居中、纵向「状态栏下方 64dp」。设置里的「对齐」只管
     * 歌词文字在窗口内部怎么排，与窗口位置无关。
     *
     * 所有坐标都要夹取到屏幕内（防止换分辨率后跑出屏幕）。
     * 夹取必须用「屏幕尺寸 − 窗口自身尺寸」：只用屏幕尺寸的话，
     * `x = screenW` 会让窗口完全落在屏幕右侧之外，用户看到的就是一片空白
     * ——这正是「自检全绿却看不到任何东西」的头号嫌疑。
     *
     * 只有参数真的变了才 `updateViewLayout`：本方法会被布局回调反过来调用，
     * 无条件更新会构成「布局 → 更新 → 布局」的死循环。
     */
    override fun applyPosition() {
        // 收起态不接受几何重算：播放状态每帧都会算一次窗口外形，
        // 不挡住就会下一帧弹回展开尺寸（1.1.91 的教训）。
        if (collapsed) return
        val p = layoutParams ?: return
        val prefs = Prefs(this)
        val (screenW, screenH) = screenSize()
        val frame = frameFor(prefs, screenW, screenH)

        if (p.gravity == (Gravity.TOP or Gravity.START) && p.x == frame.x && p.y == frame.y) return
        p.gravity = Gravity.TOP or Gravity.START
        p.x = frame.x
        p.y = frame.y
        // 尺寸也顺手对齐：转屏 / 改宽度之后，位置夹取依赖窗口尺寸，
        // 只挪位置不改尺寸会算出一个「按旧尺寸夹过」的坐标
        if (p.width != frame.width) p.width = frame.width
        runCatching { windowManager?.updateViewLayout(container, p) }
        updateGeometryReport()
        // 歌词窗移了，收起钮要跟着保持「与窗垂直居中」
        updateHandlesPosition()
    }

    /**
     * 记录窗口的真实几何，供设置页「悬浮歌词自检」读取。
     *
     * 为什么自检需要它：`addView` 成功只说明**挂上了**，不代表**看得见**。
     * 窗口被推到屏幕外、尺寸量成 0、子 View 被藏起来，都会让用户看到
     * 「什么都没有」而各项检查全绿——所以外层窗口和文字 View **各自**都要报。
     */
    override fun updateGeometryReport() {
        val box = container
        val tv = lyricView
        if (box == null || tv == null) {
            windowGeometry = OverlayGeometryMarks.NOT_ATTACHED
            return
        }
        if (box.width <= 0 || box.height <= 0) {
            windowGeometry = OverlayGeometryMarks.NOT_MEASURED_YET
            return
        }
        val loc = IntArray(2)
        runCatching { box.getLocationOnScreen(loc) }
        val (screenW, screenH) = screenSize()
        val onScreen = loc[0] + box.width > 0 && loc[0] < screenW &&
            loc[1] + box.height > 0 && loc[1] < screenH
        val textState = when {
            tv.visibility != View.VISIBLE -> OverlayGeometryMarks.TEXT_HIDDEN
            tv.width <= 0 || tv.height <= 0 -> OverlayGeometryMarks.TEXT_UNMEASURED
            else -> "文字View ${tv.width}x${tv.height}"
        }
        windowGeometry = "x=${loc[0]} y=${loc[1]} 窗口 ${box.width}x${box.height}，" +
            "$textState / 屏幕 ${screenW}x${screenH}${if (onScreen) "" else " ← 已" + OverlayGeometryMarks.MARK_OFF_SCREEN}"
    }

    // ------------------------------------------------------------------ 拖动

    /** 拖动基准：记录上一次手指的原始坐标，用「增量」而非「绝对定位」推动窗口 */
    private var lastRawX = 0f
    private var lastRawY = 0f

    /** 本次触摸里是否真的移动过窗口；只有真移动过才允许把坐标写进 Prefs */
    override var pendingPositionSave = false

    /** 上次抬手的时间 / 位置，用来在编辑态识别「双击锁定」 */
    private var lastTapUpAt = 0L
    private var lastTapX = 0f
    private var lastTapY = 0f

    /**
     * 拖动把手 —— 两种形态共用，但**只动各自允许的轴**：
     *
     * - 单条字幕（全屏高度关）：横纵两轴都跟手，位置存像素。窗口小而自由，
     *   用户拖到哪儿就是哪儿（2026-10-16 用户拍板）。
     * - 全屏歌词（全屏高度开，v1.1.20）：**只跟横向**。高度已经由「屏高 − Dock」
     *   决定，纵向拖会立刻露出底部 Dock 或把歌词顶出屏幕，没有第二种合理结果。
     *   位置在松手时反算成「余量百分比」落盘 —— 换分辨率后仍然保持相对位置。
     *
     * 位移按「手指位移量」累加，而不是「手指绝对位置 = 窗口位置」——
     * 后者会让窗口在按下瞬间跳到手指中心，手感很突兀。
     *
     * 只有真正拖动过才落盘（[pendingPositionSave]）。曾经的做法是
     * `ACTION_DOWN` 一律归一化坐标 + `ACTION_UP` 一律落盘，结果是
     * 「进调整模式随手点一下、什么都没拖」也会把坐标存下来，
     * 而那个坐标算错了半屏，窗口就此被推到屏幕右侧之外再也看不见。
     *
     * 编辑态**双击**即可退出并锁定：全屏窗口贴着整块屏，
     * 用户拖完往往直接回到桌面，此时还得回来点设置页的「完成」很别扭；
     * 双击是唯一在桌面上也一定点得到的收尾手势。
     */
    internal val dragListener = View.OnTouchListener { v, event ->
        val p = layoutParams ?: return@OnTouchListener false
        val prefs = Prefs(this)
        val full = prefs.lyricOverlayFullHeight
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // 记下起点，MOVE 时算增量才有参照
                lastRawX = event.rawX
                lastRawY = event.rawY
                pendingPositionSave = false
                true
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = (event.rawX - lastRawX).roundToInt()
                val dy = (event.rawY - lastRawY).roundToInt()
                p.x += dx
                p.y += dy
                lastRawX = event.rawX
                lastRawY = event.rawY
                // 夹住，别拖出屏幕就再也抓不回来。按窗口自身尺寸收紧边界，
                // 只用屏幕尺寸会把窗口整个推到边界外。
                val (screenW, screenH) = screenSize()
                val windowW = p.width.coerceAtLeast(container?.width ?: 0)
                val maxX = (screenW - windowW).coerceAtLeast(0)
                p.x = p.x.coerceIn(0, maxX)
                // v1.1.48：两种形态都可自由拖动（此前全屏只能左右挪），
                // 纵向位置由「可移动余量的百分比」记住，换分辨率也不跑偏
                val maxY = (screenH - (container?.height ?: 0)).coerceAtLeast(0)
                p.y = p.y.coerceIn(0, maxY)
                if (dx != 0 || dy != 0) pendingPositionSave = true
                runCatching { windowManager?.updateViewLayout(container, p) }
                updateGeometryReport()
                true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val upAt = android.os.SystemClock.uptimeMillis()
                val slop = android.view.ViewConfiguration.get(this).scaledDoubleTapSlop
                val isTap = !pendingPositionSave
                val isDoubleTap = isTap &&
                    upAt - lastTapUpAt <= android.view.ViewConfiguration.getDoubleTapTimeout() &&
                    kotlin.math.abs(event.rawX - lastTapX) <= slop &&
                    kotlin.math.abs(event.rawY - lastTapY) <= slop
                if (isDoubleTap) {
                    // 双击 = 收工：退出调整态，窗口恢复穿透
                    lastTapUpAt = 0L
                    savePositionAfterDrag(prefs, p, full)
                    LyricOverlayBus.requestExitEditing()
                    return@OnTouchListener true
                }
                if (isTap) {
                    lastTapUpAt = upAt
                    lastTapX = event.rawX
                    lastTapY = event.rawY
                    // 无障碍（ClickableViewAccessibility）：OnTouchListener 返回 true 会
                    // **吃掉**整个触摸序列，View 永远收不到 onClick，读屏也就收不到「被点击」。
                    // 单击时补一次 performClick 把事件补回去；双击已在上面提前 return，
                    // 不会连带触发。
                    v.performClick()
                }
                savePositionAfterDrag(prefs, p, full)
                true
            }

            else -> false
        }
    }

    /**
     * 把拖出来的位置落盘。
     *
     * 单条字幕存像素（自由拖动，存哪儿是哪儿）；全屏模式存「余量百分比」，
     * 因为它的可移动范围跟着宽度与屏宽变 —— 存像素的话换个分辨率 / 转个屏，
     * 上次的绝对坐标就会落到屏幕外。
     */
    private fun savePositionAfterDrag(
        prefs: Prefs,
        p: WindowManager.LayoutParams,
        full: Boolean,
    ) {
        if (!pendingPositionSave) return
        pendingPositionSave = false
        val (screenW, screenH) = screenSize()
        val h = if (p.height > 0) p.height else (container?.height ?: 0)
        val maxX = (screenW - p.width.coerceAtLeast(0)).coerceAtLeast(0)
        val maxY = (screenH - h).coerceAtLeast(0)
        if (full) {
            // 余量为 0（满宽 / 满高）时不动用户原来的偏好，免得随手拖一下把设置抹平
            if (maxX > 0) {
                prefs.lyricOverlayFullOffsetPercent =
                    OverlayFrame.percentOf(p.x, maxX, prefs.lyricOverlayFullOffsetPercent)
                appliedFullOffsetPercent = prefs.lyricOverlayFullOffsetPercent
            }
            prefs.lyricOverlayFullYPercent =
                OverlayFrame.percentOf(p.y, maxY, prefs.lyricOverlayFullYPercent)
            appliedFullYPercent = prefs.lyricOverlayFullYPercent
        } else {
            prefs.lyricOverlayXPercent = OverlayFrame.percentOf(p.x, maxX, prefs.lyricOverlayXPercent.coerceAtLeast(0))
            prefs.lyricOverlayYPercent = OverlayFrame.percentOf(p.y, maxY, prefs.lyricOverlayYPercent.coerceAtLeast(0))
            appliedXPct = prefs.lyricOverlayXPercent
            appliedYPct = prefs.lyricOverlayYPercent
            // 同时写一份旧像素坐标：万一回退到旧版本，位置不至于丢掉
            prefs.lyricOverlayX = p.x
            prefs.lyricOverlayY = p.y
        }
        // 通知播放域回读一次：设置页的位置滑块与这里是同一份数据
        LyricOverlayBridge.notifyPositionSaved()
    }

    // ------------------------------------------------------------------ 行数

    /**
     * 这次到底画几行（v1.1.49，v1.1.50 放开形态上限）。
     *
     * 三个来源，优先级从高到低：
     *  1. 全屏形态：一律按面板高度自适应 —— 面板高度本就是用户可调的（30..100%），
     *     写死行数在面板调矮 / 手机竖屏时会被窗口裁掉最后几行；
     *  2. 单条字幕 + 用户手选 1..5：照旧，尊重用户的明确选择；
     *  3. 单条字幕 + 「自动」：按固定高度反推（高度也是自动时按
     *     [OverlayLineFit.STRIP_FALLBACK_LINES] 行，否则会「行多变高、变高又多行」）。
     *
     * 自动档两种形态共用 [OverlayLineFit.MAX_AUTO_LINES] 这一个宽松上限：
     * 行数主要由高度决定（播放页效果 = 高度用满），上限只是安全网。
     */
    override fun resolveLineCount(prefs: Prefs, full: Boolean): Int {
        if (full) return autoLineCount(prefs, full = true)
        val configured = prefs.lyricOverlayLines
        if (configured > 0) return configured
        return autoLineCount(prefs, full = false)
    }

    // ------------------------------------------------------------------ 状态

    /** v1.1.29 前台检测轮询协程；「不需要知道前台是谁」时撤掉 */
    private var foregroundJob: Job? = null

    /** 360 全景属性轮询协程（v1.4.0）；「360 隐藏」开关关掉时撤掉 */
    private var panoJob: Job? = null

    /**
     * 按「360 全景时隐藏」开关启停属性轮询（v1.4.0）。
     *
     * 读系统属性不需要任何权限，也不依赖无障碍服务；关掉开关就撤协程并清状态，
     * 一个字节都不再读。由 `applyAppearance` 每帧调用（设置变更会推高外观版本），
     * 所以用户改完开关**下一帧**即生效，不用重启服务。
     */
    private fun syncPanoTracking(enabled: Boolean) {
        if (!enabled) {
            panoJob?.cancel()
            panoJob = null
            PanoState.reset()
            return
        }
        if (panoJob?.isActive == true) return
        panoJob = scope.launch {
            PanoStateReader.pollLoop { open -> PanoState.report(open) }
        }
    }

    /**
     * 按「是否需要前台检测」启停 UsageStats 轮询（v1.1.29）。
     *
     * 两种需要：① 隐藏名单非空（要判「当前应用在不在名单里」）；
     * ② 用户开着「前台应用记录」。两者都不成立就撤协程、清残留包名 ——
     * **一个字节都不查**，这是零权限开销的底线。
     *
     * 没授 UsageStats 权限时不启动（无障碍服务若已被用户开启，由它自己喂
     * [ForegroundAppState]，这里不抢）；两个通道都没有时按「不隐藏」放行。
     *
     * 由收集循环每帧调用（设置变更会推高外观版本，必然触发），
     * 所以用户在设置里勾名单 / 开记录的**下一帧**就生效，不用重启服务。
     */
    override fun syncForegroundTracking(hiddenApps: Set<String>, logEnabled: Boolean) {
        if (!foregroundDetectionNeeded(hiddenApps, logEnabled)) {
            foregroundJob?.cancel()
            foregroundJob = null
            ForegroundAppState.reset()
            return
        }
        if (foregroundJob?.isActive == true) return
        // 缓存版：未授权时这个前置检查会每次都白跑一次 AppOps Binder（见方法注释）
        if (!ForegroundAppDetector.usageStatsGrantedCached(this)) return
        foregroundJob = scope.launch {
            ForegroundAppDetector.pollLoop(this@LyricOverlayService) { pkg ->
                // 只在「调试已解锁 且 记录开关打开」时写盘：关掉调试即停，别后台偷偷记录
                val prefs = Prefs(this@LyricOverlayService)
                if (foregroundRecordingActive(prefs.debugUnlocked, prefs.foregroundLogEnabled)) {
                    ForegroundAppLog.append(this@LyricOverlayService, pkg, ForegroundAppLog.labelOf(this@LyricOverlayService, pkg))
                }
            }
        }
    }

    /**
     * 订阅各路状态并逐帧重算窗口外观与可见性。
     * 实际接线已抽到 [OverlayStateBinder]，服务只负责窗口生命周期。
     */
    private fun observeState() = stateBinder.observe()

    /**
     * 应用外观配置里「和上一次不同才动手」的那几项。
     *
     * 每帧调用，所以每一步都要先和自己记的值比一次——不然每帧重建
     * `GradientDrawable` 会造成无谓的分配与重排。
     */
    private fun revokeIfPermissionLost(): Boolean {
        if (canDraw()) return false
        detachHandles()
        detachWindow()
        LyricOverlayBridge.report(
            LyricOverlayBus.Status.FAILED,
            AppStrings.s(R.string.los_no_overlay_perm).ifEmpty { "未获得「出现在其他应用上」权限" },
        )
        stopSelf()
        return true
    }

    override fun applyAppearance(prefs: Prefs) {
        if (revokeIfPermissionLost()) return
        // 360 全景属性轮询（v1.4.0）：放在最前，显示切换重建也照常启停，
        // 否则换输出屏时会漏掉一次开关状态同步。
        syncPanoTracking(prefs.lyricOverlayHideWhenPano)
        // v1.2.52：输出屏幕换了。WindowManager 绑在 Display 上，改 params 没用，
        // 只能整窗重建一次，本次直接返回（重建后由 bumpAppearance 再走一遍这里）。
        // 兜底进来时窗口没挂着也没关系：重建里的 detach 是空操作，最后会按新屏重新挂。
        if (attachedDisplayId != prefs.lyricOverlayDisplayId) {
            rebuildWindowsForDisplay()
            return
        }
        val tv = lyricView ?: return

        // 记下这一帧用的是白天还是夜间那套；系统明暗变化时靠它判断「要不要重绘」
        appliedStyleDark = prefs.overlayStyleIsDark()

        // v1.2.0：侧钮随「车载模式 / 开关」变化实时增删 ——
        // 用户切到手机模式或关掉开关时不能留三颗钮飘在桌面上。
        syncHandlesVisibility()

        // 底板透明度变了就重算一次文字的「可读性包」：不透明度 0 = 无底板，文字直接
        // 压在任何画面上，必须有更硬的描边，否则浅色文字落在浅色地图 / 泊车画面上
        // 就是一片糊（v1.1.25）。v1.1.51 起背景只有「颜色 + 不透明度」一套语义。
        // v1.1.52：描边宽度 / 颜色开放为设置项（0 = 自动），一并纳入「变了才重算」。
        val backdropNow = OverlayBackground.legibilityKey(prefs.lyricOverlayBgAlphaPercent)
        val strokeKey = (if (prefs.lyricOverlayStrokeEnabled) 1 else 0) * 131 +
            prefs.lyricOverlayStrokeWidthDp * 31 +
            (prefs.lyricOverlayStrokeColor and 0x00FFFFFF)
        if (appliedLegibility != backdropNow || appliedStrokeKey != strokeKey) {
            appliedLegibility = backdropNow
            appliedStrokeKey = strokeKey
            applyTextLegibility(tv, backdropNow, prefs)
        }

        // 全屏高度（v1.1.19）：窗口尺寸与位置改由屏幕决定，宽度百分比与行数两项
        // 在这个模式下不生效（值仍留在 Prefs 里，关掉全屏后照旧恢复）。
        val fullHeight = prefs.lyricOverlayFullHeight
        val fullFlag = if (fullHeight) 1 else 0
        if (appliedFullHeight != fullFlag) {
            appliedFullHeight = fullFlag
            applyFullHeightChrome(fullHeight)
        }

        // 尺寸（宽 + 高）与位置：两种形态各一套值，统一走 frameFor（v1.1.48）。
        // 尺寸一变必须重摆位置 —— 可移动余量是「屏幕 − 窗口」，窗口变大余量变小。
        // 拖动期间（editing）不按落盘值重摆：此刻位置只在内存里，
        // 一旦按旧 Prefs 重算，手指还按着窗口就跳回去了。
        if (fullHeight) {
            val changed = appliedFullWidthPercent != prefs.lyricOverlayFullWidthPercent ||
                appliedFullHeightPercent != prefs.lyricOverlayFullHeightPercent ||
                (!editing && appliedFullOffsetPercent != prefs.lyricOverlayFullOffsetPercent) ||
                (!editing && appliedFullYPercent != prefs.lyricOverlayFullYPercent)
            if (changed) applyFullHeightChrome(true)
        } else {
            val changed = appliedWidthPercent != prefs.lyricOverlayWidthPercent ||
                appliedBoxHeightPercent != prefs.lyricOverlayBoxHeightPercent ||
                (!editing && appliedXPct != prefs.lyricOverlayXPercent) ||
                (!editing && appliedYPct != prefs.lyricOverlayYPercent)
            if (changed) applyStripChrome()
        }

        // 背景（颜色 / 不透明度 / 自定义开关）：三项合成一个键，任一变化就重刷底板。
        // 不这样做的话，调色板上改颜色、改不透明度都要等下一次窗口重建才生效。
        val bgKey = backgroundKey(prefs)
        if (appliedBgKey != bgKey) {
            appliedBgKey = bgKey
            refreshModeChrome()
        }

        // 正文色落到 TextView 上就够了 —— 整窗只有这一种颜色，主角与上下句靠
        // 明暗 / 字重区分（v1.1.8 移除逐字染色后不再有「已唱色」）。
        val textColor = prefs.lyricOverlayTextColor
        if (appliedTextColor != textColor) {
            appliedTextColor = textColor
            tv.setTextColor(textColor)
            // 标题颜色不再跟着这里走：标题可能自选了颜色（v1.2.54），
            // 由 applyTitleStyle 统一决定「跟随正文色」还是「用自选色」
        }

        val textSp = prefs.lyricOverlayTextSp
        if (appliedTextSp != textSp) {
            appliedTextSp = textSp
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp.toFloat())
            // 这里不再设 maxWidth：宽度已由窗口（屏宽 × 百分比）统一控制，
            // 两处都限宽只会让「调了没反应」变得难以解释。
        }

        // 歌名 / 歌手两行小字：v1.2.54 起是**独立磅值**，不再跟正文的百分比联动
        val titleSp = prefs.lyricOverlayTitleSp
        if (appliedTitleSp != titleSp) {
            appliedTitleSp = titleSp
            titleView?.setTextSize(TypedValue.COMPLEX_UNIT_SP, titleSp.toFloat())
        }

        // 标题块的位置 / 对齐 / 颜色 / 描边（v1.2.54）：四项合成一次比对，
        // 位置变了会动视图下标，颜色变了只改字色，描边变了只改 shadowLayer。
        applyTitleStyle(prefs)

        // 行数变了窗口高度就变了，夹取上限（屏高 − 窗高）跟着变。
        // 必须等一帧、让布局先量出新高度，否则拿到的是旧高度。
        val lines = prefs.lyricOverlayLines
        if (appliedLines != lines) {
            appliedLines = lines
            // 全屏模式下行数按面板高度自适应，用户那一档不生效，自然也不需要重摆
            if (!fullHeight) container?.post { if (!editing) applyPosition() }
        }

        // v1.1.52：单条形态的行距开放为设置项。全屏形态的行距由
        // [OverlayAppearance.fullHeightLineSpacing] 固定给（播放页同款），不吃这个值。
        val lineSpacingDp = prefs.lyricOverlayLineSpacingDp
        if (appliedLineSpacingDp != lineSpacingDp) {
            appliedLineSpacingDp = lineSpacingDp
            if (!fullHeight) {
                tv.setLineSpacing(dp(lineSpacingDp).toFloat(), 1f)
                renderDeduper.clear()
                // 行距变了行高就变：固定高度 + 行数自动的窗口行数会跟着变，
                // 交一帧布局量完再重摆一次
                container?.post { if (!editing) applyPosition() }
            }
        }

        val bgAlpha = prefs.lyricOverlayBgAlphaPercent
        val pauseMode = prefs.lyricOverlayPauseMode
        if (appliedBgAlpha != bgAlpha || appliedPauseMode != pauseMode) {
            appliedBgAlpha = bgAlpha
            appliedPauseMode = pauseMode
            refreshModeChrome()
        }

        // 对齐方式现在**只管文字在窗口内部怎么排**（2026-10-16 用户拍板）；
        // 窗口在屏幕上的位置完全由拖动决定（applyPosition 读 savedX/savedY），
        // 所以这里只改 tv.gravity，绝不能顺手重摆窗口 —— 否则用户拖好的位置
        // 会在切换对齐档位时被悄悄拉回去。
        val align = prefs.lyricOverlayAlign
        if (appliedAlign != align) {
            appliedAlign = align
            tv.gravity = OverlayAppearance.alignGravity(align)
            // 标题的对齐自 v1.2.54 起是独立设置（可居中 / 居左 / 居右），
            // 不再跟着歌词一起变 —— 见 applyTitleStyle
        }
    }

    /**
     * 标题块的样式与位置（v1.2.54）。
     *
     * 为什么标题能单独描边、歌词不能：投影是 `TextView` 级的（`setShadowLayer`），
     * `Spannable` 里改不了每一行的描边。标题是独立 `TextView`，所以四件事
     * （位置 / 对齐 / 颜色 / 描边）都能与歌词解耦。
     *
     * 位置 = 视图在 `LinearLayout` 里的下标：0 在歌词上方、1 在下方。
     * 换位置时**先摘再插**，顺手把上下内边距对调，否则标题贴在底边时会顶出一条空隙。
     */
    internal fun applyTitleStyle(prefs: Prefs, force: Boolean = false) {
        val tv = titleView ?: return
        val pos = prefs.lyricOverlayTitlePos
        val align = prefs.lyricOverlayTitleAlign
        // 0 = 跟随歌词文字色（压到 78%）；自选色时原样使用
        val color = prefs.lyricOverlayTitleColor.takeIf { it != 0 }
            ?: OverlayTextStyler.withAlpha(prefs.lyricOverlayTextColor, OverlayAppearance.TITLE_FOLLOW_ALPHA)
        val strokeKey = (if (prefs.lyricOverlayTitleStrokeEnabled) 1 else 0) * 131 +
            prefs.lyricOverlayTitleStrokeWidthDp * 31 +
            (prefs.lyricOverlayTitleStrokeColor and 0x00FFFFFF)
        if (!force &&
            appliedTitlePos == pos &&
            appliedTitleAlign == align &&
            appliedTitleColor == color &&
            appliedTitleStrokeKey == strokeKey
        ) {
            return
        }
        val posChanged = appliedTitlePos != pos || force
        appliedTitlePos = pos
        appliedTitleAlign = align
        appliedTitleColor = color
        appliedTitleStrokeKey = strokeKey

        tv.setTextColor(color)
        tv.gravity = OverlayAppearance.alignGravity3(align)
        if (posChanged) {
            val column = contentColumn as? android.widget.LinearLayout
            if (column != null) {
                val target = if (pos == 0) 0 else 1
                if (column.indexOfChild(tv) != target) {
                    column.removeView(tv)
                    column.addView(
                        tv,
                        target.coerceAtMost(column.childCount),
                        android.widget.LinearLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                        ),
                    )
                }
            }
            // 贴底时把内边距对调：上方不留 8dp，下方补 8dp
            if (pos == 0) {
                tv.setPadding(dp(18), dp(8), dp(18), 0)
            } else {
                tv.setPadding(dp(18), 0, dp(18), dp(8))
            }
        }
        if (prefs.lyricOverlayTitleStrokeEnabled) {
            tv.setShadowLayer(
                dp(prefs.lyricOverlayTitleStrokeWidthDp).toFloat(),
                0f,
                0f,
                // alpha=255 的描边色会让阴影跟随文字 paint 的 alpha；标题默认 78% 透明，
                // 描边会跟着淡。降到 254 与文字解耦，见 OverlayAppearance.shadowSafeStrokeColor
                OverlayAppearance.shadowSafeStrokeColor(prefs.lyricOverlayTitleStrokeColor),
            )
        } else {
            tv.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        }
    }

    /**
     * 文字的可读性「包」（v1.1.25）。
     *
     * 为什么需要：选「无底板」时文字直接压在车机画面上 —— 泊车影像、浅色地图、
     * 白底导航路口图都会把浅色歌词吃掉，真机反馈就是「无底板时歌词模糊」。
     * 模糊的观感其实来自两件事叠加：
     *  1. 投影半径 3dp + 下移 1dp 是个「柔光」，浅色字 + 柔光在浅底上边界全糊；
     *  2. 上下句只有 42% 不透明度，压暗之后在浅底上直接看不见。
     *
     * 处理：无底板时改成**零位移 + 更紧的深色描边**（边界立刻变硬），
     * 有底板时保持原来的柔光（底板已经给了对比度，再加深会显脏）。
     */
    private fun applyTextLegibility(tv: TextView, backdrop: Int, prefs: Prefs) {
        // v1.2.53：描边总开关。关掉时**连可读性阴影都不画** —— 用户要的「只有歌词」
        // 就是字直接压在画面上，任何一圈描边都会让「透明底板」看起来还是有框。
        // 代价是浅色字落在浅色画面上会糊，这是用户显式选择的取舍。
        if (!prefs.lyricOverlayStrokeEnabled) {
            tv.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
            renderDeduper.clear()
            return
        }
        // v1.1.52：用户手动设了描边宽度就完全交给它 —— 零位移的实色投影围一圈
        // 就是描边（TextView 没有原生描边，投影是唯一不引自定义 View 的画法）；
        // 0 = 自动：无底板换硬描边、有底板保持柔光。
        val manualStroke = prefs.lyricOverlayStrokeWidthDp
        if (manualStroke > 0) {
            tv.setShadowLayer(
                dp(manualStroke).toFloat(),
                0f,
                0f,
                // 逐字未唱段 / 压暗上下文带 alpha：纯黑描边色会跟着一起变淡，
                // 当前行看起来就「没描边」。254 与文字 alpha 解耦，见 OverlayAppearance
                OverlayAppearance.shadowSafeStrokeColor(prefs.lyricOverlayStrokeColor),
            )
        } else {
            val shadow = OverlayAppearance.shadowFor(backdrop)
            // 无底板时半径取 2dp：远小于字重，只加粗边缘而不会糊掉笔画之间的空隙
            tv.setShadowLayer(
                dp(shadow.radiusDp).toFloat(),
                0f,
                dp(shadow.offsetYDp).toFloat(),
                OverlayAppearance.shadowSafeStrokeColor(Color.argb(shadow.colorAlpha, 0, 0, 0)),
            )
        }
        // 描边变了必须重画：span 里的颜色没变，但字形渲染变了
        renderDeduper.clear()
    }

    /**
     * 应用「全屏高度」模式的窗口外形（v1.1.19 / v1.1.20）。
     *
     * 全屏 = 宽度按设置（默认整屏）+ 高度 = 屏高 − 底部 56dp（让开车机 Dock）+
     * 纵向贴顶 + 横向按「余量百分比」取位；文字改走 11 行排版（行距放大），
     * 由 [OverlayTextStyler.build] 的 full 分支负责角色样式。
     *
     * 关掉时把外形完整还原：宽度回到百分比、高度回到 WRAP_CONTENT、行距复原，
     * 再重摆一次位置。**必须把 appliedWidthPercent 置回 -1** —— 否则宽度分支
     * 以为「这个百分比已经应用过」，还原后窗口会卡在全屏宽度上。
     *
     * 宽度 / 水平位置都在这里落定，设置页滑块改一下就能实时看到窗口变化。
     */
    internal fun applyFullHeightChrome(full: Boolean) {
        if (collapsed) return
        val p = layoutParams ?: return
        val tv = lyricView ?: return
        val prefs = Prefs(this)
        val (screenW, screenH) = screenSize()
        val frame = frameFor(prefs, screenW, screenH)
        p.width = frame.width
        p.height = if (frame.autoHeight) WindowManager.LayoutParams.WRAP_CONTENT else frame.height
        // 拖动中只改尺寸、不抢位置：用户正按着窗口，重算 x/y 会让它跳一下
        if (!editing) {
            p.x = frame.x
            p.y = frame.y
        }
        p.gravity = Gravity.TOP or Gravity.START
        // 记下「已经用到哪一档」，否则 applyAppearance 每帧都会认为尺寸变了，
        // 于是每帧 updateViewLayout，屏幕上表现为歌词不停轻微抖动
        appliedFullWidthPercent = prefs.lyricOverlayFullWidthPercent
        appliedFullOffsetPercent = prefs.lyricOverlayFullOffsetPercent
        appliedFullHeightPercent = prefs.lyricOverlayFullHeightPercent
        appliedFullYPercent = prefs.lyricOverlayFullYPercent
        appliedWidthPercent = prefs.lyricOverlayWidthPercent
        appliedBoxHeightPercent = prefs.lyricOverlayBoxHeightPercent
        appliedXPct = prefs.lyricOverlayXPercent
        appliedYPct = prefs.lyricOverlayYPercent

        if (full) {
            val (lsExtra, lsMult) = OverlayAppearance.fullHeightLineSpacing()
            tv.setLineSpacing(dp(lsExtra).toFloat(), lsMult)
        } else {
            // v1.1.52：单条行距开放为设置项；全屏形态保持播放页同款固定行距
            tv.setLineSpacing(dp(prefs.lyricOverlayLineSpacingDp).toFloat(), 1f)
        }
        // 排版模式变了，旧的 span 签名作废，下一帧必须重画
        renderDeduper.clear()
        runCatching { windowManager?.updateViewLayout(container, p) }
        refreshModeChrome()
        container?.post {
            updateGeometryReport()
            updateHandlesPosition()
        }
    }

    /**
     * 单条形态的尺寸 / 位置应用（v1.1.48）。
     *
     * 与全屏那个方法分开，是因为两者「谁来决定高度」不同：单条可以是「自动高度」，
     * 交给 `WRAP_CONTENT`，此时 [OverlayFrame.Frame.height] 只是测量值，不能写进
     * layoutParams —— 写进去窗口就再也不会随行数变了。
     */
    private fun applyStripChrome() {
        if (collapsed) return
        val p = layoutParams ?: return
        val prefs = Prefs(this)
        val (screenW, screenH) = screenSize()
        // 迁移旧像素坐标（只发生一次）
        effectiveXPercent(prefs, screenW)
        effectiveYPercent(prefs, screenW, screenH)
        val frame = frameFor(prefs, screenW, screenH)
        p.width = frame.width
        p.height = if (frame.autoHeight) WindowManager.LayoutParams.WRAP_CONTENT else frame.height
        if (!editing) {
            p.x = frame.x
            p.y = frame.y
        }
        p.gravity = Gravity.TOP or Gravity.START
        appliedWidthPercent = prefs.lyricOverlayWidthPercent
        appliedBoxHeightPercent = prefs.lyricOverlayBoxHeightPercent
        appliedXPct = prefs.lyricOverlayXPercent
        appliedYPct = prefs.lyricOverlayYPercent
        runCatching { windowManager?.updateViewLayout(container, p) }
        // 尺寸变了，夹取上限跟着变：等一帧让布局量完再摆一次
        container?.post {
            applyPosition()
            updateHandlesPosition()
        }
    }

    /**
     * 顶部「歌名 / 歌手」两行小字的内容与显隐（v1.1.15）。
     *
     * 两个字段各自可能为空：歌名必有，歌手可能拿不到（`<unknown>` 已被上游清成空串）。
     * 只有一行时就显示一行，不硬凑。
     */
    override fun applyTitle(content: LyricOverlayBus.Content, prefs: Prefs): Boolean {
        val tv = titleView ?: return false
        val text = if (prefs.lyricOverlayShowTitle) {
            // v1.1.52：标题内容可选 —— 只歌名 / 只歌手 / 两者（默认）/ 单行「歌名 - 歌手」。
            // 歌手拿不到时（`<unknown>` 已被上游清成空串）按模式各自兜底（见 [OverlayTitleFormat]）。
            OverlayTitleFormat.format(prefs.lyricOverlayTitleMode, content.title, content.artist)
        } else {
            ""
        }
        if (text.isEmpty()) {
            if (tv.visibility == View.GONE) return false
            tv.visibility = View.GONE
            return true
        }
        var changed = false
        if (tv.text.toString() != text) {
            tv.text = text
            changed = true
        }
        if (tv.visibility != View.VISIBLE) {
            tv.visibility = View.VISIBLE
            changed = true
        }
        return changed
    }

    /**
     * 把组装好的几行画到 [TextView] 上。
     *
     * 三种角色的样式只在这里定义：
     *  - 主角：最亮（默认白，即 [Prefs.lyricOverlayTextColor]）；
     *  - 配角（上下句、间奏时的主角）：压暗；
     *  - 双语副行：压暗 + 小一号。
     *
     * 行切换时做一次短促的淡入淡出——长句之间硬切会有「跳一下」的突兀感。
     * 动画期间不再手动改 alpha（[fading] 挡住），否则两处会互相打架。
     */
    override fun renderLines(
        tv: TextView,
        lines: List<OverlayTextComposer.StyledLine>,
        opaque: Boolean,
        fullHeight: Boolean,
    ): Boolean {
        val targetAlpha = OverlayAppearance.targetAlpha(opaque)
        // 样式需要的两个输入在服务侧现读：正文色用「已应用值」兜底用户最新设置，
        // 是否有底板决定配角/译文的压暗程度。
        val baseColor = if (appliedTextColor != COLOR_NOT_APPLIED) {
            appliedTextColor
        } else {
            Prefs(this).lyricOverlayTextColor
        }
        val renderPrefs = Prefs(this)
        val noBackdrop = OverlayBackground.legibilityKey(renderPrefs.lyricOverlayBgAlphaPercent) ==
            OverlayAppearance.BACKDROP_NONE
        // 先算去重键：字/角色/样式入参都没变就跳过 Spanned 与 setText（进度 tick 解耦刷字）。
        val renderKey = OverlayRenderKey.build(
            lines = lines,
            fullHeight = fullHeight,
            opaque = opaque,
            baseColor = baseColor,
            noBackdrop = noBackdrop,
            currentColor = renderPrefs.lyricOverlayCurrentColor,
            dimPercent = renderPrefs.lyricOverlayDimPercent,
            textSp = renderPrefs.lyricOverlayTextSp,
            currentSp = renderPrefs.lyricOverlayCurrentSp,
            contextSp = renderPrefs.lyricOverlayContextSp,
            contextColor = renderPrefs.lyricOverlayContextColor,
        )
        if (!renderDeduper.begin(renderKey)) {
            if (!fading && tv.alpha != targetAlpha) {
                // 暂停 / 恢复：只改透明度，不动文字
                cancelLyricAnimator(tv)
                tv.alpha = targetAlpha
            }
            return false
        }

        // 缓存本次要画的行，供 60ms 逐字通道只重建字色 span
        lastRenderedLines = lines
        lastRenderedFullHeight = fullHeight

        val spanned = OverlayTextStyler.build(
            lines,
            fullHeight,
            baseColor,
            noBackdrop,
            currentColor = renderPrefs.lyricOverlayCurrentColor,
            dimPercent = renderPrefs.lyricOverlayDimPercent,
            textSp = renderPrefs.lyricOverlayTextSp,
            currentSp = renderPrefs.lyricOverlayCurrentSp,
            contextSp = renderPrefs.lyricOverlayContextSp,
            contextColor = renderPrefs.lyricOverlayContextColor,
        )
        val sameText = tv.text.toString() == spanned.toString()

        // v1.1.52：换行动画时长开放为设置项。淡出按 9/16 比例给（旧版 160/90 的关系），
        // 淡入即用户设的值；0 = 关动画，直接切。
        val fadeInMs = renderPrefs.lyricOverlayFadeMs.toLong()
        val fadeOutMs = fadeInMs * 9L / 16L

        if (!sameText) {
            cancelLyricAnimator(tv)
            if (fadeInMs <= 0L) {
                // 动画关掉：直接换字，别再走 animate 链
                tv.text = spanned
                tv.alpha = targetAlpha
            } else if (container?.visibility == View.VISIBLE) {
                fading = true
                tv.animate()
                    .alpha(0f)
                    .setDuration(fadeOutMs)
                    .setListener(
                        object : android.animation.AnimatorListenerAdapter() {
                            private var cancelled = false

                            override fun onAnimationCancel(animation: android.animation.Animator) {
                                cancelled = true
                                fading = false
                                tv.animate().setListener(null)
                            }

                            override fun onAnimationEnd(animation: android.animation.Animator) {
                                tv.animate().setListener(null)
                                if (cancelled || !fading || lyricView !== tv) {
                                    fading = false
                                    return
                                }
                                tv.text = spanned
                                tv.animate()
                                    .alpha(targetAlpha)
                                    .setDuration(fadeInMs)
                                    .setListener(
                                        object : android.animation.AnimatorListenerAdapter() {
                                            override fun onAnimationCancel(anim: android.animation.Animator) {
                                                fading = false
                                                tv.animate().setListener(null)
                                            }

                                            override fun onAnimationEnd(anim: android.animation.Animator) {
                                                fading = false
                                                tv.animate().setListener(null)
                                            }
                                        },
                                    )
                                    .start()
                            }
                        },
                    )
                    .start()
            } else {
                tv.text = spanned
                tv.alpha = targetAlpha
            }
        } else {
            // 文字相同、角色或样式变了：直接换 span，不做淡入淡出
            // （同一句歌词在间奏 ⇄ 演唱之间来回时，闪烁比硬切更刺眼）
            cancelLyricAnimator(tv)
            tv.text = spanned
            tv.alpha = targetAlpha
        }
        return true
    }

    private fun cancelLyricAnimator(tv: TextView) {
        tv.animate().setListener(null)
        tv.animate().cancel()
        fading = false
    }

    /**
     * 逐字轻量重绘（60ms，由 [OverlayStateBinder] 的独立时钟驱动）。
     *
     * 只重建「字色」span 并直接 setText —— 不走过淡入淡出、不碰 renderDeduper、
     * 不重新 compose 行。当前行没有字轴时直接返回 false（一个 span 都不分配）。
     * 文案本身不变（`tv.text.toString()` 相同），所以不会触发折行 / 测量。
     */
    override fun renderWordSpan(progressMs: Long): Boolean {
        val tv = lyricView ?: return false
        val lines = lastRenderedLines
        // 只有当前行带字轴时才值得重绘（其余情况 60ms 空转，零分配）
        if (lines.none { it.words?.isNotEmpty() == true }) return false
        val prefs = Prefs(this)
        val baseColor = if (appliedTextColor != COLOR_NOT_APPLIED) {
            appliedTextColor
        } else {
            prefs.lyricOverlayTextColor
        }
        val noBackdrop = OverlayBackground.legibilityKey(prefs.lyricOverlayBgAlphaPercent) ==
            OverlayAppearance.BACKDROP_NONE
        val spanned = OverlayTextStyler.build(
            lines,
            lastRenderedFullHeight,
            baseColor,
            noBackdrop,
            currentColor = prefs.lyricOverlayCurrentColor,
            dimPercent = prefs.lyricOverlayDimPercent,
            textSp = prefs.lyricOverlayTextSp,
            currentSp = prefs.lyricOverlayCurrentSp,
            contextSp = prefs.lyricOverlayContextSp,
            contextColor = prefs.lyricOverlayContextColor,
            wordByWord = true,
            progressMs = progressMs,
            wordSungColor = prefs.wordSungColor,
            wordUnsungAlpha = prefs.wordUnsungAlpha,
        )
        // 文案未变（只有 span 变）：直接 setText，避免 animate 链与去重；
        // setText 同字符串时 TextView 不会重新测量，成本只是重建 span 对象。
        tv.setText(spanned, TextView.BufferType.SPANNABLE)
        return true
    }

    /**
     * 把「该不该显示」落到 View 上。
     *
     * 与前台 / 灭屏两件事统一在这里判定：窗口在灭屏时依旧会被系统合成，
     * 看不见还继续画是纯浪费——车机导航整段灭屏时这点电费是要省的。
     */
    override fun applyVisibility() {
        if (revokeIfPermissionLost()) return
        val box = container ?: return
        // 调用次数与真正改动次数分开记；v1.2.42 起：未改显隐时不再刷无障碍 /
        // 重算侧钮坐标（那两步各带跨进程 / updateViewLayout，歌词推进时无意义）。
        OverlayMetrics.onVisibilityApply()
        val show = desiredVisible && screenInteractive
        val target = if (show) View.VISIBLE else View.INVISIBLE
        var changed = false
        if (box.visibility != target) {
            box.visibility = target
            changed = true
        }
        // v1.1.91：收起钮跟着一起进出 —— 歌词都不显示了，单独飘一个钮只会让人困惑
        collapseHandleView?.let { if (it.visibility != target) { it.visibility = target; changed = true } }
        playHandleView?.let { if (it.visibility != target) { it.visibility = target; changed = true } }
        pauseHandleView?.let { if (it.visibility != target) { it.visibility = target; changed = true } }
        if (changed) OverlayMetrics.onVisibilityChanged()
        windowVisible = show
        // 仅在「本次真变成显示」时补刷侧钮坐标；随 applyPosition() 走，不必每句歌词重算。
        if (changed && show) {
            updateHandlesPosition()
        }
    }

    /**
     * 给「调整位置」装上超时。
     *
     * 调整态窗口是**吃触摸**的：用户拖完忘了点「完成调整」就退到桌面的话，
     * 屏幕上会留一条挡操作的横条，而且桌面上的点击落在哪儿都说不清。
     * 服务只能判定「该收了」，状态归播放域所有，所以发一条请求让它来收。
     */
    override fun armEditingTimeout() {
        editingTimeoutJob?.cancel()
        editingTimeoutJob = scope.launch {
            delay(EDITING_TIMEOUT_MS)
            if (editing) LyricOverlayBus.requestExitEditing()
        }
    }

    /**
     * 按当前模式刷新窗口的触摸能力与外观。
     *
     * 这是「锁定后点击穿透」的落点：编辑态摘掉 `FLAG_NOT_TOUCHABLE` 变成可拖，
     * 退出编辑态加回去，窗口重新变成完全穿透。
     */
    override fun prefs(): Prefs = Prefs(this@LyricOverlayService)

    override fun cancelEditingTimeout() {
        editingTimeoutJob?.cancel()
    }

    override fun refreshModeChrome() {
        val p = layoutParams ?: return
        val box = container ?: return

        // 编辑态两种形态都吃触摸 —— 全屏歌词也要能左右拖（v1.1.20）。
        // ⚠️ 全屏（尤其宽度 100%）吃触摸时整块屏都点不动，所以退出编辑有三条路：
        // 设置页的「完成调整」、双击浮层、60 秒无操作自动锁定（[armEditingTimeout]）。
        // 少任何一条都会变成「拖完回不到桌面」。
        val fullHeight = Prefs(this).lyricOverlayFullHeight
        val editable = editing
        p.flags = if (editable) {
            baseFlags()
        } else {
            baseFlags() or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        runCatching { windowManager?.updateViewLayout(box, p) }

        // 底板三档：0 无 / 1 半透明（默认）/ 2 实底。
        // 默认给底板而不是「纯白字 + 投影」：后者在亮色壁纸上被真机证实过看不清
        // （投影半径按像素算，高密度屏上几乎等于没有），这是踩过的坑，不是审美偏好。
        // 编辑态无论如何都有底 + 蓝描边：此刻用户需要看清「这块能拖」的边界。
        // （GradientDrawable 不支持声明式虚线间隔，圆角实线框已足够表达「可拖」）
        // 背景色（v1.1.51）：只有「颜色 + 不透明度」一套，0% 即无底板。
        // 取色逻辑在 OverlayBackground 里（纯函数，单测覆盖）。
        val chromePrefs = Prefs(this)
        val bgColor = OverlayBackground.resolve(
            chromePrefs.lyricOverlayBgColor,
            chromePrefs.lyricOverlayBgAlphaPercent,
        )
        // 全屏模式铺满整屏，圆角会在四角露出桌面，看着像渲染错误 —— 直角处理。
        // v1.1.52：单条形态的圆角开放为设置项（0 = 直角）。
        val corner = if (fullHeight) {
            0f
        } else {
            dp(chromePrefs.lyricOverlayCornerRadiusDp).toFloat()
        }
        // v1.1.52：底板边框开放为设置项（0 = 不画）。编辑态保留自己的蓝描边，
        // 不吃这个值 —— 那一圈线的语义是「这块能拖」。
        val borderWidthDp = chromePrefs.lyricOverlayBorderWidthDp
        val borderColor = chromePrefs.lyricOverlayBorderColor
        box.background = when {
            editable -> GradientDrawable().apply {
                setColor(EDIT_BACKDROP_COLOR)
                setStroke(dp(if (fullHeight) 3 else 2), EDIT_STROKE_COLOR)
                cornerRadius = corner
            }
            bgColor == null -> null
            else -> GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = corner
                if (borderWidthDp > 0) setStroke(dp(borderWidthDp), borderColor)
            }
        }
        appliedBgKey = backgroundKey(chromePrefs)
    }

    /**
     * 背景配置的「去重键」：颜色 + 不透明度（v1.1.51 起就这两项决定最终颜色）。
     *
     * v1.1.52：圆角 / 边框宽度 / 边框颜色也画在底板上，一并入键 ——
     * 不这样的话改圆角要等下一次背景变化才重刷。
     *
     * 用 Int 拼而不是字符串：每帧都要比一次，字符串拼接近乎白给 GC 找事。
     */
    private fun backgroundKey(prefs: Prefs): Int {
        var key = prefs.lyricOverlayBgAlphaPercent.coerceIn(0, 100)
        key = key * 31 + (prefs.lyricOverlayBgColor and 0x00FFFFFF)
        key = key * 31 + prefs.lyricOverlayCornerRadiusDp.coerceIn(0, 28)
        key = key * 31 + prefs.lyricOverlayBorderWidthDp.coerceIn(0, 4)
        key = key * 31 + (prefs.lyricOverlayBorderColor and 0x00FFFFFF)
        return key
    }

    private fun canDraw(): Boolean = canDrawOverlay(this)

    /**
     * dp → 像素。
     *
     * v1.2.52：输出到副屏时按**那块屏**的密度换算。用本服务 `resources`（主屏密度）
     * 的话，中控 1080p（density 2.0）+ 头枕屏 720p（density 1.5）这种组合下，
     * 副屏上的字号、内边距、侧钮大小会整体大一圈 —— 用户会说「换块屏字就变大了」。
     */
    internal fun dp(value: Int): Int {
        val density = if (displayDensity > 0f) displayDensity else resources.displayMetrics.density
        return (value * density).toInt().coerceAtLeast(1)
    }

    companion object {
        // collapse width: OverlayCollapseHelper.COLLAPSED_WIDTH_DP

        /** 通知栏「收起 / 展开」的 Intent action（v1.1.93） */
        const val ACTION_TOGGLE_COLLAPSE = "com.luckylearning.windtone.TOGGLE_OVERLAY_COLLAPSE"

        /** 复位悬浮窗位置的 Intent action（见 [resetPosition]） */
        private const val ACTION_RESET_POSITION = "com.luckylearning.windtone.RESET_OVERLAY_POSITION"

        /**
         * 服务是否活着。
         *
         * 给设置页「悬浮歌词自检」用：进程被 ROM 杀掉 / 服务自己退出的情况下，
         * 光看开关与授权是发现不了问题的——这正是"手机上没反应"最难查的一环。
         */
        @Volatile
        var serviceAlive: Boolean = false
            internal set

        /** 悬浮窗是否已挂到 WindowManager（服务活着但窗口没挂上 = 挂窗被拒） */
        @Volatile
        var windowAttached: Boolean = false
            // 写入口只在挂载/卸载两条链上（attachWindow / detachWindow，已拆到
            // `LyricOverlayWindows.kt`），扩展函数看不到 private setter，故放到 internal。
            internal set

        /**
         * 窗口的真实几何（`x=.. y=.. 尺寸 .. / 屏幕 ..`）。
         *
         * 供自检回答那个最要命的问题：**挂上了，可它到底在屏幕的哪个位置？**
         * `addView` 成功 ≠ 用户看得见——窗口被推到屏幕外时各项检查照样全绿。
         */
        @Volatile
        var windowGeometry: String = OverlayGeometryMarks.NOT_ATTACHED
            private set

        /** 窗口 View 当前是否处于 VISIBLE（前台时按设计为 false，不要据此判断故障） */
        @Volatile
        var windowVisible: Boolean = false
            private set

        /** 编辑态底板与描边：此刻要明确告诉用户「这块能拖」 */
        private val EDIT_BACKDROP_COLOR = Color.argb(150, 0, 0, 0)
        private val EDIT_STROKE_COLOR = Color.argb(220, 88, 166, 255)

        // v1.1.52：单条行距与换行动画时长开放为设置项，
        // 旧常量 STRIP_LINE_SPACING_EXTRA_DP(2) / FADE_OUT_MS(90) / FADE_IN_MS(160) 删除，
        // 出厂默认在 SettingsDefaults（OVERLAY_LINE_SPACING_DP / OVERLAY_FADE_MS）。

        /**
         * 「调整位置」多久没人动就自动锁定。
         *
         * 60 秒：足够拖到任何位置并反复微调，又不至于让用户忘了点「完成」之后
         * 长时间有一条吃触摸的横条挡在桌面上。
         */
        private const val EDITING_TIMEOUT_MS = 60_000L

        /** 是否已获得「出现在其他应用上」授权 */
        fun canDrawOverlay(context: Context): Boolean = Settings.canDrawOverlays(context)

        /**
         * 清掉存下来的坐标并让服务回到默认位置（横向水平居中 + 状态栏下方）。
         *
         * 用于「窗口被推到屏幕外，用户根本抓不到」这种死局：
         * 桌面上摸不到窗口，设置页的「调整位置」也就无从下手。
         * 横纵两个坐标都清（2026-10-16 起两轴都是拖动坐标）。
         */
        fun resetPosition(context: Context) {
            Prefs(context).apply {
                lyricOverlayX = Int.MIN_VALUE
                lyricOverlayY = Int.MIN_VALUE
                lyricOverlayXPercent = com.luckylearning.windtone.data.SettingsDefaults.OVERLAY_X_PERCENT
                lyricOverlayYPercent = com.luckylearning.windtone.data.SettingsDefaults.OVERLAY_Y_PERCENT
                lyricOverlayFullOffsetPercent = com.luckylearning.windtone.data.SettingsDefaults.OVERLAY_FULL_OFFSET_PERCENT
                lyricOverlayFullYPercent = com.luckylearning.windtone.data.SettingsDefaults.OVERLAY_FULL_Y_PERCENT
            }
            LyricOverlayBus.notifyPositionSaved()
            if (!serviceAlive) return
            val intent = Intent(context, LyricOverlayService::class.java)
                .setAction(ACTION_RESET_POSITION)
            runCatching { context.startService(intent) }
        }

        internal fun isBackgroundFgsRestriction(t: Throwable): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                t is android.app.ForegroundServiceStartNotAllowedException
            ) {
                return true
            }
            val name = t.javaClass.name
            return name.endsWith("ForegroundServiceStartNotAllowedException") ||
                name.endsWith("BackgroundServiceStartNotAllowedException")
        }

        /**
         * 按当前开关 + 授权状态同步服务的起停。
         *
         * 幂等：想开就 `startForegroundService`（已开也只是走一遍 onStartCommand），
         * 想关就 `stopService`。调用点覆盖 App 启动、开关切换、授权返回三处。
         */
        fun sync(context: Context, enabled: Boolean) {
            val intent = Intent(context, LyricOverlayService::class.java)
            if (!enabled || !canDrawOverlay(context)) {
                runCatching { context.stopService(intent) }
                LyricOverlayBus.setEditing(false)
                LyricOverlayBus.setPreview(false)
                LyricOverlayBus.clear()
                return
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (t: Throwable) {
                // Android 12+ 禁止后台应用起前台服务；若属于后台 FGS 限制，只报 IDLE（不报 FAILED），
                // 避免后台小组件/磁贴/MediaBrowser 唤醒进程时误把用户的 lyricOverlay 偏好抹成 false。
                val detail = AppStrings.s(R.string.los_start_fail, t.javaClass.simpleName, t.message ?: "")
                    .ifEmpty { "启动悬浮窗服务失败：${t.javaClass.simpleName}: ${t.message}" }
                if (isBackgroundFgsRestriction(t)) {
                    LyricOverlayBus.report(LyricOverlayBus.Status.IDLE, detail)
                    LyricOverlayBus.setPreview(false)
                } else {
                    CrashLog.record(context, "LyricOverlay", detail + "\n\n" + t.stackTraceToString())
                    LyricOverlayBus.report(LyricOverlayBus.Status.FAILED, detail)
                    runCatching { context.stopService(intent) }
                    LyricOverlayBus.setPreview(false)
                }
            }
        }
    }
}

/**
 * 悬浮歌词开关的读取入口。
 *
 * 单独抽出来是因为 [LyricOverlayService] 会脱离界面单独启动（例如系统重启后
 * 由 `START_STICKY` 拉起），此时不方便也不应该去 construct 一个完整的
 * `PlayerViewModel`，只需要直读一次 SharedPreferences。
 */
internal object OverlayPrefs {
    fun enabled(context: Context): Boolean = Prefs(context).lyricOverlay
}

/**
 * 可拖动的歌词正文视图。
 *
 * 存在的唯一理由是无障碍：`OnTouchListener` 返回 true 会**吃掉**整段触摸序列，
 * 普通 View 永远走不到 `onClick`，读屏软件也就收不到「这个元素被点击了」。
 * 按官方指引，给这类 View 重写 `performClick()`，由 [LyricOverlayService.dragListener]
 * 在单击时主动调用一次 —— 这样 TalkBack 能朗读、能激活，点击事件也不再是黑洞。
 *
 * 同时这也是 lint `ClickableViewAccessibility` 要求的形态：它检查的是
 * 「调用了 setOnTouchListener 的 View 有没有 override performClick」，
 * 光在手势回调里补 `performClick()` 调用，静态检查认不出来。
 */
internal class DragTextView(context: Context) : TextView(context) {
    override fun performClick(): Boolean = super.performClick()
}

// 以下常量原先都在 companion object 里。拆出扩展文件后，扩展函数看不到对方的
// private 常量、也不在 companion 的作用域内，于是提到包内顶层 —— 引用处仍是裸名，
// 只有真的跨文件用到时才需要 `LyricOverlayService.xxx`（见 LyricOverlayHandles）。
// 它们全是「窗口几何 / 外观缓存」的纯数值，没有任何行为。

/**
 * 「还没应用过」的哨兵，用于缓存上一次的正文色 / 已唱色。
 * 取 `Int.MIN_VALUE` —— 它是合法 `Int`，但不可能是一个正常的 ARGB 颜色。
 */
internal const val COLOR_NOT_APPLIED = Int.MIN_VALUE

/**
 * 窗口宽度的下限（dp）。
 *
 * 用户可以把宽度调到 1%，那时按屏宽算出来只有几个像素，窗口会小到完全看不见、
 * 连「拖到哪儿了」都判断不了。留一个下限，让最小档也仍然是一块看得见的字幕。
 *
 * 取 **48dp**（标准最小触控边长），而不是 80dp：下限定得越高，滑块低端
 * 那一整段就越「拖了没反应」—— 80dp 在 1080p / 3x 的机器上已经是屏宽的 22%，
 * 意味着 1%~22% 全是同一个宽度。48dp 把这段死区压到 13% 以内，
 * 同时仍然保证「调整位置」时抓得住。
 */
internal const val MIN_OVERLAY_WIDTH_DP = 48

/**
 * 默认位置：状态栏高度再往下让这么多 dp。
 *
 * 16dp 曾正好撞上荣耀/Honor 桌面顶部的「媒体胶囊」条（播放时才出现，
 * 而悬浮歌词恰恰只在播放时显示）——文字会整个叠在胶囊上看不清。
 * 64dp 实测能让开胶囊底沿；各机型可拖动微调，这里只管默认观感。
 */
internal const val TOP_OFFSET_DP = 64

/** 歌名 / 歌手最多两行（歌名 + 歌手），行数自适应时按它扣高度 */
internal const val TITLE_ROWS = 2

/**
 * 钮底片的黑色不透明度（v1.2.0：统一为深色半透明，图标白色）。
 *
 * 从"橙色 / 蓝色实心大圆"改过来：车机上那两块饱和色块很抢眼，
 * 用户明确要求照截图那种**轻描淡写**的控制键风格。
 * 0x59 ≈ 35%，压在亮画面（导航地图 / 视频）上也有足够对比。
 */
internal const val HANDLE_DISC_ALPHA = 0x59
