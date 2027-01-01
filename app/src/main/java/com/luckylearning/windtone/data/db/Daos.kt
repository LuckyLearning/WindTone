package com.luckylearning.windtone.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update

/**
 * Android API 24–30 内置 SQLite 的单条语句绑定参数上限为 999。
 * 所有 `IN (:...)` 批量查询统一按 900 分块，为同语句其余绑定参数留出余量。
 */
private const val SQLITE_MAX_BIND_PARAMS = 900

/** `id ↔ uri` 轻量映射行：扫描落库与队列持久化时用来批量换算，避免逐条查询。 */
data class IdUri(val id: Long, val uri: String)

/** 歌单关联行 + 曲目 uri 投影：在线列表识别只需要 uri，不必把整张 songs 表读进内存。 */
data class PlaylistSongUri(val playlistId: Long, val uri: String)

/**
 * 曲库四列元数据的轻量投影（v8）。
 *
 * 扫描落库前一次性取回，用来「只补空、不清值」：某些扫描路径（如 MediaStore 快扫）
 * 拿不到流派 / 年份，若直接整行覆盖，会把上一次深扫读到的标签抹成 null。
 * 旧实现靠 `putFromSongs` 只写非空字段规避了这个问题，搬进 Room 后必须显式保留。
 */
data class SongMeta(
    val uri: String,
    val genre: String?,
    val year: Int?,
    val albumArtist: String?,
    val discNumber: Int?,
)

/** 目录歌曲数统计行 */
data class FolderCount(val folderId: Long, val songCount: Int)

/** 播放统计概览（一条 SQL 出全部四项，替代原来的 4 次查询） */
data class StatsSummary(
    val listenedSongs: Int,
    val totalPlays: Long,
    val totalListenedMs: Long,
    val favorites: Int,
)

// ---------------------------------------------------------------- 曲库

@Dao
interface SongDao {

    /** 曲库里当前可用的歌（软删的行与被排除的行都不返回） */
    @Query("SELECT * FROM songs WHERE missingSince = 0 AND excluded = 0")
    suspend fun visible(): List<SongEntity>

    /**
     * 本地曲库当前可用的歌：与 [visible] 同口径，但排除 `ONLINE` 行。
     *
     * 本地音乐、目录/格式统计、扫描缓存和「整库播放」只应包含真实本地文件；
     * 在线曲目仍在 `songs` 表与索引里，供收藏、歌单、统计和队列恢复按主键读取。
     */
    @Query(
        "SELECT * FROM songs WHERE missingSince = 0 AND excluded = 0 " +
            "AND source IN ('MEDIA_STORE', 'FOLDER', 'FILE')",
    )
    suspend fun localVisible(): List<SongEntity>

    /** 全量（含软删 / 已排除），维护与自检用 */
    @Query("SELECT * FROM songs")
    suspend fun all(): List<SongEntity>

    /** 一次性取回 id ↔ uri 映射，供扫描落库与队列保存批量换算 */
    @Query("SELECT id, uri FROM songs")
    suspend fun allIdUri(): List<IdUri>

    /** 被用户主动「移出曲库」的 uri：扫描时据此跳过，让排除在重扫后依然生效 */
    @Query("SELECT uri FROM songs WHERE excluded = 1")
    suspend fun excludedUris(): List<String>

    /** 四列元数据投影（见 [SongMeta]）：扫描落库时用来保留上次扫描读到的标签 */
    @Query("SELECT uri, genre, year, albumArtist, discNumber FROM songs")
    suspend fun allMeta(): List<SongMeta>

    @Query("SELECT id FROM songs WHERE uri = :uri")
    suspend fun idOf(uri: String): Long?

    @Query("SELECT * FROM songs WHERE uri = :uri")
    suspend fun byUri(uri: String): SongEntity?

    /**
     * 按稳定键（uri）批量取行，供播放队列落盘时内存索引未命中的在线曲回表补主键。
     * 顺序不保证，调用方按自己的 mediaId 列表还原。
     */
    @Query("SELECT * FROM songs WHERE uri IN (:uris)")
    suspend fun byUrisChunk(uris: List<String>): List<SongEntity>

    /**
     * 按主键批量取行（一次 SQL），**不保证返回顺序**——顺序由调用方按自己的 id 列表还原。
     *
     * 车机浏览树用它一次取回一个歌单 / 一个虚拟歌单的全部曲目：
     * 逐首查（N+1）在这个场景下会随歌单长度线性变慢。
     * 软删与已排除的行照样过滤掉——它们不该出现在车机面板上。
     */
    @Query("SELECT * FROM songs WHERE id IN (:ids) AND missingSince = 0 AND excluded = 0")
    suspend fun byIdsChunk(ids: List<Long>): List<SongEntity>

