package com.luckylearning.windtone.ui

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
    fun forwardFollowsStackPushAndPopNotEnumOrder() {
        // 同帧钻进 / 退出子页
        val root = listOf(LxFrame(LxSection.SEARCH))
        val withDetail = listOf(LxFrame(LxSection.SEARCH, LxDetail.RESULTS))
        assertTrue(LxBackStack.forward(root, withDetail))
        assertFalse(LxBackStack.forward(withDetail, root))

        // 关键回归：从「歌单」点抽屉的「搜索」是压一帧（前进），
        // SEARCH 的枚举序号虽然比 SHEETS 小，也不能判成后退。
        val sheets = listOf(LxFrame(LxSection.SHEETS))
        val sheetsToSearch = LxBackStack.select(sheets, LxSection.SEARCH)
        assertTrue(LxBackStack.forward(sheets, sheetsToSearch))
        assertFalse(LxBackStack.forward(sheetsToSearch, sheets))

        // 反向压栈：从「搜索」进「排行榜」同样是前进
        val toBoards = LxBackStack.select(root, LxSection.BOARDS)
        assertTrue(LxBackStack.forward(root, toBoards))
        assertFalse(LxBackStack.forward(toBoards, root))
    }

    @Test
    fun unifiedMenuHasEverySectionOnce() {
        val expected = listOf(
            "lx:SEARCH", "lx:SHEETS", "lx:BOARDS", "lx:MINE", "aliyun", "scan", "settings",
        )
        assertEquals(expected, SourceMenus.ids())
        // 音源管理已收进设置，不再占一级入口。
        assertFalse(expected.contains("lx:SOURCES"))
    }

    @Test
    fun selectionFollowsTheActiveSection() {
        val search = SourceMenuItem.Lx(LxSection.SEARCH)
        assertTrue(
            SourceMenus.isSelected(search, LibraryView.SONGS, false, LxSection.SEARCH),
        )
        assertFalse(
            SourceMenus.isSelected(search, LibraryView.SONGS, false, LxSection.BOARDS),
        )
        assertTrue(
            SourceMenus.isSelected(SourceMenuItem.Aliyun, LibraryView.SONGS, true, LxSection.SEARCH),
        )
        assertFalse(
            SourceMenus.isSelected(SourceMenuItem.Aliyun, LibraryView.SONGS, false, LxSection.SEARCH),
        )
    }
}
