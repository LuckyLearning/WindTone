package com.luckylearning.windtone.playback

import com.luckylearning.windtone.ui.AppStrings
import com.luckylearning.windtone.R
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.luckylearning.windtone.data.CoverRepository
import com.luckylearning.windtone.data.runCatchingCancellable
import com.luckylearning.windtone.data.db.PlayerStateEntity
import com.luckylearning.windtone.data.db.QueueSongEntity
import com.luckylearning.windtone.data.aliyun.AliyunAuth
import com.luckylearning.windtone.data.aliyun.AliyunDrive
import com.luckylearning.windtone.data.aliyun.AliyunEnricher
import com.luckylearning.windtone.data.aliyun.AliyunEntry
import com.luckylearning.windtone.data.aliyun.AliyunPlaybackWindow
import com.luckylearning.windtone.data.aliyun.AliyunQueueItem
import com.luckylearning.windtone.data.aliyun.AliyunQueueSnapshot
import com.luckylearning.windtone.data.online.OnlineResolver
import com.luckylearning.windtone.data.online.OnlineTrackStore
import com.luckylearning.windtone.data.online.source.OnlineSourceRegistry
import com.luckylearning.windtone.data.online.source.Quality
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.TrackFragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 队列与播放态的持久化：以 MediaController 的真实队列为准落库、按需回读。
 *
 * 从这里拆出去的原因：原 [PlaybackEngine] 2,704 行里，这一簇是**唯一与「播放控制」
 * 无关**的部分 —— 它只关心「把当前队列写成什么样」「下次怎么摆回去」，
 * 不参与任何播放决策。拆出来之后，与持久化有关的改动不必再在一个 2,700 行文件里找。
 *
 * 仍然是 [PlaybackEngine] 的扩展而不是独立类：它们读写的是同一份队列状态
 * （`currentQueue` / `queueRestored`）与同一个 controller，抽成类就要把状态复制一份，
 * 反而制造两份真相。**拆分目标是文件长度，不是职责重划**——真正的职责重划要先拆
 * `PlayerActions`（116 个接口成员）本身，属另一件事。
 */

// ================================================================ 队列持久化

/**
 * 以 MediaController 的真实队列为准持久化。
 *
 * 队列与播放态分两张表：`queue_songs` 存顺序，`player_state` 存「当前曲 / 进度 / 循环模式」。
 * 队列整体重写（几百行的一个事务），换掉的是旧实现「把整个队列拼成一个字符串塞进
 * SharedPreferences」的做法。
 */
internal fun PlaybackEngine.saveQueue() {
    val c = controller ?: return
    // MediaController 的所有读取必须在主线程完成（v1.3.105：曾在 IO 线程读导致
    // IllegalStateException: MediaController method is called from a wrong thread）。
    val mediaIds = (0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaId }
    val stateSnapshot = playerStateSnapshot(c)
    val currentMediaId = stateSnapshot.currentMediaId
    val aliyunItems = currentQueue.mapNotNull { song ->
        val id = TrackFragment.parse(song.uri.fragment) ?: return@mapNotNull null
        val record = aliyunTracks.get(id.first, id.second)
        AliyunQueueItem(
            driveId = id.first,
            fileId = id.second,
            name = song.displayName.ifBlank { song.title },
            folderName = record?.folderName.orEmpty(),
            parentFileId = record?.parentFileId.orEmpty(),
        )
    }
    val aliyunIndex = currentQueue.indexOfFirst { TrackFragment.parse(it.uri.fragment) != null && it.stableKey == currentMediaId }
    scope.launch {
        withContext(Dispatchers.IO) {
            // 内存 SongIndex 只由本地曲库刷新与 UI playQueue 填充；车机浏览树起播、
            // 开机恢复等路径的在线曲可能还没进索引。若直接 idOf 落空，整条在线队列
            // 与 currentSongId 会被写成空，重启后只能兜底播本地曲库第一首。
            val idOf = idResolverFor(mediaIds + listOfNotNull(currentMediaId))
            val rows = mediaIds.mapIndexedNotNull { i, mid ->
                idOf(mid)?.let { QueueSongEntity(position = i, songId = it) }
            }
            val state = stateSnapshot.toEntity(idOf)
            // 解析全失败时不能 replaceAll(空)：那会把上次还能恢复的队列抹掉。
            // 云盘曲不进 songs 表，纯云盘队列本来就是 rows 为空，这时仍要写下播放态，
            // 完整顺序另存在 QueueKeyStore。
            if (mediaIds.isNotEmpty() && rows.isEmpty() && mediaIds.none { TrackFragment.cacheKeyOfMediaId(it) }) {
                Log.w(TAG, "队列落盘：${mediaIds.size} 首均未解析到主键，保留上次队列")
            } else {
                runCatchingCancellable { store.saveQueueAndState(rows, state) }
            }
            runCatchingCancellable { QueueKeyStore(app).save(mediaIds) }
            runCatchingCancellable {
                if (aliyunItems.isEmpty()) aliyunTracks.saveQueue(null)
                else aliyunTracks.saveQueue(
                    AliyunQueueSnapshot(
                        items = aliyunItems,
                        index = aliyunIndex.coerceAtLeast(0),
                        positionMs = stateSnapshot.positionMs,
                    ),
                )
            }
        }
    }
}

