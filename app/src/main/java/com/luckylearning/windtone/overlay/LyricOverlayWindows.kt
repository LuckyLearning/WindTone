package com.luckylearning.windtone.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Looper
import android.os.Handler
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.CrashLog
import com.luckylearning.windtone.diag.PerfMarks
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.data.SettingsDefaults
import com.luckylearning.windtone.ui.AppStrings

/**
 * 悬浮歌词窗口的生死：解析 WindowManager（含副屏）、挂载 / 卸载、窗口参数标志位。
 *
 * 从 2,700 行的 `LyricOverlayService` 里拆出来的第一簇。这一簇只回答「窗口怎么挂上去」，
 * 不回答「挂上去画什么」——外观、行数、显隐仍在服务里。
 *
 * 为什么是扩展函数而不是独立类：它们读写的全是 Service 自己的字段
 * （`windowManager` / `container` / `layoutParams` / `attachedDisplayId`），
 * 搬成类就得把这些状态复制一份，反而多出一份真相。目标仅是「改窗口挂载时
 * 不必在 2,700 行里翻」。
 *
 * ⚠️ 扩展函数没有类作用域标签：`this@LyricOverlayService` 在 .kt 顶层不成立，
 * 需要「在 apply 里取服务引用」的地方一律先 `val service = this`。
 */

// ------------------------------------------------------------------ 窗口

/**
 * 按设置解析「窗口该挂到哪块屏」，并顺手记下那块屏的密度与尺寸（v1.2.52）。
 *
 * 为什么返回一个 `WindowManager` 而不是直接 `addView`：本服务里所有挂窗 / 摘窗
 * 都走 `windowManager` 字段，换屏只要把这个字段换掉，其余代码一行不用改。
 *
 * 三种落空情况都**回落到主屏**，绝不留在「既没挂上也没回落」的中间态：
 *  1. 设置里存的是主屏 → 直接用系统 WM，连 DisplayManager 都不用问；
 *  2. 那块屏已经不在了（副屏拔掉 / 车机重启后 displayId 变了）→ 写回 0；
 *  3. `createDisplayContext` 抛异常（部分 ROM 限制）→ 写回 0。
 *
 * 第 2、3 种必须**写回设置**，否则每次挂窗都必然失败一次，而用户在设置页看到的是
 * 「输出屏幕：副屏」「开关：已开启」，桌面却什么都没有 —— 只能靠猜。
 */
internal fun LyricOverlayService.resolveOverlayWindowManager(): WindowManager? {
    val base = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    attachedDisplayId = 0
    displayDensity = 0f
    displayWidthPx = 0
    displayHeightPx = 0
    overlayDisplayContext = null
    val wanted = runCatching { Prefs(this).lyricOverlayDisplayId }
        .getOrDefault(SettingsDefaults.OVERLAY_DISPLAY_ID)
    if (wanted == SettingsDefaults.OVERLAY_DISPLAY_ID) {
        // 回主屏：副屏那套明暗口径要一起摘掉，否则副屏拔掉后还按旧屏的
        // uiMode 取外观（表现是「插过深色副屏，拔掉后中控一直是夜间那套」）。
        unbindDisplayConfigCallbacks()
        return base
    }
    val manager = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
    val display = manager?.getDisplay(wanted)
    val ctx = display?.let { runCatching { createDisplayContext(it) }.getOrNull() }
    val metrics = ctx?.resources?.displayMetrics
    if (display == null || ctx == null || metrics == null) {
        runCatching { Prefs(this).lyricOverlayDisplayId = SettingsDefaults.OVERLAY_DISPLAY_ID }
        unbindDisplayConfigCallbacks()
        return base
    }
    val secondaryWm = ctx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    if (secondaryWm == null) {
        runCatching { Prefs(this).lyricOverlayDisplayId = SettingsDefaults.OVERLAY_DISPLAY_ID }
        unbindDisplayConfigCallbacks()
        return base
    }
    attachedDisplayId = display.displayId
    displayDensity = metrics.density
    displayWidthPx = metrics.widthPixels
    displayHeightPx = metrics.heightPixels
    overlayDisplayContext = ctx
    bindDisplayConfigCallbacks(ctx)
    return secondaryWm
}

