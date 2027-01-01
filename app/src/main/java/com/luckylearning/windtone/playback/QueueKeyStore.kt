package com.luckylearning.windtone.playback

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 按播放顺序持久化队列的稳定键（mediaId）。
 *
 * Room 的 `queue_songs` 只能记下已经入库的主键。阿里云盘曲目不进 `songs` 表，
 * 混在本地 / 在线队列里时会被落盘丢掉，重启后只剩半截队列。
 * 这里另存一份完整顺序，恢复时按稳定键把云盘曲补回原位。
 *
 * 不改 MusicDb schema：产品口径是不做跨版本迁移，加表会整库重建。
 */
internal class QueueKeyStore(context: Context) {

    private val sp = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun save(keys: List<String>) {
        if (keys.isEmpty()) {
            sp.edit().remove(KEY_QUEUE).apply()
            return
        }
        val arr = JSONArray()
        keys.forEach { arr.put(it) }
        sp.edit().putString(KEY_QUEUE, JSONObject().put("keys", arr).toString()).apply()
    }

    fun load(): List<String> {
        val raw = sp.getString(KEY_QUEUE, null) ?: return emptyList()
        return runCatching {
            val arr = JSONObject(raw).optJSONArray("keys") ?: return emptyList()
            (0 until arr.length()).mapNotNull { i ->
                arr.optString(i).takeIf { it.isNotBlank() }
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        private const val PREFS = "windtone_queue_keys"
        private const val KEY_QUEUE = "ordered_media_ids"
    }
}
