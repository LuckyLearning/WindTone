package com.luckylearning.windtone.data

// ---- 1. 音乐库与扫描 ----
internal const val KEY_LIB_LOSSLESS_ONLY = "library_lossless_only"
internal const val KEY_LIB_FORMAT_EXTS = "library_format_exts"
internal const val KEY_LIB_ALBUM_GRID = "library_album_grid"
internal const val KEY_SCAN_SCOPE = "scan_scope"
internal const val KEY_SCAN_SCOPE_CHOSEN = "scan_scope_chosen"
internal const val KEY_LAST_SCAN_FP = "last_scan_fingerprint"
internal const val KEY_LAST_SCAN_AT = "last_scan_at"
internal const val KEY_DEEP_SCAN = "deep_scan"
internal const val KEY_SCAN_BLOCKLIST = "scan_blocklist"
internal const val KEY_MIN_DURATION_SEC = "min_song_duration_sec"
/** 旧的**全局**排序键：v1.1.4 起排序按视图各存一份，它只作老数据兼容回落 */
internal const val KEY_SORT = "sort"

/** 排序方向（升序 / 降序）：v1.3.76 新增，作用于当前排序方式 */
internal const val KEY_SORT_ASCENDING = "sort_ascending"

/** 各视图的排序键前缀：`sort_SONGS` / `sort_ALBUM` / `sort_ARTIST` / `sort_FOLDER` / `sort_PLAYLIST` */
internal const val KEY_SORT_PREFIX = "sort_"
internal const val KEY_VIEW = "library_view"

// ---- 2. 播放 ----
internal const val KEY_FOCUS_LOSS_MODE = "focus_loss_mode"
internal const val KEY_HOLD_FOCUS_WHEN_PAUSED = "hold_focus_when_paused"
internal const val KEY_DEVICE_SCHEME_ENABLED = "device_scheme_enabled"
internal const val KEY_DEVICE_SCHEME_BINDINGS = "device_scheme_bindings"
internal const val KEY_DEVICE_SCHEME_CURRENT = "device_scheme_current"
internal const val KEY_DEVICE_STASH = "device_stash"
internal const val KEY_QUEUE_SNAPSHOTS = "queue_snapshots"
internal const val KEY_BT_CAR_LYRIC = "bt_car_lyric"
internal const val KEY_AUTO_RESUME = "auto_resume_playback"
internal const val KEY_AUTO_PLAY_ON_BOOT = "auto_play_on_boot"
internal const val KEY_QUEUE_END_PAUSE = "queue_end_pause"
internal const val KEY_MUTE_AUTO_PAUSE = "mute_auto_pause"
/** 播放队列默认播放方式（PlayMode.name；缺省按 [SettingsDefaults.DEFAULT_PLAY_MODE]） */
internal const val KEY_DEFAULT_PLAY_MODE = "default_play_mode"
/** 播放时自动跳过不喜欢的歌曲（默认开） */
internal const val KEY_SKIP_DISLIKED = "skip_disliked"
/** 车机语音调试开关（默认关；开启后才记录语音调试日志） */
internal const val KEY_CAR_VOICE_DEBUG = "car_voice_debug"

// ---- 3. 播放页歌词 ----
internal const val KEY_LYRIC_SCALE = "lyric_scale"
internal const val KEY_LYRIC_TAP_SEEKS = "lyric_tap_seeks"
/** 车机播放页歌词页隐藏右侧旋转封面，让歌词占满宽度（默认关） */
internal const val KEY_CAR_HIDE_VINYL = "car_hide_vinyl"
internal const val KEY_OVERLAY_HANDLES = "overlay_handles"
internal const val KEY_OVERLAY_HANDLE_COLLAPSE = "overlay_handle_collapse"
internal const val KEY_OVERLAY_HANDLE_PLAY_PAUSE = "overlay_handle_play_pause"
internal const val KEY_OVERLAY_HANDLE_PLAYER = "overlay_handle_player"
internal const val KEY_OVERLAY_HANDLE_ORDER = "overlay_handle_order"
internal const val KEY_ONLINE_QUALITY = "online_quality"
/** 平台 → 脚本 ownerId 的选择（JSON；空 = 自动） */
internal const val KEY_ONLINE_SOURCE_CHOICE = "online_source_choice"
/** 在线歌单 / 排行榜默认使用的平台（kw / kg / tx / mg / wy） */
internal const val KEY_ONLINE_DISCOVER_SOURCE = "online_discover_source"
/** 歌词默认获取平台（kw / kg / tx / mg / wy） */
internal const val KEY_LYRIC_FETCH_SOURCE = "lyric_fetch_source"

