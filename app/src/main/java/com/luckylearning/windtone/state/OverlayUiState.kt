package com.luckylearning.windtone.state

import androidx.compose.runtime.Immutable
import com.luckylearning.windtone.data.SettingsDefaults
import com.luckylearning.windtone.data.OverlayPresetParams

/**
 * 悬浮歌词（悬浮窗）这一整块的界面状态。
 *
 * ## 为什么从 [PlayerUiState] 里拆出来（v1.3.35）
 *
 * 拆之前 `PlayerUiState` 有 80 个字段，其中 **50 个是悬浮窗的开关 / 行为 / 外观**
 * （字号、宽高百分比、对齐、描边、标题块、逐字样式…）。它们与播放内核毫无关系，
 * 只是 `Prefs` 的一份 UI 镜像：引擎在构造时从 Prefs 读一次填进来，设置页改一项就
 * `copy` 一次。结果是**改一个字号会让整棵界面树收到新的 PlayerUiState**：
 * `MainScreen` 在顶层订阅 `player`，拖动字号滑块时每一帧都会重跑它的函数体
 * （几十个 remember / derivedStateOf 的 key 计算），在车机上就是设置页发涩。
 *
 * 现在它是独立的一条流（`PlaybackEngine.overlay`）：
 *  - 播放页 / 主界面订阅 `player`，悬浮窗外观变化与它们无关；
 *  - 设置页订阅 `overlay`，播放进度 / 队列变化与它无关；
 *  - 悬浮窗服务本身**不订阅它**（走 `LyricOverlayBus` 的外观版本号），
 *    所以这条流只服务设置界面。
 *
 * ## 谁写它
 *
 * 只有 `playback/OverlaySettings`（50 个 setter）与引擎的两处拖动保存。
 * 写之前先落 Prefs，再更新本状态 —— 顺序不能反：设置页显示的是「已落盘的值」。
 */
