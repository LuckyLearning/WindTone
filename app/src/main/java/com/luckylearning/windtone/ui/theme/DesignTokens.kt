package com.luckylearning.windtone.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 设计规范 v2 · 视觉升级层令牌（与 `docs/ui/ui.css` 的 --grad-* / --sh-* / --dur-* / --glass-*
 * 一一对应）。
 *
 * 为什么要单独一层：`Theme.kt` 管的是「Material 颜色角色 + 五档圆角」——这些 MaterialTheme
 * 能直接消费。但 v2 规范里还有一类 MaterialTheme 表达不了的视觉增强：风之渐变、**带色**
 * 投影、动效曲线、玻璃拟态、以及车机导航的语义强调色。此前它们散落在各屏手写（同一层级
 * 在不同页面取值不同），这里收敛成唯一出处，组件只引用这里，不再各自造轮子。
 *
 * ⚠️ 改这里等于改全 App 的视觉基调：动之前先对 `docs/ui/ui.css` 的令牌块。
 */
object AppVisual {

    // ============================================================ 风之渐变
    /** 品牌强调：Apple Music 粉红。两档几乎同色，读起来是一块实心粉，不再用靛紫青渐变。 */
    val WindStops = listOf(Color(0xFFFF4B66), AccentPink)

    /** 柔版，仍是同一枚粉红，避免大面积出现第二种品牌色。 */
    val WindSoftStops = listOf(Color(0xFFFF6B81), AccentPink)

    val WindGradient: Brush
        get() = Brush.linearGradient(WindStops, start = Offset.Zero, end = Offset.Infinite)


    /** 车机主播放键用（140°，比品牌渐变收敛，避免中控大屏大面积过亮）。对应 --grad-action。 */
    val ActionGradient: Brush
        get() = Brush.linearGradient(
            listOf(Color(0xFFFF5A72), AccentPink),
            start = Offset.Zero,
            end = Offset.Infinite,
        )

    // ============================================================ 靛蓝投影
    /** 投影：中性黑，白天黑夜都不要再染成品牌色。 */
    val ShadowTint = Color(0x66000000)
    val ShadowTintDeep = Color(0x80000000)

    // ============================================================ 动效
    /**
     * 全站动效的唯一时长 / 曲线真源（对应 `docs/ui/07-spec.html` 的 --dur-* / --ease）。
     *
     * 语义分档（苹果式「快、轻、不抢戏」）：
     * - [TapMs]：高频按压 / 图标微缩放 / 进度气泡，反复操作要几乎无感；
     * - [FastMs]：颜色、选中态、图标交换、展开折叠、遮罩淡入淡出；
     * - [BaseMs]：页面 / Tab / 弹层转场；
     * - [SlowMs]：仅用于骨架微光等长周期，不用于交互；
     * - [LyricMs]：歌词行切换，短于 Fast 以免盖过唱词节奏。
     *
     * 所有时长必须经 [motionMs] / [MotionPrefs.ms] 缩放，所有 `tween` 用这里的曲线，
     * 禁止在业务屏里另写魔法毫秒或裸 `FastOutSlowInEasing`。
     */
    object Motion {
        const val TapMs = 90
        const val FastMs = 180
        const val BaseMs = 260
        const val SlowMs = 400
        /** 歌词行切换淡入淡出：规范 07-spec 明确 120ms，短于 Fast 以免盖过唱词节奏。 */
        const val LyricMs = 120
        /** 标准减速曲线：起步果断、落位绵长，全站入场 / 落位统一用它。 */
        val Ease: Easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
        /** 双向互换曲线：展开↔收起、图标↔图标、页面前进↔返回共用，保证来回对称。 */
        val EaseInOut: Easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
        /** 线性：仅用于进度插值与循环旋转。 */
        val Linear: Easing = Easing { it }
    }

    // ============================================================ 播放页固定深色部件
    /**
     * 封面缺失时的兜底渐变与黑胶盘面 / 轴孔 / 盘面高光。
     * v1.3.84 起手机播放页跟随主题明暗（背景 / 遮罩由 `PlayerThemeColors.kt` 按主题派生），
     * 黑胶盘面本身仍是固定深色，高光用白色低透明度叠层。
     */
    object Player {
        val BackdropStops = listOf(Color(0xFF2C2C2E), Color(0xFF000000))
        val VinylDisc = Color(0xFF121214)
        val VinylSpindle = Color(0xFF08080A)
        val VinylHighlight = Color.White
    }

    /** 在线源加载成功的状态点（原 `OnlineComponents.kt` 内联绿）。 */
    val StatusOk = Color(0xFF34C759)

    /**
     * 在任意彩色底上叠 ✓ / 图标时的对比前景（`SettingsColors.contrastTint`）：
     * 浅底用墨色、深底用白色。BT.601 感知亮度阈值在调用处判断，颜色本身收进 token。
     */
    val ContrastInkOnLight = Color(0xFF1B1B1B)
    val ContrastInkOnDark = Color.White

