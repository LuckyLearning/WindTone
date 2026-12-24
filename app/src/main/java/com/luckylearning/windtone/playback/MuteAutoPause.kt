package com.luckylearning.windtone.playback

import android.content.Context
import android.media.AudioManager
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.diag.DiagLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 「静音时自动暂停 / 恢复音量后自动继续播放」的纯判定。
 *
 * 媒体音量为 0，或系统报告 `STREAM_MUSIC` 被静音，都视为当前不可闻。
 */
object MuteAutoPausePolicy {

    fun isMuted(musicVolume: Int, streamMuted: Boolean): Boolean =
        musicVolume <= 0 || streamMuted
}

/**
 * 「静音时自动暂停，恢复音量后自动继续播放」的服务层执行者。
 *
 * 设计要点（对应产品需求）：
 *  - 只使用 [AudioManager.STREAM_MUSIC] 的音量 / 静音态，通过 [pollIntervalMs] 协程轮询，
 *    不依赖 Android 隐藏的 `VOLUME_CHANGED_ACTION`；
 *  - 只在「正在播放（playWhenReady / isPlaying）」或「等待解除静音后恢复播放」时运行监听协程，
 *    普通手动暂停后立即停止，不空转；
 *  - 音量为 0 时调用 [Player.pause] 并记下待恢复标记；音量恢复可闻后自动 [Player.play]；
 *  - 任何非本功能发出的暂停（应用内、通知栏、蓝牙耳机、Android Auto、磁贴、小部件、悬浮窗等）
 *    都会清除待恢复标记并停止监听；本功能自己调用 pause / play 时通过 [pendingSelfPause] /
 *    [pendingSelfPlay] 标记识别，不会误伤；
 *  - 静音期间收到播放请求（任意入口）只记录播放意图并保持暂停，等音量恢复后播放；
 *  - 功能关闭、队列结束 / 清空、服务销毁时清除协程与全部临时状态。
 *
 * 线程：与 [Player] 一致，所有回调与状态修改都在主线程执行。
 */
