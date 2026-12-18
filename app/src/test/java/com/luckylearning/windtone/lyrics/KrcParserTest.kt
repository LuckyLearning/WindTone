package com.luckylearning.windtone.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * KRC / YRC 解析测试（逐行 + 字级）。
 *
 * 行内字级标签既要**剥离干净**不能漏进正文（旧版曾把 `<00:12.34>退潮` 直接渲染给用户），
 * 也要解析出 [LyricWord] 供逐字高亮消费；拼不回正文时宁可丢逐字也不丢歌词。
 *
 * [wordTagsAreStrippedNotDuplicated] 是回归测试：曾因「行尾剩余文本重复拼接到末字」
 * 导致每行最后一个字渲染成双份。
 */
class KrcParserTest {

    @Test
    fun parsesKrcStyleWordTags() {
        val lyrics = KrcParser.parseText(
            "[0,1000]<0,500,0>你<500,500,0>好",
            LyricSource.SIDECAR_KRC,
        )
        assertTrue(lyrics.synced)
        assertEquals(1, lyrics.lines.size)
        val line = lyrics.lines[0]
        assertEquals("你好", line.text)
        assertEquals(0L, line.timeMs)   // 时间轴取行首 start，而不是行内标签
        assertEquals(2, line.words?.size)
        assertEquals(0L, line.words!![0].timeMs)
        assertEquals(500L, line.words!![1].timeMs)
    }

    @Test
    fun wordTagsAreStrippedNotDuplicated() {
        val lyrics = KrcParser.parseText(
            "[0,1000]<0,500,0>你<500,500,0>好",
            LyricSource.SIDECAR_KRC,
        )
        val line = lyrics.lines[0]
        assertEquals("你好", line.text)                       // 而不是 "你好好"
        assertEquals(false, line.text.contains("<"))          // 标签不能漏进正文
        assertEquals(false, line.text.contains(">"))
    }

    @Test
    fun parsesYrcStyleWordTags() {
        val lyrics = KrcParser.parseText(
            "[100,2000](100,600,0)Hello(700,600,0)World",
            LyricSource.SIDECAR_KRC,
        )
        val line = lyrics.lines[0]
        assertEquals("HelloWorld", line.text)                 // 圆括号标签同样被剥离
        assertEquals(100L, line.timeMs)
        assertEquals(2, line.words?.size)
        // YRC 圆括号是绝对时间，和行首同一条轴。第一个字的起点就是行起点，不能再加一遍。
        assertEquals(100L, line.words!![0].timeMs)
        assertEquals(700L, line.words!![1].timeMs)
    }

    @Test
    fun yrcWordTimesStayOnTheLineClock() {
        val lyrics = KrcParser.parseText(
            "[24340,3460](24340,370,0)街(24710,380,0)灯",
            LyricSource.SIDECAR_KRC,
        )
        val line = lyrics.lines[0]
        assertEquals("街灯", line.text)
        assertEquals(24_340L, line.timeMs)
        assertEquals(24_340L, line.words!![0].timeMs)
        assertEquals(24_710L, line.words!![1].timeMs)
    }

    @Test
    fun parsesPlainLineWithoutWordTags() {
        val lyrics = KrcParser.parseText("[5000,2000]整行歌词", LyricSource.SIDECAR_KRC)
        assertEquals(1, lyrics.lines.size)
        assertEquals(5_000L, lyrics.lines[0].timeMs)
        assertEquals("整行歌词", lyrics.lines[0].text)
    }

    @Test
    fun appliesOffsetAndSorts() {
        val lyrics = KrcParser.parseText(
            "[offset:100]\n[2000,1000]后\n[1000,1000]前",
            LyricSource.SIDECAR_KRC,
        )
        assertEquals(2, lyrics.lines.size)
        assertEquals("前", lyrics.lines[0].text)
        assertEquals(900L, lyrics.lines[0].timeMs)
        assertEquals(1_900L, lyrics.lines[1].timeMs)
    }

    @Test
    fun appliesOffsetToWordTimesToo() {
        val lyrics = KrcParser.parseText(
            "[offset:100]\n[1000,1000]<0,500,0>你<500,500,0>好",
            LyricSource.SIDECAR_KRC,
        )
        val line = lyrics.lines[0]
        // [offset:] 必须同时平移行时间与字级时间，否则逐字高亮整体错位。
        assertEquals(900L, line.timeMs)
        assertEquals(2, line.words?.size)
        assertEquals(900L, line.words!![0].timeMs)
        assertEquals(1_400L, line.words!![1].timeMs)
    }