/**
 * mediaId → 曲库主键的解析器（须在 IO 线程调用）。
 *
 * 内存索引未命中的项按 stableKey 回表并写回 [SongIndex]，
 * 保证在线曲 / 车机浏览树起播的曲目也能正确落进 queue_songs 与 player_state。
 */
internal suspend fun PlaybackEngine.idResolverFor(mediaIds: Collection<String>): (String) -> Long? {
    val missing = mediaIds.filter { it.isNotEmpty() && index.idOf(it) == null }.distinct()
    if (missing.isNotEmpty()) {
        runCatchingCancellable { store.findByMediaIds(missing) }
            .getOrDefault(emptyMap())
            .forEach { (mid, ref) -> index.remember(mid, ref.id, ref.source) }
    }
    return { mid -> index.idOf(mid) }
}

/**
 * 按落盘的稳定键顺序重建混合队列（本地 / 在线 / 云盘）。
 * 云盘曲不在 songs 表，必须靠这份顺序才能回到关机前的位置。
 */
internal suspend fun PlaybackEngine.restoreOrderedQueue(
    c: MediaController,
    keys: List<String>,
    state: PlayerStateEntity?,
): Boolean {
    val songs = rebuildSongsFromKeys(keys)
    if (songs.isEmpty()) return false
    val currentKey = keys.getOrNull(
        songs.indexOfFirst { it.dbId != 0L && it.dbId == state?.currentSongId }.takeIf { it >= 0 }
            ?: 0,
    )
    val startIndex = songs.indexOfFirst { it.stableKey == currentKey || it.dbId == state?.currentSongId }
        .takeIf { it >= 0 } ?: 0
    val position = restoredPositionMs(state?.positionMs ?: 0L, songs[startIndex].durationMs)
    currentQueue = songs
    index.remember(songs)
    c.setMediaItems(songs.map { PlaybackConnection.toMediaItem(it) }, startIndex, position)
    applyPersistedPlayMode(c, state)
    c.prepare()
    _progress.value = com.luckylearning.windtone.state.PlaybackProgress(position, songs[startIndex].durationMs, 0L)
    syncCurrentSong(force = true)
    scheduleLyricsHeal(songs[startIndex].stableKey)
    schedulePendingWindow()
    queueRestored = true
    Log.i(TAG, "断点续播：按稳定键恢复混合队列 ${songs.size} 首，第 ${startIndex + 1} 首")
    resumeIfWanted(c)
    return true
}

internal suspend fun PlaybackEngine.rebuildSongsFromKeys(keys: List<String>): List<Song> {
    if (keys.isEmpty()) return emptyList()
    val found = withContext(Dispatchers.IO) { store.findByMediaIds(keys) }
    val ids = keys.mapNotNull { found[it]?.id }
    val byId = withContext(Dispatchers.IO) { store.loadSongsByIdsForRestore(ids) }.associateBy { it.stableKey }
    val drive = AliyunDrive(AliyunAuth(app))
    return keys.mapNotNull { key ->
        byId[key] ?: librarySongs.firstOrNull { it.stableKey == key } ?: run {
            val parsed = TrackFragment.parseMediaId(key) ?: return@mapNotNull null
            val saved = aliyunTracks.get(parsed.first, parsed.second)
            drive.pendingSong(
                AliyunEntry(parsed.second, saved?.fileName?.ifBlank { saved.title } ?: parsed.second, false, 0L),
                parsed.first,
                saved?.folderName,
                saved,
            )
        }
    }
}

