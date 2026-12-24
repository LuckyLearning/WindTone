package com.luckylearning.windtone.ui

import com.luckylearning.windtone.data.runCatchingCancellable
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.LocalUiFormFactor
import com.luckylearning.windtone.ui.theme.glassContainerColor
import com.luckylearning.windtone.ui.theme.isDarkScheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import com.luckylearning.windtone.MusicApp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.db.MusicDb
import com.luckylearning.windtone.data.db.DislikedSongEntity
import com.luckylearning.windtone.data.DislikeIdentity
import com.luckylearning.windtone.data.DownloadedSongs
import com.luckylearning.windtone.data.DownloadsBus
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.SearchHistoryStore
import com.luckylearning.windtone.data.online.BuiltInSearch
import com.luckylearning.windtone.data.online.OnlineCatalog
import com.luckylearning.windtone.data.online.OnlineKeys
import com.luckylearning.windtone.data.online.OnlineUrlMemo
import com.luckylearning.windtone.data.online.OnlineBoards
import com.luckylearning.windtone.data.online.OnlineLibrary
import com.luckylearning.windtone.data.online.OnlineLists
import com.luckylearning.windtone.data.online.OnlineTrackStore
import com.luckylearning.windtone.data.online.OnlineRecent
import com.luckylearning.windtone.data.online.OnlineArtists
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.data.online.RecentSheets
import com.luckylearning.windtone.data.online.SubscriptionStore
import com.luckylearning.windtone.data.online.SubscriptionStore.toSheet
import com.luckylearning.windtone.data.db.SubscriptionEntity
import com.luckylearning.windtone.data.DownloadedIndex
import com.luckylearning.windtone.playback.PlaylistDownloadManager
import com.luckylearning.windtone.playback.OnlineSongSaver
import com.luckylearning.windtone.data.online.source.OnlineSourceRegistry
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.online.script.LxScript
import com.luckylearning.windtone.data.online.script.LxScriptStore
import com.luckylearning.windtone.data.online.script.LxSourceManager
import com.luckylearning.windtone.state.PlaylistInfo
import com.luckylearning.windtone.state.VirtualPlaylist
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * 洛雪源页面：搜索 + 歌单 + 排行榜 + 我的列表 + 脚本管理 + 点播。
 *
 * 与云盘页互斥显示（同为「在线内容」的一级页），但**不共用**它的数据层：
 * 云盘走 AliyunDrive，这里走 BuiltInSearch / OnlineBoards（发现歌曲）+ 脚本（换直链），
 * 两条直链最后都汇到同一个 `lx-pending` / `aliyun-pending` 滑窗补链。
 *
 * ## 两个入口的分工（对齐洛雪首页）
 * - **搜索**：知道歌名时用；
 * - **排行榜**：不知道听什么时用。洛雪首页的主力其实是榜单，只给搜索框会显得「空」。
 * 两者都走内置接口（脚本没有 search/list 能力，见 `supportActions`），
 * 所以「有结果」不等于「能播」—— 点播前必须确认已经加载音源脚本。
 *
 * ## 交互约定
 * - **点一首 = 整组入队**：同一组结果一起进队列，从点中的那首开始。
 * - **长按 = 收藏**：收藏时把该曲入库（`songs` 表），之后与本地歌一样出现在「我的收藏」。
 * - **每组可分页**：四家结果混排时，单组的「加载更多」只追加该源。
 */
