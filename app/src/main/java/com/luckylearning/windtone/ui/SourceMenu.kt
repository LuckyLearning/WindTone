package com.luckylearning.windtone.ui

import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.SourceMode
import com.luckylearning.windtone.state.LibraryView

/**
 * 抽屉 / 车机左导航的菜单。
 *
 * 融合后不再按音源模式整组切换：搜索 / 歌单 / 榜单 / 我的都在同一份菜单里，
 * 本地曲与在线曲是同一批数据的不同来源。「音源管理」收进设置，不再占一级入口。
 *
 * 手机主导航已是底部三 tab，这里只承载低频入口；车机保留左导航分组。
 * 参数 [SourceMode] 只为兼容旧调用点保留，已不参与分组决策。
 */
sealed class SourceMenuItem {
    abstract val id: String

    data class Library(val view: LibraryView) : SourceMenuItem() {
        override val id: String = "view:${view.name}"
    }

    data class Lx(val section: LxSection) : SourceMenuItem() {
        override val id: String = "lx:${section.name}"
    }

    data object Aliyun : SourceMenuItem() {
        override val id: String = "aliyun"
    }

    data object ScanScope : SourceMenuItem() {
        override val id: String = "scan"
    }

    data object Settings : SourceMenuItem() {
        override val id: String = "settings"
    }
}

data class SourceMenuGroup(
    val labelRes: Int,
    val items: List<SourceMenuItem>,
)

object SourceMenus {

    fun groups(mode: SourceMode): List<SourceMenuGroup> = listOf(
        SourceMenuGroup(
            R.string.drawer_group_lx,
            LxSection.entries
                .filter { it != LxSection.SOURCES }
                .map { SourceMenuItem.Lx(it) },
        ),
        SourceMenuGroup(
            R.string.drawer_group_more,
            listOf(SourceMenuItem.Aliyun, SourceMenuItem.ScanScope, SourceMenuItem.Settings),
        )
    )

    fun subtitleRes(mode: SourceMode): Int = R.string.drawer_brand_subtitle

    fun isSelected(
        item: SourceMenuItem,
        mode: SourceMode,
        currentView: LibraryView,
        aliyunActive: Boolean,
        lxSection: LxSection,
    ): Boolean = when (item) {
        is SourceMenuItem.Library ->
            !aliyunActive && item.view == currentView
        is SourceMenuItem.Lx ->
            item.section == lxSection
        SourceMenuItem.Aliyun ->
            aliyunActive
        SourceMenuItem.ScanScope, SourceMenuItem.Settings -> false
    }

    fun ids(mode: SourceMode): List<String> = groups(mode).flatMap { g -> g.items.map { it.id } }
}