internal suspend fun PlaybackEngine.restoreAliyunQueue(c: MediaController): Boolean {
    val snapshot = withContext(Dispatchers.IO) { aliyunTracks.loadQueue() } ?: return false
    val auth = AliyunAuth(app)
    val drive = AliyunDrive(auth)
    val pending = snapshot.items.map { item ->
        val saved = aliyunTracks.get(item.driveId, item.fileId)
        drive.pendingSong(
            AliyunEntry(item.fileId, item.name, false, 0L),
            item.driveId,
            item.folderName,
            saved,
        )
    }
    if (pending.isEmpty()) return false
    val start = snapshot.index.coerceIn(0, pending.lastIndex)
    val songs = drive.fillWindow(pending, start)
    // 预填好的直链记进备忘录：setMediaItems 过 resolve 时直接取用，不再重取
    songs.filter { !AliyunPlaybackWindow.isPending(it.uri.scheme) }
        .forEach { CloudUrlMemo.remember(it.stableKey, it.uri.toString()) }
    val index = AliyunPlaybackWindow.firstReady(
        songs.map { AliyunPlaybackWindow.isPending(it.uri.scheme) },
        start,
    ) ?: return false
    val position = if (index == start) snapshot.positionMs else 0L
    currentQueue = songs
    c.setMediaItems(songs.map { PlaybackConnection.toMediaItem(it) }, index, position)
    c.prepare()
    queueRestored = true
    syncCurrentSong(force = true)
    schedulePendingWindow()
    Log.i(TAG, "断点续播：恢复阿里云盘队列 ${songs.size} 首，第 ${index + 1} 首")
    resumeIfWanted(c)
    return true
}

/**
 * 切歌后把窗口边缘上还没有直链的歌补上。
 *
 * 云盘与在线各自独立调度：一次切歌可能两类都在队列里，互相 cancel 会让先发起的
 * 那一类永远取不完。已有地址的不重复取（见各自的 pendingIndices）。
 */
internal fun PlaybackEngine.schedulePendingWindow() {
    // 先无条件取消上一轮两个补链作业：即使新队列不需要补链（本地歌单），
    // 旧队列仍在跑的网络请求也必须作废，不能让它回头暂停/改写新队列。
    onlineWindowJob?.cancel()
    onlineWindowJob = null
    aliyunWindowJob?.cancel()
    aliyunWindowJob = null
    val epoch = queueEpoch
    if (currentQueue.any { PendingUrls.isCloud(it.uri) }) {
        aliyunWindowJob = scope.launch { fillAliyunWindow(epoch) }
    }
    if (currentQueue.any { PendingUrls.isOnline(it.uri) }) {
        onlineWindowJob = scope.launch { fillOnlineWindow(epoch) }
    }
}

/**
 * 在线音源的滑窗补链，与 [fillAliyunWindow] 同构。
 *
 * 三点与云盘不同：
 *  1. 身份形态是 `lx:源:id` 而不是 `aliyun:ay=…`，取直链走 [OnlineResolver]；
 *  2. 直链可能多家可用，音质降级 / 备忘录已在 resolver 内部收口；
 *  3. 直链后挂 `#lx:源:id` fragment —— 让缓存键与 stableKey 在补链前后
 *     保持同一个值（Media3 的 CacheKeyFactory 与 replaceMediaItem 都依赖它）。
 */
