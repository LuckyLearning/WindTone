package com.luckylearning.windtone.data

import com.luckylearning.windtone.BuildConfig
import com.luckylearning.windtone.state.PlayMode


object SettingsDefaults {
    /**
     * 界面明暗模式默认「跟随系统」。
     *
     * 默认值必须是它，而不是浅色或深色：升级到本功能的用户此前一直就是跟随系统的，
     * 默认值一变，所有老用户在系统深色下的观感会当场被改掉。
     */
    val THEME_MODE = ThemeMode.SYSTEM

    /** 换曲取色默认关：解码+取色抢 CPU/堆；车机主路径是悬浮窗跟词，不是壁纸色 */
    const val DYNAMIC_THEME = false

    /** Material You 跟随壁纸取色（API 31+）默认关：与封面取色互斥，封面取色优先级更高 */
    const val MATERIAL_YOU = false

    /**
     * 流畅模式（关闭全屏模糊 / 常驻动画 / 重阴影）：默认关。
     * 低性能设备（低内存 / 少核 / 老 GPU / 低配车机）首次安装时由
     * `PerformanceMode.attach` 按判定结果写入 true，之后听用户的。
     */
    const val SMOOTH_MODE = false

    /**
     * 流畅模式的六项子开关（默认全开，仅在流畅模式开启时生效）。
     * 关掉某一项即可在流畅模式下单独恢复对应效果，无需退出流畅模式。
     */
    const val SMOOTH_NO_COVER = true
    const val SMOOTH_NO_PRESS = true
    const val SMOOTH_INSTANT_NAV = true
    const val SMOOTH_NO_LYRIC_ANIM = true
    const val SMOOTH_INSTANT_SWIPE = true
    const val SMOOTH_NO_FX = true
    const val CAR_MODE = false

    /** G7: bluetooth auto car layout (default off) */
    const val BT_AUTO_CAR_ENABLED = false
    /** true=any BT audio; false=remembered only */
    const val BT_AUTO_CAR_ANY_DEVICE = true
    const val BT_AUTO_CAR_DEVICES = ""
    const val BT_AUTO_CAR_RESTORE = true

    /**
     * 打开应用时是否从上次的进度接着播（v1.1.16）。
     *
     * 默认**开启**：本项目一直只做到「恢复队列但停在原处」，用户每次上车
     * 都得再点一次播放键 —— 车机上那一下恰好是最不顺手的（要看路）。
     * 关掉它的语义回到老行为：队列与进度照旧恢复，只是不自动起播。
     */
    const val AUTO_RESUME = true

    const val LYRIC_SCALE = 1.0f
    /** 点击歌词行是否跳转进度：默认关闭（拖动歌词找人声段落时误跳很烦） */
    const val LYRIC_TAP_SEEKS = false
    /**
     * 车机播放页歌词页是否隐藏右侧旋转黑胶（默认关）。
     *
     * 打开后歌词区占满整行宽度，适合车机上想多显示歌词、或嫌转盘挡视线的用户；
     * 手机版式本来就没有右侧黑胶，不受此开关影响。
     */
    const val CAR_HIDE_VINYL = false

    /**
     * 车机语音调试日志开关（默认关）。
     *
     * 关闭时不记录任何语音调试日志（`VoiceDebugLog` / `DiagLog` 的 VOICE、VOLUME 标签），
     * 也不在语音指令后附加音量采样；语音点歌 / 控制功能本身不受影响。
     * 车机上需要排查小迪语音链路时再到「设置 → 播放 → 车机语音调试」打开。
     */
    const val CAR_VOICE_DEBUG = false

    /**
     * 播放页中部的页序号（0 歌曲信息 / 1 图片 + 单行歌词 / 2 歌词）。
     *
     * 默认落在**第 1 页（图片页）**：它是「封面 + 当前一句」的组合，进页面第一眼
     * 既有视觉主体又有歌词，是三个页里信息密度最平衡的。
     */
    const val PLAYER_PANE = 1

    /** 播放页中部的页数（歌曲信息 / 图片 + 单行歌词 / 歌词） */
    const val PLAYER_PANE_COUNT = 3

    /**
     * 打开应用默认进入播放页（默认关）。
     *
     * 打开后每次冷启动直接展开播放页；关闭时保持现有行为，先停在发现页。
     * 与车载模式的「5 秒无操作进入沉浸态」互不依赖，手机 / 车机都可单独使用。
     */
    const val OPEN_PLAYER_ON_LAUNCH = false

