package com.luckylearning.windtone.overlay

import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.os.Looper
import android.os.Handler
import android.net.Uri
import android.database.ContentObserver
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.Prefs
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import com.luckylearning.windtone.ui.AppStrings

/**
 * 悬浮歌词的四颗侧钮：收起 / 打开播放页 / 播放暂停 / 无障碍快捷入口。
 *
 * 为什么要独立成文件：每颗钮都是**单独的可触摸小悬浮窗**（非编辑态歌词窗是
 * `FLAG_NOT_TOUCHABLE`，窗口内的按钮永远点不到），挂载、定位、显隐、无障碍文案
 * 四件事各写一遍，合起来 500 多行，混在服务里时很难确认「四颗钮的规则是否一致」。
 *
 * 仍然以扩展函数挂在 [LyricOverlayService] 上：视图句柄与窗口参数是服务自己持有的
 * 状态（`collapseHandleView` 等），搬成独立类只会把一份状态拆成两处。
 *
 * ⚠️ 本文件的函数是顶层扩展，所以：
 *  · `this@LyricOverlayService` 不成立 —— 需要时先 `val service = this`；
 *  · `companion object` 里的成员不在作用域内 —— 用 `LyricOverlayService.xxx` 限定。
 */

// ---------------------------------------------------------------- 收起钮（v1.1.91）

/**
 * 挂上「收起 / 展开」小圆钮（独立可触摸窗口）。
 *
 * 位置：屏幕左缘、与歌词窗垂直居中。风格刻意与歌词区区分：实心橙色圆钮 +
 * 白色方向箭头，一眼能看出「这是个能点的控件」，不会被当成歌词的一部分。
 */
/**
 * 当前配置下"应该显示哪几颗"侧钮（v1.3.0）。
 *
 * 位掩码：bit0 收起 / bit1 播放暂停 / bit2 打开播放页。
 * 只在**车载模式**且整体开关打开时才可能有钮；两者任一关掉就是 0。
 */
internal fun LyricOverlayService.desiredHandleMask(): Int {
    val prefs = Prefs(this)
    return OverlayCollapseHelper.handleMask(
        carMode = prefs.carMode,
        handlesEnabled = prefs.overlayHandles,
        collapse = prefs.overlayHandleCollapse,
        playPause = prefs.overlayHandlePlayPause,
        player = prefs.overlayHandlePlayer,
        // 三档（2026-10-31）：判据是"无障碍真的可用"，不是"系统里勾着"
        a11y = OverlayCollapseHelper.a11yHandleVisible(
            mode = prefs.overlayHandleA11yMode,
            running = A11yRuntime.running(this),
        ),
    )
}

