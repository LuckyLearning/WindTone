package com.luckylearning.windtone.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.DownloadRoute
import com.luckylearning.windtone.data.ScanScope
import com.luckylearning.windtone.data.SettingsDefaults
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import com.luckylearning.windtone.data.online.OnlineArtists
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.data.online.script.LxLoadReport
import com.luckylearning.windtone.data.online.script.LxScript
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.lyrics.LyricLine
import com.luckylearning.windtone.lyrics.LyricSource
import com.luckylearning.windtone.lyrics.Lyrics
import com.luckylearning.windtone.overlay.LyricOverlayBus
import com.luckylearning.windtone.state.FolderItem
import com.luckylearning.windtone.state.GroupInfo
import com.luckylearning.windtone.state.LibraryUiState
import com.luckylearning.windtone.state.LibraryView
import com.luckylearning.windtone.state.OverlayUiState
import com.luckylearning.windtone.state.PlaybackProgress
import com.luckylearning.windtone.state.PlayerUiState
import com.luckylearning.windtone.state.PlaylistInfo
import com.luckylearning.windtone.state.UpdateUiState
import com.luckylearning.windtone.state.VirtualPlaylist
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 把真实 Composable 画成白天 / 黑夜截图。
 *
 * 这是 JVM 上的 Robolectric 渲染，不是效果图看板，也不是模拟器。
 * 图片写到 `app/build/screenshots/apple-style/`。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppleStyleScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun capturePhoneSurfaces() {
        val out = File("build/screenshots/apple-style").apply { mkdirs() }
        var dark by mutableStateOf(false)
        var page by mutableIntStateOf(0)
        val songlist = songlistState()
        val library = folderLibrary()
        compose.setContent {
            MusicPlayerTheme(darkTheme = dark) {
                // 与 MainScreen 相同：Surface 会按背景亮度设置 LocalContentColor。
                // 只铺 Box.background 时，没写 color 的文字会停在默认黑色。
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    when (page) {
                        0 -> LibraryDrawer(
                            open = true,
                            currentView = LibraryView.SONGS,
                            onSelectView = {},
                            onOpenScanScope = {},
                            onOpenSettings = {},
                            onOpenOnline = {},
                            onSelectLx = {},
                            lxSection = LxSection.SHEETS,
                            onClose = {},
                        )
                        1 -> PlaylistPage(songlist)
                        2 -> DetailPage()
                        3 -> ListsPage()
                        4 -> SearchPage()
                        5 -> LocalPage(library)
                        6 -> PlayerPage()
                        7 -> SettingsShot()
                        8 -> DialogPage()
                        9 -> BoardsPage()
                        10 -> ArtistsPage()
                        11 -> SourcesPage()
                        12 -> AliyunPage()
                        13 -> SettingsShot(com.luckylearning.windtone.ui.SettingsPage.APPEARANCE)
                        else -> MenuPage(library)
                    }
                }
            }
        }
        compose.waitForIdle()
        listOf(false, true).forEach { night ->
            dark = night
            val suffix = if (night) "dark" else "light"
            compose.waitForIdle()
            pages.forEachIndexed { index, name ->
                page = index
                compose.waitForIdle()
                saveWindow(File(out, "$name-$suffix.png"), dialog = name == "dialog", menu = name == "menu")
            }
            page = 1
            compose.waitForIdle()
            listOf("我的收藏", "最近播放", "边播边存", "本地音乐", "歌手", "排行榜", "酷我", "全部", "最新", "最热")
                .forEach { compose.onNodeWithText(it, substring = true).assertExists() }
            page = 0
            compose.waitForIdle()
            listOf("搜索", "歌单", "排行榜", "我的列表", "扫描范围", "设置")
                .forEach { compose.onNodeWithText(it, substring = true).assertExists() }
            // 阿里云盘已收进设置 → 实验室，不再出现在抽屉
            compose.onNodeWithText("阿里云盘", substring = true).assertDoesNotExist()
            page = 2
            compose.waitForIdle()
            // 歌单详情头部两行：第一行「播放全部 + 随机播放」，第二行「更新 / 取消收进 / 订阅 / 下载」。
            val play = compose.onNodeWithText("播放全部").fetchSemanticsNode()
            val shuffle = compose.onNodeWithText("随机播放").fetchSemanticsNode()
            val unsave = compose.onNodeWithText("取消收进").fetchSemanticsNode()
            assertTrue(
                "播放全部与随机播放不在同一行 ${play.positionInRoot.y} ${shuffle.positionInRoot.y}",
                kotlin.math.abs(play.positionInRoot.y - shuffle.positionInRoot.y) < 24f &&
                    shuffle.positionInRoot.x > play.positionInRoot.x,
            )
            assertTrue(
                "收进我的列表应排在播放行下方 ${play.positionInRoot.y} ${unsave.positionInRoot.y}",
                unsave.positionInRoot.y > play.positionInRoot.y + 24f,
            )
            page = 5
            compose.waitForIdle()
            compose.onNodeWithText("本地音乐").assertExists()
            compose.onNodeWithText("wt", substring = true).assertExists()
        }
    }

    private fun saveWindow(file: File, dialog: Boolean, menu: Boolean = false) {
        val decor = if (dialog) {
            org.robolectric.shadows.ShadowDialog.getLatestDialog()?.window?.decorView
                ?: compose.activity.window.decorView
        } else {
            compose.activity.window.decorView
        }
        val width = decor.width.coerceAtLeast(1)
        val height = decor.height.coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        decor.draw(canvas)
        if (menu) {
            extraWindows().forEach { view ->
                if (view !== decor && view.width > 0 && view.height > 0) {
                    val loc = IntArray(2)
                    view.getLocationOnScreen(loc)
                    canvas.save()
                    canvas.translate(loc[0].toFloat(), loc[1].toFloat())
                    view.draw(canvas)
                    canvas.restore()
                }
            }
        }
        bitmap.save(file)
    }

    private fun extraWindows(): List<android.view.View> = try {
        val global = Class.forName("android.view.WindowManagerGlobal")
            .getMethod("getInstance")
            .invoke(null)
        val field = global.javaClass.getDeclaredField("mViews")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        (field.get(global) as List<android.view.View>)
    } catch (_: Throwable) {
        emptyList()
    }

    private fun Bitmap.save(file: File) {
        file.outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}

