package com.luckylearning.windtone.ui.library

import androidx.room.withTransaction
import com.luckylearning.windtone.data.DownloadedSongs
import com.luckylearning.windtone.data.DownloadsBus
import com.luckylearning.windtone.data.PlaylistBackup
import com.luckylearning.windtone.data.db.PlaylistEntity
import com.luckylearning.windtone.data.db.PlaylistSongEntity
import com.luckylearning.windtone.data.db.resolveSongsByIds
import com.luckylearning.windtone.data.db.toSong
import com.luckylearning.windtone.data.findDuplicateGroups
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.online.SavedSheetStore
import com.luckylearning.windtone.state.PlaylistInfo
import com.luckylearning.windtone.state.VirtualPlaylist
import com.luckylearning.windtone.state.playlistCoverSongs
import com.luckylearning.windtone.state.recentlyAddedSongs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.luckylearning.windtone.R
import com.luckylearning.windtone.ui.AppStrings

/**
 * 歌单域的**实现**（含四个虚拟歌单：最近播放 / 最近添加 / 最常播放 / 我的收藏）。
 *
 * 依赖与共享状态从 [LibrarySession] 取；刷新歌单后顺手刷一次统计与内存索引，
 * 与拆分前一致。
 */
internal class PlaylistStore(private val session: LibrarySession) : PlaylistActions {

    // ---------------------------------------------------------- 歌单

    private val db = session.db
    private val index = session.index
    private val _library = session._library

    private val scope get() = session.scope

    /**
     * 串行化整次重算。
     *
     * 触发点有十几个（播放记录、收藏变更、视图切换、选择操作、DownloadsBus……），
     * 不加锁时多个协程各自查库、扫下载目录再 `_library.update`，**后完成的旧结果会覆盖
     * 先完成的新结果** —— 界面表现为数量来回跳、列表忽空忽有。
     */
    private val refreshMutex = Mutex()

    /**
     * 下载目录的脏标记：只有「目录变了」才重扫 SAF。
     *
     * 常规刷新（播放记录 / 收藏 / 视图切换 / 选择操作）不该每次都扫一遍下载目录 ——
     * 车机上几百首逐文件读内嵌标签要好几秒，还会把整条刷新链堵在串行锁里。
     */
    @Volatile private var downloadsDirty = true
    @Volatile private var downloadsLoaded = false
    private var downloadsObserverJob: Job? = null

    init {
        startObserving()
    }

    internal fun startObserving() {
        downloadsObserverJob?.cancel()
        // 保存落盘 / 换目录都会 notifyChanged；这里只置脏，扫描留给下一次 refresh。
        downloadsObserverJob = scope.launch {
            DownloadsBus.changes.drop(1).collect { downloadsDirty = true }
        }
    }

    /**
     * 合并连发的刷新请求。
     *
     * 触发点十几个，且「每切一首歌」都会来一次。以前每个请求各起一个协程排队进
     * [refreshMutex]，等于把同一份全库重算串行跑十几遍 —— 车机上 CPU 被占满，
     * 界面跟着卡。这里把「跑的过程中又来的请求」压成一次补跑：刷新本身就是
     * 「读最新状态重算一遍」，中间那些轮次没有意义。
     */
    @Volatile private var refreshPending = false
    @Volatile private var refreshDraining = false

    internal fun refreshPlaylists() {
        refreshPending = true
        if (refreshDraining) return
        refreshDraining = true
        scope.launch {
            try {
                while (refreshPending) {
                    // 先清标记再跑：跑的过程中来的请求会重新置位，于是跑完补一轮
                    refreshPending = false
                    refreshPlaylistsNow()
                }
            } finally {
                refreshDraining = false
                // 收尾竞态：请求刚好落在「循环已退出、标志还没清」的缝隙里
                if (refreshPending) refreshPlaylists()
            }
        }
    }

