package com.luckylearning.windtone.playback

import android.content.Context
import com.luckylearning.windtone.data.DownloadedIndex
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.online.NetworkPolicy
import com.luckylearning.windtone.data.online.OnlineLibrary
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.data.online.source.Quality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 播放页「下载当前歌曲」入口（v1.3.76 引入，v1.3.77 接入下载管理）。
 *
 * 现在与歌单整单下载共用 [PlaylistDownloadManager]：把当前曲交成一个**单曲任务**
 * （合成 sheet key = `sheet:{source}:single:{stableKey}`），进度、取消、重试、失败统计
 * 与「下载管理」页的任务列表统一可见；下载本身仍复用同一套 SAF 写入 + 内嵌封面/歌词 + 离线索引。
 *
 * 这里只做前置校验并交任务：本地曲 / 未选目录 / 无写权限 / 仅 Wi-Fi 不满足 / 已在下载目录 /
 * 原始信息缺失，都给出明确结果让界面弹对应提示。
 */
object SongDownloader {

    sealed interface Result {
        data object Started : Result
        data object AlreadySaved : Result
        data object NotOnline : Result
        data object NoDirectory : Result
        data object NoPermission : Result
        data object NoWifi : Result
        data object NoSource : Result
        data object Failed : Result
    }

    suspend fun download(context: Context, song: Song): Result = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        if (!song.isOnline) return@withContext Result.NotOnline

        val prefs = Prefs(app)
        val treeUri = prefs.onlineSaveDirectoryUri
        if (treeUri.isBlank()) return@withContext Result.NoDirectory
        val hasPermission = app.contentResolver.persistedUriPermissions.any {
            it.uri.toString() == treeUri && it.isWritePermission
        }
        if (!hasPermission) return@withContext Result.NoPermission
        if (DownloadedIndex.isDownloaded(app, song.stableKey)) return@withContext Result.AlreadySaved

        val wifiOnly = prefs.onlinePlaylistDownloadWifiOnly
        if (wifiOnly && !NetworkPolicy.isWifiConnected(app)) return@withContext Result.NoWifi

        val track = OnlineLibrary(app).trackOf(song.stableKey) ?: return@withContext Result.NoSource
        val sheet = OnlineSonglists.Sheet(
            source = track.sourceId,
            id = "single:${track.stableKey}",
            name = track.title,
            total = 1,
        )
        PlaylistDownloadManager.start(
            context = app,
            sheet = sheet,
            tracks = listOf(track),
            treeUri = treeUri,
            wifiOnly = wifiOnly,
            quality = Quality.of(prefs.onlineQuality),
        )
        if (PlaylistDownloadManager.taskOf(sheet.key)?.state == PlaylistDownloadManager.State.RUNNING) {
            Result.Started
        } else {
            Result.Failed
        }
    }
}
