package com.luckylearning.windtone.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * v1.3.84 P2 设置首页三层分组的数据规则（纯 JVM，不依赖资源文案）。
 */
class SettingsGroupTest {

    @Test
    fun `首页七张卡各有分组_其余子页无分组`() {
        val expected = mapOf(
            SettingsPage.PLAYBACK to SettingsGroup.FREQUENT,
            SettingsPage.LYRICS to SettingsGroup.FREQUENT,
            SettingsPage.LIBRARY to SettingsGroup.FREQUENT,
            SettingsPage.ONLINE_HUB to SettingsGroup.ONLINE_DEVICE,
            SettingsPage.APPEARANCE to SettingsGroup.ONLINE_DEVICE,
            SettingsPage.ABOUT to SettingsGroup.ABOUT_MAINTENANCE,
            SettingsPage.LAB to SettingsGroup.ABOUT_MAINTENANCE,
        )
        SettingsPage.entries.forEach { page ->
            val want = expected[page]
            if (want != null) {
                assertEquals("$page 应属于 $want", want, page.groupOrNull())
            } else {
                assertNull("子页 $page 不进首页分组", page.groupOrNull())
            }
        }
    }

    @Test
    fun `默认顺序按三组渲染且组内顺序保持`() {
        val pages = SettingsMenuOrder.pages(emptyList())
        val grouped = SettingsMenuOrder.grouped(pages)

        assertEquals(
            listOf(
                SettingsGroup.FREQUENT to listOf(SettingsPage.PLAYBACK, SettingsPage.LYRICS, SettingsPage.LIBRARY),
                SettingsGroup.ONLINE_DEVICE to listOf(SettingsPage.APPEARANCE, SettingsPage.ONLINE_HUB),
                SettingsGroup.ABOUT_MAINTENANCE to listOf(SettingsPage.ABOUT, SettingsPage.LAB),
            ),
            grouped,
        )
    }

    @Test
    fun `空组不出现且顺序固定为枚举顺序`() {
        val onlyLyrics = SettingsMenuOrder.grouped(listOf(SettingsPage.LYRICS))
        assertEquals(listOf(SettingsGroup.FREQUENT to listOf(SettingsPage.LYRICS)), onlyLyrics)

        val mixed = SettingsMenuOrder.grouped(
            listOf(SettingsPage.LAB, SettingsPage.APPEARANCE, SettingsPage.PLAYBACK),
        )
        assertEquals(
            listOf(SettingsGroup.FREQUENT, SettingsGroup.ONLINE_DEVICE, SettingsGroup.ABOUT_MAINTENANCE),
            mixed.map { it.first },
        )
        assertEquals(emptyList<Pair<SettingsGroup, List<SettingsPage>>>(), SettingsMenuOrder.grouped(emptyList()))
    }

    @Test
    fun `子页按父级归组用于搜索展示_root无组`() {
        assertEquals(SettingsGroup.FREQUENT, SettingsPage.OVERLAY.searchGroup())
        assertEquals(SettingsGroup.ABOUT_MAINTENANCE, SettingsPage.UPDATE.searchGroup())
        assertEquals(SettingsGroup.ABOUT_MAINTENANCE, SettingsPage.DIAGNOSIS.searchGroup())
        assertEquals(SettingsGroup.ABOUT_MAINTENANCE, SettingsPage.MENU_ORDER.searchGroup())
        assertNull(SettingsPage.ROOT.searchGroup())
    }

    @Test
    fun `parent层级未被分组改动`() {
        assertEquals(SettingsPage.LYRICS, SettingsPage.OVERLAY.parent())
        assertEquals(SettingsPage.ABOUT, SettingsPage.UPDATE.parent())
        assertEquals(SettingsPage.ABOUT, SettingsPage.DIAGNOSIS.parent())
        assertEquals(SettingsPage.LAB, SettingsPage.MENU_ORDER.parent())
        assertEquals(SettingsPage.ROOT, SettingsPage.PLAYBACK.parent())
        assertEquals(SettingsPage.ROOT, SettingsPage.ONLINE_HUB.parent())
    }
}
