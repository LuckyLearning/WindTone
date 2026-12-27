package com.luckylearning.windtone.ui.library

import com.luckylearning.windtone.state.CalendarUiState

/**
 * 打开听歌日历时是否需要重新加载当前月份。
 *
 * 日历数据由 `ReportController.loadCalendar` 按需加载，UI 本身不会自动取数；
 * 因此任一进入日历的入口都必须确保发起过加载，否则 `monthData == null`
 * 会一直停在「正在统计...」，直到用户手动切一次月份触发 `onLoadMonth`。
 */
internal fun calendarNeedsLoad(current: CalendarUiState?, year: Int, month: Int): Boolean =
    current == null ||
        current.loading ||
        current.monthData == null ||
        current.year != year ||
        current.month != month
