package com.luckylearning.windtone.playback

import android.os.Build

/**
 * 判断异常是否属于「Android 12+ 后台不允许启动前台服务」。
 *
 * 典型场景：车机开机后台起播 / 语音点歌 / 媒体按键在应用退到后台后拉起播放，
 * Media3 的 `MediaNotificationManager.startForeground()` 内部会调
 * `ContextCompat.startForegroundService()`；此时系统若判定应用处于后台且没有豁免，
 * 会抛出 `ForegroundServiceStartNotAllowedException`（继承自 `IllegalStateException`）。
 *
 * 注意：不能只按 `IllegalStateException` 粗吞，必须按类名/类型确认，避免掩盖其它状态错误。
 */
internal fun isForegroundStartNotAllowed(t: Throwable): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        t is android.app.ForegroundServiceStartNotAllowedException
    ) {
        return true
    }
    val name = t.javaClass.name
    return name.endsWith("ForegroundServiceStartNotAllowedException") ||
        name.endsWith("BackgroundServiceStartNotAllowedException")
}
