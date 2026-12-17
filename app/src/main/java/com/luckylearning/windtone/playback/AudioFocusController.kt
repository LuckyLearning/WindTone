package com.luckylearning.windtone.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.media3.exoplayer.ExoPlayer
import com.luckylearning.windtone.data.Prefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 音频焦点的**服务端执行者**：进程内唯一，持有 [ExoPlayer] 与 `AudioFocusRequest`，
 * 把系统焦点事件翻译成状态机输入，再把 [FocusAction] 落到播放器上。
 *
 * 为什么所有档位都自己管焦点（含默认的 STANDARD）：
 * - 需求要求 can-duck 也「优先暂停」，而 Media3 内建对音乐是降到 0.2 音量继续播；
 * - 需求要求「用户主动暂停后绝不自动恢复」且「只有因焦点丢失的暂停才能恢复」——
 *   需要一个明确、可单测的状态位，而不是散落在 Media3  suppression 机制里。
 * 因此 [PlaybackService] 建播放器时统一 `handleAudioFocus = false`，全部交给这里。
 *
 * 「用户主动暂停」与「因焦点自动暂停」如何区分（关键）：
 * - 用户的所有播放/暂停/切歌都经 MediaController → MediaSession 的 player 命令，
 *   由 [PlaybackService.LibraryCallback.onPlayerCommandRequest] 转发到这里打标；
 * - 焦点驱动的 pause/play 是服务端直接调 ExoPlayer，不经过 session 命令，因此不会被误标。
 * 这样即使通知栏 / 耳机 / 车机 / 磁贴绕过应用层，也能可靠识别用户意图。
 *
 * 线程：焦点回调来自 AudioManager Binder 线程、命令回调来自 session 线程；
 * 二者都 post 到主线程再碰 ExoPlayer（非线程安全）。
 */
object AudioFocusController {

    private var appContext: Context? = null
    private var player: ExoPlayer? = null
    private var driver: AudioFocusDriver? = null
    private var request26: AudioFocusRequest? = null
    private val main = Handler(Looper.getMainLooper())

    private val _mode = MutableStateFlow(FocusLossMode.STANDARD)

    /** 当前档位（设置页展示用）。 */
    val mode: StateFlow<FocusLossMode> = _mode.asStateFlow()

    private val audioManager: AudioManager?
        get() = appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    /** 播放器真正开始出声时（onIsPlayingChanged(true)）调用：确保已持焦点，否则不硬播。 */
    fun onPlaybackStarted() {
        main.post { driver?.onPlaybackStarted() }
    }

    /** 用户主动暂停（含 STOP）：清除自动恢复标记。 */
    fun onUserPause() {
        main.post { driver?.onUserPause() }
    }

    /** 用户主动播放：全新播放意图，撤销旧标记并在未持焦点时申请。 */
    fun onUserPlay() {
        main.post { driver?.onUserPlay() }
    }

    /** 用户切歌：绝不恢复「之前那首」。 */
    fun onUserTrackChange() {
        main.post { driver?.onUserTrackChange() }
    }

    /** 播放结束 / 队列清空 / 服务销毁：归还焦点并复位。 */
    fun onPlaybackEnded() {
        main.post { driver?.onPlaybackEnded() }
    }

    // ------------------------------------------------------------ 生命周期

    /** [PlaybackService.onCreate] 调用：读 prefs 初始化，接管焦点并套到播放器上。 */
    fun attach(player: ExoPlayer, context: Context) {
        this.appContext = context.applicationContext
        this.player = player
        val stored = runCatching { Prefs(context).focusLossMode }.getOrDefault("")
        val mode = runCatching { FocusLossMode.valueOf(stored) }.getOrDefault(FocusLossMode.STANDARD)

        // 统一关掉 Media3 内建焦点管理，避免「内建 + 自管」同时抢焦点。
        player.setAudioAttributes(
            androidx.media3.common.AudioAttributes.Builder()
                .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            /* handleAudioFocus = */ false,
        )

        driver = AudioFocusDriver(
            player = object : FocusPlayerView {
                override val isPlaying: Boolean get() = player.isPlaying
                override val hasItem: Boolean get() = player.mediaItemCount > 0
                override val currentItemId: String? get() = player.currentMediaItem?.mediaId
                override fun play() { player.play() }
                override fun pause() { player.pause() }
            },
            requestFocus = { requestFocus() },
            abandonFocus = { abandonFocus() },
            setDucked = { ducked -> TrackVolume.setDucked(ducked) },
        ).also { it.setMode(mode) }
        _mode.value = mode
    }

    /** [PlaybackService.onDestroy] 调用：归还焦点、撤请求、清引用（防泄漏 / 重复注册）。 */
    fun release() {
        main.removeCallbacksAndMessages(null)
        abandonFocus()
        TrackVolume.setDucked(false)
        driver = null
        player = null
        request26 = null
        appContext = null
    }

    // ------------------------------------------------------------ 设置入口

    /** 切换档位并立即生效（设置页调用；写 prefs + 重套状态机）。 */
    fun setMode(newMode: FocusLossMode) {
        val ctx = appContext ?: return
        main.post {
            Prefs(ctx).focusLossMode = newMode.name
            driver?.setMode(newMode)
            _mode.value = newMode
        }
    }

    // ------------------------------------------------------------ 焦点监听

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        main.post { driver?.onFocusChange(change) }
    }

    /** true 表示确实拿到了焦点；失败 / 延迟都返回 false，调用方据此决定是否出声。 */
    private fun requestFocus(): Int {
        val am = audioManager ?: return AudioManager.AUDIOFOCUS_REQUEST_FAILED
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            var req = request26
            if (req == null) {
                req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .build(),
                    )
                    // 音频焦点回调必须在主线程；这里直接指定，省去手动 post 的竞态。
                    .setOnAudioFocusChangeListener(focusListener, main)
                    // 不依赖系统的自动 duck（我们自己在 DUCK 档用 TrackVolume 控制）。
                    .setWillPauseWhenDucked(true)
                    // 兼容 Android 12+ 的「延迟焦点」：拿不到就等 GAIN，而不是直接失败。
                    .setAcceptsDelayedFocusGain(true)
                    .build()
                request26 = req
            }
            am.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
        return result
    }

    private fun abandonFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            request26?.let { runCatching { am.abandonAudioFocusRequest(it) } }
        } else {
            @Suppress("DEPRECATION")
            runCatching { am.abandonAudioFocus(focusListener) }
        }
    }
}