/** 「不喜欢的歌曲」管理列表每页条数（数据库分页，不一次性加载全部记录）。 */
private const val DISLIKED_PAGE_SIZE = 50

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OnlinePage(
    place: LxFrame,
    canPop: Boolean,
    onBack: () -> Unit,
    onOpenDetail: (LxDetail) -> Unit,
    onSelectSection: (LxSection) -> Unit,
    modifier: Modifier = Modifier,
    /**
     * 跨分区「下钻」：压一帧 `section + detail`，返回原路退回。
     *
     * 与 [onSelectSection]（抽屉级跳转、去重截断）分开：歌单页顶部的快捷入口
     * 「我的收藏」属于下钻，不能顺手把中间的「我的列表」根页压在栈里。
     */
    onDeepLink: (LxSection, LxDetail) -> Unit = { _, _ -> },
    /** 「我的」里的智能列表（最近添加 / 最常播放 / 从未播放 / 很久没听），由主界面现拼 */
    localVirtuals: List<PlaylistInfo> = emptyList(),
    /**
     * 「我的」里的**真实歌单**（自建 + 从平台收进），来自 `library.playlists`。
     *
     * 刻意与 [localVirtuals] 分开：虚拟列表不能改名 / 删除 / 拖动，真实歌单可以，
     * 两者混在一个 `List<PlaylistInfo>` 里只会让点击分支再判一次 `virtual`。
     */
    localPlaylists: List<PlaylistInfo> = emptyList(),
    /** 打开真实歌单：主界面用 `PlaylistDetail` 全屏覆盖层承接 */
    onOpenPlaylist: (PlaylistInfo) -> Unit = {},
    /** 歌单是否已装载：决定「我的」页是否先画骨架 */
    playlistsLoaded: Boolean = true,
    /** 让主界面重算歌单（合并历史重复 / 从平台收进之后要立刻反映） */
    onReloadPlaylists: () -> Unit = {},
    /** 取某个智能列表的曲目（本地曲库按规则现算，不落后台） */
    songsOfVirtual: (Long) -> List<Song> = { emptyList() },
    /**
     * 外部要求打开某份智能列表（桌面小组件 / 深链）。
     *
     * 栈里只有一个 [LxDetail.VIRTUAL]，具体是哪一份由本页记；外部先把栈切到
     * `MINE + VIRTUAL`，再把这个 id 递进来，本页消费后回调清空请求。
     */
    requestedVirtual: Long? = null,
    onConsumeVirtual: () -> Unit = {},
    /** 外部请求打开某张在线歌单（系统分享导入 / 深链 / 首页热门歌单） */
    requestedSheet: OnlineSonglists.Sheet? = null,
    onConsumeRequestedSheet: () -> Unit = {},
    /** 外部请求打开某个在线榜单（首页飙升榜等在线榜单） */
    requestedBoard: OnlineBoards.Board? = null,
    onConsumeRequestedBoard: () -> Unit = {},
    /** 打开设置页（整单下载缺目录时跳转） */
    onOpenSettings: (() -> Unit)? = null,
    /** 打开「下载管理」全屏页（离线下载列表顶部入口 / 下载面板入口，v1.3.77） */
    onOpenDownloadManager: () -> Unit = {},
    /**
     * 起播一整组：`(曲目, 起始下标, 来源名)`。
     *
     * 来源名进播放队列的标题（「来自 · 歌单名」），用户从歌单 / 榜单 / 我的列表
     * 点进来后能在队列里看清这串歌是哪来的。搜索、收藏等没有具体名字时给空串。
     */
    onPlay: (List<Song>, Int, String) -> Unit,
    /** 在线详情长按「下一首播放」。曲目由本页先入库再交出去。 */
    onPlayNext: (Song) -> Unit = {},
    /** 批量插到当前曲之后 */
    onPlayNextAll: (List<Song>) -> Unit = {},
    /** 批量追加到播放队列尾部 */
    onEnqueueAll: (List<Song>) -> Unit = {},
    /** 切换音源后，如果正在播的在线曲正好属于该平台，则立刻按新音源重取直链 */
    onReloadOnlineSource: () -> Unit = {},
    /** 当前播放曲目的 stableKey，用于详情「定位当前」与行内当前播放标识 */
    currentKey: String? = null,
    /** 当前是否在播放：与 [currentKey] 一起决定行内三柱是跳动还是冻结 */
    isPlaying: Boolean = false,
    onOpenDrawer: () -> Unit,
    /** 播放页是否展开：展开时本页的返回键必须让位（播放页在最上层） */
    playerExpanded: Boolean = false,
    /** 抽屉 / 设置盖住本页时不拦返回，让上层先收自己 */
    backEnabled: Boolean = true,
    /** 已收藏的稳定键（与曲库共用一份）：行内心形据此显示实心 */
    favoriteKeys: Set<String> = emptySet(),
    /** 「我的 → 本地音乐」：融合后本地曲库是「我的」里的一张子页 */
    onOpenLocal: () -> Unit = {},
    /** 新建自建列表：统一新建入口，交给主界面弹 NewPlaylistDialog */
    onNewPlaylist: () -> Unit = {},
    /** 本次导航是压栈（前进，新页从右进）还是退栈（后退，从左进） */
    navForward: Boolean = true,
    /** 本地曲库：搜索时与在线结果混排 */
    localSongs: List<Song> = emptyList(),
    onPlayLocal: (List<Song>, Int) -> Unit = { _, _ -> },
    onFavoriteLocal: (Song) -> Unit = {},
    /**
     * 外部请求直接检索某个词（本地搜索无结果时的「去在线搜索」，v1.3.80）。
     * 非空时切到「全部」来源发起一次搜索，消费后回调 [onConsumeQuery] 清空。
     */
    requestedQuery: String? = null,
    onConsumeQuery: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { LxScriptStore(context) }
    val app = context.applicationContext as? MusicApp

    var keyword by remember { mutableStateOf("") }
    // 搜索历史与本地曲库共用 `search_history` 表：在线搜过的词切回本地也看得到，反之亦然。
    val historyDb = remember { MusicDb.get(context.applicationContext) }
    var searchHistory by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) {
        searchHistory = withContext(Dispatchers.IO) { SearchHistoryStore.recent(historyDb) }
    }
    var results by remember { mutableStateOf<List<BuiltInSearch.Result>>(emptyList()) }
    var searched by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var selectedSource by remember { mutableStateOf("all") }
    var scripts by remember { mutableStateOf(store.all()) }
    var report by remember { mutableStateOf(LxSourceManager.report) }
    var sourcesReady by remember { mutableStateOf(LxSourceManager.isReady) }
    /** 用户切换「平台 → 脚本」后 +1，让音源管理弹窗里的候选重算 */
    var choiceRevision by remember { mutableIntStateOf(0) }
    /** 每个源已请求到第几页（1 = 只搜过第一页） */
    val pages = remember { mutableStateMapOf<String, Int>() }
    val loadingMore = remember { mutableStateMapOf<String, Boolean>() }

    var searchGen by remember { mutableIntStateOf(0) }
    var openBoard by remember { mutableStateOf<OnlineBoards.Board?>(null) }
    var boardTracks by remember { mutableStateOf<List<OnlineTrack>>(emptyList()) }
    var boardLoading by remember { mutableStateOf(false) }
    var boardError by remember { mutableStateOf<String?>(null) }

    // 歌单详情（洛雪 `nav_songlist` → 点进一个歌单）
    var openSheet by remember { mutableStateOf<OnlineSonglists.Sheet?>(null) }
    var sheetTracks by remember { mutableStateOf<List<OnlineTrack>>(emptyList()) }
    var sheetLoading by remember { mutableStateOf(false) }
    var sheetError by remember { mutableStateOf<String?>(null) }
    var sheetSaving by remember { mutableStateOf(false) }
    /** 当前歌单是否已经收进我的列表（进详情时查一次，保存成功后置 true） */
    var sheetSaved by remember { mutableStateOf(false) }
    var sheetPage by remember { mutableIntStateOf(1) }
    var sheetHasMore by remember { mutableStateOf(false) }
    var sheetLoadingMore by remember { mutableStateOf(false) }
    var sheetMorePaused by remember { mutableStateOf(false) }
    var sheetTotal by remember { mutableIntStateOf(0) }
    var sheetPartial by remember { mutableStateOf(false) }
    var sheetRefreshing by remember { mutableStateOf(false) }
    var sheetSavingCollected by remember { mutableIntStateOf(0) }
    var sheetSubscribed by remember { mutableStateOf(false) }
    var sheetSavingSub by remember { mutableStateOf(false) }
    var sheetSubCollected by remember { mutableIntStateOf(0) }
    var sheetOfflineSnapshot by remember { mutableStateOf(false) }
    var subscriptions by remember { mutableStateOf<List<SubscriptionEntity>>(emptyList()) }
    var subscriptionsChecking by remember { mutableStateOf(false) }
    var subscriptionsProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var subPreview by remember { mutableStateOf<Pair<SubscriptionEntity, SubscriptionStore.Preview>?>(null) }
    var subPreviewLoading by remember { mutableStateOf(false) }
    var subAllPreviews by remember { mutableStateOf<List<Pair<SubscriptionEntity, SubscriptionStore.Preview>>?>(null) }
    var subApplying by remember { mutableStateOf(false) }
    var subUnsubscribeTarget by remember { mutableStateOf<SubscriptionEntity?>(null) }
    var downloadSheetOpen by remember { mutableStateOf(false) }
    /** 批量下载所选曲目时用独立的合成歌单，避免覆盖整单下载任务 */
    var downloadRequest by remember { mutableStateOf<Pair<OnlineSonglists.Sheet, List<OnlineTrack>>?>(null) }
    var offlineKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    val downloadTasks by PlaylistDownloadManager.tasks.collectAsState()
    var sheetSimilar by remember { mutableStateOf<List<OnlineSonglists.Sheet>>(emptyList()) }
    var sheetSimilarLoading by remember { mutableStateOf(false) }
    var replaceTarget by remember { mutableStateOf<OnlineTrack?>(null) }
    var replaceLoading by remember { mutableStateOf(false) }
    var replaceOnline by remember { mutableStateOf<List<OnlineTrack>>(emptyList()) }
    var replaceLocal by remember { mutableStateOf<List<Song>>(emptyList()) }
    var recentSheets by remember { mutableStateOf<List<OnlineSonglists.Sheet>>(emptyList()) }
    var addTargets by remember { mutableStateOf<List<Song>?>(null) }
    var unsaveConfirm by remember { mutableStateOf(false) }
    var boardPage by remember { mutableIntStateOf(1) }
    var boardHasMore by remember { mutableStateOf(false) }
    var boardLoadingMore by remember { mutableStateOf(false) }
    var boardMorePaused by remember { mutableStateOf(false) }
    var boardTotal by remember { mutableIntStateOf(0) }

    // 我的列表：**由主界面传入 `library.playlists`**（自建 + 从平台收进）。
    // 这里不再自己查 `OnlineLists.summaries`：那套只返回在线列表，纯本地自建列表
    // 在「我的」页根本不出现，而且它自带一套只读的栈内详情（见 v1.3.39 的接线改动）。
    // 行点击交给主界面的全屏 `PlaylistDetail`，管理能力（改名 / 删除 / 拖动 / 去重）随之回到手上。

    // 洛雪「最近播放」：只取在线曲，和本地「最近播放」按来源隔离
    var recentSongs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var recentLoading by remember { mutableStateOf(false) }

    // 「我的收藏」：红心写的是本地 song_state（与本地模式同一个收藏夹），
    // 洛雪模式下同样要能进得去 —— 否则用户在这里点了红心却找不到入口。
    var favoriteSongs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var favoritesLoading by remember { mutableStateOf(false) }
    /** 收藏页点「下载全部 / 下载所选」后正在恢复在线曲目信息，期间按钮禁用避免连点 */
    var favoritesDownloading by remember { mutableStateOf(false) }

    // 顶栏「更多」菜单与当前详情列表共享的工具状态（搜索 / 多选 / 排序 / 分组）
    val listToolState = remember { OnlineListToolState() }
    var moreMenuOpen by remember { mutableStateOf(false) }

    // 边播边存：下载目录里的音频，虚拟列表，不写曲库；目录在就显示（空也显示）
    val prefs = remember { Prefs(context) }
    var downloads by remember { mutableStateOf<List<Song>>(emptyList()) }
    var downloadsLoading by remember { mutableStateOf(false) }
    var downloadsConfigured by remember { mutableStateOf(prefs.onlineSaveDirectoryUri.isNotBlank()) }

    /**
     * 正在看的是哪一份智能列表（[LxDetail.VIRTUAL] 的具体所指）。
     *
     * 七种列表共用同一个 detail：它们是「按规则现算的歌曲集合」，各占一个枚举值
     * 只会让返回栈和动画多出七份分支。这里只记住 id，栈负责层级。
     */
    var openVirtual by remember { mutableStateOf<Long?>(null) }

    // 「不喜欢的歌曲」管理列表：只读 + 恢复（数据库分页，按标记时间倒序）
    var dislikedRows by remember { mutableStateOf<List<DislikedSongEntity>>(emptyList()) }
    var dislikedTotal by remember { mutableIntStateOf(0) }
    var dislikedLoading by remember { mutableStateOf(false) }
    var dislikedLoadingMore by remember { mutableStateOf(false) }
    var dislikedHasMore by remember { mutableStateOf(false) }
    suspend fun reloadDownloads() {
        val dir = prefs.onlineSaveDirectoryUri
        downloadsConfigured = dir.isNotBlank()
        if (dir.isBlank()) {
            downloads = emptyList()
            return
        }
        downloadsLoading = true
        try {
            // 扫描期间**保留旧列表**：load 自己会沿用失败前的结果，这里再兜一层，
            // 绝不因为一次读失败（SAF 忙 / 授权抖动）就把数量打成 0、详情页变空白。
            // 取消异常照常抛出，不能被 runCatching 吞掉，否则协程取消失效。
            val loaded = try {
                DownloadedSongs.load(context, dir)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                null
            }
            if (loaded != null) downloads = loaded
        } finally {
            downloadsLoading = false
        }
    }

    // 歌单页的数据与滚动位置必须放在这一层：AnimatedContent 打开歌单详情时会把
    // SonglistPane 移出组合，状态若留在它内部，返回时整页重建 —— 重新拉第一页、回到顶部。
    val onlineVm: OnlineViewModel = viewModel()
    val songlistState = onlineVm.songlistState
    val sheetSearchHistory = onlineVm.sheetSearchHistory
    LaunchedEffect(songlistState.source, songlistState.tagId, songlistState.sort) {
        onlineVm.persistSelection()
    }
    LaunchedEffect(songlistState.query, songlistState.searchActive) {
        onlineVm.syncQueryState()
    }
    val artistState = remember { ArtistUiState() }
    val artistListState = rememberSmoothLazyListState()
    val sheetGridState = rememberSmoothLazyGridState()
    LaunchedEffect(Unit) {
        recentSheets = withContext(Dispatchers.IO) { RecentSheets.list(context) }
    }

    // 榜单列表 / 榜单详情 / 歌单详情的滚动位置同理：AnimatedContent 切子页会把内容移出组合，
    // 状态留在里面就等于每次都从第一行开始。三个都提到这一层。
    val boardListState = rememberSmoothLazyListState()
    val boardDetailState = rememberSmoothLazyListState()
    val sheetDetailState = rememberSmoothLazyListState()
    // 搜索结果列表：提到页面层，切到榜单/歌单再回来时保留滚动位置
    val searchListState = rememberSmoothLazyListState()

    // 平台 / 歌单 / 分类 / 榜单清单全部从接口探测；缓存 15 分钟，不会每次进页面都打网络。
    var catalog by remember { mutableStateOf<OnlineCatalog.Snapshot?>(null) }
    LaunchedEffect(Unit) {
        catalog = OnlineCatalog.load()
    }

    // 已经取过的榜单 / 歌单。返回列表再点同一项时复用结果，不重拉、不跳回顶部；
    // 换一项才清空并从头加载。
    var boardKey by remember { mutableStateOf<String?>(null) }
    /** 榜单页当前选中的平台：只铺这一家的榜，由顶部下拉切换（2026-12-09 起） */
    var boardSource by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(onlineVm.discoverSource) { boardSource = onlineVm.discoverSource }
    var sheetKey by remember { mutableStateOf<String?>(null) }
    // 新开一个榜单/歌单才滚回顶部。记在页面外面：详情离开组合再回来时代数没变，不再滚。
    var boardScrollGen by remember { mutableIntStateOf(0) }
    var boardScrolledGen by remember { mutableIntStateOf(0) }
    var sheetScrollGen by remember { mutableIntStateOf(0) }
    var sheetScrolledGen by remember { mutableIntStateOf(0) }

    // 子页和上一个分区都由外面的栈决定。本页只在还能退的时候消费返回，
    // 并且让位给抽屉 / 设置 / 播放页（backEnabled）。根上不消费，Activity 回到桌面。
    //
    // 「我的收藏 / 最近播放 / 下载 / 智能列表」这些二级页以前是页面内三个布尔，
    // 各挂一个 BackHandler；现在统一走 [LxDetail.VIRTUAL]，一层栈就是一层界面，
    // 系统返回、左上角箭头、手势右滑退出的都是同一个 onBack —— 不会再出现
    // 「某个入口进去，返回落在别处」的分叉。
    BackHandler(enabled = backEnabled && !playerExpanded && canPop) { onBack() }

    // 栈把子页收起时，本地详情跟着收。切到别的分区时不擦掉底下那一帧的结果，
    // 返回还要看得到。
    LaunchedEffect(place.section, place.detail) {
        if (place.section != LxSection.SEARCH) {
            // 离开搜索后再回来的结果不能改当前栈顶（那已经是歌单 / 榜单了）
            searchGen++
        } else if (place.detail == LxDetail.NONE) {
            searchGen++
            searched = false
            results = emptyList()
            searching = false
        }
        // 歌单 / 榜单详情关掉时不擦掉 openSheet / openBoard。
        // 列表留在底层，详情只是盖上去再滑走；滑走的那一帧还要画刚才那个详情。
        // 离开这个分区再清，避免切回来时用过期的详情盖住列表。
        if (place.section != LxSection.SHEETS) openSheet = null
        if (place.section != LxSection.BOARDS) openBoard = null
        // 智能列表详情离开 MINE 时清掉，避免下次进「我的」被过期的列表盖住
        if (place.section != LxSection.MINE || place.detail != LxDetail.VIRTUAL) openVirtual = null
    }

    // 切到另一份详情 / 列表时重置工具状态：搜索词、多选、排序、分组不应串到新列表。
    // 用当前详情的键（歌单 / 榜单 / 歌手 / 虚拟列表）作为身份，同一份列表内滚进滚出保持不变。
    val toolIdentity = when {
        place.detail == LxDetail.SHEET -> openSheet?.key
        place.detail == LxDetail.BOARD -> openBoard?.let { "board:${it.source}:${it.id}" }
        place.detail == LxDetail.ARTIST -> artistState.open?.key
        place.detail == LxDetail.VIRTUAL -> "virtual:$openVirtual"
        else -> null
    }
    LaunchedEffect(toolIdentity) { listToolState.reset() }

    // 收藏状态一变（搜索/歌单/播放页点红心）就同步「我的收藏」这一行：
    // 只靠进分区时读一次的话，用户在播放页点完红心返回，数量还是旧的。
    LaunchedEffect(favoriteKeys) {
        if (place.section == LxSection.MINE) {
            favoriteSongs = withContext(Dispatchers.IO) { loadFavorites(historyDb) }
        }
    }

    // 进入「我的列表」时刷新下载目录；保存完成后由 DownloadsBus 再刷一次。
    LaunchedEffect(place.section) {
        if (place.section == LxSection.MINE) reloadDownloads()
    }
    LaunchedEffect(Unit) {
        // 合并连播时的高频保存事件（与 LibraryViewModel 同一档 1.2s）；collectLatest 让新事件
        // 顶掉还没开始的旧扫描，避免多个全量 SAF 扫描互相覆盖、数量来回跳。
        DownloadsBus.changes.drop(1).collectLatest {
            delay(1_200L)
            reloadDownloads()
        }
    }

    // 「我的列表」每次进来重读一遍：保存发生在歌单详情，回到这里要立刻看到新列表。
    // 读之前先做一次同名合并 —— v1.3.2 之前重复点「收进我的列表」留下的两条同名列表，
    // 靠这一次幂等清理收拢成一条，不用用户自己删；合并完让主界面重算歌单，
    // 否则本页拿到的是合并前的旧快照。
    LaunchedEffect(place.section) {
        if (place.section != LxSection.MINE) return@LaunchedEffect
        withContext(Dispatchers.IO) { OnlineLists.mergeDuplicates(context) }
        onReloadPlaylists()
        // 最近播放只在 MINE 出现；进来先算一次，用于显示数量和封面
        recentSongs = withContext(Dispatchers.IO) { OnlineRecent.songs(context) }
        // 收藏与最近播放同一次读取：两行都在列表顶部，分开读会出现「一变一没变」
        favoritesLoading = true
        favoriteSongs = withContext(Dispatchers.IO) { loadFavorites(historyDb) }
        favoritesLoading = false
        dislikedTotal = withContext(Dispatchers.IO) {
            runCatchingCancellable { app?.container?.dislikes?.count() }.getOrNull() ?: 0
        }
    }

    // 首次进入：等启动时的后台脚本加载跑完再刷新报告。
    // 不做这一步的竞态：冷启动后立刻进本页点播，注册表可能还是空的 → 取址失败，
    // 用户会看到「搜得到但播不了」，且不会主动重试。awaitReady 内部有 Mutex 串行化。
    LaunchedEffect(Unit) {
        report = LxSourceManager.awaitReady(context.applicationContext)
        sourcesReady = true
    }

    fun doSearch() {
        val q = keyword.trim()
        if (q.isBlank() || searching) return
        val gen = ++searchGen
        searching = true
        searched = true
        pages.clear()
        // 旧搜索的在飞翻页不会再自己收尾，这里统一放掉，避免新结果第一页就点不动「加载更多」
        loadingMore.clear()
        scope.launch {
            // 先记历史再搜：即使这次没有结果，用户也确实是搜过这个词。
            // 写库失败不影响搜索本身，所以 runCatching 兜住。
            runCatchingCancellable {
                withContext(Dispatchers.IO) { SearchHistoryStore.record(historyDb, q) }
            }.onSuccess { searchHistory = it }
            // 「本地」chip 只查曲库，不发在线请求；本地结果由 SearchBody 从 localSongs 算。
            if (selectedSource == "local") {
                results = emptyList()
                searching = false
                onOpenDetail(LxDetail.RESULTS)
                return@launch
            }
            val r = BuiltInSearch.search(
                q,
                sources = if (selectedSource == "all") {
                    catalog?.searchIds()?.takeIf { it.isNotEmpty() } ?: BuiltInSearch.SOURCES
                } else listOf(selectedSource),
            )
            if (gen != searchGen) return@launch
            // 双保险：数据层已按 stableKey 去重，这里再兜一次，
            // 避免任何来源把重复 key 带进 LazyColumn（真机重复 key 崩溃点）。
            results = r.map { it.copy(tracks = it.tracks.distinctBy { it.stableKey }) }
            r.forEach { pages[it.source] = 1 }
            searching = false
            onOpenDetail(LxDetail.RESULTS)
        }
    }

    // 搜索结果跟着平台切换走：已拿到的平台由界面直接过滤（不再请求）；
    // 切到这次没搜过的平台（比如先搜了 QQ 再点酷狗、或单平台切回「全部」）时
    // 自动按新平台补搜一次 —— 不用用户再点一遍「搜索」。
    LaunchedEffect(selectedSource, searching, searched, results, place.section, place.detail) {
        if (!searched || searching || keyword.isBlank()) return@LaunchedEffect
        if (place.section != LxSection.SEARCH || place.detail != LxDetail.RESULTS) return@LaunchedEffect
        val ids = catalog?.searchIds()?.takeIf { it.isNotEmpty() } ?: BuiltInSearch.SOURCES
        val loaded = results.map { it.source }.toSet()
        val ready = when (selectedSource) {
            "local" -> true
            "all" -> ids.all { it in loaded }
            else -> selectedSource in loaded
        }
        if (!ready) doSearch()
    }

    // 本地搜索转在线：带入关键词直接搜（不重复输入），落在搜索结果页
    LaunchedEffect(requestedQuery) {
        val q = requestedQuery?.trim().orEmpty()
        if (q.isNotEmpty()) {
            keyword = q
            selectedSource = "all"
            doSearch()
            onConsumeQuery()
        }
    }

    /** 单组翻页：只请求这一家，合并去重后写回该组 */
    fun loadMore(group: BuiltInSearch.Result) {
        if (loadingMore[group.source] == true) return
        val gen = searchGen
        val q = keyword.trim()
        val next = (pages[group.source] ?: 1) + 1
        loadingMore[group.source] = true
        scope.launch {
            try {
                val more = runCatchingCancellable {
                    BuiltInSearch.search(q, listOf(group.source), page = next)
                }.getOrNull()
                // 用户已经发起了新搜索：旧翻页结果不能拼到新结果后面
                if (gen != searchGen) return@launch
                val fresh = more?.firstOrNull()?.tracks.orEmpty()
                if (fresh.isNotEmpty()) {
                    val merged = (group.tracks + fresh).distinctBy { it.stableKey }
                    val added = merged.size - group.tracks.size
                    results = results.map { g ->
                        if (g.source != group.source) g
                        else g.copy(tracks = merged)
                    }
                    pages[group.source] = next
                    // 接口返回的全是已存在的歌：列表不变，必须明说，否则看起来「点了没反应」
                    if (added == 0) {
                        postNotice(AppStrings.s(R.string.online_more_no_more))
                    }
                } else {
                    // 请求失败与「确实没有更多」都要给反馈；原来静默 return 是用户投诉的直接原因
                    val failed = more == null || more.firstOrNull()?.error != null
                    postNotice(AppStrings.s(if (failed) R.string.online_more_failed else R.string.online_more_no_more))
                }
            } finally {
                // 新搜索已经接管这些组时，不要把它刚设上的 loading 清掉
                if (gen == searchGen) loadingMore[group.source] = false
            }
        }
    }

    /**
     * 整组入队：先把这一组的曲目批量入库（拿到 dbId，收藏/统计才有锚点），再起播。
     * 批量走 `upsertAll`，一次写盘 —— 30 首逐条 upsert 会做 30 次全量 JSON 序列化。
     *
     * 搜索与榜单都走这一条，保证「点一首 = 从这里连续播下去」只有一份实现。
     */
    fun playTracks(tracks: List<OnlineTrack>, index: Int, origin: String = "") {
        if (tracks.isEmpty()) return
        // 搜索/榜单走内置接口、不需要脚本，所以「有结果」不代表「能播」：
        // 没有音源时直链根本换不到。先等启动加载结束，避免「已加载 N 个音源」
        // 和「还没导入脚本」同时出现；确认仍然是空的，再打开左侧音源管理。
        scope.launch {
            if (OnlineSourceRegistry.isEmpty) {
                report = LxSourceManager.ensureLoaded(context.applicationContext)
                sourcesReady = true
            }
            val offlineReady = withContext(Dispatchers.IO) {
                tracks.any { DownloadedIndex.isDownloaded(context, it.stableKey) }
            }
            if (OnlineSourceRegistry.isEmpty && !offlineReady) {
                postNotice(AppStrings.s(R.string.online_need_source_toast))
                onSelectSection(LxSection.SOURCES)
                return@launch
            }
            val songs = withContext(Dispatchers.IO) {
                runCatchingCancellable { OnlineLibrary(context).upsertAll(tracks) }.getOrDefault(emptyList())
            }
            if (songs.isEmpty()) {
                postNotice(AppStrings.s(R.string.online_error_title))
                return@launch
            }
            onPlay(songs, index.coerceIn(0, songs.size - 1), origin)
        }
    }

    /** 切换某个平台使用的音源：写选择 → 刷新候选 / 音质标签 → 提示 → 当前曲同平台时重取直链 */
    fun chooseSourceFor(platform: String, ownerId: String?) {
        if (platform.isBlank()) return
        scope.launch {
            LxSourceManager.chooseSource(context, platform, ownerId)
            // 直链备忘录里存的是旧音源取到的 URL / 实际音质 / 出力脚本名；换了音源必须作废，
            // 否则已播过的歌会继续用旧音源地址，列表音质标签也仍按旧源缓存显示。
            OnlineUrlMemo.clear()
            choiceRevision++
            report = LxSourceManager.report
            val label = ownerId?.let { id ->
                OnlineSourceRegistry.sourcesFor(platform).firstOrNull { it.ownerId == id }?.providerLabel
            } ?: AppStrings.s(R.string.online_source_auto)
            postNotice(AppStrings.s(R.string.online_source_switched, label))
            if (OnlineKeys.parse(currentKey.orEmpty())?.sourceId == platform) {
                onReloadOnlineSource()
            }
        }
    }

    fun loadBoard(board: OnlineBoards.Board) {
        openBoard = board
        onOpenDetail(LxDetail.BOARD)
        val key = "${board.source}:${board.id}"
        // 刚看过同一榜单（返回列表后又点回来）：列表和滚动位置都还在，直接复用，
        // 不再重拉第一页、也不跳回顶部。
        if (boardKey == key && boardTracks.isNotEmpty()) return
        boardKey = key
        boardScrollGen++
        boardTracks = emptyList()
        boardError = null
        boardLoading = true
        boardPage = 1
        boardHasMore = false
        boardLoadingMore = false
        boardMorePaused = false
        boardTotal = 0
        scope.launch {
            try {
                val r = withTimeoutOrNull(DETAIL_TIMEOUT_MS) {
                    runCatchingCancellable { OnlineBoards.fetch(board) }.getOrNull()
                }
                // 用户已经点开别的榜单：这份结果作废，不能盖到新榜单的标题下
                if (boardKey != key) return@launch
                if (r == null) {
                    boardTracks = emptyList()
                    boardError = AppStrings.s(R.string.online_sheet_load_failed)
                } else {
                    boardTracks = r.tracks
                    boardHasMore = r.hasMore
                    boardTotal = r.total
                    boardError = when {
                        r.tracks.isNotEmpty() -> null
                        r.error == "榜单暂无数据" -> AppStrings.s(R.string.online_board_empty)
                        else -> AppStrings.s(R.string.online_sheet_load_failed)
                    }
                }
            } finally {
                if (boardKey == key) boardLoading = false
            }
        }
    }

    fun loadMoreBoard() {
        val board = openBoard ?: return
        if (boardLoading || boardLoadingMore || boardMorePaused || !boardHasMore) return
        val key = boardKey ?: return
        boardLoadingMore = true
        scope.launch {
            try {
                val next = boardPage + 1
                val r = withTimeoutOrNull(DETAIL_TIMEOUT_MS) {
                    runCatchingCancellable { OnlineBoards.fetch(board, page = next) }.getOrNull()
                }
                if (boardKey != key) return@launch
                if (r == null || r.error != null) {
                    boardMorePaused = true
                    postNotice(AppStrings.s(R.string.online_more_failed))
                } else if (r.tracks.isEmpty()) {
                    boardHasMore = false
                } else {
                    val before = boardTracks.size
                    val merged = (boardTracks + r.tracks).distinctBy { it.stableKey }
                    boardTracks = merged
                    boardPage = next
                    boardHasMore = r.hasMore && merged.size > before
                    boardTotal = maxOf(boardTotal, r.total, merged.size)
                }
            } finally {
                if (boardKey == key) boardLoadingMore = false
            }
        }
    }

    /** 榜单详情失败后的重试：清掉「已加载」标记再走一次 [loadBoard] */
    fun retryBoard() {
        val board = openBoard ?: return
        boardKey = null
        loadBoard(board)
    }

    fun applyDetail(base: OnlineSonglists.Sheet, detail: OnlineSonglists.Detail): OnlineSonglists.Sheet {
        val extra = detail.sheet ?: return base
        return base.copy(
            name = base.name.ifBlank { extra.name },
            cover = base.cover.ifBlank { extra.cover },
            author = base.author.ifBlank { extra.author },
            playCount = base.playCount.ifBlank { extra.playCount },
            total = maxOf(base.total, extra.total),
            desc = base.desc.ifBlank { extra.desc },
            updateTimeMs = maxOf(base.updateTimeMs, extra.updateTimeMs),
            tags = if (base.tags.isNotEmpty()) base.tags else extra.tags,
        )
    }

    fun fetchSheet(sheet: OnlineSonglists.Sheet, key: String, cached: Boolean) {
        scope.launch {
            // 收藏状态每次都重查：用户可能刚在「我的列表」里删掉了它
            val saved = withContext(Dispatchers.IO) { OnlineLists.isSaved(context, sheet) }
            val subscribed = withContext(Dispatchers.IO) { SubscriptionStore.isSubscribed(context, sheet.key) }
            // 用户已经点开别的歌单：收藏状态同样不能盖过去
            if (sheetKey != key) return@launch
            sheetSaved = saved
            sheetSubscribed = subscribed
            if (cached) return@launch
            try {
                val r = withTimeoutOrNull(DETAIL_TIMEOUT_MS) {
                    OnlineSonglists.detail(sheet.source, sheet.id)
                }
                if (sheetKey != key) return@launch
                if (r == null) {
                    val snap = if (subscribed) {
                        withContext(Dispatchers.IO) { SubscriptionStore.tracksAsOnline(context, sheet.key) }
                    } else emptyList()
                    if (sheetKey != key) return@launch
                    sheetTracks = snap
                    sheetHasMore = false
                    sheetPartial = false
                    sheetOfflineSnapshot = snap.isNotEmpty()
                    sheetError = if (snap.isEmpty()) onlineErrorMessage(OnlineSonglists.Errors.TIMEOUT) else null
                } else {
                    var tracks = r.tracks
                    var hasMore = r.hasMore
                    var partial = r.partial
                    var errCode = r.error
                    var snapshot = false
                    if (tracks.isEmpty() && errCode != null && subscribed) {
                        val snap = withContext(Dispatchers.IO) { SubscriptionStore.tracksAsOnline(context, sheet.key) }
                        if (sheetKey != key) return@launch
                        if (snap.isNotEmpty()) {
                            tracks = snap
                            hasMore = false
                            partial = false
                            errCode = null
                            snapshot = true
                        }
                    }
                    val merged = applyDetail(sheet, r)
                    // 已订阅歌单每次拉取都把完整曲目归档，后续离线快照也能直接取直链播放
                    if (subscribed && tracks.isNotEmpty()) {
                        withContext(Dispatchers.IO) {
                            runCatchingCancellable { OnlineTrackStore(context.applicationContext).putAll(tracks) }
                        }
                    }
                    // putAll 会挂起。这中间用户可能已经打开另一张歌单，
                    // 不能把上一张的曲目写进当前页。
                    if (sheetKey != key) return@launch
                    openSheet = merged
                    sheetTracks = tracks
                    sheetPage = r.page
                    sheetHasMore = hasMore
                    sheetPartial = partial
                    sheetOfflineSnapshot = snapshot
                    sheetTotal = maxOf(merged.total, tracks.size)
                    sheetError = when {
                        errCode != null -> onlineErrorMessage(errCode)
                        tracks.isEmpty() -> AppStrings.s(R.string.online_sheet_empty)
                        else -> null
                    }
                    // 链接/ID 导入时的占位 Sheet 没有名字/封面，取回详情后补写最近浏览
                    if (errCode == null && merged.name.isNotBlank()) {
                        val listed = withContext(Dispatchers.IO) {
                            RecentSheets.remember(context, merged)
                            RecentSheets.list(context)
                        }
                        if (openSheet?.key == merged.key) recentSheets = listed
                    }
                }
            } finally {
                if (sheetKey == key) sheetLoading = false
            }
        }
    }

    fun loadMoreSheet() {
        val sheet = openSheet ?: return
        if (sheetLoading || sheetLoadingMore || sheetMorePaused || !sheetHasMore) return
        val key = sheetKey ?: return
        sheetLoadingMore = true
        scope.launch {
            try {
                val next = sheetPage + 1
                val r = withTimeoutOrNull(DETAIL_TIMEOUT_MS) {
                    OnlineSonglists.detail(sheet.source, sheet.id, next)
                }
                if (sheetKey != key) return@launch
                if (r == null || r.error != null) {
                    sheetMorePaused = true
                    postNotice(
                        if (r == null) onlineErrorMessage(OnlineSonglists.Errors.TIMEOUT)
                        else onlineErrorMessage(r.error),
                    )
                } else if (r.tracks.isEmpty()) {
                    sheetHasMore = false
                } else {
                    val before = sheetTracks.size
                    val mergedTracks = (sheetTracks + r.tracks).distinctBy { it.stableKey }
                    if (sheetSubscribed) {
                        withContext(Dispatchers.IO) {
                            runCatchingCancellable { OnlineTrackStore(context.applicationContext).putAll(r.tracks) }
                        }
                    }
                    if (sheetKey != key) return@launch
                    sheetTracks = mergedTracks
                    sheetPage = next
                    sheetHasMore = r.hasMore && mergedTracks.size > before
                    sheetPartial = sheetPartial || r.partial
                    val mergedSheet = applyDetail(openSheet ?: sheet, r)
                    openSheet = mergedSheet
                    sheetTotal = maxOf(sheetTotal, mergedSheet.total, mergedTracks.size)
                }
            } finally {
                if (sheetKey == key) sheetLoadingMore = false
            }
        }
    }

    fun loadSheet(sheet: OnlineSonglists.Sheet) {
        openSheet = sheet
        onOpenDetail(LxDetail.SHEET)
        if (sheet.name.isNotBlank()) {
            scope.launch {
                val listed = withContext(Dispatchers.IO) {
                    RecentSheets.remember(context, sheet)
                    RecentSheets.list(context)
                }
                if (openSheet?.key == sheet.key) recentSheets = listed
            }
        }
        val key = "${sheet.source}:${sheet.id}"
        val cached = sheetKey == key && sheetTracks.isNotEmpty()
        if (!cached) {
            sheetKey = key
            sheetScrollGen++
            sheetTracks = emptyList()
            sheetError = null
            sheetLoading = true
            sheetPage = 1
            sheetHasMore = false
            sheetLoadingMore = false
            sheetMorePaused = false
            sheetPartial = false
            sheetOfflineSnapshot = false
            sheetRefreshing = false
            sheetTotal = sheet.total
        }
        fetchSheet(sheet, key, cached)
    }

    /** 详情页下拉刷新：保留旧曲目避免闪骨架，成功后替换为最新第一页并回到顶部。 */
    fun refreshSheet() {
        val sheet = openSheet ?: return
        if (sheetLoading || sheetRefreshing) return
        val key = "${sheet.source}:${sheet.id}"
        if (sheetKey != key) return
        sheetRefreshing = true
        sheetMorePaused = false
        scope.launch {
            try {
                withContext(Dispatchers.IO) { OnlineSonglists.invalidateDetail(sheet.source, sheet.id) }
                val r = withTimeoutOrNull(DETAIL_TIMEOUT_MS) {
                    OnlineSonglists.detail(sheet.source, sheet.id, 1)
                }
                if (sheetKey != key) return@launch
                when {
                    r == null -> postNotice(onlineErrorMessage(OnlineSonglists.Errors.TIMEOUT))
                    r.error != null -> {
                        val msg = onlineErrorMessage(r.error)
                        if (sheetTracks.isEmpty()) {
                            sheetError = msg
                            sheetPartial = false
                        } else {
                            postNotice(msg)
                        }
                    }
                    else -> {
                        val merged = applyDetail(openSheet ?: sheet, r)
                        openSheet = merged
                        sheetTracks = r.tracks
                        sheetPage = r.page
                        sheetHasMore = r.hasMore
                        sheetPartial = r.partial
                        sheetTotal = maxOf(merged.total, r.tracks.size)
                        sheetError = if (r.tracks.isEmpty()) AppStrings.s(R.string.online_sheet_empty) else null
                        sheetScrollGen++
                    }
                }
            } finally {
                if (sheetKey == key) sheetRefreshing = false
            }
        }
    }

    /**
     * 详情取数失败后的重试。以前空态只是一行字，用户除了退出去重进没有别的办法；
     * 现在详情页给「重试」，与歌单网格的重试同一口径。
     */
    fun retrySheet() {
        val sheet = openSheet ?: return
        val key = "${sheet.source}:${sheet.id}"
        sheetKey = key
        sheetScrollGen++
        sheetTracks = emptyList()
        sheetPartial = false
        sheetError = null
        sheetLoading = true
        sheetPage = 1
        sheetHasMore = false
        sheetMorePaused = false
        scope.launch(Dispatchers.IO) { OnlineSonglists.invalidateDetail(sheet.source, sheet.id) }
        fetchSheet(sheet, key, cached = false)
    }

    /** 智能列表的曲目：三种有独立数据源（收藏 / 最近 / 下载），其余由本地曲库现算 */
    fun virtualSongsOf(id: Long): List<Song> = when (id) {
        VirtualPlaylist.FAVORITES -> favoriteSongs
        VirtualPlaylist.RECENT -> recentSongs
        VirtualPlaylist.DOWNLOADS -> downloads
        else -> songsOfVirtual(id)
    }

    // ------------------------------------------------ 不喜欢的歌曲（管理列表：只读 + 恢复）

    /** 分页读取不喜欢记录（按标记时间倒序）；不加载整个曲库。 */
    fun loadDislikedPage(reset: Boolean) {
        val useCase = app?.container?.dislikes ?: return
        if (reset) {
            if (dislikedLoading) return
        } else if (dislikedLoading || dislikedLoadingMore || !dislikedHasMore) {
            return
        }
        val offset = if (reset) 0 else dislikedRows.size
        scope.launch {
            if (reset) dislikedLoading = true else dislikedLoadingMore = true
            val page = withContext(Dispatchers.IO) {
                runCatchingCancellable { useCase.dislikedPage(DISLIKED_PAGE_SIZE, offset) }
                    .getOrElse { emptyList() }
            }
            if (reset) {
                dislikedRows = page
                dislikedLoading = false
            } else {
                val existing = dislikedRows.mapTo(HashSet()) {
                    it.normalizedTitle + "\u0000" + it.normalizedArtist
                }
                dislikedRows = dislikedRows + page.filterNot {
                    (it.normalizedTitle + "\u0000" + it.normalizedArtist) in existing
                }
                dislikedLoadingMore = false
            }
            dislikedHasMore = page.size >= DISLIKED_PAGE_SIZE
            dislikedTotal = withContext(Dispatchers.IO) {
                runCatchingCancellable { useCase.count() }.getOrNull() ?: dislikedRows.size
            }
        }
    }

    /** 管理列表「取消不喜欢」：只能移除标记，状态与缓存同步失效。 */
    fun unmarkDisliked(row: DislikedSongEntity) {
        val useCase = app?.container?.dislikes ?: return
        scope.launch {
            useCase.unmark(row.identity())
            dislikedRows = dislikedRows.filterNot {
                it.normalizedTitle == row.normalizedTitle && it.normalizedArtist == row.normalizedArtist
            }
            dislikedTotal = dislikedTotal.coerceAtLeast(dislikedRows.size)
            postNotice(AppStrings.s(R.string.dislike_unmarked))
        }
    }

    /**
     * 管理列表「取消不喜欢并播放」：先取消标记再交给既有播放流程，
     * 避免自动跳过机制立刻把这首歌跳过。优先本机曲库同名同歌手，其次在线搜索。
     */
    fun restoreAndPlayDisliked(row: DislikedSongEntity) {
        val useCase = app?.container?.dislikes ?: return
        scope.launch {
            val identity = row.identity()
            useCase.unmark(identity)
            dislikedRows = dislikedRows.filterNot {
                it.normalizedTitle == row.normalizedTitle && it.normalizedArtist == row.normalizedArtist
            }
            dislikedTotal = dislikedTotal.coerceAtLeast(dislikedRows.size)
            val local = localSongs.firstOrNull { DislikeIdentity.of(it.title, it.artist) == identity }
            if (local != null) {
                onPlay(listOf(local), 0, row.displayTitle)
                return@launch
            }
            val preferred = prefs.onlineDiscoverSource.takeIf { it in OnlineSonglists.SOURCES }
            val order = listOfNotNull(preferred) + OnlineSonglists.SOURCES.filter { it != preferred }
            val keyword = listOf(row.displayTitle.ifBlank { row.normalizedTitle }, row.displayArtist.ifBlank { row.normalizedArtist })
                .filter { it.isNotBlank() }
                .joinToString(" ")
            val results = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    BuiltInSearch.search(keyword, sources = order, limit = 8)
                }.getOrDefault(emptyList())
            }
            val track = results.flatMap { it.tracks }
                .firstOrNull { DislikeIdentity.of(it.title, it.artist) == identity }
            if (track == null) {
                postNotice(AppStrings.s(R.string.dislike_play_not_found))
                return@launch
            }
            playTracks(listOf(track), 0, row.displayTitle)
        }
    }

    /** 打开某份智能列表前把数据备好：下载目录要现扫，收藏可能还没读过 */
    fun prepareVirtual(id: Long) {
        when (id) {
            VirtualPlaylist.FAVORITES -> if (!favoritesLoading) {
                scope.launch {
                    favoritesLoading = true
                    favoriteSongs = withContext(Dispatchers.IO) { loadFavorites(historyDb) }
                    favoritesLoading = false
                }
            }
            VirtualPlaylist.RECENT -> {
                recentLoading = true
                scope.launch {
                    recentSongs = withContext(Dispatchers.IO) { OnlineRecent.songs(context) }
                    recentLoading = false
                }
            }
            VirtualPlaylist.DOWNLOADS -> if (downloads.isEmpty() || !downloadsLoading) {
                scope.launch { reloadDownloads() }
            }
            VirtualPlaylist.DISLIKED -> loadDislikedPage(reset = true)
        }
    }

    /** 「我的」里点开一份智能列表：同分区只改 detail，返回回「我的列表」 */
    fun openVirtualHere(id: Long) {
        prepareVirtual(id)
        openVirtual = id
        onOpenDetail(LxDetail.VIRTUAL)
    }

    /**
     * 从别的分区（歌单页顶部的快捷入口）下钻到某份智能列表。
     *
     * 走 [onDeepLink] 而不是「先切到「我的」再翻子页」：那一次点击会压出两层界面，
     * 返回时先落在「我的列表」页 —— 用户看到的标题同样是「歌单」，
     * 会觉得「返回没回到刚才那一页」。
     */
    fun openVirtualDeep(id: Long) {
        prepareVirtual(id)
        openVirtual = id
        onDeepLink(LxSection.MINE, LxDetail.VIRTUAL)
    }

    // 外部请求打开某份智能列表：补上具体 id（栈只表达「智能列表详情」这一层）
    LaunchedEffect(requestedVirtual) {
        val id = requestedVirtual ?: return@LaunchedEffect
        prepareVirtual(id)
        openVirtual = id
        onConsumeVirtual()
    }

    // 外部分享导入 / 首页热门歌单：直接走正常详情加载（含缓存 / 元信息补全）
    LaunchedEffect(requestedSheet) {
        val req = requestedSheet ?: return@LaunchedEffect
        loadSheet(req)
        onConsumeRequestedSheet()
    }

    // 首页在线榜单卡片：复用原榜单详情加载与返回栈
    LaunchedEffect(requestedBoard) {
        val req = requestedBoard ?: return@LaunchedEffect
        loadBoard(req)
        onConsumeRequestedBoard()
    }

    suspend fun reloadSubscriptions() {
        subscriptions = withContext(Dispatchers.IO) {
            runCatchingCancellable { SubscriptionStore.list(context) }.getOrDefault(emptyList())
        }
    }

    LaunchedEffect(place.section) {
        if (place.section == LxSection.MINE || place.section == LxSection.SHEETS) {
            reloadSubscriptions()
        }
    }

    LaunchedEffect(sheetKey, downloadTasks, place.section) {
        offlineKeys = withContext(Dispatchers.IO) {
            runCatchingCancellable { DownloadedIndex.downloadedKeys(context) }.getOrDefault(emptySet())
        }
    }

    /**
     * 我的列表 → 点开订阅歌单：订阅卡片挂在「我的」分区下，而歌单详情只在歌单分区里渲染。
     * 只调 [loadSheet] 会把栈顶改成「我的 + 歌单详情」，界面仍停在列表上（看起来点不动）；
     * 所以先像「所在列表」跳转那样 [onDeepLink] 到歌单分区的详情帧（返回一次即回我的列表），再加载。
     */
    fun openSubscription(sub: SubscriptionEntity) {
        onDeepLink(LxSection.SHEETS, LxDetail.SHEET)
        loadSheet(sub.toSheet())
    }

    /**
     * 订阅卡片上的直接播放：先拉平台曲目（顺带把 raw 归档到 OnlineTrackStore），
     * 拉取失败再退回本地快照；随后走与歌单详情一致的整组入队播放。
     */
    fun playSubscription(sub: SubscriptionEntity) {
        val sheet = sub.toSheet()
        scope.launch {
            if (OnlineSourceRegistry.isEmpty) {
                report = LxSourceManager.ensureLoaded(context.applicationContext)
                sourcesReady = true
            }
            val tracks = withContext(Dispatchers.IO) {
                val detail = runCatchingCancellable {
                    withTimeoutOrNull(DETAIL_TIMEOUT_MS) {
                        OnlineSonglists.detail(sheet.source, sheet.id)
                    }
                }.getOrNull()
                val fetched = detail?.tracks.orEmpty()
                if (fetched.isNotEmpty()) {
                    runCatchingCancellable { OnlineTrackStore(context.applicationContext).putAll(fetched) }
                    fetched
                } else {
                    runCatchingCancellable { SubscriptionStore.tracksAsOnline(context.applicationContext, sub.key) }
                        .getOrDefault(emptyList())
                }
            }
            if (tracks.isEmpty()) {
                postNotice(AppStrings.s(R.string.sub_play_failed))
                return@launch
            }
            playTracks(tracks, 0, sub.name)
        }
    }

    fun checkSubscription(sub: SubscriptionEntity) {
        if (subPreviewLoading) return
        subPreviewLoading = true
        scope.launch {
            val preview = try {
                withContext(Dispatchers.IO) {
                    runCatchingCancellable { SubscriptionStore.preview(context, sub.toSheet()) }.getOrNull()
                }
            } finally {
                subPreviewLoading = false
            }
            reloadSubscriptions()
            if (preview == null) {
                postNotice(AppStrings.s(R.string.sub_update_failed))
                return@launch
            }
            subPreview = sub to preview
            if (preview.error != null) {
                postNotice(AppStrings.s(R.string.sub_error, onlineErrorMessage(preview.error)))
            }
        }
    }

    fun applySubscriptionPreview(pair: Pair<SubscriptionEntity, SubscriptionStore.Preview>) {
        if (subApplying) return
        subApplying = true
        scope.launch {
            val ok = try {
                withContext(Dispatchers.IO) {
                    runCatchingCancellable { SubscriptionStore.applyPreview(context, pair.second) }.getOrDefault(false)
                }
            } finally {
                subApplying = false
            }
            if (ok) {
                subPreview = null
                reloadSubscriptions()
                onReloadPlaylists()
                postNotice(AppStrings.s(R.string.sub_updated, pair.second.sheet.name))
            } else {
                postNotice(AppStrings.s(R.string.sub_update_failed))
            }
        }
    }

    fun checkAllSubscriptions() {
        if (subscriptionsChecking) return
        if (subscriptions.isEmpty()) {
            postNotice(AppStrings.s(R.string.sub_checked_none))
            return
        }
        subscriptionsChecking = true
        subscriptionsProgress = 0 to subscriptions.size
        scope.launch {
            val result = try {
                withContext(Dispatchers.IO) {
                    runCatchingCancellable {
                        SubscriptionStore.previewAll(context) { done, total ->
                            scope.launch { subscriptionsProgress = done to total }
                        }
                    }.getOrDefault(emptyList())
                }
            } finally {
                subscriptionsChecking = false
                subscriptionsProgress = null
            }
            subAllPreviews = result
            reloadSubscriptions()
        }
    }

    fun applyAllSubscriptionPreviews(list: List<Pair<SubscriptionEntity, SubscriptionStore.Preview>>) {
        val valid = list.filter { it.second.error == null && it.second.incoming.isNotEmpty() }
        if (valid.isEmpty()) {
            postNotice(AppStrings.s(R.string.sub_all_nothing))
            return
        }
        if (subApplying) return
        subApplying = true
        scope.launch {
            val okCount = try {
                withContext(Dispatchers.IO) {
                    valid.count { pair ->
                        runCatchingCancellable { SubscriptionStore.applyPreview(context, pair.second) }.getOrDefault(false)
                    }
                }
            } finally {
                subApplying = false
            }
            subAllPreviews = null
            reloadSubscriptions()
            onReloadPlaylists()
            postNotice(AppStrings.s(R.string.sub_all_applied, okCount))
        }
    }

    fun toggleSheetSubscription(sheet: OnlineSonglists.Sheet) {
        if (sheetSavingSub) return
        val key = "${sheet.source}:${sheet.id}"
        if (sheetSubscribed) {
            sheetSavingSub = true
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatchingCancellable { SubscriptionStore.unsubscribe(context, sheet.key) }
                        .getOrDefault(false)
                }
                sheetSavingSub = false
                if (sheetKey == key) sheetSubscribed = !ok
                reloadSubscriptions()
                postNotice(AppStrings.s(if (ok) R.string.sub_unsubscribed else R.string.sub_update_failed, sheet.name))
            }
            return
        }
        sheetSavingSub = true
        sheetSubCollected = 0
        scope.launch {
            try {
                val needCollectAll = sheetHasMore
                val initialTracks = sheetTracks
                val sourceId = sheet.source
                val sheetId = sheet.id
                val tracks = if (needCollectAll) {
                    val all = withContext(Dispatchers.IO) {
                        OnlineSonglists.collect(sourceId, sheetId) { collected, _ ->
                            scope.launch {
                                if (sheetKey == key) sheetSubCollected = collected
                            }
                        }
                    }
                    if (sheetKey == key && all.tracks.isNotEmpty()) {
                        val merged = applyDetail(openSheet ?: sheet, all)
                        openSheet = merged
                        sheetTracks = all.tracks
                        sheetHasMore = false
                        sheetPage = 1
                        sheetPartial = all.error != null || all.partial
                        sheetTotal = maxOf(sheetTotal, merged.total, all.tracks.size)
                    }
                    all.tracks
                } else {
                    initialTracks
                }
                val target = (openSheet ?: sheet).let { base ->
                    if (sheetKey == key) base else sheet
                }
                val tracksForSub = tracks.takeIf { it.isNotEmpty() }
                val ok = withContext(Dispatchers.IO) {
                    runCatchingCancellable { SubscriptionStore.subscribe(context, target, tracksForSub) }
                        .getOrDefault(false)
                }
                if (sheetKey == key) sheetSubscribed = ok
                reloadSubscriptions()
                postNotice(
                    AppStrings.s(
                        if (ok) R.string.sub_subscribed else R.string.sub_update_failed,
                        target.name,
                    ),
                )
            } finally {
                sheetSavingSub = false
                sheetSubCollected = 0
            }
        }
    }


    // 相似歌单：按当前歌单曲目的歌手关键词搜索，失败或无歌手时回落到平台默认推荐
    LaunchedEffect(sheetKey, sheetTracks.size, place.section) {
        if (place.section != LxSection.SHEETS || openSheet == null || sheetTracks.isEmpty()) {
            sheetSimilar = emptyList()
            sheetSimilarLoading = false
            return@LaunchedEffect
        }
        val base = openSheet ?: return@LaunchedEffect
        val keywords = similarArtistKeywords(sheetTracks)
        sheetSimilarLoading = true
        val page = withContext(Dispatchers.IO) {
            runCatchingCancellable {
                withTimeoutOrNull(10_000L) {
                    OnlineSonglists.similarByArtists(keywords, base.source)
                }
            }.getOrNull()
        }
        sheetSimilarLoading = false
        if (openSheet?.key != base.key) return@LaunchedEffect
        sheetSimilar = page?.items.orEmpty()
            .filter { it.key != base.key }
            .distinctBy { it.key }
            .take(10)
    }

    fun openReplaceDialog(track: OnlineTrack) {
        replaceTarget = track
        replaceLocal = replaceCandidatesFromLocal(track, localSongs)
        replaceOnline = emptyList()
        replaceLoading = true
        scope.launch {
            val keyword = listOf(track.title, track.artist)
                .filter { it.isNotBlank() }
                .joinToString(" ")
            val raw = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    withTimeoutOrNull(10_000L) {
                        BuiltInSearch.search(keyword, limit = 20)
                    }
                }.getOrNull().orEmpty()
                    .flatMap { it.tracks }
            }
            if (replaceTarget?.stableKey != track.stableKey) return@launch
            replaceOnline = replaceCandidatesFromOnline(track, raw)
            replaceLoading = false
        }
    }

    fun playReplacement(candidate: OnlineTrack) {
        val target = replaceTarget ?: return
        replaceTarget = null
        val idx = sheetTracks.indexOfFirst { it.stableKey == target.stableKey }
        if (idx >= 0) {
            val updated = sheetTracks.toMutableList().also { it[idx] = candidate }
            sheetTracks = updated
            playTracks(updated, idx, openSheet?.name.orEmpty())
        } else {
            playTracks(listOf(candidate), 0, openSheet?.name.orEmpty())
        }
    }

    /**
     * 虚拟列表（收藏 / 最近播放）下载：把列表里的在线曲目还原成 [OnlineTrack] 后复用整单下载面板。
     *
     * 列表里本地曲和在线曲混在一起；本地曲没有可下载的远端源，直接忽略。
     * 全部都是本地曲时给「没有可下载的在线歌曲」，在线曲存在但缺曲目信息时给另一条文案。
     * 整份与所选各用独立任务键，正在下整份时再下所选几首不会互相顶掉。
     */
    fun openListDownload(taskKey: String, title: String, allSongs: List<Song>, target: List<Song>) {
        if (favoritesDownloading || target.isEmpty()) return
        favoritesDownloading = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatchingCancellable { resolveDownloadTracks(context, target) }
                    .getOrElse { DownloadResolve(emptyList(), 0) }
            }
            favoritesDownloading = false
            val resolved = result.tracks
            if (resolved.isEmpty()) {
                postNotice(
                    AppStrings.s(
                        if (result.onlineCount == 0) R.string.pl_download_local_only
                        else R.string.pl_download_unavailable,
                    ),
                )
                return@launch
            }
            if (result.skipped > 0) {
                postNotice(AppStrings.s(R.string.pl_download_skipped, result.skipped))
            }
            val whole = target.size == allSongs.size && target.all { s ->
                allSongs.any { it.stableKey == s.stableKey }
            }
            val sheet = OnlineSonglists.Sheet(
                source = "local",
                id = if (whole) taskKey else "$taskKey#pick:" + target.joinToString(",") { it.stableKey }.hashCode(),
                name = title + if (whole) "" else " · " + AppStrings.s(R.string.dl_batch_title, resolved.size),
                total = resolved.size,
            )
            downloadRequest = sheet to resolved
            downloadSheetOpen = true
        }
    }

    /** 榜单 / 歌手这类没有稳定歌单对象的列表：用标题 + 来源合成虚拟歌单，走同一套下载面板。 */
    fun startStandaloneDownload(taskKey: String, title: String, chosen: List<OnlineTrack>) {
        if (chosen.isEmpty()) return
        val sheet = OnlineSonglists.Sheet(
            source = chosen.firstOrNull()?.sourceId ?: "mixed",
            id = taskKey,
            name = title,
            total = chosen.size,
        )
        downloadRequest = sheet to chosen
        downloadSheetOpen = true
    }

    fun startBatchDownload(sheet: OnlineSonglists.Sheet, chosen: List<OnlineTrack>) {
        if (chosen.isEmpty()) return
        val base = openSheet ?: sheet
        val label = AppStrings.s(R.string.dl_batch_title, chosen.size)
        val virtualSheet = base.copy(
            id = base.id + "#pick:" + chosen.joinToString(",") { it.songId }.hashCode(),
            name = base.name + " · " + label,
        )
        downloadRequest = virtualSheet to chosen
        downloadSheetOpen = true
    }

    /** 单曲下载：包装成只含 1 首的虚拟歌单，和整单下载共用同一套进度/重试/取消面板。 */
    fun startSingleDownload(track: OnlineTrack) {
        val virtualSheet = OnlineSonglists.Sheet(
            source = track.sourceId,
            id = "single:" + track.stableKey.hashCode(),
            name = track.title,
            total = 1,
        )
        downloadRequest = virtualSheet to listOf(track)
        downloadSheetOpen = true
    }

    fun removeOfflineTracks(chosen: List<OnlineTrack>) {
        val keys = chosen.map { it.stableKey }.toSet().intersect(offlineKeys)
        if (keys.isEmpty()) return
        scope.launch {
            val removed = withContext(Dispatchers.IO) {
                runCatchingCancellable { DownloadedIndex.removeDownloaded(context, keys) }.getOrDefault(0)
            }
            offlineKeys = withContext(Dispatchers.IO) {
                runCatchingCancellable { DownloadedIndex.downloadedKeys(context) }.getOrDefault(emptySet())
            }
            postNotice(AppStrings.s(R.string.online_detail_removed_offline, removed))
        }
    }

    /** 智能列表的标题：与 `docs` / 列表页同一份文案 */
    fun virtualTitleResOf(id: Long): Int = when (id) {
        VirtualPlaylist.FAVORITES -> R.string.vp_favorites
        VirtualPlaylist.RECENT -> R.string.vp_recent
        VirtualPlaylist.DOWNLOADS -> R.string.vp_downloads
        VirtualPlaylist.RECENTLY_ADDED -> R.string.vp_recently_added
        VirtualPlaylist.MOST_PLAYED -> R.string.vp_most_played
        VirtualPlaylist.DISLIKED -> R.string.vp_disliked
        else -> R.string.online_mine_empty
    }

    /** 智能列表详情页的空态文案 */
    fun emptyResOf(id: Long): Int = when (id) {
        VirtualPlaylist.FAVORITES -> R.string.favorites_empty
        VirtualPlaylist.DOWNLOADS -> R.string.downloads_empty
        else -> R.string.online_mine_empty
    }

    /**
     * 把当前歌单收进「我的列表」。
     *
     * 只建列表、不改收藏：用户在洛雪里收藏歌单，期望的是「这个歌单归我了」，
     * 不是「这 60 首都进了我喜欢的音乐」。
     *
     * 幂等交给 [OnlineLists.saveSheet]：已经收过的歌单再点只补新曲目，不再新建 ——
     * 之前每次点都插一条新列表，用户看不到生效反馈就会再点一次，结果列表里两条一模一样的。
     */
    fun saveSheetToList(sheet: OnlineSonglists.Sheet) {
        if (sheetTracks.isEmpty() || sheetSaving) return
        val key = "${sheet.source}:${sheet.id}"
        sheetSaving = true
        sheetSavingCollected = 0
        scope.launch {
            try {
                var partialSaved = false
                val tracks = if (sheetHasMore) {
                    val all = withContext(Dispatchers.IO) {
                        OnlineSonglists.collect(sheet.source, sheet.id) { collected, _ ->
                            scope.launch {
                                if (sheetKey == key) sheetSavingCollected = collected
                            }
                        }
                    }
                    if (sheetKey != key) return@launch
                    if (all.tracks.isEmpty()) {
                        postNotice(AppStrings.s(R.string.online_save_failed))
                        return@launch
                    }
                    sheetTracks = all.tracks
                    sheetHasMore = false
                    sheetPage = 1
                    sheetMorePaused = false
                    partialSaved = all.error != null
                    sheetPartial = partialSaved || all.partial
                    val merged = applyDetail(sheet, all)
                    openSheet = merged
                    sheetTotal = maxOf(sheetTotal, merged.total, all.tracks.size)
                    all.tracks
                } else {
                    sheetTracks
                }
                val result = withContext(Dispatchers.IO) {
                    OnlineLists.saveSheet(context, openSheet ?: sheet, tracks)
                }
                // 保存期间切到了别的歌单：这一份的收藏标记不能写到当前页上
                if (sheetKey != key) return@launch
                when (result) {
                    is OnlineLists.SaveResult.Failed ->
                        postNotice(AppStrings.s(R.string.online_save_failed))
                    is OnlineLists.SaveResult.Created -> {
                        sheetSaved = true
                        // 「我的」页现在读的是主界面的 `library.playlists`，
                        // 保存成功必须让它重算一次，否则切回去还看不到新列表。
                        onReloadPlaylists()
                        postNotice(
                            if (partialSaved) AppStrings.s(R.string.online_save_partial, tracks.size)
                            else AppStrings.s(R.string.online_saved_to_list, sheet.name),
                        )
                    }
                    is OnlineLists.SaveResult.Updated -> {
                        sheetSaved = true
                        onReloadPlaylists()
                        postNotice(
                            if (partialSaved) AppStrings.s(R.string.online_save_partial, tracks.size)
                            else AppStrings.s(R.string.online_list_updated, sheet.name),
                        )
                    }
                }
            } finally {
                sheetSaving = false
                sheetSavingCollected = 0
            }
        }
    }

    fun unsaveSheet(sheet: OnlineSonglists.Sheet) {
        if (sheetSaving) return
        val key = "${sheet.source}:${sheet.id}"
        sheetSaving = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) { OnlineLists.unsave(context, sheet) }
            sheetSaving = false
            if (sheetKey != key) return@launch
            if (ok) {
                sheetSaved = false
                onReloadPlaylists()
                postNotice(AppStrings.s(R.string.online_sheet_unsaved, sheet.name))
            } else {
                postNotice(AppStrings.s(R.string.online_save_failed))
            }
        }
    }

    fun rememberSongs(tracks: List<OnlineTrack>, then: (List<Song>) -> Unit) {
        if (tracks.isEmpty()) return
        scope.launch {
            val songs = withContext(Dispatchers.IO) {
                runCatchingCancellable { OnlineLibrary(context).upsertAll(tracks) }.getOrDefault(emptyList())
            }
            if (songs.isEmpty()) {
                postNotice(AppStrings.s(R.string.online_error_title))
                return@launch
            }
            then(songs)
        }
    }

    fun toggleFavorite(track: OnlineTrack) {
        scope.launch {
            val fav = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    val song = OnlineLibrary(context).upsert(track)
                    app?.container?.favorites?.toggleSong(song)
                }.getOrNull()
            }
            // 成功也给一句反馈：行内心形会变，但列表滚动时用户未必盯着那一行
            val text = when (fav) {
                null -> AppStrings.s(R.string.online_favorite_failed)
                true -> AppStrings.s(R.string.online_fav_added)
                false -> AppStrings.s(R.string.online_fav_removed)
            }
            postNotice(text)
        }
    }

    /** 我的列表里的曲目已经是入库的 [Song]，不需要再 upsert 一次 */
    fun toggleFavoriteSong(song: Song) {
        scope.launch {
            val fav = withContext(Dispatchers.IO) {
                runCatchingCancellable { app?.container?.favorites?.toggleSong(song) }.getOrNull()
            }
            // 收藏夹页内取消收藏：这一条要立刻消失，否则用户以为红心没生效
            if (openVirtual == VirtualPlaylist.FAVORITES && fav != null) {
                favoriteSongs = withContext(Dispatchers.IO) { loadFavorites(historyDb) }
            }
            val text = when (fav) {
                null -> AppStrings.s(R.string.online_favorite_failed)
                true -> AppStrings.s(R.string.online_fav_added)
                false -> AppStrings.s(R.string.online_fav_removed)
            }
            postNotice(text)
        }
    }

    // 顶栏用的深浅判定：与主题同源，不在别处单分开来
    val topBarDark = isDarkScheme()
    val sideNav = LocalUiFormFactor.current.hasSideNav
    val mineVirtualId = openVirtual
    // 智能列表的标题串：队列标题、详情页都要用（stringResource 不能进非组合 lambda，
    // 所以在组合期先算好）
    val mineVirtualTitle = mineVirtualId?.let { stringResource(virtualTitleResOf(it)) }.orEmpty()
    val title = when {
        place.section == LxSection.SHEETS && place.detail == LxDetail.SHEET && openSheet != null ->
            openSheet?.name.orEmpty()
        place.section == LxSection.BOARDS && place.detail == LxDetail.BOARD && openBoard != null ->
            openBoard?.name.orEmpty()
        // 智能列表详情：标题跟着列表走（我的收藏 / 最近播放 / 边播边存 …），
        // 否则顶栏还写着「歌单」，看起来就像没进到别的页面
        place.section == LxSection.MINE && place.detail == LxDetail.VIRTUAL && mineVirtualId != null ->
            stringResource(virtualTitleResOf(mineVirtualId))
        place.section == LxSection.ARTISTS && place.detail == LxDetail.ARTIST ->
            artistState.open?.name?.ifBlank { null } ?: stringResource(R.string.online_tab_artists)
        else -> stringResource(place.section.labelRes)
    }

    // 抽屉手势状态由 MainScreen 在根处统一提供：三页共享同一实例，
    // 右滑进度才能一路传到抽屉面板做逐帧跟手位移。单测单独渲染本页时走默认实例。
    val drawerOpener = LocalDrawerOpener.current
    // 手机各页标题都钉在顶栏，跟菜单 / 返回同一行（与歌单页同一套）。
    // 车机 / 平板有侧栏，标题本来就在顶栏里，下面不改那套布局。
    // 音源正常时把「已加载 N 个音源」收到标题行。还在加载、一个源都没有、或有脚本错误时
    // 仍用下面的横幅：那几态要整行文案或点进去管理，塞不进标题旁边。
    // 详情页标题是歌单 / 榜单 / 歌手名，往往很长，数量继续留在横幅，避免和左右按钮挤在一起。
    val foldStatusIntoTitle = !sideNav &&
        // 搜索页进入结果态后仍把状态收在标题旁，否则搜索一下状态就从标题行跳到搜索框上方
        (place.detail == LxDetail.NONE || place.section == LxSection.SEARCH) &&
        place.section != LxSection.SOURCES &&
        sourcesReady &&
        report.sources.isNotEmpty() &&
        report.errors.isEmpty()

    Column(
        modifier
            .fillMaxSize()
            // 与曲库、云盘同一套：内容区右滑拉出抽屉。左缘留给系统返回。
            // 车机左导航常驻，不接管这套手势（车机触摸板误触率高）。
            // 设置 / 播放页盖住本页时也不接管，否则覆盖层上的横向滑动会穿透到底层开抽屉。
            .drawerSwipe(
                enabled = !sideNav && backEnabled && !playerExpanded,
                opener = drawerOpener,
            ),
    ) {
        TopAppBar(
            // 顶栏用 topBarGlassBg（低不透明度）：94% 的 glassContainerColor 会把页面顶部的
            // 风之渐变光晕整块盖掉，顶栏成了一块白板、与下方带光晕的页面之间出现生硬边界。
            // 顶栏底下没有内容穿过，不需要浮层那档压得住的不透明度。
            colors = TopAppBarDefaults.topAppBarColors(containerColor = AppVisual.topBarGlassBg(topBarDark)),
            // 底边发丝线补回层次：底色变透之后，顶栏与内容之间靠这条线分界（规范 v2 的彩色描边）。
            // 必须用 drawWithContent 画在内容之上 —— TopAppBar 内部是 Surface，
            // 它自己的 containerColor 会把 drawBehind 画的东西整块盖掉。
            modifier = Modifier.drawWithContent {
                drawContent()
                val y = size.height - 0.5.dp.toPx()
                drawLine(
                    color = AppVisual.glassBorder(topBarDark),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx(),
                )
            },
            title = {
                PhonePinnedTitle(
                    title = title,
                    sourceCount = if (foldStatusIntoTitle) report.sources.size else null,
                )
            },
            navigationIcon = {
                // 侧边栏改由内容区右滑拉出，顶栏不再放汉堡按钮；这里只留返回。
                if (canPop) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                }
            },
            actions = {
                // 列表工具（搜索 / 多选 / 排序 / 分组 / 定位 / 下载全部）统一收进右上角 ⋮。
                // 只有歌单 / 榜单 / 歌手详情才持有 OnlineTrackDetail，才共享工具状态。
                val hasListTools = when (place.detail) {
                    LxDetail.SHEET, LxDetail.BOARD, LxDetail.ARTIST -> true
                    else -> false
                }
                if (hasListTools) {
                    val canArrange = when (place.section) {
                        LxSection.SHEETS -> sheetTracks.size > 1
                        LxSection.BOARDS -> boardTracks.size > 1
                        LxSection.ARTISTS -> artistState.open != null
                        else -> true
                    }
                    Box {
                        IconButton(onClick = { moreMenuOpen = true }) {
                            Icon(
                                Icons.Filled.MoreVert,
                                contentDescription = stringResource(R.string.online_more_tools),
                            )
                        }
                        AppMenu(expanded = moreMenuOpen, onDismissRequest = { moreMenuOpen = false }) {
                            OnlineListToolsMenuContent(
                                state = listToolState,
                                showArrange = canArrange,
                                onClose = { moreMenuOpen = false },
                            )
                        }
                    }
                }
            },
        )

        if (place.section != LxSection.SOURCES && !foldStatusIntoTitle) {
            SourceStatusBanner(
                ready = sourcesReady,
                report = report,
                onManage = { onSelectSection(LxSection.SOURCES) },
            )
        }

        AnimatedContent(
            targetState = place,
            modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds(),
            transitionSpec = {
                SettingsMotion.slide(forward = navForward)
            },
            // 歌单 / 排行榜的「列表 ↔ 详情」不换内容槽。换槽会把列表移出组合，
            // 返回时滚动节点是新装上的，纵向滑动会停住。详情改由槽内覆盖。
            contentKey = { frame ->
                when (frame.section) {
                    // 列表 ↔ 详情不换内容槽：「我的」也一样 —— 换个 slot 会把底下的
                    // 列表移出组合，返回时滚动位置与已加载的数据全丢。
                    LxSection.SHEETS, LxSection.BOARDS, LxSection.MINE, LxSection.ARTISTS -> frame.section
                    else -> frame
                }
            },
            label = "lx-place",
        ) { target ->
            when (target.section) {
                // 首页与本地音乐由主界面渲染（HOME / LOCAL 不进入在线页），这里不出现
                LxSection.HOME, LxSection.LOCAL -> Unit
                LxSection.ARTISTS -> ArtistSection(
                    showDetail = target.detail == LxDetail.ARTIST,
                    state = artistState,
                    listState = artistListState,
                    sources = catalog?.songlistIds()?.takeIf { it.isNotEmpty() }
                        ?: OnlineArtists.SOURCES,
                    sourceNames = catalog?.sources?.associate { it.id to it.name }
                        ?: BuiltInSearch.SOURCE_NAMES,
                    onOpen = { artist ->
                        artistState.open = artist
                        onOpenDetail(LxDetail.ARTIST)
                    },
                    favoriteKeys = favoriteKeys,
                    onPlay = { tracks, index, name -> playTracks(tracks, index, name) },
                    onFavorite = { toggleFavorite(it) },
                    onPlayNext = { track ->
                        rememberSongs(listOf(track)) { songs -> onPlayNext(songs.first()) }
                    },
                    onAddToPlaylist = { track ->
                        rememberSongs(listOf(track)) { addTargets = it }
                    },
                    onBatchFavorite = { chosen ->
                        rememberSongs(chosen) { songs ->
                            scope.launch {
                                val keys = favoriteKeys
                                songs.forEach { song ->
                                    if (song.stableKey !in keys) {
                                        app?.container?.favorites?.toggleSong(song)
                                    }
                                }
                                postNotice(AppStrings.s(R.string.online_fav_added))
                            }
                        }
                    },
                    onBatchAdd = { chosen ->
                        rememberSongs(chosen) { addTargets = it }
                    },
                    onBatchDownload = { chosen ->
                        val a = artistState.open
                        if (a != null) {
                            startStandaloneDownload(
                                "artist:${a.key}#pick:" + chosen.joinToString(",") { it.songId }.hashCode(),
                                "${a.name} · ${AppStrings.s(R.string.dl_batch_title, chosen.size)}",
                                chosen,
                            )
                        }
                    },
                    onBatchRemoveOffline = { chosen -> removeOfflineTracks(chosen) },
                    onDownloadAll = { name, chosen ->
                        startStandaloneDownload("artist:$name:" + chosen.hashCode(), name, chosen)
                    },
                    offlineKeys = offlineKeys,
                    currentKey = currentKey,
                    toolState = listToolState,
                    sourceOptions = remember(report, choiceRevision, artistState.open?.source) {
                        OnlineSourceRegistry.sourcesFor(artistState.open?.source.orEmpty())
                            .map { it.ownerId to it.providerLabel }
                    },
                    selectedSourceOwner = remember(report, choiceRevision, artistState.open?.source) {
                        OnlineSourceRegistry.preferredFor(artistState.open?.source.orEmpty())
                    },
                    onChooseSource = { ownerId ->
                        artistState.open?.source?.takeIf { it.isNotBlank() }?.let { chooseSourceFor(it, ownerId) }
                    },
                )
                LxSection.SOURCES -> {
                    val choices = remember(report, choiceRevision) { platformChoices() }
                    SourceManagerPage(
                        scripts = scripts,
                        report = report,
                        choices = choices,
                        onChooseSource = { platform, ownerId ->
                            chooseSourceFor(platform, ownerId)
                        },
                        onMove = { script, delta ->
                            scope.launch {
                                val list = scripts.toMutableList()
                                val from = list.indexOfFirst { it.id == script.id }
                                val to = from + delta
                                if (from >= 0 && to in list.indices) {
                                    list.removeAt(from)
                                    list.add(to, script)
                                    withContext(Dispatchers.IO) { store.save(list) }
                                    scripts = store.all()
                                    report = LxSourceManager.reload(context)
                                    // 顺序变了，候选列表与详情页「自动」的首选脚本也要跟着刷新
                                    choiceRevision++
                                }
                            }
                        },
                        onImport = { text, isUrl ->
                            val trimmed = text.trim()
                            val fallbackName = if (isUrl) {
                                trimmed.substringAfterLast('/').substringBefore('?').removeSuffix(".js").take(40)
                            } else {
                                AppStrings.s(R.string.online_import_default_name)
                            }
                            val outcome = withContext(Dispatchers.IO) {
                                val code = (if (isUrl) downloadScript(trimmed) else trimmed)?.trim()
                                val head = code?.trimStart().orEmpty()
                                when {
                                    code.isNullOrBlank() ->
                                        ImportOutcome.Failure(AppStrings.s(R.string.online_import_error_network))
                                    code.length < 200 ||
                                        head.startsWith("<!DOCTYPE", ignoreCase = true) ||
                                        head.startsWith("<html", ignoreCase = true) ->
                                        ImportOutcome.Failure(AppStrings.s(R.string.online_import_error_invalid))
                                    else -> {
                                        val (name, version) = LxScript.parseMeta(code)
                                        val script = LxScript(
                                            id = "custom:" + UUID.randomUUID().toString(),
                                            name = name.ifBlank {
                                                fallbackName.ifBlank { AppStrings.s(R.string.online_import_default_name) }
                                            },
                                            code = code,
                                            version = version,
                                            addedAt = System.currentTimeMillis(),
                                        )
                                        store.upsert(script)
                                        ImportOutcome.Success(script.name)
                                    }
                                }
                            }
                            if (outcome is ImportOutcome.Success) {
                                report = LxSourceManager.reload(context)
                                scripts = store.all()
                                choiceRevision++
                                postNotice(AppStrings.s(R.string.online_source_imported, outcome.name))
                            }
                            outcome
                        },
                        onToggle = { script ->
                            scope.launch {
                                store.setEnabled(script.id, !script.enabled)
                                scripts = store.all()
                                report = LxSourceManager.reload(context)
                                choiceRevision++
                            }
                        },
                        onDelete = { script ->
                            scope.launch {
                                store.remove(script.id)
                                scripts = store.all()
                                report = LxSourceManager.reload(context)
                                choiceRevision++
                            }
                        },
                        onReload = {
                            scope.launch {
                                report = LxSourceManager.reload(context)
                                choiceRevision++
                            }
                        },
                    )
                }
                LxSection.SHEETS -> {
                    val sheet = openSheet
                    LxStackedDetail(
                        showDetail = target.detail == LxDetail.SHEET && sheet != null,
                        list = {
                            Column(Modifier.fillMaxSize()) {
                                // 发现页头：常用入口 + 去排行榜。它们都指向「我的」里同一份数据，
                                // 不再按本地 / 在线各开一个入口。
                                // 手机把这排放进网格顶部，跟筛选一起随歌单滚动收起；
                                // 车机 / 平板侧栏布局不动，入口仍固定在网格上面。
                                if (sideNav) {
                                    DiscoverShortcuts(
                                        // 这四个都是「下钻到「我的」里的某一页」，不是切分区：
                                        // 压一帧 `MINE + VIRTUAL`，返回直接回到这个歌单页。
                                        onFavorites = { openVirtualDeep(VirtualPlaylist.FAVORITES) },
                                        onRecent = { openVirtualDeep(VirtualPlaylist.RECENT) },
                                        onDownloads = { openVirtualDeep(VirtualPlaylist.DOWNLOADS) },
                                        onLocal = onOpenLocal,
                                        onArtists = { onDeepLink(LxSection.ARTISTS, LxDetail.NONE) },
                                        onBoards = { onSelectSection(LxSection.BOARDS) },
                                    )
                                }
                                SonglistPane(
                                    state = songlistState,
                                    gridState = sheetGridState,
                                    sources = catalog?.songlistIds()?.takeIf { it.isNotEmpty() }
                                        ?: OnlineSonglists.SOURCES,
                                    sourceNames = catalog?.sources?.associate { it.id to it.name }
                                        ?: BuiltInSearch.SOURCE_NAMES,
                                    onOpen = { loadSheet(it) },
                                    recent = recentSheets,
                                    savedSheets = subscriptions
                                        .sortedWith(
                                            compareByDescending<SubscriptionEntity> { it.pinnedAt > 0L }
                                                .thenByDescending { it.pinnedAt }
                                                .thenByDescending { it.addedAt },
                                        )
                                        .map { it.toSheet() },
                                    onOpenSaved = { loadSheet(it) },
                                    onUnsaveSaved = { sheet ->
                                        scope.launch {
                                            val ok = withContext(Dispatchers.IO) {
                                                SubscriptionStore.unsubscribe(context, sheet.key)
                                            }
                                            reloadSubscriptions()
                                            postNotice(
                                                AppStrings.s(
                                                    if (ok) R.string.sub_unsubscribed else R.string.sub_update_failed,
                                                    sheet.name,
                                                ),
                                            )
                                        }
                                    },
                                    searchHistory = sheetSearchHistory,
                                    onSearchSubmitted = { q -> onlineVm.rememberQuery(q) },
                                    onClearSearchHistory = { onlineVm.clearSearchHistory() },
                                    onImportSheet = { source, id ->
                                        loadSheet(OnlineSonglists.Sheet(source = source, id = id, name = ""))
                                    },
                                    collapseChrome = !sideNav,
                                    chromeHeader = {
                                        DiscoverShortcuts(
                                            onFavorites = { openVirtualDeep(VirtualPlaylist.FAVORITES) },
                                            onRecent = { openVirtualDeep(VirtualPlaylist.RECENT) },
                                            onDownloads = { openVirtualDeep(VirtualPlaylist.DOWNLOADS) },
                                            onLocal = onOpenLocal,
                                            onArtists = { onDeepLink(LxSection.ARTISTS, LxDetail.NONE) },
                                            onBoards = { onSelectSection(LxSection.BOARDS) },
                                            compact = true,
                                        )
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        },
                        detail = {
                            if (sheet != null) SheetDetailPane(
                                sheet = sheet.copy(
                                    total = maxOf(sheet.total, sheetTotal),
                                    desc = sheet.desc,
                                ),
                                tracks = sheetTracks,
                                loading = sheetLoading,
                                error = sheetError,
                                saving = sheetSaving,
                                saved = sheetSaved,
                                partial = sheetPartial,
                                refreshing = sheetRefreshing,
                                onRefresh = { refreshSheet() },
                                savingCollected = sheetSavingCollected,
                                songTotal = maxOf(sheet.total, sheetTotal, sheetTracks.size),
                                loadingMore = sheetLoadingMore,
                                hasMore = sheetHasMore,
                                morePaused = sheetMorePaused,
                                favoriteKeys = favoriteKeys,
                                listState = sheetDetailState,
                                scrollGen = sheetScrollGen,
                                scrolledGen = sheetScrolledGen,
                                onScrolled = { sheetScrolledGen = it },
                                onPlay = { visible, index -> playTracks(visible, index, sheet.name) },
                                onFavorite = { toggleFavorite(it) },
                                onPlayNext = { track ->
                                    rememberSongs(listOf(track)) { songs -> onPlayNext(songs.first()) }
                                },
                                onAddToPlaylist = { track ->
                                    rememberSongs(listOf(track)) { addTargets = it }
                                },
                                onBatchFavorite = { chosen ->
                                    rememberSongs(chosen) { songs ->
                                        scope.launch {
                                            val keys = favoriteKeys
                                            songs.forEach { song ->
                                                if (song.stableKey !in keys) {
                                                    app?.container?.favorites?.toggleSong(song)
                                                }
                                            }
                                            postNotice(AppStrings.s(R.string.online_fav_added))
                                        }
                                    }
                                },
                                onBatchAdd = { chosen ->
                                    rememberSongs(chosen) { addTargets = it }
                                },
                                onNearEnd = { loadMoreSheet() },
                                onResumeAuto = { sheetMorePaused = false },
                                onRetry = { retrySheet() },
                                onSaveToList = { saveSheetToList(sheet) },
                                onUnsave = { unsaveConfirm = true },
                                subscribed = sheetSubscribed,
                                savingSub = sheetSavingSub,
                                subCollected = sheetSubCollected,
                                onToggleSubscribe = { toggleSheetSubscription(sheet) },
                                offlineSnapshot = sheetOfflineSnapshot,
                                onOpenDownload = {
                                    downloadRequest = null
                                    downloadSheetOpen = true
                                },
                                offlineCount = sheetTracks.count { it.stableKey in offlineKeys },
                                offlineKeys = offlineKeys,
                                currentKey = currentKey,
                                onBatchQueue = { chosen ->
                                    rememberSongs(chosen) { songs -> onEnqueueAll(songs) }
                                },
                                onBatchNext = { chosen ->
                                    rememberSongs(chosen) { songs -> onPlayNextAll(songs) }
                                },
                                onBatchDownload = { chosen -> startBatchDownload(sheet, chosen) },
                                onBatchRemoveOffline = { chosen -> removeOfflineTracks(chosen) },
                                onReplace = { track -> openReplaceDialog(track) },
                                sourceOptions = remember(report, choiceRevision, sheet.source) {
                                    OnlineSourceRegistry.sourcesFor(sheet.source)
                                        .map { it.ownerId to it.providerLabel }
                                },
                                selectedSourceOwner = remember(report, choiceRevision, sheet.source) {
                                    OnlineSourceRegistry.preferredFor(sheet.source)
                                },
                                onChooseSource = { ownerId -> chooseSourceFor(sheet.source, ownerId) },
                                toolState = listToolState,
                                similarSheets = sheetSimilar,
                                similarLoading = sheetSimilarLoading,
                                onOpenSimilar = { item -> loadSheet(item) },
                                lastCheckedAt = subscriptions.firstOrNull { it.key == sheet.key }?.lastCheckedAt ?: 0L,
                                lastSyncAt = subscriptions.firstOrNull { it.key == sheet.key }?.lastSyncAt ?: 0L,
                            )
                        },
                    )
                }
                LxSection.MINE -> {
                    val virtualId = openVirtual
                    // 智能列表的行：收藏 / 最近播放 / 下载在前（有独立数据源），
                    // 后面接本地曲库现算的四个（最近添加 / 最常播放 / 从未播放 / 很久没听）。
                    val virtualRows = buildList {
                        fun addRow(id: Long, cover: List<Song>, count: Int) {
                            add(MineVirtualRow(id = id, titleRes = virtualTitleResOf(id), cover = cover, count = count))
                        }
                        addRow(VirtualPlaylist.FAVORITES, favoriteSongs.take(4), favoriteSongs.size)
                        addRow(VirtualPlaylist.RECENT, recentSongs.take(4), recentSongs.size)
                        if (downloadsConfigured) {
                            addRow(VirtualPlaylist.DOWNLOADS, downloads.take(4), downloads.size)
                        }
                        addRow(VirtualPlaylist.DISLIKED, emptyList(), dislikedTotal)
                        localVirtuals.forEach { info -> addRow(info.id, info.coverSongs, info.songCount) }
                    }
                    LxStackedDetail(
                        showDetail = target.detail == LxDetail.VIRTUAL && virtualId != null,
                        list = {
                            MyListsPane(
                                playlists = localPlaylists,
                                loading = !playlistsLoaded && localPlaylists.isEmpty(),
                                virtuals = virtualRows,
                                onOpenVirtual = { openVirtualHere(it) },
                                onOpenPlaylist = { onOpenPlaylist(it) },
                                onOpenLocal = onOpenLocal,
                                onNewList = onNewPlaylist,
                                subscriptions = subscriptions,
                                subscriptionsChecking = subscriptionsChecking,
                                subscriptionsProgress = subscriptionsProgress,
                                onOpenSubscription = { openSubscription(it) },
                                onPlaySubscription = { playSubscription(it) },
                                onToggleSubscriptionPin = { sub, pin ->
                                    scope.launch {
                                        withContext(Dispatchers.IO) { SubscriptionStore.setPinned(context, sub.key, pin) }
                                        reloadSubscriptions()
                                    }
                                },
                                onCheckSubscription = { checkSubscription(it) },
                                onUnsubscribe = { subUnsubscribeTarget = it },
                                onCheckAllSubscriptions = { checkAllSubscriptions() },
                                onMovePlaylistsToFolder = { ids, folder ->
                                    scope.launch {
                                        val moved = withContext(Dispatchers.IO) {
                                            runCatchingCancellable {
                                                val norm = folder.trim().take(60)
                                                historyDb.playlistDao().setFolder(ids, norm)
                                                ids.size
                                            }.getOrDefault(0)
                                        }
                                        if (moved > 0) {
                                            onReloadPlaylists()
                                            postNotice(AppStrings.s(R.string.pl_move_group_done, moved))
                                        }
                                    }
                                },
                            )
                        },
                        detail = {
                            when {
                                virtualId == VirtualPlaylist.DISLIKED -> {
                                    DislikedSongsPane(
                                        rows = dislikedRows,
                                        loading = dislikedLoading,
                                        hasMore = dislikedHasMore,
                                        loadingMore = dislikedLoadingMore,
                                        onUnmark = { row -> unmarkDisliked(row) },
                                        onRestoreAndPlay = { row -> restoreAndPlayDisliked(row) },
                                        onLoadMore = { loadDislikedPage(reset = false) },
                                    )
                                }
                                virtualId != null -> {
                                    val songs = virtualSongsOf(virtualId)
                                    MyListDetailPane(
                                        songs = songs,
                                        loading = when (virtualId) {
                                            VirtualPlaylist.FAVORITES -> favoritesLoading
                                            VirtualPlaylist.RECENT -> recentLoading
                                            VirtualPlaylist.DOWNLOADS -> downloadsLoading
                                            else -> false
                                        },
                                        favoriteKeys = favoriteKeys,
                                        onPlay = { index -> onPlay(songs, index, mineVirtualTitle) },
                                        onFavorite = { song -> toggleFavoriteSong(song) },
                                        emptyTitleRes = emptyResOf(virtualId),
                                        // 下载目录的曲目不在曲库里，没有收藏外键
                                        showFavorite = virtualId != VirtualPlaylist.DOWNLOADS,
                                        onOpenDownloadManager = if (virtualId == VirtualPlaylist.DOWNLOADS) {
                                            onOpenDownloadManager
                                        } else {
                                            null
                                        },
                                        onDownload = when (virtualId) {
                                            VirtualPlaylist.FAVORITES -> { target ->
                                                openListDownload("favorites", AppStrings.s(R.string.vp_favorites), favoriteSongs, target)
                                            }
                                            VirtualPlaylist.RECENT -> { target ->
                                                openListDownload("recent", AppStrings.s(R.string.vp_recent), recentSongs, target)
                                            }
                                            else -> null
                                        },
                                        downloadBusy = favoritesDownloading,
                                        offlineKeys = offlineKeys,
                                        currentKey = currentKey,
                                        isPlaying = isPlaying,
                                    )
                                }
                            }
                        },
                    )
                }
                LxSection.BOARDS -> {
                    val board = openBoard
                    // 榜单清单：探测结果优先，全失败回退常量表。只渲染用户选中的那一家的榜。
                    val boardGroups = catalog?.let { snap ->
                        snap.boardIds().mapNotNull { id ->
                            snap.boards[id]?.takeIf { it.isNotEmpty() }
                                ?.let { OnlineBoards.Group(id, snap.nameOf(id), it) }
                        }
                    }?.takeIf { it.isNotEmpty() } ?: OnlineBoards.GROUPS
                    LxStackedDetail(
                        showDetail = target.detail == LxDetail.BOARD && board != null,
                        list = {
                            BoardsList(
                                listState = boardListState,
                                groups = boardGroups,
                                source = boardSource
                                    ?: onlineVm.discoverSource.takeIf { id -> boardGroups.any { it.source == id } }
                                    ?: boardGroups.firstOrNull()?.source.orEmpty(),
                                onSelectSource = { boardSource = it },
                                onOpen = { loadBoard(it) },
                            )
                        },
                        detail = {
                            BoardDetail(
                                title = board?.name.orEmpty(),
                                tracks = boardTracks,
                                loading = boardLoading,
                                error = boardError,
                                loadingMore = boardLoadingMore,
                                hasMore = boardHasMore,
                                morePaused = boardMorePaused,
                                songTotal = boardTotal,
                                favoriteKeys = favoriteKeys,
                                listState = boardDetailState,
                                scrollGen = boardScrollGen,
                                scrolledGen = boardScrolledGen,
                                onScrolled = { boardScrolledGen = it },
                                onPlay = { visible, index ->
                                    playTracks(visible, index, board?.name.orEmpty())
                                },
                                onFavorite = { toggleFavorite(it) },
                                onPlayNext = { track ->
                                    rememberSongs(listOf(track)) { songs -> onPlayNext(songs.first()) }
                                },
                                onAddToPlaylist = { track ->
                                    rememberSongs(listOf(track)) { addTargets = it }
                                },
                                onBatchFavorite = { chosen ->
                                    rememberSongs(chosen) { songs ->
                                        scope.launch {
                                            val keys = favoriteKeys
                                            songs.forEach { song ->
                                                if (song.stableKey !in keys) {
                                                    app?.container?.favorites?.toggleSong(song)
                                                }
                                            }
                                            postNotice(AppStrings.s(R.string.online_fav_added))
                                        }
                                    }
                                },
                                onBatchAdd = { chosen ->
                                    rememberSongs(chosen) { addTargets = it }
                                },
                                onNearEnd = { loadMoreBoard() },
                                onResumeAuto = { boardMorePaused = false },
                                onRetry = { retryBoard() },
                                offlineKeys = offlineKeys,
                                currentKey = currentKey,
                                onBatchDownload = { chosen ->
                                    val b = openBoard
                                    if (b != null) {
                                        startStandaloneDownload(
                                            "board:${b.source}:${b.id}#pick:" + chosen.joinToString(",") { it.songId }.hashCode(),
                                            "${b.name} · ${AppStrings.s(R.string.dl_batch_title, chosen.size)}",
                                            chosen,
                                        )
                                    }
                                },
                                onDownloadAll = {
                                    val b = openBoard
                                    if (b != null) startStandaloneDownload("board:${b.source}:${b.id}", b.name, boardTracks)
                                },
                                onBatchRemoveOffline = { chosen -> removeOfflineTracks(chosen) },
                                toolState = listToolState,
                                sourceOptions = remember(report, choiceRevision, board?.source) {
                                    OnlineSourceRegistry.sourcesFor(board?.source.orEmpty())
                                        .map { it.ownerId to it.providerLabel }
                                },
                                selectedSourceOwner = remember(report, choiceRevision, board?.source) {
                                    OnlineSourceRegistry.preferredFor(board?.source.orEmpty())
                                },
                                onChooseSource = { ownerId ->
                                    board?.source?.takeIf { it.isNotBlank() }?.let { chooseSourceFor(it, ownerId) }
                                },
                            )
                        },
                    )
                }
                LxSection.SEARCH -> SearchBody(
                    listState = searchListState,
                    keyword = keyword,
                    onKeyword = { keyword = it },
                    searching = searching,
                    onSearch = { doSearch() },
                    selectedSource = selectedSource,
                    onSelectSource = { selectedSource = it },
                    sourceIds = catalog?.searchIds() ?: BuiltInSearch.SOURCES,
                    sourceNames = catalog?.sources?.associate { it.id to it.name }
                        ?: BuiltInSearch.SOURCE_NAMES,
                    searched = searched && target.detail == LxDetail.RESULTS,
                    results = results,
                    loadingMore = loadingMore,
                    onLoadMore = { loadMore(it) },
                    history = searchHistory,
                    onPickHistory = { q ->
                        keyword = q
                        doSearch()
                    },
                    onDeleteHistory = { q ->
                        scope.launch {
                            val snapshot = searchHistory
                            searchHistory = withContext(Dispatchers.IO) {
                                SearchHistoryStore.delete(historyDb, q)
                            }
                            // 可撤销：删错了不用重新搜一遍
                            postNoticeAction(
                                AppStrings.s(R.string.online_history_removed, q),
                                AppStrings.s(R.string.undo),
                            ) {
                                scope.launch {
                                    searchHistory = withContext(Dispatchers.IO) {
                                        SearchHistoryStore.restore(historyDb, snapshot)
                                    }
                                }
                            }
                        }
                    },
                    onClearHistory = {
                        scope.launch {
                            val snapshot = searchHistory
                            withContext(Dispatchers.IO) { SearchHistoryStore.clear(historyDb) }
                            searchHistory = emptyList()
                            postNoticeAction(
                                AppStrings.s(R.string.online_history_cleared),
                                AppStrings.s(R.string.undo),
                            ) {
                                scope.launch {
                                    searchHistory = withContext(Dispatchers.IO) {
                                        SearchHistoryStore.restore(historyDb, snapshot)
                                    }
                                }
                            }
                        }
                    },
                    favoriteKeys = favoriteKeys,
                    localSongs = localSongs,
                    onPlayLocal = onPlayLocal,
                    onFavoriteLocal = onFavoriteLocal,
                    // 搜索结果的来源就是这次搜的词：队列里显示「搜索「xx」」
                    onPlay = { tracks, index -> playTracks(tracks, index, "搜索「${keyword}」") },
                    onFavorite = { toggleFavorite(it) },
                    onDownload = { startSingleDownload(it) },
                    sourceOptions = remember(report, choiceRevision, selectedSource) {
                        when (selectedSource) {
                            "all", "local" -> null
                            else -> OnlineSourceRegistry.sourcesFor(selectedSource)
                                .map { it.ownerId to it.providerLabel }
                        }
                    },
                    selectedSourceOwner = remember(report, choiceRevision, selectedSource) {
                        when (selectedSource) {
                            "all", "local" -> null
                            else -> OnlineSourceRegistry.preferredFor(selectedSource)
                        }
                    },
                    onChooseSource = if (selectedSource == "all" || selectedSource == "local") {
                        null
                    } else {
                        { ownerId -> chooseSourceFor(selectedSource, ownerId) }
                    },
                )
            }
        }
    }

    val sheetForUnsave = openSheet
    if (unsaveConfirm && sheetForUnsave != null) {
        AppDialog(
            onDismissRequest = { unsaveConfirm = false },
            title = { Text(stringResource(R.string.online_sheet_unsave_title)) },
            text = { Text(stringResource(R.string.online_sheet_unsave_body)) },
            confirmButton = {
                TextButton(onClick = {
                    unsaveConfirm = false
                    unsaveSheet(sheetForUnsave)
                }) { Text(stringResource(R.string.online_sheet_unsave)) }
            },
            dismissButton = {
                TextButton(onClick = { unsaveConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
    if (downloadSheetOpen) {
        val dr = downloadRequest
        val ds = dr?.first ?: openSheet
        if (ds != null) {
            PlaylistDownloadSheet(
                sheet = ds,
                tracks = dr?.second ?: sheetTracks,
                onDismiss = {
                    downloadSheetOpen = false
                    downloadRequest = null
                },
                onOpenSettings = onOpenSettings,
                onOpenDownloadManager = {
                    downloadSheetOpen = false
                    downloadRequest = null
                    onOpenDownloadManager()
                },
            )
        } else {
            downloadSheetOpen = false
            downloadRequest = null
        }
    }

    subPreview?.let { pair ->
        val preview = pair.second
        AppDialog(
            onDismissRequest = { if (!subApplying) subPreview = null },
            title = {
                Text(stringResource(R.string.sub_preview_title, preview.sheet.name.ifBlank { pair.first.name }))
            },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    if (preview.error != null) {
                        Text(stringResource(R.string.sub_error, onlineErrorMessage(preview.error)))
                    } else {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            stringResource(
                                R.string.sub_preview_body,
                                preview.added.size.takeIf { pair.first.syncedOnce } ?: preview.incoming.size,
                                preview.removed.size,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (preview.partial) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                stringResource(R.string.sub_partial),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        if (preview.added.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(R.string.sub_added_section) + " (${preview.added.size})",
                                style = MaterialTheme.typography.labelLarge,
                            )
                            preview.added.take(12).forEach { t ->
                                Text(
                                    "${t.title} · ${t.displayArtist}",
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (preview.added.size > 12) {
                                Text("…", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (preview.removed.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(R.string.sub_removed_section) + " (${preview.removed.size})",
                                style = MaterialTheme.typography.labelLarge,
                            )
                            preview.removed.take(12).forEach { t ->
                                Text(
                                    "${t.title} · ${t.artist.ifBlank { "未知歌手" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (preview.removed.size > 12) {
                                Text("…", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (preview.error == null) {
                    TextButton(
                        onClick = { applySubscriptionPreview(pair) },
                        enabled = !subApplying,
                    ) {
                        Text(
                            if (subApplying) stringResource(R.string.sub_applying)
                            else stringResource(R.string.sub_apply),
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        subPreview = null
                        checkSubscription(pair.first)
                    },
                    enabled = !subApplying && !subPreviewLoading,
                ) { Text(stringResource(R.string.online_retry)) }
            },
        )
    }

    subAllPreviews?.let { list ->
        val failed = list.count { it.second.error != null }
        AppDialog(
            onDismissRequest = { if (!subApplying) subAllPreviews = null },
            title = { Text(stringResource(R.string.sub_all_title)) },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.sub_all_summary, list.size, failed))
                    Spacer(Modifier.height(6.dp))
                    LazyColumn(
                        state = rememberSmoothLazyListState(),
                        modifier = Modifier.height(260.dp),
                    ) {
                        items(list.size) { index ->
                            val (sub, preview) = list[index]
                            Text(
                                sub.name.ifBlank { "在线歌单" } + " · " + when {
                                    preview.error != null -> stringResource(R.string.sub_update_failed)
                                    preview.incoming.isEmpty() -> stringResource(R.string.sub_no_updates)
                                    else -> stringResource(
                                        R.string.sub_updates_badge,
                                        if (sub.syncedOnce) preview.added.size else preview.incoming.size,
                                        preview.removed.size,
                                    )
                                },
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { applyAllSubscriptionPreviews(list) },
                    enabled = !subApplying && list.any { it.second.error == null && it.second.incoming.isNotEmpty() },
                ) {
                    Text(
                        if (subApplying) stringResource(R.string.sub_applying)
                        else stringResource(R.string.sub_apply_all),
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { subAllPreviews = null },
                    enabled = !subApplying,
                ) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    subUnsubscribeTarget?.let { sub ->
        AppDialog(
            onDismissRequest = { subUnsubscribeTarget = null },
            title = { Text(stringResource(R.string.sub_remove_title)) },
            text = { Text(stringResource(R.string.sub_unsubscribe_confirm, sub.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        subUnsubscribeTarget = null
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                SubscriptionStore.unsubscribe(context, sub.key)
                            }
                            reloadSubscriptions()
                            if (ok && openSheet?.key == sub.key) sheetSubscribed = false
                            postNotice(
                                AppStrings.s(
                                    if (ok) R.string.sub_unsubscribed else R.string.sub_update_failed,
                                    sub.name,
                                ),
                            )
                        }
                    },
                ) { Text(stringResource(R.string.sub_remove)) }
            },
            dismissButton = {
                TextButton(onClick = { subUnsubscribeTarget = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    replaceTarget?.let { target ->
        AppDialog(
            onDismissRequest = {
                replaceTarget = null
                replaceLoading = false
            },
            title = { Text(stringResource(R.string.online_detail_replace_title, target.title)) },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    Text(
                        listOf(target.title, target.displayArtist).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (replaceLoading) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.online_detail_replace_searching),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (replaceLocal.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.online_detail_replace_local),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        replaceLocal.take(6).forEach { song ->
                            TextButton(
                                onClick = {
                                    replaceTarget = null
                                    onPlayLocal(listOf(song), 0)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    listOf(
                                        song.title,
                                        song.artist.orEmpty(),
                                        song.album.orEmpty(),
                                    ).filter { it.isNotBlank() }.joinToString(" · "),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Start,
                                )
                            }
                        }
                    }
                    if (!replaceLoading && replaceOnline.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.online_detail_replace),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        replaceOnline.take(8).forEach { candidate ->
                            TextButton(
                                onClick = { playReplacement(candidate) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    listOf(
                                        candidate.title,
                                        candidate.displayArtist,
                                        BuiltInSearch.SOURCE_NAMES[candidate.sourceId].orEmpty(),
                                    ).filter { it.isNotBlank() }.joinToString(" · "),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Start,
                                )
                            }
                        }
                    }
                    if (!replaceLoading && replaceLocal.isEmpty() && replaceOnline.isEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.online_detail_replace_none),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    replaceTarget = null
                    replaceLoading = false
                }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    addTargets?.let { songs ->
        AddToPlaylistSheet(
            playlists = localPlaylists,
            song = songs.singleOrNull(),
            count = songs.size,
            onDismiss = { addTargets = null },
            onPick = { playlist ->
                val adding = songs
                addTargets = null
                scope.launch {
                    val added = withContext(Dispatchers.IO) {
                        OnlineLists.addToPlaylist(context, playlist.id, adding)
                    }
                    onReloadPlaylists()
                    postNotice(
                        AppStrings.s(R.string.online_sheet_added_n, added, playlist.name),
                    )
                }
            },
            onCreateNew = { name ->
                val adding = songs
                addTargets = null
                scope.launch {
                    withContext(Dispatchers.IO) {
                        OnlineLists.createUserPlaylist(context, name, adding)
                    }
                    onReloadPlaylists()
                    postNotice(AppStrings.s(R.string.pls_created, name))
                }
            },
        )
    }
}

/** 歌单 / 榜单详情的界面超时，和列表页的 12 秒同一档。 */
private const val DETAIL_TIMEOUT_MS = 12_000L