private val pages = listOf(
    "drawer",
    "playlist",
    "detail",
    "lists",
    "search",
    "local",
    "player",
    "settings",
    "dialog",
    "boards",
    "artists",
    "sources",
    "aliyun",
    "settings-appearance",
    "menu",
)

@androidx.compose.runtime.Composable
private fun PhoneShell(
    toolbar: Boolean = true,
    mini: Boolean = true,
    title: String? = null,
    sourceCount: Int? = null,
    /** 搜索 / 排行榜 / 我的列表这类子页：左边返回，右边菜单，标题夹在中间。 */
    showBack: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val song = fakeSong(7, "萱草花")
    Column(Modifier.fillMaxSize()) {
        if (toolbar) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {}) {
                    Icon(
                        if (showBack) Icons.AutoMirrored.Filled.ArrowBack else AppIcons.Menu,
                        contentDescription = if (showBack) "返回" else "菜单",
                    )
                }
                if (title != null) {
                    Box(Modifier.weight(1f)) {
                        PhonePinnedTitle(title, sourceCount)
                    }
                } else if (showBack) {
                    Spacer(Modifier.weight(1f))
                }
                if (showBack) {
                    IconButton(onClick = {}) {
                        Icon(AppIcons.Menu, contentDescription = "打开菜单")
                    }
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth(), content = content)
        if (mini) {
            MiniPlayer(
                song = song,
                isPlaying = true,
                progressFlow = MutableStateFlow(PlaybackProgress(90_000, 210_000, 120_000)),
                onExpand = {},
                onToggle = {},
                onNext = {},
                onPrevious = {},
                onSeek = {},
                onToggleFavorite = {},
            )
        }
    }
}

@androidx.compose.runtime.Composable
private fun PlaylistPage(state: SonglistUiState) {
    val grid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    PhoneShell(title = "歌单", sourceCount = 6) {
        SonglistPane(
            state = state,
            gridState = grid,
            onOpen = {},
            recent = listOf(OnlineSonglists.Sheet("kw", "r1", "开口即惊艳")),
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
            modifier = Modifier.weight(1f),
        )
    }
}