    suspend fun byIds(ids: List<Long>): List<SongEntity> {
        if (ids.isEmpty()) return emptyList()
        if (ids.size <= SQLITE_MAX_BIND_PARAMS) return byIdsChunk(ids)
        return ids.chunked(SQLITE_MAX_BIND_PARAMS).flatMap { byIdsChunk(it) }
    }

    /**
     * 断点续播专用：软删行也取回。
     *
     * 开机自动扫描若在存储未就绪时把本地歌标成 missingSince，按可见口径回表会把
     * 上次队列滤空。排除（用户主动移出曲库）仍然丢掉。
     */
    @Query("SELECT * FROM songs WHERE id IN (:ids) AND excluded = 0")
    suspend fun byIdsForRestoreChunk(ids: List<Long>): List<SongEntity>

    suspend fun byIdsForRestore(ids: List<Long>): List<SongEntity> {
        if (ids.isEmpty()) return emptyList()
        if (ids.size <= SQLITE_MAX_BIND_PARAMS) return byIdsForRestoreChunk(ids)
        return ids.chunked(SQLITE_MAX_BIND_PARAMS).flatMap { byIdsForRestoreChunk(it) }
    }

    /**
     * 「最近添加」虚拟歌单：按入库时间倒序。
     * `dateAdded = 0` 视为未知，不进列表（与 App 内 recentlyAddedSongs 口径一致）。
     */
    @Query(
        "SELECT id FROM songs WHERE missingSince = 0 AND excluded = 0 AND dateAdded > 0 " +
            "ORDER BY dateAdded DESC LIMIT :limit",
    )
    suspend fun recentlyAddedIds(limit: Int): List<Long>

    @Insert
    suspend fun insert(row: SongEntity): Long

    /**
     * 批量插入并返回 rowid 列表（顺序与入参一致）。
     * 扫描落库时用它一次写入全部新歌，再按顺序回填 `Song.dbId`；
     * 旧实现逐条 `insert` 是 N 次独立 SQL + N 次协程调度。
     */
    @Insert
    suspend fun insertAll(rows: List<SongEntity>): List<Long>

    /** 按主键更新（落库时行已存在则走这里，ID 保持不变） */
    @Update
    suspend fun update(row: SongEntity)

    /** 批量更新：与 [insertAll] 配套，扫描落库两条批量 SQL 收口 */
    @Update
    suspend fun updateAll(rows: List<SongEntity>)

    /**
     * 只更新一行的 `lrcUri`（本地曲目匹配下载歌词后回写）。
     * 不走 [update] 整行覆盖：那条路会把用户的标签覆盖 / 同目录扫描时刚写入的其它列带回旧值。
     */
    @Query("UPDATE songs SET lrcUri = :lrcUri WHERE id = :id")
    suspend fun updateLrcUri(id: Long, lrcUri: String?)

    /**
     * 本轮扫描没有见到的歌：置为「暂不可见」而不是删除。
     * 收藏 / 歌单 / 播放统计因此全部保留，文件回来后自动恢复。
     * 已被用户排除（[SongEntity.excluded]）的行跳过——否则它们会被误标成「文件不见了」。
     *
     * ⚠️ **只处理本地三种来源**。在线音源行（`source = 'ONLINE'`）的 `lastSeenAt` 恒为 0，
     * 一旦被这条 SQL 扫到就会被标成「文件不见了」→ 随后 `deleteMissing()` 连歌带收藏
     * 一起级联删掉。这不是理论风险：在线歌不在任何扫描结果里，所以「没见到」永远成立。
     * 加 `source IN (...)` 是本功能与既有扫描语义之间唯一的隔离点，改动前先读
     * `docs/archive/规划-在线音乐与音源接入.md` §4.3。
     */
    @Query(
        "UPDATE songs SET missingSince = :now WHERE missingSince = 0 AND excluded = 0 " +
            "AND lastSeenAt < :scanStart AND source IN ('MEDIA_STORE', 'FOLDER', 'FILE')",
    )
    suspend fun markMissing(scanStart: Long, now: Long): Int

    /** 在线音源的曲目（不在扫描结果里，扫描落库后要单独并回内存曲库，见 LibraryCore） */
    @Query("SELECT * FROM songs WHERE source = 'ONLINE' AND missingSince = 0 AND excluded = 0")
    suspend fun onlineVisible(): List<SongEntity>

    /** 在线曲目的稳定键清单（清理 `online_tracks.json` 时用来算「还活着」的集合） */
    @Query("SELECT uri FROM songs WHERE source = 'ONLINE'")
    suspend fun onlineUris(): List<String>

