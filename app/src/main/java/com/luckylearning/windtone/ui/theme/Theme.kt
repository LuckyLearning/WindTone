package com.luckylearning.windtone.ui.theme

import android.app.Activity
import android.os.Build
import android.view.Window
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.view.WindowCompat

/** Apple Music 粉红。只用在选中、主按钮和少量图标上。 */
internal val AccentPink = Color(0xFFFA2D48)
private val PinkContainer = Color(0xFFFFE4E8)

/**
 * 统一的圆角规范。
 * 此前各处手写 RoundedCornerShape(8/10/12/16/22.dp)，同一层级的卡片圆角不一致，
 * 视觉上显得零散。这里收敛成 5 档，全应用引用 Shapes token。
 *
 * UI v2：数值改从 [Radius] 读取，保证「圆角只有一处定义」（与 docs/ui/ui.css --r-* 对齐）。
 */
val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(Radius.xs),
    small = RoundedCornerShape(Radius.s),
    medium = RoundedCornerShape(Radius.m),
    large = RoundedCornerShape(Radius.l),
    extraLarge = RoundedCornerShape(Radius.xl),
)

internal val LightColors = lightColorScheme(
    primary = AccentPink,
    onPrimary = Color.White,
    primaryContainer = PinkContainer,
    onPrimaryContainer = Color(0xFF3D0A14),
    secondary = Color(0xFF6E6E73),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE5E5EA),
    onSecondaryContainer = Color(0xFF1D1D1F),
    tertiary = Color(0xFF8E8E93),
    background = Color(0xFFF5F5F7),
    onBackground = Color(0xFF1D1D1F),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1D1D1F),
    surfaceVariant = Color(0xFFE5E5EA),
    onSurfaceVariant = Color(0xFF8E8E93),
    outline = Color(0xFFC7C7CC),
    outlineVariant = Color(0xFFE5E5EA),
    error = Color(0xFFB3261E),
    onError = Color.White,
    surfaceDim = Color(0xFFE5E5EA),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFF5F5F7),
    surfaceContainerHigh = Color(0xFFECECF0),
    surfaceContainerHighest = Color(0xFFE5E5EA),
    inverseSurface = Color(0xFF1D1D1F),
    inverseOnSurface = Color(0xFFF5F5F7),
    inversePrimary = AccentPink,
)

internal val DarkColors = darkColorScheme(
    primary = AccentPink,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF3A1218),
    onPrimaryContainer = Color(0xFFFFD6DC),
    secondary = Color(0xFF8E8E93),
    onSecondary = Color(0xFF1D1D1F),
    secondaryContainer = Color(0xFF2C2C2E),
    onSecondaryContainer = Color(0xFFF5F5F7),
    tertiary = Color(0xFF8E8E93),
    background = Color(0xFF000000),
    onBackground = Color(0xFFF5F5F7),
    surface = Color(0xFF1C1C1E),
    onSurface = Color(0xFFF5F5F7),
    surfaceVariant = Color(0xFF2C2C2E),
    onSurfaceVariant = Color(0xFF8E8E93),
    outline = Color(0xFF3A3A3C),
    outlineVariant = Color(0xFF2C2C2E),
    error = Color(0xFFFF453A),
    onError = Color.Black,
    surfaceDim = Color(0xFF000000),
    surfaceBright = Color(0xFF2C2C2E),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF1C1C1E),
    surfaceContainer = Color(0xFF1C1C1E),
    surfaceContainerHigh = Color(0xFF2C2C2E),
    surfaceContainerHighest = Color(0xFF3A3A3C),
    inverseSurface = Color(0xFFF5F5F7),
    inverseOnSurface = Color(0xFF1D1D1F),
    inversePrimary = AccentPink,
)

/**
 * 手机播放页专用配色：白天和黑夜都保持深色。
 * 进度、当前句和主控件走白色，封面模糊层负责氛围，不跟系统浅色底。
 */
