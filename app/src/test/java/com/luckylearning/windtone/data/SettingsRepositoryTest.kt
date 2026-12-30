package com.luckylearning.windtone.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.state.PlayMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * [SettingsRepository] —— 设置写入的唯一接缝。
 *
 * 这些用例钉两件事：
 *  1. **落盘**：写完必须能通过 `Prefs` 原样读回来（否则就是「界面变了、重启没了」）；
 *  2. **返回值 = 真正生效的值**：调用方拿返回值更新界面状态，所以越界写入时
 *     返回的必须是夹取后的值，而不是调用方传进来的原值。
 *
 * 用 Robolectric：`Prefs` 内部要 `getSharedPreferences`，纯 JVM 桩拿不到。
 */
@RunWith(RobolectricTestRunner::class)
class SettingsRepositoryTest {

    private lateinit var context: Context
    private lateinit var prefs: Prefs
    private lateinit var settings: SettingsRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        // 前提是「一个键都没写过」，先清一次，不依赖 Robolectric 沙箱是否干净
        raw().edit().clear().commit()
        prefs = Prefs(context)
        settings = SettingsRepository(prefs)
    }

    @After
    fun tearDown() {
        raw().edit().clear().commit()
    }

    private fun raw() = context.getSharedPreferences("music_player_prefs", Context.MODE_PRIVATE)

    // ---------------------------------------------------------------- 布尔 / 枚举

    @Test
    fun `布尔类设置落盘后可读回`() {
        settings.setAutoResume(false)
        settings.setAutoPlayOnBoot(true)
        settings.setQueueEndPause(true)
        settings.setMuteAutoPause(true)
        assertEquals(PlayMode.REPEAT_ALL, settings.setDefaultPlayMode(PlayMode.REPEAT_ALL))
        settings.setDynamicTheme(false)
        settings.setForegroundLogEnabled(true)
        settings.setDebugUnlocked(true)
        settings.setAutoCheckUpdate(false)
        settings.setOverlayEnabled(true)
        settings.setOverlayFullHeight(true)
        settings.setOverlayShowTitle(true)
        settings.setPlayerPane(PlayerPane.INFO)
        settings.setCarMode(true)
        settings.setOpenPlayerOnLaunch(true)
        settings.setDefaultLyricsPane(true)

        assert(!prefs.autoResume)
        assert(prefs.autoPlayOnBoot)
        assert(prefs.queueEndPause)
        assert(prefs.muteAutoPause)
        assertEquals(PlayMode.REPEAT_ALL, prefs.defaultPlayMode)
        assert(!prefs.dynamicTheme)
        assert(prefs.foregroundLogEnabled)
        assert(prefs.debugUnlocked)
        assert(!prefs.autoCheckUpdate)
        assert(prefs.lyricOverlay)
        assert(prefs.lyricOverlayFullHeight)
        assert(prefs.lyricOverlayShowTitle)
        assertEquals(PlayerPane.INFO.index, prefs.playerPane)
        assert(prefs.carMode)
        assert(prefs.openPlayerOnLaunch)
        assert(prefs.defaultLyricsPane)
    }

    // ---------------------------------------------------------------- 夹取返回值

    @Test
    fun `setOverlayLines 越界返回夹取后的值`() {
        val range = SettingsDefaults.OVERLAY_LINES_RANGE
        assertEquals(range.first, settings.setOverlayLines(-5))
        assertEquals(range.last, settings.setOverlayLines(99))
        // 落盘的也必须是夹取后的值，否则重启后读回一个越界数
        assertEquals(range.last, prefs.lyricOverlayLines)
    }

    @Test
    fun `字号类设置只挡 0 不设上限`() {
        // v1.2.54：正文 / 标题 / 当前行 / 其他行统一改成磅值，用户要求「不设区间」——
        // 上界不再夹取（999 就该原样落盘），下界只挡 0 / 负数（= 字看不见）。
        assertEquals(999, settings.setOverlayTextSp(999))
        assertEquals(SettingsDefaults.OVERLAY_FONT_MIN_SP, settings.setOverlayTextSp(0))
        assertEquals(999, settings.setOverlayTitleSp(999))
        assertEquals(SettingsDefaults.OVERLAY_FONT_MIN_SP, settings.setOverlayTitleSp(-3))
        // 落盘的也必须是夹取后的值，否则重启后读回一个看不见的字号
        assertEquals(SettingsDefaults.OVERLAY_FONT_MIN_SP, prefs.lyricOverlayTextSp)
        assertEquals(SettingsDefaults.OVERLAY_FONT_MIN_SP, prefs.lyricOverlayTitleSp)
        // 0 对「当前行 / 其他行」是「跟随正文」的哨兵值，不是越界，负数才夹回 0
        assertEquals(0, settings.setLyricOverlayCurrentSp(0))
        assertEquals(0, settings.setLyricOverlayContextSp(-1))
    }

    @Test
    fun `两档开关类设置越界夹到 0到1`() {
        assertEquals(1, settings.setOverlayPauseMode(4))
        assertEquals(1, settings.setOverlayAlign(2))
        assertEquals(0, settings.setOverlayAlign(-3))
        assertEquals(1, prefs.lyricOverlayPauseMode)
        assertEquals(0, prefs.lyricOverlayAlign)
    }

    @Test
    fun `宽度与偏移百分比各自夹到自己的区间`() {
        assertEquals(1, settings.setOverlayWidthPercent(0))
        assertEquals(100, settings.setOverlayWidthPercent(1000))
        assertEquals(
            SettingsDefaults.OVERLAY_FULL_WIDTH_RANGE.first,
            settings.setOverlayFullWidthPercent(-100),
        )
        assertEquals(
            SettingsDefaults.OVERLAY_FULL_WIDTH_RANGE.last,
            settings.setOverlayFullWidthPercent(1000),
        )
        assertEquals(0, settings.setOverlayFullOffsetPercent(-1))
        assertEquals(100, settings.setOverlayFullOffsetPercent(101))
    }

    // ---------------------------------------------------------------- 集合与颜色

    @Test
    fun `隐藏应用名单落盘后可读回`() {
        val apps = setOf("com.a", "com.b")
        settings.setOverlayHiddenApps(apps)
        assertEquals(apps, prefs.lyricOverlayHiddenApps)
    }

    @Test
    fun `文字颜色与歌词缩放等原样落盘`() {
        val color = 0xFF123456.toInt()
        settings.setOverlayTextColor(color)
        assertEquals(color, prefs.lyricOverlayTextColor)

        settings.setLyricScale(1.4f)
        assertEquals(1.4f, prefs.lyricScale, 1e-6f)

        settings.setLyricTapSeeks(true)
        assert(prefs.lyricTapSeeks)

        settings.setCarHideVinyl(true)
        assert(prefs.carHideVinyl)

        settings.setLyricAutoHide(false)
        assert(!prefs.lyricAutoHide)
    }

    @Test
    fun `样式补全各项越界夹到自己的区间并落盘`() {
        // v1.1.52 十项：圆角 / 边框宽高与颜色 / 行距 / 当前行色 / 压暗 / 描边宽色 / 动画 / 标题内容
        assertEquals(SettingsDefaults.OVERLAY_CORNER_RADIUS_RANGE.last, settings.setLyricOverlayCornerRadiusDp(99))
        assertEquals(SettingsDefaults.OVERLAY_BORDER_WIDTH_RANGE.first, settings.setLyricOverlayBorderWidthDp(-1))
        assertEquals(SettingsDefaults.OVERLAY_LINE_SPACING_RANGE.last, settings.setLyricOverlayLineSpacingDp(99))
        assertEquals(SettingsDefaults.OVERLAY_DIM_RANGE.first, settings.setLyricOverlayDimPercent(1))
        assertEquals(SettingsDefaults.OVERLAY_STROKE_WIDTH_RANGE.last, settings.setLyricOverlayStrokeWidthDp(50))
        assertEquals(SettingsDefaults.OVERLAY_FADE_RANGE.first, settings.setLyricOverlayFadeMs(-1))
        assertEquals(3, settings.setLyricOverlayTitleMode(9))
        assertEquals(0, settings.setLyricOverlayTitleMode(-1))
        // 落盘的也必须是夹取后的值（最后一次写的是下界 / 0 档）
        assertEquals(SettingsDefaults.OVERLAY_CORNER_RADIUS_RANGE.last, prefs.lyricOverlayCornerRadiusDp)
        assertEquals(SettingsDefaults.OVERLAY_BORDER_WIDTH_RANGE.first, prefs.lyricOverlayBorderWidthDp)
        assertEquals(SettingsDefaults.OVERLAY_LINE_SPACING_RANGE.last, prefs.lyricOverlayLineSpacingDp)
        assertEquals(SettingsDefaults.OVERLAY_DIM_RANGE.first, prefs.lyricOverlayDimPercent)
        assertEquals(SettingsDefaults.OVERLAY_STROKE_WIDTH_RANGE.last, prefs.lyricOverlayStrokeWidthDp)
        assertEquals(SettingsDefaults.OVERLAY_FADE_RANGE.first, prefs.lyricOverlayFadeMs)
        assertEquals(0, prefs.lyricOverlayTitleMode)
    }

    @Test
    fun `样式补全的颜色项原样落盘`() {
        val current = 0xFFFF8800.toInt()
        val stroke = 0xFF000000.toInt()
        val border = 0x66FFFFFF.toInt()
        settings.setLyricOverlayCurrentColor(current)
        settings.setLyricOverlayStrokeColor(stroke)
        settings.setLyricOverlayBorderColor(border)
        assertEquals(current, prefs.lyricOverlayCurrentColor)
        assertEquals(stroke, prefs.lyricOverlayStrokeColor)
        assertEquals(border, prefs.lyricOverlayBorderColor)
    }

    @Test
    fun `仓库与 prefs 直通读是同一份存储`() {
        // 门面不复制状态：settings.prefs 就是构造时传入的那个实例
        assert(settings.prefs === prefs)
        settings.setOverlayEnabled(true)
        assert(settings.prefs.lyricOverlay)
    }

    @Test
    fun `默认播放方式读到未知枚举值时回落到出厂默认`() {
        raw().edit().putString(KEY_DEFAULT_PLAY_MODE, "UNKNOWN_MODE").commit()
        assertEquals(SettingsDefaults.DEFAULT_PLAY_MODE, prefs.defaultPlayMode)
    }
}
