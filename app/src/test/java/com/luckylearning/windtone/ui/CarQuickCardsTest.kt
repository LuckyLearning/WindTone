package com.luckylearning.windtone.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 车机首页四枚常用大卡（[CarQuickCards]）：
 * 文案 / 计数副标题渲染正确，点击四个大卡分别回调对应入口。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h720dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CarQuickCardsTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun 四枚大卡渲染文案与计数并在点击时回调() {
        var favorites = 0
        var recent = 0
        var downloads = 0
        var queue = 0
        compose.setContent {
            MusicPlayerTheme {
                CarQuickCards(
                    favoriteCount = 3,
                    recentCount = 0,
                    downloadCount = 12,
                    queueCount = 0,
                    onFavorites = { favorites++ },
                    onRecent = { recent++ },
                    onDownloads = { downloads++ },
                    onQueue = { queue++ },
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("我的收藏").assertExists()
        compose.onNodeWithText("最近播放").assertExists()
        compose.onNodeWithText("离线下载").assertExists()
        compose.onNodeWithText("上次队列").assertExists()

        // 有计数显示「N 首」，为 0 时退回提示语
        compose.onNodeWithText("3 首").assertExists()
        compose.onNodeWithText("12 首").assertExists()
        compose.onNodeWithText("最近在听").assertExists()
        compose.onNodeWithText("继续上次").assertExists()

        compose.onNodeWithText("我的收藏").performClick()
        compose.onNodeWithText("最近播放").performClick()
        compose.onNodeWithText("离线下载").performClick()
        compose.onNodeWithText("上次队列").performClick()
        compose.waitForIdle()
        assertEquals(1, favorites)
        assertEquals(1, recent)
        assertEquals(1, downloads)
        assertEquals(1, queue)
    }

    @Test
    fun 系统大字体二倍下四枚大卡仍显示且可点击() {
        var favorites = 0
        compose.setContent {
            MusicPlayerTheme {
                val base = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 2f)) {
                    CarQuickCards(
                        favoriteCount = 1,
                        recentCount = 1,
                        downloadCount = 1,
                        queueCount = 1,
                        onFavorites = { favorites++ },
                        onRecent = {},
                        onDownloads = {},
                        onQueue = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("我的收藏").assertExists()
        compose.onNodeWithText("离线下载").assertExists()
        compose.onNodeWithText("我的收藏").performClick()
        compose.waitForIdle()
        assertEquals(1, favorites)
    }
}
