package com.luckylearning.windtone.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Handler
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.luckylearning.windtone.diag.DiagLog

/**
 * 标准档的「失焦暂停 → 焦点归还后自动续播」。
 *
 * 续播以**系统的焦点归还事件为主**：失焦时记下「这次暂停是焦点造成的」，对方释放焦点后
 * 系统回调 `AUDIOFOCUS_GAIN`，[onFocusRegained] 直接续播 —— 不靠轮询去猜对方停没停，
 * 也不看失焦持续了多久。
 *
 * 轮询只做兜底：有些应用停了声音却一直占着焦点、不主动释放，系统不会发归还事件。
 * 这时等系统真正安静（正在出声的播放器一个都没有）满 [QUIET_MS] 后，重新申请焦点并续播。
 * 判定只认 [AudioManager.isMusicActive]（真正在出声的播放器）。系统的
 * activePlaybackConfigurations 列表里也有暂停但未释放的播放器（包括我们自己刚暂停的音轨），
 * 且没有公开接口区分状态；旧版把整个列表非空算成「系统忙」，对方播得稍久一点就永远等不到安静。
 *
 * 等候不设时长上限；结束等待只认明确信号（用户暂停 / 切歌 / 耳机断开 / 睡眠定时 / 服务释放）。
 */
internal class StandardFocusResume(
    private val context: Context,
    private val player: Player,
    /** 兜底续播：重新申请焦点，成功则起播 */
    private val onRequestResume: () -> Unit = {},
    private val onFinished: () -> Unit = {},
) : Player.Listener, Runnable {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(player.applicationLooper)
    private var pendingId: String? = null
    private var pausingForFocus = false
    private var quietSince: Long? = null
    private var noisyRegistered = false

    val isPending: Boolean get() = pendingId != null

    // 已经暂停时拔耳机不会再触发播放意图变化，仍要阻止焦点归还后从扬声器外放。
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = cancel("耳机断开")
    }

    // ------------------------------------------------------------ 焦点事件入口

    /**
     * 焦点丢失、即将因失焦暂停之前调用（必须在 `player.pause()` 之前）。
     * 没有在播就不登记，否则焦点归还时会把用户早已暂停的曲目播出来。
     *
     * @param watchForSilence 永久丢失传 true：对方可能停声却一直占着焦点，需要兜底轮询。
     *   瞬时丢失传 false：对方按约定一定会归还焦点，安静只说明它还没出声，不能去抢。
     */
    fun arm(watchForSilence: Boolean = true) {
        if (isPending || !player.playWhenReady) return
        val id = player.currentMediaItem?.mediaId ?: return
        if (player.playbackState != Player.STATE_READY && player.playbackState != Player.STATE_BUFFERING) return

        ContextCompat.registerReceiver(
            context, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        noisyRegistered = true
        pausingForFocus = true
        pendingId = id
        quietSince = null
        DiagLog.log("FOCUS", "失焦暂停，等待焦点归还")
        if (watchForSilence) {
            // 等自己的 AudioTrack 停下来，避免把它当成对方的播放。
            handler.postDelayed(this, SAMPLE_MS)
        }
    }

    /** 焦点归还：仍在等待就从原位置续播 */
    fun onFocusRegained() {
        if (!isPending) return
        cancel("焦点归还")
        player.play()
        DiagLog.log("FOCUS", "续播结果：意图=${player.playWhenReady} 播放=${player.isPlaying}")
    }

    // ------------------------------------------------------------ 播放器事件

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) cancel("已恢复播放")
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        DiagLog.log("FOCUS", "播放意图=$playWhenReady 原因=$reason 状态=${player.playbackState}")
        if (playWhenReady) {
            cancel("重新播放")
        } else if (pausingForFocus) {
            // 这次的暂停就是 [arm] 登记的那一次，保持等待
            pausingForFocus = false
        } else {
            cancel("用户暂停")
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        // 锁屏歌词、封面更新也会替换同一首歌。
        if (mediaItem?.mediaId != pendingId) cancel("曲目改变")
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED) {
            cancel("播放结束")
        }
    }

    // ------------------------------------------------------------ 兜底轮询

    override fun run() {
        val id = pendingId ?: return
        if (player.playWhenReady) return cancel("已在播放")
        if (player.currentMediaItem?.mediaId != id) return cancel("曲目改变")

        val manager = audio ?: return cancel("无音频服务")
        val busy = runCatching { isSomeoneAudible(manager) }
            .getOrElse { return cancel("读取音频状态失败：${it.javaClass.simpleName}") }
        val now = SystemClock.elapsedRealtime()
        if (busy) {
            if (quietSince != null) DiagLog.log("FOCUS", "系统又有声音了")
            quietSince = null
        } else {
            val since = quietSince ?: now.also {
                quietSince = it
                DiagLog.log("FOCUS", "系统安静，开始计时")
            }
            if (now - since >= QUIET_MS) {
                // 先清除本次等待，避免申请被拒时把结果当成新的失焦。
                cancel("对方已停声，重新申请焦点")
                onRequestResume()
                DiagLog.log("FOCUS", "兜底续播结果：意图=${player.playWhenReady} 播放=${player.isPlaying}")
                return
            }
        }
        handler.postDelayed(this, SAMPLE_MS)
    }

    /** 系统里是否还有正在出声的播放器（通话中一律算忙） */
    private fun isSomeoneAudible(manager: AudioManager): Boolean =
        manager.mode != AudioManager.MODE_NORMAL || manager.isMusicActive

    fun cancel(reason: String = "外部取消") {
        val wasPending = pendingId != null
        if (!wasPending && !noisyRegistered) return
        pendingId = null
        pausingForFocus = false
        quietSince = null
        handler.removeCallbacks(this)
        if (noisyRegistered) {
            noisyRegistered = false
            // 系统/测试环境可能已先行注销（如进程重建），注销失败不能反过来把取消流程打断。
            runCatching { context.unregisterReceiver(noisyReceiver) }
        }
        if (wasPending) {
            DiagLog.log("FOCUS", "结束等待：$reason")
            onFinished()
        }
    }

    private companion object {
        const val SAMPLE_MS = 1_000L

        /** 系统连续安静这么久，才认为占着焦点的对方真的停了（给缓冲、句间停顿留余量） */
        const val QUIET_MS = 4_000L
    }
}
