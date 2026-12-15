package com.luckylearning.windtone.data.online

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 歌单浏览偏好的本地持久化：上次的平台 / 各平台的分类与排序，以及歌单搜索历史。
 *
 * 和 [RecentSheets] 分开存：那是有序的「浏览过的歌单」卡片列表，这里是筛选状态与关键词，
 * 目的是冷启动或进程重建后回到用户上次浏览的那一档，不再每次都从默认平台重新点。
 */
object SheetBrowseStore {

    private const val FILE = "online_sheet_browse"
    private const val KEY_SOURCE = "source"
    private const val KEY_TAGS = "tags"
    private const val KEY_SORTS = "sorts"
    private const val KEY_HISTORY = "history"

    const val HISTORY_LIMIT = 12

    data class Selection(
        val source: String = "",
        val tagBySource: Map<String, String> = emptyMap(),
        val sortBySource: Map<String, String> = emptyMap(),
    )

    fun load(context: Context): Selection {
        val sp = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return Selection(
            source = sp.getString(KEY_SOURCE, "").orEmpty(),
            tagBySource = readMap(sp.getString(KEY_TAGS, null)),
            sortBySource = readMap(sp.getString(KEY_SORTS, null)),
        )
    }

    /** 记下当前 平台/分类/排序。空平台不写。 */
    fun saveSelection(context: Context, source: String, tagId: String, sort: String) {
        if (source.isBlank()) return
        val sp = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val tags = readMap(sp.getString(KEY_TAGS, null)).toMutableMap().also { it[source] = tagId }
        val sorts = readMap(sp.getString(KEY_SORTS, null)).toMutableMap().also { it[source] = sort }
        sp.edit()
            .putString(KEY_SOURCE, source)
            .putString(KEY_TAGS, JSONObject(tags).toString())
            .putString(KEY_SORTS, JSONObject(sorts).toString())
            .apply()
    }

    fun history(context: Context): List<String> {
        val sp = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return readList(sp.getString(KEY_HISTORY, null))
    }

    /** 记一条搜索词，去重并置顶，返回最新列表。 */
    fun rememberQuery(context: Context, query: String): List<String> {
        val q = query.trim()
        if (q.isEmpty()) return history(context)
        val next = (listOf(q) + history(context).filterNot { it.equals(q, ignoreCase = true) })
            .take(HISTORY_LIMIT)
        writeHistory(context, next)
        return next
    }

    fun removeQuery(context: Context, query: String): List<String> {
        val next = history(context).filterNot { it == query }
        writeHistory(context, next)
        return next
    }

    fun clearHistory(context: Context): List<String> {
        writeHistory(context, emptyList())
        return emptyList()
    }

    private fun readMap(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val o = JSONObject(raw)
            val out = LinkedHashMap<String, String>()
            val keys = o.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (k.isNotBlank()) out[k] = o.optString(k, "")
            }
            out
        }.getOrDefault(emptyMap())
    }

    private fun readList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i -> arr.optString(i).takeIf { it.isNotBlank() } }
        }.getOrDefault(emptyList())
    }

    private fun writeHistory(context: Context, list: List<String>) {
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_HISTORY, arr.toString())
            .apply()
    }
}
