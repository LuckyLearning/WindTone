package com.luckylearning.windtone.ui

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.R
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * v1.3.84 播放页「歌词设置」独立弹层（LyricSetupBody）：
 * 字号 / 偏移 / 导出 LRC / 悬浮窗样式 / 无歌词时的搜索歌词入口全部收敛到此，
 * 播放设置弹层的歌词组只剩「悬浮歌词开关 + 歌词设置入口」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LyricSetupSheetTest {

    @get:Rule
    val compose = createComposeRule()

    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun 有歌词时渲染全部控制项且不出现搜索歌词() {
        compose.setContent {
            MusicPlayerTheme {
                LyricSetupBody(
                    lyricScale = 1.0f,
                    onScale = {},
                    lyricOffsetMs = 120,
                    onOffset = {},
                    onResetOffset = {},
                    lyricOverlay = false,
                    canDrawOverlay = true,
                    onToggleLyricOverlay = {},
                    overlayPresetLabel = "",
                    onOpenOverlayStyle = {},
                    hasLyrics = true,
                    onSearchLyrics = {},
                    onExportLyrics = {},
                    onOpenSettings = {},
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText(ctx.getString(R.string.po_lyric_setup)).assertExists()
        compose.onNodeWithText(ctx.getString(R.string.po_desktop_lyrics)).assertExists()
        compose.onNodeWithText(ctx.getString(R.string.po_overlay_style)).assertExists()
        compose.onNodeWithText(ctx.getString(R.string.po_lyric_size)).assertExists()
        compose.onNodeWithText("100%").assertExists()
        compose.onNodeWithText(ctx.getString(R.string.po_export_lrc)).assertExists()
        compose.onNodeWithText(ctx.getString(R.string.po_more_lyric_settings)).assertExists()
        // 更多歌词设置副标题汇总当前参数
        compose.onNodeWithText(
            ctx.getString(R.string.po_lyric_setup_sub, 100, "+120 ms", ctx.getString(R.string.dr_off))
        ).assertExists()
        // 有歌词时不提供「搜索歌词」替换入口
        compose.onNodeWithText(ctx.getString(R.string.lyrics_search)).assertDoesNotExist()
    }

    @Test
    fun 歌词行开关与悬浮窗样式和导出的回调各自触发一次() {
        var toggles = 0
        var overlayStyle = 0
        var exports = 0
        var settings = 0
        compose.setContent {
            MusicPlayerTheme {
                LyricSetupBody(
                    lyricScale = 1.0f,
                    onScale = {},
                    lyricOffsetMs = 0,
                    onOffset = {},
                    onResetOffset = {},
                    lyricOverlay = false,
                    canDrawOverlay = true,
                    onToggleLyricOverlay = { toggles++ },
                    overlayPresetLabel = "",
                    onOpenOverlayStyle = { overlayStyle++ },
                    hasLyrics = true,
                    onSearchLyrics = {},
                    onExportLyrics = { exports++ },
                    onOpenSettings = { settings++ },
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText(ctx.getString(R.string.po_desktop_lyrics)).performClick()
        compose.onNodeWithText(ctx.getString(R.string.po_overlay_style)).performClick()
        compose.onNodeWithText(ctx.getString(R.string.po_export_lrc)).performClick()
        compose.onNodeWithText(ctx.getString(R.string.po_more_lyric_settings)).performClick()
        compose.waitForIdle()

        assertEquals(1, toggles)
        assertEquals(1, overlayStyle)
        assertEquals(1, exports)
        assertEquals(1, settings)
    }

    @Test
    fun 无歌词时出现搜索歌词行且点击回调() {
        var searches = 0
        compose.setContent {
            MusicPlayerTheme {
                LyricSetupBody(
                    lyricScale = 1.0f,
                    onScale = {},
                    lyricOffsetMs = 0,
                    onOffset = {},
                    onResetOffset = {},
                    lyricOverlay = false,
                    canDrawOverlay = true,
                    onToggleLyricOverlay = {},
                    overlayPresetLabel = "",
                    onOpenOverlayStyle = {},
                    hasLyrics = false,
                    onSearchLyrics = { searches++ },
                    onExportLyrics = {},
                    onOpenSettings = {},
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText(ctx.getString(R.string.lyrics_search)).assertExists()
        compose.onNodeWithText(ctx.getString(R.string.lyrics_search)).performClick()
        compose.waitForIdle()
        assertEquals(1, searches)
        // 字号与偏移控件仍在，不受无歌词影响
        compose.onNodeWithText(ctx.getString(R.string.po_lyric_size)).assertExists()
    }

    @Test
    fun 偏移粗调细调与重置回调() {
        val offsets = mutableListOf<Int>()
        var resets = 0
        val offset = mutableStateOf(120)
        compose.setContent {
            MusicPlayerTheme {
                LyricSetupBody(
                    lyricScale = 1.0f,
                    onScale = {},
                    lyricOffsetMs = offset.value,
                    onOffset = { offsets += it },
                    onResetOffset = { resets++ },
                    lyricOverlay = false,
                    canDrawOverlay = true,
                    onToggleLyricOverlay = {},
                    overlayPresetLabel = "",
                    onOpenOverlayStyle = {},
                    hasLyrics = true,
                    onSearchLyrics = {},
                    onExportLyrics = {},
                    onOpenSettings = {},
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("-0.5s").performClick()
        compose.onNodeWithText("-0.1s").performClick()
        compose.onNodeWithText("+0.1s").performClick()
        compose.onNodeWithText("+0.5s").performClick()
        compose.waitForIdle()
        assertEquals(listOf(-500, -100, 100, 500), offsets)

        compose.onNodeWithText(ctx.getString(R.string.po_reset)).assertIsEnabled().performClick()
        compose.waitForIdle()
        assertEquals(1, resets)

        offset.value = 0
        compose.waitForIdle()
        compose.onNodeWithText(ctx.getString(R.string.po_reset)).assertIsNotEnabled()
    }

    @Test
    fun 悬浮歌词状态副标题随开关与权限变化() {
        val overlay = mutableStateOf(false)
        val canDraw = mutableStateOf(true)
        compose.setContent {
            MusicPlayerTheme {
                LyricSetupBody(
                    lyricScale = 1.0f,
                    onScale = {},
                    lyricOffsetMs = 0,
                    onOffset = {},
                    onResetOffset = {},
                    lyricOverlay = overlay.value,
                    canDrawOverlay = canDraw.value,
                    onToggleLyricOverlay = {},
                    overlayPresetLabel = "极简",
                    onOpenOverlayStyle = {},
                    hasLyrics = true,
                    onSearchLyrics = {},
                    onExportLyrics = {},
                    onOpenSettings = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText(ctx.getString(R.string.po_desktop_lyrics_off)).assertExists()

        overlay.value = true
        compose.waitForIdle()
        compose.onNodeWithText(ctx.getString(R.string.po_desktop_lyrics_on, "极简")).assertExists()
        compose.onNodeWithText(ctx.getString(R.string.po_lyric_setup_sub, 100, "0 ms", ctx.getString(R.string.dr_on)))
            .assertExists()

        overlay.value = false
        canDraw.value = false
        compose.waitForIdle()
        compose.onNodeWithText(ctx.getString(R.string.po_desktop_lyrics_need_perm)).assertExists()
    }

    @Test
    fun 字号当前百分比随传入值渲染且偏移短格式正确() {
        assertEquals("+120 ms", lyricOffsetLabel(120))
        assertEquals("-100 ms", lyricOffsetLabel(-100))
        assertEquals("0 ms", lyricOffsetLabel(0))

        compose.setContent {
            MusicPlayerTheme {
                LyricSetupBody(
                    lyricScale = 0.7f,
                    onScale = {},
                    lyricOffsetMs = 0,
                    onOffset = {},
                    onResetOffset = {},
                    lyricOverlay = false,
                    canDrawOverlay = true,
                    onToggleLyricOverlay = {},
                    overlayPresetLabel = "",
                    onOpenOverlayStyle = {},
                    hasLyrics = true,
                    onSearchLyrics = {},
                    onExportLyrics = {},
                    onOpenSettings = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("70%").assertExists()
        compose.onNodeWithText(
            ctx.getString(R.string.po_lyric_setup_sub, 70, "0 ms", ctx.getString(R.string.dr_off))
        ).assertExists()
    }
}
