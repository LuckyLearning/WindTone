package com.luckylearning.windtone.ui.library

import com.luckylearning.windtone.data.ListenCalendarMonth
import com.luckylearning.windtone.state.CalendarUiState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 听歌日历打开契约（v1.3.103）：
 *
 * 真机现象：从左上角工具抽屉点「听歌日历」时一直停在「正在统计...」，
 * 手动切一次月份再回来才显示热力图。原因是抽屉入口只把 showCalendar 置 true，
 * 没有发起 loadCalendar，而冷启动 loadReport 完成还会把 calendar 清成 null。
 */
class CalendarOpenPolicyTest {

    private val month = ListenCalendarMonth(
        year = 2026,
        month = 12,
        cells = emptyList(),
        totalMs = 0L,
        activeDays = 0,
        maxDayMs = 0L,
    )

    private fun sourceFile(relative: String): File =
        listOf(File(relative), File("app/$relative")).firstOrNull { it.isFile }
            ?: error("找不到 $relative（当前目录 ${File(".").absolutePath}）")

    @Test
    fun `无数据或加载中或月份不符时需要加载`() {
        assertTrue(calendarNeedsLoad(null, 2026, 12))
        assertTrue(calendarNeedsLoad(CalendarUiState(2026, 12, loading = true), 2026, 12))
        assertTrue(calendarNeedsLoad(CalendarUiState(2026, 12, loading = true, monthData = month), 2026, 12))
        assertTrue(calendarNeedsLoad(CalendarUiState(2026, 12), 2026, 12))
        assertTrue(calendarNeedsLoad(CalendarUiState(2026, 12, monthData = month), 2026, 11))
        assertTrue(calendarNeedsLoad(CalendarUiState(2025, 12, monthData = month), 2026, 12))
    }

    @Test
    fun `当月已加载完成时不重复加载`() {
        assertFalse(calendarNeedsLoad(CalendarUiState(2026, 12, monthData = month), 2026, 12))
    }

    @Test
    fun `源码契约 _ 所有日历入口都经统一函数发起加载`() {
        val main = sourceFile("src/main/java/com/luckylearning/windtone/ui/MainScreen.kt").readText()
        assertTrue(
            "统一入口必须按月发起 loadCalendar",
            (
                main.contains("if (forceReload || calendarNeedsLoad(library.report?.calendar, y, m))") ||
                    main.contains("if (forceReload || calendarNeedsLoad(libraryState.value.report?.calendar, y, m))")
                ) &&
                main.contains("lib.loadCalendar(y, m)"),
        )
        assertTrue("工具抽屉入口必须走 openCalendar", main.contains("onOpenCalendar = { openCalendar() }"))
        assertTrue(
            "收听报告入口必须走 openCalendar 并强制刷新",
            main.contains("onOpenCalendar = { openCalendar(forceReload = true) }"),
        )
        assertTrue(
            "播放页返回恢复必须走 openCalendar",
            main.contains("PlayerReturnOverlay.CALENDAR -> openCalendar()"),
        )
        assertFalse(
            "不能再有只显示不加载的裸入口",
            Regex("""showCalendar = true\s*\n\s*\}""").containsMatchIn(main),
        )
    }

    @Test
    fun `源码契约 _ 报告加载完成不误清新日历且切换月份取消旧请求`() {
        val controller = sourceFile("src/main/java/com/luckylearning/windtone/ui/library/ReportController.kt").readText()
        assertTrue(
            "loadReport 只在筛选口径变化时清日历，不得误伤正在显示的日历",
            controller.contains("calendar = if (filterChanged) null else prev?.calendar"),
        )
        assertTrue(
            "loadCalendar 应先取消上一次请求再起新协程",
            controller.contains("calendarJob?.cancel()") &&
                controller.contains("calendarJob = scope.launch"),
        )
    }
}
