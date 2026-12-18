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
                .setPlaybackSuppressionReason(Player.PLAYBACK_SUPPRESSION_REASON_NONE)
                .setPlayWhenReady(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST).build()
        }

        fun suppress(suppressed: Boolean) {
            val reason = if (suppressed) Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS
                else Player.PLAYBACK_SUPPRESSION_REASON_NONE
            snapshot = snapshot.buildUpon().setPlaybackSuppressionReason(reason).build()
            invalidateState()
        }

        fun loseFocus() {
            snapshot = snapshot.buildUpon()
                .setPlaybackSuppressionReason(Player.PLAYBACK_SUPPRESSION_REASON_NONE)
                .setPlayWhenReady(false, Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS).build()
            invalidateState()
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
    private val resume = StandardFocusResume(app, player) { finished++ }

    @Before fun attach() {
        player.addListener(resume)
    }

    @After fun detach() {
        resume.cancel()
        player.removeListener(resume)
    }

    private fun media(active: Boolean, ms: Long) {
        shadowOf(audio).setIsMusicActive(active)
        shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
    }

    @Test fun resumesOnceAfterOtherPlaybackStopsWithoutFocusGain() {
        player.loseFocus()
        assertTrue(resume.isPending)
        media(false, 1_000) // 对方申请焦点后还未出声
        media(true, 3_000)
        media(false, 500)
        media(true, 2_000)
        assertEquals(0, player.plays)
        media(false, 5_000)
        assertEquals(1, player.plays)
        assertFalse(resume.isPending)
        assertEquals(1, finished)
    }

    @Test fun manualPauseDoesNotArmResume() {
        player.pause()
        media(true, 2_000)
        media(false, 3_000)
        assertEquals(0, player.plays)
    }

    @Test fun pauseWhileAlreadyPausedCancelsResume() {
        player.loseFocus()
        media(true, 1_000)
        resume.cancel()
        media(false, 3_000)
        assertEquals(0, player.plays)
    }

    @Test fun switchingAwayAndBackCancelsResume() {
        player.loseFocus()
        media(true, 1_000)
        player.changeTrack("b")
        player.changeTrack("a")
        media(false, 3_000)
        assertEquals(0, player.plays)
    }

    @Test fun unpluggingHeadphonesCancelsResume() {
        player.loseFocus()
        media(true, 1_000)
        app.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        media(false, 3_000)
        assertEquals(0, player.plays)
    }

    @Test fun doesNotResumeDuringCall() {
        player.loseFocus()
        media(true, 1_000)
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        media(false, 3_000)
        assertEquals(0, player.plays)
        audio.mode = AudioManager.MODE_NORMAL
        media(false, 3_000)
        assertEquals(1, player.plays)
    }

    @Test fun clipAlreadyClosedByTheTimePermanentLossArrives() {
        player.loseFocus()
        media(false, 3_000)
        assertEquals(0, player.plays)
        media(false, 2_000)
        assertEquals(1, player.plays)
    }

    @Test fun videoTrackWithoutMusicFlagBlocksUntilItStops() {
        player.loseFocus()
        val video = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()
        shadowOf(audio).setActivePlaybackConfigurationsFor(listOf(video))
        media(false, 12_000)
        assertEquals(0, player.plays)
        shadowOf(audio).setActivePlaybackConfigurationsFor(emptyList())
        media(false, 2_000)
        assertEquals(1, player.plays)
    }

    @Test fun transientLossWithoutGainReissuesPlayAfterVideoStops() {
        player.suppress(true)
        assertTrue(player.playWhenReady)
        media(true, 3_000)
        assertEquals(0, player.plays)
        media(false, 2_000)
        assertEquals(1, player.plays)
        assertTrue(player.isPlaying)
    }

    @Test fun normalTransientGainDoesNotIssueAnotherPlay() {
        player.suppress(true)
        media(true, 1_000)
        player.suppress(false)
        media(false, 3_000)
        assertFalse(resume.isPending)
        assertEquals(0, player.plays)
    }

    @Test fun transientLossBecomingPermanentKeepsActivityHistory() {
        player.suppress(true)
        media(true, 1_000)
        player.loseFocus()
        media(false, 2_000)
        assertEquals(1, player.plays)
        assertEquals(1, finished)
    }

    @Test fun silentTransientFocusHolderIsNotInterrupted() {
        player.suppress(true)
        media(false, 12_000)
        assertFalse(resume.isPending)
        assertEquals(0, player.plays)
    }

    @Test fun longOtherPlaybackStillResumesWhenItStops() {
        // 对方连续播了 35 分钟（超过旧版 10 分钟上限）：等待必须还在，停播后要续播。
        player.loseFocus()
        assertTrue(resume.isPending)
        media(true, 35 * 60_000)
        assertTrue(resume.isPending)
        assertEquals(0, player.plays)
        media(false, 2_000)
        assertEquals(1, player.plays)
        assertFalse(resume.isPending)
        assertEquals(1, finished)
    }

    @Test fun longTransientSuppressionStillReissuesPlayAfterVideoStops() {
        player.suppress(true)
        media(true, 35 * 60_000)
        assertEquals(0, player.plays)
        media(false, 2_000)
        assertEquals(1, player.plays)
    }
}