    // ============================================================ 语义强调色
    /**
     * 车机左导航的入口色（设计稿 `.ac-*`）：图标带语义色、文字中性，一眼区分入口又不花。
     * 与 `docs/ui/06-car.html` / `07-spec.html` 的色板逐值一致。
     */
    object Accent {
        val Songs = AccentPink
        val Album = Color(0xFFE8793B)
        val Artist = Color(0xFF7C6BF0)
        val AlbumArtist = Color(0xFF9B6BC9)
        val Genre = Color(0xFFC45B8A)
        val Year = Color(0xFF5BA88A)
        val Folder = Color(0xFF3B82C4)
        val Playlist = Color(0xFF17A398)
    }

    // ============================================================ 玻璃拟态
    /**
     * 玻璃底色（--glass-bg）。无真模糊（minSdk 24 无 RenderEffect），用高不透明度近似。
     *
     * 2026-10-22 用户反馈「抽屉透明度太高，底下内容全透出来」：暗色 0xB8(72%) → 0xE6(90%)、
     * 浅色 0xA8(66%) → 0xF0(94%)。玻璃感靠 [glassBorder] 描边与渐变维持，底色必须压得住
     * 播放页的歌词 / 唱片，否则弹层上的字与底下内容糊成一片。
     */
    fun glassBg(dark: Boolean): Color = if (dark) Color(0xF21C1C1E) else Color(0xF5FFFFFF)

    /** 玻璃描边：发丝线，白天淡黑、黑夜淡白。 */
    fun glassBorder(dark: Boolean): Color =
        if (dark) Color(0x14FFFFFF) else Color(0x14000000)

    /**
     * 顶栏玻璃底色 —— 刻意比 [glassBg] 透得多，**不要**合并成同一个值。
     *
     * [glassBg] 的 90% / 94% 高不透明度是 2026-10-22 用户反馈「抽屉透明度太高、底下内容
     * 全透出来」后上调的，但那条约束只对**浮层**成立：抽屉 / 弹层 / 迷你播放条下面会有
     * 列表内容滚过去，底色必须压得住。
     *
     * 顶栏不是浮层 —— 它固定占位在列表上方，底下只有页面底色，没有任何内容会滚到它下面。
     * 用高不透明度反而会把页面顶部的风之渐变光晕整块盖掉：顶栏成了一块白板，与下方
     * 带光晕的页面之间出现一条生硬边界（v1.3.24 装包后的实际观感问题）。
     *
     * 所以顶栏用低不透明度：让光晕连续透上来，顶栏与页面融成一体，层次靠 [glassBorder]
     * 发丝线维持。浅色 50% / 深色 60% —— 既透得出光晕，又保留顶栏略亮于页面的磨砂感。
     */
    fun topBarGlassBg(dark: Boolean): Color = if (dark) Color(0xF2000000) else Color(0xF2F5F5F7)

    // ============================================================ 页面光晕
    /**
     * 页面底色的径向风之渐变光晕（对应 --wind-glow：「顶部 16% primary 径向」）。
     *
     * 规范 v2 明确要求「页面底色加一抹径向风之渐变光晕，避免死板纯色」，此前全项目
     * 一处都没落地 —— 所有页面都是纯色底，整屏平得没有层次。这里收敛成唯一出处，
     * 页面根容器用 [Modifier.windGlow] 引用，不再各自手写。
     *
     * 取值口径：
     *  - 浅色 0.13 / 深色 0.20 —— 深色底本身对比度低，光晕要略强才看得出层次；
     *  - 半径 = 高度 × 0.62、圆心在顶部中线 —— 光晕只染上半屏，列表区保持干净，
     *    不会让整页发灰（车机 1067dp 高的屏上尤其要克制）。
     */
    /** 苹果风格页面是平的浅灰 / 纯黑，不再往页面上铺品牌色光晕。 */
    fun glowAlpha(dark: Boolean): Float = if (dark) 0f else 0f

    // ============================================================ 封面缺省（六档确定性渐变）
    /**
     * 没有内嵌封面时的兜底：不再画统一的灰色音符，改成「首字 + 六档渐变」。
     * 取档按 [coverPaletteIndex]（stableKey 哈希），同一首歌永远同一色，扫一眼靠颜色定位。
     * 六档对应设计稿 `.cv3-tile.t1..t6` / `.cv3-cover.t1..t6`。
     */
    private val CoverPalettes = listOf(
        Color(0xFFFF6B81) to AccentPink,
        Color(0xFFFB7185) to Color(0xFFE23D5A),
        Color(0xFF5AA9F8) to Color(0xFF2F76E8),
        Color(0xFF3ED6A8) to Color(0xFF0E9E8F),
        Color(0xFFFBBF4A) to Color(0xFFEF7C1A),
        Color(0xFFF472B6) to Color(0xFFA855F7),
    )

    /** 稳定的调色板下标：同一 key 永远返回同一档（不依赖运行期随机 / 时间）。 */
    fun coverPaletteIndex(key: String): Int {
        if (key.isEmpty()) return 0
        var h = 0
        for (c in key) h = 31 * h + c.code
        return (h and 0x7fffffff) % CoverPalettes.size
    }

    fun coverBrush(key: String): Brush {
        val (a, b) = CoverPalettes[coverPaletteIndex(key)]
        return Brush.linearGradient(listOf(a, b), start = Offset.Zero, end = Offset.Infinite)
    }