@androidx.compose.runtime.Composable
private fun DetailPage() {
    SheetDetailPane(
        sheet = OnlineSonglists.Sheet(
            source = "kw",
            id = "9",
            name = "开口即惊艳！好评如潮的神仙歌曲",
            author = "夏末",
            playCount = "344.2万",
            total = 261,
        ),
        tracks = listOf(
            OnlineTrack("kw", "1", "爱情讯息", "郭静", durationMs = 280_000),
            OnlineTrack("kw", "2", "善后", "马师傅", durationMs = 254_000),
            OnlineTrack("kw", "3", "深海漫游指南", "梓渝", durationMs = 210_000),
        ),
        loading = false,
        error = null,
        saving = false,
        saved = true,
        songTotal = 261,
        onPlay = { _, _ -> },
        onFavorite = {},
        onSaveToList = {},
        onUnsave = {},
    )
}

@androidx.compose.runtime.Composable
private fun ListsPage() {
    val song = fakeSong(1, "最初的记忆")
    PhoneShell(title = "我的列表", sourceCount = 6, showBack = true) {
        MyListsPane(
            playlists = listOf(PlaylistInfo(8, "助眠AsMr", 10, listOf(song))),
            loading = false,
            virtuals = listOf(
                MineVirtualRow(VirtualPlaylist.FAVORITES, R.string.vp_favorites, listOf(song), 2),
                MineVirtualRow(VirtualPlaylist.RECENT, R.string.vp_recent, listOf(song), 54),
                MineVirtualRow(VirtualPlaylist.DOWNLOADS, R.string.vp_downloads, listOf(song), 43),
            ),
            onOpenVirtual = {},
            onOpenPlaylist = {},
        )
    }
}

@androidx.compose.runtime.Composable
private fun SearchPage() {
    val listState = rememberLazyListState()
    PhoneShell(title = "搜索", sourceCount = 6, showBack = true) {
        SearchBody(
            listState = listState,
            keyword = "",
            onKeyword = {},
            searching = false,
            onSearch = {},
            selectedSource = "all",
            onSelectSource = {},
            searched = false,
            results = emptyList(),
            loadingMore = emptyMap(),
            onLoadMore = {},
            onPlay = { _, _ -> },
            onFavorite = {},
        )
    }
}

@androidx.compose.runtime.Composable
private fun LocalPage(library: LibraryUiState) {
    PhoneShell(toolbar = false) {
        LibraryHeader(
            library = library,
            granted = true,
            onOpenDrawer = {},
            onQuery = {},
            onSort = {},
            onFormatFilter = {},
            onRequestPermission = {},
            onImportFolder = {},
            onRescan = {},
            onRefreshLyrics = {},
            onDeepScan = {},
            onSelectView = {},
            onSubmitSearch = {},
            onClearSearchHistory = {},
            onOpenScanScope = {},
            onFullScan = {},
            onOpenReport = {},
        )
        GroupListView(library = library, onOpen = {})
    }
}

@androidx.compose.runtime.Composable
private fun PlayerPage() {
    val song = fakeSong(9, "千年の暁")
    PlayerScreen(
        state = PlayerUiState(
            current = song,
            isPlaying = true,
            durationMs = 272_000,
            lyrics = Lyrics(
                lines = listOf(
                    LyricLine(0, "Honor binds me unto errant kin"),
                    LyricLine(4_000, "Yea if here I find my end"),
                    LyricLine(8_000, "一念に流すは 濃い紅の涙よ"),
                    LyricLine(12_000, "陽炎の如く消えた"),
                ),
                synced = true,
                source = LyricSource.EMBEDDED,
            ),
            playerPane = 2,
            queueSize = 3,
        ),
        progressFlow = MutableStateFlow(PlaybackProgress(8_500, 272_000, 20_000)),
        onClose = {},
        onToggle = {},
        onNext = {},
        onPrevious = {},
        onSeekTo = {},
        onCyclePlayMode = {},
        onLyricOffset = {},
        onResetLyricOffset = {},
        onLyricScale = {},
        onShowQueue = {},
        onSleep = {},
        onSleepEndOfSong = {},
        onSleepEndOfAlbum = {},
        onSleepEndOfQueue = {},
        onSleepAfterSongs = {},
        onCancelSleep = {},
        onExportLyrics = {},
    )
}

