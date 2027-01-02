package com.luckylearning.windtone.data.online

import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.online.source.Quality
import org.json.JSONArray
import org.json.JSONObject

/**
 * 在线曲目在磁盘 JSON 里的统一编解码。
 *
 * 两处存档（[OnlineTrackStore] 的曲目快照 / 追加日志、[OnlineDiscoverCache] 的歌单详情快照）
 * 原先各自抄了一份字段表：字段一多，两边迟早会漂移（一边加了封面地址、另一边读不出来）。
 * 收成一个编解码器后，两处格式天然一致，且「缺字段 / 旧存档 / 字段非法」的容错只有一份。
 *
 * 新增字段一律「有值才写」：旧存档里没有它，读的时候按 null 处理即可，
 * 不需要升版本号（升了反而要在 read 里区分两套结构）。
 */
internal object OnlineTrackJson {

    fun encode(t: OnlineTrack): JSONObject = JSONObject().apply {
        put("s", t.sourceId)
        put("i", t.songId)
        put("t", t.title)
        put("a", t.artist)
        put("al", t.album ?: "")
        put("d", t.durationMs)
        put("q", JSONArray().apply { t.qualities.forEach { put(it.id) } })
        put("raw", t.raw)
        put("vip", t.vip)
        t.coverUrl?.let { put("img", it) }
    }

    /**
     * 解码单条曲目；缺少来源 / 曲目 ID 视为坏记录返回 null，不向上抛异常
     * （调用方按「跳过这条」处理，不让一条脏数据毁掉整份存档）。
     */
    fun decode(o: JSONObject): OnlineTrack? {
        val sourceId = o.optString("s")
        val songId = o.optString("i")
        if (sourceId.isBlank() || songId.isBlank()) return null
        val qualities = o.optJSONArray("q")?.let { arr ->
            (0 until arr.length()).mapNotNull { Quality.of(arr.optString(it)) }
        }.orEmpty()
        return OnlineTrack(
            sourceId = sourceId,
            songId = songId,
            title = o.optString("t"),
            artist = o.optString("a"),
            album = o.optString("al").takeIf { it.isNotBlank() },
            durationMs = o.optLong("d"),
            qualities = qualities,
            raw = o.optString("raw"),
            // 旧存档没有这个键 → 空；非 http 的脏数据也当没有，交给上层按源现取
            coverUrl = o.optString("img").takeIf { it.startsWith("http") },
            vip = o.optBoolean("vip"),
        )
    }

    fun encodeList(list: List<OnlineTrack>): JSONArray = JSONArray().apply {
        list.forEach { put(encode(it)) }
    }

    fun decodeList(arr: JSONArray?): List<OnlineTrack> {
        if (arr == null) return emptyList()
        val out = ArrayList<OnlineTrack>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            decode(o)?.let { out += it }
        }
        return out
    }
}