    /**
     * 播放页默认进入歌词页（默认关）。
     *
     * 打开后每次进入播放页（点迷你播放条 / 启动直进 / 切歌归位）都落在歌词页；
     * 关闭时保持原有默认（图片 + 单行歌词页）。
     */
    const val DEFAULT_LYRICS_PANE = false

    /**
     * 悬浮窗左侧的侧钮（收起 / 播放暂停 / 打开播放页，v1.2.0+）是否显示。
     *
     * 只在**车载模式**下才会真正挂出来 —— 鼠标键盘的手机上，那三颗钮纯属遮挡；
     * 车机上仍给一个开关，觉得挡视线的人可以关掉（关掉不影响按应用隐藏与收起逻辑本身）。
     */
    const val OVERLAY_HANDLES = true

    /** 单颗侧钮开关（v1.3.0）。默认全开：升级后观感与 v1.2.x 一致。 */
    const val OVERLAY_HANDLE_COLLAPSE = true
    const val OVERLAY_HANDLE_PLAY_PAUSE = true
    const val OVERLAY_HANDLE_PLAYER = true

    /**
     * 悬浮窗侧钮上下顺序（B1）：CSV，id 为 collapse / play_pause / player。
     * 默认与改前写死顺序一致。解析见 OverlayCollapseHelper.mergeHandleOrder。
     */
    const val OVERLAY_HANDLE_ORDER = "collapse,play_pause,player"

    /**
     * 在线歌曲自动缓存。默认开：暂停时补齐当前曲没缓存的后半段，缓冲充足时预取后续曲；
     * 落盘上限统一走「设置 → 在线播放 → 播放缓存 → 缓存上限」，不另设一套。
     */
    const val ONLINE_CACHE_PREFETCH = true

    /**
     * 当前曲并行分片下载（A11）。默认关：多连接抢带宽与 CPU；需要时可在设置打开。
     */
    const val ONLINE_PARALLEL_DOWNLOAD = false

    /**
     * 边播边存：默认关。打开后在线歌曲播放并把缓存补齐时，自动复制一份到用户选的目录；
     * 只读取缓存，不删除、不切换播放源。目录未选时开关不生效。
     */
    const val ONLINE_SAVE_TO_DIRECTORY = false

    /** 下载目录（SAF 树 URI）。空 = 未选择，恢复默认即清空。 */
    const val ONLINE_SAVE_DIRECTORY_URI = ""

    /** 订阅歌单自动检查更新（默认关） */
    const val ONLINE_AUTO_UPDATE_SUBSCRIPTIONS = false

    /** 订阅自动更新仅在 Wi-Fi 下执行（默认开） */
    const val ONLINE_AUTO_UPDATE_WIFI_ONLY = true

    /** 整单离线下载仅在 Wi-Fi 下执行（默认关） */
    const val ONLINE_PLAYLIST_DOWNLOAD_WIFI_ONLY = false


    /**
     * 在线音质偏好：空串 = 「最高可用」（不限制，由音源能力决定）。
     *
     * 空串而不是 `"flac"` 是有意的：各源支持的档位不同，写死一档会让「源不支持该档」
     * 变成每次都要先失败一次再降级；空串直接走「由高到低」的自然顺序。
     */
    const val ONLINE_QUALITY = ""

    /** 「平台用哪份音源脚本」：默认空 = 自动（按脚本清单顺序，取不到再换下一个） */
    const val ONLINE_SOURCE_CHOICE = ""

    /** 在线歌单 / 排行榜默认平台：酷我（与既有首页热门歌单 / 榜单默认一致） */
    const val ONLINE_DISCOVER_SOURCE = "kw"

    /** 歌词默认获取平台：酷我（与既有歌词搜索平台顺序首位一致） */
    const val LYRIC_FETCH_SOURCE = "kw"

    /** 开机后台自启播放：默认关（要用户明确打开，避免一上车就突然出声） */
    const val AUTO_PLAY_ON_BOOT = false

    /** 队列播完暂停：默认关（保持原有循环/连续播放行为） */
    const val QUEUE_END_PAUSE = false

    /** 静音时自动暂停：默认关（保持原有静音继续播放行为） */
    const val MUTE_AUTO_PAUSE = false

