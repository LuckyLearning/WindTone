package com.luckylearning.windtone.lyrics

import java.io.ByteArrayOutputStream
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/**
 * KRC / YRC 歌词解析器（**逐行**精度）。
 *
 *  - KRC（酷狗）：整文件按 16 字节密钥 XOR 后接 zlib 压缩；
 *    行格式 `[start,duration]<start,duration,0>字<...>字`
 *  - YRC（网易云音乐）：明文；
 *    行格式 `[start,duration](start,duration,0)字(...)`，也可为 `[start,duration]整行`
 *
 * 字级时间轴（逐字歌词）：KRC 的 `<start,dur,0>字` 与 YRC 的 `(start,dur,0)字`
 * 都会解析成 [LyricWord]。两种括号不是同一口时钟：
 *  - KRC 尖括号是**相对行起始的偏移**，要加 `lineStart`；
 *  - YRC 圆括号是**绝对时间**，和行首 `[start,dur]` 同一条时间轴（第一个字的起点通常就等于行起点）。
 * `duration` 不用（切段只看下一个字的起点）。
 * 若字级拼不回正文，宁可丢逐字也不丢歌词（退回纯文本行）。
 */
object KrcParser {

    /** KRC 解密密钥（社区公开） */
    private val KRC_KEY = byteArrayOf(
        0x40, 0x4D, 0x47, 0x61, 0x49, 0x40, 0x54, 0x7D,
        0x5E, 0x75, 0x35, 0x68, 0x48, 0x80.toByte(), 0x2D, 0x5E,
    )

    /** 行头：`[行起点,行时长]正文`（行时长已不再使用，能匹配上即可） */
    private val KRC_LINE = Regex("^\\[(\\d+),(\\d+)](.*)$")

    /** 行内的字级标签：KRC 尖括号是相对偏移，YRC 圆括号是绝对毫秒。第 1 捕获组是这个数。 */
    private val KRC_WORD = Regex("<(\\d+),(\\d+),\\d+>")
    private val YRC_WORD = Regex("\\((\\d+),(\\d+),\\d+\\)")

    private val META = Regex(
        "\\[(ti|ar|al|by|offset|length|re|ve|au|kana|hash|total):([^]]*)]",
        RegexOption.IGNORE_CASE,
    )

    /** 解析 KRC 原始字节（自动解密解压） */
    fun parseKrc(raw: ByteArray, source: LyricSource): Lyrics {
        val text = decodeKrc(raw) ?: return Lyrics.EMPTY.copy(source = source)
        return parseText(text, source)
    }

    /** 解析明文（KRC 已解密 / YRC） */
    fun parseText(text: String, source: LyricSource): Lyrics {
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var offset = 0L
        val lines = ArrayList<LyricLine>(128)

        for (line0 in text.split('\n')) {
            val line = line0.trim('\r', '\uFEFF').trim()
            if (line.isEmpty()) continue

            META.findAll(line).forEach { m ->
                when (m.groupValues[1].lowercase()) {
                    "ti" -> if (title.isNullOrBlank()) title = m.groupValues[2].trim()
                    "ar" -> if (artist.isNullOrBlank()) artist = m.groupValues[2].trim()
                    "al" -> if (album.isNullOrBlank()) album = m.groupValues[2].trim()
                    "offset" -> offset = m.groupValues[2].trim().toLongOrNull() ?: 0L
                }
            }
            val body = META.replace(line, "").trim()
            if (body.isEmpty()) continue

            val m = KRC_LINE.find(body) ?: continue
            val lineStart = m.groupValues[1].toLongOrNull() ?: continue

            val wordBody = m.groupValues[3]
            val words = parseWords(wordBody, lineStart)
            val plain = wordBody
                .replace(KRC_WORD, "")
                .replace(YRC_WORD, "")
                .trim()
            if (plain.isNotEmpty()) {
                // 拼不回正文就丢逐字（译文 / 元数据动过的行会走这里）
                val safe = words?.takeIf { it.joinToString("") { w -> w.text } == plain }
                lines.add(LyricLine(lineStart, plain, words = safe))
            }
        }

        if (lines.isEmpty()) return Lyrics.EMPTY.copy(source = source)
        val adjusted = lines.map { l ->
            val t = l.timeMs - offset
            // 行时间与字级时间必须同一口径：KRC 的 [offset:] 对两者都生效。
            // 只平移行时间会让逐字高亮整体错位（尤其 offset 为负时）。
            val shiftedWords = l.words?.map { w ->
                val wt = w.timeMs - offset
                w.copy(timeMs = if (wt < 0L) 0L else wt)
            }
            l.copy(timeMs = if (t < 0) 0L else t, words = shiftedWords)
        }.sortedBy { it.timeMs }
        return Lyrics(
            lines = adjusted,
            synced = true,
            title = title,
            artist = artist,
            album = album,
            offsetMs = offset.toInt(),
            source = source,
        )
    }