    /** 封面首字：CJK 取第一个字、拉丁取首字母大写；空白回退「♪」。 */
    fun coverInitial(title: String): String {
        val t = title.trim()
        if (t.isEmpty()) return "♪"
        return String(Character.toChars(t.codePointAt(0))).uppercase()
    }
}

/**
 * 三档带色投影的 Modifier（对应 --sh-1/2/3）。
 *
 * 为什么不用 `Surface(shadowElevation=…)`：Surface 的阴影固定走黑色，做不出「靛蓝投影」。
 * 这里用 `Modifier.shadow` 的 ambient/spot 上色，阴影与品牌同调。
 *
 * @param level 1=轻浮起（卡片）/ 2=浮层（迷你条、菜单）/ 3=模态（弹窗、Sheet）
 */
@Composable
fun Modifier.windShadow(
    level: Int = 1,
    shape: Shape = RoundedCornerShape(14.dp),
): Modifier {
    // 流畅模式且未放回「视觉特效」子开关时，阴影直接不挂（连 shadow modifier 都不建）。
    // 读 CompositionLocal 而不是进程快照：子开关切换后，已挂载的卡片立即跟着重组生效。
    if (LocalSmoothFlags.current.fxOff) return this
    val fullElevation: Dp = when {
        level >= 3 -> 22.dp
        level == 2 -> 12.dp
        else -> 6.dp
    }
    val tint = if (level >= 3) AppVisual.ShadowTintDeep else AppVisual.ShadowTint
    return shadow(
        elevation = fullElevation,
        shape = shape,
        clip = false,
        ambientColor = tint,
        spotColor = tint,
    )
}

/**
 * 给页面根容器铺一层顶部光晕（[AppVisual.glowAlpha] 的唯一消费者）。
 *
 * 用 [drawBehind] 而不是 `background(Brush…)`：drawBehind 画在内容之下且不参与布局，
 * 不会像 `background` 那样多一层测量；也不需要为它单独包一个 Box。
 *
 * @param strength 强度系数；页面本身已有重色背景（如播放页的封面渐变）时传 0 关闭。
 */
@Composable
fun Modifier.windGlow(strength: Float = 1f): Modifier {
    if (strength <= 0f || LocalSmoothFlags.current.fxOff) return this
    val primary = MaterialTheme.colorScheme.primary
    val peak = AppVisual.glowAlpha(isDarkScheme()) * strength
    if (peak <= 0f) return this
    return this.drawBehind {
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(primary.copy(alpha = peak), primary.copy(alpha = 0f)),
                center = Offset(size.width / 2f, 0f),
                radius = size.height * 0.62f,
            ),
        )
    }
}

/** 当前配色是否为深色：按**实际绘制亮度**判断，兼容「主题跟随封面取色」派生出来的深浅。 */
@Composable
fun isDarkScheme(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f

/** 品牌渐变画刷：流畅特效关闭时退化为纯 primary，避免大面积渐变逐像素插值。 */
@Composable
fun windGradientBrush(): Brush =
    if (LocalSmoothFlags.current.fxOff) SolidColor(MaterialTheme.colorScheme.primary)
    else AppVisual.WindGradient

/** 播放键 / 主要操作渐变：流畅特效关闭时退化为纯 primary。 */
@Composable
fun windActionGradientBrush(): Brush =
    if (LocalSmoothFlags.current.fxOff) SolidColor(MaterialTheme.colorScheme.primary)
    else AppVisual.ActionGradient

/** 玻璃容器底色（弹层 / 浮层直接用 `containerColor = glassContainerColor()`）。 */
@Composable
fun glassContainerColor(): Color =
    if (LocalSmoothFlags.current.fxOff) MaterialTheme.colorScheme.surface
    else AppVisual.glassBg(isDarkScheme())

// ============================================================ 流畅模式自适应视觉入口
// 原始 AppVisual.glass* 保持纯函数签名（截图测试与单测直接调用）；UI 统一改走下面几个
// 组合函数，在「关闭阴影 / 玻璃 / 渐变」子开关生效时换成不透明纯色 / 无描边。

/** 玻璃底：流畅特效关闭时改为不透明 surface，避免每帧混合半透明层。 */
@Composable
fun glassBgAdaptive(dark: Boolean): Color =
    if (LocalSmoothFlags.current.fxOff) MaterialTheme.colorScheme.surface
    else AppVisual.glassBg(dark)

/** 玻璃描边：流畅特效关闭时不画描边（返回 Transparent，调用处仍可保留 BorderStroke）。 */
@Composable
fun glassBorderAdaptive(dark: Boolean): Color =
    if (LocalSmoothFlags.current.fxOff) Color.Transparent
    else AppVisual.glassBorder(dark)

/** 顶栏玻璃底：流畅特效关闭时改为不透明页面底色。 */
@Composable
fun topBarGlassBgAdaptive(dark: Boolean): Color =
    if (LocalSmoothFlags.current.fxOff) MaterialTheme.colorScheme.background
    else AppVisual.topBarGlassBg(dark)