internal class MuteAutoPauseWatcher(
    private val player: Player,
    private val scope: CoroutineScope,
    private val isMutedNow: () -> Boolean,
    initialEnabled: Boolean = false,
    private val pollIntervalMs: Long = POLL_INTERVAL_MS,
    private val onEvent: (String) -> Unit = {},
) : Player.Listener {

    private var enabled: Boolean = initialEnabled

    /**
     * true 表示存在「等音量恢复后要播放」的意图：
     *  - 本功能因静音自动暂停（音量恢复后自动继续）；
     *  - 用户在静音期间主动点了播放（记录意图，音量恢复后播放）。
     */
    private var awaitingUnmute: Boolean = false

    /** 本功能刚调用过 `player.pause()`，等匹配的 `onPlayWhenReadyChanged(false)` 消费 */
    private var pendingSelfPause: Boolean = false

    /** 本功能刚调用过 `player.play()`（解除静音恢复），等匹配的 `onPlayWhenReadyChanged(true)` 消费 */
    private var pendingSelfPlay: Boolean = false

    private var pollJob: Job? = null

    /**
     * 外部媒体控制指令（通知栏 / 蓝牙 / Android Auto 等）的前置快照。
     *
     * 播放与暂停在 Media3 里共用 `COMMAND_PLAY_PAUSE`，只能按指令执行前后状态区分：
     *  - 执行前已暂停、执行期间也没有出现起播尝试 → 明确是「暂停指令」，取消待恢复；
     *  - 执行期间出现过起播尝试（静音期间点播放被本功能拦住）→ 保留播放意图。
     */
    private var commandBeforeActive: Boolean? = null
    private var commandSawPlayAttempt: Boolean = false

    val isAwaitingUnmute: Boolean get() = awaitingUnmute
    val isWatching: Boolean get() = pollJob?.isActive == true

    fun start() {
        player.addListener(this)
        if (enabled) syncWatcher()
    }

    /** 服务销毁时调用：撤监听、清状态、停协程 */
    fun release() {
        player.removeListener(this)
        if (awaitingUnmute) onEvent("服务销毁，清除待恢复状态")
        awaitingUnmute = false
        pendingSelfPause = false
        pendingSelfPlay = false
        commandBeforeActive = null
        commandSawPlayAttempt = false
        stopWatcher()
    }

    /** 设置开关切换（PlaybackEngine 写入偏好后同步调用） */
    fun setEnabled(enabled: Boolean) {
        if (this.enabled == enabled) {
            if (enabled) syncWatcher()
            return
        }
        this.enabled = enabled
        if (!enabled) {
            if (awaitingUnmute) onEvent("功能关闭，清除待恢复状态")
            awaitingUnmute = false
            pendingSelfPause = false
            pendingSelfPlay = false
            commandBeforeActive = null
            commandSawPlayAttempt = false
            stopWatcher()
        } else {
            // 打开时只在真的在播时启动监听；手动暂停态保持安静
            syncWatcher()
        }
    }

    // ------------------------------------------------------------ 播放器事件

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (!enabled) return
        if (playWhenReady) {
            if (pendingSelfPlay) {
                // 本功能解除静音后的恢复
                pendingSelfPlay = false
                syncWatcher()
                return
            }
            commandSawPlayAttempt = true
            if (isMutedNow()) {
                // 静音期间用户点播放（任意入口）：记录播放意图，保持暂停等音量恢复
                if (!awaitingUnmute) onEvent("静音期间收到播放请求，等待音量恢复")
                awaitingUnmute = true
                pauseByUs()
                syncWatcher()
            } else {
                awaitingUnmute = false
                syncWatcher()
            }
        } else {
            if (pendingSelfPause) {
                // 本功能因静音自动暂停：保留待恢复标记，继续轮询等待音量恢复
                pendingSelfPause = false
                syncWatcher()
                return
            }
            // 其他任何暂停：应用内手动暂停、通知栏 / 蓝牙 / Android Auto / 磁贴 / 小部件 /
            // 悬浮窗、音频焦点丢失、睡眠定时、队列播完守卫等 → 取消自动恢复并停止监听。
            cancelAwaiting("暂停")
            syncWatcher()
        }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (!enabled) return
        if (isPlaying && awaitingUnmute && !isMutedNow()) {
            // 已经有可闻的播放（非本功能恢复路径，比如外部直接把播放拉起来）：清掉残留标记
            awaitingUnmute = false
        }
        syncWatcher()
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE) {
            if (awaitingUnmute) {
                cancelAwaiting(if (playbackState == Player.STATE_ENDED) "队列结束" else "播放停止")
            }
            syncWatcher()
        }
    }

    override fun onTimelineChanged(
        timeline: androidx.media3.common.Timeline,
        reason: Int,
    ) {
        if (player.mediaItemCount == 0) {
            if (awaitingUnmute) cancelAwaiting("队列已清空")
            syncWatcher()
        }
    }

    // ------------------------------------------------------------ 外部媒体控制命令

    /** `LibraryCallback.onPlayerCommandRequest` 转发：记录指令执行前的播放态 */
    fun onMediaCommandRequested(playerCommand: Int) {
        if (!enabled) return
        when (playerCommand) {
            Player.COMMAND_PLAY_PAUSE -> {
                commandBeforeActive = player.playWhenReady || player.isPlaying
                commandSawPlayAttempt = false
            }
            Player.COMMAND_STOP -> {
                commandBeforeActive = null
                commandSawPlayAttempt = false
            }
        }
    }

    /** `LibraryCallback.onPlayerInteractionFinished` 转发：统一识别外部播放 / 暂停 / 停止指令 */
    fun onMediaCommandFinished(commands: Player.Commands) {
        if (!enabled) {
            resetCommandTracking()
            return
        }
        val hasStop = commands.contains(Player.COMMAND_STOP)
        val hasPlayPause = commands.contains(Player.COMMAND_PLAY_PAUSE)
        if (hasStop) {
            resetCommandTracking()
            if (awaitingUnmute) cancelAwaiting("外部停止指令")
            syncWatcher()
            return
        }
        if (!hasPlayPause) return
        val beforeActive = commandBeforeActive
        val sawPlayAttempt = commandSawPlayAttempt
        resetCommandTracking()
        // 执行前已暂停、执行期间又没有任何起播尝试 → 是通知栏 / 蓝牙 / Android Auto 下发的暂停指令；
        // 哪怕播放器本来就是暂停态（自动暂停等待中）也要取消待恢复标记，避免之后意外自动恢复。
        if (beforeActive == false && !sawPlayAttempt) {
            if (awaitingUnmute) cancelAwaiting("外部暂停指令")
            syncWatcher()
        }
    }

    private fun resetCommandTracking() {
        commandBeforeActive = null
        commandSawPlayAttempt = false
    }

    // ------------------------------------------------------------ 监听协程

    private fun syncWatcher() {
        if (!enabled) {
            stopWatcher()
            return
        }
        val wanted = awaitingUnmute || player.playWhenReady || player.isPlaying
        if (wanted) ensureWatcher() else stopWatcher()
    }

    private fun ensureWatcher() {
        if (!enabled) return
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            while (isActive) {
                if (!enabled) break
                tick()
                if (!enabled) break
                if (!(awaitingUnmute || player.playWhenReady || player.isPlaying)) break
                delay(pollIntervalMs)
            }
        }
    }

    private fun stopWatcher() {
        pollJob?.cancel()
        pollJob = null
    }

    private fun tick() {
        if (!enabled) return
        val muted = isMutedNow()
        val active = player.playWhenReady || player.isPlaying
        if (muted) {
            if (active) {
                // 正在播放时媒体音量被调到 0（或流被静音）：自动暂停并记下待恢复
                if (!awaitingUnmute) onEvent("媒体音量为 0，自动暂停")
                awaitingUnmute = true
                pauseByUs()
            }
            // 已暂停且 awaitingUnmute → 继续等待音量恢复
        } else if (awaitingUnmute) {
            resumeFromUnmute()
        }
    }

    private fun pauseByUs() {
        if (!player.playWhenReady && !player.isPlaying) return
        pendingSelfPause = true
        runCatching { player.pause() }
        // 若 pause() 没有真正造成播放态变化（极少见），别让标记悬空
        if (player.playWhenReady || player.isPlaying) pendingSelfPause = false
    }

    private fun resumeFromUnmute() {
        awaitingUnmute = false
        if (player.playWhenReady || player.isPlaying) return
        onEvent("音量恢复，自动继续播放")
        pendingSelfPlay = true
        runCatching { player.play() }
        if (!player.playWhenReady && !player.isPlaying) pendingSelfPlay = false
    }

    private fun cancelAwaiting(reason: String) {
        if (!awaitingUnmute) return
        awaitingUnmute = false
        onEvent("取消自动恢复：$reason")
    }

    companion object {
        /** 300～500ms 轻量轮询窗口内取整 */
        const val POLL_INTERVAL_MS = 400L
    }
}

