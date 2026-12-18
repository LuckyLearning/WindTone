package com.luckylearning.windtone.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.luckylearning.windtone.diag.DiagLog

/**
 * 标准档仍由 Media3 管焦点。长期丢失会清掉 playWhenReady；瞬时丢失只抑制输出，
 * 但对方停播未必归还焦点。两者都在原曲上等候，Media3 自行恢复时立即撤销观察。
 *
 * 等候不设时长上限：视频、长音频连续播放几十分钟后停播同样要续播 —— 之前用
 * 10 分钟超时兜底，结果对方播得久一点就再也续不上。结束等待只认明确信号
 * （用户暂停 / 切歌 / 耳机断开 / 睡眠定时 / 曲目结束 / 服务释放）。
 */
internal class StandardFocusResume(
    private val context: Context,
    private val player: Player,
    private val onFinished: () -> Unit = {},
) : Player.Listener, Runnable {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(player.applicationLooper)
    private var hadPlayback = player.isPlaying
    private var pendingId: String? = null
    private var startedAt = 0L
    private var sawActivity = false
    private var quietSince: Long? = null
    val isPending: Boolean get() = pendingId != null

    private val suppressedByFocus: Boolean
        get() = player.playbackSuppressionReason ==
            Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS

    // 已经暂停时拔耳机不会再触发 playWhenReady 变化，仍要阻止外放。
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = cancel("耳机断开")
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) {
            hadPlayback = true
            cancel("已恢复播放")
        }
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        DiagLog.log("FOCUS", "播放意图=$playWhenReady 原因=$reason 状态=${player.playbackState}")
        if (playWhenReady) {
            if (!suppressedByFocus) cancel("重新播放")
            return
        }
        val wasPlaying = hadPlayback
        hadPlayback = false
        // 首次起播被拒绝也可能报告焦点丢失，不能因此循环发起播放。
        if (wasPlaying && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS) {
            begin()
        } else {
            cancel("其他暂停")
        }
    }

    override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
        if (!player.playWhenReady) return // 瞬时转长期丢失时，不能撤掉刚登记的等待
        if (suppressedByFocus && hadPlayback) begin() else cancel("抑制状态改变")
    }

    private fun begin() {
        if (isPending) return
        val id = player.currentMediaItem?.mediaId ?: return
        if (player.playbackState != Player.STATE_READY && player.playbackState != Player.STATE_BUFFERING) return

        ContextCompat.registerReceiver(
            context, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        pendingId = id
        startedAt = SystemClock.elapsedRealtime()
        sawActivity = false
        quietSince = null
        DiagLog.log("FOCUS", "等待续播：瞬时抑制=$suppressedByFocus")
        // 等自己的 AudioTrack 停下来，避免把残留输出当成对方的播放。
        handler.postDelayed(this, SAMPLE_MS)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        // 锁屏歌词、封面更新也会替换同一首歌。
        if (mediaItem?.mediaId != pendingId) cancel("曲目改变")
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED) {
            hadPlayback = false
            cancel("播放结束")
        }
    }

    override fun run() {
        val id = pendingId ?: return
        val now = SystemClock.elapsedRealtime()
        val elapsed = now - startedAt
        if (player.playWhenReady && !suppressedByFocus) return cancel("不再失焦")
        if (player.currentMediaItem?.mediaId != id) return cancel("曲目改变")

        val manager = audio ?: return cancel("无音频服务")
        val busy = runCatching {
            // 部分设备的 isMusicActive 不反映视频音轨；普通应用只能看到已激活的匿名配置。
            manager.mode != AudioManager.MODE_NORMAL || manager.isMusicActive ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                    manager.activePlaybackConfigurations.isNotEmpty())
        }.getOrElse { return cancel("读取音频状态失败：${it.javaClass.simpleName}") }
        if (busy) {
            if (!sawActivity || quietSince != null) DiagLog.log("FOCUS", "系统仍有音频活动")
            sawActivity = true
            quietSince = null
        } else if (player.playbackState == Player.STATE_READY) {
            // 短视频可能在系统淡出结束、下发长期失焦前就已关闭。此时等更久再确认，
            // 瞬时失焦则不能仅凭安静就打断导航、来电等尚未结束的焦点请求。
            val quietMs = when {
                sawActivity -> QUIET_MS
                !player.playWhenReady -> SHORT_CLIP_GRACE_MS
                elapsed >= START_WINDOW_MS -> return cancel("瞬时失焦未观察到音频")
                else -> START_WINDOW_MS
            }
            val since = quietSince
            if (since == null) {
                quietSince = now
                DiagLog.log("FOCUS", "系统安静，已观察到音频=$sawActivity")
            } else if (now - since >= quietMs) {
                // 先清除本次意图，避免焦点申请失败时把拒绝回调当成新的丢失。
                hadPlayback = false
                cancel("尝试续播")
                player.play()
                DiagLog.log("FOCUS", "续播结果：意图=${player.playWhenReady} 播放=${player.isPlaying} 抑制=${player.playbackSuppressionReason}")
                return
            }
        }
        handler.postDelayed(this, SAMPLE_MS)
    }

    fun cancel(reason: String = "外部取消") {
        if (pendingId == null) return
        pendingId = null
        handler.removeCallbacks(this)
        context.unregisterReceiver(noisyReceiver)
        DiagLog.log("FOCUS", "结束等待：$reason")
        onFinished()
    }

    private companion object {
        const val SAMPLE_MS = 500L
        const val QUIET_MS = 1_000L
        const val SHORT_CLIP_GRACE_MS = 4_000L
        const val START_WINDOW_MS = 10_000L
    }
}
