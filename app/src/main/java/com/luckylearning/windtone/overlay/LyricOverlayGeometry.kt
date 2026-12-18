package com.luckylearning.windtone.overlay

import android.os.Build
import android.util.TypedValue
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.data.SettingsDefaults
import kotlin.math.roundToInt

/**
 * 悬浮窗几何：窗口外形、可移动余量的百分比换算、按高度反推行数。
 *
 * 这一簇是「设置 + 屏幕尺寸 → 像素」的纯换算（只读 Prefs，不写任何状态），
 * 因此最适合单独成文件 —— 想知道某台机器上窗口为什么是那个尺寸，
 * 只需要读这一个文件。
 */

/**
 * 当前形态对应的窗口外形（尺寸 + 位置）。两种形态共用同一套算法（v1.1.48）。
 *
 * 全屏形态：底部让出车机 Dock（[SettingsDefaults.OVERLAY_DOCK_RESERVED_DP]）；
 * 单条形态：高度可自动（0 = 按行数撑开），不扣让位。
 * 位置取「可移动余量的百分比」，所以 100% 宽度时横向余量为 0 —— 与旧行为一致。
 */
internal fun LyricOverlayService.frameFor(prefs: Prefs, screenW: Int, screenH: Int): OverlayFrame.Frame {
    val full = prefs.lyricOverlayFullHeight
    val measured = container?.height?.takeIf { it > 0 } ?: 0
    return OverlayFrame.frame(
        OverlayFrame.Params(
            screenW = screenW,
            screenH = screenH,
            widthPercent = if (full) prefs.lyricOverlayFullWidthPercent else prefs.lyricOverlayWidthPercent,
            heightPercent = if (full) {
                prefs.lyricOverlayFullHeightPercent
            } else {
                prefs.lyricOverlayBoxHeightPercent
            },
            xPercent = if (full) {
                prefs.lyricOverlayFullOffsetPercent
            } else {
                effectiveXPercent(prefs, screenW)
            },
            yPercent = if (full) prefs.lyricOverlayFullYPercent else effectiveYPercent(prefs, screenW, screenH),
            minWidthPx = dp(MIN_OVERLAY_WIDTH_DP),
            bottomReservedPx = if (full) dp(SettingsDefaults.OVERLAY_DOCK_RESERVED_DP) else 0,
            autoHeightPx = if (full) 0 else measured,
        ),
    )
}

/**
 * 单条形态的横向位置（百分比）：把旧版本存下来的**像素坐标**换算一次并落盘。
 *
 * 不换算的话，升级上来的用户会忽然回到默认位置 —— 而「位置被重置」是最让人
 * 怀疑「版本越改越差」的那类问题。只迁移一次（写完 pct 就 >= 0 了）。
 */
internal fun LyricOverlayService.effectiveXPercent(prefs: Prefs, screenW: Int): Int {
    val stored = prefs.lyricOverlayXPercent
    if (stored >= 0) return stored
    val width = overlayWidthPx(prefs.lyricOverlayWidthPercent)
    val maxX = (screenW - width).coerceAtLeast(0)
    val legacy = prefs.lyricOverlayX
    val pct = if (legacy == OverlayPositioner.UNSET) {
        SettingsDefaults.OVERLAY_X_PERCENT
    } else {
        OverlayFrame.percentOf(legacy, maxX, SettingsDefaults.OVERLAY_X_PERCENT)
    }
    prefs.lyricOverlayXPercent = pct
    return pct
}

/** 单条形态的纵向位置（百分比）：同上，旧像素坐标换算一次 */
internal fun LyricOverlayService.effectiveYPercent(prefs: Prefs, screenW: Int, screenH: Int): Int {
    val stored = prefs.lyricOverlayYPercent
    if (stored >= 0) return stored
    val height = container?.height?.takeIf { it > 0 } ?: 0
    val maxY = (screenH - height).coerceAtLeast(0)
    val legacy = prefs.lyricOverlayY
    val defaultY = statusBarHeight() + dp(TOP_OFFSET_DP)
    val pct = if (legacy == OverlayPositioner.UNSET || maxY <= 0) {
        // 还没拖过（或窗口还没测量）：按「状态栏下方一点」折算
        OverlayFrame.percentOf(defaultY, maxY, SettingsDefaults.OVERLAY_Y_PERCENT)
    } else {
        OverlayFrame.percentOf(legacy, maxY, SettingsDefaults.OVERLAY_Y_PERCENT)
    }
    prefs.lyricOverlayYPercent = pct
    return pct
}

