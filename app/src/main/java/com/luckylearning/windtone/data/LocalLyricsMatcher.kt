package com.luckylearning.windtone.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import com.luckylearning.windtone.data.online.LyricsSearch
import com.luckylearning.windtone.data.online.OnlineLyrics
import com.luckylearning.windtone.playback.OnlineSongSaver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 本地扫描歌曲的在线歌词匹配与落盘。
 *
 * 对扫描出来的本地歌曲（媒体库 / 导入目录 / 深度扫描），按歌名 + 歌手在线搜一次歌词
 * （复用 [OnlineLyrics.fetchForLocal] 的匹配口径：歌名必须对得上，歌手不重合不套词），
 * 再写成音频同目录、同名的 `.lrc` 文件（UTF-8），并返回该文件 URI 供曲库更新
 * `Song.lrcUri`。
 *
 * 写不了同目录文件时（Android 11+ 媒体库曲目在未授予「所有文件访问权限」时无法
 * 向音频所在目录写文件）退而写入应用内的 [LyricsOverrideStore]：播放页照样能显示
 * 匹配到的歌词，只是磁盘上没有 `.lrc` 文件。
 *
 * 与边播边存 / 整单下载的 `.lrc` 旁车同口径：MIME 必须用 `application/octet-stream`，
 * 用 `text/plain` 会被 ExternalStorageProvider 自动补成 `.lrc.txt`，扫描器认不出。
 */
object LocalLyricsMatcher {

    private const val TAG = "LocalLyricsMatcher"

    /** 与 [OnlineSongSaver] 的 `.lrc` 旁车同 MIME：避免 SAF 按 MIME 补 `.txt` 后缀。 */
    private const val SIDECAR_MIME = "application/octet-stream"

    /** 匹配下载的结果。 */
    sealed interface Result {
        /** 已写成同目录同名 `.lrc` 文件（[lrcUri] 为 file:// 或 SAF 文档 URI） */
        data class FileSaved(val lrcUri: Uri) : Result

        /** 无法写同目录文件，歌词已保存在应用内（播放页仍能显示） */
        data object InAppSaved : Result

        /** 没有匹配到歌词 / 不是本地曲目 */
        data object NoLyrics : Result
    }

    /**
     * 为 [song] 匹配并保存歌词。
     *
     * 手动选过的歌词（[LyricsOverrideStore]）优先：用户此前在播放页「搜索歌词」选定的版本
     * 不该再被自动匹配覆盖，直接把它导出成 `.lrc` 即可。
     */
    suspend fun matchAndSave(context: Context, song: Song): Result = withContext(Dispatchers.IO) {
        if (!song.isLocalFile) return@withContext Result.NoLyrics
        val app = context.applicationContext
        val override = LyricsOverrideStore.get(app, song.stableKey)
        val lyrics = if (override != null) {
            LyricsSearch.parse(override)
        } else {
            OnlineLyrics.fetchForLocal(app, song)
        }
        if (lyrics.isEmpty) return@withContext Result.NoLyrics
        val text = OnlineSongSaver.lyricsToLrc(lyrics)
        if (text.isBlank()) return@withContext Result.NoLyrics

        val written = writeLrcFile(app, song, text)
        if (written != null) return@withContext Result.FileSaved(written)
        LyricsOverrideStore.put(app, song.stableKey, text)
        Result.InAppSaved
    }

    // ------------------------------------------------------------ 落盘

    /** 尝试把歌词写到音频同目录的同名 `.lrc`；写不出去返回 null 由调用方走应用内兜底。 */
    private fun writeLrcFile(context: Context, song: Song, text: String): Uri? {
        val path = song.path?.takeIf { it.isNotBlank() }
        if (path != null) return writeFileSidecar(File(path), text)
        return when (song.source) {
            SongSource.FILE -> song.uri.path?.let { writeFileSidecar(File(it), text) }
            SongSource.FOLDER -> writeSafSidecar(context, song, text)
            SongSource.MEDIA_STORE -> {
                val dataPath = resolveMediaStorePath(context, song)
                if (dataPath != null) writeFileSidecar(File(dataPath), text) else null
            }
            else -> null
        }
    }

