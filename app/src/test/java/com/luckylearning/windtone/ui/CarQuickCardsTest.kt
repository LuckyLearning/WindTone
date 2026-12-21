package com.luckylearning.windtone.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 车机首页两枚常用大卡（[CarQuickCards]，v1.3.84 P3 四枚收敛为两枚）：
 * 文案 / 计数副标题渲染正确，点击两枚卡分别回调对应入口。
 * 原「离线下载 / 上次队列」两枚的回收路径见 `docs/方案-界面信息架构优化.md` §5.4。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h720dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CarQuickCardsTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun 两枚大卡渲染文案与计数并在点击时回调() {
        var favorites = 0
        var recent = 0
        compose.setContent {
            MusicPlayerTheme {
                CarQuickCards(
                    favoriteCount = 3,
                    recentCount = 0,
                    onFavorites = { favorites++ },
                    onRecent = { recent++ },
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("我的收藏").assertExists()
        compose.onNodeWithText("最近播放").assertExists()
        // 已移除的两枚卡不再出现
        compose.onNodeWithText("离线下载").assertDoesNotExist()
        compose.onNodeWithText("上次队列").assertDoesNotExist()

        // 有计数显示「N 首」，为 0 时退回提示语
        compose.onNodeWithText("3 首").assertExists()
        compose.onNodeWithText("最近在听").assertExists()

        compose.onNodeWithText("我的收藏").performClick()
        compose.onNodeWithText("最近播放").performClick()
        compose.waitForIdle()
        assertEquals(1, favorites)
        assertEquals(1, recent)
    }

    @Test
    fun 系统大字体二倍下两枚大卡仍显示且可点击() {
        var favorites = 0
        compose.setContent {
            MusicPlayerTheme {
                val base = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 2f)) {
                    CarQuickCards(
                        favoriteCount = 1,
                        recentCount = 1,
                        onFavorites = { favorites++ },
                        onRecent = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("我的收藏").assertExists()
        compose.onNodeWithText("最近播放").assertExists()
        compose.onNodeWithText("我的收藏").performClick()
        compose.waitForIdle()
        assertEquals(1, favorites)
    }
}
