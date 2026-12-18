package com.luckylearning.windtone.playback

import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/**
 * 服务端 [ExoPlayer] 的进程内句柄。
 *
 * 部分 ExoPlayer 能力**不在 `Player` 接口上**，`MediaController` 无法转发，走自定义
 * SessionCommand 又要改一通连接协商。本应用的播放服务与界面**同进程**，直接持引用更简单——
 * 与 [AudioFx] 采用同一套「进程内单例共享」思路。
 *
 * 句柄为空表示服务尚未启动或已销毁，此时调用会被安全忽略。
 */
object PlayerHandle {

    @Volatile
    var player: ExoPlayer? = null
        internal set

    /** 跳转到指定播放位置（毫秒） */
    fun seekTo(ms: Long) {
        runCatching { player?.seekTo(ms) }
    }

    /**
     * 当 `AudioProcessor` 在播放中途由 inactive 转为 active 时，
     * 触发一次当前位置的无缝 flush，使 Media3 `AudioProcessingPipeline` 立即重新挂载激活节点。
     */
    fun refreshAudioPipelineIfNeeded() {
        val p = player ?: return
        val refresh = Runnable {
            runCatching {
                val cur = player ?: return@runCatching
                if (cur !== p || cur.mediaItemCount <= 0) return@runCatching
                if (cur.playbackState == Player.STATE_READY || cur.playbackState == Player.STATE_BUFFERING) {
                    val idx = cur.currentMediaItemIndex
                    if (idx in 0 until cur.mediaItemCount) {
                        cur.seekTo(idx, cur.currentPosition.coerceAtLeast(0L))
                    }
                }
            }
        }
        val looper = runCatching { p.applicationLooper }.getOrNull() ?: Looper.getMainLooper()
        if (Looper.myLooper() == looper) {
            refresh.run()
        } else {
            Handler(looper).post(refresh)
        }
    }
}