/**
 * 屏幕真实尺寸（像素）。优先用 WindowMetrics，避免 displayMetrics 在部分机型上偏小。
 *
 * v1.2.52：输出到副屏时先看**解析出来的那块屏**的尺寸。副屏那个 WM 的
 * `currentWindowMetrics` 在部分车机 ROM 上返回的是主屏 bounds（不是它自己那块），
 * 于是窗口宽度按主屏算、挂到副屏上就超宽。用 `createDisplayContext` 拿到的
 * `displayMetrics` 更贴近实际，两者冲突时以它为准。
 */
internal fun LyricOverlayService.screenSize(): Pair<Int, Int> {
    if (attachedDisplayId != 0 && displayWidthPx > 0 && displayHeightPx > 0) {
        return displayWidthPx to displayHeightPx
    }
    val wm = windowManager
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
        val b = runCatching { wm.currentWindowMetrics.bounds }.getOrNull()
        if (b != null && b.width() > 0 && b.height() > 0) return b.width() to b.height()
    }
    val m = resources.displayMetrics
    return m.widthPixels to m.heightPixels
}

/**
 * 悬浮窗宽度（像素）：屏幕宽度的 [percent]%（1..100）。
 *
 * 低于 [MIN_OVERLAY_WIDTH_DP] 时按下限走 —— 1% 在 1080p 屏上只有 10px，
 * 窗口会小到既看不见也拖不着。
 */
internal fun LyricOverlayService.overlayWidthPx(percent: Int): Int {
    val (screenW, _) = screenSize()
    return (screenW * percent.coerceIn(1, 100) / 100f).toInt().coerceAtLeast(dp(MIN_OVERLAY_WIDTH_DP))
}


/** 状态栏高度（像素），拿不到时按 24dp 兜底 */
// InternalInsetResource / DiscouragedApi：读 `status_bar_height` 确实是私有资源，
// 但这里是在 **Service** 里给悬浮窗算可用高度，没有 View 就取不到 WindowInsets，
// 也没有别的公开 API 能拿到状态栏像素高。已做 id>0 与 24dp 双重兜底，
// 私有资源被 ROM 改名时只会退化成 24dp，不会崩。
@Suppress("DiscouragedApi", "InternalInsetResource")
internal fun LyricOverlayService.statusBarHeight(): Int {
    val id = resources.getIdentifier("status_bar_height", "dimen", "android")
    return if (id > 0) resources.getDimensionPixelSize(id) else dp(24)
}

/**
 * 按窗口高度反推行数。
 *
 * 固定开销（[chrome]）由三块组成：上下内边距、可选的「歌名 / 歌手」两行小字、
 * 以及一句译文 / 长句折行的余量 —— 少算最后一块时，双语歌词的当前句会把
 * 末尾一行顶出窗口，看起来就是「少显示了一句」。
 */
internal fun LyricOverlayService.autoLineCount(prefs: Prefs, full: Boolean): Int {
    val (screenW, screenH) = screenSize()
    val frame = frameFor(prefs, screenW, screenH)
    // 高度自动时没有「可用高度」可依据，直接给兜底值（见 resolveLineCount 注释）
    if (frame.autoHeight) return OverlayLineFit.STRIP_FALLBACK_LINES

    val (extraDp, mult) = if (full) {
        OverlayAppearance.fullHeightLineSpacing()
    } else {
        // v1.1.52：单条形态的行距开放为设置项（0 = 紧凑）
        prefs.lyricOverlayLineSpacingDp to 1f
    }
    val lineBox = OverlayLineFit.lineBoxPx(
        textSizePx = spToPx(prefs.lyricOverlayTextSp.toFloat()),
        spacingExtraPx = dp(extraDp).toFloat(),
        spacingMult = mult,
    )
    val titlePx = if (prefs.lyricOverlayShowTitle) {
        val titleSize = spToPx(
            OverlayAppearance.titleTextSp(prefs.lyricOverlayTitleSp),
        )
        (titleSize * OverlayLineFit.FONT_HEIGHT_FACTOR * TITLE_ROWS).roundToInt() + dp(8)
    } else {
        0
    }
    // 上下内边距（歌词 View 的 8dp×2）+ 标题 + 一句译文余量
    val chrome = dp(16) + titlePx + lineBox
    return OverlayLineFit.fit(
        availablePx = frame.height,
        lineBoxPx = lineBox,
        chromePx = chrome,
        // v1.1.50：不再按形态分 11/7 两档 —— 手机竖屏高度 94% 时 7 行只用了
        // 窗口的一小半，用户要的是播放页那种「高度用满」的效果。行数交给
        // 高度反推，这里只留一个宽松安全网。
        maxLines = OverlayLineFit.MAX_AUTO_LINES,
    )
}

/** sp → 像素（含系统字体缩放），与 TextView 的字号换算同口径（副屏时取副屏 DisplayContext 的 metrics） */
internal fun LyricOverlayService.spToPx(sp: Float): Float =
    TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP,
        sp,
        (overlayDisplayContext ?: this).resources.displayMetrics,
    )
