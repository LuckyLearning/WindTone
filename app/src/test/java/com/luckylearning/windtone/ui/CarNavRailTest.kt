package com.luckylearning.windtone.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.R
import com.luckylearning.windtone.state.LibraryView
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 车机左侧常驻导航（v1.3.84 P3）：96dp 图标栏。
 *
 * 融合后左导航不再按音源模式整组切换：搜索 / 歌单 / 排行榜 / 我的 +
 * 云盘 / 扫描范围 / 设置都在同一份菜单里，与手机底部 tab 读同一批数据。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CarNavRailTest {

    @get:Rule
    val compose = createComposeRule()

    private val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()

    private val aliyunLabel: String get() = ctx.getString(R.string.drawer_aliyun)
    private val scanLabel: String get() = ctx.getString(R.string.drawer_scan_scope)
    private val settingsLabel: String get() = ctx.getString(R.string.drawer_settings)

    private fun viewLabel(view: LibraryView): String =
        ctx.getString(carViewLabelRes(view))

    private fun render(
        current: LibraryView = LibraryView.SONGS,
        aliyunActive: Boolean = false,
        onOpenAliyun: () -> Unit = {},
        onSelect: (LibraryView) -> Unit = {},
        onOpenSettings: () -> Unit = {},
        onOpenScanScope: () -> Unit = {},
        onlineActive: Boolean = false,
        lxSection: LxSection = LxSection.SEARCH,
        onSelectLx: (LxSection) -> Unit = {},
    ) {
        compose.setContent {
            MusicPlayerTheme {
                CarNavRail(
                    current = current,
                    onSelect = onSelect,
                    onOpenSettings = onOpenSettings,
                    aliyunActive = aliyunActive,
                    onOpenAliyun = onOpenAliyun,
                    onOpenScanScope = onOpenScanScope,
                    onlineActive = onlineActive,
                    lxSection = lxSection,
                    onSelectLx = onSelectLx,
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `96dp图标栏渲染七个一级入口且本地视图不进栏`() {
        render()
        listOf("搜索", "歌单", "排行榜", "我的列表", aliyunLabel, scanLabel, settingsLabel).forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
        compose.onNodeWithText(viewLabel(LibraryView.SONGS)).assertDoesNotExist()
        compose.onNodeWithText("音源管理").assertDoesNotExist()
        compose.onNodeWithTag("car_nav_rail").assertWidthIsEqualTo(96.dp)
        // 触控目标：单项高度 ≥ 76dp
        compose.onNodeWithText("搜索").assertHeightIsAtLeast(76.dp)
    }

    @Test
    fun `云盘入口可点击`() {
        var opened = false
        render(aliyunActive = true, onOpenAliyun = { opened = true })
        compose.onNodeWithText(aliyunLabel).assertIsDisplayed()
        compose.onNodeWithText(aliyunLabel).performClick()
        compose.waitForIdle()
        assertTrue("点云盘应打开阿里云盘页", opened)
    }

    @Test
    fun `点排行榜切到榜单分区`() {
        var section: LxSection? = null
        render(onlineActive = true, lxSection = LxSection.SEARCH, onSelectLx = { section = it })
        listOf("搜索", "歌单", "排行榜", "我的列表").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
        compose.onNodeWithText("排行榜").performClick()
        compose.waitForIdle()
        assertTrue(section == LxSection.BOARDS)
    }

    @Test
    fun `选中项有选中语义且其余项未选中`() {
        render(onlineActive = true, lxSection = LxSection.SEARCH)
        compose.onNodeWithText("搜索").assertIsSelected()
        compose.onNodeWithText("歌单").assertIsNotSelected()
        compose.onNodeWithText(aliyunLabel).assertIsNotSelected()
        compose.onNodeWithText(settingsLabel).assertIsNotSelected()
    }

    @Test
    fun `图标栏项可获焦并显示焦点态`() {
        render()
        compose.onNodeWithText("搜索").performSemanticsAction(SemanticsActions.RequestFocus)
        compose.waitForIdle()
        compose.onNodeWithText("搜索").assertIsFocused()
    }
}
