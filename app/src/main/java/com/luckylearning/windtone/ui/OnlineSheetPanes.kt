package com.luckylearning.windtone.ui

import androidx.compose.foundation.ExperimentalFoundationApi

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.online.BuiltInSearch
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.data.online.SheetBrowseStore
import com.luckylearning.windtone.data.online.SheetImport
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.Duration
import com.luckylearning.windtone.ui.theme.Radius
import com.luckylearning.windtone.ui.theme.motionMs
import com.luckylearning.windtone.ui.theme.motionSpec
import com.luckylearning.windtone.ui.theme.glassContainerColor
import com.luckylearning.windtone.ui.theme.Spacing
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 歌单页的 UI 状态。
 *
 * 提到 `OnlinePage` 顶层持有（而不是放在 [SonglistPane] 里面）是为了扛住
 * `AnimatedContent` 的「进详情 → 离开组合 → 返回重建」：普通 `remember` 一离开组合就没了，
 * 回来时 `source/tagId/sheets` 全变回初值，于是重新拉第一页、滚动位置也归零。
 *
 * 这里同时承载「已经加载过哪一档」的标记：
 * - [tagsLoadedFor]：分类列表属于哪个平台；
 * - [loadedKey]：当前 `平台|分类` 的第一页**已经成功取到**。
 * 两者让 `LaunchedEffect` 在返回时重跑也能立刻退出，不重置数据。
 *
 * ⚠️ [loadedKey] 只能在请求成功之后写。1.3.4 之前是在发请求前就写，请求一旦被
 * `AnimatedContent` 切页取消（或等到超时），`loading` 留在 true、`loadedKey` 已经等于
 * 当前档，effect 重跑又被短路 —— 表现就是歌单页永远停在骨架屏，怎么进出都不恢复。
 * 现在失败/取消都不写 `loadedKey`，`loading` 由 `finally` 兜住，回来会重新请求。
 */
/** 把数据层错误码映射成可操作文案；未知/空回落通用失败文案。 */
internal fun onlineErrorMessage(code: String?): String = when (code) {
    OnlineSonglists.Errors.OFFLINE -> AppStrings.s(R.string.online_sheet_err_offline)
    OnlineSonglists.Errors.TIMEOUT -> AppStrings.s(R.string.online_sheet_err_timeout)
    OnlineSonglists.Errors.HTTP -> AppStrings.s(R.string.online_sheet_err_http)
    OnlineSonglists.Errors.PARSE -> AppStrings.s(R.string.online_sheet_err_parse)
    OnlineSonglists.Errors.PLATFORM -> AppStrings.s(R.string.online_sheet_err_platform)
    else -> AppStrings.s(R.string.online_sheet_load_failed)
}

internal class SonglistUiState(
    /** 冷启动恢复的上次浏览偏好；默认空（首次安装与测试）。 */
    saved: SheetBrowseStore.Selection = SheetBrowseStore.Selection(),
) {
    /** 冷启动恢复的偏好所属平台：只有平台没被外部改过才保留恢复的排序/分类 */
    var restoredSource by mutableStateOf(saved.source.takeIf { it in OnlineSonglists.SOURCES } ?: "")
        private set
    var source by mutableStateOf(
        saved.source.takeIf { it in OnlineSonglists.SOURCES } ?: OnlineSonglists.SOURCES.first(),
    )
    var groups by mutableStateOf<List<OnlineSonglists.TagGroup>>(emptyList())
    var groupIndex by mutableIntStateOf(0)
    /**
     * 空字符串 = 「全部/推荐」档：无分类，酷我/QQ 排序只在这一档生效。
     * 有没有这一档由 [OnlineSonglists.supportsAll] 决定（咪咕没有）。
     */
    var tagId by mutableStateOf(saved.tagBySource[source].orEmpty())
    /** 当前排序。切平台时回退到该平台默认；选了具体分类时酷我/QQ 回退到默认 */
    var sort by mutableStateOf(
        saved.sortBySource[source]
            ?.let { name -> OnlineSonglists.Sort.entries.firstOrNull { it.name == name } }
            ?.takeIf { it in OnlineSonglists.sorts(source) }
            ?: OnlineSonglists.defaultSort(source),
    )
    var sheets by mutableStateOf<List<OnlineSonglists.Sheet>>(emptyList())
    var page by mutableIntStateOf(1)
    var hasMore by mutableStateOf(false)
    var loading by mutableStateOf(true)
    var loadingMore by mutableStateOf(false)
    /**
     * 下一页超时后先停住自动加载。停在底部时如果立刻再请求，会每 12 秒打一次。
     * 可见项下标变了（用户又滑了一下）再允许。
     */
    var morePaused by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    /** 这次空态是「请求失败/超时」而不是「这一类真没歌单」，决定要不要给重试按钮 */
    var failed by mutableStateOf(false)
    var tagsLoadedFor by mutableStateOf<String?>(null)
    var loadedKey by mutableStateOf<String?>(null)
    /**
     * 已经为哪个 [loadedKey] 滚回过顶部。
     * 必须和列表数据一起活在页面外面：歌单页离开组合再回来时不能再滚一次，
     * 否则「返回保持位置」会被这次 scrollToItem(0) 清掉。
     */
    var scrolledKey by mutableStateOf<String?>(null)
    /** 点「重试」时 +1，让两个 effect 重跑一遍 */
    var retryTick by mutableIntStateOf(0)
    /** 下拉刷新进行中。有旧数据时不切骨架，避免把滚动状态一起拆掉 */
    var refreshing by mutableStateOf(false)
    /** 歌单关键词。提交后才搜，避免每敲一个字打一次接口 */
    var query by mutableStateOf("")
    var searchActive by mutableStateOf(false)
    var searchSheets by mutableStateOf<List<OnlineSonglists.Sheet>>(emptyList())
    var searchPage by mutableIntStateOf(1)
    var searchHasMore by mutableStateOf(false)
    var searchLoading by mutableStateOf(false)
    var searchLoadingMore by mutableStateOf(false)
    var searchFailed by mutableStateOf(false)
    /** 搜索失败的具体原因（无网络/超时…），空则回落通用文案 */
    var searchError by mutableStateOf<String?>(null)
    var searchMorePaused by mutableStateOf(false)
    var searchTick by mutableIntStateOf(0)
    var searchRefreshing by mutableStateOf(false)
    /** 聚合搜索：并发查询全部平台，按平台切换 / 排序 / 去重 */
    var aggregateMode by mutableStateOf(false)
    var aggregateFailed by mutableStateOf<Map<String, String>>(emptyMap())
    var aggregateSourceFilter by mutableStateOf("all")
    var aggregateSort by mutableStateOf(SheetResultSort.DEFAULT)
    var aggregateDedupe by mutableStateOf(true)

    /**
     * 异步读盘完成后套用上次浏览偏好（构造时先给默认值，避免主线程读
     * SharedPreferences 阻塞首页首帧）。只在界面还停留在默认选择时调用。
     */
    fun applyRestored(saved: SheetBrowseStore.Selection) {
        val src = saved.source.takeIf { it in OnlineSonglists.SOURCES } ?: return
        restoredSource = src
        source = src
        tagId = saved.tagBySource[src].orEmpty()
        sort = saved.sortBySource[src]
            ?.let { name -> OnlineSonglists.Sort.entries.firstOrNull { it.name == name } }
            ?.takeIf { it in OnlineSonglists.sorts(src) }
            ?: OnlineSonglists.defaultSort(src)
    }

    /**
     * 缓存键：默认排序沿用旧格式 `平台|分类`，非默认排序追一段 `|SORT`。
     * 这样切排序会让 effect 重跑去拉新数据，同时不动已有测试里对默认键的断言。
     */
    fun buildKey(source: String, tagId: String, sort: OnlineSonglists.Sort): String =
        if (sort == OnlineSonglists.defaultSort(source)) "$source|$tagId"
        else "$source|$tagId|${sort.name}"

    /**
     * 清掉「这一档已经加载成功」的标记并重拉。
     * 分类和排序留着：失败往往发生在用户已经选好的那一档上，重试不该把它们打回默认。
     */
    fun retry() {
        loadedKey = null
        scrolledKey = null
        failed = false
        error = null
        morePaused = false
        loadingMore = false
        retryTick++
    }

    /** 下拉刷新当前平台、分类、排序。成功后滚回顶部一次，之后仍靠 [scrolledKey] 保住返回位置。 */
    fun refresh() {
        if (refreshing || loading) return
        refreshing = true
        loadedKey = null
        scrolledKey = null
        failed = false
        error = null
        morePaused = false
        loadingMore = false
        retryTick++
    }

    fun submitSearch() {
        if (query.trim().isEmpty()) {
            clearSearch()
            return
        }
        searchActive = true
        searchTick++
    }

    fun clearSearch() {
        query = ""
        searchActive = false
        searchSheets = emptyList()
        searchFailed = false
        searchError = null
        searchLoading = false
        searchLoadingMore = false
        searchMorePaused = false
        searchRefreshing = false
        aggregateFailed = emptyMap()
    }
}

/**
 * 歌单分类 / 列表的取数入口。默认就是 [OnlineSonglists]；
 * 测试可以换一份不碰网络的实现，用来钉「骨架会不会一直停着」。
 */
