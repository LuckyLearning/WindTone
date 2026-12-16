package com.luckylearning.windtone.data.online

import com.luckylearning.windtone.data.runCatchingCancellable
import android.content.Context
import com.luckylearning.windtone.data.db.MusicDb
import com.luckylearning.windtone.data.db.PlaylistEntity
import com.luckylearning.windtone.data.db.PlaylistSongEntity
import com.luckylearning.windtone.data.db.SongEntity
import com.luckylearning.windtone.data.db.toSong
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.online.source.OnlineTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 在线来源的「我的列表」：从平台歌单**收进我的列表**产生的那些本地列表。
 *
 * ## 来源角标
 * `playlists.origin` 存「平台:歌单 id」（如 `KW:123`），空串为自建。
 *
 * v1.3.44 及以前的收进路径写的是 `OnlineKeys.sheetSource(sheet.key)`。
 * 歌单键从功能落地起就是 `sheet:kw:3741714190`，`sheetSource` 取冒号分段的第 3 段，
 * 所以落库的 origin 是歌单 id（`3741714190`），不是平台码，也不是空串。
 * 空串只来自用户自己建的列表（`PlaylistStore.createPlaylist` 不写 origin）。
 * 认领同时认「歌单 id」和现在的「平台:歌单 id」，避免映射丢失后再收进建出第二条。
 * [SavedSheetStore] 仍负责「歌单键 → 列表 id」的幂等映射，但不再用来判来源。
 * [SheetSyncStore] 记下上次从平台同步进来的曲目，更新时只删这一部分。
 *
 * ## 去重
 * v1.3.2 之前的保存逻辑每次都新建列表，用户看不到「已收藏」反馈就会再点一次，
 * 于是出现两条同名列表（都 59 首）。[mergeDuplicates] 负责把这类历史重复合并掉，
 * [saveSheet] 之后的保存路径本身也不再新建重复。
 */
object OnlineLists {

    data class Summary(
        val id: Long,
        val name: String,
        /** 列表内曲目数 */
        val count: Int,
        /** 封面取样（最多 4 首，用于 2x2 拼图） */
        val cover: List<Song>,
        val createdAt: Long,
    )

    sealed interface SaveResult {
        /** 第一次收进，新建了列表 */
        data class Created(val playlistId: Long) : SaveResult

        /** 已经收过，这次把曲目合并进原列表 */
        data class Updated(val playlistId: Long) : SaveResult

        data object Failed : SaveResult
    }

    // ---------------------------------------------------------------- 读

    /** 全部在线列表，新建的排前面 */
    suspend fun summaries(context: Context): List<Summary> = withContext(Dispatchers.IO) {
        val db = MusicDb.get(context)
        val dao = db.playlistDao()
        val entities = dao.all()
        if (entities.isEmpty()) return@withContext emptyList()
        val links = dao.allSongs().groupBy { it.playlistId }
        val urisByPlaylist = dao.allSongUris().groupBy({ it.playlistId }, { it.uri })
        val mapped = SavedSheetStore(context).all().values.toSet()

        val online = entities.filter { p ->
            p.id in mapped || urisByPlaylist[p.id].orEmpty().any { uri ->
                OnlineKeys.isOnlineKey(uri)
            }
        }
        if (online.isEmpty()) return@withContext emptyList()

        // 封面一次取回：每条列表最多 4 首
        val coverIds = online.flatMap { p ->
            links[p.id].orEmpty().take(COVER_SAMPLE).map { it.songId }
        }.distinct()
        val covers = db.songDao().byIds(coverIds).associateBy { it.id }

        online.map { p ->
            val rows = links[p.id].orEmpty()
            Summary(
                id = p.id,
                name = p.name,
                count = rows.size,
                cover = rows.take(COVER_SAMPLE).mapNotNull { covers[it.songId]?.toSong() },
                createdAt = p.createdAt,
            )
        }.sortedByDescending { it.createdAt }
    }

    /** 列表内歌曲（按 position 排序，缺失/被排除的行跳过） */
    suspend fun songs(context: Context, playlistId: Long): List<Song> = withContext(Dispatchers.IO) {
        val db = MusicDb.get(context)
        val rows = db.playlistDao().songsOf(playlistId)
        if (rows.isEmpty()) return@withContext emptyList()
        val byId = db.songDao().byIds(rows.map { it.songId }).associateBy { it.id }
        rows.mapNotNull { byId[it.songId]?.toSong() }
    }

