package com.luckylearning.windtone.playback

import android.content.Context
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider

/**
 * 通知栏文案：若 MediaMetadata.description 已写入当前歌词行（见 [com.luckylearning.windtone.lyrics.LockScreenLyricPublisher]），
 * 优先用它作为 content text；否则回落默认（艺人等）。
 *
 * 锁屏 / 车机面板仍直接读 description（SYNOPSIS）；本 Provider 只补齐
 * Media3 默认通知「第二行往往只显示艺人、不读 description」的缺口。
 *
 * 不改 [getMediaButtons]：Media3 1.4.1 先放上一首、播放/暂停、下一首，再追加
 * session 的 custom layout。收藏按钮是那份 layout 里唯一的一项，因此落在下一首之后，
 * 也不会写进紧凑通知的三个坑位。
 */
@UnstableApi
class LyricMediaNotificationProvider(context: Context) : DefaultMediaNotificationProvider(context) {

    override fun getNotificationContentText(metadata: MediaMetadata): CharSequence? {
        val desc = metadata.description
        if (!desc.isNullOrBlank()) return desc
        return super.getNotificationContentText(metadata)
    }
}