    /**
     * 重新计算歌单列表。
     *
     * 原实现对每个歌单单独查一次关联表（N+1），且重复构建了两次全库 Map。
     * 现在改成单条 SQL 取回全部关联行 + 内存分组，Map 只建一次。
     *
     * ⚠️ CPU 部分**必须离开主线程**：`session.scope` 是 `Main.immediate`，
     * 这一段要全库扫一遍（四个智能列表各一次 filter/sort、每个歌单排封面、两次全库
     * `associateBy`）。留在原地算 = 在主线程算 —— 大曲库碰上频繁触发（播放记录、收藏、
     * 切视图、批量操作、DownloadsBus）就会把界面冻住，真机反馈的「我的列表有时候卡死」
     * 就是这条链。
     */
    private suspend fun refreshPlaylistsNow() = refreshMutex.withLock {
        withContext(Dispatchers.Default) { computeAndPublish() }
    }

    /** [refreshPlaylistsNow] 的计算体：只读快照 + `_library.update`，跑在 Default 线程 */
    private suspend fun computeAndPublish() {
        val entities = withContext(Dispatchers.IO) { db.playlistDao().all() }
        val links = withContext(Dispatchers.IO) { db.playlistDao().allSongs() }
        // 融合后「我的歌单」只有一份：自建、从平台收进的都在同一张表里。
        // 来源只体现在角标上，不再拿它把列表从一个入口里剔掉。
        val songsById = _library.value.songs.associateBy { it.dbId }
        val byPlaylist = links.groupBy { it.playlistId }

        val infos = entities.map { p ->
            val rows = byPlaylist[p.id].orEmpty()
            val songs = songsOfIds(rows.map { it.songId }, songsById)
            val customCover = p.coverUri.trim()
            val cover = if (customCover.startsWith("track:")) {
                songsById.values.filter { it.stableKey == customCover.removePrefix("track:") }.take(1)
                    .ifEmpty { playlistCoverSongs(songs) }
            } else {
                playlistCoverSongs(songs)
            }
            PlaylistInfo(
                p.id, p.name, songs.size, cover,
                origin = p.origin.takeIf { it.isNotBlank() },
                description = p.description,
                tags = p.tags.split(',').map { it.trim() }.filter { it.isNotEmpty() },
                folder = p.folder,
                coverUri = p.coverUri,
                pinnedAt = p.pinnedAt,
                lastSyncAt = p.lastSyncAt,
            )
        }
        // 最近播放 / 最常播放：本地曲与在线曲同一份，按播放时间/次数统一排序。
        // 在线曲已经入库（OnlineLibrary.upsert），但不一定在内存曲库里，所以按 id 补查。
        val recent = songsOfIds(
            index.allStates().asSequence()
                .filter { it.lastPlayedAt > 0 }
                .sortedByDescending { it.lastPlayedAt }
                .map { it.songId }
                .take(100)
                .toList(),
            songsById,
        )
        val most = songsOfIds(
            index.allStates().asSequence()
                .filter { it.playCount > 0 }
                .sortedByDescending { it.playCount }
                .map { it.songId }
                .take(100)
                .toList(),
            songsById,
        )
        // 「我的收藏」虚拟歌单：有收藏就列出全部，最近听过的排前面。
        // 本地内存只装本地歌，在线收藏按主键回表补齐，不再漏掉在线曲。
        val favorites = songsOfIds(
            index.allStates().asSequence()
                .filter { it.favorite }
                .sortedByDescending { it.lastPlayedAt }
                .map { it.songId }
                .toList(),
            songsById,
        )
        // 「最近添加」：按歌曲自身 dateAdded（扫描入库时间），不查 song_state
        val recentlyAdded = recentlyAddedSongs(_library.value.songs)
        // 歌单列表与这四个虚拟列表只依赖内存曲库、状态与关联表，不依赖下载目录 SAF 遍历。
        // 先发一帧，避免配置了下载目录时 SAF 读取把首页「我的歌单 / 最近播放 / 最近添加」
        // 一起拖慢；下面的完整结果仍会按同一口径覆盖，不会丢数据。
        _library.update {
            it.copy(
                playlists = infos,
                extraRecent = recent,
                extraMostPlayed = most,
                extraFavorites = favorites,
                extraRecentlyAdded = recentlyAdded,
            )
        }
        com.luckylearning.windtone.diag.HomeLoadTrace.once("local:recent-loaded", "count=${recent.size}")
        com.luckylearning.windtone.diag.HomeLoadTrace.once(
            "local:recent-added-loaded",
            "count=${recentlyAdded.size}",
        )
        // 「边播边存」：只读用户授权的下载目录，不写曲库、不触发扫描。
        // 目录没变过就直接复用上一轮结果，不碰 SAF（脏标记见 downloadsDirty）。
        val downloadDir = session.prefs.onlineSaveDirectoryUri
        val downloads = when {
            downloadDir.isBlank() -> {
                downloadsDirty = true
                downloadsLoaded = false
                emptyList()
            }
            !downloadsDirty && downloadsLoaded -> _library.value.extraDownloads
            else -> {
                val list = withContext(Dispatchers.IO) { DownloadedSongs.load(session.app, downloadDir) }
                downloadsDirty = false
                downloadsLoaded = true
                list
            }
        }
        _library.update {
            it.copy(
                playlists = infos,
                extraRecent = recent,
                extraMostPlayed = most,
                extraFavorites = favorites,
                extraRecentlyAdded = recentlyAdded,
                extraDownloads = downloads,
                downloadsConfigured = downloadDir.isNotBlank(),
                // 虚拟歌单的曲目已经算出来了：「打开我的收藏」这类入口等的就是这一步
                // （它和曲库装载是两条并行任务，不算完就打开会看到一个空收藏夹）
                playlistsLoaded = true,
            )
        }
        session.core.refreshStats()
        com.luckylearning.windtone.diag.HomeLoadTrace.once("local:recent-loaded", "count=${recent.size}")
        com.luckylearning.windtone.diag.HomeLoadTrace.once(
            "local:recent-added-loaded",
            "count=${recentlyAdded.size}",
        )
        com.luckylearning.windtone.diag.HomeLoadTrace.once(
            "local:playlists-loaded",
            "count=${infos.size}",
        )
    }

