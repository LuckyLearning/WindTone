package com.luckylearning.windtone.ui

import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.state.QueueEntry
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 队列弹层内容体（QueueSheetBody）交互回归：
 *  1. 空队列给出引导而不是留白，清空 / 存为列表保持禁用；
 *  2. 当前曲沿用「正在播放 / 已暂停」三柱标识，点击行回调正确下标；
 *  3. 清空仍需二次确认；
 *  4. 上移 / 下移 / 移除回调带正确下标。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QueueSheetBodyTest {

    @get:Rule
    val compose = createComposeRule()

    private fun entry(index: Int, title: String, artist: String = "周杰伦", current: Boolean = false) =
        QueueEntry(index = index, mediaId = "m$index", title = title, artist = artist, isCurrent = current)

    @Test
    fun 空队列显示引导且清空与存为列表禁用() {
        compose.setContent {
            MusicPlayerTheme {
                QueueSheetBody(queue = emptyList())
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("播放队列是空的").assertExists()
        compose.onNodeWithText("从曲库点一首歌开始播放", substring = true).assertExists()
        compose.onNodeWithText("清空队列").assertIsNotEnabled()
        compose.onNodeWithText("存为列表").assertIsNotEnabled()
        compose.onNodeWithText("打乱顺序").assertIsNotEnabled()
    }

    @Test
    fun 当前曲显示播放标识_暂停时冻结为已暂停_点击行回调下标() {
        val playing = mutableStateOf(true)
        var jumped = -1
        compose.setContent {
            MusicPlayerTheme {
                QueueSheetBody(
                    queue = listOf(
                        entry(0, "晴天", current = true),
                        entry(1, "夜曲"),
                    ),
                    isPlaying = playing.value,
                    onJump = { jumped = it },
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("正在播放").assertExists()
        // 非当前曲仍按 1-based 显示序号（第 2 条显示「2」）
        compose.onNodeWithText("2").assertExists()

        playing.value = false
        compose.waitForIdle()
        compose.onNodeWithContentDescription("已暂停").assertExists()

        compose.onNodeWithText("夜曲").performClick()
        compose.waitForIdle()
        assertEquals(1, jumped)
    }

    @Test
    fun 清空队列仍需二次确认() {
        var cleared = 0
        compose.setContent {
            MusicPlayerTheme {
                QueueSheetBody(
                    queue = listOf(entry(0, "晴天"), entry(1, "夜曲")),
                    onClear = { cleared++ },
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("清空队列").performClick()
        compose.waitForIdle()
        assertEquals(0, cleared)
        compose.onNodeWithText("确认清空").performClick()
        compose.waitForIdle()
        assertEquals(1, cleared)
    }

    @Test
    fun 移动与移除回调携带正确下标() {
        var moved: Pair<Int, Int>? = null
        var removed = -1
        compose.setContent {
            MusicPlayerTheme {
                QueueSheetBody(
                    queue = listOf(entry(0, "晴天"), entry(1, "夜曲")),
                    onMove = { from, to -> moved = from to to },
                    onRemove = { removed = it },
                )
            }
        }
        compose.waitForIdle()
        // 第 1 行的「下移」：两行各有一个下移按钮，取第一个。
        compose.onAllNodes(hasContentDescription("下移"))[0].performClick()
        compose.waitForIdle()
        assertEquals(0 to 1, moved)

        // 第 2 行的「移除」：取第二个。
        compose.onAllNodes(hasContentDescription("移除"))[1].performClick()
        compose.waitForIdle()
        assertEquals(1, removed)
    }

    @Test
    fun 车机模式清空队列折进更多操作且仍需二次确认() {
        var cleared = 0
        compose.setContent {
            MusicPlayerTheme {
                QueueSheetBody(
                    queue = listOf(entry(0, "晴天"), entry(1, "夜曲")),
                    onClear = { cleared++ },
                    carMode = true,
                )
            }
        }
        compose.waitForIdle()
        // 车机形态下默认看不到「清空队列」
        compose.onNodeWithText("清空队列").assertDoesNotExist()
        compose.onNodeWithText("更多操作").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("清空队列").performClick()
        compose.waitForIdle()
        assertEquals(0, cleared)
        compose.onNodeWithText("确认清空").performClick()
        compose.waitForIdle()
        assertEquals(1, cleared)
    }

    @Test
    fun 刚听过默认收起_展开后可重播与插到下一首() {
        val recent = listOf(
            Song(id = 1, uri = Uri.parse("content://test/1"), title = "稻香", artist = "周杰伦", album = "魔杰座"),
            Song(id = 2, uri = Uri.parse("content://test/2"), title = "青花瓷", artist = "周杰伦", album = "我很忙"),
        )
        var replayed: Song? = null
        var next: Song? = null
        compose.setContent {
            MusicPlayerTheme {
                QueueSheetBody(
                    queue = listOf(entry(0, "晴天")),
                    recentPlayed = recent,
                    onReplayRecent = { replayed = it },
                    onPlayNextRecent = { next = it },
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("刚听过 · 2 首").assertExists()
        // 默认收起：曲名不可见
        compose.onNodeWithText("稻香").assertDoesNotExist()
        compose.onNodeWithText("刚听过 · 2 首").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("稻香").performClick()
        compose.waitForIdle()
        assertEquals("稻香", replayed?.title)

        compose.onAllNodesWithContentDescription("下一首播放")[1].performClick()
        compose.waitForIdle()
        assertEquals("青花瓷", next?.title)
    }

    @Test
    fun 定位按钮平滑滚到当前播放行且当前行带选中标记() {
        val queue = (0 until 30).map { i ->
            entry(i, "歌曲 ${i + 1}", current = i == 25)
        }
        compose.setContent {
            MusicPlayerTheme {
                QueueSheetBody(queue = queue)
            }
        }
        compose.waitForIdle()
        // 初始滚动在顶部，第 26 首（当前播放）不在可见视口内
        compose.onNodeWithText("歌曲 1").assertIsDisplayed()
        compose.onNodeWithContentDescription("定位到当前播放").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("歌曲 26").assertIsDisplayed()
        compose.onNodeWithTag("queue-row-current").assertIsDisplayed()
    }

    @Test
    fun 当前播放行带整行选中标记() {
        compose.setContent {
            MusicPlayerTheme {
                QueueSheetBody(
                    queue = listOf(entry(0, "晴天", current = true), entry(1, "夜曲")),
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("queue-row-current").assertExists()
        compose.onNodeWithTag("queue-row-1").assertExists()
    }

    @Test
    fun 队列无当前曲时定位按钮禁用() {
        compose.setContent {
            MusicPlayerTheme {
                QueueSheetBody(queue = listOf(entry(0, "晴天"), entry(1, "夜曲")))
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("定位到当前播放").assertIsNotEnabled()
    }

    @Test
    fun 空队列不显示定位按钮() {
        compose.setContent {
            MusicPlayerTheme {
                QueueSheetBody(queue = emptyList())
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("定位到当前播放").assertDoesNotExist()
    }
}