/** 歌单网格滚到尾部时的快照。放进 [snapshotFlow]，避免在里面改状态。 */
private data class ScrollTail(
    /** 第一项下标和偏移，用来判断「用户又滑了一下」。尾部提示出现会改 last，不能拿 last 当手势。 */
    val anchor: Int,
    val last: Int,
    val total: Int,
    val loading: Boolean,
    val loadingMore: Boolean,
    val paused: Boolean,
    val hasMore: Boolean,
)

internal class SonglistGateway(
    val tags: suspend (String) -> List<OnlineSonglists.TagGroup>,
    val list: suspend (String, String, Int, OnlineSonglists.Sort) -> OnlineSonglists.SheetPage,
    val search: suspend (String, String, Int) -> OnlineSonglists.SheetPage =
        { source, keyword, page -> OnlineSonglists.search(source, keyword, page) },
    val aggregate: suspend (String, List<String>, Int) -> OnlineSonglists.AggregatedSearch =
        { keyword, sources, page -> OnlineSonglists.aggregateSearch(keyword, sources, page) },
) {
    companion object {
        val Default = SonglistGateway(
            tags = { OnlineSonglists.tags(it) },
            list = { source, tagId, page, sort -> OnlineSonglists.list(source, tagId, page, sort) },
        )
    }
}

/**
 * 「歌单」页（洛雪 `nav_songlist`）：平台 → 分类 → 歌单网格 → 歌单详情。
 *
 * 这里只做**浏览与选歌**，播放交给父级（`OnlinePage.playTracks`）—— 与搜索结果、
 * 榜单走同一条「整组入队」实现，否则三处各写一份，早晚会出现「这个入口能连播、
 * 那个入口只播一首」的不一致。
 *
 * 手机传 [collapseChrome]：快捷入口、筛选、聚合和最近浏览是网格的第一项，
 * 跟歌单同一条滚动。往下滚它们从顶上离开，滚回第一项再出现，中间不另做一段动画。
 * 车机不传，这些仍固定在网格上面。
 */
@OptIn(
    ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)
