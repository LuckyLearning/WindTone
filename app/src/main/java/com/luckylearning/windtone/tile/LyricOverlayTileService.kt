package com.luckylearning.windtone.tile

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.luckylearning.windtone.MainActivity
import com.luckylearning.windtone.MusicApp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.playback.OverlayActions
import com.luckylearning.windtone.overlay.LyricOverlayBridge

/**
 * 快捷设置磁贴：桌面悬浮歌词总开关（阶段四 ⑧）。
 *
 * ## 行为
 *
 * - 已授权且关闭 → 打开悬浮歌词（走 [OverlayActions.setLyricOverlay]，
 *   落盘 / 引擎状态 / 启动悬浮窗服务 / 预览一次全部由引擎负责，与设置页同一个入口）。
 * - 已开启 → 关闭。
 * - 未授予「显示在其他应用上层」→ 不预先置 `true`（否则界面显示开着、桌面却什么都没有），
 *   而是跳系统授权页；授权回来后下一次点磁贴 / 打开应用即生效。
 *
 * 磁贴状态只反映真实状态：`lyricOverlay && canDrawOverlay` 才亮。
 *
 * 与 [PlaybackTileService] 等不同，这里**不需要**连 MediaController：开关本身是
 * 纯本地偏好 + 服务起停，不依赖播放会话；多连一次控制器只会在冷启动时白等。
 */
class LyricOverlayTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val app = application as? MusicApp ?: return
        val prefs = app.container.prefs
        val enabled = prefs.lyricOverlay
        if (enabled) {
            app.container.playback.setLyricOverlay(false)
        } else if (LyricOverlayBridge.canDraw(this)) {
            app.container.playback.setLyricOverlay(true)
        } else {
            openOverlayPermissionPage()
            refreshTile()
            return
        }
        refreshTile()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val app = application as? MusicApp
        val enabled = app?.container?.prefs?.lyricOverlay == true
        val canDraw = LyricOverlayBridge.canDraw(this)
        val active = enabled && canDraw
        tile.label = getString(R.string.tile_lyric_overlay)
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.setSubtitleCompat(
            when {
                active -> getString(R.string.tile_lyric_overlay_on)
                !canDraw -> getString(R.string.tile_lyric_overlay_need_permission)
                else -> getString(R.string.tile_lyric_overlay_off)
            }
        )
        tile.updateTile()
    }

    /**
     * 跳系统「显示在其他应用上层」授权页。
     *
     * 各 ROM 对带 `package:` 的 `ACTION_MANAGE_OVERLAY_PERMISSION` 支持不一，
     * 与设置页 [com.luckylearning.windtone.ui.startOverlayPermissionPage] 同样逐级降级：
     * 包内授权页 → 不带 data 的系统列表 → 本应用详情页。都不可用时退回打开应用，
     * 至少不是点了没反应。
     */
    private fun openOverlayPermissionPage() {
        val candidates = listOf(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        val intent = candidates.firstOrNull {
            runCatching { it.resolveActivity(packageManager) != null }.getOrDefault(false)
        } ?: candidates.last()
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startActivityAndCollapse(
                    PendingIntent.getActivity(
                        this, REQUEST_PERMISSION, intent,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                )
            } else {
                @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
                startActivityAndCollapse(intent)
            }
        }
    }

    companion object {
        private const val REQUEST_PERMISSION = 32

        /** 让已添加到通知面板的磁贴立即重读状态（设置页开关 / 权限变化后调用） */
        fun notifyState(context: Context) {
            runCatching {
                requestListeningState(
                    context,
                    ComponentName(context, LyricOverlayTileService::class.java),
                )
            }
        }
    }
}
