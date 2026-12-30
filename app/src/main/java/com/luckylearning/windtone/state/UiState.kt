package com.luckylearning.windtone.state

import androidx.compose.runtime.Immutable
import androidx.media3.common.Player
import com.luckylearning.windtone.data.AudioInspector
import com.luckylearning.windtone.data.DownloadRoute
import com.luckylearning.windtone.data.DuplicateGroup
import com.luckylearning.windtone.data.ListenCalendarMonth
import com.luckylearning.windtone.data.ListeningReport
import com.luckylearning.windtone.data.ReportFilter
import com.luckylearning.windtone.data.ScanScope
import com.luckylearning.windtone.data.SettingsDefaults
import com.luckylearning.windtone.data.LibraryFormatFilter
import com.luckylearning.windtone.data.SortOrder
import com.luckylearning.windtone.data.UpdateInfo
import com.luckylearning.windtone.data.buildListeningReport
import com.luckylearning.windtone.data.db.SongStateEntity
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.lyrics.Lyrics
import com.luckylearning.windtone.R
import com.luckylearning.windtone.ui.AppStrings

/**
 * 界面状态的**全部类型定义**。
 *
 * 这些类型原先散在 `MusicViewModel.kt` 文件头部。分域之后它们被四个 ViewModel
 * 与若干无状态组件（如 [playModeOf]）共用，所以单独成文件——
 * 谁都不再需要 import 某个具体的 ViewModel 才能拿到状态类型。
 */

// ---------------------------------------------------------------- 曲库

/** 库主视图：歌曲 / 专辑 / 歌手 / 合辑艺人 / 流派 / 年代 / 文件夹 / 歌单 */
enum class LibraryView {
    SONGS,
    ALBUM,
    ARTIST,
    ALBUM_ARTIST,
    GENRE,
    YEAR,
    FOLDER,
    PLAYLIST,
    ;

    /** 非 Compose 兜底；主路径走 UiText.displayName / labelRes。 */
    val label: String
        get() {
            val id = when (this) {
                SONGS -> R.string.view_songs
                ALBUM -> R.string.view_albums
                ARTIST -> R.string.view_artists
                ALBUM_ARTIST -> R.string.view_album_artists
                GENRE -> R.string.view_genres
                YEAR -> R.string.view_years
                FOLDER -> R.string.view_folders
                PLAYLIST -> R.string.view_playlists
            }
            val s = AppStrings.s(id)
            return s.ifEmpty {
                when (this) {
                    SONGS -> "歌曲"
                    ALBUM -> "专辑"
                    ARTIST -> "歌手"
                    ALBUM_ARTIST -> "合辑艺人"
                    GENRE -> "流派"
                    YEAR -> "年代"
                    FOLDER -> "文件夹"
                    PLAYLIST -> "歌单"
                }
            }
        }

    companion object {
        /** 从持久化的名字还原，非法值回落到「歌曲」 */
        fun from(name: String): LibraryView = entries.firstOrNull { it.name == name } ?: SONGS
    }
}

/** 专辑 / 歌手 / 文件夹的分组条目 */
@Immutable
data class GroupInfo(
    val key: String,
    val title: String,
    val subtitle: String,
    val count: Int,
    val sample: Song?,
)

/** 歌单条目（含四个固定的虚拟歌单：最近播放 / 最近添加 / 最常播放 / 我的收藏） */
@Immutable
data class PlaylistInfo(
    val id: Long,
    val name: String,
    val songCount: Int,
    /**
     * 列表封面用的前几首（最多 4 首，按歌单顺序）。
     * 0 首 → 占位图标；1 首 → 单图；2~4 首 → 2×2 拼图。
     */
    val coverSongs: List<Song> = emptyList(),
    val virtual: Boolean = false,
    /** 来源角标（`KW:123` / `WY:456` …），表示从平台转存的列表；自建为空 */
    val origin: String? = null,
    val description: String = "",
    val tags: List<String> = emptyList(),
    val folder: String = "",
    /** 自定义封面：本地图片文件路径，或 `track:<stableKey>` 表示用某首歌封面 */
    val coverUri: String = "",
    /** 置顶时间：0 = 未置顶 */
    val pinnedAt: Long = 0L,
    /** 最近一次从平台同步/更新时间 */
    val lastSyncAt: Long = 0L,
) {
    /** 兼容旧调用：拼图第一格 / 单图封面 */
    val coverSong: Song? get() = coverSongs.firstOrNull()
}

