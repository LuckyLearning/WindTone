package com.luckylearning.windtone.data.online

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 最近打开过的在线歌单。只记身份和卡片上要画的字段，不记曲目。
 * 和「最近播放」不是一回事：这里是浏览过的歌单，不是听过的歌。
 */
object RecentSheets {

    const val LIMIT = 20

    private const val FILE = "online_recent_sheets"
    private const val KEY = "sheets"

    fun remember(context: Context, sheet: OnlineSonglists.Sheet) {
        if (sheet.id.isBlank() || sheet.source.isBlank()) return
        val next = list(context).filterNot { it.key == sheet.key }.toMutableList()
        next.add(0, sheet)
        save(context, next.take(LIMIT))
    }

    fun list(context: Context): List<OnlineSonglists.Sheet> {
        val raw = context.applicationContext
            .getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { index ->
                val o = arr.optJSONObject(index) ?: return@mapNotNull null
                val source = o.optString("source")
                val id = o.optString("id")
                if (source.isBlank() || id.isBlank()) return@mapNotNull null
                OnlineSonglists.Sheet(
                    source = source,
                    id = id,
                    name = o.optString("name"),
                    cover = o.optString("cover"),
                    author = o.optString("author"),
                    playCount = o.optString("playCount"),
                    total = o.optInt("total"),
                    desc = o.optString("desc"),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun save(context: Context, sheets: List<OnlineSonglists.Sheet>) {
        val arr = JSONArray()
        sheets.forEach { sheet ->
            arr.put(JSONObject().apply {
                put("source", sheet.source)
                put("id", sheet.id)
                put("name", sheet.name)
                put("cover", sheet.cover)
                put("author", sheet.author)
                put("playCount", sheet.playCount)
                put("total", sheet.total)
                put("desc", sheet.desc)
            })
        }
        context.applicationContext
            .getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, arr.toString())
            .apply()
    }
}
