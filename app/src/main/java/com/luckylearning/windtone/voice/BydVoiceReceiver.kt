package com.luckylearning.windtone.voice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 车机语音广播接收器：监听比亚迪小迪原生 `com.byd.action.AUTOVOICE_*`
 * 与酷我车机协议 `cn.kuwo.kwmusicauto.action.*`。
 *
 * Manifest 里导出（车机以小迪 / 酷我系统应用身份发广播，本应用无法收窄发送方），
 * 但接收器只做「解析 + 转交 [com.luckylearning.windtone.playback.PlaybackService]」，
 * 真正的播放控制仍然落在应用唯一的 ExoPlayer 上。
 */
class BydVoiceReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (!BydVoiceProtocol.isSupported(action)) return
        BydVoiceBridge.onVoiceIntentReceived(context, action, intent.extras)
    }
}
