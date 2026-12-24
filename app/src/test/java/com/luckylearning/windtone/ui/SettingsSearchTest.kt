package com.luckylearning.windtone.ui

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * G8 / E2：设置页搜索过滤（i18n 第 23 批后关键词走 `ss_kw_*`）。
 *
 * 关键词资源为中英同串，故 zh-rCN 下中文俗称与英文别名都能命中。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, qualifiers = "zh-rCN")
class SettingsSearchTest {

    private val catalog = SettingsSearchCatalog.entries()
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        AppStrings.init(context)
    }

    private fun resolve(id: Int): String = SettingsSearch.resolveTitle(context, id)

    private fun filter(query: String): List<SettingsSearchEntry> =
        SettingsSearch.filter(catalog, query, ::resolve)

    @Test
    fun emptyQuery_returnsEmpty_uiShowsCategories() {
        assertEquals(0, filter("").size)
        assertEquals(0, filter("   ").size)
    }

    @Test
    fun matchesCategoryTitle() {
        assertTrue(filter("appear").any { it.page == SettingsPage.APPEARANCE } ||
            filter("外观").any { it.page == SettingsPage.APPEARANCE })
        assertTrue(filter("外观").any { it.page == SettingsPage.APPEARANCE })
    }

    @Test
    fun matchesKeywordsAndSection() {
        assertTrue(filter("续播").any { it.titleRes == R.string.resume_last_playback_on_launch })
        // section title from resources
        val behaviorHits = filter("behavior") + filter("播放行为")
        assertTrue(behaviorHits.any { it.sectionRes == R.string.playback_behavior })
    }

    @Test
    fun noMatch_returnsEmpty() {
        assertEquals(0, filter("zzzz-not-a-setting").size)
    }

    /** E2：中文关键词 → 车机 / 悬浮窗设置入口。 */
    @Test
    fun chineseKeywords_hitCarAndOverlay() {
        assertTrue(
            "车载应命中外观→车载模式",
            filter("车载").any {
                it.page == SettingsPage.APPEARANCE && it.titleRes == R.string.car_mode
            },
        )
        assertTrue(
            "悬浮应命中悬浮歌词页",
            filter("悬浮").any { it.page == SettingsPage.OVERLAY },
        )
    }

    @Test
    fun queryIsTrimmedAndCaseInsensitive() {
        assertTrue(filter("  APPEAR  ").any { it.page == SettingsPage.APPEARANCE } ||
            filter("外观").any { it.page == SettingsPage.APPEARANCE })
        assertTrue(filter("CAR").any { it.titleRes == R.string.car_mode })
        assertTrue(filter(" Overlay ").any { it.page == SettingsPage.OVERLAY })
    }

    @Test
    fun catalogCoversSixRootCategoriesAndOverlay() {
        val pages = catalog.map { it.page }.toSet()
        listOf(
            SettingsPage.APPEARANCE,
            SettingsPage.PLAYBACK,
            SettingsPage.LYRICS,
            SettingsPage.LIBRARY,
            SettingsPage.ABOUT,
            SettingsPage.LAB,
        ).forEach { page ->
            assertTrue("目录应覆盖 $page", pages.contains(page))
        }
        assertTrue("悬浮窗设置入口必须可搜", pages.contains(SettingsPage.OVERLAY))
        assertFalse("主页本身不是可搜条目", pages.contains(SettingsPage.ROOT))
    }

    @Test
    fun lowFrequencyEntries_areSearchableByAlias() {
        // 悬浮歌词细项：对齐 / 行数 / 颜色 / 侧钮 / 按应用隐藏 / 恢复默认
        assertTrue(filter("对齐").any { it.titleRes == R.string.floating_lyric_alignment && it.page == SettingsPage.OVERLAY })
        assertTrue(filter("行数").any { it.titleRes == R.string.floating_lyric_lines && it.page == SettingsPage.OVERLAY })
        assertTrue(filter("描边").any { it.titleRes == R.string.background_color && it.page == SettingsPage.OVERLAY } ||
            filter("背景颜色").any { it.titleRes == R.string.background_color })
        assertTrue(filter("侧钮").any { it.titleRes == R.string.oh_show_handles })
        assertTrue(filter("隐藏").any { it.titleRes == R.string.hide_while_360_pano || it.titleRes == R.string.apps_without_the_overlay })
        assertTrue(filter("默认").any { it.titleRes == R.string.restore_all_defaults })
        // 播放 / 外观 / 曲库 / 关于 / 在线 / 实验室 低频项
        assertTrue(filter("焦点").any { it.titleRes == R.string.focus_loss_mode && it.page == SettingsPage.PLAYBACK })
        assertTrue(filter("单曲循环").any { it.titleRes == R.string.default_play_mode_title && it.page == SettingsPage.PLAYBACK })
        assertTrue(filter("队列").any { it.titleRes == R.string.queue_end_pause_title && it.page == SettingsPage.PLAYBACK })
        assertTrue(filter("静音").any { it.titleRes == R.string.mute_auto_pause_title && it.page == SettingsPage.PLAYBACK })
        assertTrue(filter("dynamic color").any { it.titleRes == R.string.material_you && it.page == SettingsPage.APPEARANCE })
        assertTrue(filter("黑名单").any { it.titleRes == R.string.scan_blocklist && it.page == SettingsPage.LIBRARY })
        assertTrue(filter("保活").any { it.titleRes == R.string.battery_optimization && it.page == SettingsPage.ABOUT })
        assertTrue(filter("音源").any { it.titleRes == R.string.online_manage_sources && it.page == SettingsPage.ONLINE_HUB })
        assertTrue(filter("下载管理").any { it.titleRes == R.string.download_manager_title && it.page == SettingsPage.ONLINE_HUB })
        assertTrue(filter("wifi").any { it.titleRes == R.string.online_auto_update_wifi_title || it.titleRes == R.string.online_download_wifi_title })
        assertTrue(filter("日志").any { it.titleRes == R.string.show_debug_tools && it.page == SettingsPage.DIAGNOSIS })
        assertTrue(filter("蓝牙歌词").any { it.titleRes == R.string.bt_car_lyric_title && it.page == SettingsPage.LAB })
    }

    @Test
    fun catalogEntries_haveUniqueTitleAndSection() {
        val keys = catalog.map { Triple(it.page, it.titleRes, it.sectionRes) }
        assertEquals("目录不应有重复条目：${keys.size - keys.toSet().size}", keys.size, keys.toSet().size)
        assertTrue("低频子项补全后目录应超过 60 条", catalog.size >= 60)
    }

    // ================================================================ v1.3.84 P2 组名可搜

    @Test
    fun groupNamesAndKeywords_areSearchable() {
        // 搜「维护」→ 命中「关于与维护」组内条目（含诊断、实验室等子页按父级归组）
        val maintain = filter("维护")
        assertTrue(maintain.any { it.page == SettingsPage.ABOUT })
        assertTrue(maintain.any { it.page == SettingsPage.DIAGNOSIS })
        assertTrue(maintain.any { it.page == SettingsPage.LAB })
        assertTrue(
            "含「维护」的命中项都应属于关于与维护组",
            maintain.all { it.page.searchGroup() == SettingsGroup.ABOUT_MAINTENANCE },
        )

        // 搜组名「常用」→ 播放 / 歌词 / 曲库与存储及悬浮歌词子页
        val common = filter("常用")
        assertTrue(common.any { it.page == SettingsPage.PLAYBACK })
        assertTrue(common.any { it.page == SettingsPage.LYRICS })
        assertTrue(common.any { it.page == SettingsPage.LIBRARY })
        assertTrue(common.all { it.page.searchGroup() == SettingsGroup.FREQUENT })

        // 搜组名「在线与设备」→ 在线播放 + 外观
        val device = filter("在线与设备")
        assertTrue(device.any { it.page == SettingsPage.ONLINE_HUB })
        assertTrue(device.any { it.page == SettingsPage.APPEARANCE })
        assertTrue(device.all { it.page.searchGroup() == SettingsGroup.ONLINE_DEVICE })
        // 英文别名同样可搜
        assertTrue(filter("maintain").any { it.page == SettingsPage.ABOUT })
    }
}