    /**
     * 按曲库主键还原曲目，顺序与 [ids] 一致。
     *
     * 内存曲库优先（带用户改过的标题/歌手）；在线曲虽然也入库，但未必装载进内存曲库，
     * 这里按 id 补查一次。被移出曲库 / 文件丢失的行不再展示，与 App 内其他列表同口径。
     *
     * ⚠️ [memory] 必须由调用方传进来：以前每次调用都自己 `songs.associateBy` 建一遍全库 Map，
     * 而这个函数**每个歌单调一次** —— 歌单多、曲库大时就是 O(歌单数 × 曲库量)，
     * 几十份列表乘上万首歌，一次刷新要建几十万条 Map 表项，界面直接冻住。
     */
    private suspend fun songsOfIds(
        ids: List<Long>,
        memory: Map<Long, Song> = _library.value.songs.associateBy { it.dbId },
    ): List<Song> {
        if (ids.isEmpty()) return emptyList()
        val missing = ids.filter { memory[it] == null }.distinct()
        val rows = if (missing.isEmpty()) emptyMap() else withContext(Dispatchers.IO) {
            db.songDao().byIds(missing).associateBy { it.id }
        }
        return resolveSongsByIds(ids, memory, rows) { index.stateOf(it) }
    }

    override fun reloadPlaylists() = refreshPlaylists()