    /** 用户主动「移出曲库 / 放回曲库」（批量，多选态与重复清理共用） */
    @Query("UPDATE songs SET excluded = :excluded WHERE id IN (:ids)")
    suspend fun setExcludedChunk(ids: List<Long>, excluded: Boolean)

    @Transaction
    suspend fun setExcluded(ids: List<Long>, excluded: Boolean) {
        if (ids.isEmpty()) return
        ids.chunked(SQLITE_MAX_BIND_PARAMS).forEach { setExcludedChunk(it, excluded) }
    }

    @Query("DELETE FROM songs WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM songs WHERE id IN (:ids)")
    suspend fun deleteByIdsChunk(ids: List<Long>)

    @Transaction
    suspend fun deleteByIds(ids: List<Long>) {
        if (ids.isEmpty()) return
        ids.chunked(SQLITE_MAX_BIND_PARAMS).forEach { deleteByIdsChunk(it) }
    }

    @Query("DELETE FROM songs WHERE missingSince > 0")
    suspend fun deleteMissing(): Int

    @Query(
        "DELETE FROM songs WHERE source IN ('MEDIA_STORE', 'FOLDER', 'FILE') " +
            "AND id NOT IN (SELECT songId FROM song_state) " +
            "AND id NOT IN (SELECT songId FROM playlist_songs) " +
            "AND id NOT IN (SELECT songId FROM queue_songs)",
    )
    suspend fun deleteUnreferencedLocalSongs()

    @Query(
        "UPDATE songs SET missingSince = :now, excluded = 0, folderId = NULL " +
            "WHERE source IN ('MEDIA_STORE', 'FOLDER', 'FILE')",
    )
    suspend fun hideReferencedLocalSongsForReset(now: Long)

    @Transaction
    suspend fun resetLocalPreservingUserData(now: Long = System.currentTimeMillis()) {
        deleteUnreferencedLocalSongs()
        hideReferencedLocalSongsForReset(now.coerceAtLeast(1L))
    }

    @Query("DELETE FROM songs")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM songs WHERE missingSince = 0 AND excluded = 0")
    suspend fun countVisible(): Int

    @Query("SELECT COUNT(*) FROM songs WHERE missingSince > 0")
    suspend fun countMissing(): Int

    @Query("SELECT COUNT(*) FROM songs WHERE excluded = 1")
    suspend fun countExcluded(): Int

    @Query("SELECT folderId, COUNT(*) AS songCount FROM songs WHERE missingSince = 0 AND excluded = 0 AND folderId IS NOT NULL GROUP BY folderId")
    suspend fun countsByFolder(): List<FolderCount>
}

// ---------------------------------------------------------------- 导入目录

@Dao
interface FolderDao {

    @Query("SELECT * FROM folders ORDER BY sort ASC, addedAt ASC")
    suspend fun all(): List<FolderEntity>

    @Query("SELECT * FROM folders WHERE docId = :docId")
    suspend fun byDocId(docId: String): FolderEntity?

    @Query("SELECT COALESCE(MAX(sort), -1) FROM folders")
    suspend fun maxSort(): Int

    @Insert
    suspend fun insert(folder: FolderEntity): Long

    @Update
    suspend fun update(folder: FolderEntity)

    @Query("UPDATE folders SET songCount = :count WHERE id = :id")
    suspend fun setSongCount(id: Long, count: Int)

    /** 排除 / 取消排除某目录（扫描时跳过它，但保留已导入的歌） */
    @Query("UPDATE folders SET excluded = :excluded WHERE docId = :docId")
    suspend fun setExcluded(docId: String, excluded: Boolean)

    @Query("DELETE FROM folders WHERE docId IN (:docIds)")
    suspend fun deleteByDocIdsChunk(docIds: List<String>)

    @Transaction
    suspend fun deleteByDocIds(docIds: List<String>) {
        if (docIds.isEmpty()) return
        docIds.chunked(SQLITE_MAX_BIND_PARAMS).forEach { deleteByDocIdsChunk(it) }
    }

    @Query("DELETE FROM folders")
    suspend fun clear()
}

// ---------------------------------------------------------------- 每曲本地状态

@Dao
interface SongStateDao {

    @Query("SELECT * FROM song_state")
    suspend fun all(): List<SongStateEntity>

    @Query("SELECT * FROM song_state WHERE songId = :songId")
    suspend fun bySongId(songId: Long): SongStateEntity?

    @Query("SELECT lyricOffsetMs FROM song_state WHERE songId = :songId")
    suspend fun lyricOffsetOf(songId: Long): Int?

    @Query("SELECT favorite FROM song_state WHERE songId = :songId")
    suspend fun favoriteOf(songId: Long): Boolean?

