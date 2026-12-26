package com.luckylearning.windtone.ui

import android.app.Activity
import android.os.Build
import androidx.compose.ui.unit.Dp

/**
 * 底部安全留白策略（车机 Dock 让位）。
 *
 * 车机全屏时底部有一条系统自绘 Dock，`WindowInsets` 不报，必须由主界面额外留 56dp。
 * 但「7 分屏」（多窗口）下应用窗口只占屏幕的一部分，窗口本身已经落在 Dock 上方，
 * 再按整屏口径留 56dp 只会在底部白空一截、把内容往上顶。
 *
 * 所以规则收成一条纯函数：**只有真正的全屏窗口才让位车机 Dock**；
 * 分屏 / 小窗只保留系统导航栏 insets（手机三键导航仍不挡）。
 */
internal fun bottomSafePadding(
    navigationBottom: Dp,
    dockReserved: Dp,
    fullScreen: Boolean,
): Dp = if (fullScreen) maxOf(navigationBottom, dockReserved) else navigationBottom

/**
 * 纯函数版「窗口是否占满整屏」：多窗口模式为 false；窗口 bounds 小于最大可用 bounds 也为 false。
 *
 * 单独拆出来是为了能在 JVM 单测里覆盖分屏 / 小窗 / 全屏三种情况；
 * 真机取数在 [isFullScreenWindow] 里完成。
 */
internal fun windowFillsScreen(
    inMultiWindowMode: Boolean,
    windowWidth: Int,
    windowHeight: Int,
    maxWidth: Int,
    maxHeight: Int,
): Boolean = !inMultiWindowMode &&
    windowWidth >= maxWidth &&
    windowHeight >= maxHeight

/**
 * 当前 Activity 的窗口是否全屏。
 *
 * 判据取两道：
 *  1. `Activity.isInMultiWindowMode`（API 24+ 的官方多窗口标记）；
 *  2. `currentWindowMetrics.bounds` 与 `maximumWindowMetrics.bounds` 比较（API 30+）。
 *     部分车机 ROM 的 7 分屏不置多窗口标记、或标记滞后，用窗口实际尺寸兜底更可靠。
 * 取不到 Activity / 指标时按全屏处理，保持原有 56dp 让位，不冒险贴到 Dock 上。
 */
internal fun isFullScreenWindow(activity: Activity?): Boolean {
    if (activity == null) return true
    if (activity.isInMultiWindowMode) return false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val wm = activity.windowManager
        val current = runCatching { wm.currentWindowMetrics.bounds }.getOrNull() ?: return true
        val max = runCatching { wm.maximumWindowMetrics.bounds }.getOrNull() ?: return true
        val boundsFull = windowFillsScreen(
            inMultiWindowMode = false,
            windowWidth = current.width(),
            windowHeight = current.height(),
            maxWidth = max.width(),
            maxHeight = max.height(),
        )
        if (!boundsFull) return false
        // 部分车机 ROM 的 currentWindowMetrics 会误报成全屏 bounds，再用窗口宽度交叉核对一次：
        // 7 分屏（约七成宽）的 screenWidthDp 明显小于整屏可用宽度。
        val cfg = activity.resources.configuration
        val density = activity.resources.displayMetrics.density
        if (density > 0f) {
            val maxWidthDp = max.width() / density
            if (cfg.screenWidthDp + 2f < maxWidthDp) return false
        }
    }
    return true
}
