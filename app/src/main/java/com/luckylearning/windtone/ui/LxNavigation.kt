package com.luckylearning.windtone.ui

import com.luckylearning.windtone.R

/**
 * 洛雪音源的一级分区。手机抽屉与车机左导航共用这一份，页面不再用顶栏 Tab。
 *
 * 顺序就是抽屉里的顺序。页面切换方向按栈的进退判定，与这里的顺序无关。
 */
enum class LxSection(val labelRes: Int) {
    SEARCH(R.string.online_tab_search),
    SHEETS(R.string.online_tab_sheets),
    BOARDS(R.string.online_tab_boards),
    /** 「我的列表」：只放从在线歌单收进来的本地列表（本地自建列表留在本地模式） */
    MINE(R.string.view_playlists),
    SOURCES(R.string.online_manage_sources),
}

/**
 * 分区上的子页。
 *
 * 搜索结果、歌单详情、榜单详情、我的列表详情都是子页：返回先退子页，再退上一个分区。
 * 音源管理本身是分区，没有再套一层子页。
 */
enum class LxDetail {
    NONE,
    RESULTS,
    SHEET,
    BOARD,
    /** 我的列表 → 某个列表的曲目 */
    LIST,
}

data class LxFrame(
    val section: LxSection,
    val detail: LxDetail = LxDetail.NONE,
)

/**
 * 洛雪返回栈。纯函数，手机系统返回、顶栏返回、抽屉点选走同一份。
 *
 * - 打开子页：改当前帧的 [LxFrame.detail]，返回先把 detail 清掉。
 * - 抽屉点另一个分区：压一帧。点栈里已经有的分区：退回到那一帧
 *   （再点当前分区则只退出它的子页），避免「搜索→歌单→搜索→歌单」堆出一条退不完的历史。
 * - 底下那一帧的子页保留。从搜索结果进歌单再返回，回到的是搜索结果，而不是空搜索框。
 * - 只剩搜索根帧时 [back] 返回 null：这一下不再由洛雪消费，Activity 回到桌面。
 *   不能在这里把在线页关掉换成本地曲库 —— 那会跳过用户以为还在的这一层。
 */
object LxBackStack {

    fun root(): List<LxFrame> = listOf(LxFrame(LxSection.SEARCH))

    fun select(stack: List<LxFrame>, section: LxSection): List<LxFrame> {
        val base = if (stack.isEmpty()) root() else stack
        val idx = base.indexOfLast { it.section == section }
        if (idx >= 0) {
            val frame = base[idx]
            val shown = if (idx == base.lastIndex) frame.copy(detail = LxDetail.NONE) else frame
            return base.subList(0, idx) + shown
        }
        return base + LxFrame(section)
    }

    fun openDetail(stack: List<LxFrame>, detail: LxDetail): List<LxFrame> {
        if (detail == LxDetail.NONE) return if (stack.isEmpty()) root() else stack
        val base = if (stack.isEmpty()) root() else stack
        val top = base.last()
        if (top.detail == detail) return base
        return base.dropLast(1) + top.copy(detail = detail)
    }

    /** null = 已经在根上，调用方不要再消费这次返回。 */
    fun back(stack: List<LxFrame>): List<LxFrame>? {
        val base = if (stack.isEmpty()) return null else stack
        val top = base.last()
        if (top.detail != LxDetail.NONE) {
            return base.dropLast(1) + top.copy(detail = LxDetail.NONE)
        }
        if (base.size > 1) return base.dropLast(1)
        return null
    }

    fun canPop(stack: List<LxFrame>): Boolean = back(stack) != null

    /**
     * 页面切换方向，给 [SettingsMotion] 用。
     *
     * 按**栈的进退**判定，不按 [LxSection] 的枚举序号：枚举顺序只是抽屉里的排列，
     * 和实际压栈顺序无关。从「歌单」点抽屉的「搜索」是压一帧（前进），
     * 但 SEARCH 的序号比 SHEETS 小，旧实现会误判成后退，动画左右反。
     *
     * [before] / [after] 是整条栈，位置变化即方向：
     *  - 栈变长 = 压了新帧 → 前进（新页从右进）
     *  - 栈变短 = 退回旧帧 → 后退（新页从左进）
     *  - 栈长不变 = 同一帧进出子页，detail 由 NONE 变非 NONE 是前进，反之后退。
     */
    fun forward(before: List<LxFrame>, after: List<LxFrame>): Boolean {
        if (after.size != before.size) return after.size > before.size
        val from = before.lastOrNull() ?: return true
        val to = after.lastOrNull() ?: return false
        if (from.section == to.section) {
            return to.detail != LxDetail.NONE && from.detail == LxDetail.NONE
        }
        // 同层换分区（当前实现不会发生，留兜底）：按栈里该分区的新位置判
        return after.indexOfLast { it.section == to.section } >=
            before.indexOfLast { it.section == from.section }
    }
}