    @Query("SELECT songId FROM song_state WHERE favorite = 1")
    suspend fun favoriteIds(): List<Long>

    /**
     * 全部已收藏曲目的稳定键（`songs.uri`），供界面红心 / 迷你条收藏态使用。
     *
     * 必须走 `song_state ⨝ songs` 而不是只在内存曲库里筛：在线曲、云盘曲与本地曲共用
     * 同一份收藏表，而内存曲库只装本地扫描结果 —— 之前在启动重扫后，在线收藏的
     * 红心会全部变回空心，迷你条也点不亮。「我的收藏」页与曲库虚拟歌单共用同一口径：
     * 已移出曲库（excluded）或文件丢失（missingSince != 0）的不算。
     */
    @Query(
        "SELECT s.uri FROM song_state st INNER JOIN songs s ON s.id = st.songId " +
            "WHERE st.favorite = 1 AND s.excluded = 0 AND s.missingSince = 0"
    )
    suspend fun favoriteStableKeys(): List<String>

    // ------------------------------------------------------------
    // 车机浏览树（`playback/LibraryBrowser.kt`）用的有序 id 列表。
    //
    // 三个虚拟歌单在 App 内的口径是「内存里排好序再取前 100」，
    // 车机面板没有那份内存索引，因此这里把排序下沉到 SQL（走 favorite /
    // lastPlayedAt 上的索引），语义与 `ui/library/PlaylistStore.kt` 保持一致。
    // ------------------------------------------------------------

    /** 「我的收藏」：最近听过的排前面（与 App 内虚拟歌单一一致） */
    @Query("SELECT songId FROM song_state WHERE favorite = 1 ORDER BY lastPlayedAt DESC")
    suspend fun favoriteIdsByRecent(): List<Long>

    /** 「最近播放」：按最后播放时间倒序 */
    @Query("SELECT songId FROM song_state WHERE lastPlayedAt > 0 ORDER BY lastPlayedAt DESC LIMIT :limit")
    suspend fun recentIds(limit: Int): List<Long>


    /** 「最常播放」：按播放次数倒序 */
    @Query("SELECT songId FROM song_state WHERE playCount > 0 ORDER BY playCount DESC LIMIT :limit")
    suspend fun mostPlayedIds(limit: Int): List<Long>

    /** 按歌曲主键批量取状态行（车机浏览树合并标签覆盖用） */
    @Query("SELECT * FROM song_state WHERE songId IN (:songIds)")
    suspend fun bySongIdsChunk(songIds: List<Long>): List<SongStateEntity>

    suspend fun bySongIds(songIds: List<Long>): List<SongStateEntity> {
        if (songIds.isEmpty()) return emptyList()
        if (songIds.size <= SQLITE_MAX_BIND_PARAMS) return bySongIdsChunk(songIds)
        return songIds.chunked(SQLITE_MAX_BIND_PARAMS).flatMap { bySongIdsChunk(it) }
    }

    /**
     * 确保行存在。
     * 历史 bug：早先只有 UPDATE 没有 INSERT，未收藏过的歌永远写不进统计表。
     * 这里显式列出全部列，不依赖 DDL 默认值。
     */
    @Query(
        "INSERT OR IGNORE INTO song_state " +
            "(songId, favorite, playCount, lastPlayedAt, playedMs, lyricOffsetMs, updatedAt) " +
            "VALUES (:songId, 0, 0, 0, 0, 0, :now)"
    )
    suspend fun ensure(songId: Long, now: Long)

    @Query("UPDATE song_state SET playCount = playCount + 1, lastPlayedAt = :now, updatedAt = :now WHERE songId = :songId")
    suspend fun bump(songId: Long, now: Long)

    @Query("UPDATE song_state SET playedMs = playedMs + :delta, updatedAt = :now WHERE songId = :songId")
    suspend fun addPlayedMs(songId: Long, delta: Long, now: Long)

    @Query("UPDATE song_state SET favorite = :fav, updatedAt = :now WHERE songId = :songId")
    suspend fun setFavorite(songId: Long, fav: Boolean, now: Long)

    @Query("UPDATE song_state SET lyricOffsetMs = :offsetMs, updatedAt = :now WHERE songId = :songId")
    suspend fun setLyricOffset(songId: Long, offsetMs: Int, now: Long)

    @Query(
        "UPDATE song_state SET overrideTitle = :title, overrideArtist = :artist, " +
            "overrideAlbum = :album, updatedAt = :now WHERE songId = :songId"
    )
    suspend fun setOverride(songId: Long, title: String?, artist: String?, album: String?, now: Long)