/** 歌单列表封面取前 [limit] 首，供 2×2 拼图。 */
fun playlistCoverSongs(songs: List<Song>, limit: Int = 4): List<Song> =
    if (limit <= 0) emptyList() else songs.take(limit)

/** 封面区布局：空歌单图标 / 单曲整图 / 2×2 拼图（不足 4 格留空格）。 */
enum class PlaylistCoverMode { ICON, SINGLE, GRID }

fun playlistCoverMode(coverCount: Int): PlaylistCoverMode = when {
    coverCount <= 0 -> PlaylistCoverMode.ICON
    coverCount == 1 -> PlaylistCoverMode.SINGLE
    else -> PlaylistCoverMode.GRID
}

/** 虚拟歌单的主键（负数，不会与自增歌单撞号） */
object VirtualPlaylist {
    const val RECENT = -1L
    const val MOST_PLAYED = -2L
    const val FAVORITES = -3L
    /** 「最近添加」——按歌曲 dateAdded 倒序（扫描入库 / MediaStore DATE_ADDED） */
    const val RECENTLY_ADDED = -4L
    // -5 / -6 原为「从未播放」「很久没听」，2026-12-09 用户拍板删除（实际用不上）。
    // 号段留空不再复用：历史持久化 / 外部跳转里若还留着旧 id，宁可查不到也不撞到别的列表。
    /** 「边播边存」——下载目录里的音频（虚拟列表，不写曲库） */
    const val DOWNLOADS = -7L

    /** 「不喜欢的歌曲」——只读管理列表，只允许取消标记或取消标记并播放，不能在此新增标记 */
    const val DISLIKED = -8L
}

/**
 * 从曲库歌曲列表抽出「最近添加」虚拟列表。
 *
 * 只保留 `dateAdded > 0` 的行（0 表示未知入库时间，沉底无意义）；
 * 上限与其它虚拟歌单一致（默认 100）。纯函数，方便单测与 PlaylistStore 共用。
 */
fun recentlyAddedSongs(songs: List<Song>, limit: Int = 100): List<Song> {
    if (limit <= 0 || songs.isEmpty()) return emptyList()
    return songs.asSequence()
        .filter { it.dateAdded > 0L }
        .sortedByDescending { it.dateAdded }
        .take(limit)
        .toList()
}

/**
 * 冷启动首帧的「最近播放」快速派生：只吃已经读进内存的歌曲与状态行，
 * 不查数据库、不等全库排序 / 拼音索引 / 歌单刷新。
 *
 * 按 `lastPlayedAt` 倒序还原内存里已有的曲目再取前 [limit] 条：
 * 不在内存曲库里的在线曲由后续全量刷新补齐，先过滤再截断可避免它们占掉首帧名额。
 */
fun recentSongsFromStates(
    songs: List<Song>,
    states: List<SongStateEntity>,
    limit: Int = 100,
): List<Song> {
    if (limit <= 0 || songs.isEmpty() || states.isEmpty()) return emptyList()
    val byId = songs.associateBy { it.dbId }
    return states.asSequence()
        .filter { it.lastPlayedAt > 0L }
        .sortedByDescending { it.lastPlayedAt }
        .mapNotNull { byId[it.songId] }
        .take(limit)
        .toList()
}

/**
 * 虚拟歌单的展示条目（名称 / 曲目数 / 封面取自曲库状态）。
 *
 * 为什么需要这个函数、而不是去 `LibraryUiState.playlists` 里找：那个列表里
 * **只有用户自建歌单**（直接来自 playlist 表），虚拟歌单从来没进去过 ——
 * 它们是「曲库内存状态的一个视图」，由界面现拼。
 * v1.1.12 之前「打开我的收藏」快捷方式就是去 `playlists` 里按 id 找，
 * 永远找不到，于是只切了个视图就结束，用户看到的是歌单列表页（见 §6.7）。
 * 收到这里之后，列表页与快捷方式走的是**同一个构造函数**，不会再各拼一份。
 */
