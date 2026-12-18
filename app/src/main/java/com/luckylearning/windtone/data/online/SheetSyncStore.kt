package com.luckylearning.windtone.data.online

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 某张在线歌单上次同步进本地列表的曲目身份（`lx:源:id`）。
 *
 * 更新时只删「上次同步写进去、这次平台已经没有」的歌。
 * 用户后来自己加进这份列表的歌不在这份快照里，不会被删掉。
 * 没有快照的旧列表（这次版本之前收进的）第一次更新只补新歌、不删，
 * 同时记下这次的平台曲目，下一次更新才能安全地做差量。
 */
class SheetSyncStore(context: Context) {

    private val sp = context.applicationContext
        .getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun keysOf(sheetKey: String): Set<String> = synchronized(LOCK) {
        load()[sheetKey].orEmpty().toSet()
    }

    fun put(sheetKey: String, keys: Collection<String>) = synchronized(LOCK) {
        val next = load().toMutableMap()
        next[sheetKey] = keys.toList()
        save(next)
    }

    fun remove(sheetKey: String) = synchronized(LOCK) {
        val next = load().toMutableMap()
        if (next.remove(sheetKey) != null) save(next)
    }

    private fun load(): Map<String, List<String>> {
        val raw = sp.getString(KEY, null) ?: return emptyMap()
        return runCatching {
            val json = JSONObject(raw)
            val out = LinkedHashMap<String, List<String>>()
            json.keys().forEach { key ->
                val arr = json.optJSONArray(key) ?: return@forEach
                val keys = (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
                if (keys.isNotEmpty()) out[key] = keys
            }
            out
        }.getOrDefault(emptyMap())
    }

    private fun save(map: Map<String, List<String>>) {
        if (map.isEmpty()) {
            sp.edit().remove(KEY).apply()
            return
        }
        val json = JSONObject()
        map.forEach { (key, keys) ->
            val arr = JSONArray()
            keys.forEach { arr.put(it) }
            json.put(key, arr)
        }
        sp.edit().putString(KEY, json.toString()).apply()
    }

    private companion object {
        val LOCK = Any()
        const val FILE = "online_sheet_sync"
        const val KEY = "synced_keys"
    }
}