    /**
     * 这个歌单是否已经收进我的列表。
     *
     * 先看映射。映射丢了才按名字认领，而且 origin 必须对得上**这一张**歌单
     * （`KW:id` 或旧数据里的数字 id）。不再「同名且含任意在线曲」——
     * 两个平台的同名歌单会互相被认成已收进。
     */
    suspend fun isSaved(context: Context, sheet: OnlineSonglists.Sheet): Boolean =
        withContext(Dispatchers.IO) {
            val db = MusicDb.get(context)
            val dao = db.playlistDao()
            val mapped = SavedSheetStore(context).get(sheet.key)
            if (mapped != null && dao.byId(mapped) != null) return@withContext true
            findClaim(dao, db, sheet) != null
        }

    // ---------------------------------------------------------------- 写

    /**
     * 收进我的列表。
     *
     * 幂等：同一个歌单重复点，第二次起只做「补进新曲目」，不再新建列表。
     * 这也是 v1.3.2「列表里出现两条一模一样」的直接修复。
     */
    suspend fun saveSheet(
        context: Context,
        sheet: OnlineSonglists.Sheet,
        tracks: List<OnlineTrack>,
    ): SaveResult = withContext(Dispatchers.IO) {
        if (tracks.isEmpty()) return@withContext SaveResult.Failed
        runCatchingCancellable {
            val db = MusicDb.get(context)
            val dao = db.playlistDao()
            val store = SavedSheetStore(context)
            val songs = OnlineLibrary(context).upsertAll(tracks)
            if (songs.isEmpty()) return@withContext SaveResult.Failed
            val name = displayName(sheet)

            val mapped = store.get(sheet.key)?.takeIf { dao.byId(it) != null }
            val target = mapped ?: findClaim(dao, db, sheet)
            val sync = SheetSyncStore(context)
            val previous = if (target != null) sync.keysOf(sheet.key) else emptySet()

            val pid = if (target != null) {
                // 有快照才删平台已经拿掉的歌。没有快照的旧列表分不清哪些是用户后加的，只补不删。
                if (previous.isNotEmpty()) {
                    val incoming = songs.mapTo(HashSet()) { it.stableKey }
                    val drop = previous - incoming
                    if (drop.isNotEmpty()) removeSynced(dao, db, target, drop)
                }
                appendSongs(dao, target, songs)
                target
            } else {
                val id = dao.insert(
                    PlaylistEntity(
                        name = name,
                        createdAt = System.currentTimeMillis(),
                        origin = playlistOrigin(sheet),
                    )
                )
                appendSongs(dao, id, songs)
                id
            }
            store.put(sheet.key, pid)
            sync.put(sheet.key, songs.map { it.stableKey })
            // 记下最近一次从平台同步 / 更新的时间，列表页与详情据此展示同步信息
            dao.touchSync(pid, System.currentTimeMillis())
            // 顺手把同一张歌单的历史重复并进来（用户可能已经点出两条）
            mergeSameNameInto(dao, db, pid, sheet, store)
            if (target != null) SaveResult.Updated(pid) else SaveResult.Created(pid)
        }.getOrDefault(SaveResult.Failed)
    }

    /**
     * 取消收进：删掉这份歌单对应的本地列表，歌曲仍留在曲库。
     *
     * 先用映射。映射丢了就用和 [isSaved] 相同的认领（origin 对得上这一张，
     * 并且含这个平台的在线曲）。同名但 origin 对不上的列表不动。
     * 认领可能命中多条（旧版连点收进留下的重复），一次全部摘掉，
     * 否则摘掉一条之后界面仍显示已收进。
     */
    suspend fun unsave(context: Context, sheet: OnlineSonglists.Sheet): Boolean =
        withContext(Dispatchers.IO) {
            runCatchingCancellable {
                val db = MusicDb.get(context)
                val dao = db.playlistDao()
                val store = SavedSheetStore(context)
                val ids = LinkedHashSet<Long>()
                store.get(sheet.key)?.takeIf { dao.byId(it) != null }?.let { ids += it }
                ids += findClaims(dao, db, sheet)
                val stale = store.get(sheet.key)
                if (stale != null && stale !in ids) store.repoint(stale, null)
                if (ids.isEmpty()) return@withContext false
                ids.forEach { pid ->
                    if (dao.byId(pid) != null) dao.deletePlaylist(pid)
                    store.repoint(pid, null)
                }
                SheetSyncStore(context).remove(sheet.key)
                true
            }.getOrDefault(false)
        }