@Composable
internal fun SonglistPane(
    state: SonglistUiState,
    gridState: LazyGridState,
    modifier: Modifier = Modifier,
    /** 接口动态探测出的歌单平台；不再写死四家 */
    sources: List<String> = OnlineSonglists.SOURCES,
    sourceNames: Map<String, String> = BuiltInSearch.SOURCE_NAMES,
    onOpen: (OnlineSonglists.Sheet) -> Unit,
    gateway: SonglistGateway = SonglistGateway.Default,
    recent: List<OnlineSonglists.Sheet> = emptyList(),
    /** 「收藏 / 订阅歌单」区：只存元数据、不写曲库；与最近浏览并排展示 */
    savedSheets: List<OnlineSonglists.Sheet> = emptyList(),
    onOpenSaved: (OnlineSonglists.Sheet) -> Unit = onOpen,
    /** 长按收藏歌单可取消订阅 */
    onUnsaveSaved: ((OnlineSonglists.Sheet) -> Unit)? = null,
    /** 歌单搜索历史（由页面层持久化后传入） */
    searchHistory: List<String> = emptyList(),
    onSearchSubmitted: (String) -> Unit = {},
    onClearSearchHistory: () -> Unit = {},
    /** 搜索框提交的内容是歌单链接 / ID / 口令时直接打开该歌单 */
    onImportSheet: (source: String, id: String) -> Unit = { source, id ->
        onOpen(OnlineSonglists.Sheet(source = source, id = id, name = ""))
    },
    /**
     * 手机歌单列表：快捷入口和筛选放进网格顶部，随歌单滚走。
     * 搜索态仍把筛选钉在结果上面，否则搜索框会跟着结果滑出屏幕。
     */
    collapseChrome: Boolean = false,
    /** 仅 [collapseChrome] 为 true 时画在筛选上面，一般是手机的快捷入口。 */
    chromeHeader: @Composable () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val searchGrid = rememberSmoothLazyGridState()
    fun submitQuery(raw: String) {
        val q = raw.trim()
        if (q.isEmpty()) return
        val ref = SheetImport.parse(q, state.source)
        if (ref != null) {
            onImportSheet(ref.source, ref.id)
        } else {
            onSearchSubmitted(q)
            state.submitSearch()
        }
    }
    // 分类选择改成底部弹层：就地展开会把整块标签铺满屏幕，歌单被挤出屏外
    var categorySheet by remember { mutableStateOf(false) }
    // 清单刷新后若当前平台已不可用，回退到第一家，避免停在一个空平台的空白页
    LaunchedEffect(sources) {
        if (sources.isNotEmpty() && state.source !in sources) state.source = sources.first()
    }

    // 换平台：分类要重取。分类是静态的（OnlineSonglists 内有缓存），换回来不会再打网络。
    // 返回本页时 effect 会重跑一次，靠 tagsLoadedFor 直接退出，不能重新清空列表。
    LaunchedEffect(state.source, state.retryTick) {
        if (state.tagsLoadedFor == state.source) return@LaunchedEffect

        state.loading = true
        state.error = null
        state.failed = false
        // 冷启动恢复：tagsLoadedFor 还是 null 说明这是进程内第一次取分类，
        // 保留构造时恢复的上次分类/排序，等分类取回后再校验是否仍然有效。
        val restoring = state.tagsLoadedFor == null && state.source == state.restoredSource
        // 先把上一家平台的东西清干净。tagId 若留着，下面那个 effect 会拿着
        // 「新平台 + 旧平台的 tag」发一次注定失败的请求，白等十几秒。
        if (!restoring) {
            state.tagId = ""
            // 换平台回退到该平台默认排序（酷我=最新，其余=推荐）
            state.sort = OnlineSonglists.defaultSort(state.source)
        }
        state.groups = emptyList()
        state.sheets = emptyList()
        state.page = 1
        state.hasMore = false
        state.morePaused = false
        state.loadingMore = false
        state.groupIndex = 0
        state.loadedKey = null

        // 取消（用户切走）会在这里抛 CancellationException，后面几行不会执行 ——
        // 这正是「不记已加载、回来能重来」的保证，别把 tagsLoadedFor 提前写。
        val groups = withTimeoutOrNull(TAGS_TIMEOUT_MS) { gateway.tags(state.source) }
        if (groups == null) {
            // 超时不能记成「已加载」：否则返回本页时 167 行的短路会让这家分类再也不重取
            state.failed = true
            state.error = onlineErrorMessage(OnlineSonglists.Errors.TIMEOUT)
            state.loading = false
            return@LaunchedEffect
        }
        state.groups = groups
        if (groups.isNotEmpty()) state.tagsLoadedFor = state.source
        // 校验恢复/残留的分类与排序是否仍属于该平台，失效则回退默认
        if (state.tagId.isNotBlank() && groups.none { g -> g.tags.any { it.id == state.tagId } }) {
            state.tagId = ""
        }
        if (state.sort !in OnlineSonglists.sorts(state.source) ||
            (state.tagId.isNotBlank() && OnlineSonglists.sortNeedsNoTag(state.source))
        ) {
            state.sort = OnlineSonglists.defaultSort(state.source)
        }
        state.groupIndex = groups.indexOfFirst { g -> g.tags.any { it.id == state.tagId } }.coerceAtLeast(0)

        // 有「全部/推荐」档的平台就停在这一档（tagId 留空），由下面那个 effect 拉第一页。
        // 这里以前是无条件选中第一个标签 —— 那是咪咕的限制（tagId 必须非空）被套到了所有平台，
        // 代价是「全部」永远进不了门，而弹层里那个「全部」chip 对咪咕又是点了必失败的死档。
        if (groups.isNotEmpty()) {
            if (OnlineSonglists.supportsAll(state.source)) return@LaunchedEffect
            // 咪咕没有「全部」档：恢复的分类有效时沿用它，否则选第一个
            if (state.tagId.isNotBlank()) return@LaunchedEffect

            val first = groups.firstOrNull()?.tags?.firstOrNull()?.id
            if (first != null) {
                // 赋值即触发下面那个 effect 去拉第一页，避免这里再写一份请求
                state.tagId = first
                return@LaunchedEffect
            }
        }

        // 分类接口挂了 / 平台真没分类（离线且无缓存）：只能试不带分类的默认档
        try {
            val r = withTimeoutOrNull(LIST_TIMEOUT_MS) {
                gateway.list(state.source, "", 1, state.sort)
            }
            if (r == null || r.error != null) {
                state.failed = true
                state.error = onlineErrorMessage(r?.error ?: OnlineSonglists.Errors.TIMEOUT)
            } else {
                state.sheets = r.items
                state.page = r.page
                state.hasMore = r.hasMore
                if (r.items.isEmpty()) state.error = AppStrings.s(R.string.online_sheet_empty_list)
                // 只有真拿到才记；失败/取消留空，下次进来还能再试
                state.loadedKey = state.buildKey(state.source, "", state.sort)
            }
        } finally {
            state.loading = false
        }
    }

    // 换分类 / 换排序：结果整体替换（不是追加），页码回到 1，网格回到顶部。
    // 返回本页时 loadedKey 已等于当前 key，直接退出，保留列表与滚动位置。
    LaunchedEffect(state.source, state.tagId, state.sort, state.retryTick, state.groups) {
        // groups 还没取到时由第一个 effect 负责（分类超时 → 不传 tagId 拉默认歌单）。
        // groups 已取到但用户选了「全部/推荐」（tagId 空）时，这里也要能拉推荐档，
        // 否则点了「全部」什么都不加载。
        if (state.groups.isEmpty()) return@LaunchedEffect
        val key = state.buildKey(state.source, state.tagId, state.sort)
        // 「已加载」必须同时满足内容还在。只比 key 的话，从某一档切走（sheets 被清空）
        // 再切回来时会被旧的 loadedKey 短路 —— 既不发请求也不恢复，页面永远空白。
        if (state.loadedKey == key && state.sheets.isNotEmpty()) return@LaunchedEffect
        val keepVisible = state.refreshing && state.sheets.isNotEmpty()
        if (!keepVisible) {
            state.loading = true
            // 换档就把上一档的结果丢掉：否则新请求失败时会留着旧卡片，
            // 看起来像「切了排序内容变了」（2026-12-09 真机反馈）。
            state.sheets = emptyList()
            state.page = 1
            state.hasMore = false
        }
        state.error = null
        state.failed = false
        state.morePaused = false
        state.loadingMore = false
        // 这里不能 scrollToItem。loading=true 时网格被骨架替换，不在组合里；
        // LazyGridState.scroll 会先等那次布局（AwaitFirstLayoutModifier），
        // 布局又要等 loading 变 false 才会发生 —— 协程停在 scrollToItem，
        // finally 跑不到，骨架就永远留着。滚回顶部放到数据已经显示之后。
        try {
            val r = withTimeoutOrNull(LIST_TIMEOUT_MS) {
                gateway.list(state.source, state.tagId, 1, state.sort)
            }
            if (r == null || r.error != null) {
                val errText = onlineErrorMessage(r?.error ?: OnlineSonglists.Errors.TIMEOUT)
                if (keepVisible) {
                    // 刷新失败留着原来的卡片，并恢复已加载标记，返回时不要再拉一次
                    state.loadedKey = key
                    postNotice(errText)
                } else {
                    state.failed = true
                    state.error = errText
                    state.sheets = emptyList()
                }
            } else {
                state.sheets = r.items
                state.page = r.page
                state.hasMore = r.hasMore
                if (r.items.isEmpty()) state.error = AppStrings.s(R.string.online_sheet_empty_list)
                // 成功才记这一档。以前是发请求前就写 loadedKey，
                // 请求被取消后 effect 重跑会被它短路，页面永远停在骨架上。
                state.loadedKey = key
            }
        } finally {
            state.loading = false
            state.refreshing = false
        }
    }

    fun loadMore() {
        if (state.searchActive || state.refreshing) return
        if (state.loadingMore || state.loading || state.morePaused || !state.hasMore || state.sheets.isEmpty()) return
        val key = state.loadedKey ?: return
        val before = state.sheets.size
        state.loadingMore = true
        scope.launch {
            try {
                val next = state.page + 1
                val r = withTimeoutOrNull(LIST_TIMEOUT_MS) {
                    gateway.list(state.source, state.tagId, next, state.sort)
                }
                // 用户已经换了分类：这次结果作废，不能拼到新列表后面
                if (state.loadedKey != key) return@launch
                if (r == null || r.error != null) {
                    state.morePaused = true
                    postNotice(AppStrings.s(R.string.online_more_failed))
                } else if (r.items.isEmpty()) {
                    state.hasMore = false
                } else {
                    val merged = (state.sheets + r.items).distinctBy { it.key }
                    state.sheets = merged
                    state.page = next
                    // 整页都是重复项时再请求也拿不到新歌单，停下来
                    state.hasMore = r.hasMore && merged.size > before
                }
            } finally {
                state.loadingMore = false
            }
        }
    }

    // 滑到接近底部再取下一页。没有「加载更多」按钮。
    LaunchedEffect(state.loadedKey) {
        var pausedAt = Int.MIN_VALUE
        snapshotFlow {
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            val total = gridState.layoutInfo.totalItemsCount
            val anchor = gridState.firstVisibleItemIndex * 10_000 + gridState.firstVisibleItemScrollOffset
            ScrollTail(anchor, last, total, state.loading, state.loadingMore, state.morePaused, state.hasMore)
        }.collect { tail ->
            if (tail.paused) {
                if (pausedAt == Int.MIN_VALUE) pausedAt = tail.anchor
                else if (tail.anchor != pausedAt) {
                    state.morePaused = false
                    pausedAt = Int.MIN_VALUE
                }
                return@collect
            }
            pausedAt = Int.MIN_VALUE
            val nearEnd = !tail.loading && !tail.loadingMore && tail.hasMore &&
                tail.total > 0 && tail.last >= tail.total - 4
            if (nearEnd) loadMore()
        }
    }

    // 关键词搜索：和分类列表分开存，清掉搜索词后分类的滚动位置还在。
    LaunchedEffect(state.searchTick) {
        if (!state.searchActive) return@LaunchedEffect
        val q = state.query.trim()
        if (q.isEmpty()) return@LaunchedEffect
        val source = state.source
        val tick = state.searchTick
        val aggregate = state.aggregateMode
        val keep = state.searchRefreshing && state.searchSheets.isNotEmpty()
        if (!keep) {
            state.searchLoading = true
            state.searchSheets = emptyList()
            state.searchPage = 1
            state.searchHasMore = false
            state.aggregateFailed = emptyMap()
        }
        state.searchFailed = false
        state.searchError = null
        state.searchMorePaused = false
        state.searchLoadingMore = false
        try {
            if (aggregate) {
                val r = withTimeoutOrNull(LIST_TIMEOUT_MS) {
                    gateway.aggregate(q, sources, 1)
                }
                if (state.searchTick != tick || state.aggregateMode != aggregate) return@LaunchedEffect
                if (r == null) {
                    val errText = onlineErrorMessage(OnlineSonglists.Errors.TIMEOUT)
                    if (keep) {
                        postNotice(errText)
                    } else {
                        state.searchFailed = true
                        state.searchError = errText
                        state.searchSheets = emptyList()
                    }
                } else {
                    state.searchSheets = r.items
                    state.searchPage = 1
                    state.searchHasMore = false
                    state.aggregateFailed = r.failedSources
                    if (r.items.isEmpty() && r.failedSources.isNotEmpty()) {
                        state.searchFailed = true
                        state.searchError = AppStrings.s(R.string.search_aggregate_failed, r.failedSources.size)
                    }
                }
            } else {
                val r = withTimeoutOrNull(LIST_TIMEOUT_MS) { gateway.search(source, q, 1) }
                if (state.searchTick != tick || state.source != source || state.aggregateMode != aggregate) {
                    return@LaunchedEffect
                }
                if (r == null || r.error != null) {
                    val errText = onlineErrorMessage(r?.error ?: OnlineSonglists.Errors.TIMEOUT)
                    if (keep) {
                        postNotice(errText)
                    } else {
                        state.searchFailed = true
                        state.searchError = errText
                        state.searchSheets = emptyList()
                    }
                } else {
                    state.searchSheets = r.items
                    state.searchPage = r.page
                    state.searchHasMore = r.hasMore
                    state.searchFailed = false
                }
            }
        } finally {
            if (state.searchTick == tick) {
                state.searchLoading = false
                state.searchRefreshing = false
            }
        }
    }

    fun loadMoreSearch() {
        if (state.aggregateMode) return
        if (!state.searchActive || state.searchLoading || state.searchLoadingMore ||
            state.searchMorePaused || !state.searchHasMore || state.searchSheets.isEmpty()
        ) return
        val source = state.source
        val q = state.query.trim()
        val tick = state.searchTick
        val before = state.searchSheets.size
        state.searchLoadingMore = true
        scope.launch {
            try {
                val next = state.searchPage + 1
                val r = withTimeoutOrNull(LIST_TIMEOUT_MS) { gateway.search(source, q, next) }
                if (state.searchTick != tick || state.source != source) return@launch
                if (r == null || r.error != null) {
                    state.searchMorePaused = true
                    postNotice(AppStrings.s(R.string.online_more_failed))
                } else if (r.items.isEmpty()) {
                    state.searchHasMore = false
                } else {
                    val merged = (state.searchSheets + r.items).distinctBy { it.key }
                    state.searchSheets = merged
                    state.searchPage = next
                    state.searchHasMore = r.hasMore && merged.size > before
                }
            } finally {
                if (state.searchTick == tick) state.searchLoadingMore = false
            }
        }
    }

    LaunchedEffect(state.searchActive, state.searchTick) {
        if (!state.searchActive) return@LaunchedEffect
        var pausedAt = Int.MIN_VALUE
        snapshotFlow {
            val last = searchGrid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            val total = searchGrid.layoutInfo.totalItemsCount
            val anchor = searchGrid.firstVisibleItemIndex * 10_000 + searchGrid.firstVisibleItemScrollOffset
            ScrollTail(
                anchor, last, total, state.searchLoading, state.searchLoadingMore,
                state.searchMorePaused, state.searchHasMore,
            )
        }.collect { tail ->
            if (!state.searchActive) return@collect
            if (tail.paused) {
                if (pausedAt == Int.MIN_VALUE) pausedAt = tail.anchor
                else if (tail.anchor != pausedAt) {
                    state.searchMorePaused = false
                    pausedAt = Int.MIN_VALUE
                }
                return@collect
            }
            pausedAt = Int.MIN_VALUE
            val nearEnd = !tail.loading && !tail.loadingMore && tail.hasMore &&
                tail.total > 0 && tail.last >= tail.total - 4
            if (nearEnd) loadMoreSearch()
        }
    }

    // 网格已经画出来之后才滚回顶部。同一档回来（scrolledKey 还在）不再滚，保留位置。
    // 下拉刷新会先把 scrolledKey 清掉，所以只在刷新成功后滚一次顶，返回时不再滚。
    LaunchedEffect(state.loadedKey, state.loading) {
        val key = state.loadedKey ?: return@LaunchedEffect
        if (state.loading || key == state.scrolledKey) return@LaunchedEffect
        if (state.sheets.isNotEmpty()) gridState.scrollToItem(0)
        state.scrolledKey = key
    }

    val categoryLabel = if (state.groups.isNotEmpty()) {
        state.groups.getOrNull(state.groupIndex)?.tags
            ?.firstOrNull { it.id == state.tagId }?.name
            ?: stringResource(R.string.online_sort_all)
    } else {
        null
    }
    val sorts = if (state.groups.isNotEmpty()) {
        val available = OnlineSonglists.sorts(state.source)
        if (available.isNotEmpty() &&
            (!OnlineSonglists.sortNeedsNoTag(state.source) || state.tagId.isBlank())
        ) {
            available
        } else {
            emptyList()
        }
    } else {
        emptyList()
    }
    val displayedSearchSheets = remember(
        state.searchSheets,
        state.aggregateMode,
        state.aggregateSourceFilter,
        state.aggregateSort,
        state.aggregateDedupe,
    ) {
        if (state.aggregateMode) {
            filterAggregateSheets(
                state.searchSheets,
                state.aggregateSourceFilter,
                state.aggregateSort,
                state.aggregateDedupe,
            )
        } else {
            state.searchSheets
        }
    }

    @Composable
    fun SonglistChrome(showFeeds: Boolean) {
        // 歌源、分类、搜索、排序收成一行。分类仍点开底部弹层：
        // 就地展开时标签能铺满大半个屏幕，歌单被挤出屏外（2026-12-08 真机反馈）。
        SonglistFilterBar(
            sources = sources,
            sourceNames = sourceNames,
            source = state.source,
            onSource = { id -> if (state.source != id) state.source = id },
            categoryLabel = categoryLabel,
            categorySelected = state.tagId.isNotBlank(),
            onCategory = { categorySheet = true },
            query = state.query,
            onQuery = { state.query = it },
            onSubmitSearch = { submitQuery(state.query) },
            onClearSearch = { state.clearSearch() },
            sorts = sorts,
            sort = state.sort,
            onSort = { opt -> if (state.sort != opt) state.sort = opt },
        )
        if (categorySheet && state.groups.isNotEmpty()) {
            CategoryPickerSheet(
                groups = state.groups,
                groupIndex = state.groupIndex,
                tagId = state.tagId,
                supportsAll = OnlineSonglists.supportsAll(state.source),
                sorts = OnlineSonglists.sorts(state.source).takeIf {
                    !OnlineSonglists.sortNeedsNoTag(state.source) || state.tagId.isBlank()
                }.orEmpty(),
                sort = state.sort,
                onPickTag = { index, id ->
                    categorySheet = false
                    if (state.tagId != id) {
                        state.groupIndex = index
                        state.tagId = id
                        // 酷我 / QQ 选了具体分类后服务端排序失效，回退默认
                        if (id.isNotBlank() && OnlineSonglists.sortNeedsNoTag(state.source)) {
                            state.sort = OnlineSonglists.defaultSort(state.source)
                        }
                    }
                },
                onPickSort = { opt ->
                    categorySheet = false
                    if (state.sort != opt) state.sort = opt
                },
                onDismiss = { categorySheet = false },
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp),
        ) {
            LxFilterChip(
                selected = state.aggregateMode,
                onClick = {
                    val next = !state.aggregateMode
                    state.aggregateMode = next
                    state.aggregateFailed = emptyMap()
                    if (state.searchActive) state.searchTick++
                },
                label = {
                    Text(
                        stringResource(R.string.search_aggregate),
                        style = MaterialTheme.typography.labelMedium,
                    )
                },
            )
            if (state.aggregateMode) {
                Spacer(Modifier.width(4.dp))
                LxFilterChip(
                    selected = state.aggregateSourceFilter == "all",
                    onClick = { state.aggregateSourceFilter = "all" },
                    label = {
                        Text(
                            stringResource(R.string.search_aggregate_all_sources),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                )
                sources.forEach { id ->
                    Spacer(Modifier.width(4.dp))
                    LxFilterChip(
                        selected = state.aggregateSourceFilter == id,
                        onClick = { state.aggregateSourceFilter = id },
                        label = {
                            Text(
                                sourceNames[id] ?: id,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        },
                    )
                }
                Spacer(Modifier.width(8.dp))
                SheetResultSort.entries.forEach { mode ->
                    Spacer(Modifier.width(4.dp))
                    LxFilterChip(
                        selected = state.aggregateSort == mode,
                        onClick = { state.aggregateSort = mode },
                        label = {
                            Text(
                                stringResource(
                                    when (mode) {
                                        SheetResultSort.DEFAULT -> R.string.search_aggregate_sort_default
                                        SheetResultSort.HEAT -> R.string.search_aggregate_sort_heat
                                        SheetResultSort.SONGS -> R.string.search_aggregate_sort_songs
                                    },
                                ),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        },
                    )
                }
                Spacer(Modifier.width(4.dp))
                LxFilterChip(
                    selected = state.aggregateDedupe,
                    onClick = { state.aggregateDedupe = !state.aggregateDedupe },
                    label = {
                        Text(
                            stringResource(R.string.search_aggregate_dedupe),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                )
            }
        }
        if (state.aggregateMode && state.aggregateFailed.isNotEmpty()) {
            Text(
                stringResource(R.string.search_aggregate_failed, state.aggregateFailed.size),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 14.dp),
            )
        }

        if (!state.searchActive && state.query.isBlank() && searchHistory.isNotEmpty()) {
            SonglistSearchHistory(
                history = searchHistory,
                onPick = { q ->
                    val ref = SheetImport.parse(q, state.source)
                    if (ref != null) {
                        onImportSheet(ref.source, ref.id)
                    } else {
                        state.query = q
                        onSearchSubmitted(q)
                        state.submitSearch()
                    }
                },
                onClear = onClearSearchHistory,
            )
        }
        if (showFeeds) {
            DiscoverFeeds(
                recent = recent,
                savedSheets = savedSheets,
                onOpen = onOpen,
                onOpenSaved = onOpenSaved,
                onUnsaveSaved = onUnsaveSaved,
            )
        }
    }

    if (collapseChrome && !state.searchActive) {
        // 快捷入口、筛选、最近浏览是网格第一项，和封面同一条滚动。
        // 手指带动整页上移，滚回第一项时上面整块回来，不另做收起动画，避免和列表抢滚动。
        val placeholder: (@Composable () -> Unit)? = if (state.loading || state.sheets.isEmpty()) {
            {
                if (state.loading) {
                    LxGridSkeleton(Modifier.fillMaxWidth())
                } else {
                    Box(Modifier.fillMaxWidth().height(320.dp)) {
                        LxEmptyPane(
                            title = state.error ?: AppStrings.s(R.string.online_sheet_empty_list),
                            action = if (state.failed) {
                                {
                                    Button(onClick = { state.retry() }) {
                                        Text(AppStrings.s(R.string.online_retry))
                                    }
                                }
                            } else {
                                null
                            },
                        )
                    }
                }
            }
        } else {
            null
        }
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = { state.refresh() },
            modifier = modifier.fillMaxSize(),
        ) {
            SheetGrid(
                sheets = state.sheets,
                gridState = gridState,
                loadingMore = state.loadingMore,
                morePaused = state.morePaused,
                onOpen = onOpen,
                tag = "sheet-grid",
                header = {
                    Column(Modifier.fillMaxWidth().testTag("sheet-browse-header")) {
                        chromeHeader()
                        SonglistChrome(showFeeds = true)
                    }
                },
                placeholder = placeholder,
                modifier = Modifier.fillMaxSize(),
            )
        }
    } else {
        Column(modifier.fillMaxSize()) {
            if (collapseChrome) chromeHeader()
            SonglistChrome(showFeeds = false)
            PullToRefreshBox(
            isRefreshing = if (state.searchActive) state.searchRefreshing else state.refreshing,
            onRefresh = {
                if (state.searchActive) {
                    if (!state.searchRefreshing && !state.searchLoading) {
                        state.searchRefreshing = true
                        state.searchTick++
                    }
                } else {
                    state.refresh()
                }
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            Column(Modifier.fillMaxSize()) {
                if (!state.searchActive) {
                    DiscoverFeeds(
                        recent = recent,
                        savedSheets = savedSheets,
                        onOpen = onOpen,
                        onOpenSaved = onOpenSaved,
                        onUnsaveSaved = onUnsaveSaved,
                    )
                }
                when {
                    state.searchActive && state.searchLoading -> LxGridSkeleton(Modifier.weight(1f))
                    state.searchActive && state.searchSheets.isEmpty() -> LxEmptyPane(
                        title = when {
                            state.searchFailed -> state.searchError
                                ?: AppStrings.s(R.string.online_sheet_load_failed)
                            state.aggregateMode -> AppStrings.s(R.string.search_aggregate_empty)
                            else -> AppStrings.s(R.string.online_sheet_search_empty)
                        },
                        modifier = Modifier.weight(1f),
                        action = if (state.searchFailed) {
                            { Button(onClick = { state.searchTick++ }) { Text(AppStrings.s(R.string.online_retry)) } }
                        } else {
                            null
                        },
                    )
                    state.searchActive && displayedSearchSheets.isEmpty() -> LxEmptyPane(
                        title = if (state.aggregateMode) {
                            AppStrings.s(R.string.search_aggregate_empty)
                        } else {
                            AppStrings.s(R.string.online_sheet_search_empty)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    state.searchActive -> SheetGrid(
                        sheets = displayedSearchSheets,
                        gridState = searchGrid,
                        loadingMore = state.searchLoadingMore,
                        morePaused = state.searchMorePaused,
                        onOpen = onOpen,
                        tag = "sheet-search-grid",
                        modifier = Modifier.weight(1f),
                    )
                    // 骨架而不是整页转圈：加载完成时卡片原地出现，不出现「空 → 一堆」的跳动
                    state.loading -> LxGridSkeleton(Modifier.weight(1f))
                    state.sheets.isEmpty() -> LxEmptyPane(
                        title = state.error ?: AppStrings.s(R.string.online_sheet_empty_list),
                        // 请求失败/超时才给重试；「这一类真没歌单」不用假装能重试
                        modifier = Modifier.weight(1f),
                        action = if (state.failed) {
                            {
                                Button(onClick = { state.retry() }) {
                                    Text(AppStrings.s(R.string.online_retry))
                                }
                            }
                        } else {
                            null
                        },
                    )
                    else -> SheetGrid(
                        sheets = state.sheets,
                        gridState = gridState,
                        loadingMore = state.loadingMore,
                        morePaused = state.morePaused,
                        onOpen = onOpen,
                        tag = "sheet-grid",
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        }
    }
}

/**
 * 发现页的「最近浏览 / 收藏歌单」紧凑区。
 *
 * 旧版两块纵向堆叠，每块都有标题 + 68dp 封面卡片，展开时占掉约 200dp；
 * 现在合并成一块：顶部两个切换标签 + 收起/展开，展开时只显示当前标签的一排 48dp 小封面。
 * 收起后只剩一行标签，把首屏空间还给歌单网格。
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DiscoverFeeds(
    recent: List<OnlineSonglists.Sheet>,
    savedSheets: List<OnlineSonglists.Sheet>,
    onOpen: (OnlineSonglists.Sheet) -> Unit,
    onOpenSaved: (OnlineSonglists.Sheet) -> Unit,
    onUnsaveSaved: ((OnlineSonglists.Sheet) -> Unit)?,
) {
    if (recent.isEmpty() && savedSheets.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(true) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val activeTab = when {
        tab == 1 && savedSheets.isNotEmpty() -> 1
        recent.isNotEmpty() -> 0
        else -> 1
    }
    val items = if (activeTab == 1) savedSheets else recent
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 2.dp)
            .testTag(if (activeTab == 0) "sheet-recent" else "sheet-saved"),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .heightIn(min = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (recent.isNotEmpty()) {
                FeedTab(
                    label = stringResource(R.string.online_sheet_recent),
                    selected = activeTab == 0,
                    onClick = { tab = 0; expanded = true },
                )
            }
            if (savedSheets.isNotEmpty()) {
                FeedTab(
                    label = stringResource(R.string.online_sheet_saved_section),
                    selected = activeTab == 1,
                    onClick = { tab = 1; expanded = true },
                )
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .heightIn(min = 32.dp)
                    .clip(RoundedCornerShape(Radius.s))
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(if (expanded) R.string.collapse else R.string.expand),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
        }
        if (expanded) {
            LazyRow(
                state = rememberSmoothLazyListState(nestedPrefetchItemCount = 8),
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
            ) {
                items(items, key = { if (activeTab == 0) it.key else "saved:${it.key}" }) { sheet ->
                    val longPress = if (activeTab == 1 && onUnsaveSaved != null) {
                        ({ onUnsaveSaved.invoke(sheet) })
                    } else {
                        null
                    }
                    Column(
                        Modifier
                            .width(48.dp)
                            .clip(RoundedCornerShape(Radius.s))
                            .combinedClickable(
                                onClick = { if (activeTab == 1) onOpenSaved(sheet) else onOpen(sheet) },
                                onLongClick = longPress,
                            ),
                    ) {
                        LxCover(
                            url = sheet.cover,
                            cacheKey = sheet.key,
                            name = sheet.name,
                            targetPx = SHEET_COVER_PX,
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                            shape = RoundedCornerShape(Radius.s),
                            initialSize = 12.sp,
                        )
                        Text(
                            sheet.name,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 1.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FeedTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .heightIn(min = 32.dp)
            .clip(RoundedCornerShape(Radius.m))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerLow,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** 抵消网格左右留白，让整行项回到屏幕边缘。入口自己的 padding 才是边距。 */
private fun Modifier.bleedHorizontal(extra: Dp): Modifier = layout { measurable, constraints ->
    if (extra.value <= 0f) {
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    } else {
        val px = extra.roundToPx()
        val widened = (constraints.maxWidth.toLong() + px * 2)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
        val placeable = measurable.measure(
            constraints.copy(maxWidth = widened),
        )
        layout(constraints.maxWidth, placeable.height) { placeable.place(-px, 0) }
    }
}

@Composable
private fun SheetGrid(
    sheets: List<OnlineSonglists.Sheet>,
    gridState: LazyGridState,
    loadingMore: Boolean,
    morePaused: Boolean,
    onOpen: (OnlineSonglists.Sheet) -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
    /** 手机歌单页：快捷入口和筛选。网格左右留白，这一项再铺满整行。 */
    header: (@Composable () -> Unit)? = null,
    /** 加载中或空列表时占住网格，避免把上面的入口拆出滚动。 */
    placeholder: (@Composable () -> Unit)? = null,
) {
    val withHeader = header != null
    Box(modifier) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        state = gridState,
        modifier = Modifier
            .fillMaxSize()
            .then(if (withHeader) Modifier else Modifier.padding(horizontal = 12.dp))
            .testTag(tag),
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
        contentPadding = if (withHeader) {
            PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp)
        } else {
            PaddingValues(top = 4.dp, bottom = 24.dp)
        },
    ) {
        if (header != null) {
            item(
                key = "sheet-browse-header",
                span = { GridItemSpan(maxLineSpan) },
                contentType = "header",
            ) {
                // 网格给封面留了左右 12dp。入口自己有边距，铺回整行才和原来对齐。
                Box(Modifier.bleedHorizontal(12.dp)) { header() }
            }
        }
        if (placeholder != null) {
            item(
                key = "sheet-grid-placeholder",
                span = { GridItemSpan(maxLineSpan) },
                contentType = "placeholder",
            ) {
                Box(Modifier.bleedHorizontal(if (withHeader) 12.dp else 0.dp)) { placeholder() }
            }
        } else {
            itemsIndexed(
                sheets,
                key = { _, sheet -> sheet.key },
                contentType = { _, _ -> "sheet" },
            ) { index, sheet ->
                Box(Modifier.animateItem()) {
                    SheetCard(sheet, index, onClick = { onOpen(sheet) })
                }
            }
            if (loadingMore) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        AppProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                }
            }
        }
    }
    if (morePaused && !loadingMore && placeholder == null) {
        Text(
            stringResource(R.string.online_more_failed),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp)
                .clip(RoundedCornerShape(Radius.m))
                .background(MaterialTheme.colorScheme.errorContainer)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
    }
}

/** 歌单卡片：封面 + 两行标题 + 作者/播放量。封面取不到就是首字渐变，不留空洞。 */
@Composable
private fun SheetCard(sheet: OnlineSonglists.Sheet, index: Int, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(Radius.m))
            .clickable(onClick = onClick),
    ) {
        LxCover(
            url = sheet.cover,
            cacheKey = sheet.key,
            name = sheet.name,
            targetPx = SHEET_COVER_PX,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
            shape = RoundedCornerShape(Radius.m),
            initialSize = 30.sp,
            // 首屏卡片错峰 45ms：同一帧不再排 10 个请求，滑起来更顺
            staggerMs = (index % 6) * 45L,
        )
        Text(
            sheet.name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp, start = 2.dp, end = 2.dp),
        )
        Text(
            listOf(
                sheet.author,
                if (sheet.total > 0) stringResource(R.string.online_sheet_song_count, sheet.total) else "",
                sheet.playCount,
            ).filter { it.isNotBlank() }.joinToString(" · "),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp, start = 2.dp, end = 2.dp),
        )
    }
}

/**
 * 歌单详情：头部信息 + 歌单内歌曲。
 *
 * 「收进我的列表」写的是**本地 Playlist**（`playlists` / `playlist_songs`），
 * 与收藏是两回事：收藏是单曲标记，这里是把整个歌单攒成一份自己的列表。
 */
@Composable
internal fun SheetDetailPane(
    sheet: OnlineSonglists.Sheet,
    tracks: List<OnlineTrack>,
    loading: Boolean,
    error: String?,
    saving: Boolean,
    /** 已经收进：可以更新（完整同步）或取消收进，不再把按钮禁用 */
    saved: Boolean = false,
    /** 曲目没有取全（例如网易云补齐部分批次失败），提示可下拉刷新 */
    partial: Boolean = false,
    /** 下拉刷新中；保留旧曲目时不切骨架 */
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    /** 保存时已收集到的曲目数（大歌单全量收集进度） */
    savingCollected: Int = 0,
    /** 平台给的真实首数；还没取到时用已加载数量 */
    songTotal: Int = 0,
    loadingMore: Boolean = false,
    hasMore: Boolean = false,
    morePaused: Boolean = false,
    favoriteKeys: Set<String> = emptySet(),
    /** 由 `OnlinePage` 顶层持有：返回列表再进来时停在上次看的那一首 */
    listState: LazyListState = rememberSmoothLazyListState(),
    scrollGen: Int = 0,
    scrolledGen: Int = 0,
    onScrolled: (Int) -> Unit = {},
    onPlay: (List<OnlineTrack>, Int) -> Unit,
    onFavorite: (OnlineTrack) -> Unit,
    onPlayNext: (OnlineTrack) -> Unit = {},
    onAddToPlaylist: (OnlineTrack) -> Unit = {},
    onBatchFavorite: (List<OnlineTrack>) -> Unit = {},
    onBatchAdd: (List<OnlineTrack>) -> Unit = {},
    onNearEnd: () -> Unit = {},
    onResumeAuto: () -> Unit = {},
    /** 详情取数失败时的重试：空态从「只显示一行字」变成可重试 */
    onRetry: () -> Unit = {},
    onSaveToList: () -> Unit,
    onUnsave: () -> Unit = {},
    /** 订阅（只存元信息与快照，不写曲库），与转存列表相互独立 */
    subscribed: Boolean = false,
    savingSub: Boolean = false,
    subCollected: Int = 0,
    onToggleSubscribe: () -> Unit = {},
    /** 当前展示的是本地订阅快照（离线兜底） */
    offlineSnapshot: Boolean = false,
    /** 打开整单离线下载面板 */
    onOpenDownload: (() -> Unit)? = null,
    /** 已离线可用的曲目数 */
    offlineCount: Int = 0,
    /** 已离线曲目键（给每行打标记） */
    offlineKeys: Set<String> = emptySet(),
    /** 当前播放曲目 stableKey，供「定位当前」 */
    currentKey: String? = null,
    onBatchQueue: ((List<OnlineTrack>) -> Unit)? = null,
    onBatchNext: ((List<OnlineTrack>) -> Unit)? = null,
    onBatchDownload: ((List<OnlineTrack>) -> Unit)? = null,
    onBatchRemoveOffline: ((List<OnlineTrack>) -> Unit)? = null,
    onReplace: ((OnlineTrack) -> Unit)? = null,
    similarSheets: List<OnlineSonglists.Sheet> = emptyList(),
    similarLoading: Boolean = false,
    onOpenSimilar: ((OnlineSonglists.Sheet) -> Unit)? = null,
    lastCheckedAt: Long = 0L,
    lastSyncAt: Long = 0L,
    /** 当前歌单所属平台的可用音源（ownerId → 名称）；空 = 还没导入任何音源 */
    sourceOptions: List<Pair<String, String>> = emptyList(),
    /** 该平台当前手选的音源 ownerId；null = 自动（按音源顺序） */
    selectedSourceOwner: String? = null,
    /** 就地切换当前平台使用的音源 */
    onChooseSource: ((ownerId: String?) -> Unit)? = null,
    /** 顶栏「更多」菜单共享的工具状态（搜索 / 多选 / 排序 / 分组） */
    toolState: OnlineListToolState? = null,
) {
    var descExpanded by remember(sheet.key, sheet.desc) { mutableStateOf(false) }
    var descOverflow by remember(sheet.key, sheet.desc) { mutableStateOf(false) }
    val count = maxOf(songTotal, sheet.total, tracks.size)
    val vipCount = tracks.count { it.vip }
    OnlineTrackDetail(
        tracks = tracks,
        loading = loading,
        error = error,
        loadingMore = loadingMore,
        hasMore = hasMore,
        morePaused = morePaused,
        listState = listState,
        scrollGen = scrollGen,
        scrolledGen = scrolledGen,
        onScrolled = onScrolled,
        onRetry = onRetry,
        onNearEnd = onNearEnd,
        onResumeAuto = onResumeAuto,
        refreshing = refreshing,
        onRefresh = onRefresh,
        favoriteKeys = favoriteKeys,
        onPlay = onPlay,
        onFavorite = onFavorite,
        onPlayNext = onPlayNext,
        onAddToPlaylist = onAddToPlaylist,
        onBatchFavorite = onBatchFavorite,
        onBatchAdd = onBatchAdd,
        currentKey = currentKey,
        offlineKeys = offlineKeys,
        onBatchQueue = onBatchQueue,
        onBatchNext = onBatchNext,
        onBatchDownload = onBatchDownload,
        onBatchRemoveOffline = onBatchRemoveOffline,
        onDownloadAll = onOpenDownload,
        onReplace = onReplace,
        toolState = toolState,
        header = {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(Radius.l),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(12.dp).testTag("sheet-actions")) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SheetCoverLarge(sheet)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                sheet.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                listOf(
                                    sheet.author,
                                    AppStrings.s(R.string.online_sheet_song_count, count),
                                    sheet.playCount,
                                ).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val metaLine = buildList {
                                if (sheet.playCount.isNotBlank()) {
                                    add(AppStrings.s(R.string.online_detail_views, sheet.playCount))
                                }
                                if (sheet.updateTimeMs > 0L) {
                                    add(AppStrings.s(R.string.online_detail_updated, formatOnlineTime(sheet.updateTimeMs)))
                                }
                                if (saved) add(AppStrings.s(R.string.online_detail_saved_label))
                                if (count > tracks.size && !hasMore && tracks.isNotEmpty()) {
                                    add(AppStrings.s(R.string.online_detail_loaded_count, tracks.size, count))
                                }
                                if (lastSyncAt > 0L) {
                                    add(AppStrings.s(R.string.sub_last_sync, formatOnlineTime(lastSyncAt)))
                                }
                                if (lastCheckedAt > 0L) {
                                    add(AppStrings.s(R.string.sub_last_checked, formatOnlineTime(lastCheckedAt)))
                                }
                            }
                            if (sheet.tags.isNotEmpty()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    sheet.tags.take(8).joinToString(" ") { "#$it" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (metaLine.isNotEmpty()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    metaLine.joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    // 操作放在封面下面的整行。挤在封面右侧时，「取消收进」会被拆成两行。
                    Spacer(Modifier.height(8.dp))
                    SheetHeaderActions(
                        canPlay = tracks.isNotEmpty(),
                        saved = saved,
                        saving = saving,
                        savingCollected = savingCollected,
                        onPlay = { playVisible() },
                        onShuffle = { playShuffled() },
                        onSave = onSaveToList,
                        onUnsave = onUnsave,
                        subscribed = subscribed,
                        savingSub = savingSub,
                        subCollected = subCollected,
                        onToggleSubscribe = onToggleSubscribe,
                        onOpenDownload = onOpenDownload,
                        offlineCount = offlineCount,
                    )
                    if (onChooseSource != null || sourceOptions.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        InlineSourcePicker(
                            options = sourceOptions,
                            selected = selectedSourceOwner,
                            onChoose = { ownerId -> onChooseSource?.invoke(ownerId) },
                        )
                    }
                    if (offlineSnapshot) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.sub_snapshot_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (partial) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.online_sheet_partial),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (vipCount > 0) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.online_detail_missing_hint, vipCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (onOpenSimilar != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.online_detail_similar),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(4.dp))
                        when {
                            similarLoading -> Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(vertical = 4.dp),
                            ) {
                                AppProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    stringResource(R.string.online_detail_replace_searching),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            similarSheets.isEmpty() -> Text(
                                stringResource(R.string.online_detail_similar_empty),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            else -> LazyRow(
                                state = rememberSmoothLazyListState(nestedPrefetchItemCount = 8),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(similarSheets, key = { it.key }) { item ->
                                    Column(
                                        Modifier
                                            .width(96.dp)
                                            .clip(RoundedCornerShape(Radius.m))
                                            .clickable { onOpenSimilar(item) },
                                    ) {
                                        LxCover(
                                            url = item.cover,
                                            cacheKey = item.key,
                                            name = item.name,
                                            targetPx = 160,
                                            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                                            shape = RoundedCornerShape(Radius.m),
                                        )
                                        Text(
                                            item.name,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(top = 2.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (sheet.desc.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            sheet.desc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (descExpanded) Int.MAX_VALUE else 3,
                            overflow = TextOverflow.Ellipsis,
                            onTextLayout = { layout ->
                                // 展开后不要用「已经不再溢出」把按钮收掉，否则没法再点收起。
                                if (!descExpanded) descOverflow = layout.hasVisualOverflow
                            },
                        )
                        if (descOverflow) {
                            TextButton(onClick = { descExpanded = !descExpanded }) {
                                Text(
                                    stringResource(
                                        if (descExpanded) R.string.online_desc_collapse else R.string.online_desc_expand,
                                    ),
                                )
                            }
                        }
                    }
                    // 列表工具已收进顶栏「更多」菜单，卡片内不再留工具行。
                }
            }
        },
    )
}


/**
 * 歌单筛选一行：歌源下拉、分类下拉、搜索、排序。
 *
 * 不用 [LxFilterChip]：它有 48dp 的最小可点宽度，五个排序钮再加两个下拉和搜索
 * 在 360dp 手机上放不下一行。这里用同一套圆角、描边和 `secondaryContainer` 选中底，
 * 宽度按文字收缩。分类名超过上限就省略，不把这一行挤到下一行。
 * 歌源多、排序多时改用更紧的内边距，仍然保持一行。
 */
@Composable
private fun SonglistFilterBar(
    sources: List<String>,
    sourceNames: Map<String, String>,
    source: String,
    onSource: (String) -> Unit,
    categoryLabel: String?,
    categorySelected: Boolean,
    onCategory: () -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    onSubmitSearch: () -> Unit,
    onClearSearch: () -> Unit,
    sorts: List<OnlineSonglists.Sort>,
    sort: OnlineSonglists.Sort,
    onSort: (OnlineSonglists.Sort) -> Unit,
) {
    var sourceOpen by remember { mutableStateOf(false) }
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val labelStyle = MaterialTheme.typography.labelMedium
    val smallStyle = MaterialTheme.typography.labelSmall
    val sourceLabel = sheetSourceLabel(source, sourceNames)
    val sortLabels = sorts.map { stringResource(it.labelRes()) }

    fun textPx(text: String, style: TextStyle): Int = textMeasurer.measure(
        text = text,
        style = style,
        overflow = TextOverflow.Clip,
        softWrap = false,
        maxLines = 1,
    ).size.width

    fun px(value: Dp): Int = with(density) { value.roundToPx() }

    fun chipPx(text: String, style: TextStyle, pad: Dp, labelMax: Dp, chevron: Boolean): Int {
        val capped = textPx(text, style).coerceAtMost(px(labelMax))
        val extra = if (chevron) px(SheetChevronSize + SheetChevronGap) else 0
        return capped + px(pad) * 2 + extra
    }

    fun needed(metrics: SheetFilterMetrics): Int {
        val sortStyle = if (metrics.compactSort) smallStyle else labelStyle
        val sourcePx = chipPx(sourceLabel, labelStyle, metrics.dropdownPad, metrics.sourceLabelMax, true)
        val categoryPx = if (categoryLabel == null) {
            0
        } else {
            chipPx(categoryLabel, labelStyle, metrics.dropdownPad, metrics.categoryLabelMax, true)
        }
        val sortPx = if (sortLabels.isEmpty()) {
            0
        } else {
            sortLabels.sumOf { textPx(it, sortStyle) + px(metrics.sortPad) * 2 } +
                px(metrics.gap) * (sortLabels.size - 1)
        }
        val pieces = 2 + (if (categoryLabel != null) 1 else 0) + (if (sortLabels.isNotEmpty()) 1 else 0)
        return sourcePx + categoryPx + sortPx + px(metrics.searchReserve) +
            px(metrics.gap) * (pieces - 1) + pieces * 2
    }

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .testTag("sheet-filters"),
    ) {
        val metrics = listOf(SheetFilterComfort, SheetFilterTight, SheetFilterPacked)
            .firstOrNull { needed(it) <= px(maxWidth) }
            ?: SheetFilterPacked
        val sortStyle = if (metrics.compactSort) smallStyle else labelStyle
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(metrics.gap),
        ) {
            Box {
                SheetChoiceChip(
                    label = sourceLabel,
                    picked = true,
                    onClick = { sourceOpen = !sourceOpen },
                    showChevron = true,
                    chevronUp = sourceOpen,
                    horizontalPadding = metrics.dropdownPad,
                    labelMax = metrics.sourceLabelMax,
                    modifier = Modifier.testTag("sheet-source"),
                )
                AppMenu(
                    expanded = sourceOpen,
                    onDismissRequest = { sourceOpen = false },
                    shape = RoundedCornerShape(Radius.m),
                    containerColor = MaterialTheme.colorScheme.surface,
                ) {
                    sources.forEach { id ->
                        val label = sheetSourceLabel(id, sourceNames)
                        val current = id == source
                        DropdownMenuItem(
                            text = {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (current) FontWeight.Medium else FontWeight.Normal,
                                    color = if (current) MaterialTheme.colorScheme.onSecondaryContainer
                                    else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailingIcon = if (current) {
                                {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = stringResource(R.string.selected),
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                }
                            } else {
                                null
                            },
                            modifier = Modifier
                                .testTag("sheet-source-item-$id")
                                .then(
                                    if (current) {
                                        Modifier.background(MaterialTheme.colorScheme.secondaryContainer)
                                    } else {
                                        Modifier
                                    },
                                ),
                            onClick = {
                                sourceOpen = false
                                onSource(id)
                            },
                        )
                    }
                }
            }
            if (categoryLabel != null) {
                SheetChoiceChip(
                    label = categoryLabel,
                    picked = categorySelected,
                    onClick = onCategory,
                    showChevron = true,
                    horizontalPadding = metrics.dropdownPad,
                    labelMax = metrics.categoryLabelMax,
                    modifier = Modifier.testTag("sheet-category"),
                )
            }
            SheetSearchField(
                query = query,
                onQuery = onQuery,
                onSubmit = onSubmitSearch,
                onClear = onClearSearch,
                modifier = Modifier.weight(1f),
            )
            if (sorts.isNotEmpty()) {
                Row(
                    Modifier.testTag("sheet-sorts"),
                    horizontalArrangement = Arrangement.spacedBy(metrics.gap),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    sorts.forEachIndexed { index, opt ->
                        SheetChoiceChip(
                            label = sortLabels[index],
                            picked = sort == opt,
                            onClick = { onSort(opt) },
                            horizontalPadding = metrics.sortPad,
                            textStyle = sortStyle,
                        )
                    }
                }
            }
        }
    }
}

private data class SheetFilterMetrics(
    val dropdownPad: Dp,
    val sortPad: Dp,
    val gap: Dp,
    val sourceLabelMax: Dp,
    val categoryLabelMax: Dp,
    val searchReserve: Dp,
    val compactSort: Boolean,
)

/** 酷我这种两项排序：芯片按文字留白，搜索吃掉剩余宽度。 */
private val SheetFilterComfort = SheetFilterMetrics(
    dropdownPad = 10.dp,
    sortPad = 10.dp,
    gap = 6.dp,
    sourceLabelMax = 72.dp,
    categoryLabelMax = 96.dp,
    searchReserve = 72.dp,
    compactSort = false,
)

/** 酷狗五项排序：收紧内边距，分类名更早省略，搜索仍留得下图标。 */
private val SheetFilterTight = SheetFilterMetrics(
    dropdownPad = 6.dp,
    sortPad = 4.dp,
    gap = 4.dp,
    sourceLabelMax = 48.dp,
    categoryLabelMax = 40.dp,
    searchReserve = 36.dp,
    compactSort = true,
)

/** 更窄的屏或更长的平台名。再紧也保持一行，不换行。 */
private val SheetFilterPacked = SheetFilterMetrics(
    dropdownPad = 4.dp,
    sortPad = 2.dp,
    gap = 2.dp,
    sourceLabelMax = 40.dp,
    categoryLabelMax = 28.dp,
    searchReserve = 28.dp,
    compactSort = true,
)

private val SheetFilterHeight = 36.dp
private val SheetChevronSize = 16.dp
private val SheetChevronGap = 2.dp

/** 平台短名。与原先芯片一致：去掉「音乐」后缀。 */
private fun sheetSourceLabel(id: String, names: Map<String, String>): String =
    names[id]?.removeSuffix("音乐") ?: id

@Composable
private fun SheetChoiceChip(
    label: String,
    picked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showChevron: Boolean = false,
    chevronUp: Boolean = false,
    horizontalPadding: Dp = 10.dp,
    labelMax: Dp = Dp.Unspecified,
    textStyle: TextStyle = MaterialTheme.typography.labelMedium,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(Radius.s)
    // 下拉（带箭头）始终是中性灰底；只有排序项的选中态用黑/白反色。
    val inverted = picked && !showChevron
    val bg = if (inverted) scheme.inverseSurface else scheme.surfaceContainerHigh
    val fg = if (inverted) scheme.inverseOnSurface else scheme.onSurface
    val rotation = animateFloatAsState(
        targetValue = if (chevronUp) 180f else 0f,
        animationSpec = motionSpec<Float>(Duration.fastMs, AppVisual.Motion.EaseInOut),
        label = "sheetChevron",
    )
    Row(
        modifier
            .height(SheetFilterHeight)
            .clip(shape)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = horizontalPadding)
            .semantics { selected = picked },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            modifier = Modifier.widthIn(max = labelMax),
            style = textStyle,
            color = fg,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
        if (showChevron) {
            Spacer(Modifier.width(SheetChevronGap))
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = fg,
                modifier = Modifier
                    .size(SheetChevronSize)
                    .graphicsLayer { rotationZ = rotation.value },
            )
        }
    }
}

/** 歌单搜索历史一行。点历史直接提交搜索；右侧可清空。 */
@Composable
private fun SonglistSearchHistory(
    history: List<String>,
    onPick: (String) -> Unit,
    onClear: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .testTag("sheet-search-history"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LazyRow(
            state = rememberSmoothLazyListState(nestedPrefetchItemCount = 8),
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(history, key = { it }) { q ->
                SheetChoiceChip(label = q, picked = false, onClick = { onPick(q) })
            }
        }
        TextButton(
            onClick = onClear,
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
        ) {
            Text(
                stringResource(R.string.online_sheet_history_clear),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * 歌单搜索条。和同一行的下拉、排序同高。
 * 默认输入框有 56dp 最小高度，叠在筛选下面会把网格顶出首屏。
 */
@Composable
private fun SheetSearchField(
    query: String,
    onQuery: (String) -> Unit,
    onSubmit: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(Radius.s)
    val scheme = MaterialTheme.colorScheme
    val textStyle = MaterialTheme.typography.bodySmall
    BasicTextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        textStyle = textStyle.copy(color = scheme.onSurface),
        cursorBrush = SolidColor(scheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
        modifier = modifier
            .fillMaxWidth()
            .height(SheetFilterHeight)
            .clip(shape)
            .background(scheme.surfaceContainerHigh)
            .padding(horizontal = 8.dp)
            .testTag("sheet-search"),
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    AppIcons.Search,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(4.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            stringResource(R.string.online_sheet_search_hint),
                            style = textStyle,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
                if (query.isNotEmpty()) {
                    Box(
                        Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onClear),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.cd_close_search),
                            modifier = Modifier.size(14.dp),
                            tint = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
    )
}

/** 详情头部操作。整行排开，单个按钮的字不许折行。 */
@Composable
private fun SheetHeaderActions(
    canPlay: Boolean,
    saved: Boolean,
    saving: Boolean,
    savingCollected: Int = 0,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onSave: () -> Unit,
    onUnsave: () -> Unit,
    subscribed: Boolean = false,
    savingSub: Boolean = false,
    subCollected: Int = 0,
    onToggleSubscribe: () -> Unit = {},
    onOpenDownload: (() -> Unit)? = null,
    offlineCount: Int = 0,
) {
    val pad = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
    Column(Modifier.fillMaxWidth()) {
    // 第一行：播放类。随机播放从旧的「工具行」挪到播放全部旁边 —— 两者都是「开始听这份列表」，
    // 顺手排在一起；排序 / 分组 / 定位留在列表工具区（卡片底部，紧贴曲目）。
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        TextButton(
            onClick = onPlay,
            enabled = canPlay,
            contentPadding = pad,
        ) { ActionLabel(stringResource(R.string.play_all)) }
        TextButton(
            onClick = onShuffle,
            enabled = canPlay,
            contentPadding = pad,
        ) { ActionLabel(stringResource(R.string.online_detail_shuffle)) }
        if (offlineCount > 0) {
            Spacer(Modifier.weight(1f))
            Text(
                stringResource(R.string.dl_offline_count, offlineCount),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                modifier = Modifier.padding(end = 4.dp),
            )
        }
    }
    // 第二行：收进我的列表 / 订阅 / 下载
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (saved) {
            TextButton(onClick = onSave, enabled = !saving, contentPadding = pad) {
                ActionLabel(stringResource(R.string.online_sheet_update))
            }
            TextButton(onClick = onUnsave, enabled = !saving, contentPadding = pad) {
                ActionLabel(stringResource(R.string.online_sheet_unsave))
            }
        } else {
            Button(
                onClick = onSave,
                enabled = !saving && canPlay,
                shape = RoundedCornerShape(Radius.m),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                if (saving) {
                    AppProgressIndicator(
                        Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(6.dp))
                }
                ActionLabel(
                    if (saving) {
                        if (savingCollected > 0) AppStrings.s(R.string.online_saving_progress, savingCollected)
                        else AppStrings.s(R.string.online_saving)
                    } else {
                        stringResource(R.string.online_save_to_list)
                    },
                )
            }
        }
        TextButton(
            onClick = onToggleSubscribe,
            enabled = !savingSub && (subscribed || canPlay),
            contentPadding = pad,
        ) {
            ActionLabel(
                when {
                    subscribed -> stringResource(R.string.sub_subscribed_label)
                    savingSub && subCollected > 0 -> AppStrings.s(R.string.sub_collecting, subCollected)
                    savingSub -> stringResource(R.string.sub_subscribing)
                    else -> stringResource(R.string.sub_subscribe)
                },
            )
        }
        if (onOpenDownload != null) {
            TextButton(
                onClick = onOpenDownload,
                enabled = canPlay,
                contentPadding = pad,
            ) { ActionLabel(stringResource(R.string.dl_open)) }
        }
    }
    }
}

@Composable
private fun ActionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
    )
}

@Composable
private fun SheetCoverLarge(sheet: OnlineSonglists.Sheet) {
    LxCover(
        url = sheet.cover,
        cacheKey = sheet.key,
        name = sheet.name,
        targetPx = SHEET_COVER_LARGE_PX,
        modifier = Modifier.size(96.dp),
        shape = RoundedCornerShape(Radius.m),
        initialSize = 30.sp,
    )
}

/**
 * 分类 / 歌单列表的单次等待上限。比 OkHttp 自身的 readTimeout(20s) 短，
 * 先让界面落到「失败了，点重试」而不是干等转圈。
 */
private const val TAGS_TIMEOUT_MS = 10_000L
private const val LIST_TIMEOUT_MS = 12_000L

/** 150dp 卡片在 xxhdpi 上约 450px；取 320 兼顾清晰度与内存 */
private const val SHEET_COVER_PX = 320

/** 详情头部 96dp → 约 290px，与列表同档，避免二次解码 */
private const val SHEET_COVER_LARGE_PX = 320

/**
 * 歌单分类选择器（底部弹层）。
 *
 * 为什么从「就地展开」改成弹层：酷我的标签有 40+ 个，展开后整块面板能占掉大半个
 * 屏幕，下面的歌单网格被挤到只剩一条（2026-12-08 真机反馈）。弹层里限高内滚，
 * 页面上筛选永远只占一行（歌源下拉、分类、搜索、排序），歌单看得见。
 *
 * 选择即生效并收起 —— 分类是单选，选完没有「确定」这一步的必要。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CategoryPickerSheet(
    groups: List<OnlineSonglists.TagGroup>,
    groupIndex: Int,
    tagId: String,
    /** 该平台有没有「全部/推荐」档；咪咕没有（tagId 空会被接口拒绝），不给它这个死入口 */
    supportsAll: Boolean,
    sorts: List<OnlineSonglists.Sort>,
    sort: OnlineSonglists.Sort,
    onPickTag: (Int, String) -> Unit,
    onPickSort: (OnlineSonglists.Sort) -> Unit,
    onDismiss: () -> Unit,
) {
    AppSheet(onDismissRequest = onDismiss, containerColor = glassContainerColor()) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = sheetMaxHeight())
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Text(
                stringResource(R.string.online_categories_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(Spacing.m))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                verticalArrangement = Arrangement.spacedBy(Spacing.s),
            ) {
                // 「全部」= 无分类推荐档；酷我 / QQ 的排序只在这一档生效，必须可达。
                // 咪咕的服务端不接受空分类，这一档它没有，就别放。
                if (supportsAll) {
                    LxFilterChip(
                        selected = tagId.isBlank(),
                        onClick = { onPickTag(0, "") },
                        label = { Text(stringResource(R.string.online_sort_all), style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }
            groups.forEachIndexed { index, group ->
                Spacer(Modifier.height(Spacing.m))
                LxSectionTitle(group.name)
                Spacer(Modifier.height(Spacing.s))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                    verticalArrangement = Arrangement.spacedBy(Spacing.s),
                ) {
                    group.tags.forEach { tag ->
                        LxFilterChip(
                            selected = index == groupIndex && tag.id == tagId,
                            onClick = { onPickTag(index, tag.id) },
                            label = { Text(tag.name, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
            }
            if (sorts.isNotEmpty()) {
                Spacer(Modifier.height(Spacing.l))
                LxSectionTitle(stringResource(R.string.online_sort_title))
                Spacer(Modifier.height(Spacing.s))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                    verticalArrangement = Arrangement.spacedBy(Spacing.s),
                ) {
                    sorts.forEach { opt ->
                        LxFilterChip(
                            selected = opt == sort,
                            onClick = { onPickSort(opt) },
                            label = {
                                Text(stringResource(opt.labelRes()), style = MaterialTheme.typography.labelMedium)
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(Spacing.l))
        }
    }
}