internal suspend fun PlaybackEngine.fillOnlineWindow(epoch: Int = queueEpoch) {
    // 注册表空着时先等启动加载结束，避免把「还在加载」说成「没导入脚本」。
    if (OnlineSourceRegistry.isEmpty) {
        com.luckylearning.windtone.data.online.script.LxSourceManager.ensureLoaded(app)
    }
    val c = controller ?: return
    val index = c.currentMediaItemIndex
    if (index < 0 || c.mediaItemCount == 0) return
    val ordered = (0 until c.mediaItemCount).map { i ->
        val mediaId = c.getMediaItemAt(i).mediaId
        currentQueue.firstOrNull { it.stableKey == mediaId }
    }
    if (ordered.any { it == null }) return
    val songs = ordered.filterNotNull()
    val targets = PendingUrls.pendingIndices(
        songs.map { it.uri }, index, PendingUrls.Kind.ONLINE,
    )
    if (targets.isEmpty()) return

    val store = OnlineTrackStore(app)
    // 用户偏好的音质只当「起点档位」：取不到仍会按档位下降，不会因此播不了
    val preferred = Quality.of(prefs.onlineQuality)
    val filled = LinkedHashMap<String, Song>()
    val failed = mutableListOf<String>()
    for (i in targets) {
        val song = songs[i]
        val key = song.stableKey
        // 已离线下载：直接换成本地文档 URI，不联网取直链。
        val local = withContext(Dispatchers.IO) {
            com.luckylearning.windtone.data.DownloadedIndex.localUriFor(app, key)
        }
        if (!local.isNullOrBlank()) {
            onlineFillFailures.remove(key)
            filled[key] = song.copy(
                uri = Uri.parse(local).buildUpon().fragment(key).build(),
            )
            continue
        }
        val resolved = withContext(Dispatchers.IO) {
            OnlineResolver.resolveKey(key, store, preferred)
        }
        if (resolved == null) {
            failed += key
            continue
        }
        onlineFillFailures.remove(key)
        filled[key] = song.copy(
            uri = Uri.parse(resolved.url).buildUpon().fragment(key).build(),
        )
    }
    if (epoch != queueEpoch) return
    if (failed.isNotEmpty()) {
        failed.forEach { onlineFillFailures[it] = (onlineFillFailures[it] ?: 0) + 1 }
        // 一句都没补到 = 这一窗全废，必须让用户知道原因，不能静默重试
        if (filled.isEmpty()) {
            notifyOnlineUnavailable()
            return
        }
    }
    if (filled.isEmpty()) return

    // 与云盘同一条时序：replace 也要跨 Binder 过服务端的 resolve，
    // 备忘录里已有直链，不会被重建回占位地址（OnlineUrlMemo.remember 已在 resolver 内完成）。
    val c2 = controller ?: return
    if (epoch != queueEpoch) return
    for ((key, song) in filled) {
        val at = (0 until c2.mediaItemCount).firstOrNull { c2.getMediaItemAt(it).mediaId == key }
            ?: continue
        val playingThis = at == c2.currentMediaItemIndex
        val pos = if (playingThis) c2.currentPosition.coerceAtLeast(0L) else 0L
        if (playingThis) nextTransitionIsSameItemReplace = true
        c2.replaceMediaItem(at, PlaybackConnection.toMediaItem(song))
        if (playingThis) {
            c2.seekTo(at, pos)
            c2.prepare()
            if (c2.playWhenReady) c2.play()
        }
    }
    if (epoch != queueEpoch) return
    currentQueue = currentQueue.map { filled[it.stableKey] ?: it }
    Log.i(TAG, "在线音源补链：${filled.size} 首")
}

/**
 * 一窗在线曲全都没取到地址时的用户提示。
 *
 * 分两种说清楚，因为处置完全不同：
 *  - 一个音源脚本都没加载 → 用户要先导入脚本，换歌没用；
 *  - 有脚本但取不到 → 源侧问题（风控 / 接口挂了 / 该曲无版权），重载音源或换一首。
 *
 * 同时暂停：不暂停的话占位地址会一直加载失败，`onPlayerError` 反复重排补链，
 * 用户看到的是「点了播放却什么都没发生」。
 */
internal fun PlaybackEngine.notifyOnlineUnavailable() {
    val now = SystemClock.elapsedRealtime()
    if (now - lastOnlineHintAt < 5_000L) return
    lastOnlineHintAt = now
    val missingScript = com.luckylearning.windtone.data.online.OnlinePlayHint.missingScript(
        registryEmpty = OnlineSourceRegistry.isEmpty,
        loadedPlatforms = com.luckylearning.windtone.data.online.script.LxSourceManager.report.sources.size,
    )
    messages.post(
        if (missingScript) AppStrings.s(R.string.online_play_no_source)
        else AppStrings.s(R.string.online_play_no_url),
    )
    controller?.let { c ->
        _player.update { it.copy(isPlaying = false) }
        c.pause()
    }
}

