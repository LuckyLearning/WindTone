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
import com.luckylearning.windtone.ui.home.HomeScreen
import com.luckylearning.windtone.ui.home.TAG_RETRY_SHEETS
import com.luckylearning.windtone.ui.home.TAG_SKELETON_SHEETS
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 发现页 V2（Ardot 终稿 ①）的 Compose + Robolectric 回归。
 *
 * 覆盖：顶栏工具抽屉 / 搜索 / 继续播放、Banner、四宫格、分类 chips、
 * 空曲库扫描引导、在线发现与最近添加、不虚构在线数据、
 * 在线骨架与独立重试、车机复用同一发现页。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-w360dp-h900dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private class Recorder {
        var drawer = 0
        var searches = 0
        var continuePlay = 0
        var sheets = 0
        var boards = 0
        var scans = 0
        var scanScopes = 0
        var recentAdded = 0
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

    private val addedSong = song(2L, "新增曲目")

    private fun normalLibrary() = LibraryUiState(
        songs = listOf(song(3L, "曲库曲目")),
        libraryLoaded = true,
        playlistsLoaded = true,
        extraRecentlyAdded = listOf(addedSong),
        favoriteUris = setOf(song(3L, "曲库曲目").stableKey),
    )

    private fun render(
        library: LibraryUiState = normalLibrary(),
        discovery: HomeOnlineUiState = HomeOnlineUiState(),
        carMode: Boolean = false,
    ): Recorder {
        val rec = Recorder()
        compose.setContent {
            MusicPlayerTheme(carMode = carMode) {
                HomeScreen(
                    library = library,
                    onOpenDrawer = { rec.drawer++ },
                    onSearch = { rec.searches++ },
                    onOpenLocal = {},
                    onOpenFavorites = {},
                    onOpenRecent = {},
                    onOpenMyLists = {},
                    onOpenRecentAdded = { rec.recentAdded++ },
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
                    onOpenPlaylist = {},
                    onRequestScan = { rec.scans++ },
                    onOpenScanScope = { rec.scanScopes++ },
                    onContinuePlay = { rec.continuePlay++ },
                    onOpenAliyun = {},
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
        compose.onNodeWithText("搜索本地与在线音乐").assertIsDisplayed()
        compose.onNodeWithContentDescription("继续播放").assertIsDisplayed()
        compose.onNodeWithContentDescription("打开工具与设置").assertExists()
        compose.onNodeWithText("把喜欢的歌，\n都装进风里").assertIsDisplayed()
        // chips 与四宫格各有一处「排行榜 / 歌单」，「最近添加」另有内容分区标题
        listOf("排行榜", "歌单", "最近添加").forEach {
            compose.onAllNodesWithText(it).assertCountEquals(2)
        }
        compose.onNodeWithText("阿里云盘").assertIsDisplayed()
        compose.onAllNodesWithText("在线发现").assertCountEquals(2)
        compose.onNodeWithText("热门歌单").assertExists()
        compose.onNodeWithText("新增曲目").assertExists()

        compose.onNodeWithText("搜索本地与在线音乐").performClick()
        compose.onNodeWithContentDescription("打开工具与设置").performClick()
        compose.onNodeWithContentDescription("继续播放").performClick()
        compose.waitForIdle()
        assertEquals("顶栏搜索入口", 1, rec.searches)
        assertEquals("左上角工具抽屉入口", 1, rec.drawer)
        assertEquals("继续播放入口", 1, rec.continuePlay)

        // 「全部」节点顺序：Banner、热门歌单、最近添加（expectedBoards 为空，无线上榜单）
        compose.onAllNodesWithText("全部")[2].performScrollTo().performClick()
        compose.onNodeWithText("新增曲目").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(1, rec.recentAdded)
        assertEquals(listOf(addedSong), rec.played?.first)
        assertEquals(0, rec.played?.second)
        assertEquals("最近添加", rec.played?.third)
    }

    @Test
    fun emptyLibraryShowsScanCtaWithoutAutoScan() {
        val rec = render(library = LibraryUiState(libraryLoaded = true, playlistsLoaded = true))
        compose.onNodeWithText("还没有本地音乐").assertIsDisplayed()
        compose.onNodeWithText("扫描设备中的音乐文件，建立你的音乐库。").assertIsDisplayed()
        compose.onNodeWithText("扫描本地音乐").assertIsDisplayed()
        compose.onNodeWithText("查看扫描范围").assertIsDisplayed()
        compose.onAllNodesWithText("在线发现").assertCountEquals(2)
        compose.onNodeWithText("新增曲目").assertDoesNotExist()
        assertEquals("首帧不得自动触发扫描", 0, rec.scans)

        compose.onNodeWithText("扫描本地音乐").performClick()
        compose.onNodeWithText("查看扫描范围").performClick()
        compose.waitForIdle()
        assertEquals(1, rec.scans)
        assertEquals(1, rec.scanScopes)
    }

    @Test
    fun noRecentAddedHidesRecentSectionWhileKeepingQuickEntry() {
        render(library = normalLibrary().copy(extraRecentlyAdded = emptyList()))
        // 「最近添加」仍作为四宫格快捷入口出现，但没有内容分区与曲目行
        compose.onNodeWithText("新增曲目").assertDoesNotExist()
        // 「全部」只剩 Banner 与热门歌单两处
        compose.onAllNodesWithText("全部").assertCountEquals(2)
        compose.onNodeWithText("最近添加").assertExists()
    }

    @Test
    fun homeNeverRendersLegacyResumeCard() {
        // 当前曲目/进度由全局 NowPlayingBar 承载，发现页顶栏只放语义明确的「继续播放」按钮
        render()
        compose.onNodeWithText("已暂停").assertDoesNotExist()
        compose.onNodeWithText("正在播放").assertDoesNotExist()
        compose.onNodeWithContentDescription("继续播放").assertIsDisplayed()
        // V2 不再有旧版「最近播放」内容分区，仅保留分类 chip
        compose.onAllNodesWithText("最近播放").assertCountEquals(1)
    }

    @Test
    fun onlineDiscoveryWithoutCatalogShowsNoDuplicateEntriesOrFakeData() {
        render(library = normalLibrary().copy(extraRecentlyAdded = emptyList()))
        // 旧版「在线搜索 / 浏览歌单」重复快捷按钮已移除
        listOf("在线搜索", "浏览歌单", "为你推荐歌单", "每日推荐").forEach {
            compose.onNodeWithText(it).assertDoesNotExist()
        }
        // 无在线数据时也不虚构歌单 / 榜单 / 播放量
        listOf("飙升榜", "热歌榜", "新歌榜", "QQ音乐", "华语流行精选", "12.3万").forEach {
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
            library = normalLibrary().copy(extraRecentlyAdded = emptyList()),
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

        // 「全部」节点顺序：Banner、热门歌单、在线榜单
        compose.onAllNodesWithText("全部")[1].performScrollTo().performClick()
        compose.onAllNodesWithText("全部")[2].performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(1, rec.sheets)
        assertEquals(1, rec.boards)
    }

    @Test
    fun coldStartBeforeLocalDataDoesNotShowEmptyCta() {
        render(library = LibraryUiState())
        // 本地数据尚未给出结论：不显示误导性的「还没有本地音乐」扫描引导
        compose.onNodeWithText("还没有本地音乐").assertDoesNotExist()
        // 发现页框架与四宫格立即显示，在线模块独立骨架
        compose.onNodeWithText("搜索本地与在线音乐").assertIsDisplayed()
        compose.onNodeWithText("最近添加").assertIsDisplayed()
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
        // 在线请求耗时再久，本地「最近添加」与框架入口也立即展示
        compose.onNodeWithText("新增曲目").assertIsDisplayed()
        compose.onNodeWithText("搜索本地与在线音乐").assertIsDisplayed()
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
        compose.onNodeWithText("新增曲目").assertIsDisplayed()
        compose.onAllNodesWithText("最近添加").assertCountEquals(2)
        compose.onNodeWithTag(TAG_RETRY_SHEETS).assertExists()
        compose.onNodeWithTag("home_online_retry_${HomeOnlineDiscovery.boardKey(boards[0])}").assertExists()
        compose.onNodeWithTag(TAG_SKELETON_SHEETS).assertDoesNotExist()
    }

    @Test
    @Config(sdk = [34], qualifiers = "zh-w360dp-h1600dp-xhdpi")
    fun onlineLoadingDoesNotBlockLocalContent() {
        val discoveryState = mutableStateOf(loadingDiscovery())
        compose.setContent {
            MusicPlayerTheme {
                HomeScreen(
                    library = normalLibrary(),
                    onOpenDrawer = {},
                    onSearch = {},
                    onOpenLocal = {},
                    onOpenFavorites = {},
                    onOpenRecent = {},
                    onOpenMyLists = {},
                    onOpenRecentAdded = {},
                    onOpenOnlineSheets = {},
                    onOpenOnlineBoards = {},
                    onlineDiscovery = discoveryState.value,
                    onPlaySongs = { _, _, _ -> },
                    onSongLongPress = {},
                    onOpenPlaylist = {},
                    onRequestScan = {},
                    onOpenScanScope = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("新增曲目").assertIsDisplayed()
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
    fun homeTabsSwitchInPlaceWithoutOpeningNewPages() {
        val recent = song(9L, "最近听过")
        val tab = mutableStateOf(0)
        val rec = Recorder()
        compose.setContent {
            MusicPlayerTheme {
                HomeScreen(
                    library = normalLibrary().copy(extraRecent = listOf(recent)),
                    tab = tab.value,
                    onSelectTab = { tab.value = it },
                    onOpenDrawer = {},
                    onSearch = {},
                    onOpenLocal = {},
                    onOpenFavorites = {},
                    onOpenRecent = {},
                    onOpenMyLists = {},
                    onOpenRecentAdded = { rec.recentAdded++ },
                    onOpenOnlineSheets = { rec.sheets++ },
                    onOpenOnlineBoards = { rec.boards++ },
                    onPlaySongs = { songs, index, origin ->
                        rec.played = Triple(songs, index, origin)
                    },
                    onSongLongPress = {},
                    onOpenPlaylist = {},
                    onRequestScan = {},
                    onOpenScanScope = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("把喜欢的歌，\n都装进风里").assertIsDisplayed()

        // 切「最近播放」：只换内容区，不触发任何整页跳转回调，标签栏仍在（外壳没重建）
        compose.onNodeWithText("最近播放").performClick()
        compose.waitForIdle()
        assertEquals(3, tab.value)
        compose.onNodeWithText("最近听过").assertIsDisplayed()
        compose.onNodeWithText("把喜欢的歌，\n都装进风里").assertDoesNotExist()
        compose.onNodeWithText("排行榜").assertIsDisplayed()
        assertEquals("切标签不得触发页面跳转", 0, rec.recentAdded + rec.sheets + rec.boards)

        // 最近播放里点一首：按整份历史入队
        compose.onNodeWithText("最近听过").performClick()
        compose.waitForIdle()
        assertEquals(listOf(recent), rec.played?.first)
        assertEquals(0, rec.played?.second)
        assertEquals("最近播放", rec.played?.third)

        // 切回「推荐」
        compose.onNodeWithText("推荐").performClick()
        compose.waitForIdle()
        assertEquals(0, tab.value)
        compose.onNodeWithText("把喜欢的歌，\n都装进风里").assertIsDisplayed()
        compose.onNodeWithText("最近听过").assertDoesNotExist()

        // 切「排行榜」：页内展示榜单，不离开发现页（四宫格也有同名入口，取标签栏第一个）
        compose.onAllNodesWithText("排行榜")[0].performClick()
        compose.waitForIdle()
        assertEquals(1, tab.value)
        compose.onNodeWithText("会员畅听榜").assertExists()
        compose.onNodeWithText("把喜欢的歌，\n都装进风里").assertDoesNotExist()
        assertEquals(0, rec.boards)
    }

    @Test
    fun recentTabShowsEmptyHintWithoutHistory() {
        compose.setContent {
            MusicPlayerTheme {
                HomeScreen(
                    library = normalLibrary().copy(extraRecent = emptyList()),
                    tab = 3,
                    onSelectTab = {},
                    onOpenDrawer = {},
                    onSearch = {},
                    onOpenLocal = {},
                    onOpenFavorites = {},
                    onOpenRecent = {},
                    onOpenMyLists = {},
                    onOpenRecentAdded = {},
                    onOpenOnlineSheets = {},
                    onOpenOnlineBoards = {},
                    onPlaySongs = { _, _, _ -> },
                    onSongLongPress = {},
                    onOpenPlaylist = {},
                    onRequestScan = {},
                    onOpenScanScope = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("还没有播放记录，听几首歌就会出现在这里").assertIsDisplayed()
        compose.onNodeWithText("排行榜").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "zh-w360dp-h1600dp-xhdpi")
    fun carModeUsesSameLoadingAndContentSections() {
        render(discovery = loadingDiscovery(), carMode = true)
        compose.onNodeWithText("新增曲目").assertExists()
        compose.onNodeWithText("搜索本地与在线音乐").assertExists()
        compose.onNodeWithTag(TAG_SKELETON_SHEETS).assertExists()
    }
}
