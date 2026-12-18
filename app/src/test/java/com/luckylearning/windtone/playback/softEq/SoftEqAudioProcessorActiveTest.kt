package com.luckylearning.windtone.playback.softEq

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** B2：SoftEq 关闭时 isActive=false，Media3 跳过（不改滤波核）。 */
@RunWith(RobolectricTestRunner::class)
@OptIn(UnstableApi::class)
class SoftEqAudioProcessorActiveTest {

    @Test
    fun `关闭时即使有增益也 inactive`() {
        val p = SoftEqAudioProcessor()
        p.setCurve(SoftEqEngine.DEFAULT_CENTERS_HZ, intArrayOf(300, 0, 0, 0, 0))
        p.setEnabled(false)
        configure(p)
        assertFalse(p.isActive)
    }

    @Test
    fun `开启且有增益时 active`() {
        val p = SoftEqAudioProcessor()
        p.setEnabled(true)
        p.setCurve(SoftEqEngine.DEFAULT_CENTERS_HZ, intArrayOf(300, 0, 0, 0, 0))
        configure(p)
        assertTrue(p.isActive)
    }

    @Test
    fun `开启但平直曲线 inactive`() {
        val p = SoftEqAudioProcessor()
        p.setEnabled(true)
        p.setCurve(SoftEqEngine.DEFAULT_CENTERS_HZ, IntArray(5))
        configure(p)
        assertFalse(p.isActive)
    }

    @Test
    fun `非帧对齐输入缓冲安全处理不越界`() {
        val p16 = SoftEqAudioProcessor()
        p16.setEnabled(true)
        p16.setCurve(SoftEqEngine.DEFAULT_CENTERS_HZ, intArrayOf(300, 0, 0, 0, 0))
        configure(p16)
        p16.flush()

        // 2ch PCM16 帧长 4 字节：喂入 6 字节（1 整帧 + 2 字节残尾）与 3 字节（不足 1 帧）均不得越界
        val unaligned16 = ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(4000)
            putShort(-4000)
            putShort(1234)
            flip()
        }
        p16.queueInput(unaligned16)
        assertEquals(0, unaligned16.remaining())
        assertEquals(4, p16.output.remaining())

        val tiny16 = ByteBuffer.allocate(3).order(ByteOrder.LITTLE_ENDIAN)
        p16.queueInput(tiny16)
        assertEquals(0, tiny16.remaining())
        assertEquals(0, p16.output.remaining())

        val pf = SoftEqAudioProcessor()
        pf.setEnabled(true)
        pf.setCurve(SoftEqEngine.DEFAULT_CENTERS_HZ, intArrayOf(300, 0, 0, 0, 0))
        pf.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        pf.flush()

        val unalignedFloat = ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN).apply {
            putFloat(0.25f)
            putFloat(-0.25f)
            putShort(0)
            flip()
        }
        pf.queueInput(unalignedFloat)
        assertEquals(0, unalignedFloat.remaining())
        assertEquals(8, pf.output.remaining())
    }

    private fun configure(p: SoftEqAudioProcessor) {
        p.configure(
            AudioProcessor.AudioFormat(
                /* sampleRate= */ 48_000,
                /* channelCount= */ 2,
                /* encoding= */ C.ENCODING_PCM_16BIT,
            ),
        )
    }
}
