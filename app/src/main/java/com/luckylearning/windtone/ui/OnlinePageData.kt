package com.luckylearning.windtone.ui

import com.luckylearning.windtone.data.db.MusicDb
import com.luckylearning.windtone.data.db.SongEntity
import com.luckylearning.windtone.data.db.SongStateEntity
import com.luckylearning.windtone.data.db.toSong
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.online.OnlineLibrary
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
