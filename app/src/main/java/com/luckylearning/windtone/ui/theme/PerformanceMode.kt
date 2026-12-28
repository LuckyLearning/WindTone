package com.luckylearning.windtone.ui.theme

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.opengl.GLES20
import androidx.compose.runtime.staticCompositionLocalOf
import com.luckylearning.windtone.data.Prefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 流畅模式在当前这一刻真正生效的降级项。
 *
 * 每一项都由「总开关 + 对应子开关」合并后来，[low] 为 false 时全部为 false ——
 * UI 只读这份快照，不必在每个组件里重复写 `low && sub`，也就不会出现「关了总开关
 * 还有一半降级没退出」。
 */
data class SmoothFlags(
    /** 总开关（低性能降级）是否生效 */
    val low: Boolean = false,
    /** 不加载封面 / 播放页背景图，只画确定性渐变 + 首字 */
    val coverOff: Boolean = false,
    /** 关闭按压回弹缩放 */
    val pressOff: Boolean = false,
    /** 页面 / Tab / 覆盖层 / 弹层 / 抽屉即时切换，不做过渡动画 */
    val navInstant: Boolean = false,
    /** 歌词取消透明度过渡；自动滚动只保留极短定位动画 */
    val lyricAnimOff: Boolean = false,
    /** 播放页三页横滑不跟手，松手直接切页 */
    val swipeInstant: Boolean = false,
    /** 关闭阴影 / 玻璃底色 / 渐变光晕，改用纯色 */
    val fxOff: Boolean = false,
) {
    companion object {
        val Off = SmoothFlags()
    }
}

/**
 * 全站「流畅模式」（低性能降级）的唯一开关。
 *
 * 车机 / 入门机的 SoC 与 GPU 比手机弱得多：全屏 40dp 背景模糊、60/120fps 的常驻旋转 /
 * 呼吸动画、带色大阴影、骨架屏微光这些效果在高端手机上几乎看不见成本，在低端车机上却是
 * 实打实的掉帧来源。这里把「设备够不够强」收成一个进程级总开关，再在下面挂六项可单独
 * 放回的子开关（封面 / 按压 / 转场 / 歌词动画 / 横滑 / 视觉特效）：
 *
 *  - 启动时 [attach] 判定设备档位；**首次安装**（还没有 `smooth_mode` 键）时把默认值写成
 *    判定结果，之后完全听用户的（设置 → 外观 → 流畅模式），避免「判定错了还关不掉」；
 *  - 组合内用 [LocalSmoothFlags] / [LocalLowPerformance]（在 `MusicPlayerTheme` 根部注入，
 *    随开关立即重组生效）；
 *  - 非组合上下文读 [flagsNow] 进程快照（调用瞬间读取，转场时总能拿到最新值）；
 *  - 持续时间由 [MotionPrefs.setLowPerformance] 统一压缩，所有 `motionMs()` 自动变快。
 *
 * 判定刻意**保守**：只有明确的低配特征才自动开，宁可漏判（用户可手动开），
 * 也不要把高配车机 / 手机误判成低性能而丢掉完整效果。
 */
object PerformanceMode {

    /** 非组合上下文快照（`windShadow` 等 Modifier 工厂读它）。 */
    @Volatile
    var lowNow: Boolean = false
        private set

    /** 六项降级生效状态的非组合快照（转场 `transitionSpec` 等非组合 lambda 读它）。 */
    @Volatile
    var flagsNow: SmoothFlags = SmoothFlags.Off
        private set

    /** 设备本身被判定为低性能（与用户开关无关，仅用于设置页说明）。 */
    @Volatile
    var autoLow: Boolean = false
        private set

    private val _low = MutableStateFlow(false)

    /** 当前是否启用流畅模式（组合内用 `collectAsStateWithLifecycle()` 订阅）。 */
    val low: StateFlow<Boolean> = _low.asStateFlow()

    private val _flags = MutableStateFlow(SmoothFlags.Off)

    /** 当前总开关与子开关合并后的生效状态（UI 在主题根部订阅一次）。 */
    val flags: StateFlow<SmoothFlags> = _flags.asStateFlow()

    /**
     * 进程启动时调用一次。
     *
     * 首次安装（`Prefs` 还没有 `smooth_mode`）写入判定结果；老用户升级沿用已保存的选择。
     * 重复调用是幂等的（`setUserSmooth` 之后若再次 attach 也只会回读同一份值）。
     */
    fun attach(context: Context) {
        val app = context.applicationContext ?: context
        val prefs = Prefs(app)
        val auto = detectLow(app)
        autoLow = auto
        if (!prefs.hasSmoothMode) {
            prefs.smoothMode = auto
        }
        apply(readFlags(prefs))
    }

    /** 用户在设置里切换「流畅模式」：立即生效并落盘。 */
    fun setUserSmooth(context: Context, enabled: Boolean) {
        val app = context.applicationContext ?: context
        Prefs(app).smoothMode = enabled
        apply(readFlags(Prefs(app)))
    }

    /** 子开关：关闭封面加载。 */
    fun setUserNoCover(context: Context, enabled: Boolean) {
        val app = context.applicationContext ?: context
        Prefs(app).smoothNoCover = enabled
        apply(readFlags(Prefs(app)))
    }

