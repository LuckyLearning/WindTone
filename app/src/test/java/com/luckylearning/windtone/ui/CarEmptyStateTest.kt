package com.luckylearning.windtone.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.data.ScanScope
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 车机空态 / 无结果态触控目标：行驶中要按得准，主/次按钮需 ≥ 76dp 高、≥ 240dp 宽
 * （与 CAR_TOUCH_TARGET、无歌词「搜索歌词」主按钮同一口径）；手机档保持原尺寸。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1024dp-h600dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CarEmptyStateTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun 车机无结果态主按钮满足大触控目标并可点击() {
        var cleared = 0
        compose.setContent {
            MusicPlayerTheme(darkTheme = true) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    EmptyHint(
                        title = "没有匹配的结果",
                        subtitle = "换个关键词试试",
                        actionLabel = "清除搜索",
                        onAction = { cleared++ },
                        carMode = true,
                    )
                }
            }
        }
        compose.waitForIdle()
        val button = compose.onNodeWithText("清除搜索")
        button.assertExists()
        button.assertHeightIsAtLeast(76.dp)
        button.assertWidthIsAtLeast(240.dp)
        button.performClick()
        compose.waitForIdle()
        assertEquals(1, cleared)
    }

    @Test
    fun 车机空库引导的两个按钮都满足大触控目标() {
        compose.setContent {
            MusicPlayerTheme(darkTheme = true) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    LibraryEmptyHint(
                        scanScope = ScanScope.FOLDERS,
                        granted = true,
                        onImportFolder = {},
                        onFullScan = {},
                        onOpenScanScope = {},
                        carMode = true,
                    )
                }
            }
        }
        compose.waitForIdle()
        val primary = compose.onNodeWithText("添加文件夹")
        primary.assertExists()
        primary.assertHeightIsAtLeast(76.dp)
        primary.assertWidthIsAtLeast(240.dp)
        val secondary = compose.onNodeWithText("扫描范围设置")
        secondary.assertExists()
        secondary.assertHeightIsAtLeast(76.dp)
        secondary.assertWidthIsAtLeast(240.dp)
    }

    @Test
    fun 车机首次进入扫描引导按钮满足大触控目标() {
        compose.setContent {
            MusicPlayerTheme(darkTheme = true) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    ScanSetupView(
                        scanning = false,
                        statusText = "",
                        onFullScan = {},
                        onPickFolder = {},
                        carMode = true,
                    )
                }
            }
        }
        compose.waitForIdle()
        val full = compose.onNodeWithText("扫描全盘音乐")
        full.assertExists()
        full.assertHeightIsAtLeast(76.dp)
        full.assertWidthIsAtLeast(240.dp)
        val pick = compose.onNodeWithText("选择音乐目录")
        pick.assertExists()
        pick.assertHeightIsAtLeast(76.dp)
        pick.assertWidthIsAtLeast(240.dp)
    }

    @Test
    fun 手机空态保持默认尺寸不强制76dp() {
        compose.setContent {
            MusicPlayerTheme {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    EmptyHint(
                        title = "没有匹配的结果",
                        subtitle = "换个关键词试试",
                        actionLabel = "清除搜索",
                        onAction = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("清除搜索").assertExists()
        compose.onNodeWithText("没有匹配的结果").assertExists()
    }
}