/** 内置在线平台 id 集合（酷我 / 酷狗 / QQ / 咪咕 / 网易云） */
val ONLINE_PLATFORM_IDS: Set<String> = linkedSetOf("kw", "kg", "tx", "mg", "wy")

/** 在线音质的合法取值（与洛雪脚本协议一致；空串 = 最高可用） */
val QUALITY_IDS: Set<String> = setOf("", "128k", "320k", "flac", "flac24bit")
internal const val KEY_ONLINE_CACHE_PREFETCH = "online_cache_prefetch"
internal const val KEY_ONLINE_PARALLEL_DOWNLOAD = "online_parallel_download"
internal const val KEY_ONLINE_SAVE_TO_DIRECTORY = "online_save_to_directory"
internal const val KEY_ONLINE_SAVE_DIRECTORY_URI = "online_save_directory_uri"
internal const val KEY_ONLINE_AUTO_UPDATE_SUBSCRIPTIONS = "online_auto_update_subscriptions"
internal const val KEY_ONLINE_AUTO_UPDATE_WIFI_ONLY = "online_auto_update_wifi_only"
internal const val KEY_ONLINE_PLAYLIST_DOWNLOAD_WIFI_ONLY = "online_playlist_download_wifi_only"
internal const val KEY_LYRICS_PANE = "lyrics_pane_visible"
/** 播放页中部页序号（0 信息 / 1 图片 / 2 歌词，v1.2.55）。旧布尔键只读作迁移。 */
internal const val KEY_PLAYER_PANE = "player_pane"
/** 打开应用默认进入播放页（默认关） */
internal const val KEY_OPEN_PLAYER_ON_LAUNCH = "open_player_on_launch"
/** 播放页默认进入歌词页（默认关） */
internal const val KEY_DEFAULT_LYRICS_PANE = "default_lyrics_pane"
// ⚠️ 逐字歌词移除后（v1.1.8）有三个键不再读写：`lyric_word_by_word` /
//    `lyric_sung_color` / `lyric_overlay_sung_color`。它们仍留在老用户的
//    SharedPreferences 里，**刻意不做清理** —— 为三个死键写迁移代码不划算，
//    且新装用户根本不会产生它们。看到它们别再当 bug 排查。

// ---- 4. 均衡器与音效 ----
internal const val KEY_EQ_ENABLED = "eq_enabled"
internal const val KEY_EQ_PRESET_ID = "eq_preset_id"
internal const val KEY_EQ_BANDS = "eq_bands"
internal const val KEY_EQ_BASS = "eq_bass"
internal const val KEY_EQ_VIRTUAL = "eq_virtual"
internal const val KEY_EQ_LOUDNESS = "eq_loudness"
internal const val KEY_EQ_REVERB_ID = "eq_reverb_id"
internal const val KEY_SOFT_EQ_USER_CONFIRM = "soft_eq_user_confirm"
internal const val KEY_SOUND_SCHEME_ID = "sound_scheme_id"
internal const val KEY_CAR_SCHEME_ID = "car_scheme_id"
internal const val KEY_SOUND_STASH = "sound_stash"
internal const val KEY_FADE_ENABLED = "fade_enabled"
internal const val KEY_FADE_DURATION_MS = "fade_duration_ms"
internal const val KEY_STEREO_BALANCE = "stereo_balance"
internal const val KEY_LOUDNESS_BALANCE = "loudness_balance"
internal const val KEY_REPLAY_GAIN_MODE = "replay_gain_mode"
internal const val KEY_EQ_USER_PRESETS = "eq_user_presets"
internal const val KEY_SCENE_ID = "scene_id"
internal const val KEY_SCENE_STASH = "scene_stash"

// ---- 5. 桌面悬浮歌词 ----
internal const val KEY_LYRIC_OVERLAY = "lyric_overlay"

/** 悬浮歌词输出到哪块屏幕（v1.2.52）：`Display.getDisplayId()`，0 = 主屏 */
internal const val KEY_LYRIC_OVERLAY_DISPLAY_ID = "lyric_overlay_display_id"
internal const val KEY_LYRIC_OVERLAY_X = "lyric_overlay_x"
internal const val KEY_LYRIC_OVERLAY_Y = "lyric_overlay_y"
internal const val KEY_LYRIC_OVERLAY_LINES = "lyric_overlay_lines"
internal const val KEY_LYRIC_OVERLAY_TITLE = "lyric_overlay_show_title"

