package com.luckylearning.windtone.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.CurrentSongDislikeUseCase
import com.luckylearning.windtone.data.CurrentSongSnapshot
import com.luckylearning.windtone.data.DislikeIdentity
import com.luckylearning.windtone.data.MessageBus
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import com.luckylearning.windtone.ui.AppStrings
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 播放页当前歌曲的「不喜欢」状态（Checking 期间不短暂显示错误状态）。 */
data class CurrentDislikeState(
    val identity: DislikeIdentity? = null,
    val disliked: Boolean = false,
    val checking: Boolean = false,
)

internal enum class DislikeInvalidateReason { USER_ACTION, QUEUE_CHANGED }

private data class DislikeSkipEvent(val generation: Long, val forced: Boolean)

/** 媒体项没有对应 Song 时的最小元数据兜底（不补文件名或专辑艺术家）。 */
private fun songFromItem(item: MediaItem): Song {
    val title = item.mediaMetadata.title?.toString().orEmpty()
    val uri = item.localConfiguration?.uri
    return Song(
        id = 0L,
        uri = uri ?: android.net.Uri.EMPTY,
        title = title,
        artist = item.mediaMetadata.artist?.toString(),
        album = item.mediaMetadata.albumTitle?.toString(),
        source = SongSource.ONLINE,
    )
}

/** 优先使用引擎队列里的原始 Song（保留原始 artist，而非 MediaItem 的展示兜底值）。 */
private fun PlaybackEngine.songOfItem(item: MediaItem): Song =
    songByMediaId(item.mediaId) ?: songFromItem(item)

/**
 * 自动跳过控制器（统一播放引擎扩展，所有播放入口收敛于此）。
 *
 * 设计要点（方案 §5.4 / §5.5）：
 * - 单一串行事件协程消费切歌事件，连续跳过不递归调用 `next()`、不逐首起新协程；
 * - 代次 + 单轮队列长度上限终止，随机 / 循环全命中时不会死循环；
 * - 正常路径只检查当前曲并单首前瞻预取下一首，不遍历整条队列；
 * - 仅在缓存未命中且正在播放时临时暂停，查询后校验 MediaItem / 代次再决定恢复或跳过；
 * - 用户显式切歌、替换队列或恢复队列时递增代次，旧跳过任务立即失效；
 * - 当前身份未变化（含相同歌名+歌手的本地/在线不同来源）时复用缓存，不重复查库。
 */
