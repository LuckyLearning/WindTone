package com.luckylearning.windtone.ui

import com.luckylearning.windtone.state.LibraryView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LxNavigationTest {

    @Test
    fun rootIsHomeOnPhoneAndCar() {
        assertEquals(listOf(LxSection.HOME), LxBackStack.root().map { it.section })
        assertNull(LxBackStack.back(LxBackStack.root()))
    }

    @Test
    fun backPopsDetailThenPreviousSectionThenReturnsToHomeRoot() {
        var stack = LxBackStack.root()
        stack = LxBackStack.select(stack, LxSection.SEARCH)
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
        assertEquals(LxSection.SEARCH, stack.last().section)

        // 从搜索根帧返回落到首页（F01/F18：手机与车机统一 root）
        stack = LxBackStack.back(stack)!!
        assertEquals(LxSection.HOME, stack.last().section)
        assertNull(LxBackStack.back(stack))
        assertFalse(LxBackStack.canPop(stack))
    }

    @Test
    fun reselectingCurrentSectionExitsDetailWithoutGrowingTheStack() {
        var stack = LxBackStack.select(LxBackStack.root(), LxSection.BOARDS)
        stack = LxBackStack.openDetail(stack, LxDetail.BOARD)
        stack = LxBackStack.select(stack, LxSection.BOARDS)
        assertEquals(listOf(LxSection.HOME, LxSection.BOARDS), stack.map { it.section })
        assertEquals(LxDetail.NONE, stack.last().detail)
    }

    @Test
    fun selectingAnExistingSectionPopsBackToIt() {
        var stack = LxBackStack.select(LxBackStack.root(), LxSection.SEARCH)
        stack = LxBackStack.openDetail(stack, LxDetail.RESULTS)
        stack = LxBackStack.select(stack, LxSection.SHEETS)
        stack = LxBackStack.select(stack, LxSection.BOARDS)
        stack = LxBackStack.select(stack, LxSection.SEARCH)
        assertEquals(2, stack.size)
        assertEquals(LxSection.HOME, stack.first().section)
        assertEquals(LxDetail.RESULTS, stack.last().detail)
    }

    @Test
    fun selectingHomeNeverGrowsTheStack() {
        var stack = LxBackStack.root()
        stack = LxBackStack.select(stack, LxSection.SHEETS)
        stack = LxBackStack.select(stack, LxSection.MINE)
        stack = LxBackStack.select(stack, LxSection.HOME)
        assertEquals(listOf(LxSection.HOME), stack.map { it.section })
        assertFalse(LxBackStack.canPop(stack))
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
            "home", "lx:SEARCH", "lx:SHEETS", "lx:BOARDS", "lx:MINE",
            "scan", "settings",
        )
        assertEquals(expected, SourceMenus.ids())
        // 音源管理、阿里云盘已收进设置，不再占一级入口。
        assertFalse(expected.contains("lx:SOURCES"))
        assertFalse(expected.contains("aliyun"))
    }

    @Test
    fun selectionFollowsTheActiveSection() {
        assertTrue(
            SourceMenus.isSelected(SourceMenuItem.Home, LibraryView.SONGS, false, LxSection.HOME),
        )
        assertFalse(
            SourceMenus.isSelected(SourceMenuItem.Home, LibraryView.SONGS, false, LxSection.SHEETS),
        )
        val search = SourceMenuItem.Lx(LxSection.SEARCH)
        assertTrue(
            SourceMenus.isSelected(search, LibraryView.SONGS, false, LxSection.SEARCH),
        )
        assertFalse(
            SourceMenus.isSelected(search, LibraryView.SONGS, false, LxSection.BOARDS),
        )
        // 云盘打开时在线分区不高亮，抽屉里也不再有任何选中项
        assertFalse(
            SourceMenus.isSelected(search, LibraryView.SONGS, true, LxSection.SEARCH),
        )
    }

    // ---------------------------------------------------------------- open()：从哪里进回哪里

    @Test
    fun openSameSectionOnlyChangesDetail() {
        // 已经在「我的」里点收藏：栈长不变，返回先退出详情，仍停在「我的列表」
        val mine = listOf(LxFrame(LxSection.SEARCH), LxFrame(LxSection.MINE))
        val opened = LxBackStack.open(mine, LxSection.MINE, LxDetail.VIRTUAL)
        assertEquals(listOf(LxSection.SEARCH, LxSection.MINE), opened.map { it.section })
        assertEquals(LxDetail.VIRTUAL, opened.last().detail)

        val back = LxBackStack.back(opened)!!
        assertEquals(LxSection.MINE, back.last().section)
        assertEquals(LxDetail.NONE, back.last().detail)
    }

    @Test
    fun openFromAnotherSectionPushesExactlyOneFrame() {
        // 回归：从「歌单」页顶部的「我的收藏」快捷入口进去，只压一层。
        // 旧实现是先 select(MINE) 再置详情位，等于一次点击压了两层 ——
        // 返回时先落在「我的列表」页（标题同为「歌单」），用户以为没回到原处。
        val sheets = listOf(LxFrame(LxSection.SEARCH), LxFrame(LxSection.SHEETS))
        val opened = LxBackStack.open(sheets, LxSection.MINE, LxDetail.VIRTUAL)
        assertEquals(3, opened.size)
        assertEquals(LxDetail.VIRTUAL, opened.last().detail)

        val back = LxBackStack.back(opened)!!
        assertEquals(LxSection.SHEETS, back.last().section)
        assertEquals(LxDetail.NONE, back.last().detail)
    }

    @Test
    fun openSectionRootStillDedupesLikeDrawerSelection() {
        // 抽屉级跳转（不带子页）仍走 select 的去重/截断语义
        var stack = listOf(LxFrame(LxSection.SHEETS))
        stack = LxBackStack.open(stack, LxSection.BOARDS)
        stack = LxBackStack.open(stack, LxSection.SHEETS)
        assertEquals(listOf(LxSection.SHEETS), stack.map { it.section })
    }

    @Test
    fun localMusicIsAFrameThatPopsBackToMine() {
        val mine = listOf(LxFrame(LxSection.MINE))
        val local = LxBackStack.open(mine, LxSection.LOCAL)
        assertEquals(LxSection.LOCAL, local.last().section)
        assertTrue(LxBackStack.forward(mine, local))
        assertEquals(LxSection.MINE, LxBackStack.back(local)!!.last().section)
    }

    @Test
    fun virtualListFromHomeOrLibraryReturnsToOriginPage() {
        // 发现页点「我的收藏 / 最近添加」：在当前（发现）栈压详情帧，返回回发现页
        val home = LxBackStack.root()
        val fromHome = LxBackStack.open(home, LxSection.MINE, LxDetail.VIRTUAL)
        assertEquals(2, fromHome.size)
        assertEquals(LxDetail.VIRTUAL, fromHome.last().detail)
        assertTrue(fromHome.last().detailIsPage)
        assertEquals(LxSection.HOME, LxBackStack.back(fromHome)!!.last().section)

        // 曲库页点「最近添加」：返回回曲库
        val library = listOf(LxFrame(LxSection.LOCAL))
        val fromLibrary = LxBackStack.open(library, LxSection.MINE, LxDetail.VIRTUAL)
        assertEquals(LxSection.MINE, fromLibrary.last().section)
        assertEquals(LxSection.LOCAL, LxBackStack.back(fromLibrary)!!.last().section)

        // 在「我的」页内点：同分区只改 detail，返回退 detail 回到新「我的」页
        val mine = listOf(LxFrame(LxSection.MINE))
        val inMine = LxBackStack.open(mine, LxSection.MINE, LxDetail.VIRTUAL)
        assertEquals(1, inMine.size)
        assertFalse(inMine.last().detailIsPage)
        assertEquals(LxDetail.NONE, LxBackStack.back(inMine)!!.last().detail)
    }

    @Test
    fun libraryLocalSearchOnlineReturnsToLibrary() {
        // 曲库「去在线搜索」：结果页压在曲库栈上，返回回曲库而不是停在空搜索框
        val library = listOf(LxFrame(LxSection.LOCAL))
        val opened = LxBackStack.open(library, LxSection.SEARCH, LxDetail.RESULTS)
        assertEquals(listOf(LxSection.LOCAL, LxSection.SEARCH), opened.map { it.section })
        assertEquals(LxDetail.RESULTS, opened.last().detail)
        val back = LxBackStack.back(opened)!!
        assertEquals(LxSection.LOCAL, back.last().section)
        assertEquals(LxDetail.NONE, back.last().detail)
    }

    @Test
    fun localSectionStaysOutOfTheDrawer() {
        // 本地音乐是「我的」里的子页：进栈但不进一级导航
        assertFalse(SourceMenus.ids().contains("lx:LOCAL"))
        assertFalse(SourceMenus.ids().contains("lx:SOURCES"))
        assertEquals(
            listOf(LxSection.SEARCH, LxSection.SHEETS, LxSection.BOARDS, LxSection.MINE),
            SourceMenus.sections(),
        )
    }
}
