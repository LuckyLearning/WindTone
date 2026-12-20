package com.luckylearning.windtone.playback

import android.net.Uri
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.online.BuiltInSearch
import com.luckylearning.windtone.data.online.OnlineFailover
import com.luckylearning.windtone.data.online.OnlineKeys
import com.luckylearning.windtone.data.online.OnlineTrackStore
import com.luckylearning.windtone.data.online.OnlineUrlMemo
import com.luckylearning.windtone.data.online.source.Quality
import com.luckylearning.windtone.ui.AppStrings

/**
 * 在线曲播放失败时的「换源」动作（引擎扩展，独立成文件避免 PlaybackEngine 继续膨胀）。
 *
 * 身份保持原曲不变：稳定键、队列位置、收藏、歌词偏移都沿用原曲，只把原键对应的
 * 直链换成从别家拿到的可播地址（记进 [OnlineUrlMemo]），并同步当前媒体项。
 */
internal suspend fun PlaybackEngine.failoverOnlineTrack(
    mediaId: String,
    /** false = 播放失败后的自动换源（静默，只在成功后提示） */
    announceStart: Boolean = false,
): Boolean {
    val key = OnlineKeys.parse(mediaId) ?: return false
    val c = controller ?: return false
    val song = currentQueue.firstOrNull { it.stableKey == mediaId } ?: return false
    if (announceStart) {
        messages.post(AppStrings.s(R.string.online_switching_source))
    }
    val store = OnlineTrackStore(app)
    val hit = OnlineFailover.findPlayable(
        store = store,
        excludeKey = mediaId,
        title = song.title,
        artist = song.artist.orEmpty(),
        sourceId = key.sourceId,
        preferred = Quality.of(prefs.onlineQuality),
        durationMs = song.durationMs,
    ) ?: return false

    // 换源直链记在原键名下：后续 resolveKey / 重播 / 切歌回来都能命中，不用再搜一次
    val resolved = hit.resolved.copy(
        sourceName = hit.resolved.sourceName.ifBlank {
            BuiltInSearch.SOURCE_NAMES[hit.track.sourceId] ?: hit.track.sourceId
        },
    )
    OnlineUrlMemo.remember(mediaId, resolved)

    val c2 = controller ?: return false
    // 搜索期间用户可能已经切歌 / 暂停：按控制器当前状态重新定位
    val at = (0 until c2.mediaItemCount).firstOrNull { c2.getMediaItemAt(it).mediaId == mediaId }
        ?: return true
    val isCurrent = at == c2.currentMediaItemIndex
    val pos = if (isCurrent) c2.currentPosition.coerceAtLeast(0L) else 0L
    val shouldPlay = if (isCurrent) c2.playWhenReady else true
    val updated = song.copy(
        uri = Uri.parse(resolved.url).buildUpon().fragment(mediaId).build(),
    )
    currentQueue = currentQueue.map { if (it.stableKey == mediaId) updated else it }
    // 同曲替换：保留 A-B 循环与歌词，不清切歌状态
    if (isCurrent) nextTransitionIsSameItemReplace = true
    c2.replaceMediaItem(at, PlaybackConnection.toMediaItem(updated))
    if (isCurrent) {
        c2.seekTo(at, pos)
        c2.prepare()
        if (shouldPlay) c2.play()
    }
    saveQueue()
    val label = resolved.sourceName.takeIf { it.isNotBlank() }
        ?: BuiltInSearch.SOURCE_NAMES[hit.track.sourceId]
        ?: hit.track.sourceId
    messages.post(AppStrings.s(R.string.online_switched_source, label, resolved.quality.label))
    return true
}

/**
 * 按新的音质偏好重载当前在线曲：清掉 C 键直链备忘录，按新档位重新取址并原地替换媒体项，
 * 保持播放进度。取不到时恢复旧直链与前一份备忘录，不让「换了档反而播不了」。
 */
internal suspend fun PlaybackEngine.reloadCurrentOnlineAtQuality(mediaId: String, qualityId: String): Boolean {
    val c = controller ?: return false
    val store = OnlineTrackStore(app)
    val old = OnlineUrlMemo.peek(mediaId)
    OnlineUrlMemo.forget(mediaId)
    val fresh = com.luckylearning.windtone.data.online.OnlineResolver.resolveKey(
        mediaId,
        store,
        Quality.of(qualityId),
    )
    if (fresh == null) {
        old?.let { OnlineUrlMemo.remember(mediaId, it) }
        return false
    }
    val song = currentQueue.firstOrNull { it.stableKey == mediaId } ?: return true
    val at = (0 until c.mediaItemCount).firstOrNull { c.getMediaItemAt(it).mediaId == mediaId }
        ?: return true
    val isCurrent = at == c.currentMediaItemIndex
    val pos = if (isCurrent) c.currentPosition.coerceAtLeast(0L) else 0L
    val shouldPlay = if (isCurrent) c.playWhenReady else true
    val updated = song.copy(
        uri = Uri.parse(fresh.url).buildUpon().fragment(mediaId).build(),
    )
    currentQueue = currentQueue.map { if (it.stableKey == mediaId) updated else it }
    if (isCurrent) nextTransitionIsSameItemReplace = true
    c.replaceMediaItem(at, PlaybackConnection.toMediaItem(updated))
    if (isCurrent) {
        c.seekTo(at, pos)
        c.prepare()
        if (shouldPlay) c.play()
    }
    saveQueue()
    messages.post(AppStrings.s(R.string.online_switched_quality, fresh.quality.label))
    return true
}