@androidx.compose.runtime.Composable
internal fun SettingsShot(initial: com.luckylearning.windtone.ui.SettingsPage = com.luckylearning.windtone.ui.SettingsPage.ROOT) {
    SettingsScreen(
        initialPage = initial,
        library = LibraryUiState(),
        player = PlayerUiState(),
        update = UpdateUiState(),
        dynamicTheme = SettingsDefaults.DYNAMIC_THEME,
        autoCheckUpdate = true,
        downloadRoute = DownloadRoute.AUTO,
        crashLogCount = 0,
        crashLogText = null,
        onClose = {},
        onDynamicTheme = {},
        onCarMode = {},
        onLyricOverlay = {},
        onLyricOverlayLines = {},
        onLyricOverlayFullHeight = {},
        onLyricOverlayFullWidthPercent = {},
        onLyricOverlayFullOffsetPercent = {},
        onLyricOverlayShowTitle = {},
        onLyricOverlayTitleSp = {},
        onLyricOverlayTextSp = {},
        onLyricOverlayAlign = {},
        onLyricOverlayPauseMode = {},
        onLyricOverlayWidthPercent = {},
        onLyricOverlayTextColor = {},
        onLyricOverlayBoxHeightPercent = {},
        onLyricOverlayFullHeightPercent = {},
        onLyricOverlayXPercent = {},
        onLyricOverlayYPercent = {},
        onLyricOverlayFullYPercent = {},
        onLyricOverlayBgColor = {},
        onLyricOverlayBgAlphaPercent = {},
        onLyricOverlayCornerRadiusDp = {},
        onLyricOverlayBorderWidthDp = {},
        onLyricOverlayBorderColor = {},
        onLyricOverlayLineSpacingDp = {},
        onLyricOverlayCurrentColor = {},
        onLyricOverlayDimPercent = {},
        onLyricOverlayStrokeWidthDp = {},
        onLyricOverlayStrokeColor = {},
        onLyricOverlayFadeMs = {},
        onLyricOverlayTitleMode = {},
        onLyricOverlayHiddenApps = {},
        onForegroundLogEnabled = {},
        onDebugUnlocked = {},
        onOverlayEditing = {},
        onOverlayPreview = {},
        onTestBootPlayback = {},
        canDrawOverlay = false,
        overlayHealth = LyricOverlayBus.Health(),
        onLyricScale = {},
        onLyricTapSeeks = {},
        onAutoResume = {},
        onAutoPlayOnBoot = {},
        onClearStats = {},
        maintenance = null,
        onRefreshMaintenance = {},
        onCleanupMissingSongs = {},
        onClearCoverCache = {},
        onResetUserData = {},
        onResetLibrary = {},
        onRestoreExcluded = {},
        onOpenReport = {},
        onOpenDuplicates = {},
        onOpenStats = {},
        onOpenPlayer = {},
        minSongDurationSec = 60,
        onMinSongDurationSec = {},
        scanBlocklist = emptySet(),
        onScanBlocklist = {},
        onLoadCrashLog = {},
        onExportCrashLog = {},
        onClearCrashLog = {},
        onCheckUpdate = {},
        onDownloadUpdate = {},
        onInstallUpdate = {},
        onGrantInstallPermission = {},
        onAutoCheckUpdate = {},
        onDownloadRoute = {},
        onOpenReleasePage = {},
        onIgnoreUpdate = {},
        onDismissUpdateDialog = {},
    )
}

@androidx.compose.runtime.Composable
private fun BoardsPage() {
    val listState = rememberLazyListState()
    PhoneShell(title = "排行榜", sourceCount = 6, showBack = true) {
        com.luckylearning.windtone.ui.BoardsList(
            listState = listState,
            source = "kw",
            onSelectSource = {},
            onOpen = {},
        )
    }
}