    /**
     * 播放队列默认播放方式：出厂「顺序播放」。
     *
     * 与 Media3 / ExoPlayer 出厂开关（repeatMode=OFF、shuffle=false）一致，
     * 因此老用户与未修改过设置的新用户升级后行为不变；
     * 仅作用于「起播新队列」与「设置里改默认值后立即应用」，
     * 不覆盖播放页手动切换并持久化的上次模式。
     */
    val DEFAULT_PLAY_MODE = PlayMode.SEQUENTIAL

    /** 播放时自动跳过不喜欢的歌曲：默认开（仍可在「不喜欢的歌曲」中恢复） */
    const val SKIP_DISLIKED = true

    const val LYRIC_OVERLAY = false

    /**
     * 悬浮歌词输出屏幕出厂值：0 = 主屏 / 默认屏。
     *
     * 绝大多数设备只有一块屏，默认必须落在主屏上；多屏车机上用户自己选副屏，
     * 那是「这块屏专门放歌词」的明确意图，出厂不该替人猜。
     */
    const val OVERLAY_DISPLAY_ID = 0

    /** 悬浮歌词行数默认值：1 = 只显示当前行（老行为不变） */
    const val OVERLAY_LINES = 1

    /**
     * 悬浮歌词正文字号默认值（sp）。
     *
     * v1.1.51 起字号改成**任意值**（滑杆 12–60sp），不再只有小 / 中 / 大三档。
     * 20sp 就是原来「中」档的值 —— 没动过设置的用户升级后看不出变化。
     */
    const val OVERLAY_TEXT_SP = 20

    /** 字号的合法下限（sp）：只挡 0 与负数，**不设上限** */
    const val OVERLAY_FONT_MIN_SP = 1

    /**
     * 旧「小 / 中 / 大」三档对应的 sp —— **只用于老用户迁移**，设置页不再出现。
     *
     * 数值取自 v1.1.50 的换算（20sp × 0.82 / 1 / 1.25），四舍五入到整 sp。
     */
    val OVERLAY_TEXT_SP_BY_SCALE = intArrayOf(16, OVERLAY_TEXT_SP, 25)

    /**
     * 悬浮窗最上面是否显示「歌名 + 歌手」两行小字（v1.1.15）。
     *
     * 默认关闭：老用户看到的还是原来那块纯歌词字幕，不会因为升级突然多出两行。
     */
    const val OVERLAY_SHOW_TITLE = false

    /**
     * 歌名 / 歌手两行小字的字号（sp，v1.2.54 起是**独立磅值**，默认 12）。
     *
     * v1.1.51 起这里存的是「正文的百分比」（默认 62%）。改成绝对磅值的原因：
     * 百分比要用户自己换算（「我想让标题 13 磅」→ 得先知道正文多少磅再算），
     * 调完正文还得回头确认标题是不是被带跑了。磅值所见即所得。
     *
     * **迁移**：新键没写过时按旧百分比 × 当前正文字号换算，老用户看到的字号不变。
     */
    const val OVERLAY_TITLE_SP = 12

    /** 旧「标题占正文的百分比」默认值 —— **只用于迁移与预设**，设置页不再出现 */
    const val OVERLAY_TITLE_PERCENT = 62

    /** 旧百分比的合法区间 —— 只用于读历史值，别在新代码里用 */
    val OVERLAY_TITLE_PERCENT_RANGE = 40..100

    /** 旧「小 / 中 / 大」标题档对应的百分比 —— 只用于迁移（0.55 / 0.62 / 0.78） */
    val OVERLAY_TITLE_PERCENT_BY_SCALE = intArrayOf(55, OVERLAY_TITLE_PERCENT, 78)

    /**
     * 悬浮歌词正文行数的合法区间（0..5）。
     *
     * **0 = 自动**（v1.1.49，见 `overlay/OverlayLineFit`）：按窗口高度算出能放几行。
     * 1..5 是手选档，行数越多占屏越高。
     */
    val OVERLAY_LINES_RANGE = 0..5

    /**
     * 悬浮歌词「全屏高度」（v1.1.19，默认关闭）。
     *
     * 打开后窗口铺满屏宽、高度 = 屏高 − [OVERLAY_DOCK_RESERVED_DP]，内容改按
     * **播放页歌词区**的排版：当前行居中放大高亮，上下各带若干句压暗的上下文。
     * 默认关闭是为了不影响老用户：原来的单条字幕仍然默认行为。
     */
    const val OVERLAY_FULL_HEIGHT = false

