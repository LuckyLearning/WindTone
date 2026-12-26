package com.luckylearning.windtone.playback

import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 音频焦点丢失策略决策（竞品借鉴：Salt Player v12.2.1）。
 *
 * 关键契约：
 * - STANDARD 档：瞬时 / 永久丢失都暂停（控制器登记等焦点归还后续播），可闪避时降音量；
 * - DUCK 档：瞬时丢失（含 can-duck）降音量、归还恢复、永久丢失暂停；
 * - KEEP_PLAYING 档：一切丢失都忽略，只有归还恢复音量（防御性，正常不会 duck 过）。
 */
class AudioFocusPolicyTest {

    @Test
    fun standardModePausesOnEveryLossAndRestoresVolumeOnGain() {
        // 永久与瞬时丢失都暂停；续播由控制器在焦点归还时触发（StandardFocusResume）
        assertEquals(
            AudioFocusPolicy.Reaction.PAUSE,
            AudioFocusPolicy.react(AudioManager.AUDIOFOCUS_LOSS, FocusLossMode.STANDARD),
        )
        assertEquals(
            AudioFocusPolicy.Reaction.PAUSE,
            AudioFocusPolicy.react(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, FocusLossMode.STANDARD),
        )
        // 导航播报属 can-duck：与系统默认一致，只压低音量
        assertEquals(
            AudioFocusPolicy.Reaction.DUCK,
            AudioFocusPolicy.react(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK, FocusLossMode.STANDARD),
        )
        assertEquals(
            AudioFocusPolicy.Reaction.UNDUCK,
            AudioFocusPolicy.react(AudioManager.AUDIOFOCUS_GAIN, FocusLossMode.STANDARD),
        )
    }

    @Test
    fun duckModeDucksOnTransientLossAndRestoresOnGain() {
        assertEquals(
            AudioFocusPolicy.Reaction.DUCK,
            AudioFocusPolicy.react(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, FocusLossMode.DUCK),
        )
        // 导航播报属 can-duck：也是降音量而不是暂停
        assertEquals(
            AudioFocusPolicy.Reaction.DUCK,
            AudioFocusPolicy.react(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK, FocusLossMode.DUCK),
        )
        assertEquals(
            AudioFocusPolicy.Reaction.UNDUCK,
            AudioFocusPolicy.react(AudioManager.AUDIOFOCUS_GAIN, FocusLossMode.DUCK),
        )
    }

    @Test
    fun duckModePausesOnPermanentLoss() {
        assertEquals(
            AudioFocusPolicy.Reaction.PAUSE,
            AudioFocusPolicy.react(AudioManager.AUDIOFOCUS_LOSS, FocusLossMode.DUCK),
        )
    }

    @Test
    fun keepPlayingModeIgnoresEveryLoss() {
        AudioManager.AUDIOFOCUS_LOSS.let { assertEquals(AudioFocusPolicy.Reaction.NONE, AudioFocusPolicy.react(it, FocusLossMode.KEEP_PLAYING)) }
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT.let { assertEquals(AudioFocusPolicy.Reaction.NONE, AudioFocusPolicy.react(it, FocusLossMode.KEEP_PLAYING)) }
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK.let { assertEquals(AudioFocusPolicy.Reaction.NONE, AudioFocusPolicy.react(it, FocusLossMode.KEEP_PLAYING)) }
        // 归还仍要恢复音量：万一先前处于 duck 态再切到本档，焦点归还把它拉回来
        assertEquals(
            AudioFocusPolicy.Reaction.UNDUCK,
            AudioFocusPolicy.react(AudioManager.AUDIOFOCUS_GAIN, FocusLossMode.KEEP_PLAYING),
        )
    }

    @Test
    fun duckVolumeMatchesMedia3BuiltIn() {
        // 与 ExoPlayer AudioFocusManager 的闪避音量一致，用户从 STANDARD 切 DUCK 听感连续
        assertEquals(0.2f, AudioFocusPolicy.DUCK_VOLUME, 0f)
    }

    @Test
    fun pauseHoldFocusKeepsFocusOnlyWhenExplicitlyHeld() {
        // 开启且确实握着焦点、非等待续播 / 缓冲：暂停继续占着焦点，避免车机默认音乐软件抢占
        assertEquals(
            true,
            AudioFocusPolicy.shouldHoldFocusWhenPaused(
                holdSetting = true, hasFocus = true, resumePending = false, isBuffering = false,
            ),
        )
        // 开关关闭：按系统规范归还焦点
        assertEquals(
            false,
            AudioFocusPolicy.shouldHoldFocusWhenPaused(
                holdSetting = false, hasFocus = true, resumePending = false, isBuffering = false,
            ),
        )
        // 已经失焦 / 正在等焦点归还 / 缓冲中：不进入「保留」状态
        assertEquals(
            false,
            AudioFocusPolicy.shouldHoldFocusWhenPaused(
                holdSetting = true, hasFocus = false, resumePending = false, isBuffering = false,
            ),
        )
        assertEquals(
            false,
            AudioFocusPolicy.shouldHoldFocusWhenPaused(
                holdSetting = true, hasFocus = true, resumePending = true, isBuffering = false,
            ),
        )
        assertEquals(
            false,
            AudioFocusPolicy.shouldHoldFocusWhenPaused(
                holdSetting = true, hasFocus = true, resumePending = false, isBuffering = true,
            ),
        )
    }
}
