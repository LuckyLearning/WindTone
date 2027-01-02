package com.luckylearning.windtone.data

import java.io.InputStream
import java.io.InputStreamReader

/**
 * 有界读取文本流：按 UTF-8 解码，最多读 [maxChars] 个字符；超过即返回 null。
 *
 * 为什么单独一个工具：用户挑来的文件（歌单备份、EQ 预设）大小完全不受控，
 * 旧实现 `readText()` / `readBytes()` 会把整份文件一次读进堆——挑错一个几百 MB 的
 * 文件就是一次 OOM。这里与 `UpdateChecker.readCappedText` 同口径：
 * 「超限就放弃」而不是「读满截断」，免得把半截 JSON 当完整文件继续解析。
 *
 * 流由调用方负责关闭（与 `InputStream` 的常规约定一致）。
 */
internal fun readUtf8Capped(input: InputStream, maxChars: Int): String? {
    if (maxChars <= 0) return null
    val reader = InputStreamReader(input, Charsets.UTF_8)
    val buf = CharArray(8 * 1024)
    val sb = StringBuilder()
    while (sb.length < maxChars) {
        val want = minOf(buf.size, maxChars - sb.length)
        val n = reader.read(buf, 0, want)
        if (n < 0) return sb.toString()
        sb.append(buf, 0, n)
    }
    // 刚好读满上限：再看一眼是否还有剩余；有剩余说明文件超限。
    return if (reader.read() < 0) sb.toString() else null
}
