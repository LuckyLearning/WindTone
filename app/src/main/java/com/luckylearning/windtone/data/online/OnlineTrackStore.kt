package com.luckylearning.windtone.data.online

import android.content.Context
import android.util.Log
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.online.source.Quality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.zip.CRC32

/**
 * 在线曲目的**源内原始信息**存档（`filesDir/online_tracks.json` + `online_tracks.journal`）。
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
 * ## 落盘结构：快照 + 追加日志（为什么不再每次全量重写）
 *
 * 旧实现每次 `put` 都把整份 JSON（上限 3000 条，1.5–6 MB）重新序列化 + 写盘，单次数十毫秒，
 * 批量入库 30 首是 O(n²) 的写放大。现在拆成两个文件：
 *
 * - `online_tracks.json`：**快照**，仍是原来的 `{v, seq, tracks:[...]}`，只在日志够大时重写。
 * - `online_tracks.journal`：**追加日志**，一行一条记录，`<crc32> <json>\n`：
 *   - `{"o":"p","q":seq,"k":key,"t":{...}}` 写入 / 覆盖一条
 *   - `{"o":"d","q":seq,"k":key}` 删除一条
 *
 * 一次 `put` 从「整表序列化 + 整文件写」降为「追加一行（约 1 KB）」。日志累计到
 * [JOURNAL_COMPACT_BYTES] 或 [JOURNAL_MAX_RECORDS] 时压缩：把当前 map 写成新快照（带 `seq`），
 * 再删日志。写快照仍是「临时文件 + 改名」。
 *
 * ### 崩溃安全（逐条对应 [OnlineTrackStoreTest] 的中断恢复用例）
 *
 * 1. **日志尾部残行**：写到一半被杀会留下没有换行的半行，或换行前内容被截断。
 *    装载时按行扫描：CRC32 不符 / 解析失败的行跳过；**最后一行若是残行，把文件截到最后一条
 *    完整记录之后** —— 不截的话下一次追加会接在残行后面，连新记录一起变成坏行。
 * 2. **压缩中崩溃**：快照已改名、日志还没删（或删到一半）。快照里带 `seq`，日志每条记录带 `q`，
 *    重放时只应用 `q > 快照 seq` 的记录，因此旧日志被幂等忽略，不会把新快照覆盖回旧状态。
 *    反过来「日志已写入、快照还没换」也安全：重放会补齐。
 * 3. **快照损坏**：按空快照处理，日志里仍完整的记录照常重放 —— 坏快照不会连累新写入的数据。
 *
 * 容量：上限 [MAX_ENTRIES]，超出按插入顺序淘汰最旧的（淘汰同样记一条删除日志）。
 * 一首歌的 raw 一般 0.5–2 KB，3000 条约 1.5–6 MB，属于可接受范围；真到几万首在线收藏时，
 * 这个上限本身就是保护。
 */
