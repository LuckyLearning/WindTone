package com.luckylearning.windtone.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsMenuOrderTest {

    @Test
    fun `空存档就是默认顺序，实验室排在最后`() {
        val order = SettingsMenuOrder.merge(emptyList())
        assertEquals(SettingsMenuOrder.DEFAULT, order)
        assertEquals("LAB", order.last())
        // 2026-11-25：在线播放从实验室提升为一级卡，主页 7 张
        assertEquals(7, order.size)
        assertTrue(order.contains("ONLINE_HUB"))
    }

    /**
     * 老用户的存档里还留着已降级的分类 id（悬浮歌词 / 更新）。
     *
     * 它们现在分别是「歌词」「关于」里的入口行，不再是分类卡；
     * merge 必须把它们过滤掉，否则主页会凭空少一张卡、或者拼出一个不存在的页面。
     * 在线播放自 2026-11-25 起重新成为一级卡，存档里若已有它应保留原位。
     */
    @Test
    fun `老存档里已降级的分类会被过滤`() {
        val saved = listOf("APPEARANCE", "OVERLAY", "PLAYBACK", "ONLINE_HUB", "UPDATE", "LYRICS")
        val order = SettingsMenuOrder.merge(saved)
        assertEquals(SettingsMenuOrder.DEFAULT.toSet(), order.toSet())
        assertFalse("OVERLAY 已收进歌词页", order.contains("OVERLAY"))
        assertTrue("ONLINE_HUB 已提升为一级卡", order.contains("ONLINE_HUB"))
        assertFalse("UPDATE 已收进关于", order.contains("UPDATE"))
        assertFalse("MENU_ORDER 不是分类卡", order.contains("MENU_ORDER"))
        // 保留下来的相对顺序不被过滤打乱
        assertTrue(order.indexOf("APPEARANCE") < order.indexOf("PLAYBACK"))
    }

    @Test
    fun `存档里没有的新页面按默认位置补上`() {
        val saved = SettingsMenuOrder.DEFAULT.filter { it != "LAB" }
        assertEquals(SettingsMenuOrder.DEFAULT, SettingsMenuOrder.merge(saved))
    }

    /**
     * 2026-10-30：「关于与诊断」拆成「关于与更新」（一级）+「诊断与排障」（二级），
     * 一级卡的 id 从 `DIAGNOSTICS` 变成 `ABOUT`。
     *
     * 不迁移的后果很具体：老用户存档里那一项被当成未知 id 丢掉，卡片被塞回默认位置，
     * 表现为「我自己排的顺序怎么自己变回去了」。这条测试锁住迁移与位置保持。
     */
    @Test
    fun `老存档里的关于卡片迁移到新 id 且位置不变`() {
        // 六张卡齐全、但「关于」还叫旧 id —— 迁移后应与默认顺序**逐位相同**，
        // 不能被当成未知 id 丢掉再按默认位置补回（那样卡片会自己跳位）
        val saved = listOf("APPEARANCE", "PLAYBACK", "LYRICS", "LIBRARY", "DIAGNOSTICS", "LAB")
        val order = SettingsMenuOrder.merge(saved)

        assertEquals(SettingsMenuOrder.DEFAULT, order)
        assertFalse("旧 id 不该留在顺序里", order.contains("DIAGNOSTICS"))
        // 前有 5 张卡（含在线播放）时，关于排在第 6 位
        assertEquals(5, order.indexOf("ABOUT"))
    }

    // ================================================================ v1.3.84 P2 三层分组兼容

    @Test
    fun `grouped在自定义顺序下保持组内相对顺序`() {
        val saved = listOf("LIBRARY", "PLAYBACK", "ONLINE_HUB", "APPEARANCE", "LYRICS", "LAB", "ABOUT")
        val grouped = SettingsMenuOrder.grouped(SettingsMenuOrder.pages(saved))

        assertEquals(
            listOf(
                SettingsGroup.FREQUENT to listOf(SettingsPage.LIBRARY, SettingsPage.PLAYBACK, SettingsPage.LYRICS),
                SettingsGroup.ONLINE_DEVICE to listOf(SettingsPage.ONLINE_HUB, SettingsPage.APPEARANCE),
                SettingsGroup.ABOUT_MAINTENANCE to listOf(SettingsPage.LAB, SettingsPage.ABOUT),
            ),
            grouped,
        )
    }

    @Test
    fun `旧存档含DIAGNOSTICS迁移后归入关于与维护`() {
        // 旧存档没有 ABOUT，只有 DIAGNOSTICS：merge 迁移为 ABOUT，分组时应落入第三组
        val saved = listOf("APPEARANCE", "PLAYBACK", "LYRICS", "LIBRARY", "ONLINE_HUB", "DIAGNOSTICS", "LAB")
        val pages = SettingsMenuOrder.pages(saved)
        val grouped = SettingsMenuOrder.grouped(pages)

        val aboutGroup = grouped.first { it.first == SettingsGroup.ABOUT_MAINTENANCE }.second
        assertEquals(listOf(SettingsPage.ABOUT, SettingsPage.LAB), aboutGroup)
        assertTrue("DIAGNOSTICS 不应残留为页面", pages.none { it.name == "DIAGNOSTICS" })
    }
}
