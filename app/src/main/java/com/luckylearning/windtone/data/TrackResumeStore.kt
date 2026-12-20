package com.luckylearning.windtone.data

import android.content.Context
import org.json.JSONObject

/**
 * 长音频的**逐曲**断点记忆（v1.3.80）。
 *
 * 与「断点续播」（杀掉进程重开后恢复整个队列 + 当前曲位置）不同：这里记的是
 * 每一首长音频自己的进度 —— 评书 / 相声 / 整轨混音听到一半切去听歌，再切回来
 * 能从原处继续。短歌（< 10 分钟）不记：音乐重播理应从头开始。
 *
 * 只存本机 SharedPreferences，随卸载清除，不上传。
 */
object TrackResumeStore {

    /** 只有不短于 10 分钟的曲目才启用逐曲记忆（评书 / 播客 / 整轨混音 / 长 Live） */
    const val MIN_DURATION_MS = 10 * 60 * 1000L

    /** 太靠前不记（刚点开几秒就切走，下次还是从头听） */
    const val MIN_POSITION_MS = 15_000L

    /** 离结尾不到 15 秒视为已听完，不再续播 */
    const val END_MARGIN_MS = 15_000L

    /** 最多记多少首，超出按「最近记的保留」淘汰 */
    const val MAX_ENTRIES = 60

    private const val PREFS = "track_resume"
    private const val KEY_POSITIONS = "positions"

    /** 切走时该不该记住（纯函数，可单测） */
    internal fun shouldRemember(durationMs: Long, positionMs: Long): Boolean {
        if (durationMs < MIN_DURATION_MS) return false
        if (positionMs < MIN_POSITION_MS) return false
        if (positionMs >= durationMs - END_MARGIN_MS) return false
        return true
    }

    /** 回来时该不该续播（纯函数，可单测） */
    internal fun shouldResume(durationMs: Long, savedMs: Long): Boolean {
        if (durationMs < MIN_DURATION_MS) return false
        if (savedMs < MIN_POSITION_MS) return false
        if (savedMs >= durationMs - END_MARGIN_MS) return false
        return true
    }

    fun positionOf(context: Context, stableKey: String): Long {
        if (stableKey.isBlank()) return 0L
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_POSITIONS, null) ?: return 0L
        return runCatching { JSONObject(raw).optLong(stableKey, 0L) }.getOrDefault(0L)
    }

    @Synchronized
    fun save(context: Context, stableKey: String, positionMs: Long) {
        if (stableKey.isBlank() || positionMs <= 0L) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val map = readAll(prefs)
        // 重新插入保证它排到最后（LinkedHashMap 插入顺序），淘汰最早的
        map.remove(stableKey)
        map[stableKey] = positionMs
        while (map.size > MAX_ENTRIES) map.remove(map.keys.first())
        writeAll(prefs, map)
    }

    @Synchronized
    fun clear(context: Context, stableKey: String) {
        if (stableKey.isBlank()) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val map = readAll(prefs)
        if (map.remove(stableKey) != null) writeAll(prefs, map)
    }

    private fun readAll(prefs: android.content.SharedPreferences): LinkedHashMap<String, Long> {
        val out = LinkedHashMap<String, Long>()
        val raw = prefs.getString(KEY_POSITIONS, null) ?: return out
        runCatching {
            val obj = JSONObject(raw)
            obj.keys().forEach { k -> out[k] = obj.optLong(k, 0L) }
        }
        return out
    }

    private fun writeAll(prefs: android.content.SharedPreferences, map: Map<String, Long>) {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString(KEY_POSITIONS, obj.toString()).apply()
    }
}