    /** 直接文件写旁车：覆盖同名 `.lrc`，返回 `Uri.fromFile`。 */
    private fun writeFileSidecar(audioFile: File, text: String): Uri? {
        val dir = audioFile.parentFile ?: return null
        if (!dir.isDirectory) return null
        val target = File(dir, sidecarName(audioFile.name))
        return try {
            target.writeText(text, Charsets.UTF_8)
            if (target.length() > 0L) Uri.fromFile(target) else null
        } catch (t: Throwable) {
            Log.d(TAG, "写歌词文件失败：${target.absolutePath}", t)
            null
        }
    }

    /**
     * 媒体库曲目没有 `path` 时，只有具备「所有文件访问权限」才有机会写同目录文件；
     * 否则直接返回 null，避免一次注定失败的查询 + 写入。
     */
    private fun resolveMediaStorePath(context: Context, song: Song): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            !runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
        ) return null
        if (Build.VERSION.SDK_INT <= 28 &&
            androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return null
        return runCatching {
            context.contentResolver.query(
                song.uri,
                arrayOf(MediaStore.MediaColumns.DATA),
                null,
                null,
                null,
            )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /**
     * SAF 导入目录曲目：在音频所在目录（文档 ID 的父路径）里创建/覆盖同名 `.lrc` 文档。
     * 目录里已有同名 `.lrc` 时直接覆盖该文档，避免 `createDocument` 生成「歌名 (1).lrc」。
     */
    private fun writeSafSidecar(context: Context, song: Song, text: String): Uri? {
        val resolver = context.contentResolver
        val uri = song.uri
        val authority = uri.authority ?: return null
        val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return null
        val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return null
        val parentDocId = parentDocIdOf(docId) ?: return null
        val treeUri = DocumentsContract.buildTreeDocumentUri(authority, treeDocId)
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val name = sidecarName(song.displayName.ifBlank { song.title })
        return try {
            val existingId = findChildId(resolver, childrenUri, name)
            val createdNew = existingId == null
            val docUri = if (existingId != null) {
                DocumentsContract.buildDocumentUriUsingTree(treeUri, existingId)
            } else {
                runCatching {
                    DocumentsContract.createDocument(resolver, parentUri, SIDECAR_MIME, name)
                }.getOrNull() ?: return null
            }
            var ok = false
            try {
                val out = resolver.openOutputStream(docUri, "w") ?: return null
                out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                ok = true
                docUri
            } finally {
                // 写入失败时别把刚新建的空 .lrc 留在目录里：后续扫描 / 「认领已有歌词」会把它当有效歌词
                if (!ok && createdNew) {
                    runCatching { DocumentsContract.deleteDocument(resolver, docUri) }
                }
            }
        } catch (t: Throwable) {
            Log.d(TAG, "写 SAF 歌词文件失败：${song.displayName}", t)
            null
        }
    }

    private fun findChildId(resolver: ContentResolver, childrenUri: Uri, name: String): String? {
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        )
        return resolver.query(childrenUri, projection, null, null, null)?.use { c ->
            val idIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            if (idIdx < 0 || nameIdx < 0) return null
            while (c.moveToNext()) {
                if (c.getString(nameIdx) == name) return c.getString(idIdx)
            }
            null
        }
    }

    // ------------------------------------------------------------ 纯函数（单测覆盖）

    /** 与音频同名的 `.lrc` 文件名：`歌名.mp3` → `歌名.lrc`；`歌名` → `歌名.lrc`。 */
    internal fun sidecarName(displayName: String): String =
        displayName.trim().substringBeforeLast('.') + ".lrc"

    /**
     * 路径型 SAF 文档 ID 的父目录 ID：`primary:Music/歌手/歌.mp3` → `primary:Music/歌手`。
     * 拿不到父级（根目录 / 无斜杠）返回 null，由调用方退回应用内保存。
     */
    internal fun parentDocIdOf(docId: String): String? {
        val cut = docId.lastIndexOf('/')
        if (cut <= 0) return null
        return docId.substring(0, cut)
    }
}
