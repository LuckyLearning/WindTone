package com.luckylearning.windtone.data.db

import android.net.Uri
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource

/**
 * `SongEntity` ↔ `Song` 映射。
 *
 * 约定：
 *  - [Song.dbId] 是数据库主键，UI 层不关心它，持久化边界才会用到；
 *  - [Song.stableKey]（= uri）保持不变，UI 的查找 / 列表 key / 播放媒体项 id 全部沿用它；
 *  - 本地标签覆盖在这里合并——调用方拿到的就是"最终该显示的样子"，
 *    不再像旧实现那样在每次装载曲库时另外查一遍覆盖表。
 */

/** 曲库行 → 领域模型；来源无法识别的行（历史脏数据）返回 null 由调用方丢弃 */
internal fun SongEntity.toSong(state: SongStateEntity? = null): Song? {
    val src = runCatching { SongSource.valueOf(source) }.getOrNull() ?: return null
    return Song(
        id = mediaStoreId,
        dbId = id,
        uri = Uri.parse(uri),
        title = state?.overrideTitle?.takeIf { it.isNotBlank() } ?: title,
        // override 为 null = 不覆盖；为空串 = 用户主动清空（展示成「未知」）
        artist = if (state?.overrideArtist != null) state.overrideArtist else artist,
        album = if (state?.overrideAlbum != null) state.overrideAlbum else album,
        albumId = albumId,
        durationMs = durationMs,
        sizeBytes = sizeBytes,
        mimeType = mimeType,
        displayName = displayName,
        path = path,
        folderPath = folderPath,
        source = src,
        trackNo = trackNo,
        genre = genre,
        year = year,
        albumArtist = albumArtist,
        discNumber = discNumber,
        lrcUri = lrcUri?.let { Uri.parse(it) },
        dateAdded = dateAdded,
    )
}

/**
 * 按 id 顺序把曲目还原成 [Song]，**内存优先、不足则用数据库行补查**。
 *
 * 抽成纯函数是因为这条合并口径最容易写错：从平台收进的在线曲已经 upsert 进 song 表，
 * 但未必装载进内存曲库（那份是本地扫描结果）。只按内存 Map 取会把它们全丢掉 ——
 * 歌单计数明明是 N 首，点进去却是空列表。这里对内存缺失的 id 用 [fromDb] 补上，
 * 并沿用曲库可见口径：软删 / 已移出曲库的行不展示。
 *
 * @param ids 关联行给出的曲目顺序（决定返回顺序）
 * @param memory 内存曲库，按 dbId 索引；带用户改过的标题 / 歌手
 * @param fromDb 内存缺失时按 id 补查到的数据库行
 * @param stateOf 读取每曲用户数据的回调（标签覆盖等）
 */
internal fun resolveSongsByIds(
    ids: List<Long>,
    memory: Map<Long, Song>,
    fromDb: Map<Long, SongEntity>,
    stateOf: (Long) -> SongStateEntity? = { null },
): List<Song> = ids.mapNotNull { id ->
    memory[id] ?: fromDb[id]
        ?.takeIf { !it.excluded && it.missingSince == 0L }
        ?.let { it.toSong(stateOf(id)) }
}

/**
 * 领域模型 → 曲库行。
 *
 * @param existingId 已存在的行主键（0 = 新行）。传入它才能**保住 ID 不变**，
 *   否则一旦被当成新行插入，指向它的收藏 / 歌单 / 队列会因为主键变化而失联。
 * @param folderId 所属导入目录（由 folderPath 匹配 folders.docId 得来）
 */
internal fun Song.toEntity(existingId: Long, folderId: Long?): SongEntity = SongEntity(
    id = existingId,
    uri = stableKey,
    source = source.name,
    title = title,
    artist = artist,
    album = album,
    albumId = albumId,
    durationMs = durationMs,
    sizeBytes = sizeBytes,
    mimeType = mimeType,
    displayName = displayName,
    path = path,
    folderId = folderId,
    folderPath = folderPath,
    mediaStoreId = id,
    trackNo = trackNo,
    genre = genre,
    year = year,
    albumArtist = albumArtist,
    discNumber = discNumber,
    lrcUri = lrcUri?.toString(),
    dateAdded = dateAdded,
    lastSeenAt = 0L,
    missingSince = 0L,
)

/**
 * 用上一次落库的元数据补齐本次扫描缺的四列（流派 / 年份 / 合辑艺人 / 碟号）。
 *
 * 只补空、不清值 —— 与旧 `GenreYearCache.putFromSongs`「仅写入非空字段」的口径一致。
 * 缺了它，一次拿不到标签的快扫就会把深扫读到的标签抹成 null。
 */
internal fun SongEntity.keepKnownMeta(prev: SongMeta?): SongEntity {
    if (prev == null) return this
    return copy(
        genre = genre ?: prev.genre,
        year = year ?: prev.year,
        albumArtist = albumArtist ?: prev.albumArtist,
        discNumber = discNumber ?: prev.discNumber,
    )
}
