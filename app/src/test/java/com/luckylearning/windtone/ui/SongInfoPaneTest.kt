package com.luckylearning.windtone.ui

import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.luckylearning.windtone.data.FactPlaylist
import com.luckylearning.windtone.data.FactSubscription
import com.luckylearning.windtone.data.SongFacts
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 播放页「歌曲信息」页（[SongInfoPane]）的布局收敛：
 *  1. 歌名 / 歌手 / 专辑只在最上面的封面右侧；标签信息区整块撤掉；
 *  2. 文件信息只在本地音乐出现，在线曲不显示一列「—」；
 *  3. 所在列表的标签可点击跳转（我的收藏 / 本地歌单 / 在线订阅歌单）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-w360dp-h900dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SongInfoPaneTest {

    @get:Rule
    val compose = createComposeRule()

    private fun localSong() = Song(
        id = 1L,
        uri = Uri.parse("content://media/external/audio/media/1"),
        title = "夜航",
        artist = "测试歌手",
        album = "夜航专辑",
        durationMs = 80_000L,
        sizeBytes = 1_920_000L,
        displayName = "夜航.mp3",
        path = "/storage/emulated/0/Music/夜航.mp3",
        source = SongSource.MEDIA_STORE,
    )

    private fun onlineSong() = Song(
        id = 0L,
        uri = Uri.parse("lx:kw:12345"),
        title = "孤身",
        artist = "徐秉龙",
        album = "孤身专辑",
        durationMs = 200_000L,
        displayName = "孤身",
        source = SongSource.ONLINE,
    )

    @Test
    fun localSongShowsAlbumBesideCoverDropsTagsAndKeepsFileInfo() {
        val opened = mutableListOf<SongListTarget>()
        compose.setContent {
            MusicPlayerTheme {
                SongInfoPane(
                    song = localSong(),
                    facts = SongFacts(
                        playlists = listOf(FactPlaylist(7L, "通勤")),
                        playCount = 3,
                    ),
                    isFavorite = true,
                    carMode = false,
                    onOpenList = { opened += it },
                )
            }
        }
        compose.waitForIdle()
        // 封面右侧三项：歌名、歌手、专辑
        compose.onNodeWithText("夜航").assertIsDisplayed()
        compose.onNodeWithText("测试歌手").assertIsDisplayed()
        compose.onNodeWithText("夜航专辑").assertIsDisplayed()
        // 标签信息区整块撤掉（不再有空行）
        compose.onNodeWithText("标签信息").assertDoesNotExist()
        compose.onNodeWithText("流派").assertDoesNotExist()
        compose.onNodeWithText("年份").assertDoesNotExist()
        // 本地曲保留文件信息
        compose.onNodeWithText("文件信息").assertIsDisplayed()
        compose.onNodeWithText("MP3").assertIsDisplayed()

        // 所在列表标签可点：收藏虚拟列表 + 本地歌单各带目标
        compose.onNodeWithText("我的收藏").performClick()
        compose.onNodeWithText("通勤").performClick()
        assertEquals(
            listOf(
                SongListTarget.Favorites,
                SongListTarget.LocalPlaylist(7L, "通勤"),
            ),
            opened,
        )
    }

    @Test
    fun onlineSongHidesFileInfoAndOpensOnlineSubscriptionList() {
        val opened = mutableListOf<SongListTarget>()
        compose.setContent {
            MusicPlayerTheme {
                SongInfoPane(
                    song = onlineSong(),
                    facts = SongFacts(
                        subscriptions = listOf(
                            FactSubscription("kw", "42", "每日推荐", "https://img1.kuwo.cn/star/userpl2015/a.jpg"),
                        ),
                        playCount = 1,
                    ),
                    isFavorite = false,
                    carMode = false,
                    onOpenList = { opened += it },
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("孤身").assertIsDisplayed()
        compose.onNodeWithText("徐秉龙").assertIsDisplayed()
        compose.onNodeWithText("孤身专辑").assertIsDisplayed()
        // 在线曲没有文件：文件信息整块不出现，也不再有标签信息
        compose.onNodeWithText("文件信息").assertDoesNotExist()
        compose.onNodeWithText("标签信息").assertDoesNotExist()
        compose.onNodeWithText("在线").assertIsDisplayed()
        compose.onNodeWithText("所在列表").assertIsDisplayed()
        compose.onNodeWithText("还没有收进任何列表").assertDoesNotExist()

        // 在线订阅歌单标签可点，带来源 / 歌单 id / 封面（封面用于跳转后的详情页头部先顶着）
        compose.onNodeWithText("每日推荐").performClick()
        assertEquals(
            listOf(
                SongListTarget.OnlineSubscription(
                    "kw", "42", "每日推荐", "https://img1.kuwo.cn/star/userpl2015/a.jpg",
                ),
            ),
            opened,
        )
    }
}
