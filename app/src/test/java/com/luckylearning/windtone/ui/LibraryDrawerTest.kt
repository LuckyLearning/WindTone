package com.luckylearning.windtone.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.luckylearning.windtone.state.LibraryView
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 抽屉的冒烟回归。
 *
 * 融合后抽屉不再是主导航（底部三 tab 才是），它只承载低频项：
 * 搜索 / 歌单 / 排行榜 / 我的列表 + 云盘 / 扫描范围 / 设置。
 * 本地曲库视图已从抽屉移除，改为「我的 → 本地音乐」子页。
 *
 * ⚠️ 三个 Robolectric 上的坑（都踩过，别删）：
 *  1. 必须给窗口尺寸，否则节点 size 为 0，`assertIsDisplayed()` 会失败；
 *  2. 一个测试只能调一次 `setContent`，换状态用 `mutableStateOf` 驱动重组；
 *  3. 必须开 NATIVE 图形模式，否则带 shadow 的祖先会让整棵子树收不到触摸。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-w360dp-h900dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryDrawerTest {

    @get:Rule
    val compose = createComposeRule()

    private class Recorder {
        var closed = false
        var scanScope = false
        var settings = false
        var aliyun = false
        var online = false
        var lx: LxSection? = null
    }

    private fun renderOpen(
        lxSection: LxSection = LxSection.SEARCH,
        aliyunActive: Boolean = false,
    ): Recorder {
        val rec = Recorder()
        compose.setContent {
            MusicPlayerTheme {
                LibraryDrawer(
                    open = true,
                    currentView = LibraryView.SONGS,
                    onSelectView = {},
                    onOpenScanScope = { rec.scanScope = true },
                    onOpenSettings = { rec.settings = true },
                    onOpenAliyun = { rec.aliyun = true },
                    onOpenOnline = { rec.online = true },
                    onSelectLx = { rec.lx = it },
                    lxSection = lxSection,
                    aliyunActive = aliyunActive,
                    onClose = { rec.closed = true },
                )
            }
        }
        compose.waitForIdle()
        return rec
    }

    @Test
    fun closedDrawerRendersNothing() {
        compose.setContent {
            MusicPlayerTheme {
                LibraryDrawer(
                    open = false,
                    currentView = LibraryView.SONGS,
                    onSelectView = {},
                    onOpenScanScope = {},
                    onOpenSettings = {},
                    onClose = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("听风").assertDoesNotExist()
        compose.onNodeWithText("歌单").assertDoesNotExist()
    }

    /** 统一菜单：内容分区 + 低频项各一份，不再按音源模式整组切换 */
    @Test
    fun unifiedMenuShowsEverySectionOnce() {
        renderOpen()
        compose.onNode(hasTestTag("drawer_brand") and hasText("听风")).assertIsDisplayed()
        compose.onNodeWithText("WindTone · 本地音乐").assertIsDisplayed()
        compose.onAllNodesWithText("听风").assertCountEquals(2)
        compose.onNodeWithText("在线音乐").assertIsDisplayed()
        compose.onNodeWithText("更多").assertIsDisplayed()
        listOf("首页", "搜索", "歌单", "排行榜", "我的列表", "阿里云盘", "扫描范围", "设置").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
        // 音源管理收进设置，本地曲库视图收进「我的 → 本地音乐」。
        listOf("音源管理", "歌曲", "专辑", "歌手", "文件夹").forEach {
            compose.onNodeWithText(it).assertDoesNotExist()
        }
    }

    /** 首页是默认落点：抽屉点击「首页」回到 HOME，不叠加重复实例 */
    @Test
    fun tappingHomeSelectsHomeSectionAndClosesDrawer() {
        val rec = renderOpen(lxSection = LxSection.SHEETS)
        compose.onNodeWithText("首页").performClick()
        compose.waitForIdle()
        assertEquals(LxSection.HOME, rec.lx)
        assertTrue(rec.closed)
    }

    /** 点分区 = 开在线页 + 收起抽屉（否则遮罩还在，用户看不到自己刚选的页） */
    @Test
    fun tappingSectionSwitchesAndClosesDrawer() {
        val rec = renderOpen()
        compose.onNodeWithText("歌单").performClick()
        compose.waitForIdle()
        assertEquals(LxSection.SHEETS, rec.lx)
        assertTrue(rec.online)
        assertTrue(rec.closed)
    }

    @Test
    fun myListSectionIsItsOwnSection() {
        val rec = renderOpen()
        compose.onNodeWithText("我的列表").performClick()
        compose.waitForIdle()
        assertEquals(LxSection.MINE, rec.lx)
        assertTrue(rec.online)
    }

    @Test
    fun checkUpdateIsNotInDrawer() {
        renderOpen()
        compose.onNodeWithText("检查更新").assertDoesNotExist()
    }

    @Test
    fun tappingMoreItemsFiresTheirCallbacksAndCloses() {
        val rec = renderOpen()

        compose.onNodeWithText("扫描范围").performClick()
        compose.waitForIdle()
        assertTrue(rec.scanScope)
        assertTrue(rec.closed)

        compose.onNodeWithText("设置").performClick()
        compose.waitForIdle()
        assertTrue(rec.settings)
    }

    @Test
    fun tappingAliyunFiresItsCallbackAndCloses() {
        val rec = renderOpen(aliyunActive = true)
        compose.onNodeWithText("阿里云盘").performClick()
        compose.waitForIdle()
        assertTrue(rec.aliyun)
        assertTrue(rec.closed)
    }

    /** 云盘打开时在线分区不再同时高亮（与 Library 分支同一口径：!aliyunActive） */
    @Test
    fun aliyunActiveSuppressesLxSelection() {
        val item = SourceMenuItem.Lx(LxSection.SHEETS)
        assertFalse(SourceMenus.isSelected(item, LibraryView.SONGS, true, LxSection.SHEETS))
        assertTrue(SourceMenus.isSelected(item, LibraryView.SONGS, false, LxSection.SHEETS))
        assertFalse(SourceMenus.isSelected(item, LibraryView.SONGS, false, LxSection.SEARCH))
        // 云盘项本身仍按 aliyunActive 选中
        assertTrue(SourceMenus.isSelected(SourceMenuItem.Aliyun, LibraryView.SONGS, true, LxSection.SHEETS))
        // LOCAL 同为 Lx 项，云盘态下也不高亮
        assertFalse(
            SourceMenus.isSelected(
                SourceMenuItem.Lx(LxSection.LOCAL), LibraryView.SONGS, true, LxSection.LOCAL,
            ),
        )
    }
}