internal fun LyricOverlayService.attachCollapseHandle() {
    if (collapseHandleView != null) return
    if (desiredHandleMask() and 1 == 0) return
    // v1.1.93：40dp 在车机上偏小（手指在颠簸中容易点到边缘外的歌词窗上），
    // 放大到 48dp；点击本身先记账 —— 「点了没反应」要能区分
    // 「没收到点击」与「收到了但没生效」，这是两种完全不同的病。
    val size = dp(48)
    val handle = TextView(this).apply {
        text = "‹"
        setTextColor(android.graphics.Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        gravity = Gravity.CENTER
        includeFontPadding = false
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        // v1.2.0：按用户给的截图统一风格 —— 深色半透明底 + 白色图标，
        // 不再用实心橙 / 蓝大圆块（在车机上"按钮特别大"的观感一半来自那个色块）
        background = handleDisc(HANDLE_DISC_ALPHA)
        contentDescription = AppStrings.s(R.string.los_cd_collapse).ifEmpty { "收起悬浮歌词" }
        elevation = dp(4).toFloat()
        setOnClickListener {
            com.luckylearning.windtone.diag.DiagLog.log("OVERLAY", "收起钮被点击")
            toggleCollapsed()
        }
    }
    val lp = WindowManager.LayoutParams(
        size,
        size,
        overlayWindowType(),
        // 必须带 FLAG_NOT_TOUCH_MODAL：缺了它这颗钮就是「模态窗口」，
        // InputDispatcher 会把落点在其矩形之外的触摸当成被遮挡而丢弃 ——
        // 车机上表现为「侧钮在时整屏点不动」。主窗的 baseFlags() 一直是有的，
        // 四颗侧钮当初漏了，v1.2.57 之前只在车机会暴露（唯一挂钮的场景）。
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = 0
        y = dp(160)
    }
    val ok = runCatching { windowManager?.addView(handle, lp) }.isSuccess
    if (!ok) {
        // 加不上就别留半套：歌词功能本身不受影响
        return
    }
    collapseHandleView = handle
    collapseHandleParams = lp
    attachPauseHandle()
    attachPlayHandle()
    container?.post { updateHandlesPosition() }
}

/**
 * 第二颗钮：打开播放页（v1.1.95）。
 *
 * 与收起钮并排放在歌词窗左侧：**蓝色圆 + 音符**，与橙色箭头一眼区分；
 * 点击走 [AppShortcut.OPEN_PLAYER] 这条既有深链（小组件也在用），
 * 不必新开一套 Intent 解析。
 */
internal fun LyricOverlayService.attachPlayHandle() {
    if (playHandleView != null) return
    if (desiredHandleMask() and 4 == 0) return
    val size = dp(48)
    val play = TextView(this).apply {
        text = "♪"
        setTextColor(android.graphics.Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        gravity = Gravity.CENTER
        includeFontPadding = false
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        background = handleDisc(HANDLE_DISC_ALPHA)
        contentDescription = AppStrings.s(R.string.los_cd_open_player).ifEmpty { "打开播放页" }
        elevation = dp(4).toFloat()
        setOnClickListener {
            com.luckylearning.windtone.diag.DiagLog.log("OVERLAY", "打开播放页按钮被点击")
            openPlayerPage()
        }
    }
    val lp = WindowManager.LayoutParams(
        size,
        size,
        overlayWindowType(),
        // 必须带 FLAG_NOT_TOUCH_MODAL：缺了它这颗钮就是「模态窗口」，
        // InputDispatcher 会把落点在其矩形之外的触摸当成被遮挡而丢弃 ——
        // 车机上表现为「侧钮在时整屏点不动」。主窗的 baseFlags() 一直是有的，
        // 四颗侧钮当初漏了，v1.2.57 之前只在车机会暴露（唯一挂钮的场景）。
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = 0
        y = dp(216)
    }
    if (!runCatching { windowManager?.addView(play, lp) }.isSuccess) return
    playHandleView = play
    playHandleParams = lp
}

/**
 * 第三颗钮：播放 / 暂停（v1.2.0）。
 *
 * 排在三颗钮的中间 —— 收起（上）/ 播放暂停（中）/ 打开播放页（下）。
 * 图标用 [PlayPauseIconView] 自绘：车机字体常把 `⏸` 这类符号裁成豆腐块。
 */
internal fun LyricOverlayService.attachPauseHandle() {
    if (pauseHandleView != null) return
    if (desiredHandleMask() and 2 == 0) return
    val size = dp(48)
    val view = PlayPauseIconView(this).apply {
        background = handleDisc(HANDLE_DISC_ALPHA)
        setPlaying(false)
        elevation = dp(4).toFloat()
        setOnClickListener {
            com.luckylearning.windtone.diag.DiagLog.log("OVERLAY", "播放/暂停按钮被点击")
            LyricOverlayBus.requestTogglePlay()
        }
    }
    val lp = WindowManager.LayoutParams(
        size,
        size,
        overlayWindowType(),
        // 必须带 FLAG_NOT_TOUCH_MODAL：缺了它这颗钮就是「模态窗口」，
        // InputDispatcher 会把落点在其矩形之外的触摸当成被遮挡而丢弃 ——
        // 车机上表现为「侧钮在时整屏点不动」。主窗的 baseFlags() 一直是有的，
        // 四颗侧钮当初漏了，v1.2.57 之前只在车机会暴露（唯一挂钮的场景）。
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = 0
        y = dp(264)
    }
    if (!runCatching { windowManager?.addView(view, lp) }.isSuccess) return
    pauseHandleView = view
    pauseHandleParams = lp
    // 状态由播放域推送（content.playing），这里只负责换图标 ——
    // 服务不判断"该不该播"，避免与播放域各算一套。
    // 必须存成 Job：detachHandles() 要能把它取消掉，否则每次重建都多留一条
    // 永不返回的 collect（见 pauseHandleJob 的注释）。
    pauseHandleJob?.cancel()
    pauseHandleJob = scope.launch {
        LyricOverlayBus.content.collect { content ->
            pauseHandleView?.setPlaying(content.playing)
        }
    }
}

/**
 * 第四颗钮：无障碍状态（对齐播放页「前台识别」）。
 *
 * 绿 = 已开，红 = 未开；点击走 [ForegroundAppDetector.openAccessibilitySettings]，
 * **不能**在进程内假开关（系统无障碍必须由用户在系统页确认）。
 */
internal fun LyricOverlayService.attachA11yHandle() {
    val service = this
    if (a11yHandleView != null) return
    if (desiredHandleMask() and 8 == 0) return
    val size = dp(48)
    val view = AccessibilityIconView(this).apply {
        background = handleDisc(HANDLE_DISC_ALPHA)
        // 绿色 = 无障碍**真的可用**（开关勾着 + 服务在案）。只看勾选会把
        // DiLink 掉线那种"看着绿的其实没工作"画成绿钮，误导比不显示更糟。
        setA11yEnabled(A11yRuntime.running(service))
        elevation = dp(4).toFloat()
        setOnClickListener {
            com.luckylearning.windtone.diag.DiagLog.log("OVERLAY", "无障碍侧钮被点击")
            openAccessibilityFromHandle()
        }
    }
    val lp = WindowManager.LayoutParams(
        size,
        size,
        overlayWindowType(),
        // 必须带 FLAG_NOT_TOUCH_MODAL：缺了它这颗钮就是「模态窗口」，
        // InputDispatcher 会把落点在其矩形之外的触摸当成被遮挡而丢弃 ——
        // 车机上表现为「侧钮在时整屏点不动」。主窗的 baseFlags() 一直是有的，
        // 四颗侧钮当初漏了，v1.2.57 之前只在车机会暴露（唯一挂钮的场景）。
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = 0
        y = dp(312)
    }
    if (!runCatching { windowManager?.addView(view, lp) }.isSuccess) return
    a11yHandleView = view
    a11yHandleParams = lp
}

/**
 * 侧钮状态轮询（2026-10-31 升级）。
 *
 * 两件事一起做：
 * 1. 颜色 —— 绿 = 真的可用，红 = 未开 / 掉了；
 * 2. 显隐 —— 「仅未运行时显示」这一档要靠它发现状态变了，然后整组重建。
 *
 * **不随无障碍钮一起生灭**：那颗钮被摘掉之后，轮询仍要跑，否则状态恢复时
 * 没人把它挂回来。只有「一颗钮都不该显示」时才停（见 [stopA11yWatch]）。
 */
internal fun LyricOverlayService.ensureA11ySettingsObserver() {
    if (a11ySettingsObserver != null) return
    val obs = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = onChange(selfChange, null)
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            // 系统改了无障碍名单：立刻刷灯 + 可能要重建「仅未运行时显示」的侧钮
            refreshA11yHandleStatus()
            if (desiredHandleMask() != appliedHandleMask) syncHandlesVisibility()
        }
    }
    runCatching {
        contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
            /* notifyForDescendants = */ false,
            obs,
        )
        a11ySettingsObserver = obs
    }
}

