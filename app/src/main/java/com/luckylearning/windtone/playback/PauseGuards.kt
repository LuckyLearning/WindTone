package com.luckylearning.windtone.playback

import androidx.media3.common.Player
import androidx.media3.session.MediaController

/**
 * 「队列播完暂停」的纯决策。
 *
 * 背景：顺序播放到队尾本来就停在 STATE_ENDED；但列表循环 / 随机模式底层是
 * `REPEAT_MODE_ALL`，队尾会无缝绕回开头，用户没法只完整听一轮就停。
 * 做法：在队列最后一首开始时把底层循环临时收成 `REPEAT_MODE_OFF`，
 * 等自然播到队尾再恢复原循环模式并暂停。界面始终显示用户原本选中的模式。
 *
 * 随机模式下没有「最后一首」的下标含义（实际播放顺序由 Media3 内部乱序表决定），
 * 因此用「从本轮起点还需经过多少次切歌」计数：初始 [initialShuffleRemaining]，
 * 每次真正切歌 [afterTransition] 递减，归零即到达本轮队尾。
 */
object QueueEndGuardPolicy {

    /** 一轮队列从起点起还要经过的切歌次数（N 首队列 = N-1 次）。 */
    fun initialShuffleRemaining(count: Int): Int = (count - 1).coerceAtLeast(0)

    /** 每次真正切到下一首后的剩余次数。 */
    fun afterTransition(remaining: Int): Int = (remaining - 1).coerceAtLeast(0)

    /**
     * 当前曲是否本轮队列的最后一首。
     * 顺序 / 列表循环看真实下标；随机看剩余切歌次数（归零 = 已走到乱序表末尾）。
     */
    fun isAtEnd(shuffle: Boolean, currentIndex: Int, count: Int, shuffleRemaining: Int): Boolean {
        if (count <= 0) return false
        return if (shuffle) {
            shuffleRemaining <= 0
        } else {
            currentIndex >= count - 1
        }
    }

    /** 是否该为当前曲挂上队尾守卫（仅列表循环 / 随机，底层同为 REPEAT_MODE_ALL）。 */
    fun shouldArm(
        enabled: Boolean,
        alreadyArmed: Boolean,
        repeatMode: Int,
        isAtEnd: Boolean,
    ): Boolean = enabled && !alreadyArmed && repeatMode == Player.REPEAT_MODE_ALL && isAtEnd

    /**
     * 收到 `onRepeatModeChanged` 时：若这是守卫自己把循环临时改成 OFF，
     * 不应当成用户切模式去刷新界面 / 落盘。
     */
    fun isTransientRepeatOff(armed: Boolean, incomingRepeatMode: Int): Boolean =
        armed && incomingRepeatMode == Player.REPEAT_MODE_OFF
}

/**
 * 「静音时自动暂停」的纯决策：仅在开关开启、正在播放、媒体流被静音（音量为 0
 * 或系统报告流静音）时触发暂停。只暂停，不自动恢复。
 */
object MuteAutoPausePolicy {
    fun shouldPause(
        enabled: Boolean,
        isPlaying: Boolean,
        musicVolume: Int,
        streamMuted: Boolean,
    ): Boolean = enabled && isPlaying && (musicVolume <= 0 || streamMuted)
}

// ================================================================ 引擎侧接线

/**
 * 取消队尾守卫并恢复用户原本的循环模式。
 *
 * 守卫期间底层 `repeatMode` 被临时收成 OFF、界面仍显示原模式；
 * 调用方要切队列 / 切模式 / 关开关时必须先撤掉它，否则新队列会继承 OFF。
 */
internal fun PlaybackEngine.disarmQueueEndGuard(c: MediaController? = controller) {
    val saved = queueEndSavedRepeat ?: return
    queueEndSavedRepeat = null
    if (c != null && c.repeatMode == Player.REPEAT_MODE_OFF) {
        runCatching { c.repeatMode = saved }
    }
}

/** 当前曲若是本轮队列最后一首（且仍处于列表循环 / 随机），预先收掉循环避免绕回。 */
internal fun PlaybackEngine.armQueueEndIfNeeded(c: MediaController) {
    if (queueEndSavedRepeat != null) return
    val atEnd = QueueEndGuardPolicy.isAtEnd(
        shuffle = c.shuffleModeEnabled,
        currentIndex = c.currentMediaItemIndex,
        count = c.mediaItemCount,
        shuffleRemaining = shuffleRemainingTransitions,
    )
    if (!QueueEndGuardPolicy.shouldArm(prefs.queueEndPause, queueEndSavedRepeat != null, c.repeatMode, atEnd)) {
        return
    }
    queueEndSavedRepeat = c.repeatMode
    runCatching { c.repeatMode = Player.REPEAT_MODE_OFF }
}

/** 切歌回调里推进队尾守卫：随机模式按切歌次数倒计时，非随机直接看队尾下标。 */
internal fun PlaybackEngine.onQueueEndTransition(c: MediaController, reason: Int) {
    if (!prefs.queueEndPause) return
    if (c.shuffleModeEnabled &&
        reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED
    ) {
        shuffleRemainingTransitions = QueueEndGuardPolicy.afterTransition(shuffleRemainingTransitions)
    }
    armQueueEndIfNeeded(c)
}

/**
 * 队列自然播到末尾（STATE_ENDED）：恢复原循环模式并停在暂停态。
 * 顺序播放本来就停在末尾，也显式 `pause()` 让「队列播完暂停」语义一致。
 */
internal fun PlaybackEngine.finishQueueEndGuard(c: MediaController) {
    val saved = queueEndSavedRepeat
    queueEndSavedRepeat = null
    if (saved == null && !prefs.queueEndPause) return
    AudioFocusController.cancelPendingResume("队列播完暂停")
    // 先 pause 再恢复循环：反过来做在 playWhenReady=true 的末尾态可能立刻重新绕回开头
    runCatching { c.pause() }
    if (saved != null && c.repeatMode == Player.REPEAT_MODE_OFF) {
        runCatching { c.repeatMode = saved }
    }
}
