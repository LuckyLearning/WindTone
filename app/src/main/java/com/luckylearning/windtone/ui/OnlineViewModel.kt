package com.luckylearning.windtone.ui

import android.app.Application
import android.os.SystemClock
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.data.SettingsDefaults
import com.luckylearning.windtone.data.online.HomeOnlineDiscovery
import com.luckylearning.windtone.data.online.OnlineBoards
import com.luckylearning.windtone.data.online.OnlineDiscoverConfig
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.data.online.SheetBrowseStore
import com.luckylearning.windtone.diag.HomeLoadTrace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 首页在线发现单个模块的加载状态（热门歌单 / 每个榜单各自一份）。 */
@Immutable
data class HomeOnlineModuleState(
    val loading: Boolean = false,
    val failed: Boolean = false,
)

/**
 * 首页「在线发现」的轻量只读投影，不是第二份业务真相。
 *
 * 热门歌单与各榜单独立加载、独立更新：一个模块失败不会影响其他模块，
 * 有缓存时先展示缓存，刷新在后台进行；失败且无缓存时该模块独立显示失败状态与重试入口。
 */
@Immutable
data class HomeOnlineUiState(
    val sheets: List<OnlineSonglists.Sheet> = emptyList(),
    val boards: List<HomeOnlineDiscovery.BoardPreview> = emptyList(),
    /** 首页固定展示的两个榜单槽位（飙升榜 / 热歌榜），首帧即可确定骨架数量 */
    val expectedBoards: List<OnlineBoards.Board> = emptyList(),
    val sheetsState: HomeOnlineModuleState = HomeOnlineModuleState(),
    val boardStates: Map<String, HomeOnlineModuleState> = emptyMap(),
    /** 磁盘缓存是否已读取完成（异步读数，期间在线模块显示骨架屏） */
    val cacheReady: Boolean = false,
) {
    val hasContent: Boolean get() = sheets.isNotEmpty() || boards.isNotEmpty()
    val loading: Boolean get() = sheetsState.loading || boardStates.values.any { it.loading }

    fun boardState(board: OnlineBoards.Board): HomeOnlineModuleState =
        boardStates[HomeOnlineDiscovery.boardKey(board)] ?: HomeOnlineModuleState()

    fun previewOf(board: OnlineBoards.Board): HomeOnlineDiscovery.BoardPreview? =
        boards.firstOrNull { HomeOnlineDiscovery.sameBoard(it.board, board) }
}

/**
 * 在线歌单浏览域 ViewModel。
 *
 * 负责两件以前散落在 `OnlinePage` 的 `remember` 里、进程重建就会丢的状态：
 *  - 歌单页的当前平台 / 分类 / 排序，以及搜索框关键词与搜索态（同步进 [SavedStateHandle]）；
 *  - 歌单搜索历史（`SavedStateHandle` + [SheetBrowseStore] 双写，冷启动也能恢复）。
 *
 * 页面离开组合（切分区 / 详情压栈）时状态不再跟着重建；进程被回收后由系统恢复
 * [SavedStateHandle]，再配合 `SheetBrowseStore` 回到用户上次浏览的那一档。
 *
 * 首页在线发现的状态与加载编排也挂在这里：沿用同一个在线域 ViewModel，
 * 不新增全局 `HomeViewModel`。所有磁盘读取与网络请求都在 IO 线程，
 * 构造 / 首页首帧不做任何同步 I/O，也不在首次组合时阻塞等待网络。
 */
