package com.luckylearning.windtone.ui

import com.luckylearning.windtone.data.online.OnlineSonglists
import org.junit.Assert.assertEquals
import org.junit.Test

class OnlineSearchToolsTest {

    private fun sheet(
        source: String,
        id: String,
        name: String = "同名歌单",
        author: String = "同一作者",
        playCount: String = "",
        total: Int = 0,
    ) = OnlineSonglists.Sheet(
        source = source,
        id = id,
        name = name,
        author = author,
        playCount = playCount,
        total = total,
    )

    @Test
    fun `热度解析支持万 亿 k 与千分位`() {
        assertEquals(12_000L, parseHeatValue("1.2万"))
        assertEquals(1_346_000L, parseHeatValue("134.6万"))
        assertEquals(300_000_000L, parseHeatValue("3亿"))
        assertEquals(12_345L, parseHeatValue("12,345"))
        assertEquals(12_500L, parseHeatValue("12.5k"))
        assertEquals(0L, parseHeatValue(""))
        assertEquals(0L, parseHeatValue("暂无"))
    }

    @Test
    fun `按平台筛选并跨平台去重保留先出现项`() {
        val list = listOf(
            sheet("kw", "1", playCount = "1万"),
            sheet("tx", "2", playCount = "3万"),
            sheet("wy", "3", name = "另一歌单", author = "另一作者", playCount = "2万"),
        )
        assertEquals(listOf("kw"), filterAggregateSheets(list, "kw", SheetResultSort.DEFAULT, true).map { it.source })
        assertEquals(listOf("sheet:kw:1", "sheet:wy:3"), filterAggregateSheets(list, "all", SheetResultSort.DEFAULT, true).map { it.key })
        assertEquals(3, filterAggregateSheets(list, "all", SheetResultSort.DEFAULT, false).size)
    }

    @Test
    fun `按热度与歌曲数排序且同值保持原顺序`() {
        val list = listOf(
            sheet("kw", "1", name = "a", playCount = "1万", total = 10),
            sheet("tx", "2", name = "b", playCount = "3万", total = 30),
            sheet("wy", "3", name = "c", playCount = "3万", total = 20),
            sheet("mg", "4", name = "d", playCount = "未知", total = 30),
        )
        assertEquals(
            listOf("sheet:tx:2", "sheet:wy:3", "sheet:kw:1", "sheet:mg:4"),
            filterAggregateSheets(list, "all", SheetResultSort.HEAT, true).map { it.key },
        )
        assertEquals(
            listOf("sheet:tx:2", "sheet:mg:4", "sheet:wy:3", "sheet:kw:1"),
            filterAggregateSheets(list, "all", SheetResultSort.SONGS, true).map { it.key },
        )
    }
}
