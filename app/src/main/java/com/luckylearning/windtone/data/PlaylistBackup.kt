package com.luckylearning.windtone.data

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.room.withTransaction
import com.luckylearning.windtone.data.db.MusicDb
import com.luckylearning.windtone.data.db.PlaylistEntity
import com.luckylearning.windtone.data.db.PlaylistSongEntity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * 本地歌单备份（JSON 安全格式）与自定义封面文件存取。
 *
 * 备份包含歌单元数据、曲目身份（uri + 标题/歌手，导入时优先按 uri 匹配，
 * 其次按标题+歌手匹配当前曲库中的歌曲），以及不超过 4MB 的自定义封面图片（Base64）。
 * 导入总是新建歌单，不覆盖现有列表。
 */
object PlaylistBackup {

    private const val VERSION = 1
    private const val MAX_COVER_BYTES = 4 * 1024 * 1024
    internal const val MAX_COVER_B64_CHARS = (MAX_COVER_BYTES * 4 / 3) + 64

    /** 单份歌单备份 JSON 的字符上限：超过就拒绝读取，避免把超大文件整份读进内存。 */
    internal const val MAX_IMPORT_JSON_CHARS = 8 * 1024 * 1024

    /**
     * 用户自选封面图的复制上限。
     *
     * 导出只带 ≤4MB 的封面，但用户选封面是自由挑图，手机原图常有十几 MB；
     * 这里给一个宽裕的硬上限只为挡住「content provider 返回无底洞 / 误选超大文件」
     * 把应用私有目录写满，而不是苛求小图。
     */
    internal const val MAX_COVER_COPY_BYTES = 32L * 1024 * 1024

    data class Result(val playlists: Int, val songs: Int)

    private class CoverStore(context: Context) {
        val dir: File = File(context.applicationContext.filesDir, "playlist_covers").also { it.mkdirs() }

        fun copyFrom(uri: Uri, resolver: android.content.ContentResolver): String? =
            saveCover({ resolver.openInputStream(uri) })

        fun importFile(
            input: java.io.InputStream,
            maxBytes: Long = MAX_COVER_COPY_BYTES,
        ): String? = saveCover({ input }, maxBytes)

        /**
         * 把封面流写进私有目录；空文件 / 超限 / 写入异常一律返回 null，
         * 并且**删掉写了一半的孤儿文件**（旧实现失败时会把半截文件永久留在目录里）。
         */
        private fun saveCover(
            open: () -> java.io.InputStream?,
            maxBytes: Long = MAX_COVER_COPY_BYTES,
        ): String? {
            val out = File(dir, "cover_${UUID.randomUUID()}.img")
            val ok = runCatching {
                open()?.use { src ->
                    out.outputStream().use { dst -> copyCapped(src, dst, maxBytes) }
                } ?: false
            }.getOrDefault(false)
            if (ok && out.length() > 0L) return out.absolutePath
            out.delete()
            return null
        }