    /** 把已经入库的歌追加到某个用户列表（在线详情「加入列表」） */
    suspend fun addToPlaylist(context: Context, playlistId: Long, songs: List<Song>): Int =
        withContext(Dispatchers.IO) {
            if (songs.isEmpty()) return@withContext 0
            val dao = MusicDb.get(context).playlistDao()
            if (dao.byId(playlistId) == null) return@withContext 0
            val before = dao.songsOf(playlistId).size
            appendSongs(dao, playlistId, songs)
            dao.songsOf(playlistId).size - before
        }

    /** 用一批已入库的歌新建一份自建列表（origin 空，不算「从平台收进」） */
    suspend fun createUserPlaylist(context: Context, name: String, songs: List<Song>): Long =
        withContext(Dispatchers.IO) {
            val dao = MusicDb.get(context).playlistDao()
            val id = dao.insert(
                PlaylistEntity(
                    name = name.trim().ifBlank { "新建列表" }.take(80),
                    createdAt = System.currentTimeMillis(),
                ),
            )
            appendSongs(dao, id, songs)
            id
        }

    /**
     * 全局合并同名在线列表，返回合并掉的条数。
     *
     * 只在打开洛雪「我的列表」时调用（幂等、纯本地）：用户的历史重复不必等下一次点保存才清掉。
     * 判据写得很窄 —— **同名 + 都含在线曲目**，本地自建同名列表不参与。
     */
    suspend fun mergeDuplicates(context: Context): Int = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val db = MusicDb.get(context)
            val dao = db.playlistDao()
            val store = SavedSheetStore(context)
            val entities = dao.all()
            if (entities.size < 2) return@withContext 0
            val urisByPlaylist = dao.allSongUris().groupBy({ it.playlistId }, { it.uri })
            val mapped = store.all().values.toSet()

            fun isOnline(id: Long): Boolean =
                id in mapped || urisByPlaylist[id].orEmpty().any { OnlineKeys.isOnlineKey(it) }

