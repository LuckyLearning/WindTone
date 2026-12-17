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
     * 每个音源（含可 browse 的网易云）都显示搜索框；提交关键词后走 search 而不是 browse，
     * 并且地区/性别 chip 在搜索态隐藏（它们只对热门名单有意义）。
     */
    @Test
    fun searchWorksOnBrowseCapableSource() {
        val state = ArtistUiState().apply { source = "wy" }
        var browseCalls = 0
        var searchKeyword = ""
        val gateway = ArtistGateway(
            artists = { _, _, _, _ ->
                browseCalls++
                OnlineArtists.ArtistPage(listOf(OnlineArtists.Artist("wy", "1", "热门歌手")), 1, false)
            },
            search = { _, keyword, _ ->
                searchKeyword = keyword
                OnlineArtists.ArtistPage(listOf(OnlineArtists.Artist("wy", "2", "周杰伦")), 1, false)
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
        // browse 音源也有搜索框
        compose.onNodeWithTag("artist-search").assertIsDisplayed()
        compose.waitUntil(timeoutMillis = 5_000) { state.artists.isNotEmpty() }
        assertTrue("未搜索时应走 browse", browseCalls > 0 && searchKeyword.isEmpty())
        compose.onNodeWithText("华语").assertIsDisplayed()

        // 提交关键词 → 走 search，地区 chip 消失
        compose.onNodeWithTag("artist-search").performTextInput("周杰伦")
        compose.onNodeWithText("搜索").performClick()
        compose.waitUntil(timeoutMillis = 5_000) {
            searchKeyword == "周杰伦" && state.artists.any { it.name == "周杰伦" }
        }
        // 搜索框和结果行都会带「周杰伦」：搜索框里是我输入的文本，结果行在 artist-list 里。
        // 用 waitUntil 已确认 state.artists 含「周杰伦」，这里再确认列表确实渲染了它。
        assertTrue(
            compose.onAllNodes(hasText("周杰伦")).fetchSemanticsNodes().size >= 2,
        )
        compose.onNodeWithTag("artist-list").assertIsDisplayed()
        compose.onNodeWithText("华语").assertDoesNotExist()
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
