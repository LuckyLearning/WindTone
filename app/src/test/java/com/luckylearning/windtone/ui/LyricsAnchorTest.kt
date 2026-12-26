package com.luckylearning.windtone.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 歌词当前句锚点：在视口居中基础上向上提 2 行，且不越过视口顶部。
 */
class LyricsAnchorTest {

    @Test
    fun `居中后再向上提两行`() {
        // 视口 1000、当前行高 100、行距 50：居中顶边 = (1000-100)/2 = 450；
        // 上提 2 行（100）后 = 350。
        assertEquals(350f, lyricAnchorTopPx(1000f, 100f, 50f), 0.01f)
    }

    @Test
    fun `小视口时锚点停在顶边不倒挂`() {
        // 居中顶边 40，上提 2×50=100 会变负 → 夹到 0。
        assertEquals(0f, lyricAnchorTopPx(200f, 120f, 50f), 0.01f)
    }

    @Test
    fun `行距变大时当前句位置同比例上移`() {
        // 居中顶边 (1000-100)/2 = 450，再减 2 行行距。
        val a = lyricAnchorTopPx(1000f, 100f, 40f)
        val b = lyricAnchorTopPx(1000f, 100f, 60f)
        assertEquals(450f - 80f, a, 0.01f)
        assertEquals(450f - 120f, b, 0.01f)
        assertEquals(40f, a - b, 0.01f)
    }
}
