package com.luckylearning.windtone.ui

import android.app.Application
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.luckylearning.windtone.data.online.HomeOnlineDiscovery
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.data.online.SheetBrowseStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 首页「在线发现」的轻量只读投影，不是第二份业务真相。 */
@Immutable
data class HomeOnlineUiState(
    val loading: Boolean = false,
    val sheets: List<OnlineSonglists.Sheet> = emptyList(),
    val boards: List<HomeOnlineDiscovery.BoardPreview> = emptyList(),
)

/**
 * 在线歌单浏览域 ViewModel。
 *
 * 负责两件以前散落在 `OnlinePage` 的 `remember` 里、进程重建就会丢的状态：
 *  - 歌单页的当前平台 / 分类 / 排序，以及搜索框关键词与搜索态（同步进 [SavedStateHandle]）；
 *  - 歌单搜索历史（`SavedStateHandle` + [SheetBrowseStore] 双写，冷启动也能恢复）。
 *
 * 页面离开组合（切分区 / 详情压栈）时状态不再跟着重建；进程被回收后由系统恢复
 * [SavedStateHandle]，再配合 `SheetBrowseStore` 回到用户上次浏览的那一档。
 */
internal class OnlineViewModel(
    app: Application,
    private val saved: SavedStateHandle,
) : AndroidViewModel(app) {

    val songlistState: SonglistUiState

    var sheetSearchHistory by mutableStateOf<List<String>>(emptyList())
        private set

    /** 首页在线发现：热门歌单 + 飙升榜 / 热歌榜预览；只加载一次，不定时刷新。 */
    var homeOnline by mutableStateOf(HomeOnlineUiState())
        private set

    private var homeOnlineLoading = false

    fun loadHomeOnline() {
        if (homeOnlineLoading) return
        homeOnlineLoading = true
        homeOnline = homeOnline.copy(loading = true)
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) { HomeOnlineDiscovery.load() }
            homeOnline = HomeOnlineUiState(
                sheets = snapshot.sheets,
                boards = snapshot.boards,
            )
            homeOnlineLoading = false
        }
    }

    init {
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
            SheetBrowseStore.load(app)
        }
        songlistState = SonglistUiState(selection)

        val restoredQuery = saved.get<String>(KEY_QUERY)
        if (restoredQuery != null) songlistState.query = restoredQuery
        if (saved.get<Boolean>(KEY_SEARCH_ACTIVE) == true && restoredQuery?.isNotBlank() == true) {
            songlistState.searchActive = true
        }

        val restoredHistory = saved.get<ArrayList<String>>(KEY_HISTORY)
        sheetSearchHistory = restoredHistory?.takeIf { it.isNotEmpty() }
            ?: SheetBrowseStore.history(app)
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

    private companion object {
        const val KEY_SOURCE = "online_sheet_source"
        const val KEY_TAG = "online_sheet_tag"
        const val KEY_SORT = "online_sheet_sort"
        const val KEY_QUERY = "online_sheet_query"
        const val KEY_SEARCH_ACTIVE = "online_sheet_search_active"
        const val KEY_HISTORY = "online_sheet_history"
    }
}