fun virtualPlaylistInfo(id: Long, library: LibraryUiState): PlaylistInfo = when (id) {
    VirtualPlaylist.FAVORITES ->
        PlaylistInfo(
            id,
            AppStrings.s(R.string.vp_favorites).ifEmpty { "我的收藏" },
            library.extraFavorites.size,
            playlistCoverSongs(library.extraFavorites),
            virtual = true,
        )

    VirtualPlaylist.RECENT ->
        PlaylistInfo(
            id,
            AppStrings.s(R.string.vp_recent).ifEmpty { "最近播放" },
            library.extraRecent.size,
            playlistCoverSongs(library.extraRecent),
            virtual = true,
        )

    VirtualPlaylist.RECENTLY_ADDED ->
        PlaylistInfo(
            id,
            AppStrings.s(R.string.vp_recently_added).ifEmpty { "最近添加" },
            library.extraRecentlyAdded.size,
            playlistCoverSongs(library.extraRecentlyAdded),
            virtual = true,
        )

    VirtualPlaylist.MOST_PLAYED ->
        PlaylistInfo(
            id,
            AppStrings.s(R.string.vp_most_played).ifEmpty { "最常播放" },
            library.extraMostPlayed.size,
            playlistCoverSongs(library.extraMostPlayed),
            virtual = true,
        )

    VirtualPlaylist.DOWNLOADS ->
        PlaylistInfo(
            id,
            AppStrings.s(R.string.vp_downloads).ifEmpty { "边播边存" },
            library.extraDownloads.size,
            playlistCoverSongs(library.extraDownloads),
            virtual = true,
        )

    else -> error(AppStrings.s(R.string.vp_not_virtual, id).ifEmpty { "不是虚拟歌单：$id" })
}

/**
 * 设置页「扫描范围」里的一行目录。
 *
 * 为什么不是裸的 treeUri：用户要在这一行上做「排除 / 取消排除」的判断，
 * 得看到**目录名、路径、歌曲数与排除状态**，只给一串 `content://...` 说明不了任何事。
 * [treeUri] 仍是操作时用的键（扫描、移除、释放权限都按它走）。
 */
@Immutable
data class FolderItem(
    val treeUri: String,
    val name: String,
    val fullPath: String,
    val songCount: Int,
    /** 已排除：扫描时跳过这棵树，但**保留已导入的歌** */
    val excluded: Boolean = false,
)

