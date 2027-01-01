package com.luckylearning.windtone.ui.library

import com.luckylearning.windtone.data.UserFacingCopy
import android.util.Log
import androidx.room.withTransaction
import com.luckylearning.windtone.data.CoverRepository
import com.luckylearning.windtone.data.DownloadsBus
import com.luckylearning.windtone.data.albumArtistOrUnknown
import com.luckylearning.windtone.data.buildAlbumArtistGroups
import com.luckylearning.windtone.data.sortAlbumSongs
import com.luckylearning.windtone.data.sortArtistAlbumSongs
import com.luckylearning.windtone.data.buildGenreGroups
import com.luckylearning.windtone.data.buildYearGroups
import com.luckylearning.windtone.data.genreOrUnknown
import com.luckylearning.windtone.data.sortYearGroups
import com.luckylearning.windtone.data.yearOrUnknown
import com.luckylearning.windtone.data.LibraryFormatFilter
import com.luckylearning.windtone.data.LibrarySearch
import com.luckylearning.windtone.data.applyLibraryFormatFilter
import com.luckylearning.windtone.data.PinyinIndex
import com.luckylearning.windtone.data.ScanScope
import com.luckylearning.windtone.data.SearchHistoryStore
import com.luckylearning.windtone.data.StorageHotplugBus
import com.luckylearning.windtone.data.SongDeleter
import com.luckylearning.windtone.data.SortOrder
import com.luckylearning.windtone.data.db.SongEntity
import com.luckylearning.windtone.data.db.SongStateEntity
import com.luckylearning.windtone.data.db.keepKnownMeta
import com.luckylearning.windtone.data.db.toEntity
import com.luckylearning.windtone.data.db.toSong
import com.luckylearning.windtone.data.derivedFolderPath
import com.luckylearning.windtone.data.folderDisplayName
import com.luckylearning.windtone.data.folderParentHint
import com.luckylearning.windtone.data.aliyun.AliyunTrackStore
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import com.luckylearning.windtone.state.GroupInfo
import com.luckylearning.windtone.state.LibraryView
import com.luckylearning.windtone.state.recentSongsFromStates
import com.luckylearning.windtone.state.recentlyAddedSongs
import com.luckylearning.windtone.state.PlayStats
import com.luckylearning.windtone.R
import com.luckylearning.windtone.ui.AppStrings
import com.luckylearning.windtone.ui.defaultSort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 曲库域的**实现**（扫描 / 视图切换 / 排序 / 搜索 / 收藏 / 删除歌曲文件 / 统计 / 搜索历史）。
 *
 * 依赖与共享状态从 [LibrarySession] 取；扫描/删除/视图都要读「导入目录」的内存副本，
 * 那一份状态与围绕它的辅助方法现在住在 [FolderController]（[LibrarySession.folders]），
 * 这里按需 `session.folders.xxx()`；跨域动作直接调对应的兄弟实现
 * （如 [PlaylistStore.refreshPlaylists] / [SelectionController.exitSelection]）。
 *
 * 「文件夹 / SAF / 歌词 / 权限」这一摊见 [FolderController]，
 * 「歌曲信息编辑」这一摊见 [SongInfoStore]——它原先是本文件的分节，
 * 因为内容仍然过长被按同一边界再拆出去。
 */
internal class LibraryCore(private val session: LibrarySession) : LibraryActions {

    private val app = session.app
    private val prefs = session.prefs
    private val repository = session.repository
    private val db = session.db
    private val index = session.index
    private val playback = session.playback
    private val _library = session._library

    private val scope get() = session.scope

    /**
     * 分组刷新的代际号。
     *
     * [refreshGroups] 现在把计算放到 `Dispatchers.Default`，多次调用会并发；
     * 只让**最后一次**的结果落地，避免「先发后到」把新视图的分组列表覆盖成旧的。
     */
    private var groupGeneration = 0

    /**
     * 播放统计刷新的代际号。
     *
     * [refreshStats] 由播放记录、收藏变更、统计清空等多个触发点并发调用，各自查库后
     * `update` ——「先发后到」会让界面上的数字来回跳。与分组同理：只让最后一次落地。
     */
    private var statsGeneration = 0

    /** 当前正在跑的音乐库扫描任务；范围/目录变化时先取消它，避免过期结果回写 */
    private var scanJob: Job? = null

    /** 搜索防抖任务 */
    private var searchJob: Job? = null

    /**
     * 浏览视图重算（排序 / 切视图 / 改格式筛选）的代际号。
     *
     * 这三项都要对全库做 sort + filter + 字母索引，万首级是几十到上百毫秒。以前在
     * Compose 点击回调里同步跑 → 主线程卡顿；现在移到 Dispatchers.Default，并用
     * 代际号丢弃「先发后到」的旧结果。轻量状态（选中的排序 / 视图 / 筛选）仍同步写入，
     * 保证点击即时有反馈，只有列表内容晚一帧落地。
     */
    private var browseGeneration = 0
    private var browseJob: Job? = null

    /**
     * 订阅存储热插拔重扫（必须在 [LibrarySession.scope] 已被覆盖成 viewModelScope 之后调用，
     * 见 LibraryViewModel.init —— 构造期 init{} 会挂到随后被丢弃的临时 scope 上）。
     *
     * 走既有 `scan(auto = false)`：与手动「扫描」同管道，绕过冷启动 10 分钟节流。
     * Bus 自带 3s 合并；这里再挡「正在扫 / 未选范围」。
     */
    fun startHotplugWatch() {
        bindPlaybackRecording()
        scope.launch {
            StorageHotplugBus.rescanRequests.collect {
                if (_library.value.scanning) {
                    Log.i(TAG, "热插拔重扫忽略：已在扫描中")
                    return@collect
                }
                if (_library.value.scanScope == ScanScope.UNSET) {
                    Log.i(TAG, "热插拔重扫忽略：尚未选择扫描范围")
                    return@collect
                }
                Log.i(TAG, "热插拔触发重扫 path=${it.ifEmpty { "(未知)" }}")
                scan(auto = false)
            }
        }
        // 下载目录变化（边播边存 / 整单下载落盘）后自动重扫当前范围：
        // 本地曲库（尤其是「指定目录」模式下的 SAF 目录）不会自己发现新文件，
        // 以前只能靠用户进 ⋮ 菜单里找「重新扫描」，新下载的歌要等下次冷启动或手动刷新。
        scope.launch {
            DownloadsBus.changes.drop(1).collectLatest {
                delay(1_200L)
                if (_library.value.scanScope == ScanScope.UNSET) return@collectLatest
                // 正在扫就等这一轮结束，别把新文件漏在下一轮之外。
                // 整单下载由 DownloadsBus 合并成批次结束后的单次通知，这里静默重扫，
                // 不再逐首弹「正在刷新列表…」。
                _library.first { !it.scanning }
                if (_library.value.scanScope == ScanScope.UNSET) return@collectLatest
                scan(auto = false, silent = true)
            }
        }
    }

    private val queueSongsCallback: (List<Song>) -> Unit = { includeSongs(it) }
    private val playRecordedCallback: () -> Unit = {
        session.playlists.refreshPlaylists()
        if (_library.value.report != null) session.reports.loadReport()
    }

    /**
     * 把播放引擎的统计回调接到曲库：起播时把新入库的歌并进内存列表，
     * 落库后刷新最近播放、播放统计和（若已打开过）收听报告。
     */
    fun bindPlaybackRecording() {
        playback.onQueueSongs = queueSongsCallback
        playback.onPlayRecorded = playRecordedCallback
    }

    /** 仅当全局引擎仍指向本会话回调时才摘除，避免误清后续新会话刚挂上的回调。 */
    internal fun unbindPlaybackRecording() {
        if (playback.onQueueSongs === queueSongsCallback) {
            playback.onQueueSongs = null
        }
        if (playback.onPlayRecorded === playRecordedCallback) {
            playback.onPlayRecorded = null
        }
    }

