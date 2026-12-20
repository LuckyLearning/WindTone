package com.luckylearning.windtone.playback

import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.TrackResumeStore
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.ui.AppStrings
import kotlinx.coroutines.flow.update

/**
 * 长音频逐曲断点（v1.3.80）：切走时记住进度、切回来续播。
 * 与「断点续播」（杀进程重开恢复队列与当前曲位置）互补；短歌不参与。
 */
internal fun PlaybackEngine.rememberLeavingTrackPosition(song: Song, positionMs: Long, durationMs: Long) {
    val dur = maxOf(durationMs, song.durationMs)
    if (dur < TrackResumeStore.MIN_DURATION_MS) return
    if (TrackResumeStore.shouldRemember(dur, positionMs)) {
        TrackResumeStore.save(app, song.stableKey, positionMs)
    } else if (positionMs >= dur - TrackResumeStore.END_MARGIN_MS) {
        // 听到结尾（或手动拖到末尾）→ 清掉旧进度，下次从头开始
        TrackResumeStore.clear(app, song.stableKey)
    }
}

/**
 * 切到新曲后尝试续播：只在当前位置还在起点附近时生效，
 * 不覆盖「恢复队列」带回来的进度，也不打断用户刚拖到的位置。
 */
internal fun PlaybackEngine.applySavedTrackResume(song: Song, index: Int) {
    val c = controller ?: return
    val dur = maxOf(song.durationMs, c.duration, _player.value.durationMs)
    if (dur < TrackResumeStore.MIN_DURATION_MS) return
    if (c.currentPosition > 2_000L) return
    val saved = TrackResumeStore.positionOf(app, song.stableKey)
    if (!TrackResumeStore.shouldResume(dur, saved)) return
    c.seekTo(index, saved)
    _progress.update { it.copy(positionMs = saved) }
    messages.postWithAction(
        AppStrings.s(R.string.resume_continue_from, formatResumeClock(saved)),
        AppStrings.s(R.string.resume_from_start),
    ) {
        val running = app as? com.luckylearning.windtone.MusicApp
        running?.container?.playback?.let { engine ->
            TrackResumeStore.clear(engine.app, song.stableKey)
            engine.controller?.seekTo(0L)
        }
    }
}

internal fun formatResumeClock(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
