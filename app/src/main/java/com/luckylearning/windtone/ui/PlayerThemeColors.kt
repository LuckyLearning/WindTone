package com.luckylearning.windtone.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

/**
 * v1.3.84 播放页统一主题：背景 / 遮罩按当前 `MaterialTheme.colorScheme` 的明暗分支。
 *
 * 统一主题前手机播放页被 [com.luckylearning.windtone.ui.theme.PhonePlayerColors] 锁死深色，
 * 这些参数只服务深色一种情况；现在浅色主题下也要可读，所以把「深色沿用旧值、浅色另给一套」
 * 收成纯函数，方便 JVM 单测钉住对比度（见 `PlayerContrastTest`）。
 */

/** 播放页是否深色主题：按当前主题背景亮度判定（手机 / 车机同一判据）。 */
internal fun isDarkPlayerTheme(background: Color): Boolean = background.luminance() < 0.5f

/**
 * 封面遮罩的三段 alpha（从上到下）。
 * 深色沿用 v1.3.83 的 0.38 / 0.55 / 0.78；浅色加重到 0.58 / 0.74 / 0.88，压住亮封面保证正文可读。
 */
internal fun playerScrimAlphas(dark: Boolean): List<Float> =
    if (dark) listOf(0.38f, 0.55f, 0.78f) else listOf(0.58f, 0.74f, 0.88f)

/** 背景渐变（background → primary）前两段的混色比；浅色降低混比，避免粉底吞掉正文对比度。 */
internal fun playerBgMix(dark: Boolean): Pair<Float, Float> =
    if (dark) 0.32f to 0.10f else 0.10f to 0.04f

/** 背景渐变三段色（末段固定为纯 background）。 */
internal fun playerBgStops(background: Color, primary: Color, dark: Boolean): List<Color> {
    val (top, mid) = playerBgMix(dark)
    return listOf(
        lerp(background, primary, top),
        lerp(background, primary, mid),
        background,
    )
}

/**
 * 歌词次级文字色（上下句 / 翻译）。
 *
 * 深色沿用 `onSurfaceVariant`；浅色主题的 `onSurfaceVariant` 对 `background` 仅约 2.99:1，
 * 叠上背景渐变后更低，因此向 `onBackground` 混 20%（约 4.2:1）以满足 ≥ 3:1 的验收口径。
 */
internal fun lyricSecondaryColor(background: Color, onBackground: Color, onSurfaceVariant: Color): Color =
    if (isDarkPlayerTheme(background)) onSurfaceVariant
    else lerp(onSurfaceVariant, onBackground, 0.20f)

/** 遮罩颜色：深色用黑；浅色用主题背景色（同色系压淡封面，不把画面压脏）。 */
internal fun playerScrimColor(dark: Boolean, background: Color): Color =
    if (dark) Color.Black else background

/** WCAG 相对亮度对比度（1.0 ~ 21.0）。 */
internal fun contrastRatio(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    val hi = maxOf(la, lb)
    val lo = minOf(la, lb)
    return (hi + 0.05f) / (lo + 0.05f)
}

/** 把 [over] 以 [alpha] 叠到 [base] 上得到的实际颜色（与绘制混合一致）。 */
internal fun blendOver(base: Color, over: Color, alpha: Float): Color = Color(
    red = over.red * alpha + base.red * (1f - alpha),
    green = over.green * alpha + base.green * (1f - alpha),
    blue = over.blue * alpha + base.blue * (1f - alpha),
    alpha = 1f,
)
