package com.luckylearning.windtone.playback

import android.content.Context
import android.net.Uri
import android.util.Log
import com.luckylearning.windtone.data.DownloadedIndex
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.online.OnlineResolver
import com.luckylearning.windtone.data.online.OnlineTrackStore
import com.luckylearning.windtone.data.online.source.Quality
import com.luckylearning.windtone.data.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 播放页「下载当前歌曲」的薄封装（v1.3.76）。
 *
 * 整单下载走 [PlaylistDownloadManager]，边播边存走 [OnlineSongSaver.enqueue]；
 * 播放页此前两条都够不着——用户想把手上正在听的这一首存下来，只能退回在线歌单详情
 * 整单下载。这里补一个单曲显式下载入口，复用同一套 SAF 写入 + 内嵌封面/歌词 + 离线索引，
 * 因此下载完成后「边播边存 / 下载目录」列表、曲库顶栏统计与 [DownloadsBus] 刷新都照常生效。
 *
 * 直链来源：当前播放曲的 [Song.uri] 已是 `http(s)://...#stableKey` 的解析后地址（见
 * `LibraryBrowser.resolveOne`）；若拿到的仍是曲库占位地址，则回退到 [OnlineResolver.resolveKey]
 * 现解析一次。两条路最终都交给 [OnlineSongSaver.saveForDownload]，它负责写目录、写索引、
 * 内嵌封面与歌词并通知 [DownloadsBus]——本类不重复这些事。
 */
object SongDownloader {

    private const val TAG = "SongDownloader"

    /** 下载结果：给界面弹提示用，纯文本由调用方 stringResource / 直接展示 */
    sealed interface Result {
        data object Saved : Result
        data object AlreadySaved : Result
        data object NotOnline : Result
        data object NoDirectory : Result
        data object NoPermission : Result
        data object NoSource : Result
        data object Failed : Result
    }

    /**
     * 下载一首在线曲到用户选的 SAF 目录。可在 IO 之外调用（内部切 Dispatchers.IO）。
     */
    suspend fun download(context: Context, song: Song): Result = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        if (!song.isOnline) return@withContext Result.NotOnline

        val treeUri = Prefs(app).onlineSaveDirectoryUri
        if (treeUri.isBlank()) return@withContext Result.NoDirectory
        val hasPermission = app.contentResolver.persistedUriPermissions.any {
            it.uri.toString() == treeUri && it.isWritePermission
        }
        if (!hasPermission) return@withContext Result.NoPermission

        // 已下载直接短路（saveForDownload 内也有，这里提前给「已在下载目录」提示）
        if (DownloadedIndex.isDownloaded(app, song.stableKey)) {
            return@withContext Result.AlreadySaved
        }

        val toSave = runCatchingCancellable { withDirectUrl(app, song) }.getOrNull()
            ?: return@withContext Result.NoSource

        val ok = runCatchingCancellable {
            OnlineSongSaver.saveForDownload(app, toSave, treeUri)
        }.getOrDefault(false).also {
            if (!it) Log.d(TAG, "单曲保存失败：${song.displayName}")
        }
        if (ok) Result.Saved else Result.Failed
    }

    /**
     * 得到一首 uri 为直链的 Song。
     *
     * 播放中拿到的 current 通常已是直链；从曲库点播但尚未解析、或 uri scheme 非 http 时，
     * 用 stableKey 现解析一次并补上 fragment（saveForDownload 里的 cache key 依赖它）。
     */
    private suspend fun withDirectUrl(context: Context, song: Song): Song? {
        val scheme = song.uri.scheme
        if (scheme.equals("http", true) || scheme.equals("https", true)) {
            val withKey = if (song.uri.fragment == song.stableKey) {
                song.uri
            } else {
                song.uri.buildUpon().fragment(song.stableKey).build()
            }
            return song.copy(uri = withKey)
        }
        val resolved = OnlineResolver.resolveKey(
            song.stableKey,
            OnlineTrackStore(context),
            preferred = Quality.of(Prefs(context).onlineQuality),
        ) ?: return null
        // 入库只写身份，直链现拼；与 LibraryBrowser.resolveOne 一致
        return song.copy(
            uri = Uri.parse(resolved.url).buildUpon().fragment(song.stableKey).build(),
        )
    }
}
