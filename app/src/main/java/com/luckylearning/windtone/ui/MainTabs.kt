package com.luckylearning.windtone.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.luckylearning.windtone.R

/**
 * 融合后的三个一级入口。
 *
 * 「在线 / 本地」不再是模式开关，只是内容的来源属性；因此底部只有
 * 发现、搜索、我的三项。「我的」里同时容纳本地曲与平台收进的列表。
 *
 * 车机不用底部 tab（没有拇指自然停靠的位置），保留左导航分组，
 * 但指向的数据与手机完全相同（P5）。
 */
enum class MainTab(val labelRes: Int, val icon: ImageVector) {
    DISCOVER(R.string.tab_discover, AppIcons.Explore),
    SEARCH(R.string.tab_search, AppIcons.Search),
    MINE(R.string.tab_mine, AppIcons.Person),
}

/**
 * 底部三 tab。insets 由外层统一让位（车机 Dock 56dp），这里必须清零，
 * 否则手机导航栏的 insets 会被算两遍。
 */
@Composable
fun MainBottomBar(
    current: MainTab,
    onSelect: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    NavigationBar(
        modifier = modifier,
        windowInsets = WindowInsets(0, 0, 0, 0),
    ) {
        MainTab.values().forEach { tab ->
            NavigationBarItem(
                selected = current == tab,
                onClick = { onSelect(tab) },
                icon = { Icon(tab.icon, contentDescription = null) },
                label = { Text(stringResource(tab.labelRes)) },
            )
        }
    }
}

/** 底部 tab → 在线页的一级分区。 */
internal fun MainTab.section(): LxSection = when (this) {
    MainTab.DISCOVER -> LxSection.SHEETS
    MainTab.SEARCH -> LxSection.SEARCH
    MainTab.MINE -> LxSection.MINE
}

/** 在线页分区 → 底部 tab；音源管理没有独立 tab，归到「发现」。 */
internal fun LxSection.toMainTab(): MainTab = when (this) {
    LxSection.SEARCH -> MainTab.SEARCH
    LxSection.MINE -> MainTab.MINE
    LxSection.SHEETS, LxSection.BOARDS, LxSection.SOURCES -> MainTab.DISCOVER
}
