package com.luckylearning.windtone.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 长音频逐曲断点存储（[TrackResumeStore]）：
 * 边界阈值、落盘 / 读取 / 清除、以及 60 首上限的淘汰。
 */
@RunWith(RobolectricTestRunner::class)
class TrackResumeStoreTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("track_resume", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        context.getSharedPreferences("track_resume", Context.MODE_PRIVATE).edit().clear().commit()
    }

    // ---------------------------------------------------------------- 阈值

    @Test
    fun `短于十分钟的曲目不记不续`() {
        val dur = TrackResumeStore.MIN_DURATION_MS - 1
        assertFalse(TrackResumeStore.shouldRemember(dur, dur / 2))
        assertFalse(TrackResumeStore.shouldResume(dur, dur / 2))
    }

    @Test
    fun `刚开播不足十五秒不记_靠近结尾视为听完`() {
        val dur = 30 * 60 * 1000L
        assertFalse(TrackResumeStore.shouldRemember(dur, TrackResumeStore.MIN_POSITION_MS - 1))
        assertTrue(TrackResumeStore.shouldRemember(dur, TrackResumeStore.MIN_POSITION_MS))
        assertTrue(TrackResumeStore.shouldRemember(dur, dur - TrackResumeStore.END_MARGIN_MS - 1))
        assertFalse(TrackResumeStore.shouldRemember(dur, dur - TrackResumeStore.END_MARGIN_MS))
        assertFalse(TrackResumeStore.shouldResume(dur, dur - TrackResumeStore.END_MARGIN_MS))
        assertTrue(TrackResumeStore.shouldResume(dur, dur - TrackResumeStore.END_MARGIN_MS - 1))
    }

    // ---------------------------------------------------------------- 存取

    @Test
    fun `保存后可按稳定键读回_清除只影响该曲`() {
        TrackResumeStore.save(context, "local:1", 120_000L)
        TrackResumeStore.save(context, "local:2", 300_000L)
        assertEquals(120_000L, TrackResumeStore.positionOf(context, "local:1"))
        assertEquals(300_000L, TrackResumeStore.positionOf(context, "local:2"))

        TrackResumeStore.clear(context, "local:1")
        assertEquals(0L, TrackResumeStore.positionOf(context, "local:1"))
        assertEquals(300_000L, TrackResumeStore.positionOf(context, "local:2"))
    }

    @Test
    fun `空白键与非正进度不落盘`() {
        TrackResumeStore.save(context, " ", 100_000L)
        TrackResumeStore.save(context, "local:1", 0L)
        assertEquals(0L, TrackResumeStore.positionOf(context, ""))
        assertEquals(0L, TrackResumeStore.positionOf(context, "local:1"))
    }

    @Test
    fun `重存同一首覆盖旧进度`() {
        TrackResumeStore.save(context, "local:1", 100_000L)
        TrackResumeStore.save(context, "local:1", 200_000L)
        assertEquals(200_000L, TrackResumeStore.positionOf(context, "local:1"))
    }

    @Test
    fun `超过上限时淘汰最早记录`() {
        val total = TrackResumeStore.MAX_ENTRIES + 5
        for (i in 0 until total) {
            TrackResumeStore.save(context, "k$i", 100_000L + i)
        }
        assertEquals(0L, TrackResumeStore.positionOf(context, "k0"))
        assertEquals(0L, TrackResumeStore.positionOf(context, "k4"))
        assertEquals(100_005L, TrackResumeStore.positionOf(context, "k5"))
        assertEquals(100_000L + total - 1, TrackResumeStore.positionOf(context, "k${total - 1}"))
    }
}
