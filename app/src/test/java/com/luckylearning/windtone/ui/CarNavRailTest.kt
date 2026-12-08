package com.luckylearning.windtone.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.SourceMode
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
 * 车机左侧常驻导航。
 *
 * 融合后左导航不再按音源模式整组切换：搜索 / 歌单 / 排行榜 / 我的 +
 * 云盘 / 设置都在同一份菜单里，与手机底部 tab 读同一批数据。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CarNavRailTest {

    @get:Rule
    val compose = createComposeRule()

    private val aliyunLabel: String
        get() = ApplicationProvider.getApplicationContext<android.content.Context>()
            .getString(R.string.drawer_aliyun)

    private fun viewLabel(view: LibraryView): String =
        ApplicationProvider.getApplicationContext<android.content.Context>()
            .getString(carViewLabelRes(view))

    private fun render(
        current: LibraryView = LibraryView.SONGS,
        aliyunActive: Boolean = false,
        onOpenAliyun: () -> Unit = {},
        onSelect: (LibraryView) -> Unit = {},
        sourceMode: SourceMode = SourceMode.LOCAL,
        onlineActive: Boolean = false,
        lxSection: LxSection = LxSection.SEARCH,
        onSelectLx: (LxSection) -> Unit = {},
    ) {
        compose.setContent {
            MusicPlayerTheme {
                CarNavRail(
                    current = current,
                    onSelect = onSelect,
                    onOpenSettings = {},
                    aliyunActive = aliyunActive,
                    onOpenAliyun = onOpenAliyun,
                    sourceMode = sourceMode,
                    onlineActive = onlineActive,
                    lxSection = lxSection,
                    onSelectLx = onSelectLx,
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `融合后左导航同时有内容分区和云盘`() {
        render()
        listOf("搜索", "歌单", "排行榜", "我的列表", aliyunLabel).forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
        compose.onNodeWithText(viewLabel(LibraryView.SONGS)).assertDoesNotExist()
        compose.onNodeWithText("音源管理").assertDoesNotExist()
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
}
