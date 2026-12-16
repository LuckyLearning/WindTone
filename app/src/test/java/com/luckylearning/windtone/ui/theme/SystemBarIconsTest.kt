package com.luckylearning.windtone.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 系统栏图标明暗只由「背景够不够亮」决定（Material 的 0.5 luminance 分界）。
 *
 * 这个方向一旦写反，表现是「浅色主题下手势条/三键是白的、几乎看不见」——
 * 纯视觉问题，编译与单测都不会报，真机上才看得出来。所以把方向钉在这里。
 *
 * 数值取自 Theme.kt 的两套默认配色：
 *  · LightColors.background = 0xFFF5F5F7
 *  · DarkColors.background  = 0xFF000000
 */
class SystemBarIconsTest {

    @Test
    fun `浅色主题背景配深色图标`() {
        assertTrue(systemBarIconsShouldBeDark(Color(0xFFF5F5F7)))
        // 封面取色后背景会被轻轻染色，仍属浅色区间，不能因此翻成白图标
        assertTrue(systemBarIconsShouldBeDark(Color(0xFFFFF4E8)))
    }

    @Test
    fun `深色主题背景配浅色图标`() {
        assertFalse(systemBarIconsShouldBeDark(Color(0xFF000000)))
        assertFalse(systemBarIconsShouldBeDark(Color(0xFF17161D)))
    }

    @Test
    fun `中间调按 Material 分界取浅色图标`() {
        // 0x767680 的线性亮度约 0.19，远在 0.5 以下 —— 深色图标会糊在底上
        assertFalse(systemBarIconsShouldBeDark(Color(0xFF767680)))
    }
}
