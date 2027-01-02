package com.luckylearning.windtone.data.online

import android.content.Context
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.online.source.Quality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 在线曲目的**源内原始信息**存档（`filesDir/online_tracks.json`）。
 *
 * 为什么必须有它：洛雪脚本取直链（`musicUrl`）需要 search 返回的**整条 musicInfo**
 * （songmid / hash / albumId / 各类签名参数），只给一个 id 是取不到的。
 * 若不存 raw，从曲库点一首上次搜到的歌就只能重新搜一遍 —— 那等于「在线歌不能出搜索结果页」，
 * 与「在线与本地同级」直接矛盾。
 *
 * 为什么不用 Room：它是一条以稳定键为键、可能整体失效（音源被删）的**派生缓存**，
 * 是一整块「原样回传」的 JSON 而不是可在 SQL 里筛选的列，为它加表只会得到一个
 * 单列 JSON 表。曲库身份、收藏、歌单仍然在 Room 里 —— 那些才是用户数据。
 *
 * 容量：上限 [MAX_ENTRIES]，超出按插入顺序淘汰最旧的。一首歌的 raw 一般 0.5–2 KB，
 * 3000 条约 1.5–6 MB，属于可接受范围；真到几万首在线收藏时，这个上限本身就是保护。
 */
class OnlineTrackStore(context: Context) {

    private val file = File(context.applicationContext.filesDir, FILE_NAME)

    /**
     * 进程内按文件路径共享一份状态。
     *
     * 旧实现每个 `OnlineTrackStore(context)` 各自持有一份 `map` 与 `Mutex`；调用方遍布
     * 播放页、订阅刷新、整单下载，每次都是新实例。两个实例先后落盘时，**后写者会拿它
     * 加载时的旧快照覆盖前者新增的条目**（丢曲目 raw，之后取不到直链），而且还会并发
     * 抢同一个 `.tmp`。共享状态 + 同一把锁把「读→改→写」串成一条线；mtime + 长度的
     * 指纹用于外部改动（单测写坏文件等）后重新装载。
     */
    private val state: SharedState get() = sharedState(file.absolutePath)

    suspend fun put(track: OnlineTrack) {
        val st = state
        mutate(st) { st.map[track.stableKey] = track }
    }

    suspend fun putAll(tracks: List<OnlineTrack>) {
        val st = state
        mutate(st) { tracks.forEach { st.map[it.stableKey] = it } }
    }

    suspend fun get(stableKey: String): OnlineTrack? {
        val st = state
        return withContext(Dispatchers.IO) {
            synchronized(st.lock) {
                ensureLoadedLocked(st)
                st.map[stableKey]
            }
        }
    }

    suspend fun remove(stableKey: String) {
        val st = state
        mutate(st) { st.map.remove(stableKey) }
    }

    /**
     * 只保留 [keep] 里的条目。音源被删除或曲目被移出曲库后调用，
     * 防止失效条目无限堆积（用户看不见它们，但会一直占文件）。
     */
    suspend fun prune(keep: Set<String>) {
        val st = state
        mutate(st) {
            val it = st.map.keys.iterator()
            while (it.hasNext()) if (it.next() !in keep) it.remove()
        }
    }

    suspend fun size(): Int {
        val st = state
        return withContext(Dispatchers.IO) {
            synchronized(st.lock) {
                ensureLoadedLocked(st)
                st.map.size
            }
        }
    }

    suspend fun clear() {
        val st = state
        mutate(st) { st.map.clear() }
    }

    // ---------------------------------------------------------------- 内部

    private suspend fun mutate(st: SharedState, block: () -> Unit) {
        withContext(Dispatchers.IO) {
            synchronized(st.lock) {
                ensureLoadedLocked(st)
                block()
                while (st.map.size > MAX_ENTRIES) st.map.remove(st.map.keys.first())
                persistLocked(st)
            }
        }
    }

    /** 外部改动指纹：mtime + 文件长度（外部覆盖/损坏文件后需要重新装载） */
    private fun fileStamp(): Long =
        if (file.exists()) file.lastModified() * 1_000_003L + file.length() else 0L

    private fun ensureLoadedLocked(st: SharedState) {
        val stamp = fileStamp()
        if (st.loaded && st.stamp == stamp) return
        st.loaded = true
        st.stamp = stamp
        st.map.clear()
        val text = runCatching { file.readText() }.getOrNull() ?: return
        val array = runCatching { JSONObject(text).optJSONArray(KEY_TRACKS) }.getOrNull() ?: return
        for (i in 0 until array.length()) {
            val row = runCatching { array.getJSONObject(i) }.getOrNull() ?: continue
            val track = runCatching { read(row) }.getOrNull() ?: continue
            st.map[track.stableKey] = track
        }
    }

    /** 先写临时文件再改名：写到一半被杀进程不会留下半个 JSON（下次启动直接读不出来） */
    private fun persistLocked(st: SharedState) {
        runCatching {
            val array = JSONArray()
            st.map.values.forEach { array.put(write(it)) }
            val root = JSONObject().put(KEY_VERSION, 1).put(KEY_TRACKS, array)
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString())
                tmp.delete()
            }
        }
        st.stamp = fileStamp()
    }

    private fun write(t: OnlineTrack): JSONObject = JSONObject().apply {
        put("s", t.sourceId)
        put("i", t.songId)
        put("t", t.title)
        put("a", t.artist)
        put("al", t.album ?: "")
        put("d", t.durationMs)
        put("q", JSONArray().apply { t.qualities.forEach { put(it.id) } })
        put("vip", t.vip)
        put("raw", t.raw)
        // 新增字段一律「有值才写」：旧存档里没有它，读的时候按 null 处理即可，
        // 不需要升 KEY_VERSION（升了反而要在 read 里区分两套结构）
        t.coverUrl?.let { put("img", it) }
    }

    private fun read(o: JSONObject): OnlineTrack {
        val qualities = o.optJSONArray("q")?.let { arr ->
            (0 until arr.length()).mapNotNull { Quality.of(arr.optString(it)) }
        }.orEmpty()
        return OnlineTrack(
            sourceId = o.getString("s"),
            songId = o.getString("i"),
            title = o.optString("t"),
            artist = o.optString("a"),
            album = o.optString("al").takeIf { it.isNotBlank() },
            durationMs = o.optLong("d"),
            qualities = qualities,
            raw = o.optString("raw"),
            // 旧存档（本次改动前入库）没有这个键 → 空 → 由 OnlineCover 按源现取
            coverUrl = o.optString("img").takeIf { it.startsWith("http") },
            vip = o.optBoolean("vip"),
        )
    }

    private class SharedState {
        val lock = Any()
        var loaded = false
        var stamp = -1L
        /** LinkedHashMap 保持插入顺序用于淘汰 */
        val map = LinkedHashMap<String, OnlineTrack>()
    }

    private companion object {
        const val FILE_NAME = "online_tracks.json"
        const val KEY_VERSION = "v"
        const val KEY_TRACKS = "tracks"
        const val MAX_ENTRIES = 3000

        private val shared = java.util.concurrent.ConcurrentHashMap<String, SharedState>()

        private fun sharedState(path: String): SharedState =
            shared.computeIfAbsent(path) { SharedState() }
    }
}
