package com.luckylearning.windtone.ui

import android.content.Context
import android.net.Uri
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.playback.PlaylistDownloadManager
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 下载管理页（主流音乐 App 风格：已下载 / 下载中两页）的交互回归：
 *  - 无任务、无目录时落在「已下载」，给出目录引导与空下载提示；切换到「下载中」看空任务与仅 Wi-Fi 开关；
 *  - 有失败任务时自动落「下载中」，显示状态 / 计数 / 失败原因，可清除；
 *  - 已设目录时显示占用摘要与无权限提示；
 *  - 已下载搜索过滤与格式角标两个纯函数。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DownloadManagerUiTest {

    @get:Rule
    val compose = createComposeRule()

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val sheets = mutableListOf<String>()

    @Before
    fun setUp() {
        Prefs(ctx).onlineSaveDirectoryUri = ""
        // 静态单例在测试间共享：先清掉上一例可能残留的任务
        PlaylistDownloadManager.tasks.value.keys.toList().forEach { PlaylistDownloadManager.dismiss(it) }
    }

    @After
    fun tearDown() {
        sheets.forEach { PlaylistDownloadManager.dismiss(it) }
        sheets.clear()
    }

    private fun render() {
        compose.setContent {
            MusicPlayerTheme {
                DownloadManagerPage(
                    onClose = {},
                    onOpenSettings = {},
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun emptyStateShowsTabsDirectoryGuideAndEmptyDownloaded() {
        render()
        // 默认落在「已下载」
        compose.onNodeWithText("下载管理").assertExists()
        compose.onNodeWithText("未设置下载目录").assertExists()
        compose.onNodeWithText("选择目录").assertExists()
        compose.onNodeWithContentDescription("下载设置").assertExists()
        compose.onNodeWithText("播放全部").assertExists()
        compose.onNodeWithText("管理").assertExists()
        compose.onNodeWithText("还没有已下载的歌曲").assertExists()
        compose.onNodeWithText("可在歌单详情或播放页点下载，离线也能听").assertExists()

        // 切到「下载中」：空任务提示 + 仅 Wi-Fi 开关
        compose.onNodeWithTag("dm-tab-active").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("暂无下载任务").assertExists()
        compose.onNodeWithText("在歌单详情或播放页开始下载后会显示在这里").assertExists()
        compose.onNodeWithText("仅 Wi-Fi 下载").assertExists()

        // 切回「已下载」仍正常
        compose.onNodeWithTag("dm-tab-downloaded").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("还没有已下载的歌曲").assertExists()
    }

    @Test
    fun failedTaskShowsInActiveTabAndCanBeCleared() {
        val sheet = OnlineSonglists.Sheet(source = "kg", id = "dm-ui-test", name = "测试歌单", total = 2)
        sheets += sheet.key
        val tracks = listOf(
            OnlineTrack(sourceId = "kg", songId = "1", title = "第一首", raw = """{"source":"kg"}"""),
            OnlineTrack(sourceId = "kg", songId = "2", title = "第二首", raw = """{"source":"kg"}"""),
        )
        // 空目录 → 任务直接失败并写明原因；没有请求记录，不该出现「重试」
        PlaylistDownloadManager.start(ctx, sheet, tracks, treeUri = "", wifiOnly = false)
        assertEquals(PlaylistDownloadManager.State.FAILED, PlaylistDownloadManager.taskOf(sheet.key)?.state)
        assertTrue(!PlaylistDownloadManager.canRetry(sheet.key))

        render()
        // 有失败任务时自动落到「下载中」页
        compose.onNodeWithText("测试歌单").assertExists()
        compose.onNodeWithText("失败").assertExists()
        compose.onNodeWithText("完成 0 / 2 · 失败 0").assertExists()
        compose.onNodeWithText("请先在设置中选择下载目录").assertExists()
        compose.onNodeWithText("重试").assertDoesNotExist()
        // 下载中页同时给出逐首歌曲卡片（与已下载列表同款），失败任务里尚未开始的曲目显示等待中
        compose.onNodeWithText("第一首").assertExists()
        compose.onNodeWithText("第二首").assertExists()
        compose.onAllNodesWithText("等待中").assertCountEquals(2)
        compose.onNodeWithText("仅 Wi-Fi 下载").assertExists()
        compose.onNodeWithText("清除").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("测试歌单").assertDoesNotExist()
        compose.onNodeWithText("暂无下载任务").assertExists()
    }

    @Test
    fun directorySetShowsSummaryAndPermissionWarning() {
        Prefs(ctx).onlineSaveDirectoryUri = "content://com.android.externalstorage.documents/tree/primary%3AMusic"
        render()
        compose.onNodeWithText("已下载 0 首 · 占用 0 B").assertExists()
        // 未取得持久授权时应提示重新选择目录
        compose.onNodeWithText("下载目录无写入权限，请重新选择").assertExists()
        compose.onNodeWithText("更改目录").assertExists()
    }

    @Test
    fun downloadingTrackCardShowsCurrentSongProgress() {
        compose.setContent {
            MusicPlayerTheme {
                DownloadTrackCard(
                    track = OnlineTrack(
                        sourceId = "kw",
                        songId = "9",
                        title = "晴天",
                        artist = "周杰伦",
                        durationMs = 269_000L,
                    ),
                    progress = PlaylistDownloadManager.ItemProgress(
                        state = PlaylistDownloadManager.ItemState.RUNNING,
                        progress = 0.42f,
                        quality = "flac",
                    ),
                    taskState = PlaylistDownloadManager.State.RUNNING,
                    fallbackQuality = "",
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("晴天").assertExists()
        compose.onNodeWithText("周杰伦 · 4:29").assertExists()
        compose.onNodeWithText("FLAC").assertExists()
        compose.onNodeWithText("下载中 42%").assertExists()
    }

    @Test
    fun pendingTrackCardShowsWaitingAndQualityFallback() {
        compose.setContent {
            MusicPlayerTheme {
                DownloadTrackCard(
                    track = OnlineTrack(sourceId = "kw", songId = "10", title = "夜曲", artist = "周杰伦"),
                    progress = PlaylistDownloadManager.ItemProgress(),
                    taskState = PlaylistDownloadManager.State.RUNNING,
                    fallbackQuality = "flac",
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("夜曲").assertExists()
        compose.onNodeWithText("等待中").assertExists()
        compose.onNodeWithText("下载中").assertDoesNotExist()
        compose.onNodeWithText("FLAC").assertExists()
    }

    @Test
    fun filterDownloadedSongsMatchesTitleArtistAlbumAndFileName() {
        val a = song(title = "光年之外", artist = "邓紫棋", album = "光年之外", name = "光年之外.flac")
        val b = song(title = "夜曲", artist = "周杰伦", album = "十一月的萧邦", name = "夜曲.mp3")
        val all = listOf(a, b)

        assertEquals(all, filterDownloadedSongs(all, "  "))
        assertEquals(listOf(a), filterDownloadedSongs(all, "邓紫棋"))
        assertEquals(listOf(a), filterDownloadedSongs(all, "FLAC"))
        assertEquals(listOf(b), filterDownloadedSongs(all, "萧邦"))
        assertEquals(listOf(b), filterDownloadedSongs(all, "夜曲"))
        assertTrue(filterDownloadedSongs(all, "没有这首歌").isEmpty())
    }

    @Test
    fun codecLabelComesFromFileExtension() {
        assertEquals("FLAC", codecLabelOf(song(name = "光年之外.flac")))
        assertEquals("MP3", codecLabelOf(song(name = "夜曲.mp3")))
        assertEquals("M4A", codecLabelOf(song(name = "晴天.M4A")))
        assertNull(codecLabelOf(song(name = "没有扩展名的歌")))
        assertNull(codecLabelOf(song(name = "奇怪.verylongext")))
    }

    private fun song(title: String = "测试歌", artist: String = "", album: String? = null, name: String): Song = Song(
        id = title.hashCode().toLong(),
        uri = Uri.parse("content://test/doc/${title.hashCode()}"),
        title = title,
        artist = artist,
        album = album,
        displayName = name,
        source = SongSource.FOLDER,
    )
}
