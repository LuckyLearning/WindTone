package com.luckylearning.windtone.voice

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 车机语音调试日志开关：默认关，关闭时不收集、不保留日志，开启后才记录。
 */
class VoiceDebugLogTest {

    @Before
    fun setUp() {
        VoiceDebugLog.setEnabled(false)
    }

    @After
    fun tearDown() {
        VoiceDebugLog.setEnabled(false)
    }

    @Test
    fun `默认关闭时 append 不记录且快照为空`() {
        VoiceDebugLog.append("收到", "action=TEST")

        assertTrue(VoiceDebugLog.snapshot().isEmpty())
    }

    @Test
    fun `开启后才记录日志`() {
        VoiceDebugLog.setEnabled(true)
        VoiceDebugLog.append("收到", "action=TEST")

        val logs = VoiceDebugLog.snapshot()
        assertEquals(1, logs.size)
        assertTrue(logs.single().contains("[收到] action=TEST"))
    }

    @Test
    fun `关闭开关会清空已有日志并停止后续记录`() {
        VoiceDebugLog.setEnabled(true)
        VoiceDebugLog.append("收到", "first")
        assertEquals(1, VoiceDebugLog.snapshot().size)

        VoiceDebugLog.setEnabled(false)
        VoiceDebugLog.append("收到", "second")

        assertTrue(VoiceDebugLog.snapshot().isEmpty())
    }
}
