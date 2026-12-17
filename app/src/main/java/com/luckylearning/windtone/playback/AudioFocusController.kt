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
 * 默认档（STANDARD）不走这里，和 v1.3.58 一样交给 Media3。
 * v1.3.65 / v1.3.66 把默认档改成自管之后，申请失败、永久丢失，以及申请返回后才到的
 * 焦点回声，都会把歌单停在暂停，缓冲还在跑。这两次修复都没能在真机上让歌单出声。
 * 降音量 / 继续播放仍由这里自管，建播放器后 [attach] 会按档位改 `handleAudioFocus`。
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
        if (!selfManaged()) return
        main.post {
            driver?.onPlaybackStarted()
            // 出声之后再撤起播保护。不能在申请焦点后立刻撤：真机的瞬时丢失回声
            // 往往晚于 requestAudioFocus 返回几百毫秒，那时候歌单还在缓冲。
            val current = driver
            main.post { current?.endStartupGuard() }
        }
    }

    /**
     * 歌单直链解析完成、或播放器进入缓冲/可播时调用。
     * 焦点先到、曲目后到时，在这里把暂缓的恢复真正播出去。
     */
    fun onContentReady() {
        if (!selfManaged()) return
        main.post { driver?.onContentReady() }
    }

    /** 用户主动暂停（含 STOP）：清除自动恢复标记。 */
    fun onUserPause() {
        if (!selfManaged()) return
        main.post { driver?.onUserPause() }
    }

    /** 用户主动播放：全新播放意图，撤销旧标记并在未持焦点时申请。 */
    fun onUserPlay() {
        if (!selfManaged()) return
        main.post { driver?.onUserPlay() }
    }

    /** 用户切歌：绝不恢复「之前那首」。 */
    fun onUserTrackChange() {
        if (!selfManaged()) return
        main.post { driver?.onUserTrackChange() }
    }

    /** 播放结束 / 队列清空 / 服务销毁：归还焦点并复位。 */
    fun onPlaybackEnded() {
        if (!selfManaged()) return
        main.post { driver?.onPlaybackEnded() }
    }

    /** 默认档不自管。v1.3.65 / v1.3.66 的自管暂停在真机上没有让歌单出声。 */
    private fun selfManaged(): Boolean = _mode.value != FocusLossMode.STANDARD

    // ------------------------------------------------------------ 生命周期

    /** [PlaybackService.onCreate] 调用：读 prefs 初始化，接管焦点并套到播放器上。 */
    fun attach(player: ExoPlayer, context: Context) {
        this.appContext = context.applicationContext
        this.player = player
        val stored = runCatching { Prefs(context).focusLossMode }.getOrDefault("")
        val mode = runCatching { FocusLossMode.valueOf(stored) }.getOrDefault(FocusLossMode.STANDARD)
        // 标准档沿用 Media3，和 v1.3.58 一致。只有降音量 / 继续播放才关掉内建，避免两套一起抢。
        applyHandleAudioFocus(player, mode)

        driver = AudioFocusDriver(
            player = object : FocusPlayerView {
                override val isPlaying: Boolean get() = player.isPlaying
                override val playWhenReady: Boolean get() = player.playWhenReady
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
            player?.let { applyHandleAudioFocus(it, newMode) }
            if (newMode == FocusLossMode.STANDARD) {
                abandonFocus()
                TrackVolume.setDucked(false)
            }
        }
    }

    private fun applyHandleAudioFocus(player: ExoPlayer, mode: FocusLossMode) {
        player.setAudioAttributes(
            androidx.media3.common.AudioAttributes.Builder()
                .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            /* handleAudioFocus = */ mode == FocusLossMode.STANDARD,
        )
    }

    // ------------------------------------------------------------ 焦点监听

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        // API 26+ 的监听器已经绑在主线程 Handler 上；再 post 一次会把「申请期间入队的回声」
        // 排到关窗之后，回声就会被当成别的应用来抢，把刚按下的播放暂停掉。
        if (Looper.myLooper() == Looper.getMainLooper()) {
            driver?.onFocusChange(change)
        } else {
            main.post { driver?.onFocusChange(change) }
        }
    }

    /** 返回 `AudioManager.AUDIOFOCUS_REQUEST_*`。失败 / 延迟由状态机决定暂停，不在这里强行出声。 */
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
                    // 不设 willPauseWhenDucked，也不接受延迟焦点。这两项都和 v1.3.64 之前
                    // Media3 对音乐的申请方式不同：打开之后，部分系统会在 GRANTED 之后补一条
                    // 瞬时丢失，或直接返回 DELAYED。歌单还在缓冲时状态机据此暂停，后面又没有
                    // GAIN，播放就停住，只剩直链和缓冲在占网速。
                    .build()
                request26 = req
            }
            requestWithEchoWindow { am.requestAudioFocus(req) }
        } else {
            @Suppress("DEPRECATION")
            requestWithEchoWindow {
                am.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
            }
        }
        return result
    }

    /**
     * 申请期间打开回声窗，返回后把关窗排进主线程。
     * 同步回调或在这次 binder 调用里已经入队的瞬时丢失会先于关窗被丢掉；
     * 之后真正的抢焦点照常暂停。
     */
    private fun requestWithEchoWindow(block: () -> Int): Int {
        val current = driver
        current?.openEchoWindow()
        return try {
            block()
        } finally {
            main.post { current?.closeEchoWindow() }
        }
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