    /**
     * 解析 KRC / YRC 的行内字级标签。
     * 尖括号时间 = `lineStart + 标签`；圆括号时间就是标签本身（绝对时间）。
     * 字的文本 = 本标签之后到下一标签之前的全部字符；解不出返回 null。
     * 只含空格的字也保留：丢掉之后拼不回正文，整行的逐字轴会被上层扔掉。
     */
    private fun parseWords(body: String, lineStart: Long): List<LyricWord>? {
        // 两种括号按正文里出现的顺序统一收集，避免 KRC/YRC 混排时错位
        val matches = (KRC_WORD.findAll(body).toList() + YRC_WORD.findAll(body).toList())
            .sortedBy { it.range.first }
        if (matches.isEmpty()) return null
        val out = ArrayList<LyricWord>(matches.size)
        for ((index, match) in matches.withIndex()) {
            val from = match.range.last + 1
            val to = matches.getOrNull(index + 1)?.range?.first ?: body.length
            if (to <= from) continue
            val text = body.substring(from, to)
            if (text.isEmpty()) continue
            val stamp = match.groupValues[1].toLongOrNull() ?: continue
            val time = if (match.value.startsWith("(")) stamp else lineStart + stamp
            out += LyricWord(text, time)
        }
        return out.ifEmpty { null }
    }

    /** 单份 KRC 解压后上限（4 MB）：挡住恶意/损坏文件的 zlib 压缩炸弹 */
    internal const val MAX_DECOMPRESSED_BYTES = 4 * 1024 * 1024

    /**
     * KRC 容器：标准文件是 4 字节 `krc1` +（从第 5 字节起按密钥 XOR 的 zlib）。
     * 密钥对齐的是密文的第 0 字节，不是文件的第 0 字节；把魔数也 XOR 进去，zlib 解不开，整首歌词为空。
     * 没有魔数的旧文件仍按整段 XOR。已经是明文（以 `[` 开头）则直接当文本。
     */
    internal fun decodeKrc(raw: ByteArray): String? {
        plaintextKrc(raw)?.let { return it }
        if (raw.size < 8) return null
        if (isKrc1(raw)) inflateXor(raw, 4)?.let { return it }
        return inflateXor(raw, 0)
    }

    private fun isKrc1(raw: ByteArray): Boolean =
        raw.size >= 4 && raw[0] == 'k'.code.toByte() && raw[1] == 'r'.code.toByte() &&
            raw[2] == 'c'.code.toByte() && raw[3] == '1'.code.toByte()

    private fun plaintextKrc(raw: ByteArray): String? {
        var start = 0
        if (raw.size >= 3 && raw[0] == 0xEF.toByte() && raw[1] == 0xBB.toByte() && raw[2] == 0xBF.toByte()) {
            start = 3
        }
        if (start >= raw.size || raw[start] != '['.code.toByte()) return null
        return String(raw, Charsets.UTF_8).trimStart('\uFEFF')
    }

    internal fun inflateXor(raw: ByteArray, offset: Int): String? {
        if (offset < 0 || offset >= raw.size) return null
        val xored = ByteArray(raw.size - offset)
        for (i in xored.indices) {
            xored[i] = (raw[i + offset].toInt() xor KRC_KEY[i % KRC_KEY.size].toInt()).toByte()
        }
        val inflater = Inflater()
        return try {
            inflater.setInput(xored)
            val initialCap = minOf(raw.size.toLong() * 4L, 64 * 1024L).coerceAtLeast(256L).toInt()
            val out = ByteArrayOutputStream(initialCap)
            val buf = ByteArray(16 * 1024)
            var totalOut = 0
            var zeroReads = 0
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n == 0) {
                    if (inflater.finished() || inflater.needsInput() || inflater.needsDictionary() || ++zeroReads > 1) {
                        break
                    }
                    continue
                }
                zeroReads = 0
                totalOut += n
                if (totalOut > MAX_DECOMPRESSED_BYTES) return null
                out.write(buf, 0, n)
            }
            val text = String(out.toByteArray(), Charsets.UTF_8)
            text.takeIf { it.isNotEmpty() }
        } catch (_: DataFormatException) {
            null
        } catch (_: Throwable) {
            null
        } finally {
            inflater.end()
        }
    }
}