@Immutable
data class LibraryUiState(
    val songs: List<Song> = emptyList(),
    val visible: List<Song> = emptyList(),
    val query: String = "",
    /** 曲库格式筛选（H5）；落盘见 Prefs.libraryFormatFilter */
    val formatFilter: LibraryFormatFilter = LibraryFormatFilter.NONE,
    val sortOrder: SortOrder = SortOrder.TITLE,
    /** 升降序切换（v1.3.76）：true = 相对当前排序项的自然方向反转 */
    val sortReversed: Boolean = false,
    val scanning: Boolean = false,
    val statusText: String = "",
    val skippedUnsupported: Int = 0,
    val lyricsCount: Int = 0,
    /**
     * 曲库的**首批装载是否已经给出结论**（v1.1.13 新增）。
     *
     * 语义是「要么拿到了歌，要么已经能确定就是没有」——不是「有歌」。
     * 为什么需要它：桌面入口（快捷方式 / 小组件）要等曲库就绪才能执行
     * （冷启动第一帧 `songs` 一定为空，那时调 `playQueue` 会被
     * `startQueue` 的 `if (queue.isEmpty()) return` 静默吞掉）。
     * 而「第一帧」再没有任何别的信号能判：`scanning` 此刻是 false（还没开始扫）、
     * `scanScope` 是上次选的值、`songs` 是空的 —— 三个都"看着像"已经就绪，
     * 早期的判据正是栽在这里（见 §6.7）。
     *
     * 注意 `scanning` 不能替代它：扫描中的空曲库应该**继续等**（扫完就有歌了），
     * 而装载结束的空曲库应该**立刻给提示**，两者恰好相反。
     */
    val libraryLoaded: Boolean = false,
    /**
     * 歌单（含虚拟歌单的曲目）是否已经算过至少一次（v1.1.13 新增）。
     *
     * [extraFavorites] 这些字段由 `PlaylistStore.refreshPlaylistsNow()` 填，
     * 与曲库装载是两条并行任务。所以「曲库就绪」不等于「收藏列表就绪」——
     * 「打开我的收藏」若只等前者，会打开一个还没算出内容的空收藏夹。
     */
    val playlistsLoaded: Boolean = false,
    val deepScan: Boolean = false,
    /** 扫描范围：未选择（首次安装）时不自动扫描，等待用户指定全盘或目录 */
    val scanScope: ScanScope = ScanScope.UNSET,
    /** 已导入的目录数量（含被排除的） */
    val folderCount: Int = 0,
    /** **参与扫描**的目录（SAF 树 URI）；被排除的目录不在这里 */
    val folderUris: List<String> = emptyList(),
    /** 目录明细（设置页展示与「排除」开关用） */
    val folders: List<FolderItem> = emptyList(),
    val view: LibraryView = LibraryView.SONGS,
    val groups: List<GroupInfo> = emptyList(),
    val selectedGroup: GroupInfo? = null,
    val detailSongs: List<Song> = emptyList(),
    val playlists: List<PlaylistInfo> = emptyList(),
    val selectedPlaylist: PlaylistInfo? = null,
    val playlistSongs: List<Song> = emptyList(),
    /**
     * 歌单内每首歌的**加入时间**（`playlist_songs.addedAt`，键为曲库主键）。
     *
     * 只服务于详情页「按加入时间排序」这一种视图：`Song` 本身不带这个字段，
     * 而按加入时间排序又不能靠 `dateAdded`（那是曲库入库时间，与加入歌单无关）。
     * 纯内存映射，不落库、不参与 schema。
     */
    val playlistAddedAt: Map<Long, Long> = emptyMap(),
    val favoriteUris: Set<String> = emptySet(),
    val extraRecent: List<Song> = emptyList(),
    val extraMostPlayed: List<Song> = emptyList(),
    val extraFavorites: List<Song> = emptyList(),
    /** 「最近添加」：按 Song.dateAdded 倒序，最多 100 首 */
    val extraRecentlyAdded: List<Song> = emptyList(),
    /** 「边播边存」：下载目录里的音频（只存在于虚拟列表，不写曲库） */
    val extraDownloads: List<Song> = emptyList(),
    /** 是否配置了下载目录；配置了就在「我的列表」里显示「边播边存」（空列表也显示） */
    val downloadsConfigured: Boolean = false,
    val letterIndex: Map<Char, Int> = emptyMap(),
    val searchHistory: List<String> = emptyList(),
    val playStats: PlayStats = PlayStats(),
    // ---------------- 多选（批次 8.3） ----------------
    /**
     * 是否处于多选态。
     *
     * 与 [selection] 分开是必要的：用户「全部取消勾选」之后仍然在多选态里
     * （底部操作栏要留着，方便他重新选），此时 selection 为空但 selecting 为 true。
     */
    val selecting: Boolean = false,
    /** 已勾选的歌曲（stableKey / uri） */
    val selection: Set<String> = emptySet(),
    // ---------------- 收听报告（批次 10.1） ----------------
    val report: ReportUiState? = null,
    // ---------------- 重复清理（批次 10.2） ----------------
    /** 已扫描出的重复分组；空列表表示「没有重复」或「还没扫过」 */
    val duplicates: List<DuplicateGroup> = emptyList(),
    val duplicatesScanned: Boolean = false,
    val duplicatesScanning: Boolean = false,
)