    /**
     * 全屏高度模式下底部让出的高度（dp）。
     *
     * 车机（DiLink 等）底部有一条系统固定的 Dock / 按钮栏，悬浮窗压上去会盖住
     * 返回、空调这些常驻键 —— v1.1.14 的「设置点不到」就是这么来的。
     * 手机上没有这条 Dock，让出 56dp 也只是避开了手势条，不碍事。
     */
    const val OVERLAY_DOCK_RESERVED_DP = 56

    /**
     * 全屏模式下的窗口宽度（屏宽百分比，默认 100）。
     *
     * 与单条字幕的 [OVERLAY_WIDTH_PERCENT] **分开存**：两种形态在用户心里是两件事，
     * 全屏歌词面板通常要铺满整块屏，单条字幕则要留出能拖动的余量。
     * 合用一个键的话，调窄单条字幕会顺手把整屏歌词也缩窄，反之亦然。
     */
    const val OVERLAY_FULL_WIDTH_PERCENT = 100

    /** 全屏宽度百分比的合法区间：再窄放不下 11 行歌词 */
    val OVERLAY_FULL_WIDTH_RANGE = 30..100

    /**
     * 全屏模式下的水平位置，存的是「可移动余量的百分比」（0 = 最左 / 50 = 居中 / 100 = 最右）。
     *
     * 不存像素：全屏窗口的宽度会变，余量跟着变；存百分比才能让「居中」永远是居中。
     */
    const val OVERLAY_FULL_OFFSET_PERCENT = 50

    /** 水平位置百分比的合法区间 */
    val OVERLAY_FULL_OFFSET_RANGE = 0..100

    // ------------------------------------------------ 自定义尺寸 / 位置 / 背景（v1.1.48）

    /**
     * 单条字幕的窗口高度（屏高百分比）。**0 = 自动**（照旧按行数撑开）。
     *
     * 为什么保留「自动」：绝大多数人只想让它刚好装下几行歌词，给一个百分比滑块是
     * 给「想让它固定在屏幕某一小块区域、不被长句顶高」的场景用的。
     */
    const val OVERLAY_BOX_HEIGHT_PERCENT = 0

    /** 高度百分比的合法区间；>0 时不低于 [OVERLAY_BOX_HEIGHT_MIN_PERCENT]，否则会压成一条缝 */
    val OVERLAY_BOX_HEIGHT_RANGE = 0..100
    const val OVERLAY_BOX_HEIGHT_MIN_PERCENT = 10

    /** 全屏形态的窗口高度（屏高百分比）。100 = 屏高减车机 Dock 让位，与 v1.1.19 行为一致 */
    const val OVERLAY_FULL_HEIGHT_PERCENT = 100
    val OVERLAY_FULL_HEIGHT_RANGE = 30..100

    /** 位置百分比默认值：水平居中；单条默认略靠上，全屏贴顶 */
    const val OVERLAY_X_PERCENT = 50
    const val OVERLAY_Y_PERCENT = 12
    const val OVERLAY_FULL_Y_PERCENT = 0

    /**
     * 背景颜色默认值：深灰黑。
     *
     * 与旧的「半透明深色底板」同色相 —— 升级到可自定义背景时，没动过设置的用户
     * 看起来应该一模一样，而不是忽然变成另一种黑。
     */
    const val OVERLAY_BG_COLOR = 0xFF101014.toInt()

    /**
     * 背景不透明度默认值（%）。
     *
     * 55% ≈ 旧「半透明深色底板」那档（`Color.argb(140, 0, 0, 0)` = 54.9%）。
     * v1.1.51 把「无 / 半透明 / 实底」三档并进「不透明度 + 颜色」两项后，
     * 没动过设置的用户升级后看到的底板仍是同一块。
     */
    const val OVERLAY_BG_ALPHA_PERCENT = 55


    /**
     * 旧「无 / 半透明 / 实底」三档对应的不透明度 —— 只用于迁移。
     *
     * 三档当时的不透明度分别是 0 / 140 与 228（都在纯黑上），换算成百分比是 0 / 55 / 89。
     */
    val OVERLAY_BG_ALPHA_BY_BACKDROP = intArrayOf(0, OVERLAY_BG_ALPHA_PERCENT, 89)

    /** 悬浮歌词水平对齐：0 居中 / 1 居左（取值与 `overlay/OverlayPositioner` 的 ALIGN_* 一致） */
    const val OVERLAY_ALIGN = 0
    const val OVERLAY_PAUSE_MODE = 0

