package com.luckylearning.windtone.data.online.script

import android.content.Context
import androidx.core.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * 一份用户导入的洛雪 v2 自定义源脚本。
 *
 * [id] 一律是 `custom:<uuid>`：洛雪内置源的 id（kw/wy/kg/tx/mg）被内置搜索实现占用，
 * 自定义源若用同名会把两套实现混在一个 stableKey 命名空间里，取直链时取到错误的源。
 */
data class LxScript(
    val id: String,
    val name: String,
    val code: String,
    val version: String = "",
    val author: String = "",
    val description: String = "",
    val homepage: String = "",
    val addedAt: Long = 0L,
    val enabled: Boolean = true,
) {
    /** 脚本头部注释里的 @name，导入时用；拿不到就退回文件名 */
    companion object {
        fun parseMeta(code: String): Pair<String, String> {
            val name = Regex("""@name\s+([^\r\n*]+)""").find(code)?.groupValues?.get(1)?.trim()
            val version = Regex("""@version\s+([^\r\n*]+)""").find(code)?.groupValues?.get(1)?.trim()
            return (name?.take(80) ?: "") to (version?.take(40) ?: "")
        }
    }
}

/**
 * 脚本清单：JSON 存档，与既有 `OnlinePlaylistStore` 同一取舍。
 *
 * 为什么不进 Room：脚本全文平均 600KB，进 SQLite 会让每次曲库查询都拖着这一列；
 * 而它需要事务的场景只有一个「整体替换」。临时文件 + rename 已经是原子写。
 */
class LxScriptStore(context: Context) {

    private val file = File(context.applicationContext.filesDir, "lx_scripts.json")

    fun all(): List<LxScript> = synchronized(LOCK) {
        readAllUnlocked()
    }

    fun save(list: List<LxScript>) = synchronized(LOCK) {
        writeAllUnlocked(list)
    }

    fun upsert(script: LxScript) = synchronized(LOCK) {
        val list = readAllUnlocked().filter { it.id != script.id }.toMutableList()
        list += script
        writeAllUnlocked(list)
    }

    fun remove(id: String) = synchronized(LOCK) {
        writeAllUnlocked(readAllUnlocked().filter { it.id != id })
    }

    fun setEnabled(id: String, enabled: Boolean) = synchronized(LOCK) {
        writeAllUnlocked(readAllUnlocked().map { if (it.id == id) it.copy(enabled = enabled) else it })
    }

    fun clear() = synchronized(LOCK) {
        writeAllUnlocked(emptyList())
    }

    private fun readAllUnlocked(): List<LxScript> {
        val text = runCatching { AtomicFile(file).readFully().toString(Charsets.UTF_8) }.getOrNull()
            ?: return emptyList()
        return runCatching {
            val arr = JSONArray(text)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                LxScript(
                    id = o.getString("id"),
                    name = o.optString("name"),
                    code = o.optString("code"),
                    version = o.optString("version"),
                    author = o.optString("author"),
                    description = o.optString("description"),
                    homepage = o.optString("homepage"),
                    addedAt = o.optLong("addedAt"),
                    enabled = o.optBoolean("enabled", true),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun writeAllUnlocked(list: List<LxScript>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id); put("name", s.name); put("code", s.code)
                put("version", s.version); put("author", s.author)
                put("description", s.description); put("homepage", s.homepage)
                put("addedAt", s.addedAt); put("enabled", s.enabled)
            })
        }
        file.parentFile?.mkdirs()
        val atomic = AtomicFile(file)
        var stream: FileOutputStream? = null
        try {
            stream = atomic.startWrite()
            stream.write(arr.toString().toByteArray(Charsets.UTF_8))
            atomic.finishWrite(stream)
            // Windows JVM（Robolectric 单测）下 File.renameTo 不能覆写已存在目标文件，
            // Android/Linux 上 AtomicFile.finishWrite 已原子替换，不会留下 .new 文件。
            val pendingNew = File("${file.path}.new")
            if (pendingNew.exists()) {
                if (file.exists()) file.delete()
                pendingNew.renameTo(file)
            }
        } catch (t: Throwable) {
            if (stream != null) atomic.failWrite(stream)
            throw t
        }
    }

    companion object {
        private val LOCK = Any()
    }
}
