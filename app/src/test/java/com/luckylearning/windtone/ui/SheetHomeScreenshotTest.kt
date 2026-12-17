package com.luckylearning.windtone.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.activity.ComponentActivity
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.state.PlaybackProgress
import com.luckylearning.windtone.ui.theme.AppVisual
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
 * 手机歌单页：静止时标题在菜单旁边，滚到歌单后上面的入口收起。
 * 画在 Surface 里，白天 / 黑夜的文字色跟应用一致。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SheetHomeScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun captureRestAndCollapsed() {
        val out = File("/opt/cursor/artifacts").apply { mkdirs() }
        var dark by mutableStateOf(false)
        var collapsed by mutableStateOf(false)
        val state = browseState()
        compose.setContent {
            MusicPlayerTheme(darkTheme = dark) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    SheetHome(state, dark, collapsed)
                }
            }
        }
        compose.waitForIdle()
        listOf(false, true).forEach { night ->
            dark = night
            collapsed = false
            compose.waitForIdle()
            listOf("歌单", "工作").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
            listOf("已加载 6 个音源", "我的收藏", "排行榜", "网易云", "全平台聚合", "Lofi").forEach {
                compose.onNodeWithText(it, substring = true).assertIsDisplayed()
            }
            save(File(out, "sheet-home-${suffix(night)}-rest.png"))

            collapsed = true
            compose.waitForIdle()
            compose.onNodeWithText("歌单").assertIsDisplayed()
            listOf("已加载 6 个音源", "Lofi").forEach {
                compose.onNodeWithText(it, substring = true).assertIsDisplayed()
            }
            assertOffScreen("排行榜")
            assertOffScreen("全平台聚合")
            save(File(out, "sheet-home-${suffix(night)}-collapsed.png"))
        }
    }

    private fun suffix(night: Boolean) = if (night) "dark" else "light"

    private fun assertOffScreen(text: String) {
        val rootHeight = compose.onRoot().fetchSemanticsNode().size.height
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().forEach { node ->
            val top = node.positionInRoot.y
            val bottom = top + node.size.height
            assertTrue(
                "$text 收起后还在屏幕上 top=$top bottom=$bottom",
                bottom <= 1f || top >= rootHeight,
            )
        }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SheetHome(state: SonglistUiState, dark: Boolean, collapsed: Boolean) {
    val grid = rememberLazyGridState()
    LaunchedEffect(collapsed) {
        grid.scrollToItem(if (collapsed) 1 else 0)
    }
    val song = Song(
        id = 7,
        uri = Uri.parse("file:///music/7.mp3"),
        title = "相思遥",
        artist = "魏玉慧",
        album = "相思遥",
        durationMs = 210_000,
        source = SongSource.FOLDER,
    )
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            windowInsets = WindowInsets(0, 0, 0, 0),
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = AppVisual.topBarGlassBg(dark),
            ),
            navigationIcon = {
                IconButton(onClick = {}) {
                    Icon(AppIcons.Menu, contentDescription = "菜单")
                }
            },
            title = { PhonePinnedTitle("歌单", sourceCount = 6) },
        )
        HorizontalDivider(thickness = 0.5.dp, color = AppVisual.glassBorder(dark))
        SonglistPane(
            state = state,
            gridState = grid,
            onOpen = {},
            recent = listOf(
                OnlineSonglists.Sheet("wy", "r1", "开口即惊艳"),
                OnlineSonglists.Sheet("wy", "r2", "暖心大歌"),
            ),
            savedSheets = listOf(OnlineSonglists.Sheet("wy", "sv", "宝藏歌单")),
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
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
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

private fun browseState(): SonglistUiState {
    val state = SonglistUiState()
    state.source = "wy"
    state.tagsLoadedFor = "wy"
    state.sort = OnlineSonglists.defaultSort("wy")
    state.groups = listOf(
        OnlineSonglists.TagGroup("场景", listOf(OnlineSonglists.Tag("work", "工作"))),
    )
    state.tagId = "work"
    state.sheets = listOf(
        OnlineSonglists.Sheet("wy", "1", "Lofi图书馆 | 一键开启高效模式", author = "云音乐官方歌单", total = 74),
        OnlineSonglists.Sheet("wy", "2", "工作听华语流行 | 舒缓旋律陪伴专注时光", author = "云音乐官方歌单", total = 70),
        OnlineSonglists.Sheet("wy", "3", "古风戏腔", author = "云音乐", total = 42),
        OnlineSonglists.Sheet("wy", "4", "开口即惊艳", author = "云音乐", total = 36),
        OnlineSonglists.Sheet("wy", "5", "暖心大歌", author = "云音乐", total = 28),
        OnlineSonglists.Sheet("wy", "6", "华语流行", author = "云音乐", total = 80),
        OnlineSonglists.Sheet("wy", "7", "夜车歌单", author = "听风", total = 20),
        OnlineSonglists.Sheet("wy", "8", "城市歌单", author = "听风", total = 18),
    )
    state.loadedKey = state.buildKey(state.source, state.tagId, state.sort)
    state.scrolledKey = state.loadedKey
    state.loading = false
    state.hasMore = false
    return state
}