    /**
     * 把已入库、但还没并进当前本地曲库列表的本地歌补进来。
     * 在线曲不进入本地音乐内存（扫描缓存也不会装载 ONLINE 行），它只更新索引，
     * 收藏 / 歌单 / 播放统计按主键从数据库读取。
     */
    internal fun includeSongs(songs: List<Song>) {
        val incoming = songs.filter { it.dbId != 0L && !it.isOnline }
        if (incoming.isEmpty()) return
        val cur = _library.value.songs
        val byKey = LinkedHashMap<String, Song>(cur.size + incoming.size)
        for (s in cur) byKey[s.stableKey] = s
        var changed = false
        for (s in incoming) {
            val old = byKey[s.stableKey]
            if (old == null || old.dbId != s.dbId) {
                byKey[s.stableKey] = s
                changed = true
            }
        }
        if (!changed) return
        val merged = byKey.values.toList()
        _library.update { it.copy(songs = merged) }
        playback.setLibrarySongs(merged)
    }

    /**
     * 重新装载曲库与用户数据。
     *
     * 界面在「清空用户数据 / 清理失效歌曲」之后调一次，让内存里的红心、歌单、
     * 统计与列表重新跟数据库对齐。
     */
    override fun reloadAll() {
        scope.launch {
            session.folders.reloadFolders()
            reloadSearchHistory()
            loadFromCacheThenScan()
        }
    }

    /**
     * 「清空曲库」之后的对账（设置页 → 关于与诊断 → 数据维护）。
     *
     * 为什么不能只调 [reloadAll]：曲库清了但扫描范围还是「全盘」的话，
     * `loadFromCacheThenScan()` 会立刻 `scan(auto = true)` 把整个磁盘再扫一遍 ——
     * 用户刚清空的曲库转眼又满上，看起来就像那个按钮根本没生效。
     * 所以这里必须把范围一并退回「未选择」，让界面停在「请选择扫描范围」。
     *
     * 收藏 / 播放统计 / 歌单**故意保留**：它们按 stableKey 与歌关联，
     * 重扫到同一批文件时红心与播放次数会自动对上，不用用户再点一遍。
     */
    override fun onLibraryCleared() {
        cancelScan()
        prefs.scanScope = ScanScope.UNSET
        prefs.scanScopeChosen = true
        session.folders.folders = emptyList()
        _library.update { it.copy(folderCount = 0, folderUris = emptyList(), folders = emptyList()) }
        clearLibraryForScopeReset()
        refreshGroups()
        session.playlists.refreshPlaylists()
        refreshStats()
    }

    // ================================================================ 音乐库

    /** 冷启动：先展示曲库缓存（秒开），再按已选范围后台刷新；未选范围则完全不扫描 */
    private fun loadFromCacheThenScan() {
        scope.launch {
            // 断点续播不依赖本地曲库：恢复会从数据库队列 / 播放态补齐歌曲，
            // 纯在线队列、未授权扫描范围、最近 10 分钟内扫描过被节流的冷启动
            // 都要能接着播上次的队列（2026-12-30 实机反馈：重启后队列没继续播）。
            playback.restoreQueueIfNeeded()
            val (cached, states) = withContext(Dispatchers.IO) {
                val rows = db.songStateDao().all()
                val byId = rows.associateBy { it.songId }
                db.songDao().localVisible().mapNotNull { it.toSong(byId[it.id]) } to rows
            }
            com.luckylearning.windtone.diag.HomeLoadTrace.once(
                "local:db-first-data",
                "songs=${cached.size}",
            )
            // 老版本升级上来的用户：已有扫描缓存但没有范围记录，视作「全盘」，
            // 保持原有行为；只有全新安装（无缓存）才会停在「等待选择范围」。
            // 注意必须用 scanScopeChosen 判定：用户「主动清空目录」后范围也是 UNSET，
            // 那种情况绝不能被这条兼容逻辑拽回全盘扫描。
            if (prefs.scanScope == ScanScope.UNSET && !prefs.scanScopeChosen && cached.isNotEmpty()) {
                prefs.scanScope = ScanScope.FULL
                prefs.scanScopeChosen = true
                _library.update { it.copy(scanScope = ScanScope.FULL) }
            }
            if (cached.isNotEmpty()) {
                // 首页「最近播放 / 最近添加」只依赖刚读出的本地行与状态，不必等
                // applyLibrary 的全库排序 / 拼音索引 / 过滤 / 分组完成。先发一帧，
                // 让首页首屏就带齐这两块，避免在线区秒开后本地区空着、过一会才冒出来。
                _library.update {
                    it.copy(
                        extraRecent = recentSongsFromStates(cached, states),
                        extraRecentlyAdded = recentlyAddedSongs(cached),
                    )
                }
                com.luckylearning.windtone.diag.HomeLoadTrace.once("local:home-recent-first-frame")
                applyLibrary(cached, skipped = 0, fromCache = true, preloadedStates = states)
                playback.restoreQueueIfNeeded()
                // 缓存展示后延迟少许再扫描，避免抢启动帧
                delay(600)
            }
            if (prefs.scanScope == ScanScope.UNSET) {
                // 首次安装：不自动扫描，界面会提示用户选择范围
                // 这里必须把 libraryLoaded 立起来：不会有任何后续装载了，
                // 「等曲库就绪」的桌面入口应当立刻得出结论（曲库为空），而不是永远等下去。
                _library.update { it.copy(scanning = false, statusText = "", libraryLoaded = true) }
                // 本地无缓存时走不到 applyLibrary，这里把状态与在线曲索引补进内存，
                // 再刷一次歌单/虚拟列表：否则只在「在线音源」里听过的歌，冷启动后
                // 「最近播放 / 最常播放 / 我的收藏」全是空的（状态行都在库里，只是内存没算过）。
                val (states, onlineRows) = withContext(Dispatchers.IO) {
                    db.songStateDao().all() to db.songDao().onlineVisible()
                }
                val stateById = states.associateBy { it.songId }
                index.replaceStates(states)
                if (onlineRows.isEmpty()) {
                    index.clearIds()
                } else {
                    index.rebuild(onlineRows.mapNotNull { it.toSong(stateById[it.id]) })
                }
                session.playlists.refreshPlaylists()
                playback.restoreQueueIfNeeded()
                return@launch
            }
            scan(auto = true)
        }
    }

    /**
     * 选择「扫描全盘」。
     * 媒体权限的申请由界面层负责，授权成功后调用本方法。
     */
    override fun startFullScan() {
        prefs.scanScope = ScanScope.FULL
        prefs.scanScopeChosen = true
        _library.update { it.copy(scanScope = ScanScope.FULL) }
        scan(false)
    }

    /**
     * 切换扫描范围。
     * [ScanScope.FOLDERS] 需要至少有一个已导入目录，否则界面应先去选目录。
     */
    override fun setScanScope(scope: ScanScope) {
        if (scope == ScanScope.FOLDERS && session.folders.folderUriList().isEmpty()) return
        prefs.scanScope = scope
        prefs.scanScopeChosen = true
        cancelScan()
        _library.update {
            it.copy(
                scanScope = scope,
                folderCount = session.folders.folders.size,
                folderUris = session.folders.folderUriList(),
                folders = session.folders.folderItemList(),
            )
        }
        if (scope != ScanScope.UNSET) scan(false) else clearLibraryForScopeReset()
    }

    /** 最短时长阈值（秒），0 表示不过滤 */
    override fun minSongDurationSec(): Int = prefs.minSongDurationSec

