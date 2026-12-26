package com.luckylearning.windtone.playback

import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.data.SettingsDefaults

/**
 * 音频焦点丢失策略（竞品借鉴：Salt Player v12.2.1「音频焦点丢失策略」）。
 *
 * 场景：车载导航播报、来电、其它应用抢焦点时，音乐怎么办。三档：
 * - [STANDARD] **标准（默认）**：瞬时 / 永久丢失都暂停，可闪避（can-duck）降音量；
 *   因失焦暂停的，**焦点归还时自动续播**（[StandardFocusResume]）。Media3 内建处理
 *   只在瞬时丢失后恢复，永久丢失后即便系统归还焦点也不会再播，所以这一档也自己管焦点。
 * - [DUCK] **降音量让行**：瞬时丢失（含播报类 can-duck）不暂停，只把音量
 *   乘上 [Prefs] 无关的 [DUCK_VOLUME]；焦点归还自动恢复原音量；**永久**丢失
 *   仍然暂停（别的应用已长期接管，死扛只会两边都不出声）。
 *   车机导航播报体验强相关：播报完音乐无缝回来，而不是「停一下再 resume」。
 * - [KEEP_PLAYING] **继续播放**：完全忽略焦点丢失（不降音量也不暂停）。
 *   适合「我就是要盖过一切」的场景；注意部分系统 / 车机可能因此直接压制音频流。
 *
 * 实现形态：三档都由 [AudioFocusController] 自管 `AudioFocusRequest`（服务侧把
 * 播放器的 `handleAudioFocus` 关掉），决策集中在本纯函数，可 JVM 单测。
 */
enum class FocusLossMode {

    /** 标准：失焦暂停、可闪避时降音量、焦点归还自动续播 */
    STANDARD,

    /** 瞬时丢失降音量、归还包括原音量；永久丢失暂停 */
    DUCK,

    /** 忽略焦点丢失，继续播放 */
    KEEP_PLAYING,
}

/**
 * 焦点变化 → 动作 的纯决策。
 *
 * [AudioFocusController] 只负责把 [Reaction] 落到播放器上；「什么变化该做什么」
 * 全部在这里，方便单测覆盖。
 */
object AudioFocusPolicy {

    /** Media3 / ExoPlayer 内建闪避音量（AudioFocusManager 用的就是 0.2） */
    const val DUCK_VOLUME = 0.2f

    /**
     * 用户主动暂停后是否继续持有音频焦点。
     *
     * 车机（比亚迪 DiLink）在音频焦点一释放时就拉起默认音乐软件接管媒体会话，
     * 所以车机版默认开启本项：只要开关开、当前确实握着焦点、且不是失焦等待续播 / 缓冲，
     * 就继续占着焦点，等用户点继续播放时直接起播，不被抢会话。
     * 其它应用明确请求长期焦点时仍会收到 `AUDIOFOCUS_LOSS`，由控制器正常让出。
     */
    fun shouldHoldFocusWhenPaused(
        holdSetting: Boolean,
        hasFocus: Boolean,
        resumePending: Boolean,
        isBuffering: Boolean,
    ): Boolean = holdSetting && hasFocus && !resumePending && !isBuffering

    /** 焦点变化后应该做的事 */
    enum class Reaction {
        /** 什么都不做 */
        NONE,

        /** 进入降音量（瞬时丢失） */
        DUCK,

        /** 恢复原音量（焦点归还） */
        UNDUCK,

        /** 暂停（DUCK 档只在永久丢失时暂停） */
        PAUSE,
    }

    /** @param focusChange `AudioManager` 的 AUDIOFOCUS_* 常量 */
    fun react(focusChange: Int, mode: FocusLossMode): Reaction {
        if (focusChange != android.media.AudioManager.AUDIOFOCUS_GAIN &&
            mode == FocusLossMode.KEEP_PLAYING
        ) {
            return Reaction.NONE // 该档不理会任何丢失；归还仍恢复音量，防止残留降音量
        }
        return when (focusChange) {
            android.media.AudioManager.AUDIOFOCUS_GAIN -> Reaction.UNDUCK
            // 永久丢失：两档都暂停（别的应用已接管，死扛只会两边都不出声）
            android.media.AudioManager.AUDIOFOCUS_LOSS -> Reaction.PAUSE
            // 标准档瞬时丢失也暂停，焦点归还后续播；降音量档照常只降音量
            android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ->
                if (mode == FocusLossMode.DUCK) Reaction.DUCK else Reaction.PAUSE
            android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> Reaction.DUCK
            else -> Reaction.NONE
        }
    }
}