@androidx.compose.runtime.Composable
private fun ArtistsPage() {
    val state = ArtistUiState().apply {
        artists = listOf(
            OnlineArtists.Artist("kw", "1", "周杰伦", songCount = 800),
            OnlineArtists.Artist("kw", "2", "林俊杰", songCount = 420),
        )
        loadedKey = filterKey()
        loading = false
    }
    val listState = rememberLazyListState()
    PhoneShell(title = "歌手", sourceCount = 6, showBack = true) {
        ArtistSection(
            showDetail = false,
            state = state,
            listState = listState,
            sources = listOf(state.source),
            sourceNames = mapOf(state.source to "酷我"),
            onOpen = {},
            favoriteKeys = emptySet(),
            onPlay = { _, _, _ -> },
            onFavorite = {},
            onPlayNext = {},
            onAddToPlaylist = {},
            onBatchFavorite = {},
            onBatchAdd = {},
            gateway = ArtistGateway(
                artists = { _, _, _, _ -> OnlineArtists.ArtistPage(state.artists, 1, false) },
            ),
        )
    }
}

@androidx.compose.runtime.Composable
private fun SourcesPage() {
    PhoneShell(title = "音源管理", showBack = true) {
        SourceManagerPage(
            scripts = listOf(LxScript(id = "custom:1", name = "示例源", code = "function(){}", enabled = true)),
            report = LxLoadReport(1, listOf("kw"), emptyList()),
            choices = listOf(
                PlatformChoice(
                    platform = "kw",
                    title = "酷我音乐",
                    selected = null,
                    options = listOf("custom:1" to "示例源"),
                ),
            ),
            onChooseSource = { _, _ -> },
            onMove = { _, _ -> },
            onImport = { _, _ -> ImportOutcome.Success("示例源") },
            onImportCatalog = { _, _ -> ImportOutcome.Success("示例源") },
            onToggle = {},
            onDelete = {},
            onReload = {},
        )
    }
}

@androidx.compose.runtime.Composable
private fun AliyunPage() {
    AliyunPanPage(onPlay = { _, _ -> }, onClose = {}, onOpenDrawer = {})
}

@androidx.compose.runtime.Composable
private fun MenuPage(library: LibraryUiState) {
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {}) {
                Icon(AppIcons.Menu, contentDescription = "菜单")
            }
            Box(Modifier.weight(1f)) {
                PhonePinnedTitle("本地音乐")
            }
        }
        LibraryToolsMenu(
            expanded = true,
            onDismiss = {},
            library = library,
            granted = true,
            actions = LibraryToolsActions(
                onOpenScanScope = {},
                onRescan = {},
                onFullScan = {},
                onImportFolder = {},
                onRequestPermission = {},
                onRefreshLyrics = {},
                onDeepScan = {},
                onOpenReport = {},
            ),
        )
    }
}

@androidx.compose.runtime.Composable
private fun DialogPage() {
    ScanScopeSheet(
        current = ScanScope.FOLDERS,
        folders = listOf(FolderItem("content://wt", "wt", "/music/wt", 43)),
        onFullScan = {},
        onPickFolder = {},
        onUseFolders = {},
        onRemoveFolder = {},
        onToggleExcluded = { _, _ -> },
        onDismiss = {},
    )
}

private fun songlistState(): SonglistUiState {
    val state = SonglistUiState()
    state.tagsLoadedFor = state.source
    state.groups = listOf(
        OnlineSonglists.TagGroup("热门", listOf(OnlineSonglists.Tag("9", "流行"))),
    )
    state.sheets = listOf(
        OnlineSonglists.Sheet("kw", "1", "夏日歌单", author = "听风"),
        OnlineSonglists.Sheet("kw", "2", "夜车歌单", author = "听风"),
    )
    state.loadedKey = state.buildKey(state.source, state.tagId, state.sort)
    state.scrolledKey = state.loadedKey
    state.loading = false
    state.hasMore = false
    return state
}

private fun folderLibrary(): LibraryUiState {
    val sample = fakeSong(1, "最初的记忆")
    val songs = List(43) { fakeSong(it.toLong(), "曲$it") }
    return LibraryUiState(
        songs = songs,
        visible = songs,
        view = LibraryView.FOLDER,
        scanScope = ScanScope.FOLDERS,
        folderCount = 1,
        libraryLoaded = true,
        groups = listOf(GroupInfo("wt", "wt", "43 首", 43, sample)),
    )
}

private fun fakeSong(id: Long, title: String) = Song(
    id = id,
    uri = Uri.parse("file:///music/$id.mp3"),
    title = title,
    artist = "徐佳莹",
    album = "本地",
    durationMs = 200_000,
    source = SongSource.FOLDER,
)