/** 字号（sp）与标题占正文的百分比，v1.1.51 起取代下面的 scale 两键 */
internal const val KEY_LYRIC_OVERLAY_TEXT_SP = "lyric_overlay_text_sp"
internal const val KEY_LYRIC_OVERLAY_TITLE_PERCENT = "lyric_overlay_title_percent"

/** 旧字号档位（0/1/2）—— 只读，用于迁移；别再写 */
internal const val KEY_LYRIC_OVERLAY_TITLE_SCALE = "lyric_overlay_title_scale"
internal const val KEY_LYRIC_OVERLAY_TEXT_SCALE = "lyric_overlay_text_scale"

/** 旧底板三档 —— 只读，用于迁移 */
internal const val KEY_LYRIC_OVERLAY_BACKDROP = "lyric_overlay_backdrop"
internal const val KEY_LYRIC_OVERLAY_PAUSE_MODE = "lyric_overlay_pause_mode"
internal const val KEY_LYRIC_OVERLAY_ALIGN = "lyric_overlay_align"
internal const val KEY_LYRIC_OVERLAY_WIDTH = "lyric_overlay_width_percent"
internal const val KEY_LYRIC_OVERLAY_TEXT_COLOR = "lyric_overlay_text_color"
internal const val KEY_LYRIC_OVERLAY_FULL_HEIGHT = "lyric_overlay_full_height"
/** 全屏模式的宽度（屏宽百分比）与水平位置（余量百分比），与单条字幕分开存 */
internal const val KEY_LYRIC_OVERLAY_FULL_WIDTH = "lyric_overlay_full_width_percent"
internal const val KEY_LYRIC_OVERLAY_BOX_HEIGHT = "lyric_overlay_box_height_percent"
internal const val KEY_LYRIC_OVERLAY_FULL_HEIGHT_PCT = "lyric_overlay_full_height_percent"
internal const val KEY_LYRIC_OVERLAY_X_PCT = "lyric_overlay_x_percent"
internal const val KEY_LYRIC_OVERLAY_Y_PCT = "lyric_overlay_y_percent"
internal const val KEY_LYRIC_OVERLAY_FULL_Y_PCT = "lyric_overlay_full_y_percent"
internal const val KEY_LYRIC_OVERLAY_BG_COLOR = "lyric_overlay_bg_color"
internal const val KEY_LYRIC_OVERLAY_BG_ALPHA = "lyric_overlay_bg_alpha_percent"

/** 旧「自定义背景」开关 —— 只读，用于迁移（v1.1.51 起背景始终可自定义） */
internal const val KEY_LYRIC_OVERLAY_CUSTOM_BG = "lyric_overlay_custom_bg"
internal const val KEY_LYRIC_OVERLAY_FULL_OFFSET = "lyric_overlay_full_offset_percent"

// ---- 样式细节（v1.1.52）----
internal const val KEY_LYRIC_OVERLAY_CORNER = "lyric_overlay_corner_dp"
internal const val KEY_LYRIC_OVERLAY_BORDER_W = "lyric_overlay_border_width_dp"
internal const val KEY_LYRIC_OVERLAY_BORDER_C = "lyric_overlay_border_color"
internal const val KEY_LYRIC_OVERLAY_LINE_SPACING = "lyric_overlay_line_spacing_dp"
internal const val KEY_LYRIC_OVERLAY_CURRENT_COLOR = "lyric_overlay_current_color"
internal const val KEY_LYRIC_OVERLAY_DIM = "lyric_overlay_dim_percent"
internal const val KEY_LYRIC_OVERLAY_STROKE_W = "lyric_overlay_stroke_width_dp"
internal const val KEY_LYRIC_OVERLAY_STROKE_ON = "lyric_overlay_stroke_on"
internal const val KEY_LYRIC_OVERLAY_STROKE_C = "lyric_overlay_stroke_color"
internal const val KEY_LYRIC_OVERLAY_FADE = "lyric_overlay_fade_ms"
internal const val KEY_LYRIC_OVERLAY_TITLE_MODE = "lyric_overlay_title_mode"

// ---- 标题块与分角色样式（v1.2.54）----
internal const val KEY_LYRIC_OVERLAY_TITLE_POS = "lyric_overlay_title_pos"
internal const val KEY_LYRIC_OVERLAY_TITLE_ALIGN = "lyric_overlay_title_align"
internal const val KEY_LYRIC_OVERLAY_TITLE_C = "lyric_overlay_title_color"
internal const val KEY_LYRIC_OVERLAY_TITLE_STROKE_ON = "lyric_overlay_title_stroke_on"
internal const val KEY_LYRIC_OVERLAY_TITLE_STROKE_W = "lyric_overlay_title_stroke_width_dp"
internal const val KEY_LYRIC_OVERLAY_TITLE_STROKE_C = "lyric_overlay_title_stroke_color"

