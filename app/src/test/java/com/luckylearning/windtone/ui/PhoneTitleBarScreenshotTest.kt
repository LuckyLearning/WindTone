package com.luckylearning.windtone.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import com.luckylearning.windtone.data.online.OnlineArtists
import com.luckylearning.windtone.data.online.script.LxLoadReport
import com.luckylearning.windtone.data.online.script.LxScript
import com.luckylearning.windtone.state.LibraryUiState
import com.luckylearning.windtone.state.LibraryView
import com.luckylearning.windtone.state.PlaylistInfo
import com.luckylearning.windtone.state.VirtualPlaylist
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 手机顶栏：标题和「已加载 N 个平台」跟返回 / 菜单同一行。
 *
 * 画在应用自己的 Surface 里，白天 / 黑夜的文字色跟真机一致。
 * 360dp 是普通手机里偏窄的一档，左右都有按钮时最容易把标题挤掉。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneTitleBarScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun capturePinnedTitlesAt360() {
        capture(widthTag = "360", saveAll = true)
    }

    @Test
    @Config(qualifiers = "zh-rCN-w412dp-h892dp-xhdpi")
    fun capturePinnedTitlesAt412() {
        capture(widthTag = "412", saveAll = false)
    }

    private fun capture(widthTag: String, saveAll: Boolean) {
        val out = File("/opt/cursor/artifacts").apply { mkdirs() }
        var dark by mutableStateOf(false)
        var page by mutableIntStateOf(0)
        var fullWidths by mutableStateOf(mapOf<String, Int>())
        val library = libraryState()
        compose.setContent {
            MusicPlayerTheme(darkTheme = dark) {
                val measurer = rememberTextMeasurer()
                val titleStyle = MaterialTheme.typography.titleLarge
                val countStyle = MaterialTheme.typography.labelSmall
                fullWidths = (titles + countLabel).associateWith { text ->
                    measurer.measure(
                        text = text,
                        style = if (text == countLabel) countStyle else titleStyle,
                        overflow = TextOverflow.Clip,
                        maxLines = 1,
                    ).size.width
                }
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    when (page) {
                        0 -> OnlineTitlePage("搜索", 6, dark) { SearchSlice() }
                        1 -> OnlineTitlePage("排行榜", 6, dark) { BoardsSlice() }
                        2 -> OnlineTitlePage("我的列表", 6, dark) { ListsSlice() }
                        3 -> OnlineTitlePage("歌手", 6, dark) { ArtistsSlice() }
                        4 -> OnlineTitlePage("音源管理", null, dark) { SourcesSlice() }
                        5 -> LocalSlice(library)
                        6 -> SettingsShot()
                        7 -> SettingsShot(SettingsPage.APPEARANCE)
                        8 -> SettingsShot(SettingsPage.MENU_ORDER)
                        9 -> AliyunPanPage(onPlay = { _, _ -> }, onClose = {}, onOpenDrawer = {})
                        10 -> Column(Modifier.fillMaxSize()) {
                            PhoneBar("搜索", sourceCount = null, dark = dark)
                            SourceStatusBanner(
                                ready = false,
                                report = LxLoadReport(0, emptyList(), emptyList()),
                                onManage = {},
                            )
                        }
                        else -> DetailSlice()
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
                checkPage(name, fullWidths)
                val keep = saveAll || (!night && name in crowded)
                if (keep) save(File(out, "phone-title-$name-$widthTag-$suffix.png"))
            }
        }
    }

    private fun checkPage(name: String, fullWidths: Map<String, Int>) {
        when (name) {
            "search", "boards", "lists", "artists" -> {
                val title = when (name) {
                    "search" -> "搜索"
                    "boards" -> "排行榜"
                    "lists" -> "我的列表"
                    else -> "歌手"
                }
                assertPinned(title, fullWidths, count = true)
            }
            "sources" -> assertPinned("音源管理", fullWidths, count = false)
            "local" -> {
                val title = topNode("本地音乐")
                val menu = compose.onNodeWithContentDescription("打开侧边抽屉").fetchSemanticsNode()
                val search = compose.onNodeWithContentDescription("搜索").fetchSemanticsNode()
                assertSameRow(title, menu, "本地音乐")
                assertLeftOf(title, search, "本地音乐", "搜索")
                assertFullyVisible("本地音乐", title, fullWidths)
                val view = topNode("歌曲")
                assertTrue(
                    "视图切换应留在标题下面",
                    view.positionInRoot.y >= title.positionInRoot.y + title.size.height - 4f,
                )
            }
            "settings" -> assertSettingsTitle("设置", fullWidths)
            "appearance" -> assertSettingsTitle("外观", fullWidths)
            "menu-order" -> assertSettingsTitle("调整菜单顺序", fullWidths)
            "aliyun" -> {
                val title = topNode("阿里云盘")
                val back = compose.onNodeWithContentDescription("返回").fetchSemanticsNode()
                assertSameRow(title, back, "阿里云盘")
                assertFullyVisible("阿里云盘", title, fullWidths)
                val status = topNode("在线音乐 · 未连接")
                assertTrue(
                    "云盘状态应留在标题下面",
                    status.positionInRoot.y >= title.positionInRoot.y + title.size.height - 4f,
                )
            }
            "loading" -> {
                val title = topNode("搜索")
                val back = compose.onNodeWithContentDescription("返回").fetchSemanticsNode()
                assertSameRow(title, back, "搜索")
                assertTrue(
                    "加载中不应把音源数量折进标题",
                    compose.onAllNodesWithText("已加载", substring = true).fetchSemanticsNodes().isEmpty(),
                )
                val banner = topNode("正在加载音源…")
                assertTrue(
                    "加载中的横幅应留在标题下面",
                    banner.positionInRoot.y >= title.positionInRoot.y + title.size.height - 4f,
                )
            }
            "detail" -> {
                val title = topNode("开口即惊艳！好评如潮的神仙歌曲")
                val back = compose.onNodeWithContentDescription("返回").fetchSemanticsNode()
                val play = topNode("播放全部")
                assertSameRow(title, back, "歌单详情")
                assertSameRow(play, back, "播放全部")
                assertLeftOf(title, play, "歌单名", "播放全部")
            }
        }
    }

    private fun assertPinned(title: String, fullWidths: Map<String, Int>, count: Boolean) {
        val titleNode = topNode(title)
        val back = compose.onNodeWithContentDescription("返回").fetchSemanticsNode()
        val menu = compose.onNodeWithContentDescription("打开菜单").fetchSemanticsNode()
        assertSameRow(titleNode, back, title)
        assertFullyVisible(title, titleNode, fullWidths)
        if (count) {
            val countNode = topNode(countLabel)
            assertSameRow(countNode, back, countLabel)
            assertLeftOf(titleNode, countNode, title, countLabel)
            assertLeftOf(countNode, menu, countLabel, "打开菜单")
            assertFullyVisible(countLabel, countNode, fullWidths)
        } else {
            assertLeftOf(titleNode, menu, title, "打开菜单")
        }
    }

    private fun assertSettingsTitle(title: String, fullWidths: Map<String, Int>) {
        val titleNode = topNode(title)
        val back = compose.onNodeWithContentDescription("返回").fetchSemanticsNode()
        assertSameRow(titleNode, back, title)
        assertFullyVisible(title, titleNode, fullWidths)
    }

    private fun topNode(text: String): SemanticsNode =
        compose.onAllNodesWithText(text).fetchSemanticsNodes().minBy { it.positionInRoot.y }

    private fun assertSameRow(node: SemanticsNode, anchor: SemanticsNode, label: String) {
        val top = node.positionInRoot.y
        val bottom = top + node.size.height
        val anchorTop = anchor.positionInRoot.y
        val anchorBottom = anchorTop + anchor.size.height
        assertTrue(
            "$label 没有跟按钮同一行 top=$top bottom=$bottom anchor=$anchorTop..$anchorBottom",
            top < anchorBottom - 1f && anchorTop < bottom - 1f,
        )
        assertTrue(
            "$label 盖住了左侧按钮",
            node.positionInRoot.x + 1f >= anchor.positionInRoot.x + anchor.size.width - 2f,
        )
    }

    private fun assertLeftOf(node: SemanticsNode, right: SemanticsNode, label: String, rightLabel: String) {
        val nodeRight = node.positionInRoot.x + node.size.width
        assertTrue(
            "$label 与 $rightLabel 重叠 leftEnd=$nodeRight rightStart=${right.positionInRoot.x}",
            nodeRight <= right.positionInRoot.x + 2f,
        )
    }

    private fun assertFullyVisible(text: String, node: SemanticsNode, fullWidths: Map<String, Int>) {
        val full = fullWidths.getValue(text)
        assertTrue(
            "$text 被截断或换行 layout=${node.size.width} full=$full",
            node.size.width + 4 >= full,
        )
    }

    private fun save(file: File) {
        val decor = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(
            decor.width.coerceAtLeast(1),
            decor.height.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        decor.draw(android.graphics.Canvas(bitmap))
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}

private const val countLabel = "已加载 6 个平台"

private val titles = listOf(
    "搜索",
    "排行榜",
    "我的列表",
    "歌手",
    "音源管理",
    "本地音乐",
    "设置",
    "外观",
    "调整菜单顺序",
    "阿里云盘",
)

private val pages = listOf(
    "search",
    "boards",
    "lists",
    "artists",
    "sources",
    "local",
    "settings",
    "appearance",
    "menu-order",
    "aliyun",
    "loading",
    "detail",
)

/** 左右都有按钮、最容易挤的几页。宽一档也存一张白天图。 */
private val crowded = setOf("search", "boards", "lists", "local", "settings")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhoneBar(
    title: String,
    sourceCount: Int?,
    dark: Boolean,
    showBack: Boolean = true,
    showMenu: Boolean = true,
) {
    TopAppBar(
        windowInsets = WindowInsets(0, 0, 0, 0),
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = AppVisual.topBarGlassBg(dark),
        ),
        navigationIcon = {
            if (showBack) {
                IconButton(onClick = {}) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            }
        },
        title = { PhonePinnedTitle(title, sourceCount) },
        actions = {
            if (showMenu) {
                IconButton(onClick = {}) {
                    Icon(AppIcons.Menu, contentDescription = "打开菜单")
                }
            }
        },
    )
}

@Composable
private fun OnlineTitlePage(
    title: String,
    sourceCount: Int?,
    dark: Boolean,
    body: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        PhoneBar(title, sourceCount, dark)
        Box(Modifier.weight(1f).fillMaxWidth()) { body() }
    }
}

