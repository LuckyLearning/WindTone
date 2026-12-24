package com.luckylearning.windtone.playback

import android.app.Application
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/**
 * 静音自动暂停 / 恢复音量自动续播的服务层守卫测试。
 *
 * 用 [SimpleBasePlayer] 替身模拟唯一播放器：播放 / 暂停调用会像 ExoPlayer 一样回调监听器，
 * 音量由可变变量模拟；协程轮询用 Robolectric 主 Looper 时间推进。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class MuteAutoPauseWatcherTest {

    private class TestPlayer(initialPlaying: Boolean) : SimpleBasePlayer(Looper.getMainLooper()) {
        var plays = 0
        var pauses = 0

        private var snapshot = State.Builder()
            .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
            .setPlaylist(listOf(track("a")))
            .setPlaybackState(Player.STATE_READY)
            .setPlayWhenReady(initialPlaying, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .build()

        private fun track(id: String) = MediaItemData.Builder(id)
            .setMediaItem(MediaItem.Builder().setMediaId(id).build()).build()

        override fun getState(): State = snapshot

        override fun handleSetPlayWhenReady(playWhenReady: Boolean) = Futures.immediateVoidFuture().also {
            if (playWhenReady) plays++ else pauses++
            snapshot = snapshot.buildUpon()
                .setPlayWhenReady(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .build()
        }

        fun simulatePlaybackState(state: Int) {
            snapshot = snapshot.buildUpon().setPlaybackState(state).build()
            invalidateState()
        }
    }

    private val app: Application = RuntimeEnvironment.getApplication()
    private var muted = false
    private lateinit var player: TestPlayer
    private lateinit var scope: CoroutineScope
    private var watcher: MuteAutoPauseWatcher? = null

    @After
    fun tearDown() {
        watcher?.release()
        if (::scope.isInitialized) scope.cancel()
    }

    private fun attach(playing: Boolean, enabled: Boolean = true): MuteAutoPauseWatcher {
        player = TestPlayer(playing)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        return MuteAutoPauseWatcher(
            player = player,
            scope = scope,
            isMutedNow = { muted },
            initialEnabled = enabled,
            pollIntervalMs = 400L,
        ).also {
            watcher = it
            it.start()
        }
    }

    /** 推进主 Looper 时间，让 400ms 轮询走一轮 */
    private fun advance(ms: Long = 400L) {
        shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
    }

    private fun cmd(command: Int): Player.Commands =
        Player.Commands.Builder().add(command).build()

    @Test
    fun `音量为 0 自动暂停，恢复音量后自动继续播放`() {
        val w = attach(playing = true)
        assertTrue(player.playWhenReady)
        assertTrue(w.isWatching)

        muted = true
        advance()
        assertFalse("媒体音量为 0 应自动暂停", player.playWhenReady)
        assertEquals("应调用过一次 pause", 1, player.pauses)
        assertTrue(w.isAwaitingUnmute)
        assertTrue("等待解除静音期间应继续轮询", w.isWatching)

        muted = false
        advance()
        assertTrue("音量恢复后应自动继续播放", player.playWhenReady)
        assertEquals("应调用过一次 play", 1, player.plays)
        assertFalse(w.isAwaitingUnmute)
    }

    @Test
    fun `正常手动暂停会停止监听且后续调音量不会自动播放`() {
        val w = attach(playing = true)
        assertTrue(w.isWatching)

        player.pause() // 应用内按钮 / 通知栏 / 蓝牙 / 车机暂停最终都是 player.pause()
        assertFalse(w.isWatching)
        assertFalse(w.isAwaitingUnmute)

        muted = true
        advance()
        muted = false
        advance()
        assertFalse(player.playWhenReady)
        assertEquals(0, player.plays)
    }

    @Test
    fun `静音自动暂停后外部暂停指令取消自动恢复`() {
        val w = attach(playing = true)
        muted = true
        advance()
        assertTrue(w.isAwaitingUnmute)
        assertTrue(w.isWatching)

        // 等待期间从通知栏 / 蓝牙耳机 / Android Auto 下发暂停：执行前已暂停，过程无起播尝试
        w.onMediaCommandRequested(Player.COMMAND_PLAY_PAUSE)
        w.onMediaCommandFinished(cmd(Player.COMMAND_PLAY_PAUSE))
        assertFalse("外部暂停必须取消自动恢复标记", w.isAwaitingUnmute)
        assertFalse("取消后应停止监听", w.isWatching)

        muted = false
        advance()
        assertFalse(player.playWhenReady)
        assertEquals(0, player.plays)
    }

    @Test
    fun `外部停止指令清除等待状态`() {
        val w = attach(playing = true)
        muted = true
        advance()
        assertTrue(w.isAwaitingUnmute)

        w.onMediaCommandRequested(Player.COMMAND_STOP)
        w.onMediaCommandFinished(cmd(Player.COMMAND_STOP))
        assertFalse(w.isAwaitingUnmute)
        assertFalse(w.isWatching)

        muted = false
        advance()
        assertFalse(player.playWhenReady)
        assertEquals(0, player.plays)
    }

    @Test
    fun `静音期间点击播放记录意图，音量恢复后播放`() {
        val w = attach(playing = false)
        muted = true
        assertFalse("手动暂停态不应运行监听", w.isWatching)

        // 外部指令（通知栏 / 蓝牙 / Android Auto）在静音期间点播放
        w.onMediaCommandRequested(Player.COMMAND_PLAY_PAUSE)
        player.play()
        assertFalse("静音期间不应真正出声播放", player.playWhenReady)
        assertTrue("应记录播放意图", w.isAwaitingUnmute)
        assertTrue("有播放意图后应开始轮询", w.isWatching)
        w.onMediaCommandFinished(cmd(Player.COMMAND_PLAY_PAUSE))
        assertTrue("播放指令不能被误判成暂停取消", w.isAwaitingUnmute)

        val playsBeforeUnmute = player.plays
        muted = false
        advance()
        assertTrue("音量恢复后应按记录的意图播放", player.playWhenReady)
        assertEquals("恢复音量后应只再调用一次 play", playsBeforeUnmute + 1, player.plays)
        assertFalse(w.isAwaitingUnmute)
    }

    @Test
    fun `静音期间连续点击播放不会重复 pause 或丢失意图`() {
        val w = attach(playing = false)
        muted = true

        player.play()
        assertFalse(player.playWhenReady)
        assertTrue(w.isAwaitingUnmute)
        val pauses1 = player.pauses

        // 等两轮轮询：等待态不能自己把意图清掉
        advance(800L)
        assertTrue(w.isAwaitingUnmute)
        assertTrue(w.isWatching)
        assertEquals(pauses1, player.pauses)

        val playsBeforeUnmute = player.plays
        muted = false
        advance()
        assertTrue(player.playWhenReady)
        assertEquals(playsBeforeUnmute + 1, player.plays)
    }

    @Test
    fun `功能关闭清理协程与状态，重新打开只对播放中的曲目生效`() {
        val w = attach(playing = true)
        muted = true
        advance()
        assertTrue(w.isAwaitingUnmute)
        assertTrue(w.isWatching)

        w.setEnabled(false)
        assertFalse(w.isAwaitingUnmute)
        assertFalse("关闭功能应停止轮询", w.isWatching)

        muted = false
        advance()
        assertFalse("关闭后音量恢复不应自动播放", player.playWhenReady)
        assertEquals(0, player.plays)

        // 重新打开但当前是暂停态：不应启动监听，也不应补播
        w.setEnabled(true)
        assertFalse(w.isWatching)
        advance()
        assertFalse(player.playWhenReady)
    }

    @Test
    fun `功能打开时正在播放会立即开始监听`() {
        val w = attach(playing = true, enabled = false)
        assertFalse(w.isWatching)

        muted = true
        w.setEnabled(true)
        assertTrue(w.isWatching)
        assertFalse(player.playWhenReady)
        assertTrue(w.isAwaitingUnmute)
    }

    @Test
    fun `队列结束清理等待状态并停止监听`() {
        val w = attach(playing = true)
        muted = true
        advance()
        assertTrue(w.isAwaitingUnmute)
        assertTrue(w.isWatching)

        player.simulatePlaybackState(Player.STATE_ENDED)
        assertFalse(w.isAwaitingUnmute)
        assertFalse(w.isWatching)

        muted = false
        advance()
        assertFalse(player.playWhenReady)
        assertEquals(0, player.plays)
    }

    @Test
    fun `服务销毁释放监听和全部状态`() {
        val w = attach(playing = true)
        muted = true
        advance()
        assertTrue(w.isAwaitingUnmute)

        w.release()
        assertFalse(w.isAwaitingUnmute)
        assertFalse(w.isWatching)

        muted = false
        advance()
        assertFalse(player.playWhenReady)
        assertEquals(0, player.plays)
    }

    @Test
    fun `静音判定使用媒体音量与流静音态`() {
        assertTrue(MuteAutoPausePolicy.isMuted(musicVolume = 0, streamMuted = false))
        assertTrue(MuteAutoPausePolicy.isMuted(musicVolume = 5, streamMuted = true))
        assertFalse(MuteAutoPausePolicy.isMuted(musicVolume = 1, streamMuted = false))
    }
}
