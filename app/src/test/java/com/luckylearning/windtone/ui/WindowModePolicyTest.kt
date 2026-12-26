package com.luckylearning.windtone.ui

import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.data.PlayerPane
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 7 分屏底部留白策略 + 播放页默认页规则。
 *
 * 纯函数守卫：
 *  · 全屏时保留车机 Dock 让位（56dp）；7 分屏 / 小窗只保留系统导航栏 insets；
 *  · 「播放页默认进入歌词页」开关打开时，进入播放页与切歌归位都落歌词页，否则落图片页。
 */
class WindowModePolicyTest {

    @Test
    fun `全屏时保留 Dock 让位且与导航栏取大值`() {
        assertEquals(56.dp, bottomSafePadding(navigationBottom = 0.dp, dockReserved = 56.dp, fullScreen = true))
        assertEquals(64.dp, bottomSafePadding(navigationBottom = 64.dp, dockReserved = 56.dp, fullScreen = true))
    }

    @Test
    fun `7分屏时不额外留 Dock 让位只保留系统导航栏`() {
        assertEquals(0.dp, bottomSafePadding(navigationBottom = 0.dp, dockReserved = 56.dp, fullScreen = false))
        assertEquals(24.dp, bottomSafePadding(navigationBottom = 24.dp, dockReserved = 56.dp, fullScreen = false))
    }

    @Test
    fun `多窗口或窗口小于最大可用尺寸都不算全屏`() {
        assertTrue(windowFillsScreen(false, 1920, 1080, 1920, 1080))
        assertFalse(windowFillsScreen(true, 1920, 1080, 1920, 1080))
        assertFalse("7 分屏宽度小于整屏", windowFillsScreen(false, 1344, 1080, 1920, 1080))
        assertFalse("高度被分屏裁掉也算非全屏", windowFillsScreen(false, 1920, 900, 1920, 1080))
    }

    @Test
    fun `播放页默认页跟随歌词页开关`() {
        assertEquals(PlayerPane.ART, PlayerPane.entry(defaultLyrics = false))
        assertEquals(PlayerPane.LYRICS, PlayerPane.entry(defaultLyrics = true))
    }
}
