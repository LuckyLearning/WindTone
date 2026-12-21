package com.luckylearning.windtone.ui

import androidx.annotation.StringRes
import com.luckylearning.windtone.R

/**
 * 设置首页三组（v1.3.84 P2）。
 *
 * 背景：首页 7 张分类卡同权重平铺，高频（播放 / 歌词 / 曲库）与低频
 * （实验室）混排。这里只给**首页 7 张卡**分组；各子页不进组。
 *
 * 分组是**固定的**（组名与归属不随用户排序变化），用户在「调整菜单顺序」
 * 里调整的只是组内先后；旧存档 `settings_menu` 的全局顺序格式保持不变，
 * 渲染时由 [SettingsMenuOrder.grouped] 按组过滤、组内沿用 `pages` 的相对顺序。
 */
enum class SettingsGroup(
    @StringRes val labelRes: Int,
    /** 组名的可搜别名（与 `ss_kw_*` 词典同一批，供设置搜索命中组名）。 */
    @StringRes val keywordsRes: Int,
) {
    FREQUENT(R.string.set_group_frequent, R.string.ss_kw_group_common),
    ONLINE_DEVICE(R.string.set_group_online_device, R.string.ss_kw_group_device),
    ABOUT_MAINTENANCE(R.string.set_group_about_maintenance, R.string.ss_kw_group_maintain),
}

/** 仅首页 7 张卡有分组；子页（悬浮歌词 / 更新 / 诊断 / 排序）返回 null。 */
internal fun SettingsPage.groupOrNull(): SettingsGroup? = when (this) {
    SettingsPage.PLAYBACK, SettingsPage.LYRICS, SettingsPage.LIBRARY -> SettingsGroup.FREQUENT
    SettingsPage.ONLINE_HUB, SettingsPage.APPEARANCE -> SettingsGroup.ONLINE_DEVICE
    SettingsPage.ABOUT, SettingsPage.LAB -> SettingsGroup.ABOUT_MAINTENANCE
    else -> null
}

/**
 * 搜索展示用：子页按 [SettingsPage.parent] 归入所属一级卡的组
 * （例如「悬浮歌词」→ 歌词 → 常用），保证命中项的副标题也能标出组名。
 */
internal fun SettingsPage.searchGroup(): SettingsGroup? =
    groupOrNull() ?: if (this == SettingsPage.ROOT) null else parent().searchGroup()
