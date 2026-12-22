package com.luckylearning.windtone.ui

import com.luckylearning.windtone.R

/**
 * 洛雪音源的一级分区。手机抽屉与车机左导航共用这一份，页面不再用顶栏 Tab。
 *
 * 顺序就是抽屉里的顺序。页面切换方向按栈的进退判定，与这里的顺序无关。
 */
enum class LxSection(val labelRes: Int) {
    /**
     * 首页 V2：个人听歌控制台（继续听 / 本地入口 / 历史 / 歌单 / 在线发现）。
     *
     * 手机与车机冷启动都落在这同一帧；在线歌单页 [SHEETS] 作为完整分区保留。
     */
    HOME(R.string.home_entry),
    SEARCH(R.string.online_tab_search),
    SHEETS(R.string.online_tab_sheets),
    BOARDS(R.string.online_tab_boards),
    /** 「我的列表」：收藏 / 最近播放 / 下载 / 智能列表 / 自建列表，全部列表的家 */
    MINE(R.string.view_playlists),

    /**
     * 本地音乐（「我的 → 本地音乐」）。
     *
     * 它是**内容页**但不进抽屉（2026-12-08 融合时定的口径：本地曲库降为「我的」里的
     * 一张子页）。放进同一个栈里是为了返回层级一致：从「我的」进本地音乐、
     * 从本地音乐进专辑详情，返回逐级退回，不会跳穿到别的分区。
     */
    LOCAL(R.string.lib_title_local_music),
    SOURCES(R.string.online_manage_sources),

    /**
     * 按歌手浏览。从歌单页顶部进去，不进抽屉。
     * 和本地音乐一样只是栈里的一帧，返回回到歌单页。
     */
    ARTISTS(R.string.online_tab_artists),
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
    /**
     * 「我的」里的智能列表详情（我的收藏 / 最近播放 / 下载 / 最近添加 / 最常播放）。
     *
     * 这几种列表共用这一个 detail，具体是哪一种由在线页里的 `openVirtual` 记住 ——
     * 它们是同一类「按规则现算的歌曲集合」，各占一个枚举值只会让返回栈的
     * 判定多出几份分支，没有任何收益。
     */
    VIRTUAL,
    /** 歌手列表 → 一位歌手的歌曲 / 专辑 */
    ARTIST,
}

data class LxFrame(
    val section: LxSection,
    val detail: LxDetail = LxDetail.NONE,
    /**
     * 这一帧**本身就是从别处下钻进来的详情页**（不是「分区根 → 点开详情」的两层）。
     *
     * 例：在「歌单」页顶部点「我的收藏」，压进来的是 `MINE + VIRTUAL`，中间没有
     * 「我的列表」这一层界面。这时返回要一次退掉整帧回到歌单页，而不是先把 detail
     * 清成 NONE —— 那样用户会先看到「我的列表」（标题同样是「歌单」），
     * 以为「返回没回到刚才那一页」。
     *
     * 分区根上点开详情（`MINE` → `MINE + VIRTUAL`）则是正常两层：先退详情。
     */
    val detailIsPage: Boolean = false,
)

/**
 * 洛雪返回栈。纯函数，手机系统返回、顶栏返回、抽屉点选走同一份。
 *
 * - 打开子页：改当前帧的 [LxFrame.detail]，返回先把 detail 清掉。
 * - 抽屉点另一个分区：压一帧。点栈里已经有的分区：退回到那一帧
 *   （再点当前分区则只退出它的子页），避免「搜索→歌单→搜索→歌单」堆出一条退不完的历史。
 * - 底下那一帧的子页保留。从搜索结果进歌单再返回，回到的是搜索结果，而不是空搜索框。
 * - 只剩首页根帧或在线根帧时 [back] 返回 null：这一下不再由洛雪消费，Activity 回到桌面。
 *   不能在这里把在线页关掉换成本地曲库 —— 那会跳过用户以为还在的这一层。
 */
object LxBackStack {

    /** 手机与车机冷启动统一落在首页；在线歌单页 [LxSection.SHEETS] 完整保留为抽屉入口。 */
    fun root(): List<LxFrame> = listOf(LxFrame(LxSection.HOME))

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

    /**
     * 「打开某个分区里的某一页」——**下钻与跳转的唯一出口**。
     *
     * 三种情况要分开处理，混在一起才会出现「返回没回到点进去之前那一页」：
     *  - 已经在同一个分区：只改当前帧的 [LxFrame.detail]，栈长不变 → 返回先退子页；
     *  - 跨分区但**指向分区根**（抽屉点选、车机左导航）：走 [select]，同一个分区不重复压帧，
     *    再点当前分区会截断历史，这是「跳转」而不是「下钻」；
     *  - 跨分区且**带子页**（歌单页顶部的「我的收藏」快捷入口、「我的」里的某份列表）：
     *    压一帧 `MINE + VIRTUAL`，只压一层。以前是先 `select(MINE)` 再翻子页，
     *    等于一次点击压了两层 —— 返回时先落在「我的列表」页（标题也是「歌单」），
     *    用户看到的就是「返回没回到刚才那一页」。
     */
    fun open(
        stack: List<LxFrame>,
        section: LxSection,
        detail: LxDetail = LxDetail.NONE,
    ): List<LxFrame> {
        val base = if (stack.isEmpty()) root() else stack
        val top = base.last()
        return when {
            top.section == section -> openDetail(base, detail)
            detail == LxDetail.NONE -> select(base, section)
            // 跨分区下钻：这一帧即目标页，返回一次退整帧
            else -> base + LxFrame(section, detail, detailIsPage = true)
        }
    }

    /** null = 已经在根上，调用方不要再消费这次返回。 */
    fun back(stack: List<LxFrame>): List<LxFrame>? {
        val base = if (stack.isEmpty()) return null else stack
        val top = base.last()
        if (top.detail != LxDetail.NONE && !top.detailIsPage) {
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
