package com.luckylearning.windtone.ui

/**
 * UI 层的固定常量。
 *
 * 只放**实现细节**（不该出现在设置里的值）：出厂默认值归 `SettingsDefaults`，
 * 持久化键归 `PrefsKeys`。这里的值改了只影响绘制/步进，不涉及落盘格式。
 */

/** 曲目封面解码目标边长（48dp @ xxhdpi 的物理像素），交给解码器按需降采样 */
internal const val COVER_PX = 144

/** 窄屏「全屏编辑」退出时回收到的宽度百分比（92 = 留 8% 余量） */
internal const val OVERLAY_FULL_EDIT_LEAVE_PERCENT = 92

/** 字号步进（sp）：2 磅一档，与 AnyLyric 保持一致 */
internal const val FONT_STEP_SP = 2
