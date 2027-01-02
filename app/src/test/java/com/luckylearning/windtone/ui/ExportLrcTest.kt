package com.luckylearning.windtone.ui

import com.luckylearning.windtone.lyrics.LyricLine
import com.luckylearning.windtone.lyrics.Lyrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.util.Locale

/**
 * 播放页「导出 LRC」的纯函数回归：时间戳必须是 ASCII 数字，且译文独立成行。
 *
 * 阶段 H 发现导出路径漏用了固定 Locale（与阶段 G 修的 `OnlineSongSaver.lrcTime` 同类）：
 * 在阿拉伯语 / 波斯语默认语言下，`"[%02d:%02d.%02d]".format(...)` 会写出 `[٠١:٠٥.٤٣]`，
 * 导出的 `.lrc` 在电脑、车机上都认不出时间轴。
 */
class ExportLrcTest {

    @Test
    fun exportTimestampIsAsciiUnderArabicLocale() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            val lyrics = Lyrics(
                lines = listOf(
                    LyricLine(timeMs = 65_432L, text = "第一句", translation = "line one"),
                    LyricLine(timeMs = 60_000L * 123 + 4_500L, text = "第二句"),
                ),
                synced = true,
            )
            val out = buildExportLrc(lyrics, "晴天", "周杰伦")
            val lines = out.lines()
            assertEquals("[ti:晴天]", lines[0])
            assertEquals("[ar:周杰伦]", lines[1])
            assertEquals("[01:05.43]第一句", lines[2])
            assertEquals("[01:05.43]line one", lines[3])
            assertEquals("[123:04.50]第二句", lines[4])
            assertFalse(
                "不得写出阿拉伯-印度数字（٠١٢…）",
                out.any { it in '\u0660'..'\u0669' || it in '\u06F0'..'\u06F9' },
            )
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun unsyncedLyricsExportPlainLinesWithHeader() {
        val lyrics = Lyrics(
            lines = listOf(LyricLine(timeMs = -1L, text = "第一行"), LyricLine(timeMs = -1L, text = "第二行")),
            synced = false,
        )
        val out = buildExportLrc(lyrics, "歌名", "歌手")
        assertEquals("[ti:歌名]\n[ar:歌手]\n第一行\n第二行\n", out)
    }
}
