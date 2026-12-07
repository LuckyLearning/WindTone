package com.luckylearning.windtone.ui

import androidx.compose.foundation.ExperimentalFoundationApi

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed as listItemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.online.BuiltInSearch
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.Radius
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
internal class SonglistUiState {
    var source by mutableStateOf(OnlineSonglists.SOURCES.first())
    var groups by mutableStateOf<List<OnlineSonglists.TagGroup>>(emptyList())
    var groupIndex by mutableIntStateOf(0)
    /**
     * 类别区是否展开。默认折叠：只显示当前类别标题 + 该组标签，保证歌单列表还在屏内；
     * 展开后按类别纵向列出全部标题 + 各自标签、组间分隔线，限高内部滚动。
     */
    var categoriesExpanded by mutableStateOf(false)
    /** 空字符串 = 「全部/推荐」档：无分类，酷我/QQ 排序只在这一档生效 */
    var tagId by mutableStateOf("")
    /** 当前排序。切平台时回退到该平台默认；选了具体分类时酷我/QQ 回退到默认 */
    var sort by mutableStateOf(OnlineSonglists.defaultSort(OnlineSonglists.SOURCES.first()))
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

    /**
     * 缓存键：默认排序沿用旧格式 `平台|分类`，非默认排序追一段 `|SORT`。
     * 这样切排序会让 effect 重跑去拉新数据，同时不动已有测试里对默认键的断言。
     */
    fun buildKey(source: String, tagId: String, sort: OnlineSonglists.Sort): String =
        if (sort == OnlineSonglists.defaultSort(source)) "$source|$tagId"
        else "$source|$tagId|${sort.name}"

    /** 清掉「已加载」标记并重来一次；分类缓存命中时不会再打网络 */
    fun retry() {
        tagId = ""
        sort = OnlineSonglists.defaultSort(source)
        groups = emptyList()
        tagsLoadedFor = null
        loadedKey = null
        scrolledKey = null
        failed = false
        error = null
        retryTick++
    }
}

/**
 * 歌单分类 / 列表的取数入口。默认就是 [OnlineSonglists]；
 * 测试可以换一份不碰网络的实现，用来钉「骨架会不会一直停着」。
 */
