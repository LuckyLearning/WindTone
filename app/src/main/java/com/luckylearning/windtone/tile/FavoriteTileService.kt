package com.luckylearning.windtone.tile

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.luckylearning.windtone.MusicApp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.playback.MediaControllerSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 快捷设置磁贴：收藏 / 取消收藏当前正在播放的曲（H1）。
 *
 * ## 为什么是独立磁贴
 *
 * 一个 [TileService] 只有一个点击热区；播放/暂停与下一首已各占一颗，
 * 「收藏当前曲」必须再拆一颗，由用户决定加不加。
 *
 * ## 状态语义
 *
 * - **无当前曲 / 无法识别身份**（空队列、在线直链未入库）：[Tile.STATE_UNAVAILABLE]
 * - **已收藏**：[Tile.STATE_ACTIVE]（系统会用强调色，相当于亮起的红心）
 * - **未收藏**：[Tile.STATE_INACTIVE]
 *
 * 副标题显示歌名；标签固定为「收藏」。落盘走 [com.luckylearning.windtone.data.FavoriteToggle]，
 * 与播放页红心同一套基础设施。
 */
class FavoriteTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val favorites
        get() = (application as MusicApp).container.favorites

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        scope.launch {
            val session = MediaControllerSession.connect(this@FavoriteTileService, 4000L) ?: return@launch
            try {
                val c = session.controller
                val item = c.currentMediaItem ?: return@launch
                val mediaId = item.mediaId.takeIf { it.isNotBlank() } ?: return@launch
                val title = item.mediaMetadata.title?.toString()
                favorites.toggleByMediaId(mediaId, title)
            } finally {
                session.release()
                refreshTile()
            }
        }
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        scope.launch {
            val session = MediaControllerSession.connect(this@FavoriteTileService, 3000L)
            if (session == null) {
                tile.state = Tile.STATE_UNAVAILABLE
                tile.label = getString(R.string.tile_favorite)
                tile.setSubtitleCompat(getString(R.string.tile_idle))
                tile.updateTile()
                return@launch
            }
            try {
                val c = session.controller
                val item = c.currentMediaItem
                val mediaId = item?.mediaId?.takeIf { it.isNotBlank() }
                val title = item?.mediaMetadata?.title?.toString()
                    ?.takeIf { it.isNotBlank() }
                tile.label = getString(R.string.tile_favorite)
                if (mediaId == null || c.mediaItemCount == 0) {
                    tile.state = Tile.STATE_UNAVAILABLE
                    tile.setSubtitleCompat(getString(R.string.tile_empty))
                } else {
                    val fav = favorites.isFavorite(mediaId)
                    if (fav == null) {
                        // 认不出身份（例如纯在线直链）：灰掉，点了也切不了
                        tile.state = Tile.STATE_UNAVAILABLE
                        tile.setSubtitleCompat(title ?: getString(R.string.tile_favorite_unavailable))
                    } else {
                        tile.state = if (fav) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                        tile.setSubtitleCompat(
                            title ?: if (fav) {
                                getString(R.string.tile_favorite_on)
                            } else {
                                getString(R.string.tile_favorite_off)
                            },
                        )
                    }
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                tile.state = Tile.STATE_UNAVAILABLE
                tile.setSubtitleCompat(getString(R.string.tile_idle))
            } finally {
                session.release()
                tile.updateTile()
            }
        }
    }
}