/**
 * 绑定 / 解绑输出屏的配置回调（v1.2.53）。
 *
 * 绑定的时候顺手把该屏**当前**的 uiMode 喂一次：`registerComponentCallbacks`
 * 只报「之后」的变化，不喂这一下，第一次投到副屏时会沿用主屏的明暗。
 */
internal fun LyricOverlayService.bindDisplayConfigCallbacks(ctx: Context) {
    if (displayContext === ctx) return
    unbindDisplayConfigCallbacks()
    displayContext = ctx
    Prefs(this).setOverlayDisplayUiMode(ctx.resources.configuration.uiMode)
    runCatching { ctx.registerComponentCallbacks(displayConfigCallbacks) }
}

internal fun LyricOverlayService.unbindDisplayConfigCallbacks() {
    displayContext?.let { ctx ->
        runCatching { ctx.unregisterComponentCallbacks(displayConfigCallbacks) }
    }
    displayContext = null
    overlayDisplayContext = null
}

/**
 * 换屏：**整窗重建**。
 *
 * 不能只改 `layoutParams` —— `WindowManager` 是「某块屏的窗口管理器」，
 * 已挂上的 View 属于旧屏那个 WM；对着新 WM `updateViewLayout` 一个不属于它的 View
 * 会抛 `IllegalArgumentException`（被 `runCatching` 吃掉后表现成「点了没反应」）。
 *
 * 重建时必须把「已应用快照」全部作废，否则下一帧 `applyAppearance` 会认为
 * 「宽度 / 位置 / 掩码都没变」，什么都不做 —— 窗口确实挂上了，但停在默认尺寸。
 * 侧钮那对掩码尤其要清：不清的话，换屏后 `syncHandlesVisibility` 判定
 * 「该显示的没变」，三颗钮从此再也不出现。
 */
internal fun LyricOverlayService.rebuildWindowsForDisplay() {
    detachHandles()
    detachWindow()
    appliedHandleMask = -1
    appliedHandleOrder = ""
    windowManager = resolveOverlayWindowManager()
    appliedTextSp = -1
    appliedLines = -1
    appliedTitleSp = -1
    appliedTitlePos = -1
    appliedTitleAlign = -1
    appliedTitleColor = Int.MIN_VALUE
    appliedTitleStrokeKey = Int.MIN_VALUE
    appliedBgAlpha = -1
    appliedPauseMode = -1
    appliedAlign = -1
    appliedWidthPercent = -1
    appliedBoxHeightPercent = -1
    appliedFullHeightPercent = -1
    appliedFullYPercent = -1
    appliedXPct = -1
    appliedYPct = -1
    appliedBgKey = Int.MIN_VALUE
    appliedLegibility = Int.MIN_VALUE
    appliedStrokeKey = Int.MIN_VALUE
    appliedLineSpacingDp = -1
    appliedFullHeight = -1
    appliedFullWidthPercent = -1
    appliedFullOffsetPercent = -1
    appliedTextColor = COLOR_NOT_APPLIED
    appliedStyleDark = null
    if (Prefs(this).lyricOverlay) attachWindow()
    LyricOverlayBridge.bumpAppearance()
}

/**
 * 屏幕增删改（v1.2.52）。
 *
 * 只关心**自己挂的那块屏**：
 *  - 被拔掉 → 立刻重建成主屏。不处理的话，窗口对象还活着但所在的屏没了，
 *    用户看到的是「服务在跑、屏幕上什么都没有」，还得重启 App 才能恢复；
 *  - 分辨率 / 密度变了（转屏、副屏换输出模式）→ 重取 WM 与尺寸再摆一次，
 *    否则窗口会按旧屏宽算出来的百分比尺寸挂在新分辨率上（字小一圈 / 超出屏幕）。
 *
 * 主屏（displayId 0）的旋转已经由 `onConfigurationChanged` 负责，这里跳过，
 * 免得同一次转屏摆两遍位置。
 */