/** 播放统计概览（设置页展示与「数据与存储」快照用） */
@Immutable
data class PlayStats(
    /** 播放过的歌曲数 */
    val listenedSongs: Int = 0,
    val totalPlays: Long = 0L,
    /** 累计收听时长（毫秒） */
    val totalListenedMs: Long = 0L,
    val favorites: Int = 0,
)

/** 榜单条目（收听报告用）：只带展示需要的字段，不背整个 Song */
@Immutable
data class TopSong(
    val songId: Long,
    val stableKey: String,
    val title: String,
    val artist: String,
    val playCount: Int,
    val listenedMs: Long,
    val cover: Song?,
)

/**
 * 收听报告页的状态。
 *
 * [days] 变化时整份重算（切换 7 天 / 30 天）；曲线与时段分布来自 `listen_log` 的小时桶，
 * 榜单来自 `song_state` 的累计统计——两者都只读本地库，不产生任何网络请求。
 */
@Immutable
data class ReportUiState(
    val days: Int = 30,
    /** 音源筛选：全部 / 本地 / 洛雪 / 云盘 */
    val filter: ReportFilter = ReportFilter.ALL,
    val report: ListeningReport = EMPTY_REPORT,
    val topPlayed: List<TopSong> = emptyList(),
    val topListened: List<TopSong> = emptyList(),
    val loading: Boolean = false,
    /** 听歌日历（H7）；与报告共用同一小时桶数据源 */
    val calendar: CalendarUiState? = null,
)

/** 听歌日历某一月的 UI 状态 */
data class CalendarUiState(
    val year: Int,
    val month: Int,
    val monthData: ListenCalendarMonth? = null,
    val loading: Boolean = false,
)

/** 报告尚未加载时的占位（30 天空曲线），避免界面到处判空 */
val EMPTY_REPORT: ListeningReport = buildListeningReport(emptyList(), 0L, 1)

// ---------------------------------------------------------------- 播放

/**
 * 高频刷新的播放进度。
 *
 * 从 [PlayerUiState] 里拆出来的原因：进度每 200ms 就会变一次，
 * 混在 PlayerUiState 里会让整个主界面跟着每秒重组数次。
 * 拆开之后，只有真正读它的组件（进度条 / 迷你条 / 歌词面板）才重组。
 */
@Immutable
data class PlaybackProgress(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedMs: Long = 0L,
)

/**
 * 播放模式：把「随机」和「循环」两个开关归一成 4 个用户能理解的档位，
 * 共用播放页上的同一个按钮轮换，避免各占一个图标位。
 *
 * Media3 本身没有单一的“播放模式”，而是 `repeatMode`（关闭 / 列表 / 单曲）
 * 与 `shuffleModeEnabled` 两个独立开关；这里约定随机优先于循环，
 * 与主流播放器的表现一致。
 */
enum class PlayMode {
    /** 顺序播放：播完最后一首就停 */
    SEQUENTIAL,

    /** 列表循环 */
    REPEAT_ALL,

    /** 单曲循环 */
    REPEAT_ONE,

    /** 随机播放（乱序 + 列表循环） */
    SHUFFLE,
    ;

    /** 点击按钮后切换到下一档 */
    val next: PlayMode
        get() = when (this) {
            SEQUENTIAL -> REPEAT_ALL
            REPEAT_ALL -> REPEAT_ONE
            REPEAT_ONE -> SHUFFLE
            SHUFFLE -> SEQUENTIAL
        }

    /** 展示名，同时用作切换后的浮动提示文案 */
    val label: String
        get() {
            val id = when (this) {
                SEQUENTIAL -> R.string.play_mode_sequential
                REPEAT_ALL -> R.string.play_mode_repeat_all
                REPEAT_ONE -> R.string.play_mode_repeat_one
                SHUFFLE -> R.string.play_mode_shuffle
            }
            val s = AppStrings.s(id)
            return s.ifEmpty {
                when (this) {
                    SEQUENTIAL -> "顺序播放"
                    REPEAT_ALL -> "列表循环"
                    REPEAT_ONE -> "单曲循环"
                    SHUFFLE -> "随机播放"
                }
            }
        }

