package com.luckylearning.windtone.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 歌单骨架停住的回归。
 *
 * 1.3.4 起加载协程在 `loading = true`（网格已被骨架换掉）时调用 `scrollToItem`。
 * `LazyGridState.scroll` 会先等网格的第一次布局，而那次布局要等 `loading` 变 false。
 * 协程停在滚动上，`finally` 不跑，骨架就不再撤。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-w360dp-h900dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SonglistLoadTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun playlistDataReplacesTheSkeleton() {
        val gate = CompletableDeferred<Unit>()
        val state = SonglistUiState()
        compose.setContent {
            val grid = rememberLazyGridState()
            MusicPlayerTheme {
                SonglistPane(
                    state = state,
                    gridState = grid,
                    onOpen = {},
                    gateway = SonglistGateway(
                        tags = {
                            gate.await()
                            listOf(
                                OnlineSonglists.TagGroup(
                                    "热门",
                                    listOf(OnlineSonglists.Tag("9", "流行")),
                                ),
                            )
                        },
                        list = { _, _, _, _ ->
                            OnlineSonglists.SheetPage(
                                listOf(OnlineSonglists.Sheet("kw", "1", "夏日歌单", author = "听风")),
                                1,
                                false,
                            )
                        },
                    ),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        compose.onNodeWithText("夏日歌单").assertDoesNotExist()
        gate.complete(Unit)
        compose.waitUntil(timeoutMillis = 5_000) { !state.loading && state.sheets.isNotEmpty() }
        compose.onNodeWithText("夏日歌单").assertIsDisplayed()
        // 酷我有「全部/推荐」档，进来就停在这档（不传分类），不再自动选中第一个标签
        assertTrue(state.loadedKey == "kw|")
    }

    @Test
    fun timedOutListShowsRetryInsteadOfStayingOnTheSkeleton() {
        val state = SonglistUiState()
        compose.setContent {
            val grid = rememberLazyGridState()
            MusicPlayerTheme {
                SonglistPane(
                    state = state,
                    gridState = grid,
                    onOpen = {},
                    gateway = SonglistGateway(
                        tags = {
                            listOf(
                                OnlineSonglists.TagGroup(
                                    "热门",
                                    listOf(OnlineSonglists.Tag("9", "流行")),
                                ),
                            )
                        },
                        // 比页面的 12 秒上限更久。测试时钟是虚拟的，不真等 12 秒。
                        list = { _, _, _, _ ->
                            delay(60_000)
                            OnlineSonglists.SheetPage(emptyList(), 1, false)
                        },
                    ),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        compose.waitUntil(timeoutMillis = 20_000) { state.failed && !state.loading }
        assertTrue(state.sheets.isEmpty())
        compose.onNodeWithText("重试").assertIsDisplayed()
    }

    @Test
    fun scrollingToTheEndLoadsTheNextPageWithoutAButtonOrDuplicates() {
        val requested = mutableListOf<Int>()
        val state = SonglistUiState()
        compose.setContent {
            val grid = rememberLazyGridState()
            MusicPlayerTheme {
                SonglistPane(
                    state = state,
                    gridState = grid,
                    onOpen = {},
                    gateway = SonglistGateway(
                        tags = {
                            listOf(
                                OnlineSonglists.TagGroup(
                                    "热门",
                                    listOf(OnlineSonglists.Tag("9", "流行")),
                                ),
                            )
                        },
                        list = { _, _, page, _ ->
                            synchronized(requested) { requested.add(page) }
                            when (page) {
                                1 -> OnlineSonglists.SheetPage(
                                    (1..18).map { sheet(it) },
                                    page,
                                    true,
                                )
                                2 -> OnlineSonglists.SheetPage(
                                    // 1 是重复项，不应再出现一行
                                    listOf(sheet(1), sheet(19), sheet(20), sheet(21)),
                                    page,
                                    false,
                                )
                                else -> OnlineSonglists.SheetPage(emptyList(), page, false)
                            }
                        },
                    ),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        compose.waitUntil(timeoutMillis = 5_000) { state.sheets.size == 18 && !state.loading }
        assertTrue(compose.onAllNodesWithText("加载更多").fetchSemanticsNodes().isEmpty())
        repeat(10) {
            if (state.sheets.size >= 21) return@repeat
            compose.onNodeWithTag("sheet-grid").performTouchInput {
                down(Offset(center.x, center.y))
                moveBy(Offset(0f, -700f))
                up()
            }
            compose.waitForIdle()
        }
        compose.waitUntil(timeoutMillis = 5_000) { state.sheets.size == 21 && !state.hasMore && !state.loadingMore }
        assertTrue(compose.onAllNodesWithText("加载更多").fetchSemanticsNodes().isEmpty())
        assertTrue(state.sheets.map { it.id } == (1..21).map { it.toString() })
        synchronized(requested) {
            assertTrue("应请求过第 2 页：$requested", requested.contains(2))
            assertTrue("没有下一页时不应再请求：$requested", requested.none { it >= 3 })
        }
        val callsAfterEnd = synchronized(requested) { requested.size }
        repeat(3) {
            compose.onNodeWithTag("sheet-grid").performTouchInput {
                down(Offset(center.x, center.y))
                moveBy(Offset(0f, -400f))
                up()
            }
            compose.waitForIdle()
        }
        synchronized(requested) {
            assertTrue(
                "到底之后再滑不应再发请求 before=$callsAfterEnd after=$requested",
                requested.size == callsAfterEnd,
            )
        }
    }

    /**
     * 分类接口超时不能记成「已加载」。
     *
     * 以前 `withTimeoutOrNull(...).orEmpty()` 之后无条件写 `tagsLoadedFor`，
     * 返回本页时 effect 直接短路，这家平台的分类就再也取不到，只剩「全部」默认歌单。
     */
    @Test
    fun timedOutTagsDoNotLockThePlatformIntoAnEmptyCategoryList() {
        val state = SonglistUiState()
        compose.setContent {
            val grid = rememberLazyGridState()
            MusicPlayerTheme {
                SonglistPane(
                    state = state,
                    gridState = grid,
                    onOpen = {},
                    gateway = SonglistGateway(
                        tags = {
                            // 超过页面的 10 秒上限。测试时钟是虚拟的，不真等。
                            delay(60_000)
                            emptyList()
                        },
                        list = { _, _, page, _ -> OnlineSonglists.SheetPage(emptyList(), page, false) },
                    ),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        compose.waitUntil(timeoutMillis = 20_000) { state.failed && !state.loading }
        assertNull("分类超时不能记成已加载，否则不再重取", state.tagsLoadedFor)
        compose.onNodeWithText("重试").assertIsDisplayed()
    }

    /**
     * 数据层把网络失败收成带 `error` 的页（而不是「真没有歌单」），
     * 界面必须据此给重试，不能只显示一句「这个分类暂时没有歌单」。
     */
    @Test
    fun failedPageThatReturnsImmediatelyStillOffersRetry() {
        val state = SonglistUiState()
        val recovered = AtomicBoolean(false)
        compose.setContent {
            val grid = rememberLazyGridState()
            MusicPlayerTheme {
                SonglistPane(
                    state = state,
                    gridState = grid,
                    onOpen = {},
                    gateway = SonglistGateway(
                        tags = {
                            listOf(
                                OnlineSonglists.TagGroup(
                                    "热门",
                                    listOf(OnlineSonglists.Tag("9", "流行")),
                                ),
                            )
                        },
                        list = { _, _, page, _ ->
                            if (!recovered.get()) {
                                // 数据层把网络失败收成带 error 的页，不是「真没有歌单」
                                OnlineSonglists.SheetPage(emptyList(), page, false, error = "network")
                            } else {
                                OnlineSonglists.SheetPage(
                                    listOf(OnlineSonglists.Sheet("kw", "1", "恢复的歌单")),
                                    page,
                                    false,
                                )
                            }
                        },
                    ),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        compose.waitUntil(timeoutMillis = 5_000) { state.failed && !state.loading }
        compose.onNodeWithText("重试").assertIsDisplayed()
        compose.runOnIdle { recovered.set(true) }
        compose.onNodeWithText("重试").performClick()
        compose.waitUntil(timeoutMillis = 5_000) { state.sheets.isNotEmpty() && !state.loading }
        compose.onNodeWithText("恢复的歌单").assertIsDisplayed()
    }

    /**
     * 切换排序必须把 sort 传到请求层并重新拉第一页 —— 否则 key 短路会让
     * 排序 chip 点了没反应（1.3.16 排序功能的回归点）。
     */
    @Test
    fun changingSortSendsSortToGatewayAndReloads() {
        val state = SonglistUiState().apply { source = "kg" }
        val seenSorts = mutableListOf<OnlineSonglists.Sort>()
        compose.setContent {
            val grid = rememberLazyGridState()
            MusicPlayerTheme {
                SonglistPane(
                    state = state,
                    gridState = grid,
                    onOpen = {},
                    gateway = SonglistGateway(
                        tags = {
                            listOf(
                                OnlineSonglists.TagGroup(
                                    "热门",
                                    listOf(OnlineSonglists.Tag("12", "经典")),
                                ),
                            )
                        },
                        list = { _, _, _, sort ->
                            synchronized(seenSorts) { seenSorts.add(sort) }
                            OnlineSonglists.SheetPage(
                                listOf(OnlineSonglists.Sheet("kg", "1", "酷狗歌单")),
                                1,
                                false,
                            )
                        },
                    ),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        compose.waitUntil(timeoutMillis = 5_000) { !state.loading && state.sheets.isNotEmpty() }
        // 酷狗默认推荐；点「最热」应重新请求并带上 HOT。
        // 注意不能只等 state.sort：赋值是同步的，LaunchedEffect 要等下次重组才跑，
        // 那样断言会在请求真正发出之前执行（曾导致这条测试假失败）。等请求到达网关为准。
        compose.onNodeWithText("最热").performClick()
        compose.waitUntil(timeoutMillis = 5_000) {
            synchronized(seenSorts) { seenSorts.contains(OnlineSonglists.Sort.HOT) }
        }
        assertTrue("排序应进入缓存键", state.loadedKey?.endsWith("HOT") == true)
    }

    /**
     * 类别区只占一行：进页面默认落在「全部/推荐」档，只显示一颗芯片，标签不铺开；
     * 点芯片开底部弹层，按组列出全部标题与标签，选完即收起（2026-12-08 起的交互）。
     */
    @Test
    fun categoriesAreCollapsedIntoOneRowAndOpenAsSheet() {
        val state = SonglistUiState().apply { source = "kg" }
        compose.setContent {
            val grid = rememberLazyGridState()
            MusicPlayerTheme {
                SonglistPane(
                    state = state,
                    gridState = grid,
                    onOpen = {},
                    gateway = SonglistGateway(
                        tags = {
                            listOf(
                                OnlineSonglists.TagGroup("热门", listOf(OnlineSonglists.Tag("12", "经典"))),
                                OnlineSonglists.TagGroup("怀旧", listOf(OnlineSonglists.Tag("34", "老歌"))),
                            )
                        },
                        list = { _, _, _, _ ->
                            OnlineSonglists.SheetPage(listOf(sheet(1)), 1, false)
                        },
                    ),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        compose.waitUntil(timeoutMillis = 5_000) { !state.loading && state.sheets.isNotEmpty() }
        // 默认落在「全部/推荐」档（不传分类），芯片显示「全部」，标签不再铺开
        // —— 2026-12-08 起分类改成点芯片开底部弹层，不再就地展开。
        compose.waitUntil(timeoutMillis = 5_000) { state.loadedKey == "kg|" }
        compose.onNodeWithText("全部").assertIsDisplayed()
        compose.onNodeWithText("热门").assertDoesNotExist()
        compose.onNodeWithText("怀旧").assertDoesNotExist()
        compose.onNodeWithText("老歌").assertDoesNotExist()

        // 点芯片 → 底部弹层：分组标题与各标签都出现（此时「全部」有两份，别再单独断言它）
        compose.onNodeWithText("全部").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("热门").assertIsDisplayed()
        compose.onNodeWithText("怀旧").assertIsDisplayed()
        compose.onNodeWithText("老歌").assertIsDisplayed()

        // 选一个标签：弹层收起、芯片换成该标签名
        compose.onNodeWithText("老歌").performClick()
        compose.waitForIdle()
        assertEquals("34", state.tagId)
        compose.onNodeWithText("老歌").assertIsDisplayed()
        compose.onNodeWithText("怀旧").assertDoesNotExist()
        compose.onNodeWithText("全部").assertDoesNotExist()
    }

    /**
     * 咪咕的服务端不接受空分类（`tagId不能为空`），所以它没有「全部」档：
     * 进来必须默认选中第一个标签，弹层里也不能给一个点了必然失败的「全部」。
     */
    @Test
    fun miguHasNoAllTierSoItPicksTheFirstTag() {
        val state = SonglistUiState().apply { source = "mg" }
        compose.setContent {
            val grid = rememberLazyGridState()
            MusicPlayerTheme {
                SonglistPane(
                    state = state,
                    gridState = grid,
                    sources = listOf("mg"),
                    onOpen = {},
                    gateway = SonglistGateway(
                        tags = {
                            listOf(
                                OnlineSonglists.TagGroup("热门", listOf(OnlineSonglists.Tag("1001076096", "网络热歌"))),
                                OnlineSonglists.TagGroup("心情", listOf(OnlineSonglists.Tag("1000001696", "怀旧"))),
                            )
                        },
                        list = { _, _, _, _ ->
                            OnlineSonglists.SheetPage(listOf(sheet(1)), 1, false)
                        },
                    ),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        compose.waitUntil(timeoutMillis = 5_000) { !state.loading && state.sheets.isNotEmpty() }
        assertEquals("1001076096", state.tagId)
        compose.onNodeWithText("网络热歌").assertIsDisplayed()
        compose.onNodeWithText("全部").assertDoesNotExist()

        compose.onNodeWithText("网络热歌").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("热门").assertIsDisplayed()
        compose.onNodeWithText("怀旧").assertIsDisplayed()
        // 弹层里也不放「全部」
        compose.onNodeWithText("全部").assertDoesNotExist()
    }

    @Test
    fun retryKeepsTheCategoryAndSortThatFailed() {
        val state = SonglistUiState().apply {
            source = "kg"
            tagId = "12"
            sort = OnlineSonglists.Sort.HOT
            groups = listOf(
                OnlineSonglists.TagGroup("热门", listOf(OnlineSonglists.Tag("12", "经典"))),
            )
            tagsLoadedFor = "kg"
            loading = false
            failed = true
        }
        val calls = mutableListOf<String>()
        compose.setContent {
            val grid = rememberLazyGridState()
            MusicPlayerTheme {
                SonglistPane(
                    state = state,
                    gridState = grid,
                    sources = listOf("kg"),
                    onOpen = {},
                    gateway = SonglistGateway(
                        tags = { emptyList() },
                        list = { source, tag, _, sort ->
                            synchronized(calls) { calls.add("$source|$tag|${sort.name}") }
                            if (calls.size == 1) {
                                OnlineSonglists.SheetPage(emptyList(), 1, false, error = "network")
                            } else {
                                OnlineSonglists.SheetPage(
                                    listOf(OnlineSonglists.Sheet("kg", "9", "还是最热")),
                                    1,
                                    false,
                                )
                            }
                        },
                    ),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        compose.waitUntil(timeoutMillis = 5_000) { state.failed && !state.loading }
        assertEquals("12", state.tagId)
        assertEquals(OnlineSonglists.Sort.HOT, state.sort)
        compose.onNodeWithText("重试").performClick()
        compose.waitUntil(timeoutMillis = 5_000) { state.sheets.isNotEmpty() && !state.loading }
        assertEquals("12", state.tagId)
        assertEquals(OnlineSonglists.Sort.HOT, state.sort)
        assertTrue(state.loadedKey?.contains("12") == true)
        assertTrue(state.loadedKey?.endsWith("HOT") == true)
        compose.onNodeWithText("还是最热").assertIsDisplayed()
    }

    @Test
    fun nextPageFailureShowsAMessageWithoutALoadMoreButton() {
        val state = SonglistUiState()
        compose.setContent {
            val grid = rememberLazyGridState()
            MusicPlayerTheme {
                SonglistPane(
                    state = state,
                    gridState = grid,
                    onOpen = {},
                    gateway = SonglistGateway(
                        tags = {
                            listOf(
                                OnlineSonglists.TagGroup(
                                    "热门",
                                    listOf(OnlineSonglists.Tag("9", "流行")),
                                ),
                            )
                        },
                        list = { _, _, page, _ ->
                            if (page == 1) {
                                OnlineSonglists.SheetPage((1..18).map { sheet(it) }, page, true)
                            } else {
                                OnlineSonglists.SheetPage(emptyList(), page, false, error = "network")
                            }
                        },
                    ),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        compose.waitUntil(timeoutMillis = 5_000) { state.sheets.size == 18 && !state.loading }
        repeat(10) {
            if (state.morePaused) return@repeat
            compose.onNodeWithTag("sheet-grid").performTouchInput {
                down(Offset(center.x, center.y))
                moveBy(Offset(0f, -700f))
                up()
            }
            compose.waitForIdle()
        }
        compose.waitUntil(timeoutMillis = 5_000) { state.morePaused && !state.loadingMore }
        compose.onNodeWithText("加载失败，请重试").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("加载更多").fetchSemanticsNodes().isEmpty())
        assertEquals(18, state.sheets.size)
    }

    private fun sheet(id: Int) = OnlineSonglists.Sheet(
        source = "kw",
        id = id.toString(),
        name = "歌单 $id",
        cover = "https://img1.kuwo.cn/$id.jpg",
    )
}