internal suspend fun PlaybackEngine.fillAliyunWindow(epoch: Int = queueEpoch) {
    val c = controller ?: return
    val index = c.currentMediaItemIndex
    if (index < 0 || c.mediaItemCount == 0) return
    val ordered = (0 until c.mediaItemCount).map { i ->
        val mediaId = c.getMediaItemAt(i).mediaId
        currentQueue.firstOrNull { it.stableKey == mediaId }
    }
    if (ordered.any { it == null }) return
    val songs = ordered.filterNotNull()
    if (AliyunPlaybackWindow.pendingIndices(songs.map { it.uri.scheme }, index).isEmpty()) return
    val filled = AliyunDrive(AliyunAuth(app)).fillWindow(songs, index)
    // 补链期间可能已经切到别的歌单：旧窗口的结果不能再落到当前队列上
    if (epoch != queueEpoch) return
    // ⚠️ 必须先把补到的直链记进备忘录，再 replaceMediaItem：
    // replace 也要跨 Binder 过服务端的 resolve，晚一步的话刚补的地址会被
    // resolve 重建回占位地址，补链等于白做（v1.1.72 的「上一曲回不去」）。
    filled.filter { !AliyunPlaybackWindow.isPending(it.uri.scheme) }
        .forEach { CloudUrlMemo.remember(it.stableKey, it.uri.toString()) }
    val c2 = controller ?: return
    if (epoch != queueEpoch) return
    for (song in filled) {
        val before = songs.firstOrNull { it.stableKey == song.stableKey } ?: continue
        if (before.uri == song.uri) continue
        val at = (0 until c2.mediaItemCount).firstOrNull { c2.getMediaItemAt(it).mediaId == song.stableKey }
            ?: continue
        val playingThis = at == c2.currentMediaItemIndex
        val pos = if (playingThis) c2.currentPosition.coerceAtLeast(0L) else 0L
        if (playingThis) nextTransitionIsSameItemReplace = true
        c2.replaceMediaItem(at, PlaybackConnection.toMediaItem(song))
        if (playingThis) {
            c2.seekTo(at, pos)
            c2.prepare()
            if (c2.playWhenReady) c2.play()
        }
    }
    val ready = filled.filter { !AliyunPlaybackWindow.isPending(it.uri.scheme) }
        .associateBy { it.stableKey }
    if (epoch != queueEpoch) return
    currentQueue = currentQueue.map { ready[it.stableKey] ?: it }
}

internal suspend fun PlaybackEngine.refreshAliyunUrl(driveId: String, fileId: String) {
    val epoch = queueEpoch
    val drive = AliyunDrive(AliyunAuth(app))
    val url = drive.downloadUrl(driveId, fileId).getOrNull() ?: return
    if (epoch != queueEpoch) return
    val saved = aliyunTracks.get(driveId, fileId)
    val song = currentQueue.firstOrNull { it.stableKey == "aliyun:" + TrackFragment.of(driveId, fileId) }
        ?: return
    val refreshed = drive.toSong(
        com.luckylearning.windtone.data.aliyun.AliyunEntry(
            fileId,
            song.displayName.ifBlank { song.title },
            false,
            song.sizeBytes,
        ),
        url,
        driveId,
        saved?.folderName,
        saved,
    )
    CloudUrlMemo.remember(refreshed.stableKey, refreshed.uri.toString())
    val c = controller ?: return
    val at = (0 until c.mediaItemCount).firstOrNull { c.getMediaItemAt(it).mediaId == song.stableKey } ?: return
    // 换直链是一次网络往返，期间用户的意图可能已经变了：按了暂停、被导航播报
    // 抢走焦点、睡眠定时到点、或者干脆切到了别的歌。原先这里无条件
    // `seekTo + prepare + play()`，会把上面每一种情况都覆盖掉 ——
    // 症状就是「我明明暂停了，它自己又响起来」。
    val wasCurrent = at == c.currentMediaItemIndex
    val wasPlaying = c.playWhenReady
    val position = c.currentPosition.coerceAtLeast(0L)
    if (wasCurrent) nextTransitionIsSameItemReplace = true
    c.replaceMediaItem(at, PlaybackConnection.toMediaItem(refreshed))
    if (wasCurrent) c.seekTo(at, position)
    c.prepare()
    if (wasPlaying) c.play()
    currentQueue = currentQueue.map { if (it.stableKey == song.stableKey) refreshed else it }
    _player.update { it.copy(current = refreshed) }
}

