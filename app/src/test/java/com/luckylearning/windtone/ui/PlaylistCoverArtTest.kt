package com.luckylearning.windtone.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistCoverArtTest {

    @Test
    fun `小图不降采样`() {
        assertEquals(1, computeCoverInSampleSize(srcWidth = 120, srcHeight = 120, targetPx = 156))
        assertEquals(1, computeCoverInSampleSize(srcWidth = 0, srcHeight = 0, targetPx = 156))
    }

    @Test
    fun `大图按 2 的幂次降采样且解码后不小于目标边长`() {
        val sample = computeCoverInSampleSize(srcWidth = 2000, srcHeight = 2000, targetPx = 200)
        assertEquals(8, sample)
        assertTrue(2000 / sample >= 200)
    }

    @Test
    fun `极端长图受最大纹理边长约束避免撑爆 HWUI`() {
        val sample = computeCoverInSampleSize(
            srcWidth = 400,
            srcHeight = 9000,
            targetPx = 300,
            maxEdgePx = 2048,
        )
        assertTrue("采样后长边必须 <= 2048", 9000 / sample <= 2048)
    }
}