internal fun LyricOverlayService.clearA11ySettingsObserver() {
    val obs = a11ySettingsObserver ?: return
    runCatching { contentResolver.unregisterContentObserver(obs) }
    a11ySettingsObserver = null
}

internal fun LyricOverlayService.startA11yWatch() {
    if (a11yWatchJob?.isActive == true) return
    ensureA11ySettingsObserver()
    a11yWatchJob = scope.launch {
        while (isActive) {
            // 计时回答：慢轮询 + Secure 跨进程到底贵不贵。进 OverlayMetrics。
            val started = System.nanoTime()
            refreshA11yHandleStatus()
            if (desiredHandleMask() != appliedHandleMask) syncHandlesVisibility()
            OverlayMetrics.onA11yTick(System.nanoTime() - started)
            // v1.2.40：悬浮窗藏着的时候，这颗状态钮也跟着一起藏 —— 此刻没人看得见它，
            // 状态就算变了等下次显示时由 applyVisibility() 立刻补刷一次即可。
            // 车机上悬浮窗被导航挡住是常态，这一段能省掉大部分跨进程调用。
            delay(if (LyricOverlayService.windowVisible) A11Y_WATCH_INTERVAL_MS else A11Y_WATCH_INTERVAL_HIDDEN_MS)
        }
    }
}

