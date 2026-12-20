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
        val before = list(context)
        // 同一个歌单可能从「只有 id」的入口打开（外部分享、信息页的所在列表跳转）：
        // 那份 Sheet 的封面 / 作者 / 播放量都是空的，直接覆盖会把之前记住的卡片信息抹没，
        // 表现为「最近浏览」里突然变成首字占位。空字段一律沿用旧记录。
        val old = before.firstOrNull { it.key == sheet.key }
        val merged = if (old == null) sheet else sheet.copy(
            name = sheet.name.ifBlank { old.name },
            cover = sheet.cover.ifBlank { old.cover },
            author = sheet.author.ifBlank { old.author },
            playCount = sheet.playCount.ifBlank { old.playCount },
            total = if (sheet.total > 0) sheet.total else old.total,
            desc = sheet.desc.ifBlank { old.desc },
        )
        val next = before.filterNot { it.key == sheet.key }.toMutableList()
        next.add(0, merged)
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