    // ------------------------------------------------ 样式细节（v1.1.52，全部滑杆 / 取色）

    /** 悬浮窗背景圆角（dp）：全屏形态强制直角（圆角会在四角露出桌面） */
    const val OVERLAY_CORNER_RADIUS_DP = 14
    val OVERLAY_CORNER_RADIUS_RANGE = 0..28

    /** 背景边框宽度（dp）：0 = 无边框 */
    const val OVERLAY_BORDER_WIDTH_DP = 0
    val OVERLAY_BORDER_WIDTH_RANGE = 0..4

    /** 背景边框颜色：半透明白（宽度默认 0，这个色值只是滑杆拉起来时的预填） */
    const val OVERLAY_BORDER_COLOR = 0x66FFFFFF.toInt()

    /** 单条字幕的额外行距（dp）：与全屏模式的 10dp 各管各的 */
    const val OVERLAY_LINE_SPACING_DP = 2
    val OVERLAY_LINE_SPACING_RANGE = 0..12

    /** 当前行颜色：0 = 跟随「文字颜色」（默认），其余为 ARGB */
    const val OVERLAY_CURRENT_COLOR = 0

    /** 上下句压暗程度（不透明度 %）：42 与播放页 0.42 对齐；无底板时有保底下限 */
    const val OVERLAY_DIM_PERCENT = 42
    val OVERLAY_DIM_RANGE = 20..80

    /** 文字描边宽度（dp）：0 = 自动（有底板 3dp 柔光 / 无底板 2dp 硬描边） */
    const val OVERLAY_STROKE_WIDTH_DP = 0
    val OVERLAY_STROKE_WIDTH_RANGE = 0..4

    /** 描边总开关：默认开（既有行为）。关掉 = 纯文字，连可读性阴影都不画。 */
    const val OVERLAY_STROKE_ENABLED = true

    /** 描边颜色（默认纯黑） */
    const val OVERLAY_STROKE_COLOR = 0xFF000000.toInt()

    /** 换行动画时长（ms）：0 = 关闭动画（硬切） */
    const val OVERLAY_FADE_MS = 160
    val OVERLAY_FADE_RANGE = 0..500

    /** 标题显示内容：0 歌名 + 歌手（默认）/ 1 只歌名 / 2 只歌手 */
    const val OVERLAY_TITLE_MODE = 0

    // ------------------------------------------------ 标题块与分角色样式（v1.2.54）

    /**
     * 标题块放在歌词**上面还是下面**：0 = 上面（既有行为）/ 1 = 下面。
     *
     * 默认 0：升级后不动老用户的观感。放下面这一档是给「字幕式」场景用的 ——
     * 车机上歌名压在歌词上方会挡住视线中心，挪到下方更像原生字幕。
     */
    const val OVERLAY_TITLE_POS = 0

    /** 标题块的对齐：0 居中（默认）/ 1 居左 / 2 居右。与歌词的对齐**各管各的** */
    const val OVERLAY_TITLE_ALIGN = 0

    /**
     * 标题块文字颜色：0 = 跟随「歌词文字颜色」并压到 78% 不透明度，其余为 ARGB。
     *
     * 默认 0（跟随）：不做这个功能之前标题就是「歌词色的 78%」，
     * 升级后没人动过设置的那批用户不该看到颜色变样。
     */
    const val OVERLAY_TITLE_COLOR = 0

    /** 标题描边开关：默认关（既有行为 —— 标题一直没有投影） */
    const val OVERLAY_TITLE_STROKE_ON = false

    /** 标题描边宽度（dp）：默认 2，开关关掉时不画 */
    const val OVERLAY_TITLE_STROKE_WIDTH_DP = 2
    val OVERLAY_TITLE_STROKE_WIDTH_RANGE = 1..4

    /** 标题描边颜色（默认纯黑，与歌词描边同色） */
    const val OVERLAY_TITLE_STROKE_COLOR = 0xFF000000.toInt()

    /**
     * 当前行字号（sp）。**0 = 跟随正文**（默认），非 0 为绝对磅值。
     *
     * 为什么用磅值而不是「正文的百分比」（v1.2.54 改）：百分比要用户自己换算，
     * 而且只能在 60–180% 这段里拧；磅值所见即所得，配合 −/＋ 步进可以一直加减，
     * 不设上下限。0 保留为「跟随正文」——正文一调它跟着走，这是默认形态。
     */
    const val OVERLAY_CURRENT_SP = 0