    @Query("UPDATE song_state SET overrideTitle = NULL, overrideArtist = NULL, overrideAlbum = NULL WHERE songId = :songId")
    suspend fun clearOverride(songId: Long)

    /** 清空播放次数与收听时长，但保留收藏与标签编辑 */
    @Query("UPDATE song_state SET playCount = 0, lastPlayedAt = 0, playedMs = 0")
    suspend fun resetStats()

    /** 一条 SQL 取得统计概览四项 */
    @Query(
        "SELECT " +
            "(SELECT COUNT(*) FROM song_state WHERE playCount > 0) AS listenedSongs, " +
            "(SELECT COALESCE(SUM(playCount), 0) FROM song_state) AS totalPlays, " +
            "(SELECT COALESCE(SUM(playedMs), 0) FROM song_state) AS totalListenedMs, " +
            "(SELECT COUNT(*) FROM song_state WHERE favorite = 1) AS favorites"
    )
    suspend fun summary(): StatsSummary

    @Query("DELETE FROM song_state WHERE songId = :songId")
    suspend fun delete(songId: Long)

    /** 清空所有用户状态（维护用；危险操作，调用方必须二次确认） */
    @Query("DELETE FROM song_state")
    suspend fun resetAll()
}

// ---------------------------------------------------------------- 歌单

@Dao
interface PlaylistDao {

    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    suspend fun all(): List<PlaylistEntity>

    @Query("SELECT * FROM playlists WHERE id = :id")
    suspend fun byId(id: Long): PlaylistEntity?