    override fun openPlaylist(playlist: PlaylistInfo) {
        scope.launch {
            // 真实歌单先取一次关联行：**曲目顺序与加入时间都从这里来**。
            // 虚拟歌单没有 playlist_songs 行，曲目由内存派生（见下面的 when）。
            val rows = if (playlist.virtual) {
                emptyList()
            } else {
                withContext(Dispatchers.IO) { db.playlistDao().songsOf(playlist.id) }
            }
            val songs: List<Song> = when {
                playlist.virtual && playlist.id == VirtualPlaylist.RECENT -> _library.value.extraRecent
                playlist.virtual && playlist.id == VirtualPlaylist.RECENTLY_ADDED -> _library.value.extraRecentlyAdded
                playlist.virtual && playlist.id == VirtualPlaylist.MOST_PLAYED -> _library.value.extraMostPlayed
                playlist.virtual && playlist.id == VirtualPlaylist.FAVORITES -> _library.value.extraFavorites
                playlist.virtual && playlist.id == VirtualPlaylist.DOWNLOADS -> {
                    val cached = _library.value.extraDownloads
                    if (cached.isNotEmpty()) {
                        cached
                    } else {
                        // 刷新链还没扫完 / 上次读失败：直接读一次，保证打开不是空白
                        val dir = session.prefs.onlineSaveDirectoryUri
                        if (dir.isBlank()) {
                            emptyList()
                        } else {
                            withContext(Dispatchers.IO) { DownloadedSongs.load(session.app, dir) }
                                .also { downloadsDirty = false; downloadsLoaded = true }
                        }
                    }
                }
                else -> {
                    // 必须走 songsOfIds 而不是只查内存曲库：从平台收进的在线曲已经入库
                    // （OnlineLibrary.upsert），但未必装载进 _library.songs（那份是本地扫描结果），
                    // 只按 byId 取会把它们全滤掉 —— 列表页明明显示 N 首，点进去却是空的。
                    // songsOfIds 对内存缺失的 id 会补查 song 表，与列表页计数同口径。
                    songsOfIds(rows.map { it.songId })
                }
            }
            // 加入时间随曲目一起带进内存：详情页「按加入时间排序」要用，
            // 而 Song 自身没有这个字段（`dateAdded` 是曲库入库时间，语义不同）。
            val addedAt = rows.associate { it.songId to it.addedAt }
            _library.update {
                it.copy(selectedPlaylist = playlist, playlistSongs = songs, playlistAddedAt = addedAt)
            }
        }
    }

    override fun closePlaylist() = _library.update {
        it.copy(selectedPlaylist = null, playlistSongs = emptyList(), playlistAddedAt = emptyMap())
    }

    override fun createPlaylist(name: String, initialSongs: List<Song>, onCreated: (Long) -> Unit) {
        scope.launch {
            val id = withContext(Dispatchers.IO) {
                val pid = db.playlistDao().insert(PlaylistEntity(name = name.trim(), createdAt = System.currentTimeMillis()))
                val now = System.currentTimeMillis()
                initialSongs.forEachIndexed { i, s ->
                    idOf(s)?.let { db.playlistDao().insertSong(PlaylistSongEntity(pid, it, i, now)) }
                }
                pid
            }
            refreshPlaylists()
            pushMessage(AppStrings.s(R.string.pls_created, name).ifEmpty { "已创建歌单「$name」" })
            onCreated(id)
        }
    }

    override fun renamePlaylist(id: Long, name: String) {
        scope.launch {
            withContext(Dispatchers.IO) { db.playlistDao().rename(id, name.trim()) }
            refreshPlaylists()
            _library.value.selectedPlaylist?.takeIf { it.id == id }?.let {
                _library.update { s -> s.copy(selectedPlaylist = it.copy(name = name.trim())) }
            }
        }
    }

