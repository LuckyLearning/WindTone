package com.luckylearning.windtone.playback

import androidx.media3.common.MediaItem
import com.luckylearning.windtone.data.SettingsDefaults
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.state.PlayMode
import com.luckylearning.windtone.state.QueueEntry
import com.luckylearning.windtone.state.playModeOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import com.luckylearning.windtone.R
import com.luckylearning.windtone.ui.AppStrings

/**
 * 播放队列的所有增删 / 跳转 / 乱序 / 模式操作。
 *
 * 与 [PlaybackEngine] 彻底解耦：它只认一个窄接口 [QueuePlayer]（由 [MediaControllerQueuePlayer]
 * 适配 MediaController），所有「改完队列之后要同步的界面状态 / 落库 / 提示」都通过 [QueueHost]
 * 回调交回引擎。因此本类不持有任何 Android / 引擎状态，可以完全用 [QueuePlayer] 的替身单测。
 *
 * 之前这些逻辑散落在 [PlaybackEngine] 里，每个方法都重复一遍
 * `scope.launch { val c = ensureController() ?: return@launch ... }` 的取控制器外壳；
 * 这里统一收到 [act] 里，引擎侧只剩一行委托。
 */
class QueueManager(
    private val scope: CoroutineScope,
    private val connect: suspend () -> QueuePlayer?,
    private val toMediaItem: (Song) -> MediaItem,
    private val host: QueueHost,
) {

    /** 把「拿控制器 → 空就放弃」的统一外壳收口，避免每个方法重复 launch / 判空 */
    private fun act(block: suspend (QueuePlayer) -> Unit) {
        scope.launch { connect()?.let { block(it) } }
    }

    // ---------------------------------------------------------------- 起播

    fun playQueue(queue: List<Song>, startIndex: Int, startPositionMs: Long = 0L) =
        act { startQueue(it, queue, startIndex, false, startPositionMs) }

    /** 随机播放一整批歌：先切到「随机 + 列表循环」再起播（见原 [PlaybackEngine.playShuffled] 注释） */
    fun playShuffled(songs: List<Song>) = act { startQueue(it, songs, 0, true) }

    private suspend fun startQueue(
        c: QueuePlayer,
        queue: List<Song>,
        startIndex: Int,
        shuffled: Boolean,
        startPositionMs: Long = 0L,
    ) {
        if (queue.isEmpty()) return
        // 先作废旧队列的异步补链 / 延后任务，避免它们回头改写新队列或把新歌暂停
        host.beginQueueSwitch()
        // 立刻掐断上一段声音：setMediaItems 跨 Binder 异步生效（在线曲还要现取直链），
        // 不先停的话界面已显示新歌、耳朵里还是旧歌。
        c.stop()
        // 先落定模式再起播：两个协程谁先跑完不确定，否则用户会听到半随机状态。
        // 显式「随机播放」仍走 SHUFFLE；其余起播一律按设置里的默认播放方式落定。
        c.applyPlayMode(if (shuffled) PlayMode.SHUFFLE else host.defaultPlayMode())
        val i = startIndex.coerceIn(0, queue.size - 1)
        host.setCurrentQueue(queue)
        c.setMediaItems(queue.map { toMediaItem(it) }, i, startPositionMs.coerceAtLeast(0L))
        c.prepare()
        c.play()
        host.onPlaybackStarted(i, queue[i].durationMs, queue.size)
        host.persistQueue()
    }

    // ---------------------------------------------------------------- 播放控制

    fun togglePlay() = act { c ->
        if (c.mediaItemCount == 0) {
            val list = host.currentLibrary()
            if (list.isNotEmpty()) host.startLibraryPlayback()
            return@act
        }
        if (c.isPlaying) c.pause() else c.play()
    }

    /**
     * 明确播放（车机语音 `MEDIA_PLAY` / 「继续播放」）。
     * 队列为空时与 [togglePlay] 同口径：尝试从当前曲库起播，不在这里抛异常或静默清队列。
     */
    fun play() = act { c ->
        if (c.mediaItemCount == 0) {
            val list = host.currentLibrary()
            if (list.isNotEmpty()) host.startLibraryPlayback()
            return@act
        }
        c.play()
    }

    /** 明确暂停（车机语音 `MEDIA_PAUSE`）。 */
    fun pause() = act { it.pause() }

    fun next() = act { it.seekToNextMediaItem() }

    /**
     * 上一曲。
     *
     * 2026-11-25 用户明确要求：点一次就必须切到上一曲。
     * 旧实现是「当前进度 > 3s 先 seekTo(0)」——那是系统媒体通知的习惯，
     * 但在这里表现为「第一下把本曲从头重播并重新缓存，第二下才真的切歌」，
     * 既不符合按钮语义，也让在线曲白跑一次补链。这里不再看进度。
     */
    fun previous() = act { it.seekToPreviousMediaItem() }

    fun seekTo(ms: Long) = act { c ->
        val target = SeekJump.absolute(ms, c.duration)
        c.seekTo(target)
        host.updateProgress(target)
    }

    /** N2：相对快进 / 快退；边界由 [SeekJump.target] 夹紧。 */
    fun seekBy(deltaMs: Long) = act { c ->
        val target = SeekJump.target(
            positionMs = c.currentPosition,
            durationMs = c.duration,
            deltaMs = deltaMs,
        )
        c.seekTo(target)
        host.updateProgress(target)
    }

    // ---------------------------------------------------------------- 模式

    /**
     * 播放模式轮换：顺序 → 列表循环 → 单曲循环 → 随机 → 顺序。
     * 接线顺序刻意保留：关随机要先于设循环、开随机要在 repeatMode 之后，否则会闪过中间态。
     */
    fun cyclePlayMode(repeatModeOverride: Int? = null) = act { c ->
        val baseRepeat = repeatModeOverride ?: c.repeatMode
        c.applyPlayMode(playModeOf(baseRepeat, c.shuffleModeEnabled).next)
    }

    // ---------------------------------------------------------------- 入队

    fun playNext(song: Song) = act { c ->
        val insertAt = QueuePolicies.playNextInsertIndex(c.currentMediaItemIndex, c.mediaItemCount)
        val exists = (0 until c.mediaItemCount).firstOrNull { c.getMediaItemAt(it).mediaId == song.stableKey }
        if (exists != null) {
            c.moveMediaItem(exists, QueuePolicies.playNextMoveTarget(exists, insertAt))
        } else {
            c.addMediaItem(insertAt, toMediaItem(song))
        }
        syncKnownQueue(c, listOf(song))
        host.notifyQueueSize(c.mediaItemCount)
        host.persistQueue()
        refreshQueue()
        host.postMessage(AppStrings.s(R.string.qm_added_play_next, song.title).ifEmpty { "已加入播放队列：${song.title}" })
    }

    /**
     * 把一整组歌插到当前曲之后（歌单详情「下一首播放」）。
     *
     * 与逐首 [playNext] 的区别：
     *  · 保持传入顺序（逐首调用会每首都插到当前之后，第二次就把第一次顶到更后面，顺序被反转）；
     *  · 已在队列里的先摘掉再插，避免「整份歌单」里有几首本来就在队列时出现重复条目；
     *  · **当前正在播的那首不参与**（摘掉它会把播放打断）。
     */
    fun playNextAll(songs: List<Song>) {
        if (songs.isEmpty()) return
        act { c ->
            val currentId = if (c.mediaItemCount > 0 && c.currentMediaItemIndex in 0 until c.mediaItemCount) {
                c.getMediaItemAt(c.currentMediaItemIndex).mediaId
            } else {
                null
            }
            val incoming = songs.distinctBy { it.stableKey }.filter { it.stableKey != currentId }
            if (incoming.isEmpty()) return@act
            val ids = incoming.mapTo(mutableSetOf()) { it.stableKey }
            // 从后往前删：removeMediaItem 会让后面的下标整体前移，正序删会漏。
            for (i in (0 until c.mediaItemCount).reversed()) {
                if (c.getMediaItemAt(i).mediaId in ids) c.removeMediaItem(i)
            }
            // 逐首插在 at + i：正序插保持歌单顺序（倒序会整体反转）
            val at = (c.currentMediaItemIndex + 1).coerceIn(0, c.mediaItemCount)
            incoming.forEachIndexed { offset, song -> c.addMediaItem(at + offset, toMediaItem(song)) }
            syncKnownQueue(c, incoming)
            host.notifyQueueSize(c.mediaItemCount)
            host.persistQueue()
            refreshQueue()
            host.postMessage(
                AppStrings.s(R.string.qm_added_play_next_all, incoming.size).ifEmpty { "已把 ${incoming.size} 首插到下一首" }
            )
        }
    }

    /**
     * 批量追加到播放队列：已在队列里的歌跳过（避免连点出现重复条目）。
     * 纯去重决策见 [QueuePolicies.enqueueNewSongs]。
     */
    fun enqueue(songs: List<Song>) {
        if (songs.isEmpty()) return
        act { c ->
            val existing = (0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaId }.toSet()
            val fresh = QueuePolicies.enqueueNewSongs(songs, existing)
            if (fresh.isEmpty()) {
                host.postMessage(AppStrings.s(R.string.qm_all_already_in_queue).ifEmpty { "所选歌曲都在播放队列里了" })
                return@act
            }
            c.addMediaItems(fresh.map { toMediaItem(it) })
            syncKnownQueue(c, fresh)
            host.persistQueue()
            refreshQueue()
        }
    }

    // ---------------------------------------------------------------- 队列抽屉

    fun refreshQueue() = act { c ->
        host.notifyQueueEntries(QueueEntries.read(c, c.currentMediaItemIndex))
    }

    fun jumpToQueue(index: Int) = act { c ->
        c.seekToDefaultPosition(index)
        c.play()
        host.persistQueue()
        // 弹窗保持打开时点行切歌：不刷新的话当前行高亮 / 定位按钮仍停在上一次播放的曲目
        refreshQueue()
    }

    /**
     * 立刻播放某一首（「刚听过」区点歌用）：队列里有就跳过去；不在就插到当前曲之后并切过去。
     * 空队列时直接以这一首开播。
     */
    fun playSongNow(song: Song) = act { c ->
        if (c.mediaItemCount == 0) {
            startQueue(c, listOf(song), 0, false)
            return@act
        }
        val exists = (0 until c.mediaItemCount).firstOrNull { c.getMediaItemAt(it).mediaId == song.stableKey }
        val target = if (exists != null) {
            exists
        } else {
            val insertAt = QueuePolicies.playNextInsertIndex(c.currentMediaItemIndex, c.mediaItemCount)
            c.addMediaItem(insertAt, toMediaItem(song))
            syncKnownQueue(c, listOf(song))
            host.notifyQueueSize(c.mediaItemCount)
            insertAt
        }
        c.seekToDefaultPosition(target)
        c.prepare()
        c.play()
        host.persistQueue()
        refreshQueue()
    }

    fun removeQueueItem(index: Int) = act { c ->
        if (index in 0 until c.mediaItemCount) c.removeMediaItem(index)
        syncKnownQueue(c)
        host.persistQueue()
        refreshQueue()
    }

    fun moveQueueItem(from: Int, to: Int) = act { c ->
        if (from in 0 until c.mediaItemCount && to in 0 until c.mediaItemCount) {
            c.moveMediaItem(from, to)
            syncKnownQueue(c)
            host.persistQueue()
            refreshQueue()
        }
    }


    /** A3：清空播放队列。空队列只提示。不改播放模式。 */
    fun clearQueue() = act { c ->
        if (c.mediaItemCount == 0) {
            host.postMessage(AppStrings.s(R.string.qm_queue_empty).ifEmpty { "播放队列是空的" })
            return@act
        }
        host.beginQueueSwitch()
        c.setMediaItems(emptyList(), 0, 0L)
        host.setCurrentQueue(emptyList())
        host.notifyQueueSize(0)
        host.persistQueue()
        refreshQueue()
        host.postMessage(AppStrings.s(R.string.qm_queue_cleared).ifEmpty { "已清空播放队列" })
    }

    /**
     * A4：打乱队列物理顺序（Fisher–Yates），不打开 shuffleModeEnabled。
     * 当前曲跟到新下标并保留进度；原在播则继续播。
     */
    fun shuffleQueueOrder(random: kotlin.random.Random = kotlin.random.Random.Default) = act { c ->
        val n = c.mediaItemCount
        if (n == 0) {
            host.postMessage(AppStrings.s(R.string.qm_queue_empty).ifEmpty { "播放队列是空的" })
            return@act
        }
        if (n == 1) {
            host.postMessage(AppStrings.s(R.string.qm_queue_one_no_shuffle).ifEmpty { "队列只有一首，无需打乱" })
            return@act
        }
        val items = (0 until n).map { c.getMediaItemAt(it) }
        val (order, newIndex) = QueuePolicies.shuffleOrderIndices(n, c.currentMediaItemIndex, random)
        val newItems = order.map { items[it] }
        val pos = c.currentPosition.coerceAtLeast(0L)
        val wasPlaying = c.isPlaying
        c.setMediaItems(newItems, newIndex, pos)
        c.prepare()
        if (wasPlaying) c.play()
        syncKnownQueue(c)
        host.persistQueue()
        refreshQueue()
        host.postMessage(AppStrings.s(R.string.qm_queue_shuffled).ifEmpty { "已打乱队列顺序" })
    }


    /**
     * 控制器改完之后，用引擎里已有的歌把 [currentQueue] 收成同一顺序。
     * 对不上就不动：缺一首时不能拿残缺列表去对齐下标。
     */
    private fun syncKnownQueue(c: QueuePlayer, extras: List<Song> = emptyList()) {
        val ids = (0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaId }
        val merged = QueuePolicies.mergeKnownQueue(host.knownQueue(), ids, extras) ?: return
        host.setCurrentQueue(merged)
    }

    /** 引擎侧必须实现的窄回调：本类不持有任何界面 / 落库状态 */
    interface QueueHost {
        fun knownQueue(): List<Song>
        fun setCurrentQueue(queue: List<Song>)
        fun notifyQueueSize(size: Int)
        fun notifyQueueEntries(entries: List<QueueEntry>)
        fun updateProgress(positionMs: Long)
        /** 起播新队列前作废旧队列的在途异步任务（补链 / 封面 / 歌词等），并递增队列代次 */
        fun beginQueueSwitch() {}
        fun postMessage(text: String)
        fun persistQueue()
        fun onPlaybackStarted(currentIndex: Int, durationMs: Long, queueSize: Int)
        fun currentLibrary(): List<Song>
        fun startLibraryPlayback()
        /** 起播新队列时采用的默认播放方式；测试替身不覆写时保持出厂默认 */
        fun defaultPlayMode(): PlayMode = SettingsDefaults.DEFAULT_PLAY_MODE
    }
}