internal fun PlaybackEngine.enrichAliyun(song: Song) {
    if (TrackFragment.parse(song.uri.fragment) == null) return
    scope.launch {
        delay(600)
        val meta = withContext(Dispatchers.IO) { runCatchingCancellable { AliyunEnricher.readHeader(song) }.getOrNull() }
            ?: return@launch
        if (_player.value.current?.stableKey != song.stableKey) return@launch
        withContext(Dispatchers.IO) { AliyunEnricher.applyHeader(app, song, meta) }
        val saved = withContext(Dispatchers.IO) {
            val id = TrackFragment.parse(song.uri.fragment) ?: return@withContext null
            aliyunTracks.get(id.first, id.second)
        }
        val updated = song.copy(
            title = saved?.title?.takeIf { it.isNotBlank() } ?: song.title,
            artist = saved?.artist ?: song.artist,
            album = saved?.album ?: song.album,
            durationMs = saved?.durationMs?.takeIf { it > 0L } ?: song.durationMs,
        )
        currentQueue = currentQueue.map { if (it.stableKey == song.stableKey) updated else it }
        _player.update { state ->
            if (state.current?.stableKey == song.stableKey) state.copy(current = updated) else state
        }
        meta.picture?.let { bytes ->
            CoverRepository.rememberRaw(updated, bytes)
            val packed = withContext(Dispatchers.Default) {
                CoverRepository.downscaleForNotification(bytes)
            } ?: bytes
            val targetPlayer: Player = PlayerHandle.player ?: (controller ?: return@let)
            val at = (0 until targetPlayer.mediaItemCount).firstOrNull {
                targetPlayer.getMediaItemAt(it).mediaId == song.stableKey
            } ?: return@let
            runCatching {
                if (targetPlayer === controller && at == targetPlayer.currentMediaItemIndex) {
                    nextTransitionIsSameItemReplace = true
                }
                targetPlayer.replaceMediaItem(at, PlaybackConnection.withArtwork(targetPlayer.getMediaItemAt(at), packed))
            }
        }
    }
}

/** 只写播放态（队列没变、只是切了循环 / 随机模式时用） */
internal fun PlaybackEngine.savePlayerState() {
    val c = controller ?: return
    // 同上：MediaController 必须在调用方（主）线程读取，IO 线程只做落盘与回表。
    val stateSnapshot = playerStateSnapshot(c)
    scope.launch {
        withContext(Dispatchers.IO) {
            val idOf = idResolverFor(listOfNotNull(stateSnapshot.currentMediaId))
            val state = stateSnapshot.toEntity(idOf)
            runCatchingCancellable { store.saveState(state) }
        }
    }
}

/** 在主线程抓取播放态原始值；IO 线程只拿这份快照组装实体，不再碰 [MediaController] */
internal data class PlayerStateSnapshot(
    val currentMediaId: String?,
    val positionMs: Long,
    val shuffle: Boolean,
    val repeatMode: Int,
)

internal fun PlaybackEngine.playerStateSnapshot(c: MediaController): PlayerStateSnapshot = PlayerStateSnapshot(
    currentMediaId = c.currentMediaItem?.mediaId,
    positionMs = c.currentPosition.coerceAtLeast(0L),
    shuffle = c.shuffleModeEnabled,
    // 队尾守卫临时收掉循环时不把 OFF 落盘：用户选中的模式必须原样恢复
    repeatMode = queueEndSavedRepeat ?: c.repeatMode,
)

internal fun PlayerStateSnapshot.toEntity(idOf: (String) -> Long?): PlayerStateEntity = PlayerStateEntity(
    id = 1,
    currentSongId = currentMediaId?.let(idOf),
    positionMs = positionMs,
    shuffle = shuffle,
    repeatMode = repeatMode,
    updatedAt = System.currentTimeMillis(),
)