/**
 * 服务层单例门面（与 [AudioFocusController] / [TrackVolume] 同一套「UI 与服务同进程共享」思路）。
 *
 * [PlaybackService.onCreate] 里用现有的 `ExoPlayer` 挂载，[PlaybackService.onDestroy] 释放；
 * 设置页切开关时由 [PlaybackEngine.setMuteAutoPause] 调用 [setEnabled] 立即生效。
 */
internal object MuteAutoPauseController {

    private var watcher: MuteAutoPauseWatcher? = null

    val isAwaitingUnmute: Boolean get() = watcher?.isAwaitingUnmute == true

    fun attach(context: Context, player: ExoPlayer, scope: CoroutineScope) {
        watcher?.release()
        val appContext = context.applicationContext
        val audio = runCatching {
            appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        }.getOrNull()
        val initialEnabled = runCatching { Prefs(appContext).muteAutoPause }.getOrDefault(false)
        watcher = MuteAutoPauseWatcher(
            player = player,
            scope = scope,
            isMutedNow = {
                if (audio == null) {
                    false
                } else {
                    val volume = runCatching { audio.getStreamVolume(AudioManager.STREAM_MUSIC) }
                        .getOrDefault(1)
                    val muted = runCatching { audio.isStreamMute(AudioManager.STREAM_MUSIC) }
                        .getOrDefault(false)
                    MuteAutoPausePolicy.isMuted(volume, muted)
                }
            },
            initialEnabled = initialEnabled,
            onEvent = { DiagLog.log("MUTE", it) },
        ).also { it.start() }
    }

    fun release() {
        watcher?.release()
        watcher = null
    }

    fun setEnabled(enabled: Boolean) {
        watcher?.setEnabled(enabled)
    }

    fun onMediaCommandRequested(playerCommand: Int) {
        watcher?.onMediaCommandRequested(playerCommand)
    }

    fun onMediaCommandFinished(commands: Player.Commands) {
        watcher?.onMediaCommandFinished(commands)
    }
}