/** 歌单网格滚到尾部时的快照。放进 [snapshotFlow]，避免在里面改状态。 */
private data class ScrollTail(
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
 */
@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalLayoutApi::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)
@Composable
internal fun SonglistPane(
    state: SonglistUiState,
    gridState: LazyGridState,
    /** 接口动态探测出的歌单平台；不再写死四家 */
    sources: List<String> = OnlineSonglists.SOURCES,
    sourceNames: Map<String, String> = BuiltInSearch.SOURCE_NAMES,
    onOpen: (OnlineSonglists.Sheet) -> Unit,
    gateway: SonglistGateway = SonglistGateway.Default,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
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
        // 先把上一家平台的东西清干净。tagId 若留着，下面那个 effect 会拿着
        // 「新平台 + 旧平台的 tag」发一次注定失败的请求，白等十几秒。
        state.tagId = ""
        // 换平台回退到该平台默认排序（酷我=最新，其余=推荐）
        state.sort = OnlineSonglists.defaultSort(state.source)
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
            state.error = AppStrings.s(R.string.online_sheet_load_failed)
            state.loading = false
            return@LaunchedEffect
        }
        state.groups = groups
        state.tagsLoadedFor = state.source

        val first = groups.firstOrNull()?.tags?.firstOrNull()?.id
        if (first != null) {
            // 赋值即触发下面那个 effect 去拉第一页，避免这里再写一份请求
            state.tagId = first
            return@LaunchedEffect
        }

        // 该平台没有分类（或分类接口挂了）：不传 tagId 也有一批默认歌单
        try {
            val r = withTimeoutOrNull(LIST_TIMEOUT_MS) {
                gateway.list(state.source, "", 1, state.sort)
            }
            if (r == null || r.error != null) {
                state.failed = true
                state.error = AppStrings.s(R.string.online_sheet_load_failed)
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
        if (state.loadedKey == key) return@LaunchedEffect
        state.loading = true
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
                state.failed = true
                state.error = AppStrings.s(R.string.online_sheet_load_failed)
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
        }
    }

    fun loadMore() {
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
            ScrollTail(last, total, state.loading, state.loadingMore, state.morePaused, state.hasMore)
        }.collect { tail ->
            if (tail.paused) {
                if (pausedAt == Int.MIN_VALUE) pausedAt = tail.last
                else if (tail.last != pausedAt && tail.last >= 0) {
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

    // 网格已经画出来之后才滚回顶部。同一档回来（scrolledKey 还在）不再滚，保留位置。
    LaunchedEffect(state.loadedKey, state.loading) {
        val key = state.loadedKey ?: return@LaunchedEffect
        if (state.loading || key == state.scrolledKey) return@LaunchedEffect
        if (state.sheets.isNotEmpty()) gridState.scrollToItem(0)
        state.scrolledKey = key
    }

    Column(modifier.fillMaxSize()) {
        // 平台 / 分组 / 标签三层筛选收在同一块浅色面板里，避免三排 chip 直接贴在内容上
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                items(sources) { id ->
                    LxFilterChip(
                        selected = state.source == id,
                        onClick = { if (state.source != id) state.source = id },
                        label = {
                            Text(
                                sourceNames[id]?.removeSuffix("音乐") ?: id,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        },
                    )
                }
            }

            if (state.groups.isNotEmpty()) {
                // 类别区：整块走洛雪模式的 LxCard（16dp 圆角 / surfaceContainerLow），
                // 折叠态只剩一行入口，不露「全部」和任何分组标题、标签；
                // 展开态按组纵向铺开，标题带主色竖条、组间分隔线、标签自动折行且限高内滚。
                // 标签 chip 的点击逻辑两态共用，抽成局部函数避免两份漂移。
                fun selectTag(index: Int, tagId: String) {
                    state.groupIndex = index
                    if (state.tagId != tagId) {
                        state.tagId = tagId
                        // 酷我/QQ 换到具体分类后排序参数失效，回退默认并让排序行消失
                        if (tagId.isNotBlank() && OnlineSonglists.sortNeedsNoTag(state.source)) {
                            state.sort = OnlineSonglists.defaultSort(state.source)
                        }
                    }
                }

                val selectedName = state.groups.getOrNull(state.groupIndex)?.tags
                    ?.firstOrNull { it.id == state.tagId }?.name
                val arrowRotation by animateFloatAsState(
                    targetValue = if (state.categoriesExpanded) 180f else 0f,
                    animationSpec = tween(
                        durationMillis = AppVisual.Motion.FastMs,
                        easing = AppVisual.Motion.Ease,
                    ),
                )
                val expandLabel = if (state.categoriesExpanded)
                    stringResource(R.string.online_categories_collapse)
                else stringResource(R.string.online_categories_expand)

                LxCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { state.categoriesExpanded = !state.categoriesExpanded },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(width = 3.dp, height = 16.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.online_categories_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        // 折叠态保留「当前选了哪个标签」的轻提示；无名时不显示「全部」/组名
                        if (!state.categoriesExpanded && !selectedName.isNullOrBlank()) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                selectedName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(Radius.pill))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Text(
                            expandLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.Filled.KeyboardArrowDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .size(18.dp)
                                .graphicsLayer { rotationZ = arrowRotation },
                        )
                    }

                    if (state.categoriesExpanded) {
                        HorizontalDivider(
                            Modifier.padding(vertical = 8.dp),
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                        // 展开态限高 + 内部滚动：否则酷我一堆分类铺开会把歌单列表挤出屏外
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 320.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(Spacing.s),
                        ) {
                            // 「全部」= 无分类推荐档。酷我/QQ 排序只在这一档生效，必须可达。
                            LxFilterChip(
                                selected = state.tagId.isBlank(),
                                onClick = { state.tagId = "" },
                                label = {
                                    Text(
                                        stringResource(R.string.online_sort_all),
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                },
                            )
                            state.groups.forEachIndexed { index, group ->
                                Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            Modifier
                                                .size(width = 3.dp, height = 12.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            group.name,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                                        verticalArrangement = Arrangement.spacedBy(Spacing.s),
                                    ) {
                                        group.tags.forEach { tag ->
                                            LxFilterChip(
                                                selected = state.tagId == tag.id,
                                                onClick = { selectTag(index, tag.id) },
                                                label = {
                                                    Text(
                                                        tag.name,
                                                        style = MaterialTheme.typography.labelMedium,
                                                    )
                                                },
                                            )
                                        }
                                    }
                                }
                                if (index != state.groups.lastIndex) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                }
                            }
                        }
                    }
                }
            }

            // 排序行：只列当前平台服务端真正生效的项。
            // 酷狗全档可用；酷我/QQ 仅在「全部/推荐」档显示，选中具体标签就隐藏。
            val sorts = OnlineSonglists.sorts(state.source)
            val sortVisible = sorts.isNotEmpty() &&
                (!OnlineSonglists.sortNeedsNoTag(state.source) || state.tagId.isBlank())
            if (sortVisible) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    sorts.forEach { opt ->
                        LxFilterChip(
                            selected = state.sort == opt,
                            onClick = { if (state.sort != opt) state.sort = opt },
                            label = {
                                Text(
                                    stringResource(opt.labelRes()),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                        )
                    }
                }
            }
        }

        when {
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
            else -> {
                // weight 而不是 fillMaxSize：上面还有分类条，网格只占剩余高度。
                // fillMaxSize 会按整页高度测量，视口比看得见的区域更高，滑起来像没动。
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(150.dp),
                    state = gridState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .testTag("sheet-grid"),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.m),
                    verticalArrangement = Arrangement.spacedBy(Spacing.m),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                ) {
                    itemsIndexed(state.sheets, key = { _, sheet -> sheet.key }) { index, sheet ->
                        // 增删 / 筛选切换时让卡片平滑归位，不做「整屏瞬切」
                        Box(Modifier.animateItem()) {
                            SheetCard(sheet, index, onClick = { onOpen(sheet) })
                        }
                    }
                    if (state.loadingMore) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(
                                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            }
                        }
                    }
                }
            }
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
            listOf(sheet.author, sheet.playCount).filter { it.isNotBlank() }.joinToString(" · "),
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
    /** 已经收进我的列表：按钮换文案并禁用，避免再点一次建出第二条同名列表 */
    saved: Boolean = false,
    favoriteKeys: Set<String> = emptySet(),
    /** 当前播放曲目的稳定键：头部「定位当前播放」据此滚到那一行 */
    currentKey: String? = null,
    /** 由 `OnlinePage` 顶层持有：返回列表再进来时停在上次看的那一首 */
    listState: LazyListState = rememberLazyListState(),
    scrollGen: Int = 0,
    scrolledGen: Int = 0,
    onScrolled: (Int) -> Unit = {},
    onPlay: (Int) -> Unit,
    onFavorite: (OnlineTrack) -> Unit,
    onSaveToList: () -> Unit,
) {
    when {
        loading -> LxListSkeleton(rows = 8)
        tracks.isEmpty() -> LxEmptyPane(
            title = error ?: AppStrings.s(R.string.online_sheet_empty),
        )
        else -> {
            val locateScope = rememberCoroutineScope()
            fun locateCurrent() {
                val key = currentKey
                if (key.isNullOrBlank()) {
                    postNotice(AppStrings.s(R.string.online_locate_none))
                    return
                }
                // LazyColumn 的第 0 项是歌单头部，曲目从第 1 项开始
                val index = tracks.indexOfFirst { it.stableKey == key }
                if (index < 0) {
                    postNotice(AppStrings.s(R.string.online_locate_missing))
                    return
                }
                locateScope.launch { listState.animateScrollToItem(index + 1) }
            }
            LaunchedEffect(scrollGen) {
                if (scrollGen == 0 || scrollGen == scrolledGen) return@LaunchedEffect
                listState.scrollToItem(0)
                onScrolled(scrollGen)
            }
            LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        ) {
            item(key = "head") {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(Radius.l),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SheetCoverLarge(sheet)
                        Spacer(Modifier.width(14.dp))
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
                                    AppStrings.s(R.string.online_sheet_song_count, tracks.size),
                                    sheet.playCount,
                                ).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Button(
                                    onClick = onSaveToList,
                                    enabled = !saving && !saved,
                                    shape = RoundedCornerShape(Radius.m),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                ) {
                                    if (saving) {
                                        CircularProgressIndicator(
                                            Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    Text(
                                        when {
                                            saving -> AppStrings.s(R.string.online_saving)
                                            saved -> AppStrings.s(R.string.online_saved_button)
                                            else -> AppStrings.s(R.string.online_save_to_list)
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                // 48dp 目标：车机上也要一按就中
                                IconButton(
                                    onClick = ::locateCurrent,
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        imageVector = AppIcons.Locate,
                                        contentDescription = stringResource(R.string.online_locate_current),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            listItemsIndexed(tracks, key = { _, track -> track.stableKey }) { index, track ->
                TrackRow(
                    track = track,
                    favorite = track.stableKey in favoriteKeys,
                    onPlay = { onPlay(index) },
                    onFavorite = { onFavorite(track) },
                    staggerMs = (index % 6) * 30L,
                )
            }
        }
        }
    }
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
