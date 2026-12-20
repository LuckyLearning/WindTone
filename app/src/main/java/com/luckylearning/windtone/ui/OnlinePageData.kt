package com.luckylearning.windtone.ui

import android.content.Context
import com.luckylearning.windtone.data.db.MusicDb
import com.luckylearning.windtone.data.db.SongEntity
import com.luckylearning.windtone.data.db.SongStateEntity
import com.luckylearning.windtone.data.db.toSong
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.online.OnlineKeys
import com.luckylearning.windtone.data.online.OnlineLibrary
import com.luckylearning.windtone.data.online.OnlineTrackStore
import com.luckylearning.windtone.data.online.source.OnlineTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 「我的收藏」的曲目：红心写的是本地 `song_state.favorite`，与本地模式的收藏夹是同一份数据。
 *
 * 洛雪模式下的在线曲同样入库（[OnlineLibrary.upsert]），所以这里不需要按来源过滤 ——
 * 在线曲与本地曲都该出现在同一份收藏里，用户视角只有一个「我的收藏」。
 *
 * 过滤放在 Kotlin 而不是 SQL：用户把歌移出曲库（`excluded`）或文件已丢失
 * （`missingSince`）之后收藏标记还留着，但界面上不该出现、点进去也播不了。
 * App 内的收藏列表用内存曲库（天然不含这些行），这里要对齐同一口径。
 */
internal suspend fun loadFavorites(db: MusicDb): List<Song> = withContext(Dispatchers.IO) {
    val ids = db.songStateDao().favoriteIdsByRecent()
    if (ids.isEmpty()) return@withContext emptyList()
    val rows = db.songDao().byIds(ids).associateBy { it.id }
    val states = db.songStateDao().bySongIds(ids).associateBy { it.songId }
    favoriteSongsOf(ids, rows, states)
}

/**
 * 收藏 id → 曲目（纯函数，便于单测）。
 * 入参 [rows] 与 [states] 由调用方批量查好，顺序以 [ids] 为准。
 */
internal fun favoriteSongsOf(
    ids: List<Long>,
    rows: Map<Long, SongEntity>,
    states: Map<Long, SongStateEntity>,
): List<Song> = ids.mapNotNull { id ->
    val row = rows[id] ?: return@mapNotNull null
    if (row.excluded || row.missingSince != 0L) return@mapNotNull null
    row.toSong(states[id])
}

/** 曲库 / 虚拟列表的曲目 → 可下载的在线曲目；[skipped] 为有在线身份却缺关键信息而跳过的数量 */
internal data class DownloadResolve(
    val tracks: List<OnlineTrack>,
    val skipped: Int,
    /** 传入列表里在线曲目的总数（本地曲不计）；为 0 说明整份列表都是本地曲 */
    val onlineCount: Int = 0,
)

/**
 * 把「我的收藏 / 自建歌单」里的 [Song] 还原成下载面板要的 [OnlineTrack]。
 *
 * 本地曲目（无 `lx:` 身份）直接忽略，不计入 [skipped]；在线曲优先用入库时缓存的完整信息
 * （含取址所需的 raw），旧数据只有展示字段时仍按 sourceId + songId 尝试取址。
 * 自建歌单详情与「我的收藏」共用这一条解析路径，避免两处口径漂移。
 */
internal suspend fun resolveDownloadTracks(
    context: Context,
    songs: List<Song>,
): DownloadResolve = withContext(Dispatchers.IO) {
    val onlineSongs = songs.filter { it.isOnline || OnlineKeys.parse(it.stableKey) != null }
    if (onlineSongs.isEmpty()) return@withContext DownloadResolve(emptyList(), 0)
    val appContext = context.applicationContext
    val store = OnlineTrackStore(appContext)
    val resolved = onlineSongs.mapNotNull { song ->
        val parsed = OnlineKeys.parse(song.stableKey) ?: return@mapNotNull null
        val cached = runCatching { store.get(song.stableKey) }.getOrNull()
        if (cached != null && cached.raw.isNotBlank()) {
            cached
        } else {
            // 旧数据可能只留下展示字段：仍按基础信息尝试取址，避免整单直接消失
            OnlineTrack(
                sourceId = parsed.sourceId,
                songId = parsed.songId,
                title = song.title,
                artist = song.artist.orEmpty(),
                album = song.album,
                durationMs = song.durationMs,
            )
        }
    }
    DownloadResolve(resolved, onlineSongs.size - resolved.size, onlineSongs.size)
}