    /** 子开关：关闭按压回弹。 */
    fun setUserNoPress(context: Context, enabled: Boolean) {
        val app = context.applicationContext ?: context
        Prefs(app).smoothNoPress = enabled
        apply(readFlags(Prefs(app)))
    }

    /** 子开关：页面 / 弹层即时切换。 */
    fun setUserInstantNav(context: Context, enabled: Boolean) {
        val app = context.applicationContext ?: context
        Prefs(app).smoothInstantNav = enabled
        apply(readFlags(Prefs(app)))
    }

    /** 子开关：歌词取消过渡与长滚动动画。 */
    fun setUserNoLyricAnim(context: Context, enabled: Boolean) {
        val app = context.applicationContext ?: context
        Prefs(app).smoothNoLyricAnim = enabled
        apply(readFlags(Prefs(app)))
    }

    /** 子开关：播放页横滑松手直接切页。 */
    fun setUserInstantSwipe(context: Context, enabled: Boolean) {
        val app = context.applicationContext ?: context
        Prefs(app).smoothInstantSwipe = enabled
        apply(readFlags(Prefs(app)))
    }

    /** 子开关：关闭阴影 / 玻璃 / 渐变。 */
    fun setUserNoFx(context: Context, enabled: Boolean) {
        val app = context.applicationContext ?: context
        Prefs(app).smoothNoFx = enabled
        apply(readFlags(Prefs(app)))
    }

    private fun readFlags(prefs: Prefs): SmoothFlags {
        if (!prefs.smoothMode) return SmoothFlags.Off
        return SmoothFlags(
            low = true,
            coverOff = prefs.smoothNoCover,
            pressOff = prefs.smoothNoPress,
            navInstant = prefs.smoothInstantNav,
            lyricAnimOff = prefs.smoothNoLyricAnim,
            swipeInstant = prefs.smoothInstantSwipe,
            fxOff = prefs.smoothNoFx,
        )
    }

    private fun apply(flags: SmoothFlags) {
        flagsNow = flags
        lowNow = flags.low
        MotionPrefs.setLowPerformance(flags.low)
        _low.value = flags.low
        _flags.value = flags
    }

    /**
     * 设备性能判定：命中任一条低配特征即视为低性能。
     *
     * 所有系统调用都包在 `runCatching` 里 —— 部分 ROM（尤其车机）对 `GLES20` / 内存信息
     * 可能抛异常，判定失败按「高性能」处理，不能因为探测本身把启动搞挂。
     */
    fun detectLow(context: Context): Boolean = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val lowRam = am?.isLowRamDevice == true
        val totalGb = runCatching {
            val mi = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(mi)
            if (mi.totalMem > 0L) mi.totalMem / (1024.0 * 1024.0 * 1024.0) else 8.0
        }.getOrDefault(8.0)
        val cores = Runtime.getRuntime().availableProcessors()
        val gpu = runCatching {
            GLES20.glGetString(GLES20.GL_RENDERER).orEmpty()
        }.getOrDefault("").lowercase()
        val lowGpu = gpu.contains("mali-4") || gpu.contains("mali-3") ||
            gpu.contains("mali-t") || gpu.contains("mali-g31") ||
            gpu.contains("adreno (tm) 3") || gpu.contains("adreno (tm) 4") ||
            gpu.contains("adreno (tm) 5") || gpu.contains("powervr")
        val car = isCarLike(context)
        when {
            lowRam -> true
            // 3.2GB 以下（2/3GB 车机、老年机）
            totalGb <= 3.2 -> true
            // 四核及以下的入门 / 老车机
            cores <= 4 -> true
            // 明确的老 GPU，且内存不超过 6GB（中端手机偶有但这档仍按低配处理更稳）
            lowGpu && totalGb <= 6.0 -> true
            // 车机 + 4.5GB 以下内存：车机 GPU 普遍弱，内存吃紧时优先保流畅
            car && totalGb <= 4.5 -> true
            else -> false
        }
    }.getOrDefault(false)

    /** 车机特征（不依赖 overlay 包，避免 data/theme 层反向依赖 UI 工具）。 */
    private fun isCarLike(context: Context): Boolean = runCatching {
        val brand = listOf(
            android.os.Build.MANUFACTURER,
            android.os.Build.BRAND,
            android.os.Build.MODEL,
            android.os.Build.DEVICE,
        ).joinToString(" ").lowercase()
        if (brand.contains("byd") || brand.contains("dilink")) return@runCatching true
        val uiMode = (context.getSystemService(Context.UI_MODE_SERVICE) as? android.app.UiModeManager)
            ?.currentModeType
        val automotive = context.packageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)
        uiMode == Configuration.UI_MODE_TYPE_CAR || automotive
    }.getOrDefault(false)
}

/**
 * 当前是否处于流畅模式（低性能降级）。
 *
 * 在 `MusicPlayerTheme` 根部按 [PerformanceMode.low] 注入；默认 false。
 * 组件只读这一个布尔决定是否跳过常驻动画 / 重效果 —— 轻量降级项由 [LocalSmoothFlags] 细分。
 */
val LocalLowPerformance = staticCompositionLocalOf { false }

/**
 * 当前流畅模式下逐项生效的降级标志。
 *
 * 默认全 false（完整效果）。在 `MusicPlayerTheme` 根部注入，开关 / 子开关一变立即重组。
 */
val LocalSmoothFlags = staticCompositionLocalOf { SmoothFlags.Off }
