package com.luckylearning.windtone.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.luckylearning.windtone.data.online.OnlineKeys
import org.json.JSONObject
import java.io.File

/**
 * 下载目录中「在线曲目稳定键 → 本地 SAF 文档 URI」的持久索引。
 *
 * 文件名不再带身份哈希，因此不能靠文件名判断某首在线歌是否已离线保存。
 * 保存成功（或命中目录内已有文件）时记录稳定键与真实文档 URI；播放解析遇到
 * `lx:` 曲目会先查这里，命中就直接交给播放器本地文件，不再联网取直链。
 */
object DownloadedIndex {

    private const val FILE_NAME = "downloaded_index.json"

    private val lock = Any()
    private var loadedFor: String? = null
    private val map = HashMap<String, Entry>()

    private data class Entry(val uri: String, val tree: String, val name: String, val savedAt: Long)

    private fun file(context: Context) = File(context.applicationContext.filesDir, FILE_NAME)

    private fun ensureLoaded(context: Context) {
        val app = context.applicationContext
        val path = file(app).absolutePath
        if (loadedFor == path) return
        map.clear()
        loadedFor = path
        val text = runCatching { file(app).readText() }.getOrNull() ?: return
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return
        val keys = root.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val o = root.optJSONObject(k) ?: continue
            val uri = o.optString("uri")
            if (uri.isBlank()) continue
            map[k] = Entry(
                uri = uri,
                tree = o.optString("tree"),
                name = o.optString("name"),
                savedAt = o.optLong("savedAt", 0L),
            )
        }
    }

    private fun persist(context: Context) {
        val app = context.applicationContext
        runCatching {
            val root = JSONObject()
            map.forEach { (k, e) ->
                root.put(k, JSONObject().apply {
                    put("uri", e.uri)
                    put("tree", e.tree)
                    put("name", e.name)
                    put("savedAt", e.savedAt)
                })
            }
            val f = file(app)
            val tmp = File(app.filesDir, "$FILE_NAME.tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(f)) {
                f.writeText(root.toString())
                tmp.delete()
            }
        }
    }

    fun put(context: Context, stableKey: String, treeUri: String, docUri: String, name: String) {
        if (stableKey.isBlank() || docUri.isBlank()) return
        synchronized(lock) {
            ensureLoaded(context)
            map[stableKey] = Entry(docUri, treeUri, name, System.currentTimeMillis())
            persist(context)
        }
    }

    /**
     * 查询本地下载 URI。仅当映射属于当前配置的下载目录时返回，
     * 避免用户换目录后仍指向已失去授权的旧树 URI。
     */
    fun localUriFor(context: Context, stableKey: String): String? {
        if (!OnlineKeys.isOnlineKey(stableKey)) return null
        synchronized(lock) {
            ensureLoaded(context)
            val entry = map[stableKey] ?: return null
            val current = Prefs(context).onlineSaveDirectoryUri
            if (entry.tree.isNotBlank() && current.isNotBlank() && entry.tree != current) return null
            return entry.uri
        }
    }

    fun isDownloaded(context: Context, stableKey: String): Boolean = localUriFor(context, stableKey) != null

    fun downloadedKeys(context: Context): Set<String> = synchronized(lock) {
        ensureLoaded(context)
        val current = Prefs(context).onlineSaveDirectoryUri
        map.filterValues { it.tree.isBlank() || current.isBlank() || it.tree == current }.keys.toSet()
    }

    /**
     * 反查：下载目录里的本地文档 URI → 在线稳定键。
     * 下载管理按本地曲目删除时，需要先找回索引键才能走 [removeDownloaded] 一并清索引。
     */
    fun keyForLocalUri(context: Context, docUri: String): String? {
        if (docUri.isBlank()) return null
        synchronized(lock) {
            ensureLoaded(context)
            val current = Prefs(context).onlineSaveDirectoryUri
            return map.entries.firstOrNull { (_, e) ->
                e.uri == docUri && (e.tree.isBlank() || current.isBlank() || e.tree == current)
            }?.key
        }
    }

    /** 无法映射到在线稳定键时直接删下载目录里的单个文档（兜底）。 */
    fun deleteLocalDocument(context: Context, docUri: String): Boolean {
        if (docUri.isBlank()) return false
        val resolver = context.applicationContext.contentResolver
        return runCatching {
            val uri = Uri.parse(docUri)
            DocumentsContract.deleteDocument(resolver, uri) || resolver.delete(uri, null, null) > 0
        }.getOrDefault(false)
    }

    /**
     * 从离线索引移除给定曲目，并尽力删除下载目录里对应的文档。
     * 即使 SAF 删除失败也先移除索引，避免界面继续把它们标成「离线」。
     */
    fun removeDownloaded(context: Context, keys: Set<String>): Int {
        if (keys.isEmpty()) return 0
        val removed = ArrayList<Entry>()
        synchronized(lock) {
            ensureLoaded(context)
            keys.forEach { key -> map.remove(key)?.let { removed += it } }
            if (removed.isNotEmpty()) persist(context)
        }
        val resolver = context.applicationContext.contentResolver
        removed.forEach { entry ->
            runCatching {
                val uri = Uri.parse(entry.uri)
                if (!DocumentsContract.deleteDocument(resolver, uri)) {
                    resolver.delete(uri, null, null)
                }
            }
        }
        return removed.size
    }

    fun clear(context: Context) {
        synchronized(lock) {
            ensureLoaded(context)
            map.clear()
            persist(context)
        }
    }
}
