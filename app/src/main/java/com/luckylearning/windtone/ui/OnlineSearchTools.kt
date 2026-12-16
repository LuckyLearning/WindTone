package com.luckylearning.windtone.ui

import com.luckylearning.windtone.data.online.OnlineSonglists
import java.util.Locale

internal enum class SheetResultSort { DEFAULT, HEAT, SONGS }

/**
 * 解析各平台已经格式化好的播放量（如「1.2万」「134.6万」「3亿」「12,345」）。
 * 无法解析时返回 0，排序时自然沉底；「全部」来源下也按同一个口径比较。
 */
internal fun parseHeatValue(raw: String): Long {
    val text = raw.trim().replace(",", "").replace(" ", "")
    if (text.isEmpty()) return 0L
    // 平台有时给「播放：12.3万」这类带前缀的字符串，取第一个数字及其单位
    val match = Regex("(\\d+(?:\\.\\d+)?)(亿|万|w|W|k|K)?").find(text) ?: return 0L
    val number = match.groupValues[1].toDoubleOrNull() ?: return 0L
    val multiplier = when (match.groupValues[2].lowercase(Locale.ROOT)) {
        "亿" -> 100_000_000.0
        "万", "w" -> 10_000.0
        "k" -> 1_000.0
        else -> 1.0
    }
    return (number * multiplier).toLong().coerceAtLeast(0L)
}

/** 跨平台去重身份：同名同作者视为同一张歌单（保留先出现的那条）。 */
internal fun sheetDedupeKey(sheet: OnlineSonglists.Sheet): String =
    sheet.name.trim().lowercase(Locale.ROOT) + "|" + sheet.author.trim().lowercase(Locale.ROOT)

internal fun filterAggregateSheets(
    sheets: List<OnlineSonglists.Sheet>,
    sourceFilter: String,
    sort: SheetResultSort,
    dedupeAcrossSources: Boolean,
): List<OnlineSonglists.Sheet> {
    val bySource = if (sourceFilter.isBlank() || sourceFilter == "all") {
        sheets
    } else {
        sheets.filter { it.source == sourceFilter }
    }
    val deduped = if (!dedupeAcrossSources) bySource else {
        val seen = HashSet<String>()
        bySource.filter { seen.add(sheetDedupeKey(it)) || it.name.isBlank() }
    }
    return when (sort) {
        SheetResultSort.DEFAULT -> deduped
        // sortedByDescending 是稳定排序，同热度保留接口顺序
        SheetResultSort.HEAT -> deduped.sortedByDescending { parseHeatValue(it.playCount) }
        SheetResultSort.SONGS -> deduped.sortedByDescending { it.total }
    }
}
