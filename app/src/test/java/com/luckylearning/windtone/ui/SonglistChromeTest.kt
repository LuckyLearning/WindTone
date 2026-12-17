package com.luckylearning.windtone.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.data.online.script.LxLoadReport
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 歌单页上方入口都还在，但高度要给网格留出一排封面。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-w360dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SonglistChromeTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun chromeStaysShortAndKeepsEveryEntry() {
        var boards = 0
        var opened: String? = null
        val state = readyState()
        compose.setContent {
            val grid = rememberLazyGridState()
            MusicPlayerTheme {
                Column(Modifier.width(360.dp).height(640.dp)) {
                    SourceStatusBanner(
                        ready = true,
                        report = LxLoadReport(6, List(6) { "s$it" }, emptyList()),
                        onManage = {},
                    )
                    DiscoverShortcuts(
                        onFavorites = {},
                        onRecent = {},
                        onDownloads = {},
                        onLocal = {},
                        onArtists = {},
                        onBoards = { boards++ },
                    )
                    SonglistPane(
                        state = state,
                        gridState = grid,
                        onOpen = { opened = it.name },
                        recent = listOf(
                            OnlineSonglists.Sheet("kw", "r1", "最近其一"),
                            OnlineSonglists.Sheet("kw", "r2", "最近其二"),
                        ),
                        gateway = SonglistGateway(
                            tags = { emptyList() },
                            list = { _, _, _, _ -> OnlineSonglists.SheetPage(emptyList(), 1, false) },
                        ),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        compose.waitForIdle()
        listOf("我的收藏", "最近播放", "边播边存", "本地音乐", "歌手", "排行榜", "搜索歌单", "最近浏览", "夏日歌单").forEach {
            compose.onNodeWithText(it, substring = true).assertIsDisplayed()
        }
        compose.onNodeWithText("排行榜", substring = true).performClick()
        assertTrue(boards == 1)
        compose.onNodeWithText("最近其一").performClick()
        assertTrue(opened == "最近其一")

        val shortcutsPx = compose.onNodeWithTag("discover-shortcuts").fetchSemanticsNode().size.height
        val filtersPx = compose.onNodeWithTag("sheet-filters").fetchSemanticsNode().size.height
        val recentPx = compose.onNodeWithTag("sheet-recent").fetchSemanticsNode().size.height
        val searchPx = compose.onNodeWithTag("sheet-search").fetchSemanticsNode().size.height
        val gridTop = compose.onNodeWithTag("sheet-grid").fetchSemanticsNode().positionInRoot.y
        // xhdpi：1dp = 2px。图标块一行 + 排行榜一行，比旧胶囊高，但仍要给网格留出位置。
        assertTrue("快捷入口过高 ${shortcutsPx / 2f}dp", shortcutsPx < 160.dp.value * 2)
        assertTrue("搜索条过高 ${searchPx / 2f}dp", searchPx <= 44.dp.value * 2)
        assertTrue("最近浏览过高 ${recentPx / 2f}dp", recentPx < 120.dp.value * 2)
        assertTrue(
            "筛选区 ${filtersPx / 2f}dp，网格起点 ${gridTop / 2f}dp，首屏看不到一排歌单",
            gridTop < 400.dp.value * 2,
        )
        val boardsPx = compose.onNodeWithTag("discover-boards").fetchSemanticsNode().size.height
        assertTrue("排行榜点击区域过小 ${boardsPx / 2f}dp", boardsPx >= 40.dp.value * 2)
    }

    @Test
    fun discoverFeedsCollapseExpandAndSwitchTabs() {
        val state = readyState()
        var openedSaved: String? = null
        compose.setContent {
            val grid = rememberLazyGridState()
            MusicPlayerTheme {
                SonglistPane(
                    state = state,
                    gridState = grid,
                    onOpen = {},
                    recent = listOf(OnlineSonglists.Sheet("kw", "r1", "最近其一")),
                    savedSheets = listOf(OnlineSonglists.Sheet("kw", "s1", "收藏其一")),
                    onOpenSaved = { openedSaved = it.name },
                    gateway = SonglistGateway(
                        tags = { emptyList() },
                        list = { _, _, _, _ -> OnlineSonglists.SheetPage(emptyList(), 1, false) },
                    ),
                    modifier = Modifier.width(360.dp).height(640.dp),
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("最近其一").assertIsDisplayed()
        compose.onNodeWithText("收起").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("最近其一").assertDoesNotExist()
        compose.onNodeWithText("展开").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("最近其一").assertIsDisplayed()
        compose.onNodeWithText("收藏歌单").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("收藏其一").assertIsDisplayed()
        compose.onNodeWithText("收藏其一").performClick()
        assertEquals("收藏其一", openedSaved)
    }

    @Test
    fun filterRowFitsOnAPhoneAndKeepsSortSearchAndCategory() {
        val state = readyState()
        showPane(360.dp, state)
        compose.waitForIdle()
        compose.onNodeWithText("酷我").assertIsDisplayed()
        compose.onNodeWithText("全部").assertIsDisplayed()
        compose.onNodeWithText("搜索歌单").assertIsDisplayed()
        compose.onNodeWithText("最新").assertIsDisplayed()
        compose.onNodeWithText("最热").assertIsDisplayed()
        // 酷狗、QQ 不再铺在这一行上，要点歌源才出现
        compose.onNodeWithText("酷狗").assertDoesNotExist()
        assertFitsOneRow(
            360.dp,
            listOf("sheet-source", "sheet-category", "sheet-search", "sheet-sorts"),
        )
        val searchPx = compose.onNodeWithTag("sheet-search").fetchSemanticsNode().size.width
        assertTrue(
            "搜索框过窄 ${searchPx / compose.density.density}dp",
            searchPx >= with(compose.density) { 48.dp.toPx() },
        )
    }

    @Test
    fun narrowPhoneStillKeepsTheFilterOnOneRow() {
        showPane(320.dp, readyState())
        compose.waitForIdle()
        assertFitsOneRow(
            320.dp,
            listOf("sheet-source", "sheet-category", "sheet-search", "sheet-sorts"),
        )
        compose.onNodeWithText("最新").assertIsDisplayed()
        compose.onNodeWithText("最热").assertIsDisplayed()
    }

    @Test
    fun longCategoryLabelStaysOnTheFilterRow() {
        val longName = "华语流行经典伤感情歌精选日夜循环"
        val state = readyState().apply {
            groups = listOf(OnlineSonglists.TagGroup("热门", listOf(OnlineSonglists.Tag("9", longName))))
            tagId = "9"
            loadedKey = buildKey(source, tagId, sort)
            scrolledKey = loadedKey
        }
        showPane(360.dp, state)
        compose.waitForIdle()
        compose.onNodeWithText(longName).assertIsDisplayed()
        compose.onNodeWithTag("sheet-sorts").assertDoesNotExist()
        assertFitsOneRow(360.dp, listOf("sheet-source", "sheet-category", "sheet-search"))
        val categoryPx = compose.onNodeWithTag("sheet-category").fetchSemanticsNode().size.width
        val searchPx = compose.onNodeWithTag("sheet-search").fetchSemanticsNode().size.width
        assertTrue(
            "长分类没有省略 ${categoryPx / compose.density.density}dp",
            categoryPx <= with(compose.density) { 150.dp.toPx() },
        )
        assertTrue(
            "长分类把搜索挤没了 ${searchPx / compose.density.density}dp",
            searchPx >= with(compose.density) { 48.dp.toPx() },
        )
    }

    @Test
    fun kugouSortButtonsStayOnOneRow() {
        val state = readyState().apply {
            source = "kg"
            tagsLoadedFor = "kg"
            loadedKey = buildKey(source, tagId, sort)
            scrolledKey = loadedKey
        }
        showPane(360.dp, state)
        compose.waitForIdle()
        val labels = listOf("推荐", "最热", "最新", "热藏", "飙升")
        val widthPx = with(compose.density) { 360.dp.toPx() }
        val nodes = labels.map { label ->
            val node = compose.onNodeWithText(label).assertIsDisplayed().fetchSemanticsNode()
            val right = node.positionInRoot.x + node.size.width
            assertTrue("$label 超出屏幕 $right > $widthPx", right <= widthPx + 1f)
            node
        }
        val top = nodes.minOf { it.positionInRoot.y }
        val bottom = nodes.maxOf { it.positionInRoot.y + it.size.height }
        assertTrue(
            "排序换成了两行 ${(bottom - top) / compose.density.density}dp",
            bottom - top <= with(compose.density) { 40.dp.toPx() },
        )
        assertFitsOneRow(
            360.dp,
            listOf("sheet-source", "sheet-category", "sheet-search", "sheet-sorts"),
        )
    }

    @Test
    fun sourceMenuListsPlatformsAndSwitches() {
        val state = readyState()
        showPane(360.dp, state)
        compose.waitForIdle()
        compose.onNodeWithTag("sheet-source").performClick()
        compose.waitForIdle()
        listOf("kw", "tx", "kg", "mg", "wy").forEach { id ->
            compose.onNodeWithTag("sheet-source-item-$id").assertIsDisplayed()
        }
        compose.onNodeWithContentDescription("已选择").assertIsDisplayed()
        compose.onNodeWithTag("sheet-source-item-kg").performClick()
        compose.waitUntil(timeoutMillis = 5_000) { state.source == "kg" }
        assertEquals("kg", state.source)
        compose.onNodeWithText("酷狗").assertIsDisplayed()
        compose.onNodeWithTag("sheet-source-item-tx").assertDoesNotExist()
    }

    @Test
    fun searchStillSubmitsFromTheFilterRow() {
        val state = readyState()
        compose.setContent {
            val grid = rememberLazyGridState()
            MusicPlayerTheme {
                SonglistPane(
                    state = state,
                    gridState = grid,
                    onOpen = {},
                    gateway = SonglistGateway(
                        tags = { emptyList() },
                        list = { _, _, _, _ -> OnlineSonglists.SheetPage(emptyList(), 1, false) },
                        search = { _, keyword, _ ->
                            OnlineSonglists.SheetPage(
                                listOf(OnlineSonglists.Sheet("kw", "s", "搜到$keyword")),
                                1,
                                false,
                            )
                        },
                    ),
                    modifier = Modifier.width(360.dp).height(640.dp),
                )
            }
        }
        compose.onNodeWithTag("sheet-search").performTextInput("夏日")
        compose.onNodeWithTag("sheet-search").performImeAction()
        compose.waitUntil(timeoutMillis = 5_000) { state.searchSheets.isNotEmpty() }
        compose.onNodeWithText("搜到夏日").assertIsDisplayed()
        assertTrue(state.searchActive)
    }

    @Test
    fun pastingPlaylistLinkOpensSheetInsteadOfSearching() {
        val state = readyState()
        var imported: Pair<String, String>? = null
        var submitted = false
        compose.setContent {
            val grid = rememberLazyGridState()
            MusicPlayerTheme {
                SonglistPane(
                    state = state,
                    gridState = grid,
                    onOpen = {},
                    gateway = SonglistGateway(
                        tags = { emptyList() },
                        list = { _, _, _, _ -> OnlineSonglists.SheetPage(emptyList(), 1, false) },
                    ),
                    onSearchSubmitted = { submitted = true },
                    onImportSheet = { source, id -> imported = source to id },
                    modifier = Modifier.width(360.dp).height(640.dp),
                )
            }
        }
        compose.onNodeWithTag("sheet-search")
            .performTextInput("https://music.163.com/#/playlist?id=123456789")
        compose.onNodeWithTag("sheet-search").performImeAction()
        compose.waitUntil(timeoutMillis = 5_000) { imported != null }
        assertEquals("wy" to "123456789", imported)
        assertTrue("链接不能被当作关键词搜索", !submitted)
        assertTrue("导入链接不应进入搜索态", !state.searchActive)
    }

    @Test
    fun searchHistoryRowPicksQueryAndClears() {
        val state = readyState()
        val submitted = mutableListOf<String>()
        var cleared = false
        compose.setContent {
            val grid = rememberLazyGridState()
            MusicPlayerTheme {
                SonglistPane(
                    state = state,
                    gridState = grid,
                    onOpen = {},
                    gateway = SonglistGateway(
                        tags = { emptyList() },
                        list = { _, _, _, _ -> OnlineSonglists.SheetPage(emptyList(), 1, false) },
                        search = { _, keyword, _ ->
                            OnlineSonglists.SheetPage(
                                listOf(OnlineSonglists.Sheet("kw", "s", "搜到$keyword")),
                                1,
                                false,
                            )
                        },
                    ),
                    searchHistory = listOf("周杰伦", "晴天"),
                    onSearchSubmitted = { submitted += it },
                    onClearSearchHistory = { cleared = true },
                    modifier = Modifier.width(360.dp).height(640.dp),
                )
            }
        }
        compose.onNodeWithTag("sheet-search-history").assertIsDisplayed()
        compose.onNodeWithText("清空历史").performClick()
        assertTrue(cleared)
        compose.onNodeWithText("周杰伦").performClick()
        compose.waitUntil(timeoutMillis = 5_000) { state.searchSheets.isNotEmpty() }
        assertEquals(listOf("周杰伦"), submitted)
        compose.onNodeWithText("搜到周杰伦").assertIsDisplayed()
    }

    @Test
    fun errorMessagesAreClassifiedForUsers() {
        assertTrue(onlineErrorMessage(OnlineSonglists.Errors.OFFLINE).contains("网络"))
        assertTrue(onlineErrorMessage(OnlineSonglists.Errors.TIMEOUT).contains("超时"))
        assertTrue(onlineErrorMessage(OnlineSonglists.Errors.HTTP).contains("接口"))
        assertTrue(onlineErrorMessage(OnlineSonglists.Errors.PARSE).contains("解析"))
        assertTrue(onlineErrorMessage(OnlineSonglists.Errors.PLATFORM).contains("平台"))
        assertTrue(onlineErrorMessage(null).contains("歌单"))
    }

    @Test
    fun compactShortcutsStayShortAndKeepEveryEntry() {
        var boards = 0
        compose.setContent {
            MusicPlayerTheme {
                DiscoverShortcuts(
                    onFavorites = {},
                    onRecent = {},
                    onDownloads = {},
                    onLocal = {},
                    onArtists = {},
                    onBoards = { boards++ },
                    compact = true,
                )
            }
        }
        compose.waitForIdle()
        listOf("我的收藏", "最近播放", "边播边存", "本地音乐", "歌手", "排行榜").forEach {
            compose.onNodeWithText(it, substring = true).assertIsDisplayed()
        }
        compose.onNodeWithText("排行榜", substring = true).performClick()
        assertTrue(boards == 1)
        val shortcutsPx = compose.onNodeWithTag("discover-shortcuts").fetchSemanticsNode().size.height
        val boardsPx = compose.onNodeWithTag("discover-boards").fetchSemanticsNode().size.height
        assertTrue("紧凑快捷入口过高 ${shortcutsPx / 2f}dp", shortcutsPx < 120.dp.value * 2)
        assertTrue("排行榜点击区域过小 ${boardsPx / 2f}dp", boardsPx >= 40.dp.value * 2)
    }

    @Test
    fun scrollingTheGridCollapsesTheUpperBlockAndRestoresItAtTheTop() {
        val state = readyState()
        state.sheets = List(8) { index ->
            OnlineSonglists.Sheet("kw", "s$index", "歌单$index", author = "听风")
        }
        var scrollTo by mutableIntStateOf(-1)
        var gridRef: LazyGridState? = null
        compose.setContent {
            val grid = rememberLazyGridState()
            SideEffect { gridRef = grid }
            LaunchedEffect(scrollTo) {
                if (scrollTo >= 0) grid.scrollToItem(scrollTo)
            }
            MusicPlayerTheme {
                SonglistPane(
                    state = state,
                    gridState = grid,
                    onOpen = {},
                    recent = listOf(OnlineSonglists.Sheet("kw", "r1", "最近其一")),
                    collapseChrome = true,
                    chromeHeader = {
                        DiscoverShortcuts(
                            onFavorites = {},
                            onRecent = {},
                            onDownloads = {},
                            onLocal = {},
                            onArtists = {},
                            onBoards = {},
                            compact = true,
                        )
                    },
                    gateway = SonglistGateway(
                        tags = { emptyList() },
                        list = { _, _, _, _ -> OnlineSonglists.SheetPage(emptyList(), 1, false) },
                    ),
                    modifier = Modifier.width(360.dp).height(640.dp),
                )
            }
        }
        compose.waitForIdle()
        listOf("我的收藏", "排行榜", "搜索歌单", "全平台聚合", "最近其一", "歌单0").forEach {
            compose.onNodeWithText(it, substring = true).assertIsDisplayed()
        }
        assertFitsOneRow(
            360.dp,
            listOf("sheet-source", "sheet-category", "sheet-search", "sheet-sorts"),
        )
        val grid = checkNotNull(gridRef)
        assertTrue(grid.firstVisibleItemIndex == 0)

        scrollTo = 1
        compose.waitForIdle()
        assertTrue(
            "滚到歌单后顶栏还占着第一项 index=${grid.firstVisibleItemIndex}",
            grid.firstVisibleItemIndex >= 1,
        )
        assertOffScreen("排行榜")
        assertOffScreen("全平台聚合")
        compose.onNodeWithText("歌单0", substring = true).assertIsDisplayed()

        scrollTo = 0
        compose.waitForIdle()
        assertTrue(grid.firstVisibleItemIndex == 0)
        compose.onNodeWithText("排行榜", substring = true).assertIsDisplayed()
        compose.onNodeWithText("搜索歌单", substring = true).assertIsDisplayed()
    }

    private fun assertOffScreen(text: String) {
        val rootHeight = compose.onRoot().fetchSemanticsNode().size.height
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().forEach { node ->
            val top = node.positionInRoot.y
            val bottom = top + node.size.height
            assertTrue(
                "$text 还露在屏幕上 top=$top bottom=$bottom",
                bottom <= 1f || top >= rootHeight,
            )
        }
    }

    private fun showPane(width: Dp, state: SonglistUiState) {
        compose.setContent {
            val grid = rememberLazyGridState()
            MusicPlayerTheme {
                SonglistPane(
                    state = state,
                    gridState = grid,
                    onOpen = {},
                    gateway = SonglistGateway(
                        tags = { emptyList() },
                        list = { _, _, _, _ -> OnlineSonglists.SheetPage(emptyList(), 1, false) },
                    ),
                    modifier = Modifier.width(width).height(640.dp),
                )
            }
        }
    }

    private fun assertFitsOneRow(width: Dp, tags: List<String>) {
        val widthPx = with(compose.density) { width.toPx() }
        val limit = with(compose.density) { 44.dp.toPx() }
        val nodes = tags.map { compose.onNodeWithTag(it).fetchSemanticsNode() }
        val top = nodes.minOf { it.positionInRoot.y }
        val bottom = nodes.maxOf { it.positionInRoot.y + it.size.height }
        assertTrue(
            "筛选不是一行：高 ${(bottom - top) / compose.density.density}dp",
            bottom - top <= limit,
        )
        val filtersHeight = compose.onNodeWithTag("sheet-filters").fetchSemanticsNode().size.height
        assertTrue(
            "筛选区过高 ${filtersHeight / compose.density.density}dp",
            filtersHeight <= limit,
        )
        nodes.forEach { node ->
            val left = node.positionInRoot.x
            val right = left + node.size.width
            assertTrue("控件左溢出 $left", left >= -1f)
            assertTrue("控件右溢出 $right > $widthPx", right <= widthPx + 1f)
            assertTrue("控件没有宽度", node.size.width > 1f && node.size.height > 1f)
        }
        val ordered = nodes.sortedBy { it.positionInRoot.x }
        for (i in 0 until ordered.lastIndex) {
            val right = ordered[i].positionInRoot.x + ordered[i].size.width
            val nextLeft = ordered[i + 1].positionInRoot.x
            assertTrue("筛选控件重叠 $right > $nextLeft", right <= nextLeft + 1f)
        }
    }

    private fun readyState(): SonglistUiState {
        val state = SonglistUiState()
        state.tagsLoadedFor = state.source
        state.groups = listOf(
            OnlineSonglists.TagGroup("热门", listOf(OnlineSonglists.Tag("9", "流行"))),
        )
        state.sheets = listOf(
            OnlineSonglists.Sheet("kw", "1", "夏日歌单", author = "听风"),
            OnlineSonglists.Sheet("kw", "2", "夜车歌单", author = "听风"),
            OnlineSonglists.Sheet("kw", "3", "公路歌单", author = "听风"),
            OnlineSonglists.Sheet("kw", "4", "城市歌单", author = "听风"),
        )
        state.loadedKey = state.buildKey(state.source, state.tagId, state.sort)
        state.scrolledKey = state.loadedKey
        state.loading = false
        state.hasMore = false
        return state
    }
}