/** 侧钮全关时停掉轮询，别让一个 2s 定时器白转 */
internal fun LyricOverlayService.stopA11yWatch() {
    a11yWatchJob?.cancel()
    a11yWatchJob = null
    clearA11ySettingsObserver()
}

internal fun LyricOverlayService.refreshA11yHandleStatus() {
    val view = a11yHandleView ?: return
    view.setA11yEnabled(A11yRuntime.running(this))
}

internal fun LyricOverlayService.openAccessibilityFromHandle() {
    val ok = ForegroundAppDetector.openAccessibilitySettings(this)
    if (!ok) {
        val msg = if (ForegroundAppDetector.canOpenAccessibilityPage(this)) {
            getString(R.string.player_a11y_open_failed)
        } else {
            getString(R.string.player_a11y_no_page)
        }
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show()
    } else {
        // 用户可能马上开完返回：立刻刷一次，轮询会再确认
        refreshA11yHandleStatus()
    }
}

/** 按当前模式与开关，挂上或摘掉侧钮（v1.2.0） */
internal fun LyricOverlayService.syncHandlesVisibility() {
    val mask = desiredHandleMask()
    val order = Prefs(this).overlayHandleOrder
    if (mask == appliedHandleMask && order == appliedHandleOrder) return
    // 走到这里才会真的摘了重挂（addView/removeView），是本服务里最贵的操作
    OverlayMetrics.onHandleRebuild()
    // 配置变了（整体关掉、或某颗单独关掉/打开、或上下顺序）：整组摘掉再按新配置挂，
    // 避免残留的钮与新序号错位。
    detachHandles()
    appliedHandleOrder = order
    if (mask == 0) {
        appliedHandleMask = 0
        stopA11yWatch()
        return
    }
    attachCollapseHandle()
    attachPauseHandle()
    attachPlayHandle()
    attachA11yHandle()
    appliedHandleMask = mask
    updateHandlesPosition()
    // 重建出来的 View 默认是 VISIBLE；灭屏 / 前台不该显示时要按全局开关压回去。
    applyVisibility()
    // 无障碍钮可能已经被摘掉，但"状态一变就要重新算掩码"的轮询得继续跑
    // （否则「仅未运行时显示」在修复无障碍后就再也不会自己回来）。
    startA11yWatch()
}

/** 摘掉三颗侧钮（不碰歌词窗本身） */
internal fun LyricOverlayService.detachHandles() {
    collapseHandleView?.let { runCatching { windowManager?.removeView(it) } }
    collapseHandleView = null
    collapseHandleParams = null
    playHandleView?.let { runCatching { windowManager?.removeView(it) } }
    playHandleView = null
    playHandleParams = null
    pauseHandleView?.let { runCatching { windowManager?.removeView(it) } }
    pauseHandleView = null
    pauseHandleParams = null
    // 摘钮就要摘订阅：这条协程挂在 StateFlow 上永不返回，不取消就永远留着
    pauseHandleJob?.cancel()
    pauseHandleJob = null
    // ⚠️ 这里**不取消** a11yWatch：它已经从"这颗钮的附属品"升级成
    // "侧钮状态轮询"（2026-10-31），摘钮时取消会让「仅未运行时显示」
    // 再也等不到状态变回来的那一刻。暂停由 stopA11yWatch() 单独负责。
    a11yHandleView?.let { runCatching { windowManager?.removeView(it) } }
    a11yHandleView = null
    a11yHandleParams = null
    handleAnchorY = -1
    anchorFromWindowY = Int.MIN_VALUE
    // appliedHandleMask / Order 由 syncHandlesVisibility 在重建时重写
}

