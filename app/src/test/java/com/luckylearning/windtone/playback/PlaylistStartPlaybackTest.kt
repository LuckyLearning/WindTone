package com.luckylearning.windtone.playback

import android.content.Context
import android.media.AudioManager
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.BaseRenderer
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/**
 * 从歌单起播的播放器级验证，不是纯状态机。
 *
 * 用和 [PlaybackService] 相同的方式建 ExoPlayer（自己管焦点），挂上 [AudioFocusController]，
 * 按服务里的监听把「出声 / 缓冲 / 时间线」交回控制器。队列是 3 首，相当于按下歌单后的
 * setMediaItems + prepare + play。焦点申请返回 GRANTED 之后，再补一条 can-duck 回声
 * （真机上这条回调晚于 requestAudioFocus 返回，v1.3.65 会因此把 playWhenReady 打回 false）。
 *
 * 静音源不走解码器，Robolectric 上也能进入 READY 并推进进度。这仍然不是手机扬声器，
 * 但能证明播放器真的在往前走，而不是只停在暂停态。
 */
@androidx.annotation.OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaylistStartPlaybackTest {

    private var player: ExoPlayer? = null

    @After
    fun tearDown() {
        AudioFocusController.release()
        player?.release()
        player = null
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun playlistOfThreeKeepsPlayingThroughLateFocusEcho() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val exo = ExoPlayer.Builder(context)
            // Robolectric 没有可用的 AudioTrack，默认渲染器会一直停在缓冲。
            // 换一个立刻就绪的音频渲染器，才能观察进度是不是真的在走。
            .setRenderersFactory(ImmediateAudioRenderers())
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                /* handleAudioFocus = */ false,
            )
            .build()
        player = exo
        // 与 PlaybackService 同一组挂钩，否则起播保护不会在出声后撤掉。
        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) AudioFocusController.onPlaybackStarted()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_READY) {
                    AudioFocusController.onContentReady()
                }
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                if (exo.mediaItemCount > 0) AudioFocusController.onContentReady()
            }
        })
        AudioFocusController.attach(exo, context)

        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        Shadows.shadowOf(am).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)

        val playlist = List(3) { SilenceMediaSource(2_000_000L) }
        exo.setMediaSources(playlist, /* startMediaItemIndex = */ 0, /* startPositionMs = */ 0L)
        exo.prepare()
        // 与 MediaSession 相同的顺序：playWhenReady 还是 false 时记下「用户要播」，再 play()。
        AudioFocusController.onUserPlay()
        exo.play()
        val focus = Shadows.shadowOf(am)
        // 先让申请跑完，拿到监听器，再把回声排到申请之后。不要在申请返回前同步回调。
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val listener = focus.lastAudioFocusRequest.listener
        android.os.Handler(Looper.getMainLooper()).post {
            listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val ready = waitUntil(exo) {
            exo.playerError != null || (exo.playbackState == Player.STATE_READY && exo.isPlaying)
        }
        val error = exo.playerError
        assertTrue(
            "歌单应进入播放。state=${exo.playbackState} playWhenReady=${exo.playWhenReady} " +
                "isPlaying=${exo.isPlaying} items=${exo.mediaItemCount} " +
                "suppression=${exo.playbackSuppressionReason} error=${error?.message}",
            ready && error == null,
        )
        assertEquals(3, exo.mediaItemCount)
        assertEquals(0, exo.currentMediaItemIndex)
        assertTrue(exo.playWhenReady)
        val positionAtReady = exo.currentPosition
        val main = Shadows.shadowOf(Looper.getMainLooper())
        val playback = Shadows.shadowOf(exo.playbackLooper)
        repeat(8) {
            playback.idleFor(50, TimeUnit.MILLISECONDS)
            main.idleFor(50, TimeUnit.MILLISECONDS)
        }
        assertTrue(
            "进度应往前走（起播 ${positionAtReady}ms，之后 ${exo.currentPosition}ms），而不是停在暂停",
            exo.isPlaying && exo.currentPosition > positionAtReady,
        )
    }

    /**
     * v1.3.64 的 `currentUriOf` 在 IO 上读 ExoPlayer。Media3 1.4.1 默认
     * `throwsWhenUsingWrongThread = true`，`getMediaItemAt` → `getCurrentTimeline`
     * 抛 wrong-thread。歌单 resolve 从第二首起整单失败。
     * 主线程上的 [playableUrisByMediaId] 可以读，并且 URI 字节原样保留。
     */
    @Test
    fun playerReadOffApplicationThreadThrowsAndMainThreadSnapshotKeepsUri() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val exo = ExoPlayer.Builder(context).build()
        player = exo
        val key = "lx:kw:song0"
        val playing = "https://cdn.example/audio.mp3#$key"
        exo.setMediaItem(MediaItem.Builder().setMediaId(key).setUri(playing).build())
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val error = java.util.concurrent.Executors.newSingleThreadExecutor().submit<Throwable?> {
            runCatching {
                val index = (0 until exo.mediaItemCount).firstOrNull {
                    exo.getMediaItemAt(it).mediaId == key
                }
                index?.let { exo.getMediaItemAt(it) }?.localConfiguration?.uri?.toString()
            }.exceptionOrNull()
        }.get(5, TimeUnit.SECONDS)

        assertNotNull(error)
        assertTrue(error is IllegalStateException)
        assertTrue(error!!.message.orEmpty().contains("wrong thread"))

        val snapshot = playableUrisByMediaId(exo.mediaItemCount) { exo.getMediaItemAt(it) }
        assertEquals(playing, snapshot[key])
    }

    /** 不碰 AudioTrack，读到流就报就绪，让播放器的媒体时钟往前走。 */
    private class ImmediateAudioRenderer : BaseRenderer(C.TRACK_TYPE_AUDIO) {
        private var ended = false
        override fun getName(): String = "immediate-audio"
        override fun supportsFormat(format: Format): Int =
            RendererCapabilities.create(C.FORMAT_HANDLED)
        override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
            if (hasReadStreamToEnd()) {
                ended = isCurrentStreamFinal
            }
        }
        override fun isReady(): Boolean = true
        override fun isEnded(): Boolean = ended
    }

    private class ImmediateAudioRenderers : RenderersFactory {
        override fun createRenderers(
            eventHandler: android.os.Handler,
            videoRendererEventListener: androidx.media3.exoplayer.video.VideoRendererEventListener,
            audioRendererEventListener: androidx.media3.exoplayer.audio.AudioRendererEventListener,
            textRendererOutput: androidx.media3.exoplayer.text.TextOutput,
            metadataRendererOutput: androidx.media3.exoplayer.metadata.MetadataOutput,
        ): Array<Renderer> = arrayOf(ImmediateAudioRenderer())
    }

    private fun waitUntil(exo: ExoPlayer, done: () -> Boolean): Boolean {
        val deadline = SystemClock.elapsedRealtime() + 5_000L
        val main = Shadows.shadowOf(Looper.getMainLooper())
        while (SystemClock.elapsedRealtime() < deadline) {
            // 播放线程的 looper 在 Robolectric 里同样是暂停的，不推它就一直停在缓冲。
            Shadows.shadowOf(exo.playbackLooper).idleFor(20, TimeUnit.MILLISECONDS)
            main.idleFor(20, TimeUnit.MILLISECONDS)
            if (done()) return exo.playerError == null && exo.isPlaying
        }
        return false
    }
}
