package com.luckylearning.windtone.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.data.online.OnlineArtists
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 歌手页不打线上接口。截图留给人工看入口高度和筛选是不是又堆成多排。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-w360dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ArtistBrowseScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun entryStaysOnTheShortcutRow() {
        compose.setContent {
            MusicPlayerTheme {
                Column(Modifier.width(360.dp)) {
                    DiscoverShortcuts(
                        onFavorites = {},
                        onRecent = {},
                        onDownloads = {},
                        onLocal = {},
                        onArtists = {},
                        onBoards = {},
                    )
                }
            }
        }
        compose.onNodeWithText("歌手", substring = true).assertIsDisplayed()
        compose.onNodeWithText("排行榜", substring = true).assertIsDisplayed()
        val shortcuts = compose.onNodeWithTag("discover-shortcuts").fetchSemanticsNode().size.height
        val artists = compose.onNodeWithTag("discover-artists").fetchSemanticsNode()
        val boards = compose.onNodeWithTag("discover-boards").fetchSemanticsNode()
        assertTrue("快捷区过高 ${shortcuts / 2f}dp", shortcuts < 160.dp.value * 2)
        assertTrue(
            "排行榜应在图标块下面单独成行",
            boards.positionInRoot.y > artists.positionInRoot.y + artists.size.height / 2f,
        )
    }

    @Test
    fun filtersAndSongPageRenderFromInjectedData() {
        val state = ArtistUiState().apply {
            source = "wy"
            region = OnlineArtists.Region.CN
            gender = OnlineArtists.Gender.ALL
        }
        var showDetail by mutableStateOf(false)
        val gateway = ArtistGateway(
            artists = { _, _, _, _ ->
                OnlineArtists.ArtistPage(
                    listOf(
                        OnlineArtists.Artist("wy", "3684", "林俊杰"),
                        OnlineArtists.Artist("wy", "5781", "薛之谦"),
                        OnlineArtists.Artist("wy", "2116", "陈奕迅"),
                    ),
                    1,
                    false,
                )
            },
            songs = { _, _, _ ->
                OnlineArtists.TrackPage(
                    listOf(
                        OnlineTrack("wy", "1", "江南", artist = "林俊杰", album = "第二天堂"),
                        OnlineTrack("wy", "2", "曹操", artist = "林俊杰"),
                    ),
                    1,
                    false,
                )
            },
        )
        compose.setContent {
            MusicPlayerTheme {
                ArtistSection(
                    showDetail = showDetail,
                    state = state,
                    listState = rememberLazyListState(),
                    sources = listOf("kw", "tx", "kg", "mg", "wy"),
                    sourceNames = mapOf(
                        "kw" to "酷我音乐", "tx" to "QQ音乐", "kg" to "酷狗音乐",
                        "mg" to "咪咕音乐", "wy" to "网易云音乐",
                    ),
                    onOpen = {
                        state.open = it
                        showDetail = true
                    },
                    favoriteKeys = emptySet(),
                    onPlay = { _, _, _ -> },
                    onFavorite = {},
                    onPlayNext = {},
                    onAddToPlaylist = {},
                    onBatchFavorite = {},
                    onBatchAdd = {},
                    gateway = gateway,
                    modifier = Modifier.width(360.dp).height(640.dp),
                )
            }
        }
        compose.waitUntil(timeoutMillis = 5_000) { state.artists.isNotEmpty() }
        compose.onNodeWithText("华语").assertIsDisplayed()
        compose.onNodeWithText("欧美").assertIsDisplayed()
        compose.onNodeWithText("日本").assertIsDisplayed()
        compose.onNodeWithText("韩国").assertIsDisplayed()
        compose.onNodeWithText("其他").assertIsDisplayed()
        compose.onNodeWithText("全部").assertIsDisplayed()
        compose.onNodeWithText("男").assertIsDisplayed()
        compose.onNodeWithText("女").assertIsDisplayed()
        compose.onNodeWithText("乐队/组合").assertIsDisplayed()
        compose.onNodeWithText("林俊杰").assertIsDisplayed()
        compose.onNodeWithText("日韩").assertDoesNotExist()

        compose.onNodeWithText("女").performClick()
        compose.waitUntil(timeoutMillis = 5_000) {
            state.gender == OnlineArtists.Gender.FEMALE && state.artists.isNotEmpty() && !state.loading
        }

        compose.onNodeWithText("林俊杰").performClick()
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasText("江南")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("江南").assertIsDisplayed()
        compose.onNodeWithText("专辑").assertDoesNotExist()
    }

    /**
     * 搜索默认收起成图标；点击弹悬浮输入框，提交后走全平台 searchAll（不带任何过滤），
     * 音源/地区/性别 chip 在搜索态全部隐藏（它们只对热门名单有意义）。
     */
    @Test
    fun searchWorksOnBrowseCapableSource() {
        val state = ArtistUiState().apply { source = "wy" }
        var browseCalls = 0
        var searchKeyword = ""
        var searchSourceCalls = 0
        val gateway = ArtistGateway(
            artists = { _, _, _, _ ->
                browseCalls++
                OnlineArtists.ArtistPage(listOf(OnlineArtists.Artist("wy", "1", "热门歌手")), 1, false)
            },
            search = { _, _, _ ->
                searchSourceCalls++
                OnlineArtists.ArtistPage(emptyList(), 1, false)
            },
            searchAll = { keyword ->
                searchKeyword = keyword
                // 全平台聚合：合并多个音源的同名歌手
                OnlineArtists.ArtistPage(
                    listOf(
                        OnlineArtists.Artist("wy", "2", "周杰伦"),
                        OnlineArtists.Artist("mg", "3", "周杰伦"),
                    ),
                    1,
                    false,
                )
            },
        )
        compose.setContent {
            MusicPlayerTheme {
                ArtistSection(
                    showDetail = false,
                    state = state,
                    listState = rememberLazyListState(),
                    sources = listOf("wy", "mg"),
                    sourceNames = mapOf("wy" to "网易云音乐", "mg" to "咪咕音乐"),
                    onOpen = {},
                    favoriteKeys = emptySet(),
                    onPlay = { _, _, _ -> },
                    onFavorite = {},
                    onPlayNext = {},
                    onAddToPlaylist = {},
                    onBatchFavorite = {},
                    onBatchAdd = {},
                    gateway = gateway,
                    modifier = Modifier.width(360.dp).height(640.dp),
                )
            }
        }
        // 默认只有一个搜索图标，没有内联输入框
        compose.onNodeWithTag("artist-search").assertIsDisplayed()
        compose.onNodeWithTag("artist-search-input").assertDoesNotExist()
        compose.onNodeWithTag("artist-search-overlay").assertDoesNotExist()
        compose.waitUntil(timeoutMillis = 5_000) { state.artists.isNotEmpty() }
        assertTrue("未搜索时应走 browse", browseCalls > 0 && searchKeyword.isEmpty())
        compose.onNodeWithText("华语").assertIsDisplayed()

        // 点图标 → 悬浮输入框出现（内联浮层，非模态 Dialog）
        compose.onNodeWithTag("artist-search").performClick()
        compose.onNodeWithTag("artist-search-overlay").assertIsDisplayed()
        compose.onNodeWithTag("artist-search-input").assertIsDisplayed()
        compose.onNodeWithTag("artist-search-input").performTextInput("周杰伦")
        compose.onNodeWithText("搜索").performClick()
        compose.waitUntil(timeoutMillis = 5_000) {
            searchKeyword == "周杰伦" && state.artists.any { it.name == "周杰伦" }
        }
        // 悬浮层收起
        compose.onNodeWithTag("artist-search-input").assertDoesNotExist()

        // 走的是全平台 searchAll，不是单音源 search，也不是 browse
        assertTrue("应走全平台 searchAll", searchSourceCalls == 0)
        // 搜索态两个音源的同名歌手都合并进来了，并且能看出各自来自哪家
        assertTrue(
            compose.onAllNodes(hasText("周杰伦")).fetchSemanticsNodes().size >= 2,
        )
        compose.onNodeWithText("网易云音乐").assertIsDisplayed()
        compose.onNodeWithText("咪咕音乐").assertIsDisplayed()
        compose.onNodeWithTag("artist-list").assertIsDisplayed()
        // 搜索态音源/地区/性别 chip 全部隐藏（来源改在每一行上，不再是筛选条）
        compose.onNodeWithTag("artist-sources").assertDoesNotExist()
        compose.onNodeWithText("华语").assertDoesNotExist()

        // 取消搜索 → 恢复 browse 态，输入框收起
        compose.onNodeWithText("取消").performClick()
        compose.waitUntil(timeoutMillis = 5_000) { browseCalls > 1 }
        compose.onNodeWithText("华语").assertIsDisplayed()
    }

    /**
     * 首次进入歌手详情时网络常在切换窗口，单次请求偶发失败；自动重试一次后应直接出曲目，
     * 而不是把「加载失败」甩给用户手动点重试。第一次返回 error、第二次成功即可验证。
     */
    @Test
    fun firstSongLoadFailureRetriesAutomatically() {
        val state = ArtistUiState().apply {
            source = "wy"
            open = OnlineArtists.Artist("wy", "3684", "林俊杰")
        }
        var songCalls = 0
        val gateway = ArtistGateway(
            artists = { _, _, _, _ -> OnlineArtists.ArtistPage(emptyList(), 1, false) },
            songs = { _, _, _ ->
                songCalls++
                if (songCalls == 1) {
                    OnlineArtists.TrackPage(emptyList(), 1, false, error = "failed")
                } else {
                    OnlineArtists.TrackPage(
                        listOf(OnlineTrack("wy", "1", "江南", artist = "林俊杰")),
                        1,
                        false,
                    )
                }
            },
        )
        compose.setContent {
            MusicPlayerTheme {
                ArtistSection(
                    showDetail = true,
                    state = state,
                    listState = rememberLazyListState(),
                    sources = listOf("wy"),
                    sourceNames = mapOf("wy" to "网易云音乐"),
                    onOpen = {},
                    favoriteKeys = emptySet(),
                    onPlay = { _, _, _ -> },
                    onFavorite = {},
                    onPlayNext = {},
                    onAddToPlaylist = {},
                    onBatchFavorite = {},
                    onBatchAdd = {},
                    gateway = gateway,
                    modifier = Modifier.width(360.dp).height(640.dp),
                )
            }
        }
        // 自动重试后曲目出现，失败态没有留在屏幕上
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodes(hasText("江南")).fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue("失败后应自动重试（至少 2 次取数）", songCalls >= 2)
        compose.onNodeWithText("江南").assertIsDisplayed()
        compose.onNodeWithText("重试").assertDoesNotExist()
    }

    @Test
    fun kuwoShowsJapanKoreaAsOneChip() {
        val state = ArtistUiState()
        val gateway = ArtistGateway(
            artists = { _, _, _, _ -> OnlineArtists.ArtistPage(emptyList(), 1, false) },
        )
        compose.setContent {
            MusicPlayerTheme {
                ArtistSection(
                    showDetail = false,
                    state = state,
                    listState = rememberLazyListState(),
                    sources = listOf("kw"),
                    sourceNames = mapOf("kw" to "酷我音乐"),
                    onOpen = {},
                    favoriteKeys = emptySet(),
                    onPlay = { _, _, _ -> },
                    onFavorite = {},
                    onPlayNext = {},
                    onAddToPlaylist = {},
                    onBatchFavorite = {},
                    onBatchAdd = {},
                    gateway = gateway,
                    modifier = Modifier.width(360.dp).height(640.dp),
                )
            }
        }
        compose.onNodeWithText("日韩").assertIsDisplayed()
        compose.onNodeWithText("日本").assertDoesNotExist()
        compose.onNodeWithText("韩国").assertDoesNotExist()
        compose.onNodeWithText("男").assertIsDisplayed()
        compose.onNodeWithText("全部").assertDoesNotExist()
    }

}
