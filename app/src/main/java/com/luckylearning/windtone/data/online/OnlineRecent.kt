package com.luckylearning.windtone.data.online

import android.content.Context
import com.luckylearning.windtone.data.db.MusicDb
import com.luckylearning.windtone.data.db.toSong
import com.luckylearning.windtone.data.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 「最近播放」的统一读取口（本地曲 + 在线曲同一份）。
 *
 * 融合前本地与在线各查一遍、按 `songs.source` 互相隔离，用户要在两个入口里找两遍。
 * 现在直接读 `song_state.lastPlayedAt` 倒序，来源只是曲目的属性，不再切分列表。
 *
 * 不加表、不加列：`song_state` 本来就给每首歌记了播放时间，
 * 这里只把「被移出曲库 / 文件丢失」的行挡掉，跟 App 内其他列表口径一致。
 */
object OnlineRecent {

    const val LIMIT = 100

    suspend fun songs(context: Context, limit: Int = LIMIT): List<Song> = withContext(Dispatchers.IO) {
        val db = MusicDb.get(context)
        val ids = db.songStateDao().recentIds(limit)
        if (ids.isEmpty()) return@withContext emptyList()
        val rows = db.songDao().byIds(ids).associateBy { it.id }
        val states = db.songStateDao().bySongIds(ids).associateBy { it.songId }
        // 按查询返回的时间序还原，不能直接按 id 排
        ids.mapNotNull { id ->
            rows[id]?.takeIf { !it.excluded && it.missingSince == 0L }?.toSong(states[id])
        }
    }
}
