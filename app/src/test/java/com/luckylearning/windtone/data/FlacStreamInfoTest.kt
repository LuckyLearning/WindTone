package com.luckylearning.windtone.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.File

/**
 * FLAC `STREAMINFO` 字节级解析：详情页的采样率 / 声道 / 位深 / 时长从这里来，
 * 不再依赖可能对 SAF 文档 uri 失效的 MediaExtractor。
 */
class FlacStreamInfoTest {

    private val head get() = File("src/test/resources/fixtures/audio/sample.flac").readBytes()

    @Test
    fun `从真实文件头读出采样率 声道 位深 时长`() {
        val info = FlacStreamInfo.parse(head.copyOfRange(0, 42))
        assertNotNull(info)
        assertEquals(44100, info!!.sampleRateHz)
        assertEquals(1, info.channels)
        assertEquals(16, info.bitsPerSample)
        // ffmpeg 生成的是 3 秒正弦波，总样本 132300 / 44100 = 3000ms
        assertEquals(3000L, info.durationMs)
    }

    @Test
    fun `不是 FLAC 或长度不足时返回 null`() {
        assertEquals(null, FlacStreamInfo.parse(ByteArray(42)))
        assertEquals(null, FlacStreamInfo.parse(ByteArray(8)))
        assertEquals(null, FlacStreamInfo.parse("OggS".toByteArray() + ByteArray(40)))
    }
}