    override fun deletePlaylist(id: Long) {
        scope.launch {
            withContext(Dispatchers.IO) {
                db.playlistDao().deletePlaylist(id)
                // 同步摘掉「在线歌单 → 本列表」的映射：列表 id 在 SQLite 里可能被后来的
                // 新建列表复用，残留映射会把一条本地列表误判成在线列表。
                SavedSheetStore(session.app).repoint(id, null)
            }
            closePlaylist()
            refreshPlaylists()
            pushMessage(AppStrings.s(R.string.pls_deleted).ifEmpty { "已删除歌单" })
        }
    }

    override fun addToPlaylist(playlistId: Long, song: Song) {
        scope.launch {
            val songId = idOf(song) ?: return@launch
            // 已在列表就只提示、**不写库**：`insertSong` 是 REPLACE，重复插入会把
            // 这首歌的 position 覆盖成末尾 —— 用户看到的是「已加入」，实际顺序被挪了。
            val added = withContext(Dispatchers.IO) {
                val dao = db.playlistDao()
                if (dao.countSong(playlistId, songId) > 0) {
                    false
                } else {
                    val pos = dao.maxPosition(playlistId) + 1
                    dao.insertSong(PlaylistSongEntity(playlistId, songId, pos, System.currentTimeMillis()))
                    true
                }
            }
            if (!added) {
                pushMessage(AppStrings.s(R.string.pls_already_in).ifEmpty { "这首歌已经在列表里了" })
                return@launch
            }
            refreshPlaylists()
            _library.value.selectedPlaylist?.takeIf { it.id == playlistId }?.let { openPlaylist(it) }
            pushMessage(AppStrings.s(R.string.pls_added).ifEmpty { "已加入歌单" })
        }
    }

    override fun removeFromPlaylist(playlistId: Long, song: Song) {
        scope.launch {
            withContext(Dispatchers.IO) {
                idOf(song)?.let { db.playlistDao().removeSong(playlistId, it) }
            }
            refreshPlaylists()
            _library.value.selectedPlaylist?.takeIf { it.id == playlistId }?.let { openPlaylist(it) }
        }
    }

    /**
     * 批量移除（详情页多选态）。
     *
     * 一次 `removeSongs` + 一次刷新，而不是循环调 [removeFromPlaylist]：
     * 后者每首都要重算一遍全部歌单（含四个智能列表），勾 100 首要跑 100 遍。
     */
    override fun removeSongsFromPlaylist(playlistId: Long, songs: List<Song>) {
        if (songs.isEmpty()) return
        scope.launch {
            val ids = songs.mapNotNull { idOf(it) }
            if (ids.isEmpty()) return@launch
            withContext(Dispatchers.IO) { db.playlistDao().removeSongs(playlistId, ids) }
            // 内存先摘掉，界面立刻跟上（不必等一次完整 re-query）。
            // 只在**当前打开的正是这个歌单**时改内存：否则会把用户正在看的另一份列表也删掉。
            if (_library.value.selectedPlaylist?.id == playlistId) {
                val removedKeys = songs.map { it.stableKey }.toSet()
                _library.update {
                    it.copy(
                        playlistSongs = it.playlistSongs.filterNot { s -> s.stableKey in removedKeys },
                        playlistAddedAt = it.playlistAddedAt - ids.toSet(),
                    )
                }
            }
            refreshPlaylists()
            pushMessage(AppStrings.s(R.string.pls_removed_many, ids.size).ifEmpty { "已从列表移除 ${ids.size} 首" })
        }
    }

