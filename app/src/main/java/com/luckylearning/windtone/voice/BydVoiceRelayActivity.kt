package com.luckylearning.windtone.voice

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * 车机语音中转 Activity：部分车型 / 版本的小迪用 `startActivity` 而不是广播投递指令，
 * 这里与 [BydVoiceReceiver] 走完全相同的解析与分发，处理完立即 `finish()`，不显示界面。
 *
 * `Theme.VoiceRelay` 是透明无动画主题（见 res/values/themes.xml）；必须在
 * `onCreate` 内 finish，否则系统会报「Activity did not call finish()」。
 */
class BydVoiceRelayActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val action = intent?.action
            if (action != null && BydVoiceProtocol.isSupported(action)) {
                BydVoiceBridge.onVoiceIntentReceived(this, action, intent.extras)
            }
        } catch (_: Throwable) {
            // 中转页只负责转发：任何异常都不能让透明 Activity 卡在屏幕上
        } finally {
            finish()
        }
    }

    @Suppress("DEPRECATION")
    override fun finish() {
        super.finish()
        overridePendingTransition(0, 0)
    }
}