@Immutable
data class OverlayUiState(
    /** 悬浮窗侧钮（收起 / 播放暂停 / 播放页）是否显示（v1.2.0，仅车载模式生效） */
    val overlayHandles: Boolean = SettingsDefaults.OVERLAY_HANDLES,
    /** 单颗侧钮开关（v1.3.0） */
    val overlayHandleCollapse: Boolean = SettingsDefaults.OVERLAY_HANDLE_COLLAPSE,
    val overlayHandlePlayPause: Boolean = SettingsDefaults.OVERLAY_HANDLE_PLAY_PAUSE,
    val overlayHandlePlayer: Boolean = SettingsDefaults.OVERLAY_HANDLE_PLAYER,
    /** 侧钮上下顺序 CSV（B1），默认与改前写死顺序一致 */
    val overlayHandleOrder: String = SettingsDefaults.OVERLAY_HANDLE_ORDER,
    /** 桌面悬浮歌词：退到桌面后仍在最上层显示当前歌词行 */
    val lyricOverlay: Boolean = false,
    /** 悬浮歌词显示行数：1..5（当前行居中，上下带上下文） */
    val lyricOverlayLines: Int = 1,
    /** 悬浮窗最上面是否显示「歌名 + 歌手」两行小字 */
    val lyricOverlayShowTitle: Boolean = SettingsDefaults.OVERLAY_SHOW_TITLE,
    /** 歌名 / 歌手两行小字的字号：正文的百分比（40..100，v1.1.51） */
    val lyricOverlayTitleSp: Int = SettingsDefaults.OVERLAY_TITLE_SP,
    /** 悬浮歌词正文字号（sp，12..60，v1.1.51 起任意值） */
    val lyricOverlayTextSp: Int = SettingsDefaults.OVERLAY_TEXT_SP,
    /** 悬浮歌词暂停时：0 淡出 / 1 隐藏 */
    val lyricOverlayPauseMode: Int = 0,
    /**
     * 「不显示悬浮窗的应用」名单（包名集合，v1.1.29）。
     * 这些应用在前台时收起悬浮歌词；空 = 功能不介入。
     */
    val lyricOverlayHiddenApps: Set<String> = SettingsDefaults.OVERLAY_HIDDEN_APPS,
    /**
     * 360 全景打开时是否收起悬浮窗（默认开，零权限）。
     *
     * 检测读车机系统属性 `sys.byd.pano`（比亚迪 DiLink 在 360 打开时写 1），
     * 不依赖无障碍或使用情况访问权限；属性不存在的机型自动无效果。
     */
    val lyricOverlayHideWhenPano: Boolean = SettingsDefaults.OVERLAY_HIDE_WHEN_PANO,
    /** 悬浮歌词水平对齐：0 居中 / 1 居左 */
    val lyricOverlayAlign: Int = 0,
    /** 悬浮窗宽度：屏幕宽度的百分比（1..100，v1.1.4 起可调） */
    val lyricOverlayWidthPercent: Int = SettingsDefaults.OVERLAY_WIDTH_PERCENT,
    /**
     * 悬浮歌词「全屏高度」（v1.1.19）：铺满屏宽、高度 = 屏高 − 车机 Dock 让位，
     * 内容按播放页歌词区排版（当前行居中放大，上下各 5 句压暗）。
     */
    val lyricOverlayFullHeight: Boolean = SettingsDefaults.OVERLAY_FULL_HEIGHT,
    /**
     * 全屏模式下的窗口宽度（屏宽百分比，30..100）与水平位置（余量百分比，0 最左 / 50 居中 / 100 最右）。
     *
     * 与单条字幕的 [lyricOverlayWidthPercent] 分开存：两种形态是两套排版，
     * 调窄整屏歌词不应该顺手把单条字幕也缩窄。
     */
    val lyricOverlayFullWidthPercent: Int = SettingsDefaults.OVERLAY_FULL_WIDTH_PERCENT,
    val lyricOverlayFullOffsetPercent: Int = SettingsDefaults.OVERLAY_FULL_OFFSET_PERCENT,
    /**
     * 自定义尺寸 / 位置 / 背景（v1.1.48）。
     *
     * 位置一律存「可移动余量的百分比」而不是像素：换分辨率、转屏之后仍然正确，
     * 也才能让设置页的滑块与桌面拖动共用同一份数据。
     */
    val lyricOverlayBoxHeightPercent: Int = SettingsDefaults.OVERLAY_BOX_HEIGHT_PERCENT,
    val lyricOverlayFullHeightPercent: Int = SettingsDefaults.OVERLAY_FULL_HEIGHT_PERCENT,
    val lyricOverlayXPercent: Int = SettingsDefaults.OVERLAY_X_PERCENT,
    val lyricOverlayYPercent: Int = SettingsDefaults.OVERLAY_Y_PERCENT,
    val lyricOverlayFullYPercent: Int = SettingsDefaults.OVERLAY_FULL_Y_PERCENT,
    val lyricOverlayBgColor: Int = SettingsDefaults.OVERLAY_BG_COLOR,
    /** 背景不透明度（0..100，0 = 无底板）——v1.1.51 起背景只由颜色 + 这一项决定 */
    val lyricOverlayBgAlphaPercent: Int = SettingsDefaults.OVERLAY_BG_ALPHA_PERCENT,
    /** v1.1.52 样式细节 */
    val lyricOverlayCornerRadiusDp: Int = SettingsDefaults.OVERLAY_CORNER_RADIUS_DP,
    val lyricOverlayBorderWidthDp: Int = SettingsDefaults.OVERLAY_BORDER_WIDTH_DP,
    val lyricOverlayBorderColor: Int = SettingsDefaults.OVERLAY_BORDER_COLOR,
    val lyricOverlayLineSpacingDp: Int = SettingsDefaults.OVERLAY_LINE_SPACING_DP,
    val lyricOverlayCurrentColor: Int = SettingsDefaults.OVERLAY_CURRENT_COLOR,
    val lyricOverlayDimPercent: Int = SettingsDefaults.OVERLAY_DIM_PERCENT,
    val lyricOverlayStrokeWidthDp: Int = SettingsDefaults.OVERLAY_STROKE_WIDTH_DP,
    val lyricOverlayStrokeColor: Int = SettingsDefaults.OVERLAY_STROKE_COLOR,
    /** 描边总开关（v1.2.53）：关掉 = 纯文字，连可读性阴影都不画 */
    val lyricOverlayStrokeEnabled: Boolean = SettingsDefaults.OVERLAY_STROKE_ENABLED,
    val lyricOverlayFadeMs: Int = SettingsDefaults.OVERLAY_FADE_MS,
    val lyricOverlayTitleMode: Int = SettingsDefaults.OVERLAY_TITLE_MODE,
    /** v1.2.54 标题块：位置（0 上 / 1 下）、对齐（0 中 / 1 左 / 2 右）、颜色（0 跟随） */
    val lyricOverlayTitlePos: Int = SettingsDefaults.OVERLAY_TITLE_POS,
    val lyricOverlayTitleAlign: Int = SettingsDefaults.OVERLAY_TITLE_ALIGN,
    val lyricOverlayTitleColor: Int = SettingsDefaults.OVERLAY_TITLE_COLOR,
    val lyricOverlayTitleStrokeEnabled: Boolean = SettingsDefaults.OVERLAY_TITLE_STROKE_ON,
    val lyricOverlayTitleStrokeWidthDp: Int = SettingsDefaults.OVERLAY_TITLE_STROKE_WIDTH_DP,
    val lyricOverlayTitleStrokeColor: Int = SettingsDefaults.OVERLAY_TITLE_STROKE_COLOR,
    /** v1.2.54 分角色字号（正文字号的百分比）与「其他行」颜色（0 跟随） */
    val lyricOverlayCurrentSp: Int = SettingsDefaults.OVERLAY_CURRENT_SP,
    val lyricOverlayContextSp: Int = SettingsDefaults.OVERLAY_CONTEXT_SP,
    val lyricOverlayContextColor: Int = SettingsDefaults.OVERLAY_CONTEXT_COLOR,
    /** 逐字歌词：开关全局；两个样式项随日夜两套 */
    val wordByWord: Boolean = SettingsDefaults.OVERLAY_WORD_BY_WORD,
    val wordSungColor: Int = SettingsDefaults.OVERLAY_WORD_SUNG_COLOR,
    val wordUnsungAlpha: Float = SettingsDefaults.WORD_UNSUNG_ALPHA_DEFAULT,
    /** 悬浮窗里的歌词文字颜色（ARGB，默认纯白） */
    val lyricOverlayTextColor: Int = SettingsDefaults.OVERLAY_TEXT_COLOR,
    /** 悬浮歌词是否处于「调整位置」模式（临时可拖动，会话级，不落盘） */
    val overlayEditing: Boolean = false,
)

