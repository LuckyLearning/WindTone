package com.luckylearning.windtone.data.online

import android.content.Context
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.online.source.Quality
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 在线「发现」数据的进程外磁盘缓存（`filesDir/online_discover_cache.json`）。
 *
 * 覆盖：动态平台清单、各平台榜单清单、歌单分类、歌单列表第一页（按平台/分类/排序/页码）。
 * 内存缓存只活到进程结束；没有这份文件时，断网冷启动点进歌单页只能看到空分类与空列表，
 * 明明昨天还能浏览的内容全部消失。缓存只做「网络失败时的兜底」：
 * 网络成功时永远以新数据为准并覆盖缓存，避免旧数据盖住平台更新。
 *
 * 写入方式与 [OnlineTrackStore] 一致：先写临时文件再改名，进程被杀不会留下半个 JSON。
 * 歌单列表按最近写入时间淘汰，最多保留 [MAX_SHEET_PAGES] 条，防止逛街式浏览无限膨胀。
 */
object OnlineDiscoverCache {

    private const val FILE_NAME = "online_discover_cache.json"
    private const val MAX_SHEET_PAGES = 48
    private const val MAX_DETAILS = 64

    private const val KEY_CATALOG_AT = "catalogAt"
    private const val KEY_SOURCES = "sources"
    private const val KEY_BOARDS = "boards"
    private const val KEY_TAGS = "tags"
    private const val KEY_SHEETS = "sheets"
    private const val KEY_DETAILS = "details"

    @Volatile
    private var app: Context? = null

    /** 只在 [synchronized] 内访问；null 表示尚未从文件装载 */
    private var loadedRoot: JSONObject? = null

    fun attach(context: Context) {
        synchronized(this) {
            app = context.applicationContext
            loadedRoot = null
        }
    }

    /** 测试专用：清掉内存与磁盘存档。 */
    internal fun clearForTest() {
        synchronized(this) {
            app?.let { runCatching { File(it.filesDir, FILE_NAME).delete() } }
            loadedRoot = null
        }
    }

    internal fun sheetPageKey(source: String, tagId: String, sort: String, page: Int): String =
        "$source|$tagId|$sort|$page"

    // ---------------------------------------------------------------- 清单快照

    fun loadCatalog(): OnlineCatalog.Snapshot? = synchronized(this) {
        val r = root()
        if (r.optLong(KEY_CATALOG_AT, 0L) <= 0L) return null
        val base = OnlineCatalog.merge(emptyList())
        val sources = readSources(r.optJSONArray(KEY_SOURCES))
        val boards = base.boards.toMutableMap()
        r.optJSONObject(KEY_BOARDS)?.let { obj ->
            val keys = obj.keys()
            while (keys.hasNext()) {
                val source = keys.next()
                val list = readBoards(obj.optJSONArray(source))
                if (list.isNotEmpty()) boards[source] = list
            }
        }
        val tags = LinkedHashMap<String, List<OnlineSonglists.TagGroup>>()
        r.optJSONObject(KEY_TAGS)?.let { obj ->
            val keys = obj.keys()
            while (keys.hasNext()) {
                val source = keys.next()
                tags[source] = readGroups(obj.optJSONArray(source))
            }
        }
        OnlineCatalog.Snapshot(
            sources = sources.ifEmpty { base.sources },
            boards = boards,
            tags = tags,
        )
    }

    fun saveCatalog(snapshot: OnlineCatalog.Snapshot) = synchronized(this) {
        val r = root()
        r.put(KEY_CATALOG_AT, System.currentTimeMillis())
        r.put(KEY_SOURCES, JSONArray().apply { snapshot.sources.forEach { put(writeSource(it)) } })
        r.put(KEY_BOARDS, JSONObject().apply {
            snapshot.boards.forEach { (source, list) -> put(source, writeBoards(list)) }
        })
        r.put(KEY_TAGS, JSONObject().apply {
            snapshot.tags.forEach { (source, groups) -> put(source, writeGroups(groups)) }
        })
        persist(r)
    }

