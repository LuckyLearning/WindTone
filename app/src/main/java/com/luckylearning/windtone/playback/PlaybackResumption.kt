package com.luckylearning.windtone.playback

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.luckylearning.windtone.data.aliyun.AliyunPlaybackWindow
import com.luckylearning.windtone.data.db.PlayerStateEntity
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.TrackFragment
import com.luckylearning.windtone.data.online.OnlineKeys

/**
 * 系统媒体恢复（Media3 `onPlaybackResumption`）用的队列快照。
 *
 * 车机重启后，方向盘 / 蓝牙 / 系统媒体面板按播放时，服务是空的。
 * Media3 要求实现该回调并交回**整队列**、当前下标和进度；只交一首会导致
 * 上一首 / 下一首无处可去。开机阶段网络可能还没好，所以这里只给本地可播
 * 地址或占位地址，不在回调里现取直链。
 */
internal data class ResumptionPlaylist(
    val items: List<MediaItem>,
    val startIndex: Int,
    val startPositionMs: Long,
    val shuffle: Boolean,
    val repeatMode: Int,
)

internal object PlaybackResumption {

    fun mediaItemFor(song: Song): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(song.title)
            .setArtist(song.artistOrUnknown)
            .setAlbumTitle(song.albumOrUnknown)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .build()
        return MediaItem.Builder()
            .setUri(playableUri(song))
            .setMediaId(song.stableKey)
            .setMediaMetadata(metadata)
            .build()
    }

    fun playableUri(song: Song): Uri {
        val key = song.stableKey
        if (OnlineKeys.isOnlineKey(key)) return OnlineKeys.pendingUri(key)
        if (TrackFragment.cacheKeyOfMediaId(key)) {
            val fragment = key.removePrefix("aliyun:")
            return AliyunPlaybackWindow.pendingUri(fragment)
        }
        return song.uri
    }

    fun fromPlan(plan: RestorePlan.Restore): ResumptionPlaylist {
        val items = plan.songs.map { mediaItemFor(it) }
        val index = plan.index.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        return ResumptionPlaylist(
            items = items,
            startIndex = if (items.isEmpty()) 0 else index,
            startPositionMs = plan.positionMs.coerceAtLeast(0L),
            shuffle = plan.state?.shuffle ?: false,
            repeatMode = plan.state?.repeatMode ?: 0,
        )
    }

    fun fromSongs(
        songs: List<Song>,
        currentSongId: Long?,
        positionMs: Long,
        state: PlayerStateEntity?,
    ): ResumptionPlaylist? {
        if (songs.isEmpty()) return null
        val index = songs.indexOfFirst { it.dbId == currentSongId }.takeIf { it >= 0 } ?: 0
        val pos = restoredPositionMs(positionMs, songs[index].durationMs)
        return ResumptionPlaylist(
            items = songs.map { mediaItemFor(it) },
            startIndex = index,
            startPositionMs = pos,
            shuffle = state?.shuffle ?: false,
            repeatMode = state?.repeatMode ?: 0,
        )
    }
}
