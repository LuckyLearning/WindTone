package com.luckylearning.windtone.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DrawerSwipeTest {

    private val slop = 16f

    @Test
    fun fingerDownDoesNotDecide() {
        assertEquals(DrawerSwipe.Decision.PENDING, DrawerSwipe.decide(4f, 4f, slop))
    }

    @Test
    fun verticalWinsEvenWithSomeHorizontalDrift() {
        // 排行榜上手指很难完全垂直。纵向更大时必须让给列表，不能把后面的位移吃掉。
        assertEquals(DrawerSwipe.Decision.YIELD, DrawerSwipe.decide(20f, 80f, slop))
        assertEquals(DrawerSwipe.Decision.YIELD, DrawerSwipe.decide(-30f, 40f, slop))
        assertEquals(DrawerSwipe.Decision.YIELD, DrawerSwipe.decide(40f, 40f, slop))
    }

    @Test
    fun rightwardDominantSwipeOpensTheDrawer() {
        assertEquals(DrawerSwipe.Decision.OPEN, DrawerSwipe.decide(80f, 10f, slop))
    }

    @Test
    fun leftwardSwipeDoesNotOpenTheDrawer() {
        assertEquals(DrawerSwipe.Decision.YIELD, DrawerSwipe.decide(-80f, 10f, slop))
    }

    @Test
    fun shortDragDoesNotFillTheDrawer() {
        // 旧版 72dp 就 progress=1：手指划 1/4 抽屉宽、抽屉整块弹出，观感「死快」。
        // 现在 200dp 才满开，滑 72dp 只露出约 36%，剩下交给松手后的 spring。
        val fullPx = 400f
        assertEquals(0.36f, DrawerSwipe.progressFor(144f, fullPx), 0.001f)
        assertEquals(0.75f, DrawerSwipe.progressFor(300f, fullPx), 0.001f)
        assertEquals(1f, DrawerSwipe.progressFor(999f, fullPx), 0.001f)
    }

    @Test
    fun commitThresholdIsShorterThanFullDrag() {
        // 短滑也能开，但松手时进度尚未满，spring 才有行程可走。
        assertEquals(false, DrawerSwipe.shouldCommit(160f, 168f))
        assertEquals(true, DrawerSwipe.shouldCommit(168f, 168f))
    }
}
