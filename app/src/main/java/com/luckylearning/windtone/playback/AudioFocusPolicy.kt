package com.luckylearning.windtone.playback

import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.data.SettingsDefaults

/**
 * 音频焦点丢失策略（竞品借鉴：Salt Player v12.2.1「音频焦点丢失策略」）。
 *
 * 场景：车载导航播报、来电、其它应用抢焦点时，音乐怎么办。三档：
 * - [STANDARD] **标准（默认）**：瞬时丢失和 can-duck 都暂停，焦点归还再续播；
 *   永久丢失只暂停、不自动续。用户主动暂停后也不续。决策在 [AudioFocusStateMachine]。
 * - [DUCK] **降音量让行**：瞬时丢失（含播报类 can-duck）不暂停，只把音量
 *   乘上 [Prefs] 无关的 [DUCK_VOLUME]；焦点归还自动恢复原音量；**永久**丢失
 *   仍然暂停（别的应用已长期接管，死扛只会两边都不出声）。
 *   车机导航播报体验强相关：播报完音乐无缝回来，而不是「停一下再 resume」。
 * - [KEEP_PLAYING] **继续播放**：完全忽略焦点丢失（不降音量也不暂停）。
 *   适合「我就是要盖过一切」的场景；注意部分系统 / 车机可能因此直接压制音频流。
 *
 * 三档都由 [AudioFocusController] 自管焦点（播放器 `handleAudioFocus = false`）。
 * 本文件的 [AudioFocusPolicy.react] 只保留降音量系数和历史决策表，供单测对照；
 * 运行时动作以 [AudioFocusStateMachine] 为准。
 */
enum class FocusLossMode {

    /** 标准：丢失（含 can-duck）暂停，仅因焦点暂停的才自动恢复 */
    STANDARD,

    /** 瞬时丢失降音量、归还包括原音量；永久丢失暂停 */
    DUCK,

    /** 忽略焦点丢失，继续播放 */
    KEEP_PLAYING,
}

/**
 * 焦点变化 → 动作 的纯决策。
 *
 * 历史决策表。运行时「什么变化该做什么」在 [AudioFocusStateMachine]；
 * 这里留给 [AudioFocusPolicyTest] 对照，以及 [DUCK_VOLUME]。
 */
object AudioFocusPolicy {

    /** Media3 / ExoPlayer 内建闪避音量（AudioFocusManager 用的就是 0.2） */
    const val DUCK_VOLUME = 0.2f

    /** 焦点变化后应该做的事 */
    enum class Reaction {
        /** 什么都不做 */
        NONE,

        /** 进入降音量（瞬时丢失） */
        DUCK,

        /** 恢复原音量（焦点归还） */
        UNDUCK,

        /** 暂停（永久丢失，DUCK 档也认） */
        PAUSE,
    }

    /** @param focusChange `AudioManager` 的 AUDIOFOCUS_* 常量 */
    fun react(focusChange: Int, mode: FocusLossMode): Reaction {
        if (mode == FocusLossMode.STANDARD) return Reaction.NONE // 历史表：标准档的动作在 AudioFocusStateMachine
        return when (focusChange) {
            android.media.AudioManager.AUDIOFOCUS_GAIN -> Reaction.UNDUCK
            android.media.AudioManager.AUDIOFOCUS_LOSS ->
                if (mode == FocusLossMode.DUCK) Reaction.PAUSE else Reaction.NONE
            android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
            ->
                if (mode == FocusLossMode.DUCK) Reaction.DUCK else Reaction.NONE
            else -> Reaction.NONE
        }
    }
}