/** 钮的统一底片：深色半透明圆，图标一律白色（参考截图里的控制键风格） */
internal fun LyricOverlayService.handleDisc(alpha: Int): android.graphics.drawable.GradientDrawable =
    android.graphics.drawable.GradientDrawable().apply {
        shape = android.graphics.drawable.GradientDrawable.OVAL
        setColor((alpha shl 24) or 0x000000)
        setStroke(dp(1), 0x33FFFFFF)
    }

/** 从悬浮窗拉起播放页（深链与桌面小组件共用一条通道） */
internal fun LyricOverlayService.openPlayerPage() {
    val intent = Intent(this, com.luckylearning.windtone.MainActivity::class.java).apply {
        action = com.luckylearning.windtone.ui.AppShortcut.ACTION
        putExtra(
            com.luckylearning.windtone.ui.AppShortcut.EXTRA,
            com.luckylearning.windtone.ui.AppShortcut.OPEN_PLAYER,
        )
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
    val ok = runCatching { startActivity(intent) }.isSuccess
    com.luckylearning.windtone.diag.DiagLog.log(
        "OVERLAY",
        "打开播放页：${if (ok) "成功" else "失败（后台启动被限制）"}",
    )
}

/**
 * 两颗钮的位置（v1.1.95）。
 *
 * 三条规则，都是冲着用户那句「位置不要变来变去」：
 *  1. **横坐标与收起状态无关**：展开 / 收起用同一个 x，点一下不会横跳；
 *  2. **纵坐标只在窗口顶边移动时重算**：歌词行数变化会改窗口高度，此前按高度居中
 *     导致钮上下跳；现在高度不参与，只有用户拖动窗口才跟着走；
 *  3. 两颗钮**竖排**在歌词窗左侧（收起钮在上、播放页钮在下），整体夹在屏幕内。
 */
internal fun LyricOverlayService.updateHandlesPosition() {
    val p = layoutParams ?: return
    val anyView = collapseHandleView ?: pauseHandleView ?: playHandleView ?: a11yHandleView ?: return
    val size = anyView.height.takeIf { it > 0 }
        ?: dp(OverlayCollapseHelper.DEFAULT_HANDLE_SIZE_DP)
    val gap = dp(OverlayCollapseHelper.HANDLE_GAP_DP)

    val boxH = container?.height?.takeIf { it > 0 }
        ?: p.height.takeIf { it > 0 }
        ?: dp(OverlayCollapseHelper.FALLBACK_BOX_HEIGHT_DP)
    val (screenW, screenH) = screenSize()

    val order = OverlayCollapseHelper.mergeHandleOrder(
        Prefs(this).overlayHandleOrder.split(',').map { it.trim() }.filter { it.isNotEmpty() },
    )
    val mask = desiredHandleMask()
    val kinds = OverlayCollapseHelper.visibleHandles(order, mask)
    if (kinds.isEmpty()) return

    val totalH = size * kinds.size + gap * (kinds.size - 1)
    val anchor = OverlayCollapseHelper.resolveHandleAnchor(
        windowY = p.y,
        boxHeightPx = boxH,
        totalHandlesHeightPx = totalH,
        screenH = screenH,
        currentAnchorY = handleAnchorY,
        currentAnchorFromWindowY = anchorFromWindowY,
    )
    handleAnchorY = anchor.anchorY
    anchorFromWindowY = anchor.anchorFromWindowY

    val column = OverlayCollapseHelper.handleColumn(
        windowX = p.x,
        handleSizePx = size,
        gapPx = gap,
        edgeGapPx = dp(OverlayCollapseHelper.HANDLE_EDGE_GAP_DP),
        screenW = screenW,
        anchorY = handleAnchorY,
        count = kinds.size,
    )
    kinds.forEachIndexed { index, kind ->
        val (view, params) = when (kind) {
            OverlayCollapseHelper.OverlayHandleKind.COLLAPSE ->
                collapseHandleView to collapseHandleParams
            OverlayCollapseHelper.OverlayHandleKind.PLAY_PAUSE ->
                pauseHandleView to pauseHandleParams
            OverlayCollapseHelper.OverlayHandleKind.PLAYER ->
                playHandleView to playHandleParams
            OverlayCollapseHelper.OverlayHandleKind.A11Y ->
                a11yHandleView to a11yHandleParams
        }
        if (view == null || params == null) return@forEachIndexed
        params.x = column.x
        params.y = column.ys[index]
        runCatching { windowManager?.updateViewLayout(view, params) }
    }
}

/**
 * 收起 / 展开。
 *
 * 收起 = 内容列隐藏 + 窗口宽度压到 [OverlayCollapseHelper.COLLAPSED_WIDTH_DP] + 贴左边缘，
 * 屏幕上只剩左侧一条窄窗与那个橙色钮；再点一次按 Prefs 里的位置与宽度还原。
 *
 * 收起期间 [applyPosition] / 两个 chrome 方法都会直接 return ——
 * 否则播放状态一变（每帧都会重算）就把窗口弹回展开尺寸，收起根本保持不住。
 */
internal fun LyricOverlayService.toggleCollapsed() {
    val box = container ?: return
    val p = layoutParams ?: return
    collapsed = !collapsed
    val handle = collapseHandleView as? TextView

    if (collapsed) {
        // v1.1.96: collapse geometry via OverlayCollapseHelper (unit-tested).
        contentColumn?.visibility = View.GONE
        val geo = OverlayCollapseHelper.collapsedWindow(
            measuredHeightPx = box.height,
            layoutHeightPx = p.height,
            wrapContentSentinel = WindowManager.LayoutParams.WRAP_CONTENT,
            collapsedWidthPx = dp(OverlayCollapseHelper.COLLAPSED_WIDTH_DP),
            fallbackHeightPx = dp(OverlayCollapseHelper.FALLBACK_COLLAPSE_HEIGHT_DP),
        )
        p.height = geo.heightPx
        p.width = geo.widthPx
        p.x = geo.x
        handle?.text = "›"
        handle?.contentDescription = AppStrings.s(R.string.los_cd_expand).ifEmpty { "展开悬浮歌词" }
    } else {
        contentColumn?.visibility = View.VISIBLE
        val prefs = Prefs(this)
        val (sw, sh) = screenSize()
        val frame = frameFor(prefs, sw, sh)
        p.width = frame.width
        p.height = if (frame.autoHeight) {
            WindowManager.LayoutParams.WRAP_CONTENT
        } else {
            frame.height
        }
        p.x = frame.x
        p.y = frame.y
        handle?.text = "‹"
        handle?.contentDescription = AppStrings.s(R.string.los_cd_collapse).ifEmpty { "收起悬浮歌词" }
    }

    val applied = runCatching { windowManager?.updateViewLayout(box, p) }
    // 关键：改完窗口参数再显式请求一次 layout —— 自动高度那份布局缓存不会自己失效
    runCatching {
        box.requestLayout()
        box.invalidate()
    }
    if (!collapsed) refreshModeChrome()
    updateHandlesPosition()
    com.luckylearning.windtone.diag.DiagLog.log(
        "OVERLAY",
        "收起切换：collapsed=$collapsed 参数宽=${p.width} 实际宽=${box.width} " +
            "内容=${if (contentColumn?.visibility == View.GONE) "隐藏" else "显示"} " +
            "update=${if (applied.isSuccess) "ok" else "失败:" + applied.exceptionOrNull()?.javaClass?.simpleName}",
    )
}