@Composable
private fun SearchSlice() {
    SearchBody(
        listState = rememberLazyListState(),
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

@Composable
private fun BoardsSlice() {
    BoardsList(
        listState = rememberLazyListState(),
        source = "kw",
        onSelectSource = {},
        onOpen = {},
    )
}

@Composable
private fun ListsSlice() {
    val song = titleSong(1, "最初的记忆")
    MyListsPane(
        playlists = listOf(PlaylistInfo(8, "助眠AsMr", 10, listOf(song))),
        loading = false,
        virtuals = listOf(
            MineVirtualRow(VirtualPlaylist.FAVORITES, R.string.vp_favorites, listOf(song), 2),
            MineVirtualRow(VirtualPlaylist.RECENT, R.string.vp_recent, listOf(song), 34),
            MineVirtualRow(VirtualPlaylist.DOWNLOADS, R.string.vp_downloads, listOf(song), 57),
        ),
        onOpenVirtual = {},
        onOpenPlaylist = {},
    )
}

@Composable
private fun ArtistsSlice() {
    val state = ArtistUiState().apply {
        artists = listOf(
            OnlineArtists.Artist("kw", "1", "周杰伦", songCount = 800),
            OnlineArtists.Artist("kw", "2", "林俊杰", songCount = 420),
        )
        loadedKey = filterKey()
        loading = false
    }
    ArtistSection(
        showDetail = false,
        state = state,
        listState = rememberLazyListState(),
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

@Composable
private fun SourcesSlice() {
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

@Composable
private fun LocalSlice(library: LibraryUiState) {
    Column(Modifier.fillMaxSize()) {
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
    }
}

@Composable
private fun DetailSlice() {
    Column(Modifier.fillMaxSize()) {
    DetailHeader(
        title = "开口即惊艳！好评如潮的神仙歌曲",
        subtitle = "261 首",
        onBack = {},
        onPlayAll = {},
        trailing = {
            IconButton(onClick = {}) {
                Icon(Icons.Filled.MoreVert, contentDescription = "更多")
            }
        },
    )
    }
}

private fun libraryState(): LibraryUiState {
    val songs = List(12) { titleSong(it.toLong(), "曲$it") }
    return LibraryUiState(
        songs = songs,
        visible = songs,
        view = LibraryView.SONGS,
        libraryLoaded = true,
    )
}

private fun titleSong(id: Long, title: String) = Song(
    id = id,
    uri = Uri.parse("file:///music/$id.mp3"),
    title = title,
    artist = "徐佳莹",
    album = "本地",
    durationMs = 200_000,
    source = SongSource.FOLDER,
)
