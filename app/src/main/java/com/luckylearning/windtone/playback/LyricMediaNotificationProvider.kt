package com.luckylearning.windtone.playback

import android.content.Context
import android.os.Bundle
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList

/**
 * 通知栏文案：若 MediaMetadata.description 已写入当前歌词行（见 [com.luckylearning.windtone.lyrics.LockScreenLyricPublisher]），
 * 优先用它作为 content text；否则回落默认（艺人等）。
 *
 * 锁屏 / 车机面板仍直接读 description（SYNOPSIS）；本 Provider 只补齐
 * Media3 默认通知「第二行往往只显示艺人、不读 description」的缺口。
 *
 * 不改按钮：Media3 1.4.1 先放上一首、播放/暂停、下一首，再追加
 * session 的 custom layout。收藏按钮是那份 layout 里唯一的一项，因此落在下一首之后，
 * 也不会写进紧凑通知的三个坑位。
 *
 * 另外用组合方式包一层 [MediaNotification.Provider.Callback]：见 [createNotification]
 * 里的说明 —— Media3 1.4.1 的异步封面回调会绕过 `MediaSessionService` 的异常捕获，
 * 后台补通知时可能把 `ForegroundServiceStartNotAllowedException` 抛到主线程直接崩溃。
 */
@UnstableApi
class LyricMediaNotificationProvider(context: Context) : MediaNotification.Provider {

    private val delegate = object : DefaultMediaNotificationProvider(context) {
        override fun getNotificationContentText(metadata: MediaMetadata): CharSequence? {
            val desc = metadata.description
            if (!desc.isNullOrBlank()) return desc
            return super.getNotificationContentText(metadata)
        }
    }

    override fun createNotification(
        session: MediaSession,
        mediaButtons: ImmutableList<CommandButton>,
        actionFactory: MediaNotification.ActionFactory,
        callback: MediaNotification.Provider.Callback,
    ): MediaNotification {
        // DefaultMediaNotificationProvider 在封面 Bitmap 异步加载完成后，会通过回调再次触发
        // MediaNotificationManager.updateNotificationInternal() → startForeground() →
        // ContextCompat.startForegroundService()。这条回调跑在 Handler 消息里，绕过了
        // MediaSessionService.onUpdateNotificationInternal() 的 try/catch；当应用在后台且
        // 系统不允许启动前台服务时，异常会直接抛到主线程导致崩溃（车机上表现为时不时弹出报错框）。
        // 这里包一层：确认是后台前台服务限制就交给 PlaybackService 降级处理，不再抛出。
        val guarded = object : MediaNotification.Provider.Callback {
            override fun onNotificationChanged(notification: MediaNotification) {
                try {
                    callback.onNotificationChanged(notification)
                } catch (e: IllegalStateException) {
                    if (isForegroundStartNotAllowed(e)) {
                        PlaybackService.onForegroundStartBlocked("通知刷新", e)
                    } else {
                        throw e
                    }
                }
            }
        }
        return delegate.createNotification(session, mediaButtons, actionFactory, guarded)
    }

    override fun handleCustomCommand(
        session: MediaSession,
        action: String,
        extras: Bundle,
    ): Boolean = delegate.handleCustomCommand(session, action, extras)
}