/** 标题字号（sp，独立磅值；旧百分比键 [KEY_LYRIC_OVERLAY_TITLE_PERCENT] 只读迁移用） */
internal const val KEY_LYRIC_OVERLAY_TITLE_SP = "lyric_overlay_title_sp"

/** 当前行 / 其他行字号（sp）：0 = 跟随正文，非 0 = 绝对磅值 */
internal const val KEY_LYRIC_OVERLAY_CURRENT_SP = "lyric_overlay_current_sp"
internal const val KEY_LYRIC_OVERLAY_CONTEXT_SP = "lyric_overlay_context_sp"
internal const val KEY_LYRIC_OVERLAY_CONTEXT_C = "lyric_overlay_context_color"

/** 逐字歌词：开关全局单份；两个样式项随外观分日夜两套（见 STYLE_KEYS） */
internal const val KEY_WORD_BY_WORD = "overlay_word_by_word"
internal const val KEY_WORD_SUNG_COLOR = "overlay_word_sung_color"
internal const val KEY_WORD_UNSUNG_ALPHA = "overlay_word_unsung_alpha"

// ---- 6. 前台检测与调试 ----
internal const val KEY_LYRIC_OVERLAY_HIDDEN_APPS = "lyric_overlay_hidden_apps"

/**
 * 360 全景（比亚迪 `sys.byd.pano = 1`）打开时是否收起悬浮窗。
 *
 * 零权限触发，默认开；属性不存在时读不到 → 按未打开处理，对非 BYD 机型无副作用。
 */
internal const val KEY_LYRIC_OVERLAY_HIDE_WHEN_PANO = "lyric_overlay_hide_when_pano"
internal const val KEY_FOREGROUND_LOG_ENABLED = "foreground_log_enabled"
internal const val KEY_DEBUG_UNLOCKED = "settings_debug_unlocked"

// ---- 7. 外观与主题 ----
internal const val KEY_THEME_MODE = "theme_mode"
internal const val KEY_DYNAMIC_THEME = "dynamic_theme"
internal const val KEY_MATERIAL_YOU = "material_you"

/** 流畅模式（低性能降级）：默认关；低性能设备首次安装自动写入 true */
internal const val KEY_SMOOTH_MODE = "smooth_mode"

/** 流畅模式子开关（默认开；仅在流畅模式开启时生效，允许逐项放回完整效果） */
internal const val KEY_SMOOTH_NO_COVER = "smooth_no_cover"
internal const val KEY_SMOOTH_NO_PRESS = "smooth_no_press"
internal const val KEY_SMOOTH_INSTANT_NAV = "smooth_instant_nav"
internal const val KEY_SMOOTH_NO_LYRIC_ANIM = "smooth_no_lyric_anim"
internal const val KEY_SMOOTH_INSTANT_SWIPE = "smooth_instant_swipe"
internal const val KEY_SMOOTH_NO_FX = "smooth_no_fx"
internal const val KEY_CAR_MODE = "car_mode"
internal const val KEY_BT_AUTO_CAR_ENABLED = "bt_auto_car_enabled"
internal const val KEY_BT_AUTO_CAR_ANY_DEVICE = "bt_auto_car_any_device"
internal const val KEY_BT_AUTO_CAR_DEVICES = "bt_auto_car_devices"
internal const val KEY_BT_AUTO_CAR_RESTORE = "bt_auto_car_restore"
internal const val KEY_BT_AUTO_CAR_SESSION = "bt_auto_car_session"
internal const val KEY_BT_AUTO_CAR_STASH = "bt_auto_car_stash"

// ---- 8. 应用内更新 ----
internal const val KEY_AUTO_UPDATE = "auto_check_update"
internal const val KEY_LAST_UPDATE_CHECK = "last_update_check_at"
internal const val KEY_UPDATE_ROUTE = "update_download_route"
internal const val KEY_UPDATE_READY_APK = "update_ready_apk_path"
internal const val KEY_UPDATE_READY_APK_VERSION = "update_ready_apk_version"

// ------------------------------------------------ 悬浮窗外观的白天 / 夜间两套（v1.2.52）

