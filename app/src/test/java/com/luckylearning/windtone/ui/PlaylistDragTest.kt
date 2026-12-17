package com.luckylearning.windtone.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 歌单拖动一次跨过多行时，被拖的那一首要连续换位，不能在原地下标上反复对调。
 */
class PlaylistDragTest {

    @Test
    fun fastDragDownMovesTheSameItemAcrossRows() {
        val order = mutableListOf("A", "B", "C", "D")
        val (index, offset) = stepPlaylistDrag(order, fromIndex = 2, dragOffsetPx = 160f, rowHeightPx = 100f)
        assertEquals(listOf("A", "B", "D", "C"), order)
        assertEquals(3, index)
        assertEquals(60f, offset)
    }

    @Test
    fun fastDragUpMovesTheSameItemAcrossRows() {
        val order = mutableListOf("A", "B", "C", "D")
        val (index, offset) = stepPlaylistDrag(order, fromIndex = 2, dragOffsetPx = -160f, rowHeightPx = 100f)
        assertEquals(listOf("C", "A", "B", "D"), order)
        assertEquals(0, index)
        assertEquals(40f, offset)
    }

    @Test
    fun halfRowDoesNotSwap() {
        val order = mutableListOf("A", "B", "C")
        val (index, offset) = stepPlaylistDrag(order, fromIndex = 1, dragOffsetPx = 40f, rowHeightPx = 100f)
        assertEquals(listOf("A", "B", "C"), order)
        assertEquals(1, index)
        assertEquals(40f, offset)
    }
}