    /**
     * 把一批歌**移动**到另一个列表：源列表删掉、目标列表尾部追加。
     *
     * 目标里已有的跳过：移动的语义是「换个地方放」，不该在目标里制造重复。
     * 两个写操作包在一个事务里，中途失败不会出现「源里没了、目标里也没进」。
     */
    override fun moveSongsToPlaylist(fromPlaylistId: Long, toPlaylistId: Long, songs: List<Song>) {
        if (songs.isEmpty() || fromPlaylistId == toPlaylistId) return
        scope.launch {
            val ids = songs.mapNotNull { idOf(it) }
            if (ids.isEmpty()) return@launch
            withContext(Dispatchers.IO) {
                val dao = db.playlistDao()
                db.withTransaction {
                    dao.removeSongs(fromPlaylistId, ids)
                    val existing = dao.songsOf(toPlaylistId).mapTo(mutableSetOf()) { it.songId }
                    var pos = dao.maxPosition(toPlaylistId) + 1
                    val now = System.currentTimeMillis()
                    ids.forEach { id ->
                        if (existing.add(id)) dao.insertSong(PlaylistSongEntity(toPlaylistId, id, pos++, now))
                    }
                }
            }
            // 同上：只改「当前正打开的源列表」
            if (_library.value.selectedPlaylist?.id == fromPlaylistId) {
                val removedKeys = songs.map { it.stableKey }.toSet()
                _library.update {
                    it.copy(
                        playlistSongs = it.playlistSongs.filterNot { s -> s.stableKey in removedKeys },
                        playlistAddedAt = it.playlistAddedAt - ids.toSet(),
                    )
                }
            }
            refreshPlaylists()
            val target = _library.value.playlists.firstOrNull { it.id == toPlaylistId }?.name.orEmpty()
            pushMessage(
                AppStrings.s(R.string.pls_moved_many, ids.size, target)
                    .ifEmpty { "已把 ${ids.size} 首移到「$target」" }
            )
        }
    }

    /**
     * 歌单内拖动排序落盘。
     *
     * 只写 `playlist_songs.position`，一次事务逐行更新——不重建行，因此
     * `addedAt` 与「同一首歌只出现一次」的主键约束都不会被破坏。
     */
    override fun reorderPlaylist(playlistId: Long, orderedSongIds: List<Long>) {
        if (orderedSongIds.isEmpty()) return
        scope.launch {
            withContext(Dispatchers.IO) { db.playlistDao().reorder(playlistId, orderedSongIds) }
            // 内存里先按新顺序排好，界面立刻跟上（避免等一次完整重查）
            val byId = _library.value.playlistSongs.associateBy { it.dbId }
            val reordered = orderedSongIds.mapNotNull { byId[it] }
            if (reordered.size == _library.value.playlistSongs.size) {
                _library.update { it.copy(playlistSongs = reordered) }
            }
            refreshPlaylists()
        }
    }

    /**
     * 歌单一键去重：同标题 + 同歌手 + 同时长视为重复，只保留最值得留的那一首。
     *
     * 只影响**这个歌单的关联行**，不动曲库、不动文件——用户想清理曲库级的重复
     * 应该去「查找重复歌曲」（那个才会移出曲库）。
     */
    override fun dedupePlaylist(playlistId: Long) {
        scope.launch {
            val current = _library.value.playlistSongs
            if (current.size < 2) {
                pushMessage(AppStrings.s(R.string.pls_no_dupes).ifEmpty { "歌单里没有重复歌曲" })
                return@launch
            }
            // 查重是 O(n) 的成对比较（同标题+歌手+时长分组），几百首的歌单也别放在主线程。
            val remove = withContext(Dispatchers.Default) {
                findDuplicateGroups(current).flatMap { it.duplicates }
            }
            if (remove.isEmpty()) {
                pushMessage(AppStrings.s(R.string.pls_no_dupes).ifEmpty { "歌单里没有重复歌曲" })
                return@launch
            }
            val ids = remove.mapNotNull { idOf(it) }
            withContext(Dispatchers.IO) {
                if (ids.isNotEmpty()) db.playlistDao().removeSongs(playlistId, ids)
            }
            val removedKeys = remove.map { it.stableKey }.toSet()
            _library.update {
                it.copy(playlistSongs = it.playlistSongs.filterNot { s -> s.stableKey in removedKeys })
            }
            refreshPlaylists()
            pushMessage(AppStrings.s(R.string.pls_removed_dupes, remove.size).ifEmpty { "已从歌单移除 ${remove.size} 首重复歌曲" })
        }
    }

