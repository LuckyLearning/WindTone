package com.luckylearning.windtone.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * LRC 歌词解析器单元测试（纯 JVM，无需设备）。
 * 覆盖：时间轴、多标签、元信息、offset、增强标签剥离、双语合并、纯文本回落。
 */
class LrcParserTest {

    @Test
    fun parsesStandardTimeline() {
        val lyrics = LrcParser.parse("[00:12.00]第一行\n[01:05.50]第二行", LyricSource.SIDECAR_LRC)
        assertTrue(lyrics.synced)
        assertEquals(2, lyrics.lines.size)
        assertEquals(12_000L, lyrics.lines[0].timeMs)
        assertEquals("第一行", lyrics.lines[0].text)
        assertEquals(65_500L, lyrics.lines[1].timeMs)
        assertEquals("第二行", lyrics.lines[1].text)
        assertEquals(LyricSource.SIDECAR_LRC, lyrics.source)
    }

    @Test
    fun parsesMillisecondAndCentisecondFractions() {
        val a = LrcParser.parse("[00:01.5]x", LyricSource.SIDECAR_LRC)
        assertEquals(1_500L, a.lines[0].timeMs) // 1 位 = 百毫秒
        val b = LrcParser.parse("[00:01.25]x", LyricSource.SIDECAR_LRC)
        assertEquals(1_250L, b.lines[0].timeMs) // 2 位 = 十毫秒
        val c = LrcParser.parse("[00:01.125]x", LyricSource.SIDECAR_LRC)
        assertEquals(1_125L, c.lines[0].timeMs) // 3 位 = 毫秒
    }

    @Test
    fun expandsMultipleTimeTagsOnOneLine() {
        val lyrics = LrcParser.parse("[00:10.00][01:20.00]副歌", LyricSource.SIDECAR_LRC)
        assertEquals(2, lyrics.lines.size)
        assertEquals(10_000L, lyrics.lines[0].timeMs)
        assertEquals(80_000L, lyrics.lines[1].timeMs)
        assertEquals("副歌", lyrics.lines[0].text)
        assertEquals("副歌", lyrics.lines[1].text)
    }

    @Test
    fun readsMetadataTags() {
        val lyrics = LrcParser.parse(
            "[ti:七里香]\n[ar:周杰伦]\n[al:七里香]\n[00:01.00]正文",
            LyricSource.SIDECAR_LRC,
        )
        assertEquals("七里香", lyrics.title)
        assertEquals("周杰伦", lyrics.artist)
        assertEquals("七里香", lyrics.album)
        assertEquals(1, lyrics.lines.size)
    }

    @Test
    fun appliesOffsetMetadata() {
        val lyrics = LrcParser.parse("[offset:500]\n[00:12.00]A\n[00:30.00]B", LyricSource.SIDECAR_LRC)
        assertEquals(500, lyrics.offsetMs)
        assertEquals(11_500L, lyrics.lines[0].timeMs)
        assertEquals(29_500L, lyrics.lines[1].timeMs)
    }

    @Test
    fun offsetNeverProducesNegativeTime() {
        val lyrics = LrcParser.parse("[offset:5000]\n[00:01.00]A", LyricSource.SIDECAR_LRC)
        assertEquals(0L, lyrics.lines[0].timeMs)
    }

    @Test
    fun mergesNearbyLineAsTranslation() {
        val lyrics = LrcParser.parse(
            "[00:12.00]I love you\n[00:12.02]我爱你\n[00:20.00]alone",
            LyricSource.SIDECAR_LRC,
        )
        assertEquals(2, lyrics.lines.size)
        assertEquals("I love you", lyrics.lines[0].text)
        assertEquals("我爱你", lyrics.lines[0].translation)
        assertEquals(20_000L, lyrics.lines[1].timeMs)
    }