    /** 其他行（上下句）字号（sp）：0 = 跟随正文（默认），非 0 为绝对磅值 */
    const val OVERLAY_CONTEXT_SP = 0

    /**
     * 其他行颜色：0 = 跟随「歌词文字颜色」（再按压暗算不透明度），其余为 ARGB。
     *
     * 默认 0：其他行与当前行同色相、只有明暗差别，是升级前的观感；
     * 想做成「当前行高亮 + 其他行灰色」的人自己挑一个色即可。
     */
    const val OVERLAY_CONTEXT_COLOR = 0

    // ---- 逐字歌词（参照 anylyric 0.2.28）----

    /**
     * 逐字歌词开关，**默认关**：60ms 重绘是真实开销，很短的句子逐字扫过去只剩闪烁。
     *
     * 放在 Prefs 全局而不是样式预设：预设是「外观皮肤」，而这是「功能开关」——
     * 若混进预设，切一套预设就会把逐字悄悄关掉。
     */
    const val OVERLAY_WORD_BY_WORD = false

    /**
     * 已唱字的颜色（ARGB）：0 = 跟随当前行颜色（默认）。
     * 用 0 当哨兵而不是布尔：颜色本身不会是 0（全透明黑没意义）。
     */
    const val OVERLAY_WORD_SUNG_COLOR = 0

    /** 未唱字的不透明度（0.1–1）：默认 0.55，亮暗对比看得出来又不至于读不出。 */
    const val WORD_UNSUNG_ALPHA_DEFAULT = 0.55f
    const val WORD_UNSUNG_ALPHA_MIN = 0.1f
    const val WORD_UNSUNG_ALPHA_MAX = 1f

    /**
     * 悬浮窗宽度（屏幕宽度的百分比，1..100）。
     *
     * ⚠️ **默认给 80% 而不是 100%** —— 窗口宽度与「横向能拖多远」是同一枚硬币的两面：
     * `OverlayPositioner` 的横向夹取上限是「屏宽 − 窗口宽」，**100% 时这个上限正好是 0**，
     * 窗口在横向上被钉死在最左边。哪怕拖动接线完全正确，用户看到的也只会是
     * 「悬浮窗只能上下移动」—— 这不是 bug，是几何必然（2026-10-16 被用户当作 bug 报回来）。
     * 留出这 20% 才让「拖到屏幕任意位置」这件事成立。
     */
    const val OVERLAY_WIDTH_PERCENT = 80

    /**
     * 悬浮窗里的歌词文字颜色（纯白）。
     *
     * ⚠️ 这里原先是「**未唱**部分的文字颜色」，与「已唱部分的颜色」成对存在。
     * 逐字染色移除后（v1.1.8）它就是悬浮窗文字的唯一颜色 ——
     * 当前行与其它行的区分交给「最亮最粗 vs 压暗」，不再靠颜色。
     */
    const val OVERLAY_TEXT_COLOR = 0xFFFFFFFF.toInt()

    /**
     * 音效方案与播放过渡（v1.1.52）出厂值之前，先落焦点策略默认：
     * STANDARD = Media3 内建（与历史行为一致）。
     */
    const val FOCUS_LOSS_MODE = "STANDARD"

    /**
     * 暂停时是否继续持有音频焦点：车机版默认开（防止一暂停就被车机默认音乐软件抢走会话），
     * 普通版默认关（遵循系统规范，暂停即让出焦点）。用户可在「设置 → 播放行为」手动覆盖。
     */
    val HOLD_FOCUS_WHEN_PAUSED: Boolean = BuildConfig.BYD_IOT

    /**
     * 音效按输出设备自动挂档出厂值：总开关关、无绑定、不在会话、无快照。
     * 与车载音效档案（CAR_SCHEME_ID / SOUND_STASH）互相独立、互不覆盖。
     */
    const val DEVICE_SCHEME_ENABLED = false
    const val DEVICE_SCHEME_BINDINGS = ""
    const val DEVICE_SCHEME_CURRENT = ""
    const val DEVICE_STASH = ""

    /** 多播放队列快照出厂值：空（没有保存过任何队列） */
    const val QUEUE_SNAPSHOTS = ""

    /** 车载蓝牙歌词（实验室）：默认关 —— 会改写通知/车机标题，且车机兼容性未知 */
    const val BT_CAR_LYRIC = false