/**
 * 当前悬浮歌词参数 → 预设匹配用的参数快照（v1.1.78）。
 *
 * 「当前预设」不落盘（R5 零新键），由这组值反推：命中某套预设显示其名，
 * 与出厂默认一致显示「默认预设」，否则「自定义」（见 data/OverlayPresets.kt）。
 * 放在 state 包而不是 data 包：反向依赖只此一处，别让纯数据文件沾上 UI 状态类型。
 */
fun OverlayUiState.overlayPresetParams() = OverlayPresetParams(
    lines = lyricOverlayLines,
    widthPercent = lyricOverlayWidthPercent,
    boxHeightPercent = lyricOverlayBoxHeightPercent,
    xPercent = lyricOverlayXPercent,
    yPercent = lyricOverlayYPercent,
    textSp = lyricOverlayTextSp,
    align = lyricOverlayAlign,
    textColor = lyricOverlayTextColor,
    currentColor = lyricOverlayCurrentColor,
    dimPercent = lyricOverlayDimPercent,
    strokeWidthDp = lyricOverlayStrokeWidthDp,
    strokeColor = lyricOverlayStrokeColor,
    lineSpacingDp = lyricOverlayLineSpacingDp,
    showTitle = lyricOverlayShowTitle,
    titleSp = lyricOverlayTitleSp,
    titleMode = lyricOverlayTitleMode,
    titlePos = lyricOverlayTitlePos,
    titleAlign = lyricOverlayTitleAlign,
    titleStrokeOn = lyricOverlayTitleStrokeEnabled,
    titleStrokeWidthDp = lyricOverlayTitleStrokeWidthDp,
    titleStrokeColor = lyricOverlayTitleStrokeColor,
    currentSp = lyricOverlayCurrentSp,
    contextSp = lyricOverlayContextSp,
    wordSungColor = wordSungColor,
    wordUnsungAlpha = wordUnsungAlpha,
    bgAlphaPercent = lyricOverlayBgAlphaPercent,
    bgColor = lyricOverlayBgColor,
    cornerRadiusDp = lyricOverlayCornerRadiusDp,
    borderWidthDp = lyricOverlayBorderWidthDp,
    borderColor = lyricOverlayBorderColor,
    pauseMode = lyricOverlayPauseMode,
    fadeMs = lyricOverlayFadeMs,
)