    @Insert
    suspend fun insert(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query(
        "UPDATE playlists SET description = :description, tags = :tags, " +
            "folder = :folder, coverUri = :coverUri WHERE id = :id"
    )
    suspend fun updateMetadata(id: Long, description: String, tags: String, folder: String, coverUri: String)

    @Query("UPDATE playlists SET coverUri = :coverUri WHERE id = :id")
    suspend fun setCover(id: Long, coverUri: String)

    @Query("UPDATE playlists SET pinnedAt = :pinnedAt WHERE id = :id")
    suspend fun setPinned(id: Long, pinnedAt: Long)

    @Query("UPDATE playlists SET folder = :folder WHERE id IN (:ids)")
    suspend fun setFolderChunk(ids: List<Long>, folder: String)

    @Transaction
    suspend fun setFolder(ids: List<Long>, folder: String) {
        if (ids.isEmpty()) return
        ids.chunked(SQLITE_MAX_BIND_PARAMS).forEach { setFolderChunk(it, folder) }
    }

    @Query("UPDATE playlists SET lastSyncAt = :at WHERE id = :id")
    suspend fun touchSync(id: Long, at: Long)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun delete(id: Long)

    /**
     * 一次性取回所有歌单的关联行（单条 SQL + 内存分组）。
     * 原实现对每个歌单单独查一次（N+1），这里保持 O(1) 查询。
     */
    @Query("SELECT * FROM playlist_songs ORDER BY playlistId ASC, position ASC")
    suspend fun allSongs(): List<PlaylistSongEntity>

    /**
     * 所有歌单关联行对应的曲目 uri（SQL JOIN 后只投影两列）。
     * 在线列表识别 / 来源认领只需要 uri，不再扫描整张 songs 表换 id→uri。
     */
    @Query(
        "SELECT ps.playlistId AS playlistId, s.uri AS uri FROM playlist_songs ps " +
            "INNER JOIN songs s ON s.id = ps.songId"
    )
    suspend fun allSongUris(): List<PlaylistSongUri>

    /** 指定歌单的 uri 投影：来源认领先按名称筛出候选歌单，只查这几条。 */
    @Query(
        "SELECT ps.playlistId AS playlistId, s.uri AS uri FROM playlist_songs ps " +
            "INNER JOIN songs s ON s.id = ps.songId WHERE ps.playlistId IN (:playlistIds)"
    )
    suspend fun songUrisOfPlaylistsChunk(playlistIds: List<Long>): List<PlaylistSongUri>

    suspend fun songUrisOfPlaylists(playlistIds: List<Long>): List<PlaylistSongUri> {
        if (playlistIds.isEmpty()) return emptyList()
        if (playlistIds.size <= SQLITE_MAX_BIND_PARAMS) return songUrisOfPlaylistsChunk(playlistIds)
        return playlistIds.chunked(SQLITE_MAX_BIND_PARAMS).flatMap { songUrisOfPlaylistsChunk(it) }
    }

    @Query("SELECT * FROM playlist_songs WHERE playlistId = :id ORDER BY position ASC")
    suspend fun songsOf(id: Long): List<PlaylistSongEntity>

    /**
     * 某首歌被收进了哪些歌单（播放页「歌曲信息」页用）。
     *
     * 只查**用户歌单**：收藏 / 最近播放这类虚拟歌单没有 playlist 行，由调用方
     * 按 `favorite` 状态与内存索引另行判断，不要把虚拟口径塞进 SQL。
     */
    @Query(
        "SELECT p.* FROM playlists p INNER JOIN playlist_songs ps ON p.id = ps.playlistId " +
            "WHERE ps.songId = :songId ORDER BY p.createdAt DESC"
    )
    suspend fun playlistsContaining(songId: Long): List<PlaylistEntity>

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_songs WHERE playlistId = :id")
    suspend fun maxPosition(id: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSong(row: PlaylistSongEntity)

    /**
     * 把还没在歌单里的曲目追加到末尾，一次事务里重新读最大 position。
     *
     * 两条保存同时跑时，如果各自先读 MAX(position) 再插入，会得到同一个 position。
     * 主键是 (playlistId, songId)，两首不同的歌都留得下来，但按 position 排序时顺序会来回变。
     */
    @Transaction
    suspend fun appendIfAbsent(playlistId: Long, rows: List<PlaylistSongEntity>) {
        if (rows.isEmpty()) return
        val existing = songsOf(playlistId).mapTo(mutableSetOf()) { it.songId }
        var pos = maxPosition(playlistId) + 1
        for (row in rows) {
            if (!existing.add(row.songId)) continue
            insertSong(
                PlaylistSongEntity(
                    playlistId = playlistId,
                    songId = row.songId,
                    position = pos++,
                    addedAt = row.addedAt,
                ),
            )
        }
    }

    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun removeSong(playlistId: Long, songId: Long)

    /**
     * 这首歌是否已在该歌单里。
     *
     * 「加入列表」以前直接 `insertSong`（REPLACE）：同一首重复加入会把它的
     * `position` 覆盖成末尾，歌单顺序被悄悄打乱，而提示仍然说「已加入」。
     * 先查一次再决定是插入还是只提示，代价是一条主键索引查询。
     */
    @Query("SELECT COUNT(*) FROM playlist_songs WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun countSong(playlistId: Long, songId: Long): Int

    /** 一次移除多首（歌单去重 / 批量移除用） */
    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId AND songId IN (:songIds)")
    suspend fun removeSongsChunk(playlistId: Long, songIds: List<Long>)

    @Transaction
    suspend fun removeSongs(playlistId: Long, songIds: List<Long>) {
        if (songIds.isEmpty()) return
        songIds.chunked(SQLITE_MAX_BIND_PARAMS).forEach { removeSongsChunk(playlistId, it) }
    }

    @Query("UPDATE playlist_songs SET position = :position WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun setPosition(playlistId: Long, songId: Long, position: Int)

    /**
     * 按给定顺序重排歌单（拖动排序落盘）。
     *
     * 一次事务里逐行 UPDATE position：歌单是几十到几百首的量级，
     * 逐行写的开销远小于「清空重插」——后者会连带丢掉 addedAt，
     * 且中途失败会把歌单留在空表状态。
     */
    @Transaction
    suspend fun reorder(playlistId: Long, orderedSongIds: List<Long>) {
        orderedSongIds.forEachIndexed { i, songId -> setPosition(playlistId, songId, i) }
    }

    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId")
    suspend fun deleteSongsOf(playlistId: Long)

    @Transaction
    suspend fun deletePlaylist(id: Long) {
        deleteSongsOf(id)
        delete(id)
    }

    /** 清空全部歌单（维护用） */
    @Query("DELETE FROM playlist_songs")
    suspend fun clearAllSongs()

    @Query("DELETE FROM playlists")
    suspend fun clearAllPlaylists()

    @Transaction
    suspend fun clearAll() {
        clearAllSongs()
        clearAllPlaylists()
    }
}

// ---------------------------------------------------------------- 平台订阅

/** 「这首歌在哪些订阅歌单里」的投影：只取跳转与展示需要的几列（key 是 SQL 关键字，改名 subscriptionKey）。 */
data class SubscriptionTrackRef(
    val subscriptionKey: String,
    val name: String,
    val source: String,
    val sheetId: String,
    /** 订阅时存下的歌单封面：跳去详情页时先拿它顶着，详情接口没给封面也不至于变占位 */
    val cover: String = "",
)

@Dao
interface SubscriptionDao {

    @Query("SELECT * FROM subscriptions ORDER BY pinnedAt DESC, addedAt DESC")
    suspend fun all(): List<SubscriptionEntity>

    /**
     * 歌曲信息页「所在列表」里在线那一支：当前在线曲落在了哪些订阅歌单的快照里。
     * 按订阅列表同一顺序（置顶在前、新订阅在前）返回，点击可跳去该歌单详情。
     */
    @Query(
        "SELECT s.key AS subscriptionKey, s.name AS name, s.source AS source, s.sheetId AS sheetId, s.cover AS cover " +
            "FROM subscriptions s INNER JOIN subscription_tracks t ON t.subscriptionKey = s.key " +
            "WHERE t.stableKey = :stableKey ORDER BY s.pinnedAt DESC, s.addedAt DESC"
    )
    suspend fun subscriptionsContaining(stableKey: String): List<SubscriptionTrackRef>

    @Query("SELECT * FROM subscriptions WHERE key = :key")
    suspend fun byKey(key: String): SubscriptionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(row: SubscriptionEntity)

    @Query("DELETE FROM subscriptions WHERE key = :key")
    suspend fun delete(key: String)

    @Query("UPDATE subscriptions SET pinnedAt = :pinnedAt WHERE key = :key")
    suspend fun setPinned(key: String, pinnedAt: Long)

    @Query("UPDATE subscriptions SET name = :name, cover = :cover, author = :author, playCount = :playCount, total = :total, desc = :desc WHERE key = :key")
    suspend fun updateMeta(key: String, name: String, cover: String, author: String, playCount: String, total: Int, desc: String)

    @Query("UPDATE subscriptions SET lastCheckedAt = :at, lastAdded = :added, lastRemoved = :removed, syncedOnce = 1 WHERE key = :key")
    suspend fun markChecked(key: String, at: Long, added: Int, removed: Int)

    @Query("UPDATE subscriptions SET lastSyncAt = :at, lastAdded = 0, lastRemoved = 0, syncedOnce = 1 WHERE key = :key")
    suspend fun markApplied(key: String, at: Long)

    @Query("SELECT * FROM subscription_tracks WHERE subscriptionKey = :key ORDER BY position ASC")
    suspend fun tracksOf(key: String): List<SubscriptionTrackEntity>

    @Query("DELETE FROM subscription_tracks WHERE subscriptionKey = :key")
    suspend fun deleteTracksOf(key: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTracks(rows: List<SubscriptionTrackEntity>)

    @Transaction
    suspend fun replaceTracks(key: String, rows: List<SubscriptionTrackEntity>) {
        deleteTracksOf(key)
        if (rows.isNotEmpty()) insertTracks(rows)
    }
}

// ---------------------------------------------------------------- 播放队列与播放态

@Dao
interface QueueDao {

    @Query("SELECT * FROM queue_songs ORDER BY position ASC")
    suspend fun all(): List<QueueSongEntity>

    @Query("SELECT songId FROM queue_songs ORDER BY position ASC")
    suspend fun songIds(): List<Long>

    @Insert
    suspend fun insertAll(rows: List<QueueSongEntity>)

    @Query("DELETE FROM queue_songs")
    suspend fun clear()

    /** 以当前队列为准整体重写（几百行，事务开销可忽略） */
    @Transaction
    suspend fun replaceAll(rows: List<QueueSongEntity>) {
        clear()
        insertAll(rows)
    }
}

@Dao
interface PlayerStateDao {

    @Query("SELECT * FROM player_state WHERE id = 1")
    suspend fun get(): PlayerStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(state: PlayerStateEntity)

    /** 只推进播放进度（进度计时器每几秒调一次，不动队列与模式） */
    @Query("UPDATE player_state SET positionMs = :positionMs, updatedAt = :now WHERE id = 1")
    suspend fun updatePosition(positionMs: Long, now: Long)

    @Query("DELETE FROM player_state")
    suspend fun clear()
}

// ---------------------------------------------------------------- 搜索历史

@Dao
interface SearchHistoryDao {

    @Query("SELECT query FROM search_history ORDER BY usedAt DESC, rowid DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<String>

    /** 当前库内最大 usedAt；记录新搜索时用来保证时间戳严格递增（同一毫秒连点时排序不飘） */
    @Query("SELECT COALESCE(MAX(usedAt), 0) FROM search_history")
    suspend fun maxUsedAt(): Long

    @Query("INSERT OR IGNORE INTO search_history (query, usedAt, hits) VALUES (:query, :usedAt, 0)")
    suspend fun insertIfAbsent(query: String, usedAt: Long)

    @Query("UPDATE search_history SET usedAt = :usedAt, hits = hits + 1 WHERE query = :query")
    suspend fun bumpQuery(query: String, usedAt: Long)

    /**
     * 记录一次搜索。
     *
     * 不用 `INSERT ... ON CONFLICT DO UPDATE`：Android 各版本的 SQLite 对内联 upsert 支持不一
     * （老系统不认识），拆成「插入忽略 + 更新」两步在事务里等价且处处可用。
     */
    @Transaction
    suspend fun add(query: String, usedAt: Long) {
        insertIfAbsent(query, usedAt)
        bumpQuery(query, usedAt)
    }

    /** 删除单条（搜索页历史项右侧的 ×） */
    @Query("DELETE FROM search_history WHERE query = :query")
    suspend fun delete(query: String)

    /** 历史只保留最近若干条 */
    @Query("DELETE FROM search_history WHERE query NOT IN (SELECT query FROM search_history ORDER BY usedAt DESC LIMIT :keep)")
    suspend fun trim(keep: Int)

    @Query("DELETE FROM search_history")
    suspend fun clear()
}

// ---------------------------------------------------------------- 收听日志

@Dao
interface ListenLogDao {

    /** 取回从某个小时起的全部桶（升序），收听报告据此聚合出日曲线与时段分布 */
    @Query("SELECT * FROM listen_log WHERE hourEpoch >= :fromHour ORDER BY hourEpoch ASC")
    suspend fun since(fromHour: Long): List<ListenLogEntity>

    /** 取回某音源从某个小时起的桶（升序），用于报告的分类型查看 */
    @Query("SELECT * FROM listen_log WHERE hourEpoch >= :fromHour AND source = :source ORDER BY hourEpoch ASC")
    suspend fun sinceBySource(fromHour: Long, source: String): List<ListenLogEntity>

    /** 该小时该音源是否已有桶（没有则先建一个空的，避免 UPDATE 匹配不到行） */
    @Query("INSERT OR IGNORE INTO listen_log (hourEpoch, source, ms) VALUES (:hour, :source, 0)")
    suspend fun ensureHour(hour: Long, source: String)

    @Query("UPDATE listen_log SET ms = ms + :delta WHERE hourEpoch = :hour AND source = :source")
    suspend fun addMs(hour: Long, source: String, delta: Long)

    /**
     * 累加一段收听到当前小时桶。
     *
     * 不用内联 upsert：Android 各版本 SQLite 对 `ON CONFLICT DO UPDATE` 支持不一，
     * 「插入忽略 + 更新」两步在事务里等价且处处可用（与搜索历史同口径）。
     */
    @Transaction
    suspend fun add(hour: Long, source: String, delta: Long) {
        if (delta <= 0L) return
        ensureHour(hour, source)
        addMs(hour, source, delta)
    }

    @Query("DELETE FROM listen_log WHERE hourEpoch < :beforeHour")
    suspend fun prune(beforeHour: Long): Int

    @Query("DELETE FROM listen_log")
    suspend fun clear()
}

// ---------------------------------------------------------------- 不喜欢（负向偏好）

@Dao
interface DislikedSongDao {

    /**
     * 精确存在性查询：同时使用规范化歌名和歌手两个字段，走复合主键唯一索引。
     * 禁止先按歌名查多条再在内存里过滤歌手。
     */
    @Query(
        "SELECT EXISTS(SELECT 1 FROM disliked_songs " +
            "WHERE normalizedTitle = :title AND normalizedArtist = :artist)",
    )
    suspend fun isDisliked(title: String, artist: String): Boolean

    /** 管理列表数据库侧分页：按标记时间倒序，同毫秒以身份字段稳定排序。 */
    @Query(
        "SELECT * FROM disliked_songs " +
            "ORDER BY dislikedAt DESC, normalizedTitle ASC, normalizedArtist ASC " +
            "LIMIT :limit OFFSET :offset",
    )
    suspend fun page(limit: Int, offset: Int): List<DislikedSongEntity>

    @Query("SELECT COUNT(*) FROM disliked_songs")
    suspend fun count(): Int

    /** 标记 / 更新时间：复合主键保证同一组合只有一条记录。 */
    @Query(
        "INSERT OR REPLACE INTO disliked_songs " +
            "(normalizedTitle, normalizedArtist, displayTitle, displayArtist, dislikedAt) " +
            "VALUES (:title, :artist, :displayTitle, :displayArtist, :dislikedAt)",
    )
    suspend fun mark(
        title: String,
        artist: String,
        displayTitle: String,
        displayArtist: String,
        dislikedAt: Long,
    )

    /** 取消 / 恢复：只删除对应组合键，不影响收藏、歌单、统计或文件。 */
    @Query("DELETE FROM disliked_songs WHERE normalizedTitle = :title AND normalizedArtist = :artist")
    suspend fun unmark(title: String, artist: String)

    @Query("DELETE FROM disliked_songs")
    suspend fun clear()
}
