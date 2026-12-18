package com.luckylearning.windtone.playback

import android.app.Application
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import com.google.common.util.concurrent.Futures
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class StandardFocusResumeTest {
    private class TestPlayer : SimpleBasePlayer(Looper.getMainLooper()) {
        var plays = 0
        private var snapshot = State.Builder()
            .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
            .setPlaylist(listOf(track("a")))
            .setPlaybackState(Player.STATE_READY)
            .setPlayWhenReady(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .build()

        private fun track(id: String) = MediaItemData.Builder(id)
            .setMediaItem(MediaItem.Builder().setMediaId(id).build()).build()

        override fun getState() = snapshot

        override fun handleSetPlayWhenReady(playWhenReady: Boolean) = Futures.immediateVoidFuture().also {
            if (playWhenReady) plays++
            snapshot = snapshot.buildUpon()
                .setPlayWhenReady(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST).build()
        }

        fun changeTrack(id: String) {
            snapshot = snapshot.buildUpon().setPlaylist(listOf(track(id))).build()
            invalidateState()
        }
    }

    private val app = RuntimeEnvironment.getApplication()
    private val audio = checkNotNull(app.getSystemService(AudioManager::class.java))
    private val player = TestPlayer()
    private var finished = 0
    private var requested = 0
    private val resume = StandardFocusResume(app, player, onRequestResume = { requested++ }) { finished++ }

    @Before fun attach() {
        player.addListener(resume)
    }

    @After fun detach() {
        resume.cancel()
        player.removeListener(resume)
    }

    /** 对方永久抢走焦点：先登记，再因失焦暂停 */
    private fun loseFocus() {
        resume.arm()
        player.pause()
    }

    /** 瞬时丢失（来电、导航等）：只暂停等归还，不启用兜底 */
    private fun loseFocusBriefly() {
        resume.arm(watchForSilence = false)
        player.pause()
    }

    private fun media(active: Boolean, ms: Long) {
        shadowOf(audio).setIsMusicActive(active)
        shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
    }

    // ------------------------------------------------------------ 焦点归还（主路径）

    @Test fun resumesAsSoonAsFocusIsRegained() {
        loseFocus()
        assertTrue(resume.isPending)
        assertEquals(0, player.plays)
        resume.onFocusRegained()
        assertEquals(1, player.plays)
        assertFalse(resume.isPending)
        assertEquals(1, finished)
    }

    @Test fun longLossResumesOnRegainWithoutWatchingTheClock() {
        loseFocus()
        media(true, 35 * 60_000) // 对方连续播了 35 分钟
        assertTrue(resume.isPending)
        resume.onFocusRegained()
        assertEquals(1, player.plays)
        assertEquals(0, requested) // 走的是归还事件，不是兜底申请
    }

    @Test fun transientLossResumesOnRegainAndNeverGrabsFocusBack() {
        loseFocusBriefly()
        assertTrue(resume.isPending)
        // 瞬时持有者安静再久也不能抢回来（对方只是还没出声，比如语音助手在听）
        media(false, 60_000)
        assertEquals(0, requested)
        assertTrue(resume.isPending)
        resume.onFocusRegained()
        assertEquals(1, player.plays)
    }

    @Test fun regainWithoutLossDoesNothing() {
        resume.onFocusRegained()
        assertEquals(0, player.plays)
        assertEquals(0, finished)
    }

    @Test fun userPlayBeforeRegainClearsPending() {
        loseFocus()
        player.play() // 用户自己点了播放
        assertFalse(resume.isPending)
        resume.onFocusRegained()
        assertEquals(1, player.plays)
    }

    @Test fun manualPauseDoesNotArmResume() {
        player.pause()
        assertFalse(resume.isPending)
        resume.onFocusRegained()
        media(false, 10_000)
        assertEquals(0, player.plays)
        assertEquals(0, requested)
    }

    @Test fun switchingAwayAndBackCancelsResume() {
        loseFocus()
        player.changeTrack("b")
        player.changeTrack("a")
        assertFalse(resume.isPending)
        resume.onFocusRegained()
        assertEquals(0, player.plays)
    }

    @Test fun unpluggingHeadphonesCancelsResume() {
        loseFocus()
        app.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(resume.isPending)
        resume.onFocusRegained()
        assertEquals(0, player.plays)
    }

    // ------------------------------------------------------------ 兜底：对方停声却占着焦点

    @Test fun reRequestsFocusOnceSystemStaysQuiet() {
        loseFocus()
        media(true, 30_000)
        assertEquals(0, requested)
        media(false, 2_000)
        assertEquals(0, requested)
        media(false, 3_000)
        assertEquals(1, requested)
        assertFalse(resume.isPending)
        assertEquals(1, finished)
    }

    @Test fun longOtherPlaybackStillRequestsAfterItStops() {
        loseFocus()
        media(true, 35 * 60_000)
        assertTrue(resume.isPending)
        assertEquals(0, requested)
        media(false, 5_000)
        assertEquals(1, requested)
    }

    @Test fun doesNotResumeDuringCall() {
        loseFocus()
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        media(false, 10_000)
        assertEquals(0, requested)
        audio.mode = AudioManager.MODE_NORMAL
        media(false, 5_000)
        assertEquals(1, requested)
    }

    @Test fun pausedPlayersInSystemListDoNotBlockResume() {
        // 系统的播放配置列表里留着已暂停、未释放的播放器（旧版据此判定「系统忙」而永不续播）
        loseFocus()
        val dormant = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()
        shadowOf(audio).setActivePlaybackConfigurationsFor(listOf(dormant))
        media(false, 5_000)
        assertEquals(1, requested)
    }

    @Test fun resumedPlaybackStopsTheWatchdog() {
        loseFocus()
        media(true, 3_000)
        resume.onFocusRegained()
        media(false, 10_000)
        assertEquals(1, player.plays)
        assertEquals(0, requested)
    }
}