    /**
     * 该档位对应的 Media3 底层开关（随机优先：SHUFFLE 同时打开列表循环）。
     * [cyclePlayMode] 据此落定控制器；接线顺序（先关随机再设循环 / 先设 repeatMode 再开随机）
     * 由调用方负责，避免闪过中间态。
     */
    fun targets(): Pair<Int, Boolean> = when (this) {
        SEQUENTIAL -> Player.REPEAT_MODE_OFF to false
        REPEAT_ALL -> Player.REPEAT_MODE_ALL to false
        REPEAT_ONE -> Player.REPEAT_MODE_ONE to false
        SHUFFLE -> Player.REPEAT_MODE_ALL to true
    }
}

/** 由 Media3 的 repeatMode + shuffle 两个开关推导当前档位（随机优先） */
fun playModeOf(repeatMode: Int, shuffle: Boolean): PlayMode = when {
    shuffle -> PlayMode.SHUFFLE
    repeatMode == Player.REPEAT_MODE_ONE -> PlayMode.REPEAT_ONE
    repeatMode == Player.REPEAT_MODE_ALL -> PlayMode.REPEAT_ALL
    else -> PlayMode.SEQUENTIAL
}

@Immutable
data class PlayerUiState(
    val current: Song? = null,
    val isPlaying: Boolean = false,
    val durationMs: Long = 0L,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val shuffle: Boolean = false,
    val lyrics: Lyrics = Lyrics.EMPTY,
    val lyricsLoading: Boolean = false,
    val lyricOffsetMs: Int = 0,
    val lyricScale: Float = 1f,
    /** 点击歌词行是否跳转（默认关，v1.1.23） */
    val lyricTapSeeks: Boolean = SettingsDefaults.LYRIC_TAP_SEEKS,
    /** 车机播放页歌词页隐藏右侧旋转封面，让歌词占满宽度（默认关） */
    val carHideVinyl: Boolean = SettingsDefaults.CAR_HIDE_VINYL,
    /** 歌词页无操作自动隐藏（收起顶栏与控制键，触摸立即恢复；默认开） */
    val lyricAutoHide: Boolean = SettingsDefaults.LYRIC_AUTO_HIDE,
    /**
     * 双语歌词显示模式：0 中英都显示 / 1 只显示中文 / 2 只显示英文（v1.1.18）。
     *
     * ⚠️ 这里已经**过滤过**的 [lyrics] 才是正确显示源；原始歌词在引擎里另存一份，
     * 只给导出用。别在渲染处再按本字段过滤一遍。
     */
    /** 播放页中部当前页序号（0 信息 / 1 图片 / 2 歌词）；跨会话保留，见 [PlayerPane] */
    val playerPane: Int = SettingsDefaults.PLAYER_PANE,
    /** 车载模式：启动直进播放页 + 播放页 5 秒无操作进入沉浸态 */
    val carMode: Boolean = false,
    /** 打开应用默认进入播放页（默认关） */
    val openPlayerOnLaunch: Boolean = SettingsDefaults.OPEN_PLAYER_ON_LAUNCH,
    /** 播放页默认进入歌词页（默认关） */
    val defaultLyricsPane: Boolean = SettingsDefaults.DEFAULT_LYRICS_PANE,
    /** 是否记录「前台应用切换」历史（v1.1.29，默认关；记录只写本机文件） */
    val foregroundLogEnabled: Boolean = SettingsDefaults.FOREGROUND_LOG_ENABLED,
    /** 调试分区是否已解锁（v1.1.31，默认隐藏；关于连点 5 次打开） */
    val debugUnlocked: Boolean = SettingsDefaults.DEBUG_UNLOCKED,
    val playerExpanded: Boolean = false,
    val queueSize: Int = 0,
    val sleepRemainingMs: Long = 0L,
    val queue: List<QueueEntry> = emptyList(),
    /**
     * 本次会话里「刚听过」的曲目（最近在前，上限 20，去重）。队列抽屉据此给回到前一首的入口。
     * 会话级，不落盘：重启后从当前队列断点续播，历史自然从新会话开始。
     */
    val recentPlayed: List<Song> = emptyList(),
    /**
     * 当前队列从哪来（歌单名 / 榜单名 / 我的列表名 / 搜索结果 …）。
     *
     * 只用于队列弹层的「来自」一行：串场是整组入队，来源跟着这一组走，
     * 换歌不换来源；清空队列或随机播整个曲库时置空。
     */
    val queueOrigin: String = "",
    val audioInfo: AudioInspector.Info? = null,
    val audioInfoLoading: Boolean = false,
    /**
     * 打开应用时是否从上次的进度接着播（v1.1.16）。
     *
     * 「播放域偏好」：改动只落 Prefs，真正的判定发生在
     * 冷启动恢复队列那一刻（见 `PlaybackEngine.restoreQueueIfNeeded`）。
     */
    val autoResume: Boolean = SettingsDefaults.AUTO_RESUME,
    /** 开机后台起播（v1.1.24，默认关） */
    val autoPlayOnBoot: Boolean = SettingsDefaults.AUTO_PLAY_ON_BOOT,
    /** 队列播完暂停（默认关；开启后列表循环 / 随机走过一轮队列也会停在队尾） */
    val queueEndPause: Boolean = SettingsDefaults.QUEUE_END_PAUSE,
    /** 静音时自动暂停（默认关；媒体音量为 0 时自动暂停播放） */
    val muteAutoPause: Boolean = SettingsDefaults.MUTE_AUTO_PAUSE,
    /** 起播新队列时采用的默认播放方式（设置页可改，不随播放页手动切换而变） */
    val defaultPlayMode: PlayMode = SettingsDefaults.DEFAULT_PLAY_MODE,
    /** 播放时自动跳过不喜欢的歌曲（默认开；关闭后仍保留标记） */
    val skipDisliked: Boolean = SettingsDefaults.SKIP_DISLIKED,
)


