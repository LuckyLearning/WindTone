package com.luckylearning.windtone.ui

import com.luckylearning.windtone.R
import com.luckylearning.windtone.state.LibraryView

/**
 * 抽屉 / 车机左导航的菜单。
 *
 * 融合后不再按音源模式整组切换：搜索 / 歌单 / 榜单 / 我的都在同一份菜单里，
 * 本地曲与在线曲是同一批数据的不同来源。「音源管理」收进设置，不再占一级入口。
 * 分区栈 `lxStack` 是唯一的一级导航源，这里只负责渲染和转发点选。
 */
sealed class SourceMenuItem {
    abstract val id: String

    /** 首页 V2：手机与车机共用的默认落点 */
    data object Home : SourceMenuItem() {
        override val id: String = "home"
    }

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

    /**
     * 抽屉 / 车机左导航里出现的分区，**显式白名单**。
     *
     * 不能直接铺 `LxSection.entries`：`LOCAL` 是「我的 → 本地音乐」的子页（不进抽屉），
     * `SOURCES`（音源管理）已经收进设置页，两者都只是栈里的内容页，不是一级入口。
     */
    fun sections(): List<LxSection> = listOf(
        LxSection.SEARCH,
        LxSection.SHEETS,
        LxSection.BOARDS,
        LxSection.MINE,
    )

    fun groups(): List<SourceMenuGroup> = listOf(
        SourceMenuGroup(
            R.string.home_drawer_group,
            listOf(SourceMenuItem.Home),
        ),
        SourceMenuGroup(
            R.string.drawer_group_lx,
            sections().map { SourceMenuItem.Lx(it) },
        ),
        SourceMenuGroup(
            R.string.drawer_group_more,
            listOf(SourceMenuItem.Aliyun, SourceMenuItem.ScanScope, SourceMenuItem.Settings),
        )
    )

    fun subtitleRes(): Int = R.string.drawer_brand_subtitle

    fun isSelected(
        item: SourceMenuItem,
        currentView: LibraryView,
        aliyunActive: Boolean,
        lxSection: LxSection,
    ): Boolean = when (item) {
        SourceMenuItem.Home ->
            !aliyunActive && lxSection == LxSection.HOME
        is SourceMenuItem.Library ->
            !aliyunActive && lxSection != LxSection.HOME && item.view == currentView
        is SourceMenuItem.Lx ->
            !aliyunActive && item.section == lxSection
        SourceMenuItem.Aliyun ->
            aliyunActive
        SourceMenuItem.ScanScope, SourceMenuItem.Settings -> false
    }

    fun ids(): List<String> = groups().flatMap { g -> g.items.map { it.id } }
}