    @Test
    fun stripsEnhancedWordTagsButKeepsLineTimeline() {
        val lyrics = LrcParser.parse("[00:12.00]<00:12.00>你<00:12.50>好", LyricSource.SIDECAR_LRC)
        assertTrue(lyrics.synced)
        assertEquals(1, lyrics.lines.size)
        val line = lyrics.lines[0]
        // 标签必须剥离干净，否则会把 "<00:12.00>" 原样显示给用户
        assertEquals("你好", line.text)
        // 时间轴取行首标签，不是行内的字级标签
        assertEquals(12_000L, line.timeMs)
        // 逐字恢复：字级时间轴同时解析出来（剥标签后的 text 与 words 拼回一致）
        assertEquals(2, line.words!!.size)
        assertEquals(LyricWord("你", 12_000L), line.words!![0])
        assertEquals(LyricWord("好", 12_500L), line.words!![1])
    }

    @Test
    fun lengthTagIsNotALyricLine() {
        val lyrics = LrcParser.parse("[length:03:21.50]\n[00:01.00]正文", LyricSource.SIDECAR_LRC)
        assertEquals(1, lyrics.lines.size)
        assertEquals("正文", lyrics.lines[0].text)
        assertEquals(1_000L, lyrics.lines[0].timeMs)
        assertFalse(lyrics.lines.any { it.text.contains("length") })
    }

    @Test
    fun offsetAfterLinesStillShiftsWordTimes() {
        val lyrics = LrcParser.parse(
            "[00:12.00]<00:12.00>你<00:12.50>好\n[offset:500]",
            LyricSource.SIDECAR_LRC,
        )
        val line = lyrics.lines[0]
        assertEquals(11_500L, line.timeMs)
        assertEquals(11_500L, line.words!![0].timeMs)
        assertEquals(12_000L, line.words!![1].timeMs)
    }

    @Test
    fun spaceOnlyWordTokenKeepsTheWordAxis() {
        val lyrics = LrcParser.parse(
            "[00:01.00]<00:01.00>Hello<00:01.50> <00:02.00>world",
            LyricSource.SIDECAR_LRC,
        )
        val line = lyrics.lines[0]
        assertEquals("Hello world", line.text)
        assertEquals(3, line.words!!.size)
        assertEquals(" ", line.words!![1].text)
        assertEquals(1_500L, line.words!![1].timeMs)
    }

    @Test
    fun wordTimingsShiftWithOffset() {
        val lyrics = LrcParser.parse(
            "[offset:500][00:12.00]<00:12.00>你<00:12.50>好",
            LyricSource.SIDECAR_LRC,
        )
        val line = lyrics.lines[0]
        assertEquals(11_500L, line.timeMs)
        assertEquals(11_500L, line.words!![0].timeMs)
        assertEquals(12_000L, line.words!![1].timeMs)
    }

    @Test
    fun multipleLineTagsDoNotReuseWordTimings() {
        // 一行多个 [..] = 同一句重复出现在多处，字级只对应其中一处，一律不认
        val lyrics = LrcParser.parse(
            "[00:12.00][01:20.00]<00:12.00>你<00:12.50>好",
            LyricSource.SIDECAR_LRC,
        )
        assertEquals(2, lyrics.lines.size)
        assertTrue(lyrics.lines.all { it.words == null })
    }

    @Test
    fun wordTextKeepsTrailingSpaces() {
        val lyrics = LrcParser.parse(
            "[00:01.00]<00:01.00>Hello <00:01.40>world",
            LyricSource.SIDECAR_LRC,
        )
        val line = lyrics.lines[0]
        assertEquals("Hello world", line.text)
        assertEquals(LyricWord("Hello ", 1_000L), line.words!![0])
        assertEquals(LyricWord("world", 1_400L), line.words!![1])
    }

    @Test
    fun stripsEnhancedTagsInUntimedLines() {
        // 增强 LRC 偶尔写成一行里多个字级标签但只有一个行首时间戳；只要行首有
        // 时间轴就不会走纯文本分支，正文仍须干净。
        val lyrics = LrcParser.parse(
            "[00:01.00]<00:01.00>Hello <00:01.40>world",
            LyricSource.SIDECAR_LRC,
        )
        assertEquals(1, lyrics.lines.size)
        assertEquals("Hello world", lyrics.lines[0].text)
        assertEquals(1_000L, lyrics.lines[0].timeMs)
    }

