package com.luckylearning.windtone.playback

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 队列播完暂停守卫与静音自动暂停的纯决策口径。 */
class PauseGuardsTest {

    @Test
    fun `列表循环与随机在队列末尾才挂守卫`() {
        // 顺序 / 列表循环：按真实下标判断队尾
        assertFalse(QueueEndGuardPolicy.isAtEnd(shuffle = false, currentIndex = 0, count = 3, shuffleRemaining = 0))
        assertFalse(QueueEndGuardPolicy.isAtEnd(shuffle = false, currentIndex = 1, count = 3, shuffleRemaining = 0))
        assertTrue(QueueEndGuardPolicy.isAtEnd(shuffle = false, currentIndex = 2, count = 3, shuffleRemaining = 0))
        // 空队列不挂
        assertFalse(QueueEndGuardPolicy.isAtEnd(shuffle = false, currentIndex = 0, count = 0, shuffleRemaining = 0))

        // 随机：按切歌剩余次数倒计时，3 首队列初始 2 次，走完才到队尾
        var remaining = QueueEndGuardPolicy.initialShuffleRemaining(3)
        assertEquals(2, remaining)
        assertFalse(QueueEndGuardPolicy.isAtEnd(shuffle = true, currentIndex = 99, count = 3, shuffleRemaining = remaining))
        remaining = QueueEndGuardPolicy.afterTransition(remaining)
        assertFalse(QueueEndGuardPolicy.isAtEnd(shuffle = true, currentIndex = 0, count = 3, shuffleRemaining = remaining))
        remaining = QueueEndGuardPolicy.afterTransition(remaining)
        assertTrue(QueueEndGuardPolicy.isAtEnd(shuffle = true, currentIndex = 0, count = 3, shuffleRemaining = remaining))
        // 不会减成负数
        assertEquals(0, QueueEndGuardPolicy.afterTransition(0))
    }

    @Test
    fun `仅列表循环且到队尾时挂守卫`() {
        assertTrue(QueueEndGuardPolicy.shouldArm(true, false, Player.REPEAT_MODE_ALL, true))
        // 开关关闭 / 已挂 / 顺序 / 单曲循环 / 未到队尾都不挂
        assertFalse(QueueEndGuardPolicy.shouldArm(false, false, Player.REPEAT_MODE_ALL, true))
        assertFalse(QueueEndGuardPolicy.shouldArm(true, true, Player.REPEAT_MODE_ALL, true))
        assertFalse(QueueEndGuardPolicy.shouldArm(true, false, Player.REPEAT_MODE_OFF, true))
        assertFalse(QueueEndGuardPolicy.shouldArm(true, false, Player.REPEAT_MODE_ONE, true))
        assertFalse(QueueEndGuardPolicy.shouldArm(true, false, Player.REPEAT_MODE_ALL, false))
    }

    @Test
    fun `守卫临时收掉的 OFF 回调不覆盖界面模式`() {
        assertTrue(QueueEndGuardPolicy.isTransientRepeatOff(armed = true, incomingRepeatMode = Player.REPEAT_MODE_OFF))
        // 守卫已解除后的 OFF 是真实用户选择，要更新界面
        assertFalse(QueueEndGuardPolicy.isTransientRepeatOff(armed = false, incomingRepeatMode = Player.REPEAT_MODE_OFF))
        // 守卫期间收到非 OFF（如恢复原模式）不算临时回调
        assertFalse(QueueEndGuardPolicy.isTransientRepeatOff(armed = true, incomingRepeatMode = Player.REPEAT_MODE_ALL))
    }

    @Test
    fun `静音自动暂停只在开关开且播放中媒体流静音时触发`() {
        assertTrue(MuteAutoPausePolicy.shouldPause(true, true, musicVolume = 0, streamMuted = false))
        assertTrue(MuteAutoPausePolicy.shouldPause(true, true, musicVolume = 5, streamMuted = true))
        // 开关关 / 未播放 / 有音量且未静音 都不触发
        assertFalse(MuteAutoPausePolicy.shouldPause(false, true, 0, true))
        assertFalse(MuteAutoPausePolicy.shouldPause(true, false, 0, true))
        assertFalse(MuteAutoPausePolicy.shouldPause(true, true, 1, false))
    }
}