/**
 * 分两套的键（27 项）。夜间那套用 `d_` 前缀，逐键继承白天（见 [OverlayStylePrefs]）。
 *
 * **刻意不在这里的键** —— 它们只有一套，属于「要不要显示 / 显示在哪」而非「长什么样」：
 *  - [KEY_LYRIC_OVERLAY]：总开关。若分两套，天一亮/天一黑悬浮窗会自己消失，
 *    用户根本想不到是主题干的；
 *  - [KEY_LYRIC_OVERLAY_HIDDEN_APPS]：隐藏名单（行为规则，与外观无关）；
 *  - [KEY_LYRIC_OVERLAY_FULL_HEIGHT]：单条字幕 ↔ 全屏歌词的**形态**切换，
 *    等同于换布局，不是换皮肤，两套形态各有自己的尺寸键（那几个键是分两套的）；
 *  - [KEY_LYRIC_OVERLAY_DISPLAY_ID]：输出屏幕（拔屏 / 换屏是硬件事实，不该被主题改）；
 *  - 侧钮四键（`overlay_handle_*`）：车载模式的按键布局，同理；
 *  - 三个迁移用的旧键（`*_scale` / `*_backdrop` / `*_custom_bg`）：只读，不参与分流，
 *    夜间回落读到的就是白天那次迁移结果，正是想要的。
 */
internal val STYLE_KEYS: Set<String> = setOf(
    // 正文与标题
    KEY_LYRIC_OVERLAY_LINES,
    KEY_LYRIC_OVERLAY_TITLE,
    KEY_LYRIC_OVERLAY_TEXT_SP,
    KEY_LYRIC_OVERLAY_TITLE_PERCENT,
    KEY_LYRIC_OVERLAY_TITLE_MODE,
    // 标题块的位置 / 对齐 / 颜色 / 描边（v1.2.54）
    KEY_LYRIC_OVERLAY_TITLE_POS,
    KEY_LYRIC_OVERLAY_TITLE_ALIGN,
    KEY_LYRIC_OVERLAY_TITLE_C,
    KEY_LYRIC_OVERLAY_TITLE_STROKE_ON,
    KEY_LYRIC_OVERLAY_TITLE_STROKE_W,
    KEY_LYRIC_OVERLAY_TITLE_STROKE_C,
    KEY_LYRIC_OVERLAY_TITLE_SP,
    KEY_LYRIC_OVERLAY_TEXT_COLOR,
    KEY_LYRIC_OVERLAY_CURRENT_COLOR,
    // 当前行 / 其他行的字号与颜色（v1.2.54）
    KEY_LYRIC_OVERLAY_CURRENT_SP,
    KEY_LYRIC_OVERLAY_CONTEXT_SP,
    KEY_LYRIC_OVERLAY_CONTEXT_C,
    // 逐字的两个样式项属于「长什么样」，随日夜两套分流；
    // 开关键 KEY_WORD_BY_WORD 刻意不在此（全局单份，切主题不会自己关掉）。
    KEY_WORD_SUNG_COLOR,
    KEY_WORD_UNSUNG_ALPHA,
    KEY_LYRIC_OVERLAY_DIM,
    KEY_LYRIC_OVERLAY_ALIGN,
    KEY_LYRIC_OVERLAY_LINE_SPACING,
    KEY_LYRIC_OVERLAY_PAUSE_MODE,
    KEY_LYRIC_OVERLAY_FADE,
    // 底板与描边
    KEY_LYRIC_OVERLAY_BG_COLOR,
    KEY_LYRIC_OVERLAY_BG_ALPHA,
    KEY_LYRIC_OVERLAY_CORNER,
    KEY_LYRIC_OVERLAY_BORDER_W,
    KEY_LYRIC_OVERLAY_BORDER_C,
    KEY_LYRIC_OVERLAY_STROKE_W,
    KEY_LYRIC_OVERLAY_STROKE_ON,
    KEY_LYRIC_OVERLAY_STROKE_C,
    // 尺寸与位置（两套形态各一组）
    KEY_LYRIC_OVERLAY_WIDTH,
    KEY_LYRIC_OVERLAY_BOX_HEIGHT,
    KEY_LYRIC_OVERLAY_X_PCT,
    KEY_LYRIC_OVERLAY_Y_PCT,
    KEY_LYRIC_OVERLAY_FULL_WIDTH,
    KEY_LYRIC_OVERLAY_FULL_HEIGHT_PCT,
    KEY_LYRIC_OVERLAY_FULL_OFFSET,
    KEY_LYRIC_OVERLAY_FULL_Y_PCT,
)