/** 播放队列条目（队列抽屉用） */
@Immutable
data class QueueEntry(
    val index: Int,
    val mediaId: String,
    val title: String,
    val artist: String,
    val isCurrent: Boolean,
)

// ---------------------------------------------------------------- 更新

/**
 * 应用内更新的界面状态。
 *
 * 与 [PlayerUiState] 独立，因为更新流程的重组频率极低（只在用户操作时变），
 * 没必要混进播放状态里。
 */
@Immutable
data class UpdateUiState(
    /** 当前安装版本 */
    val currentVersion: String = "",
    /** 正在查询远端 */
    val checking: Boolean = false,
    /** 正在下载 APK */
    val downloading: Boolean = false,
    /** 下载进度 0..100；总长未知时为 -1 */
    val progress: Int = 0,
    /** 已下载 / 总字节，用于文案 */
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    /** 发现的新版本；为空表示暂无 */
    val info: UpdateInfo? = null,
    /** 是否弹出更新对话框（手动检查到新版本、或下载完成时置为 true） */
    val dialogVisible: Boolean = false,
    /** 一次性提示（成功 / 失败），展示后由界面调用 `consumeUpdateMessage()` 清掉 */
    val message: String? = null,
    /** 下载完成、待安装的本地文件路径 */
    val readyApkPath: String? = null,
    /** 待安装 APK 的版本号（v1.2.8 起随路径一起持久化，重启后更新页仍能显示「装的是哪个版本」） */
    val readyApkVersion: String = "",
    /** 需要用户先授权「安装未知应用」 */
    val needInstallPermission: Boolean = false,
    /** 本次下载使用的线路（自动 / 直连 / 指定镜像），用于在弹窗里说明当前走哪条线 */
    val route: DownloadRoute = DownloadRoute.AUTO,
    /**
     * 「测试延迟」的结果：每条线路到 GitHub 的响应耗时（毫秒）。
     * `null` = 该线路测不通（超时 / 被阻断）；键缺失 = 尚未测过。
     */
    val routeLatencies: Map<DownloadRoute, Long?> = emptyMap(),
    /** 正在逐条测试线路延迟 */
    val pingingRoutes: Boolean = false,
)
