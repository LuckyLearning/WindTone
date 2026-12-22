package com.luckylearning.windtone.ui

import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import com.luckylearning.windtone.data.online.HomeOnlineDiscovery
import com.luckylearning.windtone.data.online.OnlineBoards
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.state.LibraryUiState
import com.luckylearning.windtone.state.PlaybackProgress
import com.luckylearning.windtone.state.PlaylistInfo
import com.luckylearning.windtone.state.PlayerUiState
import com.luckylearning.windtone.ui.home.HomeScreen
import com.luckylearning.windtone.ui.home.TAG_RETRY_SHEETS
import com.luckylearning.windtone.ui.home.TAG_SKELETON_SHEETS
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 首页 V2 的 Compose + Robolectric 回归。
 *
 * 覆盖：正常态真实数据、空曲库扫描引导、暂停 / 播放中继续听去重、
 * 无历史隐藏、点击复用既有导航与播放回调、在线发现入口与真实歌单/榜单卡片。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-w360dp-h900dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private class Recorder {
        var searches = 0
        var sheets = 0
        var boards = 0
        var scans = 0
        var scanScopes = 0
        var playerOpened = 0
        var toggled = 0
        var local = 0
        var favorites = 0
        var recent = 0
        var myLists = 0
        var selectedPlaylist: PlaylistInfo? = null
        var openedOnlineSheet: OnlineSonglists.Sheet? = null
        var openedOnlineBoard: OnlineBoards.Board? = null
        var retrySheets = 0
        val retriedBoards = mutableListOf<OnlineBoards.Board>()
        var played: Triple<List<Song>, Int, String>? = null
    }

    private fun song(id: Long, title: String, artist: String = "测试歌手") = Song(
        id = id,
        uri = Uri.parse("file:///music/$id.mp3"),
        title = title,
        artist = artist,
        album = "本地专辑",
        durationMs = 200_000,
        dateAdded = 1_700_000_000L + id,
        source = SongSource.FOLDER,
    )

    private val historySong = song(1L, "历史曲目")
    private val addedSong = song(2L, "新增曲目")
    private val localSong = song(3L, "曲库曲目")
    private val currentSong = song(4L, "上次播放曲目")

    private fun normalLibrary() = LibraryUiState(
        songs = listOf(localSong),
        libraryLoaded = true,
        playlistsLoaded = true,
        extraRecent = listOf(historySong),
        extraRecentlyAdded = listOf(addedSong),
        playlists = listOf(
            PlaylistInfo(id = 10L, name = "自建列表", songCount = 3, coverSongs = listOf(localSong)),
            PlaylistInfo(id = 11L, name = "收藏的列表", songCount = 8, origin = "KW:123"),
        ),
        favoriteUris = setOf(localSong.stableKey),
    )

    private val progressFlow: StateFlow<PlaybackProgress> = MutableStateFlow(PlaybackProgress())

    private fun render(
        library: LibraryUiState = normalLibrary(),
        player: PlayerUiState = PlayerUiState(),
        discovery: HomeOnlineUiState = HomeOnlineUiState(),
        carMode: Boolean = false,
    ): Recorder {
        val rec = Recorder()
        compose.setContent {
            MusicPlayerTheme(carMode = carMode) {
                HomeScreen(
                    library = library,
                    player = player,
                    progressFlow = progressFlow,
                    onOpenDrawer = {},
                    onSearch = { rec.searches++ },
                    onOpenLocal = { rec.local++ },
                    onOpenFavorites = { rec.favorites++ },
                    onOpenRecent = { rec.recent++ },
                    onOpenMyLists = { rec.myLists++ },
                    onOpenRecentAdded = {},
                    onOpenAllPlaylists = { rec.myLists++ },
                    onOpenOnlineSearch = { rec.searches++ },
                    onOpenOnlineSheets = { rec.sheets++ },
                    onOpenOnlineBoards = { rec.boards++ },
                    onlineDiscovery = discovery,
                    onOpenOnlineSheet = { rec.openedOnlineSheet = it },
                    onOpenOnlineBoard = { rec.openedOnlineBoard = it },
                    onRetryOnlineSheets = { rec.retrySheets++ },
                    onRetryOnlineBoard = { rec.retriedBoards += it },
                    onPlaySongs = { songs, index, origin ->
                        rec.played = Triple(songs, index, origin)
                    },
                    onSongLongPress = {},
                    onOpenPlaylist = { rec.selectedPlaylist = it },
                    onOpenPlayer = { rec.playerOpened++ },
                    onTogglePlay = { rec.toggled++ },
                    onRequestScan = { rec.scans++ },
                    onOpenScanScope = { rec.scanScopes++ },
                )
            }
        }
        compose.waitForIdle()
        return rec
    }

    private fun loadingDiscovery(): HomeOnlineUiState {
        val boards = HomeOnlineDiscovery.fallbackBoards()
        return HomeOnlineUiState(
            expectedBoards = boards,
            boardStates = boards.associate {
                HomeOnlineDiscovery.boardKey(it) to HomeOnlineModuleState(loading = true)
            },
            sheetsState = HomeOnlineModuleState(loading = true),
            cacheReady = false,
        )
    }

    @Test
    fun normalStateShowsRealSectionsAndFiresExistingNavigation() {
        val rec = render()
        compose.onNodeWithText("听风").assertIsDisplayed()
        compose.onNodeWithText("搜索歌曲或歌手").assertIsDisplayed()
        listOf("本地音乐", "我喜欢", "我的列表").forEach {
            compose.onNodeWithText(it).assertIsDisplayed()
        }
        // 「最近播放」同时作为快捷入口与内容分区标题出现
        compose.onAllNodesWithText("最近播放").assertCountEquals(2)
        compose.onNodeWithText("历史曲目").assertIsDisplayed()
        compose.onNodeWithText("新增曲目").assertIsDisplayed()
        compose.onNodeWithText("自建列表").assertIsDisplayed()
        compose.onNodeWithText("收藏的列表").assertIsDisplayed()
        compose.onNodeWithText("在线发现").assertExists()

        compose.onNodeWithText("搜索歌曲或歌手").performClick()
        compose.waitForIdle()
        assertEquals("搜索入口回调", 1, rec.searches)
        compose.onNodeWithText("浏览歌单").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("在线歌单入口回调", 1, rec.sheets)
        compose.onNodeWithText("排行榜").performScrollTo().performClick()
        compose.onNodeWithText("自建列表").performScrollTo().performClick()
        compose.onNodeWithText("历史曲目").performScrollTo().performClick()
        compose.waitForIdle()

        assertEquals(1, rec.sheets)
        assertEquals(1, rec.boards)
        assertEquals(10L, rec.selectedPlaylist?.id)
        assertEquals(listOf(historySong), rec.played?.first)
        assertEquals(0, rec.played?.second)
        assertEquals("最近播放", rec.played?.third)
    }

    @Test
    fun emptyLibraryShowsScanCtaWithoutAutoScan() {
        val rec = render(library = LibraryUiState(libraryLoaded = true, playlistsLoaded = true))
        compose.onNodeWithText("还没有本地音乐").assertIsDisplayed()
        compose.onNodeWithText("扫描设备中的音乐文件，建立你的音乐库。").assertIsDisplayed()
        compose.onNodeWithText("扫描本地音乐").assertIsDisplayed()
        compose.onNodeWithText("查看扫描范围").assertIsDisplayed()
        compose.onNodeWithText("在线发现").assertExists()
        compose.onNodeWithText("最近添加").assertDoesNotExist()
        compose.onNodeWithText("我的歌单").assertDoesNotExist()
        assertEquals("首帧不得自动触发扫描", 0, rec.scans)

        compose.onNodeWithText("扫描本地音乐").performClick()
        compose.onNodeWithText("查看扫描范围").performClick()
        compose.waitForIdle()
        assertEquals(1, rec.scans)
        assertEquals(1, rec.scanScopes)
    }

    @Test
    fun noHistoryHidesRecentSectionWhileKeepingQuickEntry() {
        render(library = normalLibrary().copy(extraRecent = emptyList()))
        // 「最近播放」只作为快捷入口出现一次，没有分区标题；「全部」只剩最近添加、我的歌单与在线热门歌单三处
        compose.onAllNodesWithText("最近播放").assertCountEquals(1)
        compose.onAllNodesWithText("全部").assertCountEquals(3)
        compose.onNodeWithText("新增曲目").assertIsDisplayed()
    }

    @Test
    fun pausedQueueShowsResumeCardAndFiresActions() {
        val rec = render(player = PlayerUiState(current = currentSong, isPlaying = false))
        compose.onNodeWithText("上次播放曲目").assertIsDisplayed()
        compose.onNodeWithText("已暂停").assertIsDisplayed()
        compose.onNodeWithContentDescription("继续播放").performClick()
        compose.onNodeWithText("上次播放曲目").performClick()
        compose.waitForIdle()
        assertEquals(1, rec.toggled)
        assertEquals(1, rec.playerOpened)
    }

    @Test
    fun playingStateFoldsResumeCardWithoutDuplicateControls() {
        render(player = PlayerUiState(current = currentSong, isPlaying = true))
        compose.onNodeWithText("正在播放").assertIsDisplayed()
        compose.onNodeWithText("已暂停").assertDoesNotExist()
        compose.onNodeWithContentDescription("继续播放").assertDoesNotExist()
    }

    @Test
    fun onlineDiscoveryOnlyShowsEntriesWithoutFakeCatalog() {
        render(library = normalLibrary().copy(extraRecent = emptyList(), extraRecentlyAdded = emptyList()))
        compose.onNodeWithText("在线搜索").assertIsDisplayed()
        compose.onNodeWithText("浏览歌单").assertIsDisplayed()
        compose.onNodeWithText("排行榜").assertIsDisplayed()
        // 无在线数据时只显示入口，不虚构歌单 / 榜单 / 播放量
        listOf("飙升榜", "热歌榜", "新歌榜", "QQ音乐", "华语流行精选").forEach {
            compose.onNodeWithText(it).assertDoesNotExist()
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "zh-w360dp-h1600dp-xhdpi")
    fun onlineDiscoveryShowsRealSheetsAndBoardsAndOpensTheirDetails() {
        val sheet = OnlineSonglists.Sheet(
            source = "kw",
            id = "123",
            name = "真实热门歌单",
            playCount = "12.3万",
            total = 30,
        )
        val board = OnlineBoards.Board("kw", "93", "飙升榜")
        val track = OnlineTrack(
            sourceId = "kw",
            songId = "t1",
            title = "真实榜单曲目",
            artist = "真实歌手",
        )
        val rec = render(
            library = normalLibrary().copy(extraRecent = emptyList(), extraRecentlyAdded = emptyList()),
            discovery = HomeOnlineUiState(
                sheets = listOf(sheet),
                boards = listOf(HomeOnlineDiscovery.BoardPreview(board, listOf(track))),
            ),
        )
        compose.onNodeWithText("热门歌单").assertIsDisplayed()
        compose.onNodeWithText("真实热门歌单").assertIsDisplayed()
        compose.onNodeWithText("12.3万").assertIsDisplayed()
        compose.onNodeWithText("在线榜单").assertIsDisplayed()
        compose.onNodeWithText("飙升榜").assertIsDisplayed()
        compose.onNodeWithText("1. 真实榜单曲目 · 真实歌手").assertIsDisplayed()

        compose.onNodeWithText("真实热门歌单").performClick()
        compose.onNodeWithText("飙升榜").performClick()
        compose.waitForIdle()
        assertEquals("kw:123", "${rec.openedOnlineSheet?.source}:${rec.openedOnlineSheet?.id}")
        assertEquals(board, rec.openedOnlineBoard)
    }

    @Test
    fun coldStartBeforeLocalDataDoesNotShowEmptyCta() {
        render(library = LibraryUiState())
        // 本地数据尚未给出结论：不显示误导性的「还没有本地音乐」扫描引导
        compose.onNodeWithText("还没有本地音乐").assertDoesNotExist()
        // 首页框架与快捷入口立即显示，在线模块独立骨架
        compose.onNodeWithText("本地音乐").assertIsDisplayed()
        compose.onNodeWithText("我喜欢").assertIsDisplayed()
        compose.onNodeWithTag(TAG_SKELETON_SHEETS).assertExists()
    }

    @Test
    @Config(sdk = [34], qualifiers = "zh-w360dp-h1600dp-xhdpi")
    fun cachedOnlineContentShowsImmediatelyWithoutSkeleton() {
        val boards = HomeOnlineDiscovery.fallbackBoards()
        val sheet = OnlineSonglists.Sheet(source = "kw", id = "1", name = "缓存歌单", playCount = "3.2万")
        val track = OnlineTrack(sourceId = "kw", songId = "t1", title = "缓存榜单曲目", artist = "歌手")
        render(
            discovery = HomeOnlineUiState(
                sheets = listOf(sheet),
                boards = listOf(HomeOnlineDiscovery.BoardPreview(boards[0], listOf(track))),
                expectedBoards = boards,
                boardStates = boards.associate {
                    HomeOnlineDiscovery.boardKey(it) to HomeOnlineModuleState()
                },
                cacheReady = true,
            ),
        )
        compose.onNodeWithText("缓存歌单").assertExists()
        compose.onNodeWithText("1. 缓存榜单曲目 · 歌手").assertExists()
        compose.onNodeWithTag(TAG_SKELETON_SHEETS).assertDoesNotExist()
        compose.onNodeWithTag(TAG_RETRY_SHEETS).assertDoesNotExist()
    }

    @Test
    @Config(sdk = [34], qualifiers = "zh-w360dp-h1600dp-xhdpi")
    fun onlineLoadingShowsSkeletonWhileLocalContentIsImmediate() {
        val rec = render(discovery = loadingDiscovery())
        // 在线请求耗时再久，本地内容与快捷入口也立即展示
        compose.onNodeWithText("历史曲目").assertIsDisplayed()
        compose.onNodeWithText("新增曲目").assertIsDisplayed()
        compose.onNodeWithText("本地音乐").assertIsDisplayed()
        compose.onNodeWithTag(TAG_SKELETON_SHEETS).assertExists()
        val boards = HomeOnlineDiscovery.fallbackBoards()
        compose.onNodeWithTag(
            "home_online_skeleton_board_${HomeOnlineDiscovery.boardKey(boards[0])}",
        ).assertExists()
        compose.onNodeWithTag(
            "home_online_skeleton_board_${HomeOnlineDiscovery.boardKey(boards[1])}",
        ).assertExists()
        assertEquals(0, rec.scans)
    }

    @Test
    @Config(sdk = [34], qualifiers = "zh-w360dp-h1600dp-xhdpi")
    fun hotSheetsFailureKeepsBoardsAndOffersScopedRetry() {
        val boards = HomeOnlineDiscovery.fallbackBoards()
        val track = OnlineTrack(sourceId = "kw", songId = "t1", title = "榜单仍可看", artist = "歌手")
        val rec = render(
            discovery = HomeOnlineUiState(
                sheetsState = HomeOnlineModuleState(failed = true),
                expectedBoards = boards,
                boards = listOf(HomeOnlineDiscovery.BoardPreview(boards[0], listOf(track))),
                boardStates = boards.associate {
                    HomeOnlineDiscovery.boardKey(it) to HomeOnlineModuleState()
                },
                cacheReady = true,
            ),
        )
        compose.onNodeWithText("1. 榜单仍可看 · 歌手").assertExists()
        compose.onNodeWithTag(TAG_RETRY_SHEETS).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(TAG_RETRY_SHEETS).performClick()
        compose.waitForIdle()
        assertEquals("热门歌单失败不带动榜单", 1, rec.retrySheets)
        assertEquals(0, rec.retriedBoards.size)
    }

    @Test
    @Config(sdk = [34], qualifiers = "zh-w360dp-h1600dp-xhdpi")
    fun boardFailureKeepsSheetsAndOtherBoardAndRetriesOnlyItself() {
        val boards = HomeOnlineDiscovery.fallbackBoards()
        val sheet = OnlineSonglists.Sheet(source = "kw", id = "1", name = "歌单仍在")
        val track = OnlineTrack(sourceId = "kw", songId = "t1", title = "热歌仍可看", artist = "歌手")
        val failedKey = HomeOnlineDiscovery.boardKey(boards[0])
        val rec = render(
            discovery = HomeOnlineUiState(
                sheets = listOf(sheet),
                expectedBoards = boards,
                boards = listOf(HomeOnlineDiscovery.BoardPreview(boards[1], listOf(track))),
                boardStates = mapOf(
                    failedKey to HomeOnlineModuleState(failed = true),
                    HomeOnlineDiscovery.boardKey(boards[1]) to HomeOnlineModuleState(),
                ),
                cacheReady = true,
            ),
        )
        compose.onNodeWithText("歌单仍在").assertExists()
        compose.onNodeWithText("热歌仍可看", substring = true).assertExists()
        compose.onNodeWithTag("home_online_retry_$failedKey").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf(boards[0]), rec.retriedBoards)
        assertEquals(0, rec.retrySheets)
    }

    @Test
    @Config(sdk = [34], qualifiers = "zh-w360dp-h1600dp-xhdpi")
    fun offlineFailureShowsRetryButLocalHomeRemainsUsable() {
        val boards = HomeOnlineDiscovery.fallbackBoards()
        val rec = render(
            discovery = HomeOnlineUiState(
                expectedBoards = boards,
                sheetsState = HomeOnlineModuleState(failed = true),
                boardStates = boards.associate {
                    HomeOnlineDiscovery.boardKey(it) to HomeOnlineModuleState(failed = true)
                },
                cacheReady = true,
            ),
        )
        compose.onNodeWithText("历史曲目").assertIsDisplayed()
        compose.onNodeWithText("自建列表").assertIsDisplayed()
        compose.onNodeWithTag(TAG_RETRY_SHEETS).assertExists()
        compose.onNodeWithTag("home_online_retry_${HomeOnlineDiscovery.boardKey(boards[0])}").assertExists()
        compose.onNodeWithTag(TAG_SKELETON_SHEETS).assertDoesNotExist()
    }

    @Test
    @Config(sdk = [34], qualifiers = "zh-w360dp-h1600dp-xhdpi")
    fun onlineLoadingDoesNotBlockLocalContentWhenPlayerStateChanges() {
        val playerState = mutableStateOf(PlayerUiState())
        val discoveryState = mutableStateOf(loadingDiscovery())
        compose.setContent {
            MusicPlayerTheme {
                HomeScreen(
                    library = normalLibrary(),
                    player = playerState.value,
                    progressFlow = progressFlow,
                    onOpenDrawer = {},
                    onSearch = {},
                    onOpenLocal = {},
                    onOpenFavorites = {},
                    onOpenRecent = {},
                    onOpenMyLists = {},
                    onOpenRecentAdded = {},
                    onOpenAllPlaylists = {},
                    onOpenOnlineSearch = {},
                    onOpenOnlineSheets = {},
                    onOpenOnlineBoards = {},
                    onlineDiscovery = discoveryState.value,
                    onPlaySongs = { _, _, _ -> },
                    onSongLongPress = {},
                    onOpenPlaylist = {},
                    onOpenPlayer = {},
                    onTogglePlay = {},
                    onRequestScan = {},
                    onOpenScanScope = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("历史曲目").assertIsDisplayed()
        compose.onNodeWithTag(TAG_SKELETON_SHEETS).assertExists()

        playerState.value = PlayerUiState(current = currentSong, isPlaying = true, playerExpanded = true)
        compose.waitForIdle()
        compose.onNodeWithText("历史曲目").assertIsDisplayed()
        compose.onNodeWithTag(TAG_SKELETON_SHEETS).assertExists()

        val sheet = OnlineSonglists.Sheet(source = "kw", id = "2", name = "加载完成歌单")
        discoveryState.value = HomeOnlineUiState(
            sheets = listOf(sheet),
            expectedBoards = HomeOnlineDiscovery.fallbackBoards(),
            cacheReady = true,
        )
        compose.waitForIdle()
        compose.onNodeWithText("加载完成歌单").assertExists()
        compose.onNodeWithTag(TAG_SKELETON_SHEETS).assertDoesNotExist()
    }

    @Test
    @Config(sdk = [34], qualifiers = "zh-w360dp-h1600dp-xhdpi")
    fun carModeUsesSameLoadingAndContentSections() {
        render(discovery = loadingDiscovery(), carMode = true)
        compose.onNodeWithText("历史曲目").assertExists()
        compose.onNodeWithText("本地音乐").assertExists()
        compose.onNodeWithTag(TAG_SKELETON_SHEETS).assertExists()
    }
}