    @Test
    fun plainTextFallsBackWithoutTimeline() {
        val lyrics = LrcParser.parse("第一行歌词\n第二行歌词", LyricSource.SIDECAR_TXT)
        assertFalse(lyrics.synced)
        assertEquals(2, lyrics.lines.size)
        assertEquals("第一行歌词", lyrics.lines[0].text)
        assertEquals(LyricSource.SIDECAR_TXT, lyrics.source)
    }

    @Test
    fun hasTimelineDetectsBothForms() {
        assertTrue(LrcParser.hasTimeline("[00:01.00]x"))
        assertTrue(LrcParser.hasTimeline("[1:2.3]x"))
        assertFalse(LrcParser.hasTimeline("[ti:只有元信息]"))
        assertFalse(LrcParser.hasTimeline("[length:03:21.50]"))
        assertFalse(LrcParser.hasTimeline("纯文本"))
    }

    @Test
    fun emptyInputYieldsEmptyLyrics() {
        val lyrics = LrcParser.parse("", LyricSource.SIDECAR_LRC)
        assertTrue(lyrics.isEmpty)
        assertEquals(LyricSource.NONE, lyrics.source)
    }

    @Test
    fun indexAtFindsCurrentLine() {
        val lyrics = LrcParser.parse("[00:10.00]A\n[00:20.00]B\n[00:30.00]C", LyricSource.SIDECAR_LRC)
        assertEquals(-1, lyrics.indexAt(5_000L))
        assertEquals(0, lyrics.indexAt(10_000L))
        assertEquals(0, lyrics.indexAt(19_999L))
        assertEquals(1, lyrics.indexAt(20_000L))
        assertEquals(2, lyrics.indexAt(999_999L))
    }

    /**
     * 同一时间戳的两行 = 原文 + 译文（v1.2.1 修正）。
     *
     * 这是带翻译 LRC 最常见的写法，而旧判据 `next.ms - cur.ms in 1..50` 恰好把它排除在外，
     * 导致译文被当成独立歌词行 —— 表现就是「译文不跟随、一行行往下滚」（真机清单 P1-1 标"没实现"）。
     */
    @Test
    fun mergesSameTimestampLineAsTranslation() {
        val lyrics = LrcParser.parse(
            "[00:12.00]I love you\n[00:12.00]我爱你\n[00:20.00]alone",
            LyricSource.SIDECAR_LRC,
        )
        assertEquals(2, lyrics.lines.size)
        assertEquals("I love you", lyrics.lines[0].text)
        assertEquals("我爱你", lyrics.lines[0].translation)
        assertEquals(20_000L, lyrics.lines[1].timeMs)
    }

    /** 「原文全在前、译文全在后」的块状写法：排序后同一时间戳会相邻，应合并 */
    @Test
    fun mergesBlockStyleTranslation() {
        val lyrics = LrcParser.parse(
            "[00:12.00]I love you\n[00:20.00]alone\n[00:12.00]我爱你\n[00:20.00]孤单",
            LyricSource.SIDECAR_LRC,
        )
        assertEquals(2, lyrics.lines.size)
        assertEquals("我爱你", lyrics.lines[0].translation)
        assertEquals("孤单", lyrics.lines[1].translation)
    }

    /** 重复副歌里同一句被写了两遍：不该被当成译文吃掉 */
    @Test
    fun identicalTextIsNotMergedAsTranslation() {
        val lyrics = LrcParser.parse(
            "[00:12.00]la la\n[00:12.00]la la",
            LyricSource.SIDECAR_LRC,
        )
        assertEquals(2, lyrics.lines.size)
        assertEquals(null, lyrics.lines[0].translation)
    }

    /** 同一时间戳挤了三行：只认第一行原文 + 第一行不同文本作译文，第三行保留为独立行 */
    @Test
    fun thirdLineWithSameTimestampStaysSeparate() {
        val lyrics = LrcParser.parse(
            "[00:12.00]original\n[00:12.00]译文\n[00:12.00]romaji",
            LyricSource.SIDECAR_LRC,
        )
        assertEquals(2, lyrics.lines.size)
        assertEquals("译文", lyrics.lines[0].translation)
        assertEquals("romaji", lyrics.lines[1].text)
    }
}
