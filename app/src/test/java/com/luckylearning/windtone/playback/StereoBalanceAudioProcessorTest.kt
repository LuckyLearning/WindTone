package com.luckylearning.windtone.playback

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

/** B3：居中时处理器须 inactive，避免恒等混音占链。 */
@RunWith(RobolectricTestRunner::class)
@OptIn(UnstableApi::class)
class StereoBalanceAudioProcessorTest {

    @Test
    fun `居中时 isActive 为 false`() {
        val p = StereoBalanceAudioProcessor()
        p.setBalance(0)
        configureStereo(p)
        assertTrue(p.isCentered)
        assertFalse(p.isActive)
    }

    @Test
    fun `偏右时 isActive 为 true`() {
        val p = StereoBalanceAudioProcessor()
        p.setBalance(40)
        configureStereo(p)
        assertFalse(p.isCentered)
        assertTrue(p.isActive)
    }

    @Test
    fun `回到居中重新 inactive`() {
        val p = StereoBalanceAudioProcessor()
        p.setBalance(10)
        configureStereo(p)
        assertTrue(p.isActive)
        p.setBalance(0)
        assertFalse(p.isActive)
    }

    @Test
    fun `偏置激活时非帧对齐输入不会抛下溢异常`() {
        val p16 = StereoBalanceAudioProcessor()
        p16.setBalance(-50)
        configureStereo(p16)
        p16.flush()

        val buf16 = ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(2000)
            putShort(2000)
            putShort(999)
            flip()
        }
        p16.queueInput(buf16)
        assertEquals(0, buf16.remaining())
        assertEquals(4, p16.output.remaining())

        val pf = StereoBalanceAudioProcessor()
        pf.setBalance(50)
        pf.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        pf.flush()

        val bufFloat = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).apply {
            putFloat(0.5f)
            putFloat(0.5f)
            putFloat(0.25f)
            flip()
        }
        pf.queueInput(bufFloat)
        assertEquals(0, bufFloat.remaining())
        assertEquals(8, pf.output.remaining())
    }

    private fun configureStereo(p: StereoBalanceAudioProcessor) {
        p.configure(
            AudioProcessor.AudioFormat(
                /* sampleRate= */ 48_000,
                /* channelCount= */ 2,
                /* encoding= */ C.ENCODING_PCM_16BIT,
            ),
        )
    }
}
