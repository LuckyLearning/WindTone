package com.luckylearning.windtone.data.online

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 本地曲自动取词兜底的接线契约（v1.3.101）。
 *
 * 用户设了「歌词默认获取平台 = 酷狗」，本地歌无歌词时仍显示「暂无歌词」，
 * 手动「搜索歌词」第一条却能取到 —— 根因是默认平台此前只在 `song.isOnline`
 * 的在线曲链路生效，本地曲走完文件链路直接判空。这里锁住三件事：
 *  1. 本地 / 网盘曲在文件链路与本地同名曲都空之后，会调 `OnlineLyrics.fetchForLocal`；
 *  2. 兜底放在 LocalLyricsMatch 之后（同名文件 / 本地同名曲优先，不改变原优先级）；
 *  3. `fetchForLocal` 按 `lyricPlatformOrder(preferred)` 走平台，默认平台排最前。
 */
class LocalLyricsFallbackContractTest {

    private fun source(rel: String): String =
        listOf(File("src/main/java/com/luckylearning/windtone/$rel"),
            File("app/src/main/java/com/luckylearning/windtone/$rel"))
            .firstOrNull { it.isFile }?.readText()
            ?: error("找不到 $rel（当前目录 ${File(".").absolutePath}）")

    @Test
    fun `本地曲无歌词时接上默认平台在线兜底`() {
        val text = source("playback/PlaybackEngineSession.kt")
        assertTrue(
            "loadLyrics 必须在 !song.isOnline 且 raw 为空时调 OnlineLyrics.fetchForLocal",
            text.contains("OnlineLyrics.fetchForLocal(app, song)"),
        )
        assertTrue(
            "兜底必须限定非在线曲（在线曲仍走自己的 fetch + 重试）",
            text.contains("if (raw.isEmpty && !song.isOnline)"),
        )
        val localMatch = text.indexOf("LocalLyricsMatch.find(librarySongs, song)")
        val fallback = text.indexOf("OnlineLyrics.fetchForLocal(app, song)")
        assertTrue("本地同名曲匹配必须在在线兜底之前", localMatch in 1 until fallback)
    }

    @Test
    fun `兜底按默认平台优先的平台顺序搜索`() {
        val text = source("data/online/OnlineLyrics.kt")
        assertTrue(
            "fetchForLocal 必须用 lyricPlatformOrder(preferred) 作为搜索源顺序",
            text.contains("sources = lyricPlatformOrder(preferred)"),
        )
        assertTrue(
            "缓存键要带默认平台，切换平台后不复用旧结果",
            text.contains("val cacheKey = song.stableKey + \"|\" + preferred + \"|local\""),
        )
        assertTrue(
            "候选匹配必须走同一套 pickBestCandidate 严格口径",
            text.contains("pickBestCandidate(song.title, song.artist, result.tracks)"),
        )
    }
}