            var merged = 0
            entities.groupBy { it.name.trim() }.values.forEach { group ->
                val online = group.filter { isOnline(it.id) }
                // 再按 origin 分组：酷我「流行」和网易云「流行」不能并成一条
                online.groupBy { it.origin.trim() }.values.forEach { same ->
                    if (same.size < 2) return@forEach
                    val keep = same.minByOrNull { it.createdAt } ?: return@forEach
                    same.filter { it.id != keep.id }.forEach { other ->
                        mergeInto(dao, keep.id, dao.songsOf(other.id))
                        dao.delete(other.id)
                        store.repoint(other.id, keep.id)
                        merged++
                    }
                }
            }
            merged
        }.getOrDefault(0)
    }

    // ---------------------------------------------------------------- 内部

    private const val COVER_SAMPLE = 4

    private fun displayName(sheet: OnlineSonglists.Sheet): String {
        val fallback = "在线歌单"
        return sheet.name.trim().ifBlank { fallback }.take(80)
    }

    /** 新收进的列表用来源角标。带歌单 id，同名的另一张歌单对不上。 */
    internal fun playlistOrigin(sheet: OnlineSonglists.Sheet): String =
        "${sheet.source.uppercase()}:${sheet.id}"

    /**
     * origin 是否就是这一张歌单。
     * - `KW:123`：现在写入的格式
     * - `123`：旧版 `sheetSource` 把 `sheet:kw:123` 的第三段（歌单 id）写进了 origin
     */
    internal fun originClaims(origin: String, sheet: OnlineSonglists.Sheet): Boolean {
        val value = origin.trim()
        if (value.isEmpty() || sheet.id.isBlank()) return false
        if (value.equals(sheet.id, ignoreCase = true)) return true
        return value.equals(playlistOrigin(sheet), ignoreCase = true)
    }

    /**
     * 把歌曲追加到列表尾部。
     *
     * 先查已有 songId 再跳过：`insertSong` 是 REPLACE，直接插会把已存在那首的
     * position 改成末尾（顺序被打乱），虽然曲目不重复，但用户看到的歌单顺序会跳。
     */
    private suspend fun appendSongs(
        dao: com.luckylearning.windtone.data.db.PlaylistDao,
        playlistId: Long,
        songs: List<Song>,
    ) {
        val now = System.currentTimeMillis()
        val existing = dao.songsOf(playlistId).mapTo(mutableSetOf()) { it.songId }
        var pos = dao.maxPosition(playlistId) + 1
        songs.forEach { song ->
            val dbId = song.dbId ?: return@forEach
            if (!existing.add(dbId)) return@forEach
            dao.insertSong(PlaylistSongEntity(playlistId, dbId, pos++, now))
        }
    }

    /** 映射丢失时，只认领 origin 对得上、且含这个平台在线曲的同名列表 */
    private suspend fun findClaim(
        dao: com.luckylearning.windtone.data.db.PlaylistDao,
        db: MusicDb,
        sheet: OnlineSonglists.Sheet,
        exclude: Long? = null,
    ): Long? = findClaims(dao, db, sheet, exclude).firstOrNull()

    private suspend fun findClaims(
        dao: com.luckylearning.windtone.data.db.PlaylistDao,
        db: MusicDb,
        sheet: OnlineSonglists.Sheet,
        exclude: Long? = null,
    ): List<Long> {
        val target = displayName(sheet)
        if (target.isEmpty() || target == "在线歌单" && sheet.name.isBlank()) return emptyList()
        // 先按名称筛候选，只对这些歌单查关联曲目 uri；不再为了认领一次扫描整张曲库
        val candidates = dao.all().filter { playlist ->
            playlist.id != exclude && playlist.name.trim() == target
        }
        if (candidates.isEmpty()) return emptyList()
        val urisByPlaylist = dao.songUrisOfPlaylists(candidates.map { it.id })
            .groupBy({ it.playlistId }, { it.uri })
        return candidates.filter { playlist ->
            val sources = urisByPlaylist[playlist.id].orEmpty().mapNotNull { uri ->
                OnlineKeys.parse(uri)?.sourceId?.lowercase()
            }.toSet()
            if (sheet.source.lowercase() !in sources) return@filter false
            val origin = playlist.origin.trim()
            val modern = origin.equals(playlistOrigin(sheet), ignoreCase = true)
            if (modern) return@filter true
            // 旧版 origin 只有歌单 id，没有平台。两边平台的数字 id 可能撞车，
            // 列表里再混进另一家的歌时就分不清是谁收进来的，宁可不认。
            val bareId = !origin.contains(':') && origin.equals(sheet.id, ignoreCase = true)
            bareId && sources.all { it == sheet.source.lowercase() }
        }.map { it.id }
    }

    /** 从列表里拿掉快照中、这次平台已经没有的那些歌。其它行不动。 */
    private suspend fun removeSynced(
        dao: com.luckylearning.windtone.data.db.PlaylistDao,
        db: MusicDb,
        playlistId: Long,
        dropKeys: Set<String>,
    ) {
        if (dropKeys.isEmpty()) return
        val rows = dao.songsOf(playlistId)
        if (rows.isEmpty()) return
        val uriById = db.songDao().byIds(rows.map { it.songId }).associate { it.id to it.uri }
        val ids = rows.mapNotNull { row ->
            val uri = uriById[row.songId] ?: return@mapNotNull null
            if (uri in dropKeys) row.songId else null
        }
        if (ids.isNotEmpty()) dao.removeSongs(playlistId, ids)
    }

    /** 把 [playlistId] 之外、认领得上的同名列表并进来并删除 */
    private suspend fun mergeSameNameInto(
        dao: com.luckylearning.windtone.data.db.PlaylistDao,
        db: MusicDb,
        playlistId: Long,
        sheet: OnlineSonglists.Sheet,
        store: SavedSheetStore,
    ) {
        while (true) {
            val other = findClaim(dao, db, sheet, exclude = playlistId) ?: return
            mergeInto(dao, playlistId, dao.songsOf(other))
            dao.delete(other)
            store.repoint(other, playlistId)
        }
    }

    /** 把 [rows] 中 target 还没有的曲目追加到末尾（已存在的跳过，保持原有顺序） */
    private suspend fun mergeInto(
        dao: com.luckylearning.windtone.data.db.PlaylistDao,
        targetId: Long,
        rows: List<PlaylistSongEntity>,
    ) {
        if (rows.isEmpty()) return
        val existing = dao.songsOf(targetId).mapTo(mutableSetOf()) { it.songId }
        var pos = dao.maxPosition(targetId) + 1
        rows.forEach { row ->
            if (existing.add(row.songId)) {
                dao.insertSong(PlaylistSongEntity(targetId, row.songId, pos++, row.addedAt))
            }
        }
    }
}
