package com.luckylearning.windtone.data.online

import com.luckylearning.windtone.data.online.source.OnlineTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 在线换源候选过滤与排序（[OnlineFailover]）。
 *
 * 只测纯函数（归一与排序），不触发真实搜索：
 * 换源是网络失败后的兜底，排序错了会把翻唱 / 伴奏 / 会员曲推到前面，
 * 用户按下重试听到的却完全不是同一首歌。
 */
class OnlineFailoverTest {

    private fun track(
        sourceId: String,
        id: String,
        title: String,
        artist: String = "周杰伦",
        durationMs: Long = 240_000L,
        vip: Boolean = false,
    ) = OnlineTrack(
        sourceId = sourceId,
        songId = id,
        title = title,
        artist = artist,
        durationMs = durationMs,
        vip = vip,
    )

    // ---------------------------------------------------------------- normalize

    @Test
    fun `归一去掉括号副标题与标点并转小写`() {
        assertEquals("晴天", OnlineFailover.normalize("晴天 (Live)"))
        assertEquals("晴天", OnlineFailover.normalize("晴天（伴奏）"))
        assertEquals("晴天", OnlineFailover.normalize("晴天 [DJ版]"))
        assertEquals("helloworld", OnlineFailover.normalize("Hello, World!"))
        assertEquals("周杰伦夜曲", OnlineFailover.normalize("周杰伦·夜曲"))
        assertEquals("", OnlineFailover.normalize("  （纯括号） "))
    }

    // ---------------------------------------------------------------- 过滤

    @Test
    fun `排除原曲自身_会员曲_歌名不匹配与歌手不匹配`() {
        val original = track("kw", "1", "晴天")
        val candidates = listOf(
            original, // 原曲自身
            track("kw", "2", "晴天", vip = true), // 会员
            track("kg", "3", "晴天"), // 合格
            track("qq", "4", "晴天娃娃"), // 歌名不相等但更长；按包含规则可能进（低分）
            track("wy", "5", "夜曲"), // 歌名不匹配
            track("tx", "6", "晴天", artist = "别人"), // 歌手不匹配
        )
        val ranked = OnlineFailover.rankCandidates(
            candidates = candidates,
            title = "晴天",
            artist = "周杰伦",
            excludeKey = original.stableKey,
            excludePlatform = "kw",
            durationMs = 240_000L,
        )
        val keys = ranked.map { it.stableKey }
        assertTrue(original.stableKey !in keys)
        assertTrue("lx:kw:2" !in keys)
        assertTrue("lx:wy:5" !in keys)
        assertTrue("lx:tx:6" !in keys)
        assertEquals("lx:kg:3", keys.first())
    }

    @Test
    fun `歌手为空时只按歌名匹配`() {
        val candidates = listOf(
            track("kg", "1", "晴天", artist = "任意歌手"),
            track("qq", "2", "夜曲", artist = "周杰伦"),
        )
        val ranked = OnlineFailover.rankCandidates(
            candidates = candidates,
            title = "晴天",
            artist = "",
            excludeKey = "lx:kw:9",
            excludePlatform = "kw",
        )
        assertEquals(listOf("lx:kg:1"), ranked.map { it.stableKey })
    }

    // ---------------------------------------------------------------- 排序

    @Test
    fun `精确歌名优先_其次其它平台_再按时长接近程度`() {
        val exactOtherClose = track("kg", "1", "晴天", durationMs = 241_000L)
        val exactOtherFar = track("qq", "2", "晴天", durationMs = 500_000L)
        val exactSamePlatform = track("kw", "3", "晴天", durationMs = 240_000L)
        val partial = track("wy", "4", "晴天现场版", durationMs = 240_000L)
        val ranked = OnlineFailover.rankCandidates(
            candidates = listOf(partial, exactSamePlatform, exactOtherFar, exactOtherClose),
            title = "晴天",
            artist = "周杰伦",
            excludeKey = "lx:kw:99",
            excludePlatform = "kw",
            durationMs = 240_000L,
        )
        assertEquals(
            listOf(
                exactOtherClose.stableKey,
                exactOtherFar.stableKey,
                exactSamePlatform.stableKey,
                partial.stableKey,
            ),
            ranked.map { it.stableKey },
        )
    }

    @Test
    fun `时长未知的候选排在有具体时长之后`() {
        val unknown = track("kg", "1", "晴天", durationMs = 0L)
        val known = track("qq", "2", "晴天", durationMs = 400_000L)
        val ranked = OnlineFailover.rankCandidates(
            candidates = listOf(unknown, known),
            title = "晴天",
            artist = "周杰伦",
            excludeKey = "lx:kw:99",
            excludePlatform = "kw",
            durationMs = 240_000L,
        )
        assertEquals(listOf(known.stableKey, unknown.stableKey), ranked.map { it.stableKey })
    }

    @Test
    fun `多歌手候选按命中 token 数排序`() {
        val both = track("kg", "1", "珊瑚海", artist = "周杰伦、梁心颐")
        val one = track("qq", "2", "珊瑚海", artist = "周杰伦")
        val ranked = OnlineFailover.rankCandidates(
            candidates = listOf(one, both),
            title = "珊瑚海",
            artist = "周杰伦/梁心颐",
            excludeKey = "lx:kw:99",
            excludePlatform = "kw",
        )
        assertEquals(listOf(both.stableKey, one.stableKey), ranked.map { it.stableKey })
    }

    @Test
    fun `重复候选只留一条`() {
        val a = track("kg", "1", "晴天")
        val b = track("kg", "1", "晴天")
        val ranked = OnlineFailover.rankCandidates(
            candidates = listOf(a, b),
            title = "晴天",
            artist = "周杰伦",
            excludeKey = "lx:kw:99",
            excludePlatform = "kw",
        )
        assertEquals(1, ranked.size)
    }
}
