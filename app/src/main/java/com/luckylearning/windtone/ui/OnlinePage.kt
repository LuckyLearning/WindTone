package com.luckylearning.windtone.ui

import com.luckylearning.windtone.data.runCatchingCancellable
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.luckylearning.windtone.data.DownloadedSongs
import com.luckylearning.windtone.data.DownloadsBus
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.SearchHistoryStore
import com.luckylearning.windtone.data.online.BuiltInSearch
import com.luckylearning.windtone.data.online.OnlineCatalog
import com.luckylearning.windtone.data.online.OnlineBoards
import com.luckylearning.windtone.data.online.OnlineLibrary
import com.luckylearning.windtone.data.online.OnlineLists
import com.luckylearning.windtone.data.online.OnlineRecent
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.data.online.SavedSheetStore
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
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OnlinePage(
    place: LxFrame,
    canPop: Boolean,
    onBack: () -> Unit,
    onOpenDetail: (LxDetail) -> Unit,
    onSelectSection: (LxSection) -> Unit,
    /**
     * 跨分区「下钻」：压一帧 `section + detail`，返回原路退回。
     *
     * 与 [onSelectSection]（抽屉级跳转、去重截断）分开：歌单页顶部的快捷入口
     * 「我的收藏」属于下钻，不能顺手把中间的「我的列表」根页压在栈里。
     */
    onDeepLink: (LxSection, LxDetail) -> Unit = { _, _ -> },
    /** 「我的」里的智能列表（最近添加 / 最常播放 / 从未播放 / 很久没听），由主界面现拼 */
    localVirtuals: List<PlaylistInfo> = emptyList(),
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
    /**
     * 起播一整组：`(曲目, 起始下标, 来源名)`。
     *
     * 来源名进播放队列的标题（「来自 · 歌单名」），用户从歌单 / 榜单 / 我的列表
     * 点进来后能在队列里看清这串歌是哪来的。搜索、收藏等没有具体名字时给空串。
     */
    onPlay: (List<Song>, Int, String) -> Unit,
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
    modifier: Modifier = Modifier,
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

    // 我的列表：只放从在线歌单收进来的列表。洛雪模式下「歌单」是平台歌单，
    // 自己攒下来的那一份在「我的列表」，与本地模式同名入口各看各的。
    var myLists by remember { mutableStateOf<List<OnlineLists.Summary>>(emptyList()) }
    var myListsLoading by remember { mutableStateOf(false) }
    var openMyList by remember { mutableStateOf<OnlineLists.Summary?>(null) }
    var myListSongs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var myListLoading by remember { mutableStateOf(false) }
    var confirmDeleteList by remember { mutableStateOf(false) }

    // 洛雪「最近播放」：只取在线曲，和本地「最近播放」按来源隔离
    var recentSongs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var recentLoading by remember { mutableStateOf(false) }

    // 「我的收藏」：红心写的是本地 song_state（与本地模式同一个收藏夹），
    // 洛雪模式下同样要能进得去 —— 否则用户在这里点了红心却找不到入口。
    var favoriteSongs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var favoritesLoading by remember { mutableStateOf(false) }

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
    val songlistState = remember { SonglistUiState() }
    val sheetGridState = rememberLazyGridState()

    // 榜单列表 / 榜单详情 / 歌单详情的滚动位置同理：AnimatedContent 切子页会把内容移出组合，
    // 状态留在里面就等于每次都从第一行开始。三个都提到这一层。
    val boardListState = rememberLazyListState()
    val boardDetailState = rememberLazyListState()
    val sheetDetailState = rememberLazyListState()
    // 搜索结果列表：提到页面层，切到榜单/歌单再回来时保留滚动位置
    val searchListState = rememberLazyListState()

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
        if (place.section == LxSection.MINE && place.detail != LxDetail.LIST) openMyList = null
        // 智能列表详情离开 MINE 时清掉，避免下次进「我的」被过期的列表盖住
        if (place.section != LxSection.MINE || place.detail != LxDetail.VIRTUAL) openVirtual = null
    }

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
    // 靠这一次幂等清理收拢成一条，不用用户自己删。
    LaunchedEffect(place.section) {
        if (place.section != LxSection.MINE) return@LaunchedEffect
        myListsLoading = true
        withContext(Dispatchers.IO) { OnlineLists.mergeDuplicates(context) }
        myLists = withContext(Dispatchers.IO) { OnlineLists.summaries(context) }
        // 最近播放只在 MINE 出现；进来先算一次，用于显示数量和封面
        recentSongs = withContext(Dispatchers.IO) { OnlineRecent.songs(context) }
        // 收藏与最近播放同一次读取：两行都在列表顶部，分开读会出现「一变一没变」
        favoritesLoading = true
        favoriteSongs = withContext(Dispatchers.IO) { loadFavorites(historyDb) }
        favoritesLoading = false
        myListsLoading = false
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

    /** 单组翻页：只请求这一家，合并去重后写回该组 */
    fun loadMore(group: BuiltInSearch.Result) {
        if (loadingMore[group.source] == true) return
        val gen = searchGen
        val q = keyword.trim()
        val next = (pages[group.source] ?: 1) + 1
        loadingMore[group.source] = true
        scope.launch {
            try {
                val more = runCatching {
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
            if (OnlineSourceRegistry.isEmpty) {
                postNotice(AppStrings.s(R.string.online_need_source_toast))
                onSelectSection(LxSection.SOURCES)
                return@launch
            }
            val songs = withContext(Dispatchers.IO) {
                runCatching { OnlineLibrary(context).upsertAll(tracks) }.getOrDefault(emptyList())
            }
            if (songs.isEmpty()) {
                postNotice(AppStrings.s(R.string.online_error_title))
                return@launch
            }
            onPlay(songs, index.coerceIn(0, songs.size - 1), origin)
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
        scope.launch {
            try {
                val r = runCatchingCancellable { OnlineBoards.fetch(board) }.getOrNull()
                // 用户已经点开别的榜单：这份结果作废，不能盖到新榜单的标题下
                if (boardKey != key) return@launch
                boardTracks = r?.tracks.orEmpty()
                boardError = r?.error ?: AppStrings.s(R.string.online_board_empty)
            } finally {
                if (boardKey == key) boardLoading = false
            }
        }
    }

    /** 榜单详情失败后的重试：清掉「已加载」标记再走一次 [loadBoard] */
    fun retryBoard() {
        val board = openBoard ?: return
        boardKey = null
        loadBoard(board)
    }

    fun fetchSheet(sheet: OnlineSonglists.Sheet, key: String, cached: Boolean) {
        scope.launch {
            // 收藏状态每次都重查：用户可能刚在「我的列表」里删掉了它
            val saved = withContext(Dispatchers.IO) { OnlineLists.isSaved(context, sheet) }
            // 用户已经点开别的歌单：收藏状态同样不能盖过去
            if (sheetKey != key) return@launch
            sheetSaved = saved
            if (cached) return@launch
            try {
                val r = OnlineSonglists.detail(sheet.source, sheet.id)
                if (sheetKey != key) return@launch
                sheetTracks = r.tracks
                sheetError = when {
                    r.error != null -> AppStrings.s(R.string.online_sheet_load_failed)
                    r.tracks.isEmpty() -> AppStrings.s(R.string.online_sheet_empty)
                    else -> null
                }
            } finally {
                if (sheetKey == key) sheetLoading = false
            }
        }
    }

    fun loadSheet(sheet: OnlineSonglists.Sheet) {
        openSheet = sheet
        onOpenDetail(LxDetail.SHEET)
        val key = "${sheet.source}:${sheet.id}"
        val cached = sheetKey == key && sheetTracks.isNotEmpty()
        if (!cached) {
            sheetKey = key
            sheetScrollGen++
            sheetTracks = emptyList()
            sheetError = null
            sheetLoading = true
        }
        fetchSheet(sheet, key, cached)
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
        sheetError = null
        sheetLoading = true
        fetchSheet(sheet, key, cached = false)
    }

    fun loadMyList(list: OnlineLists.Summary) {
        openVirtual = null
        openMyList = list
        onOpenDetail(LxDetail.LIST)
        myListSongs = emptyList()
        myListLoading = true
        scope.launch {
            myListSongs = withContext(Dispatchers.IO) { OnlineLists.songs(context, list.id) }
            myListLoading = false
        }
    }

    /** 打开「最近播放」：每次重查，刚播过的歌要立刻排在最前 */
    fun loadRecent() {
        openMyList = null
        openVirtual = VirtualPlaylist.RECENT
        onOpenDetail(LxDetail.VIRTUAL)
        recentLoading = true
        scope.launch {
            recentSongs = withContext(Dispatchers.IO) { OnlineRecent.songs(context) }
            recentLoading = false
        }
    }

    /** 智能列表的曲目：三种有独立数据源（收藏 / 最近 / 下载），其余由本地曲库现算 */
    fun virtualSongsOf(id: Long): List<Song> = when (id) {
        VirtualPlaylist.FAVORITES -> favoriteSongs
        VirtualPlaylist.RECENT -> recentSongs
        VirtualPlaylist.DOWNLOADS -> downloads
        else -> songsOfVirtual(id)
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
        }
    }

    /** 「我的」里点开一份智能列表：同分区只改 detail，返回回「我的列表」 */
    fun openVirtualHere(id: Long) {
        prepareVirtual(id)
        openMyList = null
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
        openMyList = null
        openVirtual = id
        onDeepLink(LxSection.MINE, LxDetail.VIRTUAL)
    }

    // 外部请求打开某份智能列表：补上具体 id（栈只表达「智能列表详情」这一层）
    LaunchedEffect(requestedVirtual) {
        val id = requestedVirtual ?: return@LaunchedEffect
        prepareVirtual(id)
        openMyList = null
        openVirtual = id
        onConsumeVirtual()
    }


    /** 智能列表的标题：与 `docs` / 列表页同一份文案 */
    fun virtualTitleResOf(id: Long): Int = when (id) {
        VirtualPlaylist.FAVORITES -> R.string.vp_favorites
        VirtualPlaylist.RECENT -> R.string.vp_recent
        VirtualPlaylist.DOWNLOADS -> R.string.vp_downloads
        VirtualPlaylist.RECENTLY_ADDED -> R.string.vp_recently_added
        VirtualPlaylist.MOST_PLAYED -> R.string.vp_most_played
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
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                OnlineLists.saveSheet(context, sheet, sheetTracks)
            }
            sheetSaving = false
            // 保存期间切到了别的歌单：这一份的收藏标记不能写到当前页上
            if (sheetKey != key) return@launch
            when (result) {
                is OnlineLists.SaveResult.Failed ->
                    postNotice(AppStrings.s(R.string.online_save_failed))
                is OnlineLists.SaveResult.Created -> {
                    sheetSaved = true
                    postNotice(AppStrings.s(R.string.online_saved_to_list, sheet.name))
                }
                is OnlineLists.SaveResult.Updated -> {
                    sheetSaved = true
                    postNotice(AppStrings.s(R.string.online_list_updated, sheet.name))
                }
            }
        }
    }

    fun toggleFavorite(track: OnlineTrack) {
        scope.launch {
            val fav = withContext(Dispatchers.IO) {
                runCatching {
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
                runCatching { app?.container?.favorites?.toggleSong(song) }.getOrNull()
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

    /**
     * 删除一份在线列表。
     *
     * 在线列表不在本地模式出现，这里若没有删除入口，用户就只剩「新建」一种操作 ——
     * 收错了的歌单永远清不掉。
     */
    fun deleteMyList(list: OnlineLists.Summary) {
        scope.launch {
            withContext(Dispatchers.IO) {
                MusicDb.get(context).playlistDao().deletePlaylist(list.id)
                SavedSheetStore(context).repoint(list.id, null)
            }
            openMyList = null
            onBack()
            myLists = withContext(Dispatchers.IO) { OnlineLists.summaries(context) }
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
        place.section == LxSection.MINE && place.detail == LxDetail.LIST && openMyList != null ->
            openMyList?.name.orEmpty()
        // 智能列表详情：标题跟着列表走（我的收藏 / 最近播放 / 边播边存 …），
        // 否则顶栏还写着「歌单」，看起来就像没进到别的页面
        place.section == LxSection.MINE && place.detail == LxDetail.VIRTUAL && mineVirtualId != null ->
            stringResource(virtualTitleResOf(mineVirtualId))
        else -> stringResource(place.section.labelRes)
    }

    // 抽屉手势状态由 MainScreen 在根处统一提供：三页共享同一实例，
    // 右滑进度才能一路传到抽屉面板做逐帧跟手位移。单测单独渲染本页时走默认实例。
    val drawerOpener = LocalDrawerOpener.current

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
        if (confirmDeleteList) {
            AlertDialog(
                onDismissRequest = { confirmDeleteList = false },
                title = { Text(stringResource(R.string.pl_delete_playlist)) },
                text = { Text(stringResource(R.string.online_list_delete_confirm)) },
                confirmButton = {
                    TextButton(onClick = {
                        confirmDeleteList = false
                        openMyList?.let { deleteMyList(it) }
                    }) { Text(stringResource(R.string.delete)) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDeleteList = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            )
        }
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
                AnimatedContent(
                    targetState = title,
                    transitionSpec = { SettingsMotion.titleFade() },
                    label = "lx-title",
                ) { text ->
                    Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            navigationIcon = {
                // 子页 / 上一个分区：返回。根上手机给汉堡，车机左导航已经常驻，不再放一个打不开的抽屉按钮。
                if (canPop) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                } else if (!sideNav) {
                    IconButton(onClick = onOpenDrawer) {
                        Icon(AppIcons.Menu, contentDescription = stringResource(R.string.online_open_menu))
                    }
                }
            },
            actions = {
                // 我的列表详情：删除这份列表（在线列表不在本地模式出现，这里是唯一入口）
                val mine = openMyList
                if (place.section == LxSection.MINE && place.detail == LxDetail.LIST && mine != null) {
                    IconButton(onClick = { confirmDeleteList = true }) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.pl_delete_playlist),
                        )
                    }
                }
                if (canPop && !sideNav) {
                    IconButton(onClick = onOpenDrawer) {
                        Icon(AppIcons.Menu, contentDescription = stringResource(R.string.online_open_menu))
                    }
                }
            },
        )

        if (place.section != LxSection.SOURCES) {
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
                    LxSection.SHEETS, LxSection.BOARDS, LxSection.MINE -> frame.section
                    else -> frame
                }
            },
            label = "lx-place",
        ) { target ->
            when (target.section) {
                // 本地音乐由主界面渲染（LxSection.LOCAL 走 listArea），这里不出现
                LxSection.LOCAL -> Unit
                LxSection.SOURCES -> {
                    val choices = remember(report, choiceRevision) { platformChoices() }
                    SourceManagerPage(
                        scripts = scripts,
                        report = report,
                        choices = choices,
                        onChooseSource = { platform, ownerId ->
                            scope.launch {
                                LxSourceManager.chooseSource(context, platform, ownerId)
                                choiceRevision++
                                report = LxSourceManager.report
                            }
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
                                }
                            }
                        },
                        onImport = { text, isUrl ->
                            scope.launch {
                                val imported = withContext(Dispatchers.IO) {
                                    val code = if (isUrl) downloadScript(text) else text
                                    if (code.isNullOrBlank() || code.length < 200) return@withContext null
                                    val (name, version) = LxScript.parseMeta(code)
                                    val script = LxScript(
                                        id = "custom:" + UUID.randomUUID().toString(),
                                        name = name.ifBlank { text.takeLast(40) },
                                        code = code,
                                        version = version,
                                        addedAt = System.currentTimeMillis(),
                                    )
                                    store.upsert(script)
                                    script
                                }
                                if (imported == null) {
                                    postNotice(AppStrings.s(R.string.online_import_failed))
                                } else {
                                    report = LxSourceManager.reload(context)
                                    scripts = store.all()
                                    choiceRevision++
                                    postNotice(AppStrings.s(R.string.online_source_loaded, report.sources.size))
                                }
                            }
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
                                DiscoverShortcuts(
                                    // 这四个都是「下钻到「我的」里的某一页」，不是切分区：
                                    // 压一帧 `MINE + VIRTUAL`，返回直接回到这个歌单页。
                                    onFavorites = { openVirtualDeep(VirtualPlaylist.FAVORITES) },
                                    onRecent = { openVirtualDeep(VirtualPlaylist.RECENT) },
                                    onDownloads = { openVirtualDeep(VirtualPlaylist.DOWNLOADS) },
                                    onLocal = onOpenLocal,
                                    onBoards = { onSelectSection(LxSection.BOARDS) },
                                )
                                SonglistPane(
                                    state = songlistState,
                                    gridState = sheetGridState,
                                    sources = catalog?.songlistIds()?.takeIf { it.isNotEmpty() }
                                        ?: OnlineSonglists.SOURCES,
                                    sourceNames = catalog?.sources?.associate { it.id to it.name }
                                        ?: BuiltInSearch.SOURCE_NAMES,
                                    onOpen = { loadSheet(it) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        },
                        detail = {
                            if (sheet != null) SheetDetailPane(
                                sheet = sheet,
                                tracks = sheetTracks,
                                loading = sheetLoading,
                                error = sheetError,
                                saving = sheetSaving,
                                saved = sheetSaved,
                                favoriteKeys = favoriteKeys,
                                listState = sheetDetailState,
                                scrollGen = sheetScrollGen,
                                scrolledGen = sheetScrolledGen,
                                onScrolled = { sheetScrolledGen = it },
                                onPlay = { playTracks(sheetTracks, it, sheet?.name.orEmpty()) },
                                onFavorite = { toggleFavorite(it) },
                                onRetry = { retrySheet() },
                                onSaveToList = { saveSheetToList(sheet) },
                            )
                        },
                    )
                }
                LxSection.MINE -> {
                    val list = openMyList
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
                        localVirtuals.forEach { info -> addRow(info.id, info.coverSongs, info.songCount) }
                    }
                    LxStackedDetail(
                        showDetail = (target.detail == LxDetail.LIST && list != null) ||
                            (target.detail == LxDetail.VIRTUAL && virtualId != null),
                        list = {
                            MyListsPane(
                                lists = myLists,
                                loading = myListsLoading,
                                virtuals = virtualRows,
                                onOpenVirtual = { openVirtualHere(it) },
                                onOpen = { loadMyList(it) },
                                onOpenLocal = onOpenLocal,
                                onNewList = onNewPlaylist,
                            )
                        },
                        detail = {
                            when {
                                target.detail == LxDetail.LIST && list != null -> MyListDetailPane(
                                    songs = myListSongs,
                                    loading = myListLoading,
                                    favoriteKeys = favoriteKeys,
                                    onPlay = { index -> onPlay(myListSongs, index, list.name) },
                                    onFavorite = { song -> toggleFavoriteSong(song) },
                                )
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
                                source = boardSource ?: boardGroups.firstOrNull()?.source.orEmpty(),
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
                                favoriteKeys = favoriteKeys,
                                listState = boardDetailState,
                                scrollGen = boardScrollGen,
                                scrolledGen = boardScrolledGen,
                                onScrolled = { boardScrolledGen = it },
                                onPlay = { playTracks(boardTracks, it, board?.name.orEmpty()) },
                                onFavorite = { toggleFavorite(it) },
                                onRetry = { retryBoard() },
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
                )
            }
        }
    }

}