class OnlineTrackStore(
    context: Context,
    /** 容量上限。构造参数暴露给单测（用小上限验证淘汰逻辑），生产一律用默认值。 */
    private val maxEntries: Int = MAX_ENTRIES,
    /** 日志压缩阈值（字节）。单测用小阈值验证压缩。 */
    private val compactBytes: Long = JOURNAL_COMPACT_BYTES,
    /** 日志压缩阈值（条数）。 */
    private val compactRecords: Int = JOURNAL_MAX_RECORDS,
) {

    private val file = File(context.applicationContext.filesDir, FILE_NAME)
    private val journal = File(file.parentFile, JOURNAL_NAME)

    /**
     * 进程内按文件路径共享一份状态。
     *
     * 旧实现每个 `OnlineTrackStore(context)` 各自持有一份 `map` 与 `Mutex`；调用方遍布
     * 播放页、订阅刷新、整单下载，每次都是新实例。两个实例先后落盘时，**后写者会拿它
     * 加载时的旧快照覆盖前者新增的条目**（丢曲目 raw，之后取不到直链），而且还会并发
     * 抢同一个 `.tmp`。共享状态 + 同一把锁把「读→改→写」串成一条线；mtime + 长度的
     * 指纹（快照与日志合并计算）用于外部改动（单测写坏文件等）后重新装载。
     */
    private val state: SharedState get() = sharedState(file.absolutePath)

    suspend fun put(track: OnlineTrack) {
        val st = state
        mutate(st) { ops ->
            val old = st.map[track.stableKey]
            st.map[track.stableKey] = track
            // 内容完全相同的重复写入不值得落一行日志（搜索页反复点同一首很常见）
            if (old != track) ops += Op.Put(track)
        }
    }

    suspend fun putAll(tracks: List<OnlineTrack>) {
        if (tracks.isEmpty()) return
        val st = state
        mutate(st) { ops ->
            for (t in tracks) {
                val old = st.map[t.stableKey]
                st.map[t.stableKey] = t
                if (old != t) ops += Op.Put(t)
            }
        }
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
        mutate(st) { ops ->
            if (st.map.remove(stableKey) != null) ops += Op.Del(stableKey)
        }
    }

    /**
     * 只保留 [keep] 里的条目。音源被删除或曲目被移出曲库后调用，
     * 防止失效条目无限堆积（用户看不见它们，但会一直占文件）。
     */
    suspend fun prune(keep: Set<String>) {
        val st = state
        mutate(st) { ops ->
            val it = st.map.keys.iterator()
            while (it.hasNext()) {
                val key = it.next()
                if (key !in keep) {
                    it.remove()
                    ops += Op.Del(key)
                }
            }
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

    /** 测试专用：清掉进程内共享状态，模拟进程重启后从磁盘重新装载。 */
    internal fun clearSharedStateForTest() {
        shared.clear()
    }

    /** 清空存档：直接重写空快照并删日志（清空时更划算，也不必为每条记一行删除日志） */
    suspend fun clear() {
        val st = state
        withContext(Dispatchers.IO) {
            synchronized(st.lock) {
                ensureLoadedLocked(st)
                st.map.clear()
                compactLocked(st)
            }
        }
    }

    // ---------------------------------------------------------------- 内部

    private sealed interface Op {
        data class Put(val track: OnlineTrack) : Op
        data class Del(val key: String) : Op
    }

    private suspend fun mutate(st: SharedState, block: (MutableList<Op>) -> Unit) {
        withContext(Dispatchers.IO) {
            synchronized(st.lock) {
                ensureLoadedLocked(st)
                val ops = ArrayList<Op>()
                block(ops)
                while (st.map.size > maxEntries) {
                    val oldest = st.map.keys.first()
                    st.map.remove(oldest)
                    ops += Op.Del(oldest)
                }
                if (ops.isNotEmpty()) {
                    val appended = appendLocked(st, ops)
                    // 日志写失败（磁盘满 / 无权限）时退回整表快照，至少保证内存里的改动落盘；
                    // 不能假装写成功：否则重启后这些条目全部消失且没有任何线索。
                    if (!appended ||
                        journal.length() >= compactBytes ||
                        st.journalRecords >= compactRecords
                    ) {
                        compactLocked(st)
                    } else {
                        st.stamp = fileStamp()
                    }
                }
            }
        }
    }

    /** 外部改动指纹：快照与日志的 mtime + 长度（外部覆盖 / 损坏文件后需要重新装载） */
    private fun fileStamp(): Long {
        val s = if (file.exists()) file.lastModified() * 1_000_003L + file.length() else 0L
        val j = if (journal.exists()) journal.lastModified() * 1_000_003L + journal.length() else 0L
        return s * 31L + j
    }

    private fun ensureLoadedLocked(st: SharedState) {
        val stamp = fileStamp()
        if (st.loaded && st.stamp == stamp) return
        st.loaded = true
        st.map.clear()
        st.seq = 0L
        st.journalRecords = 0
        loadSnapshotLocked(st)
        replayJournalLocked(st)
        st.stamp = fileStamp()
    }

    /** 读音快照。旧版本存档没有 `seq`（视为 0），格式完全兼容 */
    private fun loadSnapshotLocked(st: SharedState) {
        val text = runCatching { if (file.isFile) file.readText() else null }.getOrNull() ?: return
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return
        st.seq = root.optLong(KEY_SEQ, 0L).coerceAtLeast(0L)
        val array = root.optJSONArray(KEY_TRACKS) ?: return
        for (i in 0 until array.length()) {
            val row = runCatching { array.getJSONObject(i) }.getOrNull() ?: continue
            val track = runCatching { decodeTrack(row) }.getOrNull() ?: continue
            st.map[track.stableKey] = track
        }
    }

    /**
     * 重放追加日志：只应用 `q > 快照 seq` 的记录；坏行跳过；末尾残行裁掉。
     *
     * 逐行按字节扫描而不是 `readLines()`：需要拿到「最后一条完整记录的字节偏移」来裁尾。
     */
    private fun replayJournalLocked(st: SharedState) {
        val bytes = runCatching { if (journal.isFile) journal.readBytes() else null }.getOrNull()
        if (bytes == null || bytes.isEmpty()) return
        var offset = 0
        var validEnd = 0
        var lines = 0
        while (offset < bytes.size) {
            var nl = offset
            while (nl < bytes.size && bytes[nl] != NL) nl++
            // 没有换行收尾 → 末尾是残行，留到循环外统一裁掉
            if (nl >= bytes.size) break
            val text = String(bytes, offset, nl - offset, Charsets.UTF_8)
            offset = nl + 1
            val rec = decodeLine(text) ?: continue
            val seq = rec.optLong(KEY_SEQ_RECORD, 0L)
            lines++
            validEnd = offset
            if (seq > st.seq) {
                st.seq = seq
                when (rec.optString("o")) {
                    "p" -> {
                        val row = rec.optJSONObject("t")
                        val track = row?.let { runCatching { decodeTrack(it) }.getOrNull() }
                        if (track != null) st.map[track.stableKey] = track
                    }
                    "d" -> {
                        val key = rec.optString("k")
                        if (key.isNotEmpty()) st.map.remove(key)
                    }
                }
            }
        }
        st.journalRecords = lines
        if (validEnd < bytes.size) {
            // 裁掉残行：否则下一次追加会接在残行后面，把新记录也污染成坏行
            runCatching { RandomAccessFile(journal, "rw").use { it.setLength(validEnd.toLong()) } }
        }
    }

    /** 追加日志：一次批量写（putAll 一页只写一次），`<crc32> <json>\n`，UTF-8。返回是否落盘成功。 */
    private fun appendLocked(st: SharedState, ops: List<Op>): Boolean {
        val sb = StringBuilder()
        for (op in ops) {
            st.seq += 1L
            val rec = when (op) {
                is Op.Put -> JSONObject()
                    .put("o", "p").put(KEY_SEQ_RECORD, st.seq)
                    .put("k", op.track.stableKey).put("t", encodeTrack(op.track))
                is Op.Del -> JSONObject()
                    .put("o", "d").put(KEY_SEQ_RECORD, st.seq).put("k", op.key)
            }
            val json = rec.toString()
            sb.append(crc32Hex(json)).append(' ').append(json).append('\n')
        }
        val ok = runCatching {
            FileOutputStream(journal, true).use { out ->
                out.write(sb.toString().toByteArray(Charsets.UTF_8))
                out.flush()
            }
        }.onFailure { Log.w(TAG, "追加在线曲目日志失败", it) }.isSuccess
        // 只有真的写进去了才计条数：写失败时调用方会退回快照，不能先记成功
        if (ok) st.journalRecords += ops.size
        return ok
    }

    /**
     * 压缩：把当前 map 写成带 `seq` 的新快照（临时文件 + 改名），再删日志。
     *
     * 顺序不能反：先改名快照再删日志。中间崩溃时日志里都是 `q <= seq` 的旧记录，
     * 重放阶段按 seq 过滤掉即可；若先删日志再改名，快照还是旧的，这段时间的写入就丢了。
     */
    private fun compactLocked(st: SharedState) {
        val wrote = runCatching {
            val array = JSONArray()
            st.map.values.forEach { array.put(encodeTrack(it)) }
            val root = JSONObject()
                .put(KEY_VERSION, SNAPSHOT_VERSION)
                .put(KEY_SEQ, st.seq)
                .put(KEY_TRACKS, array)
            val text = root.toString()
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) {
                // Windows / 个别文件系统上 rename 不能覆盖已存在目标，退回直接写
                file.writeText(text)
                tmp.delete()
            }
        }.onFailure { Log.w(TAG, "写在线曲目快照失败", it) }.isSuccess
        if (!wrote) {
            // 快照没写成：日志是唯一持久副本，不能清零条数（否则下次压缩判据失灵）
            st.stamp = fileStamp()
            return
        }
        runCatching { if (journal.exists()) journal.delete() }
            .onFailure { Log.w(TAG, "删在线曲目日志失败", it) }
        // 日志没删掉时保留计数：下次写入会再次触发压缩并重试删除
        if (!journal.exists()) st.journalRecords = 0
        st.stamp = fileStamp()
    }

    private fun encodeTrack(t: OnlineTrack): JSONObject = JSONObject().apply {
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

    private fun decodeTrack(o: JSONObject): OnlineTrack {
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
        /** 已分配的最大序号（快照 `seq` 与日志 `q` 取大者），单调递增 */
        var seq = 0L
        /** 当前日志里的有效行数（压缩后归零），用于条数阈值判定 */
        var journalRecords = 0
        /** LinkedHashMap 保持插入顺序用于淘汰 */
        val map = LinkedHashMap<String, OnlineTrack>()
    }

    private companion object {
        const val TAG = "OnlineTrackStore"
        const val FILE_NAME = "online_tracks.json"
        const val JOURNAL_NAME = "online_tracks.journal"
        const val KEY_VERSION = "v"
        const val KEY_SEQ = "seq"
        const val KEY_SEQ_RECORD = "q"
        const val KEY_TRACKS = "tracks"
        const val SNAPSHOT_VERSION = 2
        const val MAX_ENTRIES = 3000
        /** 日志超过 256 KB 就压缩：按每条 ~1 KB 算约 256 次写入，压缩成本被摊薄到 0.2ms/次 */
        const val JOURNAL_COMPACT_BYTES = 256L * 1024L
        /** 单条日志极小时按条数兜底，避免压缩判据失效 */
        const val JOURNAL_MAX_RECORDS = 1024
        const val NL = '\n'.code.toByte()

        private val shared = java.util.concurrent.ConcurrentHashMap<String, SharedState>()

        private fun sharedState(path: String): SharedState =
            shared.computeIfAbsent(path) { SharedState() }

        private fun crc32Hex(text: String): String {
            val crc = CRC32()
            crc.update(text.toByteArray(Charsets.UTF_8))
            return crc.value.toString(16).padStart(8, '0')
        }

        /** 解析一行日志：`<crc32> <json>`，校验不通过或解析失败返回 null（按坏行跳过） */
        private fun decodeLine(line: String): JSONObject? {
            val sp = line.indexOf(' ')
            if (sp != 8) return null
            val crc = line.substring(0, sp)
            val json = line.substring(sp + 1)
            if (crc32Hex(json) != crc) return null
            return runCatching { JSONObject(json) }.getOrNull()
        }
    }
}
