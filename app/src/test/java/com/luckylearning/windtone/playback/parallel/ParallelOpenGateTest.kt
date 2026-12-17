package com.luckylearning.windtone.playback.parallel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 探测总长发生在锁外。第二路如果也开始写，两个下载器会抢同一个 .part。
 */
class ParallelOpenGateTest {

    @Test
    fun secondOpenWhileProbingDoesNotStartAnotherWriter() {
        val gate = ParallelOpenGate()
        gate.setCurrent("a")
        assertEquals(ParallelBegin.Probe, gate.begin("a"))
        assertEquals(ParallelBegin.Skip, gate.begin("a"))
        assertTrue(gate.finishProbe("a", true))
        assertEquals(ParallelBegin.Join, gate.begin("a"))
    }

    @Test
    fun switchedSongDoesNotPublishTheProbe() {
        val gate = ParallelOpenGate()
        gate.setCurrent("a")
        assertEquals(ParallelBegin.Probe, gate.begin("a"))
        gate.setCurrent("b")
        gate.release()
        assertFalse(gate.finishProbe("a", true))
        assertEquals(ParallelBegin.Probe, gate.begin("b"))
    }
}