    /**
     * 把当前播放队列存成一个新歌单（队列抽屉里的入口）。
     *
     * 调用方传的是队列里的 stableKey（`QueueEntry.mediaId`）而不是 Song：
     * 队列可能包含**已不在曲库**的条目（刚被移出 / 删掉的歌），
     * 这里按曲库现况过滤一遍，保证存出来的是一个能正常播放的歌单。
     */
    override fun createPlaylistFromQueue(name: String, queueKeys: List<String>) {
        if (queueKeys.isEmpty()) {
            pushMessage(AppStrings.s(R.string.pls_queue_empty).ifEmpty { "播放队列是空的" })
            return
        }
        scope.launch {
            // 队列里可能有在线曲：它们入库了但未必装载进内存曲库，只按 stableKey 查内存会漏掉，
            // 存出来的歌单就少了在线曲。内存 miss 的按 uri 回 song 表补查（在线曲 uri = stableKey）。
            val byKey = _library.value.songs.associateBy { it.stableKey }
            val songs = withContext(Dispatchers.IO) {
                queueKeys.mapNotNull { key ->
                    byKey[key] ?: db.songDao().byUri(key)
                        ?.takeIf { !it.excluded && it.missingSince == 0L }
                        ?.let { row -> row.toSong(index.stateOf(row.id)) }
                }
            }
            if (songs.isEmpty()) {
                pushMessage(AppStrings.s(R.string.pls_queue_gone).ifEmpty { "队列里的歌曲已不在曲库中" })
                return@launch
            }
            createPlaylist(name, songs, {})
            val skipped = queueKeys.size - songs.size
            if (skipped > 0) pushMessage(AppStrings.s(R.string.pls_queue_skipped, skipped).ifEmpty { "（已跳过 $skipped 首不在曲库中的条目）" })
        }
    }

    private fun pushMessage(text: String) = session.pushMessage(text)

    /** 取歌曲的曲库主键；索引里没有（理论不该发生）返回 null */
    private fun idOf(song: Song): Long? = session.idOf(song)

    // ---------------------------------------------------------- 本地歌单元数据 / 复制合并 / 备份

    override fun updatePlaylistMetadata(id: Long, description: String, tags: String, folder: String) {
        scope.launch {
            val normTags = normalizeTagCsv(tags)
            withContext(Dispatchers.IO) {
                val old = db.playlistDao().byId(id) ?: return@withContext
                db.playlistDao().updateMetadata(
                    id,
                    description.trim().take(500),
                    normTags,
                    folder.trim().take(60),
                    old.coverUri,
                )
            }
            refreshPlaylists()
            _library.value.selectedPlaylist?.takeIf { it.id == id }?.let { info ->
                _library.update {
                    it.copy(
                        selectedPlaylist = info.copy(
                            description = description.trim().take(500),
                            tags = parseTagsCsv(normTags),
                            folder = folder.trim().take(60),
                        ),
                    )
                }
            }
        }
    }

    override fun movePlaylistsToFolder(ids: List<Long>, folder: String) {
        if (ids.isEmpty()) return
        scope.launch {
            val norm = folder.trim().take(60)
            withContext(Dispatchers.IO) { db.playlistDao().setFolder(ids, norm) }
            refreshPlaylists()
            _library.value.selectedPlaylist?.takeIf { it.id in ids }?.let { info ->
                _library.update { it.copy(selectedPlaylist = info.copy(folder = norm)) }
            }
        }
    }

    override fun setPlaylistPinned(id: Long, pinned: Boolean) {
        scope.launch {
            withContext(Dispatchers.IO) { db.playlistDao().setPinned(id, if (pinned) System.currentTimeMillis() else 0L) }
            refreshPlaylists()
            val now = if (pinned) System.currentTimeMillis() else 0L
            _library.value.selectedPlaylist?.takeIf { it.id == id }?.let { info ->
                _library.update { it.copy(selectedPlaylist = info.copy(pinnedAt = now)) }
            }
        }
    }