internal val PhonePlayerColors = darkColorScheme(
    primary = Color.White,
    onPrimary = Color.Black,
    primaryContainer = Color(0x33FFFFFF),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFF8E8E93),
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF2C2C2E),
    onSecondaryContainer = Color(0xFFE5E5EA),
    tertiary = Color(0xFF8E8E93),
    background = Color(0xFF000000),
    onBackground = Color(0xFFF5F5F7),
    surface = Color(0xFF1C1C1E),
    onSurface = Color(0xFFF5F5F7),
    surfaceVariant = Color(0xFF3A3A3C),
    onSurfaceVariant = Color(0xFF8E8E93),
    outline = Color(0xFF48484A),
    outlineVariant = Color(0xFF2C2C2E),
    error = Color(0xFFFF453A),
    onError = Color.Black,
    surfaceDim = Color(0xFF000000),
    surfaceBright = Color(0xFF2C2C2E),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF1C1C1E),
    surfaceContainer = Color(0xFF1C1C1E),
    surfaceContainerHigh = Color(0xFF2C2C2E),
    surfaceContainerHighest = Color(0xFF3A3A3C),
    inverseSurface = Color(0xFFF5F5F7),
    inverseOnSurface = Color(0xFF1D1D1F),
    inversePrimary = AccentPink,
)

/** 由封面主色派生的配色（跟随取色） */
private fun deriveScheme(seed: Color, dark: Boolean) = if (dark) {
    DarkColors.copy(
        primary = lighten(seed, 0.55f),
        onPrimary = darken(seed, 0.65f),
        primaryContainer = darken(seed, 0.25f),
        onPrimaryContainer = lighten(seed, 0.9f),
        // 背景/卡片也轻轻染上种子色，避免「背景是紫灰、按钮是封面色」的割裂感
        background = blend(DarkColors.background, seed, 0.05f),
        surface = blend(DarkColors.surface, seed, 0.06f),
        surfaceContainerLow = blend(DarkColors.surfaceContainerLow, seed, 0.07f),
        surfaceContainer = blend(DarkColors.surfaceContainer, seed, 0.08f),
        surfaceContainerHigh = blend(DarkColors.surfaceContainerHigh, seed, 0.09f),
        surfaceContainerHighest = blend(DarkColors.surfaceContainerHighest, seed, 0.10f),
        surfaceVariant = blend(DarkColors.surfaceVariant, seed, 0.08f),
    )
} else {
    LightColors.copy(
        primary = darken(seed, 0.1f),
        onPrimary = Color.White,
        primaryContainer = lighten(seed, 0.82f),
        onPrimaryContainer = darken(seed, 0.72f),
        background = blend(LightColors.background, seed, 0.035f),
        surfaceContainerLow = blend(LightColors.surfaceContainerLow, seed, 0.045f),
        surfaceContainer = blend(LightColors.surfaceContainer, seed, 0.055f),
        surfaceContainerHigh = blend(LightColors.surfaceContainerHigh, seed, 0.065f),
        surfaceContainerHighest = blend(LightColors.surfaceContainerHighest, seed, 0.075f),
    )
}

private fun lighten(c: Color, f: Float) =
    Color(
        red = c.red + (1f - c.red) * f,
        green = c.green + (1f - c.green) * f,
        blue = c.blue + (1f - c.blue) * f,
        alpha = 1f,
    )

private fun darken(c: Color, f: Float) =
    Color(red = c.red * (1f - f), green = c.green * (1f - f), blue = c.blue * (1f - f), alpha = 1f)

/** 把 seed 按 amount 比例混进基础色（amount 越大越靠近 seed 的色相） */
private fun blend(base: Color, seed: Color, amount: Float) = Color(
    red = base.red + (seed.red - base.red) * amount,
    green = base.green + (seed.green - base.green) * amount,
    blue = base.blue + (seed.blue - base.blue) * amount,
    alpha = 1f,
)

/** 系统栏底色：亮到该配深色图标？（0.5 是 Material 的明暗分界，与 Compose 一致） */
internal fun systemBarIconsShouldBeDark(background: Color): Boolean = background.luminance() > 0.5f