internal fun LyricOverlayService.registerDisplayListener() {
    val manager = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return
    val listener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit

        override fun onDisplayRemoved(displayId: Int) {
            if (attachedDisplayId == 0 || displayId != attachedDisplayId) return
            rebuildWindowsForDisplay()
        }

        override fun onDisplayChanged(displayId: Int) {
            if (attachedDisplayId == 0 || displayId != attachedDisplayId) return
            // ⚠️ 当 container 已挂载时，绝不能直接覆盖 windowManager = resolveOverlayWindowManager()！
            // 否则旧窗口与侧钮仍挂在旧 WM 实例上，之后 detachWindow 对新 WM removeView 会抛异常导致窗口泄漏。
            if (container != null) {
                rebuildWindowsForDisplay()
            } else {
                windowManager = resolveOverlayWindowManager()
                LyricOverlayBridge.bumpAppearance()
            }
        }
    }
    manager.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
    displayListener = listener
}

internal fun LyricOverlayService.attachWindow(): Boolean {
    val service = this
    // 输出屏幕在「窗口没挂着」的时候被改过（挂窗失败过 / 服务刚起）：
    // 先按设置重新解析 WM，否则会用着旧屏的窗口管理器挂窗，挂到错的那块屏上
    if (attachedDisplayId != Prefs(this).lyricOverlayDisplayId) {
        windowManager = resolveOverlayWindowManager()
    }
    val wm = windowManager ?: return false
    if (container != null) return true
    PerfMarks.overlayMountBegin()
    val uiContext = overlayDisplayContext ?: this

    // DragTextView 而不是 TextView：它要挂 OnTouchListener，必须能 performClick
    // 才有无障碍点击通路（见类末尾 DragTextView 的说明）
    val tv = DragTextView(uiContext).apply {
        // 正文色取自设置（默认纯白）。已唱部分的颜色**不在这里设**——它要按行内
        // 位置逐段染色，每次渲染都读最新值（见 OverlayTextStyler.build）。
        setTextColor(Prefs(service).lyricOverlayTextColor)
        // 投影只是锦上添花的第二重保险；真正的可读性由 box 的深色底板兜底
        // （见 [refreshModeChrome]）。投影半径必须按 dp 换算——写死 6f 时，
        // 在 3x 屏上只有 2dp，亮色壁纸下等于没有。
        setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), Color.argb(220, 0, 0, 0))
        setPadding(dp(18), dp(8), dp(18), dp(8))
        includeFontPadding = false
        // 文字在框内的对齐：居中档整句居中（折行时每行也居中），居左档每行都从左起排。
        // 这里就按 Prefs 落定，不依赖「挂载后必有一次状态推送」——observeState 在
        // onCreate 里就起来了，而窗口是 onStartCommand 才挂的，首帧很可能读不到 container。
        // 之后的变化由 applyAppearance 接管。
        gravity = if (Prefs(service).lyricOverlayAlign == OverlayPositioner.ALIGN_LEFT) {
            Gravity.START or Gravity.CENTER_VERTICAL
        } else {
            Gravity.CENTER
        }
        // 行数与省略策略由 observeState 按模式决定（手机 2 行 / 车载 6 行），
        // 这里只给多行留好行距（v1.1.52 起行距可在设置里调，0 = 紧凑）——
        // 单行时它不产生任何效果。
        setLineSpacing(
            dp(Prefs(service).lyricOverlayLineSpacingDp).toFloat(),
            1f,
        )
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, SettingsDefaults.OVERLAY_TEXT_SP.toFloat())
        // ⚠️ 这里**不能**设 INVISIBLE：显隐只由 observeState 切外层 box，
        // 子 View 一旦被设成 INVISIBLE 就再也没人把它设回来——
        // 结果是底板（画在 box 上）照常出现、文字（画在 tv 上）永远消失，
        // 用户看到的就是「有窗口没字」。这个 bug 从第一版起就在。
    }

    // 顶部「歌名 / 歌手」两行小字（v1.1.15）：比歌词小一号、压暗，默认隐藏。
    // 放在独立的 TextView 里而不是拼进歌词串，是为了让两处字号 / 行距各自独立 ——
    // 标题调大不该把歌词顶出去，歌词换行数也不该影响标题。
    val title = TextView(uiContext).apply {
        setTextColor(
            OverlayTextStyler.withAlpha(
                Prefs(service).lyricOverlayTextColor,
                OverlayAppearance.TITLE_FOLLOW_ALPHA,
            ),
        )
        setPadding(dp(18), dp(8), dp(18), 0)
        includeFontPadding = false
        maxLines = 2
        ellipsize = android.text.TextUtils.TruncateAt.END
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            OverlayAppearance.titleTextSp(
                Prefs(service).lyricOverlayTitleSp,
            ),
        )
        gravity = OverlayAppearance.alignGravity(Prefs(service).lyricOverlayAlign)
        visibility = View.GONE
    }

    val column = android.widget.LinearLayout(uiContext).apply {
        orientation = android.widget.LinearLayout.VERTICAL
        addView(
            title,
            android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        addView(
            tv,
            android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    val box = FrameLayout(uiContext).apply {
        addView(
            column,
            FrameLayout.LayoutParams(
                // 宽度铺满窗口（窗口宽 = 屏宽 × 百分比），文字在框内怎么排由
                // tv.gravity 决定；高度仍由内容决定。
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ),
        )
        // 只藏外层：父 View INVISIBLE 时子 View 一并不可见，
        // 挂载到第一次状态收集之间不会闪出空底板。
        visibility = View.INVISIBLE
    }

    // 尺寸统一由 OverlayFrame 算（v1.1.48）：宽度按屏宽百分比（v1.1.4 起），
    // 高度可给百分比（0 = 自动，仍交给内容撑开）。两套形态各用各的一组值。
    val initialPrefs = Prefs(this)
    val (initScreenW, initScreenH) = screenSize()
    val initialFrame = frameFor(initialPrefs, initScreenW, initScreenH)
    val params = WindowManager.LayoutParams(
        initialFrame.width,
        if (initialFrame.autoHeight) {
            WindowManager.LayoutParams.WRAP_CONTENT
        } else {
            initialFrame.height
        },
        // 类型按系统版本分流，见 overlayWindowType()：API 26+ 用
        // TYPE_APPLICATION_OVERLAY，7.x 退 TYPE_PHONE。都要 SYSTEM_ALERT_WINDOW 授权。
        overlayWindowType(),
        baseFlags(),
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
    }

    return try {
        wm.addView(box, params)
        container = box
        lyricView = tv
        titleView = title
        contentColumn = column
        // 标题的位置 / 对齐 / 颜色 / 描边（v1.2.54）：新建出来的窗口必须当场套一遍，
        // 否则「标题在下方」要等下一次设置变更才生效（首帧会闪在错误的位置）
        applyTitleStyle(Prefs(this), force = true)
        attachCollapseHandle()
        layoutParams = params
        LyricOverlayService.windowAttached = true
        pendingMeasureClamp = true
        tv.setOnTouchListener(dragListener)
        applyPosition()
        refreshModeChrome()
        // 窗口要量过一遍才知道自己多宽多高，而「夹取到屏幕内」依赖这个尺寸。
        // 挂载瞬间 width/height 还是 0，所以布局完成后再补夹一次。
        //
        // 注意这里**不能无条件调 applyPosition**：它读的是 Prefs 里的坐标，
        // 而拖动过程中坐标只在内存里，布局回调会把窗口一次次弹回旧位置，
        // 表现为「拖不动 / 拖了又跳回去」。所以只做一次性的「测量后补夹」。
        box.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (pendingMeasureClamp && box.width > 0 && box.height > 0) {
                pendingMeasureClamp = false
                applyPosition()
            }
            updateGeometryReport()
        }
        box.post { updateGeometryReport() }
        LyricOverlayBridge.report(LyricOverlayBus.Status.RUNNING, AppStrings.s(R.string.los_window_shown).ifEmpty { "窗口已显示" })
        PerfMarks.overlayMountEnd(ok = true)
        true
    } catch (t: Throwable) {
        // 授权被撤销 / 厂商 ROM 拦白名单时会走到这里。
        // 这类失败没有可自动恢复的手段，直接停服，免得用户以为开着但什么都看不到。
        // 但必须**留下痕迹**：只进 logcat 的话用户在手机上无从排查，
        // 设置页 → 关于与诊断 → 崩溃日志里能看到这条诊断。
        LyricOverlayService.windowAttached = false
        PerfMarks.overlayMountEnd(ok = false)
        val detail = AppStrings.s(R.string.los_attach_fail, t.javaClass.simpleName, t.message ?: "")
            .ifEmpty { "挂载悬浮窗失败：${t.javaClass.simpleName}: ${t.message}" }
        // 记下挂的是哪块屏：多屏下「副屏不接受悬浮窗」与「没授权」的表现一模一样，
        // 只有这条能把两者分开（诊断页 → 崩溃日志里看得到）
        CrashLog.record(
            this,
            "LyricOverlay",
            detail + "\n输出屏幕 displayId=$attachedDisplayId\n\n" + t.stackTraceToString(),
        )
        LyricOverlayBridge.report(LyricOverlayBus.Status.FAILED, detail)
        // 副屏挂不上（ROM 不接受 / 屏刚拔掉还没回调）：把设置写回主屏，
        // 不然用户下次开开关还是失败，而错误信息里根本看不出是屏幕的问题。
        if (attachedDisplayId != 0) {
            runCatching { Prefs(this).lyricOverlayDisplayId = SettingsDefaults.OVERLAY_DISPLAY_ID }
        }
        // 同步把开关关掉，别让设置页显示「已开启」而桌面什么都没有
        Prefs(this).lyricOverlay = false
        stopSelf()
        false
    }
}

internal fun LyricOverlayService.detachWindow() {
    lyricView?.animate()?.setListener(null)
    lyricView?.animate()?.cancel()
    fading = false
    LyricOverlayService.windowAttached = false
    val wm = windowManager
    val v = container
    if (wm != null && v != null) runCatching { wm.removeView(v) }
    // v1.1.91：收起钮是独立窗口，必须一起摘掉，否则悬空留在桌面上
    collapseHandleView?.let { view ->
        runCatching { windowManager?.removeView(view) }
    }
    collapseHandleView = null
    collapseHandleParams = null
    playHandleView?.let { view -> runCatching { windowManager?.removeView(view) } }
    playHandleView = null
    playHandleParams = null
    pauseHandleView?.let { view -> runCatching { windowManager?.removeView(view) } }
    pauseHandleView = null
    pauseHandleParams = null
    handleAnchorY = -1
    anchorFromWindowY = Int.MIN_VALUE
    contentColumn = null
    collapsed = false

    container = null
    lyricView = null
    titleView = null
    layoutParams = null
}

/** 窗口基础 flags：不抢焦点、不拦输入法。是否可触摸由 [refreshModeChrome] 追加 */
internal fun LyricOverlayService.baseFlags(): Int =
    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

/**
 * 悬浮窗窗口类型。
 *
 * `TYPE_APPLICATION_OVERLAY` 是 **API 26（Android 8.0）才有**的，也是 8.0 起第三方
 * 应用唯一能用的系统级悬浮窗类型；但本项目 `minSdk = 24`。在 7.0 / 7.1 上直接用它
 * 会让 `addView` 抛 `WindowManager.BadTokenException: permission denied for window type 2038`：
 * 主窗那次被 `try/catch(Throwable)` 兜住 → 走「记录 + 关开关 + stopSelf」，
 * 四颗侧钮被 `runCatching` 静默吞掉 —— 对用户是「开了立刻自己关掉」，不是降级。
 *
 * 旧系统退到 `TYPE_PHONE`：它同样受 `SYSTEM_ALERT_WINDOW` 保护，语义与 ADD 一致。
 */
internal fun LyricOverlayService.overlayWindowType(): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    } else {
        @Suppress("DEPRECATION")
        WindowManager.LayoutParams.TYPE_PHONE
    }

