package com.luckylearning.windtone.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.data.db.MusicDb
import com.luckylearning.windtone.data.online.OnlineCatalog
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 洛雪页不再用顶栏 Tab。分区由左侧菜单推进来的 [LxFrame] 决定，
 * 返回只在还有子页或上一个分区时出现。
 *
 * ⚠️ DB 必须在测试里自己接管（`MusicDb.testOverride`）：页面会异步读搜索历史，
 * 这个查询不受 Compose 的 idle 判定约束。用真实库文件时，Robolectric 在测试收尾
 * 关闭连接，而那次查询可能还在跑，于是整条用例报 `Illegal connection pointer` ——
 * 与产品逻辑无关的时序脆性，注入后由本类控制生命周期即可。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-w360dp-h900dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OnlinePageNavTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var db: MusicDb

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, MusicDb::class.java).build()
        MusicDb.testOverride = db
        // 固定一份「全部用常量表」的快照：不探测线上接口，榜单名字与顺序可预期
        OnlineCatalog.testSnapshot = OnlineCatalog.merge(emptyList())
    }

    @After
    fun tearDown() {
        MusicDb.testOverride = null
        OnlineCatalog.testSnapshot = null
    }

    @Test
    fun searchSectionHasNoTopTabs() {
        compose.setContent {
            MusicPlayerTheme {
                OnlinePage(
                    place = LxFrame(LxSection.SEARCH),
                    canPop = false,
                    onBack = {},
                    onOpenDetail = {},
                    onSelectSection = {},
                    onPlay = { _, _, _ -> },
                    onOpenDrawer = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("搜索歌曲或歌手").assertIsDisplayed()
        compose.onNodeWithText("排行榜").assertDoesNotExist()
        compose.onNodeWithText("音源管理").assertDoesNotExist()
        compose.onNodeWithContentDescription("返回").assertDoesNotExist()
    }

    @Test
    fun boardsSectionShowsBoardNamesAndBackPops() {
        var backed = false
        compose.setContent {
            MusicPlayerTheme {
                OnlinePage(
                    place = LxFrame(LxSection.BOARDS),
                    canPop = true,
                    onBack = { backed = true },
                    onOpenDetail = {},
                    onSelectSection = {},
                    onPlay = { _, _, _ -> },
                    onOpenDrawer = {},
                )
            }
        }
        compose.waitForIdle()
        // 断言一个唯一且在第一屏内的榜名：「飙升榜」会同时命中酷我的「飙升榜」与
        // 酷狗的「酷狗飙升榜」（onNodeWithText 是包含匹配），换成一词一义的更稳。
        compose.onNodeWithText("会员畅听榜").assertIsDisplayed()
        compose.onNodeWithText("搜索歌曲或歌手").assertDoesNotExist()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.waitForIdle()
        assertTrue(backed)
    }

    @Test
    fun sourceSectionIsAPageNotADialog() {
        compose.setContent {
            MusicPlayerTheme {
                OnlinePage(
                    place = LxFrame(LxSection.SOURCES),
                    canPop = true,
                    onBack = {},
                    onOpenDetail = {},
                    onSelectSection = {},
                    onPlay = { _, _, _ -> },
                    onOpenDrawer = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("从网址导入").assertIsDisplayed()
        compose.onNodeWithText("搜索歌曲或歌手").assertDoesNotExist()
    }
}
