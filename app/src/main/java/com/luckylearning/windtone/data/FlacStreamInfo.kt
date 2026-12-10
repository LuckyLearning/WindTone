package com.luckylearning.windtone.data

import android.content.Context
import android.net.Uri

/**
 * FLAC 的 `STREAMINFO` 字节级解析（v1.3.38）。
 *
 * ## 为什么需要
 *
 * 详情页的采样率 / 声道 / 位深 / 时长此前只走 [android.media.MediaExtractor]。真机反馈：
 * 边播边存下来的 FLAC 详情页全是「—」，而 `MediaExtractor` 对这些 SAF 文档 uri 有时
 * 拿不到 `KEY_SAMPLE_RATE`（部分机型 FLAC 轨道只填 mime）。这些值其实**必然存在于
 * STREAMINFO 里**，读文件头 42 字节就能拿到，比开 extractor 快三个数量级。
 *
 * ## 格式
 *
 * `fLaC`(4) + block header(4，type=0 / len=34) + STREAMINFO(34)：
 *  - 前 10 字节：min/max block size、min/max frame size；
 *  - 接着 8 字节：采样率 20bit、声道数-1 3bit、位深-1 5bit、总样本数 36bit；
 *  - 最后 16 字节：MD5。
 */
internal object FlacStreamInfo {

    data class Head(
        val sampleRateHz: Int,
        val channels: Int,
        val bitsPerSample: Int,
        val totalSamples: Long,
    ) {
        val durationMs: Long
            get() = if (sampleRateHz > 0 && totalSamples > 0) totalSamples * 1000 / sampleRateHz else 0L
    }

    /** 读文件头 42 字节解析；不是 FLAC、读失败、字段非法一律返回 null。 */
    fun readHead(context: Context, uri: Uri): Head? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val buf = ByteArray(42)
            var read = 0
            while (read < buf.size) {
                val n = input.read(buf, read, buf.size - read)
                if (n < 0) break
                read += n
            }
            if (read < 42) null else parse(buf)
        }
    }.getOrNull()

    /** 纯 JVM 解析（单测直接构造 42 字节验证）。 */
    internal fun parse(b: ByteArray): Head? {
        if (b.size < 42) return null
        if (b[0] != 'f'.code.toByte() || b[1] != 'L'.code.toByte() ||
            b[2] != 'a'.code.toByte() || b[3] != 'C'.code.toByte()
        ) return null
        // STREAMINFO 必须是第一个 block，且长度固定 34
        if ((b[4].toInt() and 0x7F) != 0) return null
        val len = ((b[5].toInt() and 0xFF) shl 16) or ((b[6].toInt() and 0xFF) shl 8) or (b[7].toInt() and 0xFF)
        if (len < 34) return null

        val p = 8 + 10
        val b0 = b[p].toInt() and 0xFF
        val b1 = b[p + 1].toInt() and 0xFF
        val b2 = b[p + 2].toInt() and 0xFF
        val b3 = b[p + 3].toInt() and 0xFF
        val sampleRate = (b0 shl 12) or (b1 shl 4) or (b2 shr 4)
        val channels = ((b2 shr 1) and 0x07) + 1
        val bits = (((b2 and 0x01) shl 4) or (b3 shr 4)) + 1
        val totalSamples = ((b3.toLong() and 0x0F) shl 32) or
            ((b[p + 4].toLong() and 0xFF) shl 24) or
            ((b[p + 5].toLong() and 0xFF) shl 16) or
            ((b[p + 6].toLong() and 0xFF) shl 8) or
            (b[p + 7].toLong() and 0xFF)
        if (sampleRate <= 0 || channels <= 0 || bits <= 0) return null
        return Head(sampleRate, channels, bits, totalSamples)
    }
}