    // ---------------------------------------------------------------- 分类 / 榜单清单

    fun loadTags(source: String): List<OnlineSonglists.TagGroup>? = synchronized(this) {
        val arr = root().optJSONObject(KEY_TAGS)?.optJSONArray(source) ?: return null
        readGroups(arr).takeIf { it.isNotEmpty() }
    }

    fun saveTags(source: String, groups: List<OnlineSonglists.TagGroup>) = synchronized(this) {
        if (groups.isEmpty()) return
        val r = root()
        val tags = r.optJSONObject(KEY_TAGS) ?: JSONObject().also { r.put(KEY_TAGS, it) }
        tags.put(source, writeGroups(groups))
        persist(r)
    }

    fun loadBoards(source: String): List<OnlineBoards.Board>? = synchronized(this) {
        val arr = root().optJSONObject(KEY_BOARDS)?.optJSONArray(source) ?: return null
        readBoards(arr).takeIf { it.isNotEmpty() }
    }

    fun saveBoards(source: String, boards: List<OnlineBoards.Board>) = synchronized(this) {
        if (boards.isEmpty()) return
        val r = root()
        val map = r.optJSONObject(KEY_BOARDS) ?: JSONObject().also { r.put(KEY_BOARDS, it) }
        map.put(source, writeBoards(boards))
        persist(r)
    }

    // ---------------------------------------------------------------- 歌单列表页

    fun loadSheetPage(key: String): OnlineSonglists.SheetPage? = synchronized(this) {
        val entry = root().optJSONObject(KEY_SHEETS)?.optJSONObject(key) ?: return null
        val items = readSheets(entry.optJSONArray("items"))
        if (items.isEmpty()) return null
        OnlineSonglists.SheetPage(
            items = items,
            page = entry.optInt("page", 1),
            hasMore = entry.optBoolean("hasMore", false),
        )
    }

