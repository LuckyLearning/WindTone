package com.luckylearning.windtone.playback

import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 音频焦点自动暂停 / 自动恢复状态机单测，覆盖需求里的 7 个场景。
 *
 * 纯 JVM 测试：AudioManager 的 AUDIOFOCUS_* 是编译期内联的 int 常量，无需真实 Android。
 */
class AudioFocusStateMachineTest {

    // ------------------------------------------------------------ 纯状态机

    @Test
    fun scenario1_transientLossPausesAndGainResumes() {
        val sm = AudioFocusStateMachine()
        // 抖音抢焦点：瞬时丢失 → 暂停并武装恢复
        assertEquals(listOf(FocusAction.PAUSE_FOR_FOCUS), sm.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, true))
        assertTrue(sm.resumeOnGain)
        assertFalse(sm.focusGranted)
        // 抖音停播、焦点归还 → 恢复
        assertEquals(listOf(FocusAction.RESUME), sm.onFocusChange(AudioManager.AUDIOFOCUS_GAIN, false))
        assertFalse("恢复标记只能消费一次", sm.resumeOnGain)
        assertTrue(sm.focusGranted)
    }

    @Test
    fun scenario2_canDuckPrefersPauseInStandardMode() {
        val sm = AudioFocusStateMachine()
        // 微信语音属 can-duck：STANDARD 档按「优先暂停」而非降音量
        assertEquals(
            listOf(FocusAction.PAUSE_FOR_FOCUS),
            sm.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK, true),
        )
        assertEquals(listOf(FocusAction.RESUME), sm.onFocusChange(AudioManager.AUDIOFOCUS_GAIN, false))
    }

    @Test
    fun scenario3_userPauseAfterAutoPauseNeverResumes() {
        val sm = AudioFocusStateMachine()
        assertEquals(listOf(FocusAction.PAUSE_FOR_FOCUS), sm.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, true))
        // 用户主动暂停：清除自动恢复标记
        assertTrue(sm.onUserPause().isEmpty())
        assertFalse(sm.resumeOnGain)
        // 别的应用释放焦点 → 不恢复
        assertTrue(sm.onFocusChange(AudioManager.AUDIOFOCUS_GAIN, false).isEmpty())
    }

    @Test
    fun scenario4_trackChangeClearsResume() {
        val sm = AudioFocusStateMachine()
        assertEquals(listOf(FocusAction.PAUSE_FOR_FOCUS), sm.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, true))
        assertTrue(sm.onUserTrackChange().isEmpty())
        assertFalse(sm.resumeOnGain)
        assertTrue(sm.onFocusChange(AudioManager.AUDIOFOCUS_GAIN, false).isEmpty())
    }

    @Test
    fun scenario5_backgroundDoesNotClearResume() {
        val sm = AudioFocusStateMachine()
        assertEquals(listOf(FocusAction.PAUSE_FOR_FOCUS), sm.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, true))
        // 切页面 / 退后台不会产生「用户暂停」打标，恢复标记必须保留。
        assertTrue(sm.resumeOnGain)
        // 期间反复的瞬时丢失（别的媒体键）也不该把标记弄丢。
        sm.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, false)
        assertTrue(sm.resumeOnGain)
        // 焦点最终归还 → 仍能恢复
        assertEquals(listOf(FocusAction.RESUME), sm.onFocusChange(AudioManager.AUDIOFOCUS_GAIN, false))
    }

    @Test
    fun scenario6_phoneCallPermanentLossNeverAutoResumes() {
        val sm = AudioFocusStateMachine()
        // 来电常触发永久丢失：暂停、不武装、随后 GAIN 也不恢复
        assertEquals(listOf(FocusAction.PAUSE_FINAL), sm.onFocusChange(AudioManager.AUDIOFOCUS_LOSS, true))
        assertFalse(sm.resumeOnGain)
        assertTrue(sm.onFocusChange(AudioManager.AUDIOFOCUS_GAIN, false).isEmpty())
    }

    @Test
    fun scenario7_alternatingFocusNoDuplicateResume() {
        val sm = AudioFocusStateMachine()
        repeat(3) {
            assertEquals(listOf(FocusAction.PAUSE_FOR_FOCUS), sm.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, true))
            assertEquals(listOf(FocusAction.RESUME), sm.onFocusChange(AudioManager.AUDIOFOCUS_GAIN, false))
        }
        // 重复 GAIN 幂等，不再产生 RESUME
        assertTrue(sm.onFocusChange(AudioManager.AUDIOFOCUS_GAIN, false).isEmpty())
    }

    @Test
    fun focusRequestFailureNeverForcesPlay() {
        val sm = AudioFocusStateMachine()
        assertEquals(
            listOf(FocusAction.PAUSE_FINAL),
            sm.onFocusRequestResult(AudioManager.AUDIOFOCUS_REQUEST_FAILED),
        )
        assertFalse(sm.focusGranted)
        assertFalse(sm.resumeOnGain)
    }

    @Test
    fun delayedFocusPausesThenResumesOnGain() {
        val sm = AudioFocusStateMachine()
        assertEquals(
            listOf(FocusAction.PAUSE_FOR_FOCUS),
            sm.onFocusRequestResult(AudioFocusStateMachine.AUDIOFOCUS_REQUEST_DELAYED),
        )
        assertTrue(sm.resumeOnGain)
        assertEquals(listOf(FocusAction.RESUME), sm.onFocusChange(AudioManager.AUDIOFOCUS_GAIN, false))
    }

    @Test
    fun duckModeDucksAndRestoresVolume() {
        val sm = AudioFocusStateMachine()
        sm.setMode(FocusLossMode.DUCK)
        assertEquals(listOf(FocusAction.DUCK), sm.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK, true))
        assertTrue(sm.ducked)
        assertEquals(listOf(FocusAction.UNDUCK), sm.onFocusChange(AudioManager.AUDIOFOCUS_GAIN, false))
        assertFalse(sm.ducked)
        // 永久丢失：恢复音量并暂停
        sm.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, true)
        assertEquals(
            listOf(FocusAction.UNDUCK, FocusAction.PAUSE_FINAL),
            sm.onFocusChange(AudioManager.AUDIOFOCUS_LOSS, true),
        )
    }

    @Test
    fun keepPlayingModeIgnoresEveryLoss() {
        val sm = AudioFocusStateMachine()
        sm.setMode(FocusLossMode.KEEP_PLAYING)
        assertTrue(sm.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, true).isEmpty())
        assertTrue(sm.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK, true).isEmpty())
        assertTrue(sm.onFocusChange(AudioManager.AUDIOFOCUS_LOSS, true).isEmpty())
    }

    @Test
    fun transientLossWhilePausedDoesNotArmResume() {
        val sm = AudioFocusStateMachine()
        // 没在出声时丢失焦点：不暂停、也不武装（避免恢复一首本就没播的歌）
        assertTrue(sm.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, false).isEmpty())
        assertFalse(sm.resumeOnGain)
    }

    // ------------------------------------------------------------ Driver（含播放器副作用）

    private class FakePlayer(
        override var isPlaying: Boolean = false,
        override var playWhenReady: Boolean = isPlaying,
        override var hasItem: Boolean = true,
        override var currentItemId: String? = "song:1",
    ) : FocusPlayerView {
        val playCalls = mutableListOf<String?>()
        val pauseCalls = mutableListOf<String?>()
        override fun play() {
            playCalls += currentItemId
            isPlaying = true
            playWhenReady = true
        }
        override fun pause() {
            pauseCalls += currentItemId
            isPlaying = false
            playWhenReady = false
        }
    }

    private fun driver(
        player: FakePlayer,
        focusResult: Int = AudioManager.AUDIOFOCUS_REQUEST_GRANTED,
    ): Pair<AudioFocusDriver, MutableList<Boolean>> {
        val ducks = mutableListOf<Boolean>()
        val d = AudioFocusDriver(
            player = player,
            requestFocus = { focusResult },
            abandonFocus = {},
            setDucked = { ducks += it },
        )
        return d to ducks
    }

    @Test
    fun driverResumesSameTrackWithoutResettingProgress() {
        val player = FakePlayer(isPlaying = true)
        val (d, _) = driver(player)
        d.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertFalse(player.isPlaying)
        assertEquals(1, player.pauseCalls.size)
        // 焦点归还：同一首恢复，从不 seek（进度不重置）
        d.onFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertTrue(player.isPlaying)
        assertEquals(1, player.playCalls.size)
        assertEquals("song:1", player.playCalls.single())
    }

    @Test
    fun driverDoesNotResumeSwitchedTrack() {
        val player = FakePlayer(isPlaying = true)
        val (d, _) = driver(player)
        d.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        // 用户切歌：命令层打标，armedItemId 被清；这里再切到另一首
        d.onUserTrackChange()
        player.currentItemId = "song:2"
        d.onFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertFalse("切歌后不得自动恢复", player.isPlaying)
        assertTrue(player.playCalls.isEmpty())
    }

    @Test
    fun driverUserPauseBlocksResume() {
        val player = FakePlayer(isPlaying = true)
        val (d, _) = driver(player)
        d.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        d.onUserPause()
        d.onFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertFalse(player.isPlaying)
        assertTrue(player.playCalls.isEmpty())
    }

    @Test
    fun playlistStartDelayedFocusPlaysWhicheverItemLands() {
        // 歌单起播：按下播放时播放器里还是上一首甚至是空的，直链解析后才换成新 id。
        // 延迟焦点不能把恢复绑死在旧 id 上，否则新歌单落地后只缓冲、不出声。
        val player = FakePlayer(isPlaying = false, playWhenReady = true, hasItem = true, currentItemId = "old")
        val (d, _) = driver(player, AudioFocusStateMachine.AUDIOFOCUS_REQUEST_DELAYED)
        d.onUserPlay()
        assertFalse(player.isPlaying)
        assertEquals(1, player.pauseCalls.size)
        player.currentItemId = "playlist:一念"
        d.onFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(listOf("playlist:一念"), player.playCalls)
        assertTrue(player.isPlaying)
    }

    @Test
    fun playlistGainBeforeItemArrivesResumesWhenContentReady() {
        val player = FakePlayer(isPlaying = false, playWhenReady = true, hasItem = false, currentItemId = null)
        val (d, _) = driver(player, AudioFocusStateMachine.AUDIOFOCUS_REQUEST_DELAYED)
        d.onUserPlay()
        d.onFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertTrue("曲目还没落地时不能把恢复标记丢掉", d.state.resumeOnGain)
        assertTrue(player.playCalls.isEmpty())
        player.hasItem = true
        player.currentItemId = "playlist:一念"
        d.onContentReady()
        assertEquals(listOf("playlist:一念"), player.playCalls)
        assertFalse(d.state.resumeOnGain)
    }

    @Test
    fun focusDeniedNeverStartsPlayback() {
        val player = FakePlayer(isPlaying = false, playWhenReady = true, hasItem = true)
        val (d, _) = driver(player, AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        d.onUserPlay()
        player.currentItemId = "playlist:一念"
        // 申请失败之后即使系统补发 GAIN，也不许把刚才被拒绝的播放补上。
        d.onFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        d.onContentReady()
        assertTrue(player.playCalls.isEmpty())
        assertFalse(player.isPlaying)
        assertFalse(d.state.resumeOnGain)
    }

    @Test
    fun grantedPlayIgnoresStartupDuckEchoThenHonorsLaterDuck() {
        val player = FakePlayer(isPlaying = false, playWhenReady = true, hasItem = true, currentItemId = "song:1")
        val (d, _) = driver(player, AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        d.openEchoWindow()
        d.onUserPlay()
        // 申请 GRANTED 的同一轮回声：还没真正被别的应用抢走，不能暂停。
        d.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertTrue(player.pauseCalls.isEmpty())
        assertTrue(d.focusGranted)
        d.closeEchoWindow()
        d.endStartupGuard()
        // 起播保护结束后的 can-duck 才是真的抢焦点：暂停，GAIN 再续。
        player.isPlaying = true
        player.playWhenReady = true
        d.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertFalse(player.isPlaying)
        d.onFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertTrue(player.isPlaying)
        assertEquals(listOf("song:1"), player.playCalls)
    }

    @Test
    fun playlistBuffersThroughDuckEchoThatArrivesAfterGrant() {
        // 歌单起播的真实顺序：play() 已经把 playWhenReady 设为 true，直链还在下，
        // isPlaying 仍是 false。GRANTED 之后回声窗先关，CAN_DUCK 才到。
        // v1.3.65 会在这里 pause()，进度停在 --:--，网速只是缓冲。
        val player = FakePlayer(
            isPlaying = false,
            playWhenReady = true,
            hasItem = true,
            currentItemId = "lx:kw:一念",
        )
        var requests = 0
        val ducks = mutableListOf<Boolean>()
        val d = AudioFocusDriver(
            player = player,
            requestFocus = {
                requests += 1
                AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            },
            abandonFocus = {},
            setDucked = { ducks += it },
        )
        d.onUserPlay()
        d.closeEchoWindow()
        d.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertTrue("起播回声不能把歌单暂停", player.pauseCalls.isEmpty())
        assertTrue(player.playWhenReady)
        assertTrue(d.focusGranted)
        // 缓冲结束，真正出声。不能因为回声清掉了焦点而再申请一次。
        player.isPlaying = true
        d.onPlaybackStarted()
        assertEquals(1, requests)
        assertTrue(player.playWhenReady)
        // 保护结束后，真正的 can-duck 仍然暂停，GAIN 再续上这一首。
        d.endStartupGuard()
        d.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertFalse(player.playWhenReady)
        d.onFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(listOf("lx:kw:一念"), player.playCalls)
        assertTrue(player.isPlaying)
    }

    @Test
    fun driverNoDuplicatePlayOnRepeatedGain() {
        val player = FakePlayer(isPlaying = true)
        val (d, _) = driver(player)
        d.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        d.onFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        d.onFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        d.onFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals("重复 GAIN 只恢复一次", 1, player.playCalls.size)
    }
}