/**
 * 把状态栏 / 导航栏刷成主题背景色（**仅 API 34 及以下**）。
 *
 * 为什么不用 `enableEdgeToEdge()` 一把梭：`MainActivity` 里**已经**调了它，但它的作用是
 * 「让内容铺到系统栏下方」，不是「给系统栏上色」。本项目在 API 24~34 上要的是
 * **不透明、颜色跟随主题**的系统栏（车机上尤其明显：透明状态栏会让歌名压在时间上面）。
 *
 * API 35（targetSdk 也是 35）起系统强制 edge-to-edge，这两个 setter 已废弃且在
 * Android 15 上**实际无效** —— 那里真正生效的是 enableEdgeToEdge + 各页面自己吃
 * WindowInsets。所以调用点按版本分支：35+ 干脆不调（而不是调了等它被忽略），
 * 避免「以为上色了、其实没有」的错觉。
 *
 * `isNavigationBarContrastEnforced = false`：API 29 起系统会给半透明导航栏叠一层
 * 灰色兜底，浅色主题下会把我们配好的背景垫出一圈灰。我们给的是不透明色、图标明暗
 * 又在 [MusicPlayerTheme] 里显式设置，不需要这层兜底。
 */
@Suppress("DEPRECATION")
private fun applyOpaqueSystemBarColors(window: Window, background: Int) {
    window.statusBarColor = background
    window.navigationBarColor = background
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        window.isNavigationBarContrastEnforced = false
    }
}

@Composable
fun MusicPlayerTheme(
    seedColor: Int? = null,
    darkTheme: Boolean = isSystemInDarkTheme(),
    /** UI v2 阶段三：用户显式拨的「车载模式」，与设备识别一起喂给统一判据。 */
    carMode: Boolean = false,
    /** UI v2 阶段三：设备是否被识别为车机（由 Activity 注入，theme 层不碰业务逻辑）。 */
    carHardware: Boolean = false,
    /** Material You：跟随系统壁纸取色（Android 12+）；与封面取色并存时封面优先 */
    materialYou: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val seed = seedColor?.let { Color(it) }
    // 取色优先级：封面取色（种子色非空）> Material You（壁纸）> 苹果风格中性色板。
    // Material You 只在 Android 12+ 存在（dynamicXxxColorScheme），低版本静默回落。
    val colors = when {
        seed != null -> deriveScheme(seed, darkTheme)
        materialYou && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> DarkColors
        else -> LightColors
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            (context as? Activity)?.window?.let { window ->
                val background = colors.background
                val darkIcons = systemBarIconsShouldBeDark(background)
                // 两条栏的图标明暗都要显式设：此前只设了状态栏，导航栏图标跟着**系统**
                // 深浅走，于是「系统深色 + 应用选了浅色主题（或封面取色偏亮）」时，
                // 手势条 / 三键图标是白的，压在浅色内容上几乎看不见。
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = darkIcons
                controller.isAppearanceLightNavigationBars = darkIcons
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                    applyOpaqueSystemBarColors(window, background.toArgb())
                }
            }
        }
    }
    // UI v2 阶段三：形态与密度在主题根部一次判定、全 App 只读这一份结果。
    // 放在 MaterialTheme 外层，保证所有子屏（含设置子页 / 播放页 / 弹层）都能读到。
    // 动效缩放只在主题根部读一次系统「动画时长缩放」，子屏一律用 motionMs()。
    val motionScale = rememberMotionScale()
    // 流畅模式：设备判定 + 用户开关 + 六项子开关合并后的状态；任一开关一变这里立即重组并下发。
    val smoothFlags by PerformanceMode.flags.collectAsStateWithLifecycle()
    ProvideAdaptiveLayout(carMode = carMode, carHardware = carHardware) {
        CompositionLocalProvider(
            LocalMotionScale provides motionScale,
            LocalLowPerformance provides smoothFlags.low,
            LocalSmoothFlags provides smoothFlags,
        ) {
            MaterialTheme(
                colorScheme = colors,
                shapes = AppShapes,
                typography = AppTypography,
            ) {
                content()
            }
        }
    }
}
