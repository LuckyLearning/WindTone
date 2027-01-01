package com.luckylearning.windtone.data

import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource

/**
 * 本地歌词旁车能不能写到音频同目录。
 *
 * Android 10+ 分区存储下，媒体库曲目没有「所有文件访问」时不能对 `/storage/...`
 * 直接 `File.writeText`。API 28 及以下还要 `WRITE_EXTERNAL_STORAGE`。
 * 写不了时由调用方退回应用内歌词，并引导用户授权，避免静默失败。
 */
object LocalLyricsWritePolicy {

    enum class SidecarWrite {
        /** 可以直接写同目录 `.lrc` */
        ALLOWED,
        /** 需要用户授予所有文件访问（Android 11+） */
        NEED_ALL_FILES,
        /** 需要运行时写存储权限（Android 9 及以下） */
        NEED_WRITE_STORAGE,
        /** SAF 目录写权限丢失，需要重新导入目录 */
        NEED_SAF_WRITE,
        /** 没有可用路径，只能应用内保存 */
        IN_APP_ONLY,
    }

    fun decide(
        song: Song,
        sdkInt: Int,
        allFilesAccess: Boolean,
        writeStorageGranted: Boolean,
        safWriteGranted: Boolean,
    ): SidecarWrite {
        if (!song.isLocalFile) return SidecarWrite.IN_APP_ONLY
        return when (song.source) {
            SongSource.FOLDER ->
                if (safWriteGranted) SidecarWrite.ALLOWED else SidecarWrite.NEED_SAF_WRITE
            SongSource.FILE -> fileWrite(sdkInt, allFilesAccess, writeStorageGranted, song.path)
            SongSource.MEDIA_STORE -> mediaStoreWrite(
                sdkInt, allFilesAccess, writeStorageGranted, song.path,
            )
            else -> SidecarWrite.IN_APP_ONLY
        }
    }

    fun needsAllFilesPrompt(songs: List<Song>, sdkInt: Int, allFilesAccess: Boolean): Boolean {
        if (sdkInt < 30 || allFilesAccess) return false
        return songs.any { it.isLocalFile && it.source == SongSource.MEDIA_STORE }
    }

    fun needsWriteStoragePrompt(sdkInt: Int, writeStorageGranted: Boolean): Boolean =
        sdkInt <= 28 && !writeStorageGranted

    private fun mediaStoreWrite(
        sdkInt: Int,
        allFilesAccess: Boolean,
        writeStorageGranted: Boolean,
        path: String?,
    ): SidecarWrite {
        if (sdkInt >= 30) {
            return if (allFilesAccess && !path.isNullOrBlank()) {
                SidecarWrite.ALLOWED
            } else {
                SidecarWrite.NEED_ALL_FILES
            }
        }
        if (sdkInt == 29) {
            // Android 10：清单 requestLegacyExternalStorage，有路径就可以试写
            return if (!path.isNullOrBlank()) SidecarWrite.ALLOWED else SidecarWrite.IN_APP_ONLY
        }
        if (!writeStorageGranted) return SidecarWrite.NEED_WRITE_STORAGE
        return if (!path.isNullOrBlank()) SidecarWrite.ALLOWED else SidecarWrite.IN_APP_ONLY
    }

    private fun fileWrite(
        sdkInt: Int,
        allFilesAccess: Boolean,
        writeStorageGranted: Boolean,
        path: String?,
    ): SidecarWrite {
        if (path.isNullOrBlank()) return SidecarWrite.IN_APP_ONLY
        if (sdkInt >= 30 && !allFilesAccess) return SidecarWrite.NEED_ALL_FILES
        if (sdkInt <= 28 && !writeStorageGranted) return SidecarWrite.NEED_WRITE_STORAGE
        return SidecarWrite.ALLOWED
    }
}