    const val MIN_DURATION_SEC = 60
    const val AUTO_UPDATE = true
    val UPDATE_ROUTE = DownloadRoute.AUTO

    /**
     * 扫描黑名单出厂名单：**空**（不做任何过滤，行为与旧版一致）。
     * 管理入口在 设置 → 曲库 →「扫描黑名单」；规则语义见 [ScanBlocklist]。
     */
    val SCAN_BLOCKLIST: Set<String> = emptySet()

    /** 悬浮窗宽度百分比的合法区间 */
    val OVERLAY_WIDTH_RANGE = 1..100

    /**
     * 「不显示悬浮窗的应用」出厂名单：**空**。
     *
     * 空 = 功能完全不介入（检测通道都不启动）。勾选入口在
     * 设置 → 歌词 → 桌面悬浮歌词 →「不显示悬浮窗的应用」弹窗里，
     * 用户自己在车机上勾（设计见 docs/design/设计-悬浮窗按应用隐藏.md）。
     */
    val OVERLAY_HIDDEN_APPS: Set<String> = emptySet()

    /**
     * 360 全景打开时是否收起悬浮窗：默认**开**。
     *
     * 读车机系统属性 `sys.byd.pano`（比亚迪 DiLink 在 360 打开时写 1），
     * **不需要无障碍 / 使用情况访问权限**。属性不存在的机型读不到，按未打开处理，
     * 因此默认开对非 BYD 车机与手机没有副作用，用户无需先授权即可获得「360 时隐藏」。
     */
    const val OVERLAY_HIDE_WHEN_PANO = true

    /** 「前台应用记录」出厂值：关（行为记录要用户显式开启） */
    const val FOREGROUND_LOG_ENABLED = false

    /**
     * 调试分区是否已解锁：出厂 **false**（默认隐藏）。
     *
     * 排障工具（前台应用记录 / 悬浮歌词自检 / 崩溃日志 / 开机自启）对普通用户没有意义，
     * 摆在设置页里只会让人误点。隐藏入口 → 在「关于」连点 5 次解锁 → 调试区顶部有开关可关回去。
     * 只记「是否解锁」，不记连点次数 —— 次数是界面态，重启即清零。
     */
    const val DEBUG_UNLOCKED = false

    // ================================================================ 音效方案与播放过渡（v1.1.52）

    /** 手机模式当前音效方案（[com.luckylearning.windtone.playback.SoundSchemes] 的 id）；空串 = 没选过方案 */
    const val SOUND_SCHEME_ID = ""

    /** 车载模式当前音效方案；空串 = 进入车载模式不改声音 */
    const val CAR_SCHEME_ID = ""

    /**
     * 进入车载模式前的音效值快照（[com.luckylearning.windtone.playback.SoundStash] 编码）。
     * 空串 = 没有在车载模式里换过声音，退出时无需恢复。
     */
    const val SOUND_STASH = ""

    /** 切歌淡入淡出：出厂关（突然改变切歌手感比收益更吵） */
    const val FADE_ENABLED = false

    /** 淡入淡出时长（毫秒），单向各计 */
    const val FADE_DURATION_MS = 2000

    /** 淡入淡出时长的合法区间（毫秒）：0.5 秒以下基本无感，6 秒以上像卡带 */
    val FADE_DURATION_RANGE = 500..6000

    /** 左右声道平衡（#9）：-100..100，0=居中；走 Media3 ChannelMixing，不依赖 AudioEffect */
    const val STEREO_BALANCE = 0

    /** 曲间响度平衡：出厂关（需要后台分析音频，用户显式开启） */
    const val LOUDNESS_BALANCE = false
    const val REPLAY_GAIN_MODE = "TRACK"

    /** 用户命名的均衡器预设（[com.luckylearning.windtone.playback.UserEqPresets] 编码）；空串 = 还没存过 */
    const val EQ_USER_PRESETS = ""

    /** E2 soft EQ: user confirm switch when hard EQ DEVICE_REJECTED (default off) */
    const val SOFT_EQ_USER_CONFIRM = false

    /** Active scene profile id ([com.luckylearning.windtone.playback.SceneProfiles]); empty = off */
    const val SCENE_ID = ""

    /** Snapshot before entering a scene ([com.luckylearning.windtone.playback.SceneStash]) */
    const val SCENE_STASH = ""
}
