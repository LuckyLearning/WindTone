package com.luckylearning.windtone.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.luckylearning.windtone.ui.theme.DarkColors
import com.luckylearning.windtone.ui.theme.LightColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.3.84 播放页统一主题后的对比度回归（纯 JVM，不依赖 Robolectric）。
 *
 * 口径来自规划 §1.1 / §5.2：
 *  - 浅色主题下正文（onBackground）对「最坏情况封面遮罩」≥ 4.5:1；
 *  - 次级文字（上下句 / 翻译）≥ 3.0:1；
 *  - 深色主题的遮罩三段 alpha 与背景渐变混比沿用 v1.3.83，不改观感。
 */
class PlayerContrastTest {

    private val light = LightColors
    private val dark = DarkColors

    @Test
    fun `深色遮罩与背景混比沿用旧值`() {
        assertEquals(listOf(0.38f, 0.55f, 0.78f), playerScrimAlphas(true))
        assertEquals(0.32f to 0.10f, playerBgMix(true))
        assertEquals(
            listOf(
                lerp(dark.background, dark.primary, 0.32f),
                lerp(dark.background, dark.primary, 0.10f),
                dark.background,
            ),
            playerBgStops(dark.background, dark.primary, dark = true),
        )
        assertEquals(Color.Black, playerScrimColor(true, dark.background))
        assertTrue(isDarkPlayerTheme(dark.background))
    }

    @Test
    fun `浅色遮罩比深色更实且自上而下递进`() {
        val lightAlphas = playerScrimAlphas(false)
        val darkAlphas = playerScrimAlphas(true)
        assertEquals(3, lightAlphas.size)
        assertEquals(listOf(0.58f, 0.74f, 0.88f), lightAlphas)
        assertTrue(lightAlphas.zipWithNext().all { (a, b) -> b > a })
        assertTrue(lightAlphas.zip(darkAlphas).all { (l, d) -> l > d })
        assertEquals(0.10f to 0.04f, playerBgMix(false))
        assertEquals(light.background, playerScrimColor(false, light.background))
    }

    @Test
    fun `浅色主题最坏封面下正文与次级文字对比度达标`() {
        // 最坏情况：纯白封面（最亮）叠浅色主题的遮罩，三段停靠点逐个校验
        val secondary = lyricSecondaryColor(
            light.background, light.onBackground, light.onSurfaceVariant,
        )
        val scrim = playerScrimColor(false, light.background)
        playerScrimAlphas(false).forEach { alpha ->
            val bg = blendOver(Color.White, scrim, alpha)
            assertTrue(
                "onBackground 对遮罩 alpha=$alpha 仅 ${contrastRatio(light.onBackground, bg)}:1",
                contrastRatio(light.onBackground, bg) >= 4.5f,
            )
            assertTrue(
                "歌词次级色对遮罩 alpha=$alpha 仅 ${contrastRatio(secondary, bg)}:1",
                contrastRatio(secondary, bg) >= 3.0f,
            )
        }
    }

    @Test
    fun `浅色主题背景渐变上正文与次级文字达标`() {
        val secondary = lyricSecondaryColor(
            light.background, light.onBackground, light.onSurfaceVariant,
        )
        playerBgStops(light.background, light.primary, dark = false).forEach { stop ->
            assertTrue(
                "onBackground 对渐变停靠点仅 ${contrastRatio(light.onBackground, stop)}:1",
                contrastRatio(light.onBackground, stop) >= 4.5f,
            )
            assertTrue(
                "歌词次级色对渐变停靠点仅 ${contrastRatio(secondary, stop)}:1",
                contrastRatio(secondary, stop) >= 3.0f,
            )
        }
    }

    @Test
    fun `深色主题歌词次级色维持 onSurfaceVariant`() {
        assertEquals(
            dark.onSurfaceVariant,
            lyricSecondaryColor(dark.background, dark.onBackground, dark.onSurfaceVariant),
        )
    }
}