    override fun setPlaylistCover(id: Long, coverUri: String) {
        scope.launch {
            withContext(Dispatchers.IO) { db.playlistDao().setCover(id, coverUri.trim()) }
            refreshPlaylists()
            _library.value.selectedPlaylist?.takeIf { it.id == id }?.let { info ->
                _library.update { it.copy(selectedPlaylist = info.copy(coverUri = coverUri.trim())) }
            }
        }
    }

    override fun copyPlaylist(id: Long, newName: String, onCreated: (Long) -> Unit) {
        scope.launch {
            val created = withContext(Dispatchers.IO) {
                val dao = db.playlistDao()
                val src = dao.byId(id) ?: return@withContext 0L
                val pid = dao.insert(
                    src.copy(
                        id = 0L,
                        name = newName.trim().ifBlank { src.name + " 副本" }.take(80),
                        createdAt = System.currentTimeMillis(),
                        pinnedAt = 0L,
                    ),
                )
                val rows = dao.songsOf(id)
                if (rows.isNotEmpty()) {
                    db.withTransaction {
                        val now = System.currentTimeMillis()
                        rows.forEachIndexed { i, row ->
                            dao.insertSong(PlaylistSongEntity(pid, row.songId, i, now))
                        }
                    }
                }
                pid
            }
            if (created == 0L) {
                pushMessage("复制歌单失败")
            } else {
                refreshPlaylists()
                pushMessage("已复制歌单「$newName」")
                onCreated(created)
            }
        }
    }

    override fun mergePlaylistInto(sourceId: Long, targetId: Long) {
        if (sourceId == targetId) return
        scope.launch {
            val added = withContext(Dispatchers.IO) {
                val dao = db.playlistDao()
                val source = dao.byId(sourceId) ?: return@withContext -1
                val target = dao.byId(targetId) ?: return@withContext -1
                var count = 0
                db.withTransaction {
                    val existing = dao.songsOf(targetId).mapTo(mutableSetOf()) { it.songId }
                    var pos = dao.maxPosition(targetId) + 1
                    val now = System.currentTimeMillis()
                    dao.songsOf(sourceId).forEach { row ->
                        if (existing.add(row.songId)) {
                            dao.insertSong(PlaylistSongEntity(targetId, row.songId, pos++, now))
                            count++
                        }
                    }
                }
                count
            }
            if (added >= 0) {
                refreshPlaylists()
                _library.value.selectedPlaylist?.takeIf { it.id == targetId }?.let { openPlaylist(it) }
                val targetName = _library.value.playlists.firstOrNull { it.id == targetId }?.name.orEmpty()
                pushMessage(if (added == 0) "目标歌单已包含源歌单全部曲目" else "已合并并入 $added 首到「$targetName」")
            } else {
                pushMessage("合并歌单失败")
            }
        }
    }

    override fun exportPlaylistsJson(onReady: (String?) -> Unit) {
        scope.launch {
            val json = withContext(Dispatchers.IO) {
                runCatching { PlaylistBackup.exportJson(session.app) }.getOrNull()
            }
            onReady(json)
        }
    }

    override fun importPlaylistsJson(json: String, onDone: (Int, Int) -> Unit) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { PlaylistBackup.importJson(session.app, json) }.getOrNull()
            }
            if (result == null) {
                pushMessage("备份文件格式无效")
                onDone(0, 0)
            } else {
                refreshPlaylists()
                pushMessage("已导入 ${result.playlists} 份歌单、${result.songs} 首曲目")
                onDone(result.playlists, result.songs)
            }
        }
    }

    private fun normalizeTagCsv(raw: String): String =
        raw.split(',', '，', ';', '；', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(20).joinToString(",")

    private fun parseTagsCsv(raw: String): List<String> =
        raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }

}