    /**
     * 修改短音频过滤阈值并立即重新扫描生效。
     * 时长未知（0）的歌曲不会被过滤，播放拿到真实时长后由下次扫描接管。
     */
    override fun setMinSongDurationSec(sec: Int) {
        prefs.minSongDurationSec = sec
        if (prefs.scanScope != ScanScope.UNSET) scan(false)
    }

    override fun scanBlocklist(): Set<String> = prefs.scanBlocklist

    /**
     * 更新扫描黑名单并立即重扫：黑名单的意义就在「把已经进库的垃圾请出去」，
     * 只存不扫会让用户改完规则看不到任何变化。
     */
    override fun setScanBlocklist(entries: Set<String>) {
        prefs.scanBlocklist = entries
        if (prefs.scanScope != ScanScope.UNSET) scan(false)
    }

    override fun scan(auto: Boolean) = scan(auto = auto, silent = false)

    /**
     * [silent] 用于下载落盘后的自动重扫：扫描照常执行，但不弹「正在刷新列表…」等手动反馈。
     * 手动点刷新仍走 [scan]，保留完整提示。
     */
    private fun scan(auto: Boolean, silent: Boolean) {
        // 手动刷新必须有提示：列表没变化时用户也需要知道“点了、扫过了”。
        val announce = !auto && !silent
        if (_library.value.scanning) {
            if (announce) pushMessage(AppStrings.s(R.string.lib_refresh_busy))
            return
        }
        if (_library.value.scanScope == ScanScope.UNSET) {
            if (announce) pushMessage(AppStrings.s(R.string.lib_refresh_scope_unset))
            return
        }
        // 同一时刻只保留最后一次扫描：范围/目录被改动后，旧扫描的结果必须作废，
        // 否则它会把「已经清空的曲库」重新写回内存与 Room 缓存（见 removeFolder）。
        scanJob?.cancel()
        scanJob = scope.launch {
            // 冷启动节流：曲库没变化时不必把整个存储再走一遍（详见 autoScanCanBeSkipped）
            if (auto && autoScanCanBeSkipped()) {
                Log.i(TAG, "自动扫描跳过：距上次扫描不足 ${AUTO_SCAN_MIN_INTERVAL_MS / 60_000} 分钟且曲库指纹未变")
                _library.update { it.copy(libraryLoaded = true) }
                // 跳过扫描时也要走一次恢复（例如本地无缓存、队列只有在线曲的冷启动）
                playback.restoreQueueIfNeeded()
                return@launch
            }
            if (announce) pushMessage(AppStrings.s(R.string.lib_refresh_starting))
            val scopeAtStart = prefs.scanScope
            val urisAtStart = session.folders.folderUriList()
            _library.update {
                it.copy(
                    scanning = true,
                    statusText = "准备扫描…",
                    folderCount = session.folders.folders.size,
                    folderUris = urisAtStart,
                    folders = session.folders.folderItemList(),
                )
            }
            // 本轮扫描的时间戳：写进每首歌的 lastSeenAt，扫完据此把"没见到的"标记为暂不可见
            val scanStart = System.currentTimeMillis()
            val result = try {
                repository.loadLibrary(urisAtStart) { text -> _library.update { it.copy(statusText = text) } }
            } catch (e: CancellationException) {
                // 扫描被新范围/移除目录打断：交给 cancelScan() 收尾，不报错
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "扫描失败", e)
                null
            }

            if (result == null) {
                _library.update { it.copy(scanning = false, statusText = "", libraryLoaded = true) }
                // 自动扫描失败不打扰用户（等同于原来的空串提示），手动扫描才弹 Snackbar
                if (announce) pushMessage(UserFacingCopy.withNext(
                    "扫描失败",
                    "检查存储/音频权限后重试，或到扫描范围改「导入指定音乐目录」",
                ))
                return@launch
            }

            // 扫描期间范围/目录又变了（例如用户把最后一个目录也移除了）：结果作废
            val scopeNow = prefs.scanScope
            if (scopeNow == ScanScope.UNSET || scopeNow != scopeAtStart) {
                Log.i(TAG, "扫描结果已过期（$scopeAtStart → $scopeNow），丢弃")
                // 这一批结果不会上界面，装载告一段落：别让「等曲库就绪」的桌面入口一直挂着。
                // 刻意不动 `scanning`：范围变化几乎总是伴随一次新扫描（见 setScanScope），
                // 那个标志此刻属于新任务，旧任务无权清掉它。
                _library.update { it.copy(libraryLoaded = true) }
                return@launch
            }

            // 先增量落库（保住既有主键与用户数据），拿到稳定的曲库主键后再上界面
            val persisted = withContext(Dispatchers.IO) { persistSongs(result.songs, scanStart, auto) }
            applyLibrary(persisted, result.skippedUnsupported, fromCache = false)
            session.folders.rememberScannedFolders()
            rememberScanFingerprint(result.fingerprint)
            playback.restoreQueueIfNeeded()
            if (announce) {
                if (persisted.isEmpty()) {
                    pushMessage(
                        when (scopeNow) {
                            ScanScope.FOLDERS -> UserFacingCopy.withNext(
                                "所选目录里没有找到音频文件",
                                "换一个有歌曲的文件夹，或到扫描范围改「扫描全盘」",
                            )
                            else -> "没有找到可播放的音频。下一步：授予「所有文件访问权限」后重试，或到扫描范围改导入指定音乐目录"
                        }
                    )
                } else {
                    pushMessage(AppStrings.s(R.string.lib_refresh_done, persisted.size))
                }
            }
        }
    }

    /**
     * 冷启动的自动扫描要不要跳过。
     *
     * 背景：以前每次冷启动都会在 600ms 后无条件全量重扫。曲库上千首时，用户
     * 「打开 App 就卡一下」「列表自己刷一下」都来自这里——而绝大多数时候曲库里
     * 根本没变。这里用「时间 + 指纹」双条件判断，两个都成立才跳过：
     *
     *  - 距上次扫描不足 [AUTO_SCAN_MIN_INTERVAL_MS]；
     *  - 媒体库指纹（最新 _ID : 总条数）与上次一致。
     *
     * 指纹取不到（权限被回收 / ROM 异常）一律不跳过：宁可慢一次，也不能漏歌。
     * 只有 `auto = true` 走这里 —— 用户点「扫描」、改范围、增删目录都是 `auto = false`，
     * 那些场景必须真实执行。
     */
    private suspend fun autoScanCanBeSkipped(): Boolean {
        val current = withContext(Dispatchers.IO) { repository.libraryFingerprint() }
        return shouldSkipAutoScan(
            lastScanAt = prefs.lastScanAt,
            lastFingerprint = prefs.lastScanFingerprint,
            now = System.currentTimeMillis(),
            currentFingerprint = current,
        )
    }

    /**
     * 扫描成功后记录指纹与时间，供下次冷启动判断要不要跳过。
     *
     * 全盘扫描时 MediaStore 那次 query 已经顺带算出了指纹（最新 _ID : 总行数），
     * 直接用，不再为「记一笔」单独拉一次全表 cursor；指定目录模式（没跑 MediaStore）
     * 或查询失败时回退到独立查询。
     */
    private suspend fun rememberScanFingerprint(fingerprintFromScan: String) {
        val fp = fingerprintFromScan.ifBlank {
            withContext(Dispatchers.IO) { repository.libraryFingerprint() }
        }
        if (fp.isNotBlank()) prefs.lastScanFingerprint = fp
        prefs.lastScanAt = System.currentTimeMillis()
    }

    /**
     * 把本次扫描结果增量写入曲库，并返回带曲库主键的歌曲列表。
     *
     * 与旧实现的关键差别：**不再 `DELETE FROM` 再全量插入**。做法是
     *  1. 已存在的 uri 走 UPDATE（主键保持不变 → 收藏 / 歌单 / 队列 / 歌词偏移全部不受影响）；
     *  2. 新出现的 uri 走 INSERT；
     *  3. 本轮没见到的行置 `missingSince`（软删），而不是删行——文件被移走又放回来、
     *     或外置存储暂时挂载失败时，用户数据不会丢。
     */
    private suspend fun persistSongs(raw: List<Song>, scanStart: Long, autoScan: Boolean): List<Song> = withContext(Dispatchers.IO) {
        val dao = db.songDao()
        // 在线音源行不在扫描结果里，也不再并入本地曲库：它们仍留在 songs 表，
        // 由收藏、歌单、播放统计与队列恢复按主键读取；本地音乐只展示真实文件。
        val now = System.currentTimeMillis()
        if (raw.isEmpty()) {
            val previous = dao.localVisible().mapNotNull { row ->
                row.toSong()
            }
            if (com.luckylearning.windtone.playback.ScanPersistPolicy.shouldKeepLibraryOnEmptyScan(
                    autoScan = autoScan,
                    scannedCount = 0,
                    previousVisibleLocalCount = previous.size,
                )
            ) {
                Log.i(TAG, "自动扫描结果为空且曲库仍有 ${previous.size} 首，保留现有曲库（存储可能尚未就绪）")
                session.folders.refreshFolderCounts()
                return@withContext previous
            }
            db.withTransaction {
                dao.markMissing(scanStart, now)
            }
            session.folders.refreshFolderCounts()
            return@withContext emptyList()
        }
        val folderIdByDocId = session.folders.folders.associate { it.docId to it.id }
        val out = ArrayList<Song>(raw.size)

        db.withTransaction {
            val existing = dao.allIdUri().associate { it.uri to it.id }
            // 四列元数据只补空、不清值：快扫拿不到流派/年份时，不该抹掉上次深扫读到的标签
            val metaByUri = dao.allMeta().associateBy { it.uri }
            // 用户主动「移出曲库」的歌：整行跳过，既不更新也不重置排除标记，
            // 于是重扫之后它们仍然不会回到曲库（这正是与「软删」的区别所在）。
            val excluded = dao.excludedUris().toSet()
            // 批量落库：逐条 insert/update 在 3000 首时是 3000 次独立 SQL 与协程调度，
            // 虽已在同一事务里省掉 fsync，常数仍可观。这里把新歌 / 旧歌分两组，
            // 各一次批量调用；Room 的 insertAll 返回 rowid 列表，按顺序回填 dbId。
            val newRows = ArrayList<SongEntity>()
            val updateRows = ArrayList<SongEntity>()
            // raw[i] 的结果主键；-1 表示被 excluded 跳过，不进输出列表
            val ids = LongArray(raw.size) { -1L }
            // 「新增行」在 raw 中的位置，顺序与 newRows 严格一致
            val newPositions = ArrayList<Int>()

            for ((i, song) in raw.withIndex()) {
                if (song.stableKey in excluded) continue
                val folderId = song.folderPath?.let { folderIdByDocId[it] }
                val oldId = existing[song.stableKey]
                val row = song.toEntity(oldId ?: 0L, folderId)
                    .copy(lastSeenAt = scanStart, missingSince = 0L)
                    .keepKnownMeta(metaByUri[song.stableKey])
                if (oldId == null) {
                    newRows.add(row)
                    newPositions.add(i)
                } else {
                    updateRows.add(row)
                    ids[i] = oldId
                }
            }

            val newIds = if (newRows.isEmpty()) emptyList() else dao.insertAll(newRows)
            newPositions.forEachIndexed { n, pos -> ids[pos] = newIds.getOrElse(n) { 0L } }
            if (updateRows.isNotEmpty()) dao.updateAll(updateRows)

            for ((i, song) in raw.withIndex()) {
                if (ids[i] == -1L) continue
                out.add(song.copy(dbId = ids[i]))
            }
            dao.markMissing(scanStart, now)
            // 扫描对账只处理本地来源（见 markMissing 的注释）；在线行不进入本地内存曲库。
            session.folders.refreshFolderCounts()
        }
        out
    }

    /**
     * 取消正在进行的扫描并复位状态。
     * 目录列表、扫描范围发生任何变化时都要先调用，避免旧扫描把过期结果写回曲库/缓存。
     */
    internal fun cancelScan() {
        scanJob?.cancel()
        scanJob = null
        _library.update { if (!it.scanning) it else it.copy(scanning = false, statusText = "") }
    }

    /**
     * 回到「等待选择扫描范围」：清空本地扫描结果，**完整保留**用户数据
     * （`song_state` 收藏/统计/偏移、`playlist_songs` 歌单关联、`queue_songs` 队列及 `ONLINE` 在线曲目）。
     */
    internal fun clearLibraryForScopeReset() {
        PinyinIndex.build(emptyList())
        playback.setLibrarySongs(emptyList())
        _library.update {
            it.copy(
                scanScope = ScanScope.UNSET,
                folderCount = session.folders.folders.size,
                folderUris = session.folders.folderUriList(),
                folders = session.folders.folderItemList(),
                songs = emptyList(),
                visible = emptyList(),
                letterIndex = emptyMap(),
                groups = emptyList(),
                selectedGroup = null,
                detailSongs = emptyList(),
                skippedUnsupported = 0,
                lyricsCount = 0,
                scanning = false,
                statusText = "",
            )
        }
        scope.launch {
            val (remainingOnline, statesAfter) = withContext(Dispatchers.IO) {
                val songDao = db.songDao()
                val stateDao = db.songStateDao()
                val now = System.currentTimeMillis().coerceAtLeast(1L)
                db.withTransaction {
                    songDao.resetLocalPreservingUserData(now)
                    session.folders.refreshFolderCounts()

                    val statesNow = stateDao.all()
                    val stateById = statesNow.associateBy { it.songId }
                    val onlineVisible = songDao.onlineVisible().mapNotNull { it.toSong(stateById[it.id]) }
                    onlineVisible to statesNow
                }
            }
            index.replaceStates(statesAfter)
            // 只恢复在线行的主键/来源索引，供收藏与统计使用；本地内存曲库保持为空，
            // 不再把 ONLINE 行装回本地音乐列表。
            if (remainingOnline.isEmpty()) index.clearIds() else index.rebuild(remainingOnline)
            refreshGroups()
            session.playlists.refreshPlaylists()
            refreshStats()
        }
        refreshGroups()
    }

    /** 应用歌曲列表：状态装载 → 信息覆盖 → 排序 → 拼音索引 → 分组 */
    private suspend fun applyLibrary(
        raw: List<Song>,
        skipped: Int,
        fromCache: Boolean,
        /** 冷启动首次读库时已取到的状态行，避免紧接着再查一遍 song_state */
        preloadedStates: List<SongStateEntity>? = null,
    ) {
        // 每曲状态（收藏 / 标签覆盖 / 歌词偏移）一次读全，之后同步可用；
        // 收藏键顺带从库里取全（含不在本地内存曲库里的在线曲），
        // 否则重扫落地后 `favoriteUris = favs` 会把在线收藏从红心集合里冲掉。
        val (states, dbFavoriteKeys) = if (preloadedStates != null) {
            val favKeys = withContext(Dispatchers.IO) {
                db.songStateDao().favoriteStableKeys().toSet()
            }
            preloadedStates to favKeys
        } else {
            withContext(Dispatchers.IO) {
                val stateDao = db.songStateDao()
                stateDao.all() to stateDao.favoriteStableKeys().toSet()
            }
        }
        com.luckylearning.windtone.diag.HomeLoadTrace.once("local:states-read")
        index.replaceStates(states)
        // 信息覆盖 + 排序 + 拼音索引都是纯 CPU 活（万首库上百毫秒），必须在 Default 跑：
        // 旧实现调用方是 scope.launch（Main.immediate），这几步会直接卡冷启动首帧。
        // 排序方式按**当前视图**取（v1.1.4 排序下沉）；老用户新键缺失时会继承旧的全局值。
        val view = _library.value.view
        val currentSort = prefs.sortOrder(view.name, view.defaultSort)
        val currentReversed = prefs.sortReversed
        val sorted = withContext(Dispatchers.Default) {
            // 流派 / 年代 / 合辑艺人 / 碟号自 v8 起是 songs 表的列，装载时随行读出，
            // 不必再向 Prefs 侧 JSON 缓存 overlay 三次（旧实现每首歌要 copy 三遍）
            val decorated = raw.map { song ->
                val st = index.stateOf(song.dbId) ?: return@map song
                song.copy(
                    title = st.overrideTitle?.takeIf { it.isNotBlank() } ?: song.title,
                    artist = if (st.overrideArtist != null) st.overrideArtist else song.artist,
                    album = if (st.overrideAlbum != null) st.overrideAlbum else song.album,
                )
            }
            val ordered = repository.sort(decorated, currentSort, currentReversed)
            PinyinIndex.build(ordered)
            ordered
        }
        com.luckylearning.windtone.diag.HomeLoadTrace.once("local:sorted-ready")

        // uri → 曲库主键索引：持久化边界全靠它把界面上的 uri 换算成 songId。
        // 留在当前线程写（index 内部是普通 Map，别和主线程的读并发）。
        index.rebuild(sorted)

        // 三路并集：本地内存曲库（当前可见行）、库里全部已收藏稳定键（含在线曲）、云盘收藏
        val favs = sorted.filter { index.stateOf(it.dbId)?.favorite == true }.map { it.stableKey }.toSet() +
            dbFavoriteKeys + AliyunTrackStore(app).favoriteKeys()

        // 重活全部在进入 update 之前算完：
        // update 的 lambda 走 CAS 重试，若在里面做全量搜索会被重复执行。
        val query = _library.value.query
        val filter = _library.value.formatFilter
        val currentGroup = _library.value.selectedGroup
        val (visible, filtered) = withContext(Dispatchers.Default) {
            val filteredSongs = applyLibraryFormatFilter(sorted, filter)
            searchSongs(filteredSongs, query) to filteredSongs
        }
        val letters = withContext(Dispatchers.Default) { buildLetterIndex(visible) }
        com.luckylearning.windtone.diag.HomeLoadTrace.once("local:visible-ready")
        // 重扫完成时若用户正停在某个分组详情（例如文件夹详情），详情列表也要跟着刷新，
        // 否则列表页数字变了、点进去还是旧清单。
        val detail = if (currentGroup != null) {
            withContext(Dispatchers.Default) { detailSongsFor(view, currentGroup, filtered) }
        } else {
            _library.value.detailSongs
        }

        _library.update {
            it.copy(
                songs = sorted,
                formatFilter = filter,
                sortOrder = currentSort,
                sortReversed = currentReversed,
                visible = visible,
                letterIndex = letters,
                detailSongs = if (currentGroup != null) detail else it.detailSongs,
                scanning = false,
                skippedUnsupported = skipped,
                lyricsCount = sorted.count { s -> s.lrcUri != null },
                deepScan = repository.deepScanEnabled(),
                scanScope = prefs.scanScope,
                folderCount = session.folders.folders.size,
                folderUris = session.folders.folderUriList(),
                folders = session.folders.folderItemList(),
                statusText = "",
                favoriteUris = favs,
                // 装载给出了结论（本批结果已上界面，哪怕是空结果）——桌面入口可以动手了
                libraryLoaded = true,
                // 非冷启动路径（如重扫）也在这批结果落地时补上首页最近两块；
                // 若全量歌单刷新已算出更完整的结果（含在线曲），不要回退覆盖它。
                extraRecent = it.extraRecent.ifEmpty { recentSongsFromStates(sorted, states) },
                extraRecentlyAdded = it.extraRecentlyAdded.ifEmpty { recentlyAddedSongs(sorted) },
            )
        }
        playback.setLibrarySongs(sorted)
        refreshGroups()
        session.playlists.refreshPlaylists()
        com.luckylearning.windtone.diag.HomeLoadTrace.once(
            "local:library-applied",
            "songs=${sorted.size} fromCache=$fromCache",
        )
    }


    /** 当前格式筛选下的浏览列表（歌曲/分组共用）；搜索再叠在其上 */
    private fun browseSongs(songs: List<Song> = _library.value.songs): List<Song> =
        applyLibraryFormatFilter(songs, _library.value.formatFilter)

    /** 搜索叠在格式筛选上：先格式、再关键字 */
    private fun visibleOf(songs: List<Song>, query: String): List<Song> =
        searchSongs(browseSongs(songs), query)

    internal fun searchSongs(songs: List<Song>, query: String): List<Song> =
        LibrarySearch.search(songs, query)

    /** 首字母 → 首个下标（A-Z 索引导航）；用 LinkedHashMap 保持字母顺序 */
    internal fun buildLetterIndex(list: List<Song>): Map<Char, Int> =
        LibrarySearch.letterIndex(list)

    /**
     * 搜索输入。
     * 输入框即时回显，但列表过滤延迟 140ms —— 原先每按一个键就要对全库做一次
     * O(n) 过滤（外加每首两次拼音查表）并重建字母索引，长库输入明显发涩。
     */
    override fun setQuery(q: String) {
        _library.update { it.copy(query = q) }
        searchJob?.cancel()
        searchJob = scope.launch {
            delay(140L)
            val songs = _library.value.songs
            val filter = _library.value.formatFilter
            val groupView = _library.value.view.isGroupView()
            val (visible, letters) = withContext(Dispatchers.Default) {
                val v = searchSongs(applyLibraryFormatFilter(songs, filter), q)
                v to buildLetterIndex(v)
            }
            _library.update { it.copy(visible = visible, letterIndex = letters) }
            // 分组视图显示的是 groups 而非 visible：同步按标题过滤分组，
            // 否则输入关键词时分组列表没有反应。
            if (groupView) refreshGroups()
        }
    }


    override fun setFormatFilter(filter: LibraryFormatFilter) {
        prefs.libraryFormatFilter = filter
        // 重计算（全库过滤 + 字母索引）移到 Default，主线程只立即写入轻量状态。
        val generation = ++browseGeneration
        browseJob?.cancel()
        browseJob = scope.launch {
            val songs = _library.value.songs
            val query = _library.value.query
            // 尚未写入 StateFlow，不能走 browseSongs（它读的是旧 filter）
            val (visible, letters) = withContext(Dispatchers.Default) {
                val v = searchSongs(applyLibraryFormatFilter(songs, filter), query)
                v to buildLetterIndex(v)
            }
            if (generation != browseGeneration) return@launch
            _library.update {
                it.copy(
                    formatFilter = filter,
                    visible = visible,
                    letterIndex = letters,
                    selectedGroup = null,
                    detailSongs = emptyList(),
                )
            }
            // 必须在状态写入之后刷新分组：refreshGroups 读取的是当前 formatFilter，
            // 以前在异步过滤前就调用，分组计数一直按旧筛选（或未筛选）算。
            refreshGroups()
        }
    }

    override fun setSort(order: SortOrder) {
        // 只改**当前视图**的排序（v1.1.4 排序下沉）：在专辑里选「按歌手」，
        // 歌曲列表的「按标题」不受影响。
        prefs.setSortOrder(_library.value.view.name, order)
        applySort(order, prefs.sortReversed)
    }

    /** setSort / toggleSortDirection 共用的重排：全库排序 + 过滤 + 字母索引移到 Default。 */
    private fun applySort(order: SortOrder, reversed: Boolean) {
        val generation = ++browseGeneration
        browseJob?.cancel()
        browseJob = scope.launch {
            val source = _library.value.songs
            val query = _library.value.query
            val filter = _library.value.formatFilter
            val (sorted, visible, letters) = withContext(Dispatchers.Default) {
                val s = repository.sort(source, order, reversed)
                val v = searchSongs(applyLibraryFormatFilter(s, filter), query)
                Triple(s, v, buildLetterIndex(v))
            }
            if (generation != browseGeneration) return@launch
            _library.update {
                it.copy(
                    sortOrder = order,
                    sortReversed = reversed,
                    songs = sorted,
                    visible = visible,
                    letterIndex = letters,
                )
            }
            playback.setLibrarySongs(sorted)
            refreshGroups()
        }
    }

    override fun toggleSortDirection() {
        val next = !prefs.sortReversed
        prefs.sortReversed = next
        applySort(_library.value.sortOrder, next)
    }

    // ---------------------------------------------------------- 视图切换

    override fun setView(view: LibraryView) {
        prefs.libraryView = view.name
        // 每个视图带着自己那份排序进来（v1.1.4 排序下沉）：从「专辑」切回「歌曲」时，
        // 歌曲列表要按歌曲自己的排序重排，而不是留着专辑刚选的那个。
        val order = prefs.sortOrder(view.name, view.defaultSort)
        // 视图与清理状态同步落地，保证点击即时响应；全库排序 + 索引移到 Default。
        _library.update {
            it.copy(
                view = view,
                sortOrder = order,
                selectedGroup = null,
                selectedPlaylist = null,
                detailSongs = emptyList(),
            )
        }
        // 手动切视图就不再记「从哪来」：返回时按当前视图的层级走
        groupReturnView = null
        val generation = ++browseGeneration
        browseJob?.cancel()
        browseJob = scope.launch {
            val source = _library.value.songs
            val query = _library.value.query
            val filter = _library.value.formatFilter
            val result = withContext(Dispatchers.Default) {
                val sorted = repository.sort(source, order, prefs.sortReversed)
                val v = searchSongs(applyLibraryFormatFilter(sorted, filter), query)
                Triple(sorted, v, buildLetterIndex(v))
            }
            if (generation != browseGeneration) return@launch
            _library.update {
                it.copy(
                    songs = result.first,
                    visible = result.second,
                    letterIndex = result.third,
                    sortReversed = prefs.sortReversed,
                )
            }
            playback.setLibrarySongs(result.first)
            if (view.isGroupView()) refreshGroups()
            if (view == LibraryView.PLAYLIST) session.playlists.refreshPlaylists()
        }
    }

    internal fun refreshGroups() {
        val view = _library.value.view
        // 整库 groupBy + 拼音排序，在万首级曲库上是几十到上百毫秒的活。原先这里由
        // Compose 点击回调（切视图 / 改排序 / 改格式筛选）直接调用 → 落在主线程；
        // 同文件 applyLibrary / setQuery 都刻意切了 Dispatchers.Default，这里是漏改。
        // 改为 Default 计算，并用代际号丢弃「先发后到」的过期结果。
        val snapshot = _library.value
        val generation = ++groupGeneration
        scope.launch(Dispatchers.Default) {
        val songs = applyLibraryFormatFilter(snapshot.songs, snapshot.formatFilter)
        val groups: List<GroupInfo> = if (songs.isEmpty()) emptyList() else when (view) {
            LibraryView.ALBUM -> songs.groupBy { it.albumOrUnknown }.map { (k, list) ->
                GroupInfo(k, k, list.firstOrNull()?.artistOrUnknown.orEmpty(), list.size, list.first())
            }
            LibraryView.ARTIST -> songs.groupBy { it.artistOrUnknown }.map { (k, list) ->
                GroupInfo(k, k, "${list.size} 首", list.size, list.first())
            }
            LibraryView.ALBUM_ARTIST -> buildAlbumArtistGroups(songs)
            LibraryView.GENRE -> buildGenreGroups(songs)
            LibraryView.YEAR -> buildYearGroups(songs)
            // 文件夹视图只列真实存在的目录：拿不到目录路径的歌曲（媒体库没给 path）
            // 会被归到「未知目录」，这类分组没有可操作的对象，直接不展示。
            // 分组键用完整路径（两个同名目录不会被合并），标题只显示**最后一个文件夹名字**
            // ——全盘扫描下 path 是 /storage/emulated/0/Music/华语，页面上只显示「华语」。
            // 有多个目录的叶名相同时，副标题带父路径消歧（如「Music · 12 首」）。
            LibraryView.FOLDER -> {
                val byLabel = songs.groupBy { it.folderLabel }.filterKeys { it != UNKNOWN_FOLDER_LABEL }
                val dupNames = byLabel.keys
                    .groupingBy { folderDisplayName(it) }
                    .eachCount()
                    .filterValues { it > 1 }
                    .keys
                byLabel.map { (k, list) ->
                    val name = folderDisplayName(k)
                    val sub = if (name in dupNames) "${folderParentHint(k)} · ${list.size} 首" else "${list.size} 首"
                    GroupInfo(k, name, sub, list.size, list.first())
                }
            }
            else -> emptyList()
        }
        // 分组列表的顺序也跟着当前视图走（v1.1.4 排序下沉）。
        // 「名称类」排序（TITLE / ALBUM / ARTIST）在各自视图下分别表示
        // 文件夹名 / 专辑名 / 歌手名，统一走拼音首字母序 —— 也正是原来的固定行为，
        // 所以默认值下这里与重构前完全一致。
        val order = prefs.sortOrder(view.name, view.defaultSort)
        val reversed = snapshot.sortReversed
        val ordered = when {
            // 年代默认按年份数字降序（未知垫底）；其它排序仍跟通用分支
            view == LibraryView.YEAR && order != SortOrder.DATE_ADDED -> sortYearGroups(groups)
            else -> when (order) {
            // 文件夹视图：按完整路径排（同名目录靠它才稳定）
            SortOrder.FOLDER_PATH -> groups.sortedBy { it.key.lowercase() }
            // 以组内代表曲目的添加时间为准（组内最新一首大致反映这个分组的“新”度）
            SortOrder.DATE_ADDED -> groups.sortedByDescending { it.sample?.dateAdded ?: 0L }
            else -> groups.sortedWith(compareBy({ PinyinIndex.initialOf(it.title) }, { it.title.lowercase() }))
        
            }.let { if (reversed) it.asReversed() else it }
        }
        // 搜索框在分组视图下按「分组标题」过滤（文本 / 全拼 / 首字母），与歌曲视图的
        // visible 过滤各管各的——分组视图显示的是 groups，不叠加这一层就会「搜了没反应」。
        val shown = LibrarySearch.searchGroups(ordered, snapshot.query)
        if (generation != groupGeneration) return@launch
        _library.update { if (it.groups == shown) it else it.copy(groups = shown) }
        }
    }

    override fun openGroup(group: GroupInfo) {
        val pool = browseSongs()
        val songs = detailSongsFor(_library.value.view, group, pool)
        _library.update { it.copy(selectedGroup = group, detailSongs = songs) }
    }

    /** 某个分组在当前视图 + 当前格式筛选下的曲目列表（openGroup 与重扫刷新详情共用） */
    private fun detailSongsFor(view: LibraryView, group: GroupInfo, pool: List<Song>): List<Song> =
        when (view) {
            LibraryView.ALBUM -> sortAlbumSongs(
                pool.filter { it.albumOrUnknown == group.key },
            )
            LibraryView.ARTIST -> sortArtistAlbumSongs(
                pool.filter { it.artistOrUnknown == group.key },
            )
            LibraryView.ALBUM_ARTIST -> sortArtistAlbumSongs(
                pool.filter { it.albumArtistOrUnknown() == group.key },
            )
            LibraryView.GENRE -> pool
                .filter { it.genreOrUnknown() == group.key }
                .sortedWith(compareBy({ it.artistOrUnknown.lowercase() }, { it.title.lowercase() }))
            LibraryView.YEAR -> pool
                .filter { it.yearOrUnknown() == group.key }
                .sortedWith(compareBy({ it.artistOrUnknown.lowercase() }, { it.albumOrUnknown.lowercase() }, { it.title.lowercase() }))
            else -> pool
                .filter { it.folderLabel == group.key }
                .sortedWith(compareBy { it.displayName.lowercase() })
        }

    /** 「查看专辑 / 查看歌手」进来之前停在哪个视图；null = 正常从同一视图点开 */
    private var groupReturnView: LibraryView? = null

    override fun openGroupFrom(view: LibraryView, group: GroupInfo) {
        val origin = _library.value.view
        if (view != origin) setView(view)
        groupReturnView = if (view != origin) origin else null
        openGroup(group)
    }

    override fun closeGroup() {
        val back = groupReturnView
        groupReturnView = null
        // 从别的视图跳过来的：返回要回到那个视图，而不是停在专辑 / 歌手列表
        if (back != null) {
            setView(back)
            return
        }
        _library.update { it.copy(selectedGroup = null, detailSongs = emptyList()) }
    }

    // ---------------------------------------------------------- 删除歌曲文件

    /** 等待系统删除确认（Android 11+ 媒体库文件）结果的挂起歌曲 */
    private var pendingDelete: Song? = null

    /**
     * 删除歌曲文件。
     *
     * Android 11+ 的媒体库文件会返回一个 [IntentSender]，需要 UI 层启动系统确认框，
     * 用户同意后系统代删，结果经 [onSystemDeleteResult] 回来；
     * 其余来源（SAF 文档 / 深度扫描路径 / 旧版媒体库）直接在 IO 线程删。
     */
    override fun deleteSong(song: Song, launchSystemConfirm: (android.content.IntentSender) -> Unit) {
        scope.launch {
            val sender = withContext(Dispatchers.IO) {
                runCatching { SongDeleter.prepareSystemConfirm(app, song) }.getOrNull()
            }
            if (sender != null) {
                pendingDelete = song
                launchSystemConfirm(sender)
            } else {
                val ok = withContext(Dispatchers.IO) { SongDeleter.deleteNow(app, song) }
                afterDelete(song, ok)
            }
        }
    }

    /** 系统确认框关闭后的回调：resultOk 为 true 表示系统已删除文件 */
    override fun onSystemDeleteResult(resultOk: Boolean) {
        val song = pendingDelete
        pendingDelete = null
        if (song != null) afterDelete(song, resultOk)
    }

    /** 等待系统**批量**删除确认（Android 11+ 媒体库文件）的挂起歌曲 */
    private var pendingBulkDelete: List<Song> = emptyList()

    /**
     * 批量删除文件（多选态的「删除文件」）。
     *
     * 与单选删除是同一条通道，区别在媒体库文件可以**一次请求带多个 URI**：
     * Android 11+ 只弹一个确认框，用户点一下就删完（见
     * [SongDeleter.prepareSystemConfirmMany]）。第一次实现里逐首调
     * `prepareSystemConfirm`，结果是要用户连点 N 次确认，中途取消还会留下"删了一半"。
     *
     * 混合来源（媒体库 + SAF + 深度扫描路径）时，系统只管媒体库那部分，
     * 剩下的在系统确认返回后自己删——见 [onSystemBulkDeleteResult]。
     *
     * 注意：本方法**刻意不在 [LibraryActions] 接口上**，而是由 `LibraryViewModel`
     * 直接声明——它的默认值 `selectedSongs()` 依赖实例状态，接口默认值无法表达。
     */
    internal fun bulkDeleteFiles(
        songs: List<Song>,
        launchSystemConfirm: (android.content.IntentSender) -> Unit,
    ) {
        if (songs.isEmpty()) return
        scope.launch {
            val sender = withContext(Dispatchers.IO) {
                runCatching { SongDeleter.prepareSystemConfirmMany(app, songs) }.getOrNull()
            }
            if (sender != null) {
                pendingBulkDelete = songs
                launchSystemConfirm(sender)
            } else {
                val deleted = withContext(Dispatchers.IO) { songs.filter { SongDeleter.deleteNow(app, it) } }
                afterBulkDelete(songs, deleted)
            }
        }
    }

    /** 批量系统确认框关闭后的回调 */
    override fun onSystemBulkDeleteResult(resultOk: Boolean) {
        val songs = pendingBulkDelete
        pendingBulkDelete = emptyList()
        if (songs.isEmpty()) return
        if (!resultOk) {
            pushMessage("已取消删除")
            session.selection.exitSelection()
            return
        }
        scope.launch {
            // 系统代删的只有媒体库文件；SAF 文档与深度扫描路径它管不到，这里补上。
            val rest = withContext(Dispatchers.IO) {
                songs.filter { it.source != SongSource.MEDIA_STORE }
                    .filter { SongDeleter.deleteNow(app, it) }
            }
            afterBulkDelete(songs, songs.filter { it.source == SongSource.MEDIA_STORE } + rest)
        }
    }

    /**
     * 批量文件删除收尾：已删掉的从库里连根清掉，未删成的保留（很可能就是权限被拒）。
     *
     * 无论成败都**退出多选态**——刚做完一次批量删除还留着勾选，很容易让人以为
     * 还得再点一次，或者顺手把已删的歌再操作一遍。
     */
    private fun afterBulkDelete(attempted: List<Song>, deleted: List<Song>) {
        scope.launch {
            if (deleted.isNotEmpty()) {
                playback.removeFromQueue(deleted)
                val ids = deleted.mapNotNull { idOf(it) }
                withContext(Dispatchers.IO) {
                    if (ids.isNotEmpty()) db.songDao().deleteByIds(ids)
                    deleted.forEach { CoverRepository.evict(it) }
                }
                index.removeUris(deleted.map { it.stableKey })
                index.dropStates(ids.toSet())
                applyRemovedFromMemory(deleted)
            }
            session.selection.exitSelection()
            pushMessage(
                when {
                    deleted.isEmpty() -> UserFacingCopy.withNext(
                        "删除失败：存储拒绝了该操作",
                        "用系统文件管理删除，或确认本应用对该目录有写权限",
                    )
                    deleted.size < attempted.size ->
                        "已删除 ${deleted.size} 个文件，${attempted.size - deleted.size} 个被存储拒绝"
                    else -> "已删除 ${deleted.size} 个文件"
                }
            )
        }
    }

    /** 文件已删（或删除失败）后：清播放队列、清缓存与统计联动、更新界面 */
    private fun afterDelete(song: Song, ok: Boolean) {
        if (!ok) {
            pushMessage(UserFacingCopy.withNext(
                "删除「${song.title}」失败：存储拒绝了该操作",
                "用系统文件管理删除，或确认本应用对该目录有写权限",
            ))
            return
        }
        scope.launch {
            val key = song.stableKey
            // 1) 从播放队列里移除；若删的是当前曲目，ExoPlayer 会自动跳到下一首
            playback.removeFromQueue(listOf(song))
            // 2) 删曲库行：收藏 / 播放统计 / 歌单关联 / 队列条目全部由外键级联清除，
            //    不再逐个表手写 delete（旧实现漏掉任何一处都会留下脏数据）
            val songId = idOf(song)
            withContext(Dispatchers.IO) {
                songId?.let { db.songDao().deleteById(it) }
                CoverRepository.evict(song)
            }
            index.removeUri(key)
            if (songId != null) index.dropStates(listOf(songId))
            // 3) 更新内存状态（songs 本身已排序，过滤后顺序不变，无需重排）
            applyRemovedFromMemory(listOf(song))
            pushMessage("已删除「${song.title}」")
        }
    }

    // ---------------------------------------------------------- 收藏

    override fun toggleFavorite(song: Song) {
        // 落盘 / 索引 / Snackbar / 变更广播统一走 FavoriteToggle；
        // favoriteUris 与「我的收藏」列表由 LibraryViewModel 订阅 changes 对齐。
        scope.launch {
            (app as com.luckylearning.windtone.MusicApp).container.favorites.toggleSong(song)
        }
    }

    // ---------------------------------------------------------- 设置页

    /**
     * 刷新播放统计概览（一条 SQL 出四项）。
     *
     * 代际保护：并发调用时只让**最后一次**的结果落地。否则「先发后到」的旧快照会把
     * 界面上的数字改回去 —— 用户看到的就是数字在两个值之间来回跳。
     */
    internal fun refreshStats() {
        val generation = ++statsGeneration
        scope.launch {
            val stats = withContext(Dispatchers.IO) {
                val s = runCatching { db.songStateDao().summary() }.getOrNull()
                PlayStats(
                    listenedSongs = s?.listenedSongs ?: 0,
                    totalPlays = s?.totalPlays ?: 0L,
                    totalListenedMs = s?.totalListenedMs ?: 0L,
                    favorites = s?.favorites ?: 0,
                )
            }
            // 查询期间又有新的 refreshStats 发出 → 这份结果已过期，直接丢弃。
            if (generation != statsGeneration) return@launch
            _library.update { if (it.playStats == stats) it else it.copy(playStats = stats) }
        }
    }

    /** 清空播放次数与收听时长，但保留收藏与本地标签编辑 */
    override fun clearPlayStats() {
        scope.launch {
            // 先丢弃还没落库的累计时长，否则它会在重置之后又被写回去
            playback.resetListenAccumulator()
            withContext(Dispatchers.IO) {
                db.songStateDao().resetStats()
                // 收听报告的小时桶也必须一起清，否则"已清空统计"之后报告还在
                db.listenLogDao().clear()
            }
            index.transformStates { it.copy(playCount = 0, lastPlayedAt = 0L, playedMs = 0L) }
            session.playlists.refreshPlaylists()
            session.reports.loadReport()
            pushMessage("播放统计已清空（收藏保留）")
        }
    }

    // ---------------------------------------------------------- 搜索历史

    override fun submitSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching { SearchHistoryStore.record(db, q) }
            }
            reloadSearchHistory()
        }
    }

    override fun clearSearchHistory() {
        scope.launch {
            withContext(Dispatchers.IO) { SearchHistoryStore.clear(db) }
            _library.update { it.copy(searchHistory = emptyList()) }
        }
    }

    /** 重新装载搜索历史 */
    private suspend fun reloadSearchHistory() {
        val history = withContext(Dispatchers.IO) { SearchHistoryStore.recent(db) }
        _library.update { if (it.searchHistory == history) it else it.copy(searchHistory = history) }
    }

    /**
     * 把一批歌从**内存状态**里摘掉（曲库列表、详情、歌单、队列、最近/最常/收藏）。
     *
     * 三处调用者（删文件 / 移除目录 / 移出曲库）对数据库做的事不同，但对内存做的事
     * 完全一样——以前这段逻辑抄了三遍，任何一处漏了 "extraFavorites" 之类的新字段
     * 就会出现"删了歌但收藏页还挂着"的幽灵行。
     */
    internal fun applyRemovedFromMemory(removed: List<Song>) {
        val keys = removed.map { it.stableKey }.toSet()
        if (keys.isEmpty()) return
        playback.onSongsRemoved(removed)
        val songs = _library.value.songs.filterNot { it.stableKey in keys }
        val query = _library.value.query
        val visible = visibleOf(songs, query)
        // 字母索引在外层算好：放进 update 的 lambda 会随 CAS 重试反复执行。
        val letters = buildLetterIndex(visible)
        _library.update {
            it.copy(
                songs = songs,
                visible = visible,
                letterIndex = letters,
                lyricsCount = songs.count { s -> s.lrcUri != null },
                detailSongs = it.detailSongs.filterNot { s -> s.stableKey in keys },
                playlistSongs = it.playlistSongs.filterNot { s -> s.stableKey in keys },
                extraRecent = it.extraRecent.filterNot { s -> s.stableKey in keys },
                extraRecentlyAdded = it.extraRecentlyAdded.filterNot { s -> s.stableKey in keys },
                extraMostPlayed = it.extraMostPlayed.filterNot { s -> s.stableKey in keys },
                extraFavorites = it.extraFavorites.filterNot { s -> s.stableKey in keys },
                selection = SelectionMath.drop(it.selection, keys),
            )
        }
        refreshGroups()
        session.playlists.refreshPlaylists()
    }

    private fun pushMessage(text: String) = session.pushMessage(text)

    /** 取歌曲的曲库主键；索引里没有（理论不该发生）返回 null */
    private fun idOf(song: Song): Long? = session.idOf(song)

    // ---------------------------------------------------------------- 常量

    companion object {
        private const val TAG = "LibraryViewModel"

        /**
         * 冷启动自动扫描的最小间隔。
         * 在这段时间内、且曲库指纹没变时跳过自动扫描；手动扫描不受限制。
         * 10 分钟是个折中：足够躲开「反复开关 App」的重复扫描，又不至于让新下载的歌
         * 等太久才出现（用户也可以随时下拉/点扫描立即刷新）。
         */
        private const val AUTO_SCAN_MIN_INTERVAL_MS = 10 * 60 * 1000L

        /**
         * 冷启动自动扫描的跳过判定（纯函数，便于单测）。
         *
         * 两个条件同时成立才跳过：距上次扫描不足 [AUTO_SCAN_MIN_INTERVAL_MS]，
         * 且曲库指纹与上次完全一致。指纹为空（拿不到 / 从未记录）时不跳过 ——
         * 宁可多扫一次，也不能因为查询失败就把新歌漏在曲库外。
         */
        internal fun shouldSkipAutoScan(
            lastScanAt: Long,
            lastFingerprint: String,
            now: Long,
            currentFingerprint: String,
        ): Boolean {
            if (lastScanAt <= 0L) return false
            if (now - lastScanAt !in 0 until AUTO_SCAN_MIN_INTERVAL_MS) return false
            if (lastFingerprint.isBlank() || currentFingerprint.isBlank()) return false
            return lastFingerprint == currentFingerprint
        }
    }
}

/** 文件夹维度缺失时的兜底标签，只用于内部分组，不在 UI 中展示 */
private const val UNKNOWN_FOLDER_LABEL = "未知目录"

/** 按 [GroupInfo] 列表展示（而非逐首歌曲）的视图。搜索需按分组标题过滤 groups。 */
internal fun LibraryView.isGroupView(): Boolean = when (this) {
    LibraryView.ALBUM, LibraryView.ARTIST, LibraryView.ALBUM_ARTIST,
    LibraryView.GENRE, LibraryView.YEAR, LibraryView.FOLDER -> true
    else -> false
}

// internal 而非 private：视图切换（本文件的 refreshGroups / openGroup）与「移除分组扫描结果」
// （FolderController.removeFolderScanResults）要用同一个口径分组，不能各写一份——两处口径一旦
// 漂移，界面上的分组键就对不上要移除的那批歌。
/** 文件夹维度标签（分组用） */
internal val Song.folderLabel: String
    get() = when {
        folderPath != null -> folderPath
        path != null -> java.io.File(path).parent
        source == com.luckylearning.windtone.data.model.SongSource.FOLDER -> uri.derivedFolderPath()
        else -> null
    } ?: UNKNOWN_FOLDER_LABEL