    @Test
    fun readsWordLyricsMetadata() {
        val lyrics = KrcParser.parseText(
            "[ti:歌名]\n[ar:歌手]\n[0,500]正文",
            LyricSource.SIDECAR_KRC,
        )
        assertEquals("歌名", lyrics.title)
        assertEquals("歌手", lyrics.artist)
    }

    @Test
    fun parsesStandardKrcContainer() {
        val lyrics = KrcParser.parseKrc(krc1("[0,1000]<0,500,0>你<500,500,0>好"), LyricSource.SIDECAR_KRC)
        assertEquals(1, lyrics.lines.size)
        assertEquals("你好", lyrics.lines[0].text)
        assertEquals(0L, lyrics.lines[0].words!![0].timeMs)
        assertEquals(500L, lyrics.lines[0].words!![1].timeMs)
    }

    @Test
    fun plaintextKrcStillParses() {
        val lyrics = KrcParser.parseKrc("[0,1000]你好".toByteArray(Charsets.UTF_8), LyricSource.SIDECAR_KRC)
        assertEquals("你好", lyrics.lines[0].text)
        assertEquals(0L, lyrics.lines[0].timeMs)
    }

    @Test
    fun malformedKrcBytesDoNotCrash() {
        val lyrics = KrcParser.parseKrc(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9), LyricSource.SIDECAR_KRC)
        assertTrue(lyrics.isEmpty)
    }

    @Test
    fun emptyInputYieldsEmptyLyrics() {
        assertTrue(KrcParser.parseText("", LyricSource.SIDECAR_KRC).isEmpty)
    }

    @Test
    fun zlibBombExceedingDecompressedCapReturnsNullQuickly() {
        val key = byteArrayOf(
            0x40, 0x4D, 0x47, 0x61, 0x49, 0x40, 0x54, 0x7D,
            0x5E, 0x75, 0x35, 0x68, 0x48, 0x80.toByte(), 0x2D, 0x5E,
        )
        // 5 MB of zeros (> 4 MB MAX_DECOMPRESSED_BYTES), compresses to ~5 KB
        val bombInput = ByteArray(5 * 1024 * 1024)
        val deflater = java.util.zip.Deflater(java.util.zip.Deflater.BEST_COMPRESSION)
        deflater.setInput(bombInput)
        deflater.finish()
        val compressedBuf = ByteArray(32 * 1024)
        val compressedLen = deflater.deflate(compressedBuf)
        deflater.end()

        val krcBomb = ByteArray(4 + compressedLen)
        krcBomb[0] = 'k'.code.toByte()
        krcBomb[1] = 'r'.code.toByte()
        krcBomb[2] = 'c'.code.toByte()
        krcBomb[3] = '1'.code.toByte()
        for (i in 0 until compressedLen) {
            krcBomb[4 + i] = (compressedBuf[i].toInt() xor key[i % key.size].toInt()).toByte()
        }

        assertNull(KrcParser.inflateXor(krcBomb, 4))
        assertNull(KrcParser.decodeKrc(krcBomb))
        assertTrue(KrcParser.parseKrc(krcBomb, LyricSource.SIDECAR_KRC).isEmpty)
    }

    /** 社区公开的 KRC 密钥。魔数 `krc1` 不参与 XOR，密钥从密文第 0 字节对齐。 */
    private fun krc1(plain: String): ByteArray {
        val key = byteArrayOf(
            0x40, 0x4D, 0x47, 0x61, 0x49, 0x40, 0x54, 0x7D,
            0x5E, 0x75, 0x35, 0x68, 0x48, 0x80.toByte(), 0x2D, 0x5E,
        )
        val input = plain.toByteArray(Charsets.UTF_8)
        val deflater = java.util.zip.Deflater()
        deflater.setInput(input)
        deflater.finish()
        val zipped = ByteArray(input.size + 64)
        val n = deflater.deflate(zipped)
        deflater.end()
        val out = ByteArray(4 + n)
        out[0] = 'k'.code.toByte()
        out[1] = 'r'.code.toByte()
        out[2] = 'c'.code.toByte()
        out[3] = '1'.code.toByte()
        for (i in 0 until n) {
            out[4 + i] = (zipped[i].toInt() xor key[i % key.size].toInt()).toByte()
        }
        return out
    }
}