internal class OnlineViewModel(
    app: Application,
    private val saved: SavedStateHandle,
) : AndroidViewModel(app) {

    val songlistState: SonglistUiState

    var sheetSearchHistory by mutableStateOf<List<String>>(emptyList())
        private set

    /**
     * 设置项「在线歌单与排行榜音源」当前生效的平台。
     * 设置页切换后由 [OnlineDiscoverConfig] 广播，本 ViewModel 立即按新平台重载。
     */
    var discoverSource by mutableStateOf(
        runCatching { Prefs(app).onlineDiscoverSource }.getOrDefault(SettingsDefaults.ONLINE_DISCOVER_SOURCE),
    )
        private set

    /** 首页在线发现：热门歌单 + 飙升榜 / 热歌榜预览，分模块独立加载。 */
    var homeOnline by mutableStateOf(initialHomeOnlineState(discoverSource))
        private set

    private val homeModuleJobs = mutableMapOf<String, Job>()
    private var homeCacheJob: Job? = null
    private var homeRefreshJob: Job? = null
    private var homeCacheSaveJob: Job? = null
    private var homeCacheApplied = false
    private var homeCacheSavedAt = 0L
    private var homeLastAttemptAt = 0L

    init {
        // 首页缓存异步读取：IO 线程读盘，读完直接填入状态（有缓存立即展示，不等待网络）。
        homeCacheJob = viewModelScope.launch {
            val started = SystemClock.elapsedRealtime()
            val source = discoverSource
            val loaded = withContext(Dispatchers.IO) {
                // 缓存必须属于当前所选平台：切换平台后旧平台的缓存不再展示
                val cached = runCatching { HomeOnlineDiscovery.cachedWithTime(app) }.getOrNull()
                    ?.takeIf { c ->
                        c.snapshot.sheets.isEmpty() || c.snapshot.sheets.any { it.source == source }
                    }
                val sheets = cached?.snapshot?.sheets.orEmpty().ifEmpty {
                    runCatching { HomeOnlineDiscovery.cachedSheetsFromDiscoverCache(source) }
                        .getOrDefault(emptyList())
                }
                val boards = cached?.snapshot?.boards.orEmpty()
                val expected = runCatching { HomeOnlineDiscovery.resolveBoards(boards, source) }
                    .getOrDefault(HomeOnlineDiscovery.fallbackBoards(source))
                    .ifEmpty { HomeOnlineDiscovery.fallbackBoards(source) }
                LoadedHomeCache(sheets, boards, expected, cached?.savedAtMs ?: 0L)
            }
            val cost = (SystemClock.elapsedRealtime() - started).coerceAtLeast(0L)
            HomeLoadTrace.mark(
                "home:cache-read",
                "cost=${cost}ms sheets=${loaded.sheets.size} boards=${loaded.boards.size}",
            )
            // 读盘期间平台可能已被切换：旧平台的缓存不能再写回，否则会覆盖新平台状态
            if (discoverSource != source) return@launch
            homeCacheApplied = true
            homeCacheSavedAt = loaded.savedAtMs
            // 合并而不是整体覆盖：读盘期间若某个模块请求已先返回，保留新内容与加载状态
            val cur = homeOnline
            homeOnline = cur.copy(
                sheets = cur.sheets.ifEmpty { loaded.sheets },
                boards = cur.boards.ifEmpty { loaded.boards },
                expectedBoards = loaded.expectedBoards,
                boardStates = loaded.expectedBoards.associate { board ->
                    val key = HomeOnlineDiscovery.boardKey(board)
                    key to (cur.boardStates[key] ?: HomeOnlineModuleState())
                },
                cacheReady = true,
            )
        }

        val savedSource = saved.get<String>(KEY_SOURCE)
            ?.takeIf { it in OnlineSonglists.SOURCES }
        val selection = if (savedSource != null) {
            val savedSort = saved.get<String>(KEY_SORT)
            SheetBrowseStore.Selection(
                source = savedSource,
                tagBySource = mapOf(savedSource to saved.get<String>(KEY_TAG).orEmpty()),
                sortBySource = if (savedSort != null) mapOf(savedSource to savedSort) else emptyMap(),
            )
        } else {
            // 磁盘偏好异步读取，不在构造期读 SharedPreferences
            SheetBrowseStore.Selection()
        }
        songlistState = SonglistUiState(selection)
        if (savedSource == null) {
            songlistState.source = discoverSource
            songlistState.tagId = ""
            songlistState.sort = OnlineSonglists.defaultSort(discoverSource)
        }
        // 设置页切换「在线歌单与排行榜音源」后立即生效：同步歌单页默认平台、重载首页发现
        viewModelScope.launch {
            OnlineDiscoverConfig.changes.filterNotNull().collect { src ->
                if (src in OnlineSonglists.SOURCES && src != discoverSource) {
                    discoverSource = src
                    applyDiscoverSource(src)
                }
            }
        }

        val restoredQuery = saved.get<String>(KEY_QUERY)
        if (restoredQuery != null) songlistState.query = restoredQuery
        if (saved.get<Boolean>(KEY_SEARCH_ACTIVE) == true && restoredQuery?.isNotBlank() == true) {
            songlistState.searchActive = true
        }

        val restoredHistory = saved.get<ArrayList<String>>(KEY_HISTORY)
        sheetSearchHistory = restoredHistory?.takeIf { it.isNotEmpty() }.orEmpty()

        val needSelectionFromDisk = savedSource == null
        val needHistoryFromDisk = restoredHistory.isNullOrEmpty()
        if (needSelectionFromDisk || needHistoryFromDisk) {
            viewModelScope.launch {
                val loaded = withContext(Dispatchers.IO) {
                    val sel = if (needSelectionFromDisk) {
                        runCatching { SheetBrowseStore.load(app) }.getOrNull()
                    } else {
                        null
                    }
                    val hist = if (needHistoryFromDisk) {
                        runCatching { SheetBrowseStore.history(app) }.getOrDefault(emptyList())
                    } else {
                        null
                    }
                    sel to hist
                }
                val sel = loaded.first
                if (sel != null && isStillDefaultSelection(songlistState)) {
                    songlistState.applyRestored(sel)
                }
                val hist = loaded.second
                if (hist != null && sheetSearchHistory.isEmpty() && hist.isNotEmpty()) {
                    sheetSearchHistory = hist
                }
            }
        }
    }

    /**
     * 进入首页时调用：缓存已新鲜且完整则不发请求；同一次加载进行中 / 冷却期内不重复发起。
     */
    fun loadHomeOnline() {
        if (homeRefreshJob?.isActive == true) return
        val now = System.currentTimeMillis()
        if (homeCacheApplied && isHomeCacheFreshAndComplete(now)) return
        if (homeLastAttemptAt > 0L && now - homeLastAttemptAt < HOME_ATTEMPT_COOLDOWN_MS) return
        homeRefreshJob = viewModelScope.launch {
            homeCacheJob?.join()
            val at = System.currentTimeMillis()
            if (isHomeCacheFreshAndComplete(at)) return@launch
            homeLastAttemptAt = at
            refreshHomeModules()
        }
    }

    /** 热门歌单局部重试（不影响榜单）。 */
    fun retryHomeSheets() {
        launchHomeSheets()
    }

    /** 单个榜单局部重试（不影响热门歌单与其他榜单）。 */
    fun retryHomeBoard(board: OnlineBoards.Board) {
        launchHomeBoard(board)
    }

    private suspend fun refreshHomeModules() {
        val jobs = ArrayList<Job>()
        launchHomeSheets()?.let { jobs += it }
        homeOnline.expectedBoards.forEach { board ->
            launchHomeBoard(board)?.let { jobs += it }
        }
        jobs.joinAll()
    }

    private fun launchHomeSheets(): Job? {
        if (homeModuleJobs[KEY_SHEETS]?.isActive == true) return null
        homeOnline = homeOnline.copy(
            sheetsState = homeOnline.sheetsState.copy(loading = true, failed = false),
        )
        val job = viewModelScope.launch {
            val start = SystemClock.elapsedRealtime()
            HomeLoadTrace.requestStart("home:sheets")
            val result = withContext(Dispatchers.IO) { HomeOnlineDiscovery.loadSheets(discoverSource) }
            HomeLoadTrace.requestEnd("home:sheets", start, result != null)
            val prev = homeOnline
            if (!result.isNullOrEmpty()) {
                homeOnline = prev.copy(
                    sheets = result,
                    sheetsState = HomeOnlineModuleState(loading = false, failed = false),
                )
                scheduleHomeCacheSave()
            } else {
                // 失败保留旧缓存；只有完全没有内容可展示时才标记失败，给出局部重试
                homeOnline = prev.copy(
                    sheetsState = HomeOnlineModuleState(
                        loading = false,
                        failed = prev.sheets.isEmpty(),
                    ),
                )
            }
        }
        homeModuleJobs[KEY_SHEETS] = job
        return job
    }

    private fun launchHomeBoard(board: OnlineBoards.Board): Job? {
        val key = HomeOnlineDiscovery.boardKey(board)
        if (homeModuleJobs[key]?.isActive == true) return null
        setBoardState(key, HomeOnlineModuleState(loading = true, failed = false))
        val job = viewModelScope.launch {
            val start = SystemClock.elapsedRealtime()
            HomeLoadTrace.requestStart("home:board:${board.name}")
            val preview = withContext(Dispatchers.IO) { HomeOnlineDiscovery.loadBoard(board) }
            HomeLoadTrace.requestEnd("home:board:${board.name}", start, preview != null)
            val prev = homeOnline
            if (preview != null) {
                val expectedKeys = prev.expectedBoards.map(HomeOnlineDiscovery::boardKey).toSet()
                val merged = prev.boards
                    .filter {
                        HomeOnlineDiscovery.sameBoard(it.board, board) ||
                            HomeOnlineDiscovery.boardKey(it.board) in expectedKeys
                    }
                    .filterNot { HomeOnlineDiscovery.sameBoard(it.board, board) } + preview
                val order = prev.expectedBoards.map(HomeOnlineDiscovery::boardKey)
                val sorted = merged.sortedBy { item ->
                    val idx = order.indexOf(HomeOnlineDiscovery.boardKey(item.board))
                    if (idx < 0) Int.MAX_VALUE else idx
                }
                homeOnline = prev.copy(
                    boards = sorted,
                    boardStates = prev.boardStates + (
                        key to HomeOnlineModuleState(loading = false, failed = false)
                        ),
                )
                scheduleHomeCacheSave()
            } else {
                val hasPreview = prev.boards.any {
                    HomeOnlineDiscovery.sameBoard(it.board, board)
                }
                homeOnline = prev.copy(
                    boardStates = prev.boardStates + (
                        key to HomeOnlineModuleState(loading = false, failed = !hasPreview)
                        ),
                )
            }
        }
        homeModuleJobs[key] = job
        return job
    }

    private fun setBoardState(key: String, state: HomeOnlineModuleState) {
        homeOnline = homeOnline.copy(
            boardStates = homeOnline.boardStates + (key to state),
        )
    }

    private fun scheduleHomeCacheSave() {
        val snapshot = HomeOnlineDiscovery.Snapshot(
            sheets = homeOnline.sheets,
            boards = homeOnline.boards,
        )
        if (snapshot.sheets.isEmpty() && snapshot.boards.isEmpty()) return
        val now = System.currentTimeMillis()
        homeCacheSavedAt = now
        homeCacheSaveJob?.cancel()
        val app = getApplication<Application>()
        homeCacheSaveJob = viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { HomeOnlineDiscovery.save(app, snapshot, savedAtMs = now) }
            }
        }
    }

    private fun isHomeCacheFreshAndComplete(now: Long): Boolean {
        if (!homeCacheApplied || homeCacheSavedAt <= 0L) return false
        if (now - homeCacheSavedAt > HOME_CACHE_TTL_MS) return false
        if (homeOnline.sheets.isEmpty()) return false
        val expected = homeOnline.expectedBoards
        if (expected.isEmpty()) return homeOnline.boards.isNotEmpty()
        return expected.all { board ->
            homeOnline.boards.any { HomeOnlineDiscovery.sameBoard(it.board, board) }
        }
    }

    private fun isStillDefaultSelection(state: SonglistUiState): Boolean {
        val first = discoverSource
        return state.restoredSource.isEmpty() &&
            state.source == first &&
            state.tagId.isEmpty() &&
            state.sort == OnlineSonglists.defaultSort(first)
    }

    /**
     * 设置页切换「在线歌单与排行榜音源」后立即生效：
     * - 歌单页默认平台同步为新平台（分类与排序回到该平台默认）；
     * - 首页热门歌单与两个榜单槽位按新平台重建并重新加载。
     */
    private fun applyDiscoverSource(source: String) {
        val state = songlistState
        if (state.source != source) {
            state.source = source
            state.tagId = ""
            state.sort = OnlineSonglists.defaultSort(source)
            saved[KEY_SOURCE] = source
            saved[KEY_TAG] = ""
            saved[KEY_SORT] = state.sort.name
        }
        val boards = HomeOnlineDiscovery.fallbackBoards(source)
        homeModuleJobs.values.forEach { it.cancel() }
        homeModuleJobs.clear()
        homeRefreshJob?.cancel()
        homeOnline = HomeOnlineUiState(
            expectedBoards = boards,
            boardStates = boards.associate {
                HomeOnlineDiscovery.boardKey(it) to HomeOnlineModuleState()
            },
            cacheReady = true,
        )
        homeLastAttemptAt = 0L
        homeCacheSavedAt = 0L
        homeRefreshJob = viewModelScope.launch {
            homeCacheJob?.join()
            refreshHomeModules()
        }
    }

    /** 记住当前搜索词：去重置顶并持久化；同时写入 SavedStateHandle 供进程重建恢复。 */
    fun rememberQuery(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        viewModelScope.launch {
            val next = withContext(Dispatchers.IO) {
                SheetBrowseStore.rememberQuery(getApplication(), q)
            }
            sheetSearchHistory = next
            saved[KEY_HISTORY] = ArrayList(next)
        }
    }

    fun clearSearchHistory() {
        sheetSearchHistory = emptyList()
        saved[KEY_HISTORY] = ArrayList<String>()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                SheetBrowseStore.clearHistory(getApplication())
            }
        }
    }

    /** 平台 / 分类 / 排序变化时落盘；同时同步 SavedStateHandle。 */
    fun persistSelection() {
        val state = songlistState
        val source = state.source
        val tagId = state.tagId
        val sort = state.sort.name
        saved[KEY_SOURCE] = source
        saved[KEY_TAG] = tagId
        saved[KEY_SORT] = sort
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                SheetBrowseStore.saveSelection(getApplication(), source, tagId, sort)
            }
        }
    }

    /** 关键词与搜索态同步到 SavedStateHandle（每次按键都很轻，不写盘）。 */
    fun syncQueryState() {
        saved[KEY_QUERY] = songlistState.query
        saved[KEY_SEARCH_ACTIVE] = songlistState.searchActive
    }

    private data class LoadedHomeCache(
        val sheets: List<OnlineSonglists.Sheet>,
        val boards: List<HomeOnlineDiscovery.BoardPreview>,
        val expectedBoards: List<OnlineBoards.Board>,
        val savedAtMs: Long,
    )

    private companion object {
        const val KEY_SOURCE = "online_sheet_source"
        const val KEY_TAG = "online_sheet_tag"
        const val KEY_SORT = "online_sheet_sort"
        const val KEY_QUERY = "online_sheet_query"
        const val KEY_SEARCH_ACTIVE = "online_sheet_search_active"
        const val KEY_HISTORY = "online_sheet_history"

        const val KEY_SHEETS = "sheets"
        const val HOME_CACHE_TTL_MS = 10 * 60 * 1000L
        const val HOME_ATTEMPT_COOLDOWN_MS = 30 * 1000L

        fun initialHomeOnlineState(source: String): HomeOnlineUiState {
            val boards = HomeOnlineDiscovery.fallbackBoards(source)
            return HomeOnlineUiState(
                expectedBoards = boards,
                boardStates = boards.associate {
                    HomeOnlineDiscovery.boardKey(it) to HomeOnlineModuleState()
                },
            )
        }
    }
}