    fun saveSheetPage(key: String, page: OnlineSonglists.SheetPage) = synchronized(this) {
        if (page.error != null || page.items.isEmpty()) return
        val r = root()
        val sheets = r.optJSONObject(KEY_SHEETS) ?: JSONObject().also { r.put(KEY_SHEETS, it) }
        if (sheets.has(key)) {
            sheets.remove(key)
        } else if (sheets.length() >= MAX_SHEET_PAGES) {
            var oldestKey: String? = null
            var oldestAt = Long.MAX_VALUE
            val keys = sheets.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val at = sheets.optJSONObject(k)?.optLong("at", 0L) ?: 0L
                if (at < oldestAt) {
                    oldestAt = at
                    oldestKey = k
                }
            }
            oldestKey?.let { sheets.remove(it) }
        }
        sheets.put(key, JSONObject().apply {
            put("at", System.currentTimeMillis())
            put("page", page.page)
            put("hasMore", page.hasMore)
            put("items", JSONArray().apply { page.items.forEach { put(writeSheet(it)) } })
        })
        persist(r)
    }

    // ---------------------------------------------------------------- 歌单详情快照

    fun detailKey(source: String, id: String, page: Int): String = "$source|$id|$page"

    fun loadSheetDetail(key: String): OnlineSonglists.Detail? = synchronized(this) {
        val entry = root().optJSONObject(KEY_DETAILS)?.optJSONObject(key) ?: return null
        val tracks = readTracks(entry.optJSONArray("tracks"))
        val sheet = entry.optJSONObject("sheet")?.let { readSheet(it) }
        if (tracks.isEmpty() && sheet == null) return null
        OnlineSonglists.Detail(
            sheet = sheet,
            tracks = tracks,
            error = null,
            page = entry.optInt("page", 1),
            hasMore = entry.optBoolean("hasMore", false),
            partial = entry.optBoolean("partial", false),
        )
    }

    fun saveSheetDetail(key: String, detail: OnlineSonglists.Detail) = synchronized(this) {
        if (detail.error != null) return
        val r = root()
        val details = r.optJSONObject(KEY_DETAILS) ?: JSONObject().also { r.put(KEY_DETAILS, it) }
        if (details.has(key)) {
            details.remove(key)
        } else if (details.length() >= MAX_DETAILS) {
            var oldestKey: String? = null
            var oldestAt = Long.MAX_VALUE
            val keys = details.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val at = details.optJSONObject(k)?.optLong("at", 0L) ?: 0L
                if (at < oldestAt) {
                    oldestAt = at
                    oldestKey = k
                }
            }
            oldestKey?.let { details.remove(it) }
        }
        details.put(key, JSONObject().apply {
            put("at", System.currentTimeMillis())
            put("page", detail.page)
            put("hasMore", detail.hasMore)
            put("partial", detail.partial)
            detail.sheet?.let { put("sheet", writeSheet(it)) }
            put("tracks", JSONArray().apply { detail.tracks.forEach { put(writeTrack(it)) } })
        })
        persist(r)
    }

    fun removeSheetDetail(source: String, id: String) = synchronized(this) {
        val details = root().optJSONObject(KEY_DETAILS) ?: return
        val prefix = "$source|$id|"
        val remove = details.keys().asSequence().filter { it.startsWith(prefix) }.toList()
        if (remove.isEmpty()) return
        remove.forEach { details.remove(it) }
        persist(root())
    }

    private fun writeTrack(t: OnlineTrack): JSONObject = JSONObject().apply {
        put("s", t.sourceId)
        put("i", t.songId)
        put("t", t.title)
        put("a", t.artist)
        t.album?.let { put("al", it) }
        put("d", t.durationMs)
        put("q", JSONArray().apply { t.qualities.forEach { put(it.id) } })
        put("raw", t.raw)
        t.coverUrl?.let { put("img", it) }
        put("vip", t.vip)
    }

    private fun readTracks(arr: JSONArray?): List<OnlineTrack> {
        if (arr == null) return emptyList()
        val out = ArrayList<OnlineTrack>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val s = o.optString("s")
            val id = o.optString("i")
            if (s.isBlank() || id.isBlank()) continue
            val qualities = o.optJSONArray("q")?.let { qa ->
                (0 until qa.length()).mapNotNull { Quality.of(qa.optString(it)) }
            }.orEmpty()
            out += OnlineTrack(
                sourceId = s,
                songId = id,
                title = o.optString("t"),
                artist = o.optString("a"),
                album = o.optString("al").takeIf { it.isNotBlank() },
                durationMs = o.optLong("d"),
                qualities = qualities,
                raw = o.optString("raw"),
                coverUrl = o.optString("img").takeIf { it.isNotBlank() },
                vip = o.optBoolean("vip", false),
            )
        }
        return out
    }

    private fun readSheet(o: JSONObject): OnlineSonglists.Sheet? {
        val source = o.optString("source")
        val id = o.optString("id")
        if (source.isBlank() || id.isBlank()) return null
        return OnlineSonglists.Sheet(
            source = source,
            id = id,
            name = o.optString("name"),
            cover = o.optString("cover"),
            author = o.optString("author"),
            playCount = o.optString("playCount"),
            total = o.optInt("total", 0),
            desc = o.optString("desc"),
            updateTimeMs = o.optLong("updateTimeMs", 0L),
            tags = o.optJSONArray("tags")?.let { ta ->
                (0 until ta.length()).mapNotNull { ta.optString(it).takeIf { s -> s.isNotBlank() } }
            }.orEmpty(),
        )
    }

    // ---------------------------------------------------------------- 文件 / 解析

    private fun root(): JSONObject {
        loadedRoot?.let { return it }
        val a = app ?: return JSONObject()
        val f = File(a.filesDir, FILE_NAME)
        val parsed = runCatching { JSONObject(f.readText()) }.getOrNull() ?: JSONObject()
        loadedRoot = parsed
        return parsed
    }

    private fun persist(r: JSONObject) {
        val a = app ?: return
        runCatching {
            val text = r.toString()
            val f = File(a.filesDir, FILE_NAME)
            val tmp = File(a.filesDir, "$FILE_NAME.tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(f)) {
                f.writeText(text)
                tmp.delete()
            }
        }
    }

    private fun writeSource(s: OnlineCatalog.Source): JSONObject = JSONObject().apply {
        put("id", s.id)
        put("name", s.name)
        put("search", s.search)
        put("songlist", s.songlist)
        put("board", s.board)
    }

    private fun readSources(arr: JSONArray?): List<OnlineCatalog.Source> {
        if (arr == null) return emptyList()
        val out = ArrayList<OnlineCatalog.Source>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isBlank()) continue
            out += OnlineCatalog.Source(
                id = id,
                name = o.optString("name").ifBlank { id },
                search = o.optBoolean("search", true),
                songlist = o.optBoolean("songlist", true),
                board = o.optBoolean("board", true),
            )
        }
        return out
    }

    private fun writeBoards(list: List<OnlineBoards.Board>): JSONArray = JSONArray().apply {
        list.forEach { b ->
            put(JSONObject().apply {
                put("source", b.source)
                put("id", b.id)
                put("name", b.name)
            })
        }
    }

    private fun readBoards(arr: JSONArray?): List<OnlineBoards.Board> {
        if (arr == null) return emptyList()
        val out = ArrayList<OnlineBoards.Board>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val source = o.optString("source")
            if (id.isBlank() || source.isBlank()) continue
            out += OnlineBoards.Board(source, id, o.optString("name"))
        }
        return out
    }

    private fun writeGroups(groups: List<OnlineSonglists.TagGroup>): JSONArray = JSONArray().apply {
        groups.forEach { g ->
            put(JSONObject().apply {
                put("name", g.name)
                put("tags", JSONArray().apply {
                    g.tags.forEach { t ->
                        put(JSONObject().apply {
                            put("id", t.id)
                            put("name", t.name)
                        })
                    }
                })
            })
        }
    }

    private fun readGroups(arr: JSONArray?): List<OnlineSonglists.TagGroup> {
        if (arr == null) return emptyList()
        val out = ArrayList<OnlineSonglists.TagGroup>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val tags = ArrayList<OnlineSonglists.Tag>()
            val tagArr = o.optJSONArray("tags")
            if (tagArr != null) {
                for (j in 0 until tagArr.length()) {
                    val t = tagArr.optJSONObject(j) ?: continue
                    val id = t.optString("id")
                    if (id.isNotBlank()) tags += OnlineSonglists.Tag(id, t.optString("name"))
                }
            }
            if (tags.isNotEmpty()) out += OnlineSonglists.TagGroup(o.optString("name"), tags)
        }
        return out
    }

    private fun writeSheet(s: OnlineSonglists.Sheet): JSONObject = JSONObject().apply {
        put("source", s.source)
        put("id", s.id)
        put("name", s.name)
        put("cover", s.cover)
        put("author", s.author)
        put("playCount", s.playCount)
        put("total", s.total)
        put("desc", s.desc)
        if (s.updateTimeMs > 0L) put("updateTimeMs", s.updateTimeMs)
        if (s.tags.isNotEmpty()) put("tags", JSONArray().apply { s.tags.forEach { put(it) } })
    }

    private fun readSheets(arr: JSONArray?): List<OnlineSonglists.Sheet> {
        if (arr == null) return emptyList()
        val out = ArrayList<OnlineSonglists.Sheet>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val source = o.optString("source")
            val id = o.optString("id")
            if (source.isBlank() || id.isBlank()) continue
            out += OnlineSonglists.Sheet(
                source = source,
                id = id,
                name = o.optString("name"),
                cover = o.optString("cover"),
                author = o.optString("author"),
                playCount = o.optString("playCount"),
                total = o.optInt("total", 0),
                desc = o.optString("desc"),
                updateTimeMs = o.optLong("updateTimeMs", 0L),
                tags = o.optJSONArray("tags")?.let { ta ->
                    (0 until ta.length()).mapNotNull { ta.optString(it).takeIf { s -> s.isNotBlank() } }
                }.orEmpty(),
            )
        }
        return out
    }
}