        /** 有界复制；超过 [maxBytes] 立刻停下返回 false（已写的部分由调用方清理）。 */
        private fun copyCapped(
            input: java.io.InputStream,
            out: java.io.OutputStream,
            maxBytes: Long,
        ): Boolean {
            val buf = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) return true
                total += n
                if (total > maxBytes) return false
                out.write(buf, 0, n)
            }
        }
    }

    /** 把用户选中的图片复制进应用私有目录，返回持久路径；失败返回 null。 */
    fun importCoverImage(
        context: Context,
        input: java.io.InputStream,
        maxBytes: Long = MAX_COVER_COPY_BYTES,
    ): String? = CoverStore(context).importFile(input, maxBytes)

    /** 把 content:// 图片复制进应用私有目录。 */
    fun copyCoverUri(context: Context, uri: Uri): String? =
        CoverStore(context).copyFrom(uri, context.contentResolver)

    fun deleteCoverFile(path: String?, context: Context? = null) {
        val safe = resolveSafeCoverFile(path, context) ?: return
        runCatching { safe.delete() }
    }

    internal fun resolveSafeCoverFile(path: String?, context: Context? = null): File? {
        val p = path?.trim().orEmpty()
        if (p.isBlank() || p.startsWith("track:") || p.contains("..")) return null
        val candidate = File(p)
        if (!candidate.isAbsolute) return null
        val canonical = runCatching { candidate.canonicalFile }.getOrNull() ?: return null
        if (!canonical.isFile || canonical.path.contains("..")) return null
        if (context != null) {
            val expectedDir = runCatching {
                File(context.applicationContext.filesDir, "playlist_covers").canonicalFile
            }.getOrNull() ?: return null
            if (canonical.parentFile != expectedDir) return null
        } else if (canonical.parentFile?.name != "playlist_covers") {
            return null
        }
        return canonical
    }

    suspend fun exportJson(context: Context): String {
        val db = MusicDb.get(context)
        val dao = db.playlistDao()
        // 导出全部本地歌单（含自建与从平台转存的列表）；导入时统一还原为新的本地歌单
        val playlists = dao.all()
        val songRows = dao.allSongs().groupBy { it.playlistId }
        val allSongs = db.songDao().all().associateBy { it.id }
        val root = JSONObject()
        root.put("format", "windtone-playlists")
        root.put("version", VERSION)
        root.put("exportedAt", System.currentTimeMillis())
        val arr = JSONArray()
        playlists.forEach { p ->
            val o = JSONObject()
            o.put("name", p.name)
            o.put("description", p.description)
            o.put("tags", JSONArray().apply {
                p.tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { put(it) }
            })
            o.put("folder", p.folder)
            o.put("createdAt", p.createdAt)
            o.put("pinnedAt", p.pinnedAt)
            val cover = p.coverUri
            if (cover.startsWith("track:")) {
                o.put("coverTrackKey", cover.removePrefix("track:"))
            } else if (cover.isNotBlank()) {
                val f = resolveSafeCoverFile(cover, context)
                if (f != null && f.length() in 1..MAX_COVER_BYTES) {
                    runCatching {
                        o.put("coverBase64", Base64.encodeToString(f.readBytes(), Base64.NO_WRAP))
                    }
                }
            }
            val songs = JSONArray()
            songRows[p.id].orEmpty().forEach { link ->
                val s = allSongs[link.songId] ?: return@forEach
                songs.put(JSONObject().apply {
                    put("uri", s.uri)
                    put("title", s.title)
                    put("artist", s.artist ?: "")
                    put("album", s.album ?: "")
                    put("durationMs", s.durationMs)
                    put("addedAt", link.addedAt)
                })
            }
            o.put("songs", songs)
            arr.put(o)
        }
        root.put("playlists", arr)
        return root.toString()
    }

    suspend fun importJson(context: Context, raw: String): Result {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return Result(0, 0)
        if (root.optString("format") != "windtone-playlists") return Result(0, 0)
        val arr = root.optJSONArray("playlists") ?: return Result(0, 0)
        val db = MusicDb.get(context)
        val dao = db.playlistDao()
        val covers = CoverStore(context)
        val allSongs = db.songDao().all()
        val byUri = allSongs.associateBy { it.uri }
        val byTitleArtist = allSongs.groupBy { songKey(it.title, it.artist) }
        var playlistCount = 0
        var songCount = 0
        db.withTransaction {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name").trim().take(80)
                if (name.isBlank()) continue
                val tags = o.optJSONArray("tags")?.let { ta ->
                    (0 until ta.length()).mapNotNull { ta.optString(it).trim().takeIf { t -> t.isNotEmpty() } }
                }.orEmpty()
                var coverUri = ""
                val trackKey = o.optString("coverTrackKey").trim()
                if (trackKey.isNotBlank()) {
                    coverUri = "track:$trackKey"
                } else {
                    val b64 = o.optString("coverBase64").trim()
                    if (b64.isNotEmpty() && b64.length <= MAX_COVER_B64_CHARS) {
                        val bytes = runCatching { Base64.decode(b64, Base64.NO_WRAP) }.getOrNull()
                        if (bytes != null && bytes.size in 1..MAX_COVER_BYTES) {
                            coverUri = covers.importFile(bytes.inputStream()).orEmpty()
                        }
                    }
                }
                val pid = dao.insert(
                    PlaylistEntity(
                        name = name,
                        createdAt = System.currentTimeMillis(),
                        description = o.optString("description").take(500),
                        tags = tags.distinct().take(20).joinToString(","),
                        folder = o.optString("folder").trim().take(60),
                        coverUri = coverUri,
                        pinnedAt = if (o.optLong("pinnedAt", 0L) > 0L) System.currentTimeMillis() else 0L,
                    ),
                )
                val songs = o.optJSONArray("songs")
                val seen = HashSet<Long>()
                var pos = 0
                var added = 0
                if (songs != null) {
                    for (j in 0 until songs.length()) {
                        val so = songs.optJSONObject(j) ?: continue
                        val uri = so.optString("uri")
                        val title = so.optString("title")
                        val artist = so.optString("artist")
                        val hit = byUri[uri] ?: byTitleArtist[songKey(title, artist)].orEmpty().firstOrNull()
                        val id = hit?.id ?: continue
                        if (!seen.add(id)) continue
                        dao.insertSong(
                            PlaylistSongEntity(
                                playlistId = pid,
                                songId = id,
                                position = pos++,
                                addedAt = so.optLong("addedAt", System.currentTimeMillis()),
                            ),
                        )
                        added++
                    }
                }
                playlistCount++
                songCount += added
            }
        }
        return Result(playlistCount, songCount)
    }

    private fun songKey(title: String, artist: String?): String =
        title.trim().lowercase() + "|" + artist.orEmpty().trim().lowercase()
}