internal class DislikeSkipController(
    private val engine: PlaybackEngine,
    private val dislikes: CurrentSongDislikeUseCase,
    private val messages: MessageBus,
) {
    private val _state = MutableStateFlow(CurrentDislikeState())
    val state: StateFlow<CurrentDislikeState> = _state.asStateFlow()

    private val events = MutableSharedFlow<DislikeSkipEvent>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    private var loopJob: Job? = null
    private var queryJob: Job? = null
    private var prefetchJob: Job? = null
    @Volatile private var generation = 0L
    private var querySeq = 0
    private var skipAttempts = 0

    fun start() {
        dislikes.bindCurrentSnapshot { snapshotOfCurrent() }
        loopJob = engine.scope.launch {
            events.collect { event ->
                if (event.generation != generation) return@collect
                runCatching { handleTransition(event) }
            }
        }
        engine.scope.launch {
            dislikes.changes.collect {
                updateCurrentState(force = true)
            }
        }
    }

    /** 由 PlaybackEngine.onMediaItemTransition 调用；同曲替换（封面/歌词/补链）不算切歌。 */
    fun onTransition(controller: MediaController, sameItem: Boolean) {
        if (sameItem) return
        updateCurrentState(force = false)
        if (!engine.prefs.skipDisliked) {
            skipAttempts = 0
            return
        }
        events.tryEmit(DislikeSkipEvent(generation, forced = false))
    }

    /** 当前曲被标记且自动跳过开启时，由播放页标记成功后调用。 */
    fun onCurrentMarked(mediaId: String) {
        val c = engine.controller ?: return
        if (c.currentMediaItem?.mediaId != mediaId || !engine.prefs.skipDisliked) return
        skipAttempts = 0
        events.tryEmit(DislikeSkipEvent(generation, forced = true))
    }

    /** 显式切歌 / 队列替换 / 服务销毁时失效在途任务。 */
    fun invalidate(reason: DislikeInvalidateReason = DislikeInvalidateReason.USER_ACTION) {
        generation++
        skipAttempts = 0
        queryJob?.cancel()
        prefetchJob?.cancel()
        if (reason == DislikeInvalidateReason.QUEUE_CHANGED) updateCurrentState(force = false)
    }

    fun stop() {
        invalidate()
        loopJob?.cancel()
        queryJob?.cancel()
        prefetchJob?.cancel()
    }

    fun snapshotOfCurrent(): CurrentSongSnapshot? {
        val item = engine.controller?.currentMediaItem ?: return null
        val song = engine.songOfItem(item)
        return CurrentSongSnapshot(
            mediaId = item.mediaId,
            identity = DislikeIdentity.of(song.title, song.artist),
            displayTitle = song.title,
            displayArtist = song.artist.orEmpty(),
        )
    }

    /** 仅按当前 MediaItem 的身份变化查库；与播放进度 / 音量 / 暂停状态完全解耦。 */
    private fun updateCurrentState(force: Boolean) {
        val c = engine.controller
        val item = c?.currentMediaItem
        if (c == null || item == null) {
            _state.value = CurrentDislikeState()
            return
        }
        val song = engine.songOfItem(item)
        val identity = DislikeIdentity.of(song.title, song.artist)
        if (identity == null) {
            _state.value = CurrentDislikeState()
            return
        }
        // 同身份连续切换不同来源时复用缓存结果；changes 强刷时仍走一次缓存读
        if (!force && identity == _state.value.identity && !_state.value.checking) return
        val cached = dislikes.peekDisliked(identity)
        if (cached != null) {
            _state.value = CurrentDislikeState(identity, cached, false)
            return
        }
        _state.value = CurrentDislikeState(identity, false, true)
        val seq = ++querySeq
        queryJob?.cancel()
        queryJob = engine.scope.launch {
            val hit = dislikes.isDisliked(identity)
            if (seq == querySeq && engine.controller?.currentMediaItem?.mediaId == item.mediaId) {
                _state.value = CurrentDislikeState(identity, hit, false)
            }
        }
    }

    private suspend fun handleTransition(event: DislikeSkipEvent) {
        val c = engine.controller ?: return
        val item = c.currentMediaItem ?: return
        val song = engine.songOfItem(item)
        val identity = DislikeIdentity.of(song.title, song.artist) ?: run {
            skipAttempts = 0
            return
        }

        // 缓存未命中且正在播放时才临时暂停，避免命中曲短暂出声；命中缓存时不额外打断
        var pausedForQuery = false
        if (!event.forced && dislikes.peekDisliked(identity) == null && c.isPlaying) {
            pausedForQuery = true
            c.pause()
        }
        val hit = dislikes.isDisliked(identity)
        _state.value = CurrentDislikeState(identity, hit, false)
        if (pausedForQuery && event.generation == generation &&
            engine.controller?.currentMediaItem?.mediaId == item.mediaId
        ) {
            if (!hit) c.play()
        }
        if (!hit) {
            skipAttempts = 0
            prefetchNext(c, event.generation, item.mediaId)
            return
        }

        val maxAttempts = c.mediaItemCount.coerceAtLeast(1)
        if (skipAttempts >= maxAttempts) {
            stopAndNotify(c)
            return
        }
        skipAttempts++

        val wasPlaying = c.playWhenReady
        if (c.isPlaying) c.pause()
        val singleRepeat = c.repeatMode == Player.REPEAT_MODE_ONE && c.mediaItemCount > 1
        val canAdvance = singleRepeat ||
            c.repeatMode != Player.REPEAT_MODE_OFF ||
            c.currentMediaItemIndex < c.mediaItemCount - 1
        if (!canAdvance) {
            stopAndNotify(c)
            return
        }
        if (singleRepeat) {
            val saved = c.repeatMode
            c.repeatMode = Player.REPEAT_MODE_ALL
            c.seekToNextMediaItem()
            c.repeatMode = saved
        } else {
            c.seekToNextMediaItem()
        }
        c.playWhenReady = wasPlaying
    }

    /** 单首前瞻预取（仅回填有界缓存，不阻塞播放，不扫描整条队列）。 */
    private fun prefetchNext(c: MediaController, gen: Long, currentMediaId: String) {
        val nextIndex = c.currentMediaItemIndex + 1
        if (nextIndex >= c.mediaItemCount) return
        val nextItem = c.getMediaItemAt(nextIndex)
        val song = engine.songOfItem(nextItem)
        val identity = DislikeIdentity.of(song.title, song.artist) ?: return
        if (dislikes.peekDisliked(identity) != null) return
        prefetchJob?.cancel()
        prefetchJob = engine.scope.launch {
            if (gen == generation && engine.controller?.currentMediaItem?.mediaId == currentMediaId) {
                dislikes.isDisliked(identity)
            }
        }
    }

    private fun stopAndNotify(c: MediaController) {
        c.pause()
        c.playWhenReady = false
        skipAttempts = 0
        messages.post(
            AppStrings.s(R.string.dislike_queue_exhausted).ifEmpty { "剩余歌曲均已标记为不喜欢" },
        )
    }
}
