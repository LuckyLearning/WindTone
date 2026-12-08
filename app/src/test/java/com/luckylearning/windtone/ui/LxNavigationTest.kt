package com.luckylearning.windtone.ui

import com.luckylearning.windtone.data.SourceMode
import com.luckylearning.windtone.state.LibraryView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LxNavigationTest {

    @Test
    fun backPopsDetailThenPreviousSectionThenStops() {
        var stack = LxBackStack.root()
        stack = LxBackStack.openDetail(stack, LxDetail.RESULTS)
        stack = LxBackStack.select(stack, LxSection.SHEETS)
        stack = LxBackStack.openDetail(stack, LxDetail.SHEET)

        stack = LxBackStack.back(stack)!!
        assertEquals(LxSection.SHEETS, stack.last().section)
        assertEquals(LxDetail.NONE, stack.last().detail)

        stack = LxBackStack.back(stack)!!
        assertEquals(LxSection.SEARCH, stack.last().section)
        assertEquals(LxDetail.RESULTS, stack.last().detail)

        stack = LxBackStack.back(stack)!!
        assertEquals(LxDetail.NONE, stack.last().detail)
        assertNull(LxBackStack.back(stack))
        assertFalse(LxBackStack.canPop(stack))
    }

    @Test
    fun reselectingCurrentSectionExitsDetailWithoutGrowingTheStack() {
        var stack = LxBackStack.select(LxBackStack.root(), LxSection.BOARDS)
        stack = LxBackStack.openDetail(stack, LxDetail.BOARD)
        stack = LxBackStack.select(stack, LxSection.BOARDS)
        assertEquals(listOf(LxSection.SEARCH, LxSection.BOARDS), stack.map { it.section })
        assertEquals(LxDetail.NONE, stack.last().detail)
    }

    @Test
    fun selectingAnExistingSectionPopsBackToIt() {
        var stack = LxBackStack.root()
        stack = LxBackStack.openDetail(stack, LxDetail.RESULTS)
        stack = LxBackStack.select(stack, LxSection.SHEETS)
        stack = LxBackStack.select(stack, LxSection.BOARDS)
        stack = LxBackStack.select(stack, LxSection.SEARCH)
        assertEquals(1, stack.size)
        assertEquals(LxDetail.RESULTS, stack.single().detail)
    }

    @Test
    fun forwardIsDeeperDetailOrALaterSection() {
        val search = LxFrame(LxSection.SEARCH)
        val results = search.copy(detail = LxDetail.RESULTS)
        assertTrue(LxBackStack.forward(search, results))
        assertFalse(LxBackStack.forward(results, search))
        assertTrue(LxBackStack.forward(search, LxFrame(LxSection.BOARDS)))
        assertFalse(LxBackStack.forward(LxFrame(LxSection.BOARDS), search))
    }

    @Test
    fun unifiedMenuHasEverySectionOnce() {
        // 模式开关已删除：三种 mode 入参都返回同一份菜单。
        val expected = listOf(
            "lx:SEARCH", "lx:SHEETS", "lx:BOARDS", "lx:MINE", "aliyun", "scan", "settings",
        )
        assertEquals(expected, SourceMenus.ids(SourceMode.LOCAL))
        assertEquals(expected, SourceMenus.ids(SourceMode.CLOUD))
        assertEquals(expected, SourceMenus.ids(SourceMode.LX))
        // 音源管理已收进设置，不再占一级入口。
        assertFalse(expected.contains("lx:SOURCES"))
    }

    @Test
    fun selectionFollowsTheActiveSectionNotAnotherMode() {
        val search = SourceMenuItem.Lx(LxSection.SEARCH)
        assertTrue(
            SourceMenus.isSelected(search, SourceMode.LOCAL, LibraryView.SONGS, false, LxSection.SEARCH),
        )
        assertFalse(
            SourceMenus.isSelected(search, SourceMode.LX, LibraryView.SONGS, false, LxSection.BOARDS),
        )
        assertTrue(
            SourceMenus.isSelected(SourceMenuItem.Aliyun, SourceMode.LOCAL, LibraryView.SONGS, true, LxSection.SEARCH),
        )
        assertFalse(
            SourceMenus.isSelected(SourceMenuItem.Aliyun, SourceMode.LOCAL, LibraryView.SONGS, false, LxSection.SEARCH),
        )
    }
}
