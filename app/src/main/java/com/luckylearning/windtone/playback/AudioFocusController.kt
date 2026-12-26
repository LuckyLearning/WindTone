package com.luckylearning.windtone.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.data.SettingsDefaults
import com.luckylearning.windtone.diag.DiagLog
import com.luckylearning.windtone.ui.AppStrings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 音频焦点丢失策略的**服务端执行者**（竞品借鉴：Salt Player）。
 *
 * 职责边界：
 * 三档都由这里接管焦点：把播放器的 `handleAudioFocus` 关掉，自己持有
 * `AudioFocusRequest`，按 [AudioFocusPolicy.react] 的决策落动作
 * （降音量走 [TrackVolume.setDucked]，暂停走 `player.pause()`）。
 *
 * - **STANDARD 档**：因失焦暂停时登记到 [StandardFocusResume]；系统归还焦点
 *   （对方释放）即续播，对方停声却不释放时由它兜底重新申请。
 * - **DUCK / KEEP_PLAYING 档**：只按策略降音量 / 暂停，不自动续播。
 * - **暂停时保留音频焦点**（[Prefs.holdFocusWhenPaused]，车机版默认开）：用户主动暂停
 *   不调用 `abandonAudioFocusRequest`，避免车机系统判定音频空闲后拉起默认音乐软件抢占
 *   媒体会话；此时服务会继续保前台。若其它应用明确请求焦点收到 `AUDIOFOCUS_LOSS`，
 *   仍正常让出，不妨碍用户主动切到别的播放器。
 *
 * 与 [TrackVolume] / [AudioFx] 同一套「UI 与服务同进程、单例共享」思路：
 * 设置页直接 `AudioFocusController.mode` + `setMode()`，不必穿透
 * `PlayerUiState` → `SettingsScreen` 的整条参数链。
 *
 * 线程：attach / setMode / 焦点回调都必须在主线程（`ExoPlayer` 非线程安全）。
 */
object AudioFocusController {

    private var appContext: Context? = null
    private var player: ExoPlayer? = null
    private var request26: AudioFocusRequest? = null
    private var standardResume: StandardFocusResume? = null
    /** 当前是否持有音频焦点（归还回调与申请成功都算持有） */
    private var hasFocus = false
    /** 用户暂停后是否仍刻意握着焦点（供服务保前台、避免车机默认音乐软件抢占） */
    private var focusHeldWhilePaused = false
    private var onResumeFinished: (() -> Unit)? = null
    private var modeInitialized = false
    val isResumePending: Boolean get() = standardResume?.isPending == true
    val isFocusHeldWhilePaused: Boolean get() = focusHeldWhilePaused

    private val _mode = MutableStateFlow(FocusLossMode.STANDARD)
    private val _holdFocusWhenPaused = MutableStateFlow(false)

    /** 暂停时保留音频焦点开关（设置页展示用） */
    val holdFocusWhenPaused: StateFlow<Boolean> get() = _holdFocusWhenPaused.asStateFlow()

    /** 当前档位（设置页展示用；服务未起时用全局 ApplicationContext 懒同步一次 Prefs） */
    val mode: StateFlow<FocusLossMode>
        get() {
            syncModeFromPrefsIfNeeded()
            return _mode.asStateFlow()
        }

    private fun resolveContext(): Context? = appContext ?: AppStrings.appContext

    private fun syncModeFromPrefsIfNeeded() {
        if (modeInitialized) return
        val ctx = resolveContext() ?: return
        modeInitialized = true
        val prefs = Prefs(ctx)
        val stored = runCatching { prefs.focusLossMode }.getOrDefault("")
        _mode.value = runCatching { FocusLossMode.valueOf(stored) }.getOrDefault(FocusLossMode.STANDARD)
        _holdFocusWhenPaused.value = runCatching { prefs.holdFocusWhenPaused }
            .getOrDefault(SettingsDefaults.HOLD_FOCUS_WHEN_PAUSED)
    }

    private val audioManager: AudioManager?
        get() = resolveContext()?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        val mode = _mode.value
        val standard = mode == FocusLossMode.STANDARD
        // 先登记再暂停：暂停事件回调里要认得出「这次暂停是失焦造成的」
        if (standard && (change == AudioManager.AUDIOFOCUS_LOSS ||
                change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        ) {
            // 永久丢失：对方停声后可能不释放焦点，需要兜底；瞬时丢失只等归还
            standardResume?.arm(watchForSilence = change == AudioManager.AUDIOFOCUS_LOSS)
        }
        if (change == AudioManager.AUDIOFOCUS_LOSS) {
            // 别的播放器明确请求了长期焦点，正常让出，不再替车机「占着坑」
            hasFocus = false
            focusHeldWhilePaused = false
        }
        applyReaction(AudioFocusPolicy.react(change, mode))
        if (standard && change == AudioManager.AUDIOFOCUS_GAIN) {
            hasFocus = true
            standardResume?.onFocusRegained()
        }
    }

    // ------------------------------------------------------------ 生命周期

    /** [PlaybackService.onCreate] 调用：读 prefs 初始化，并把档位套到播放器上 */
    fun attach(player: ExoPlayer, context: Context, onResumeFinished: () -> Unit) {
        this.appContext = context.applicationContext
        this.player = player
        this.onResumeFinished = onResumeFinished
        this.modeInitialized = true
        val prefs = Prefs(context)
        val stored = runCatching { prefs.focusLossMode }.getOrDefault("")
        _holdFocusWhenPaused.value = runCatching { prefs.holdFocusWhenPaused }
            .getOrDefault(SettingsDefaults.HOLD_FOCUS_WHEN_PAUSED)
        apply(
            runCatching { FocusLossMode.valueOf(stored) }.getOrDefault(FocusLossMode.STANDARD),
        )
    }

    /** [PlaybackService.onDestroy] 调用：归还焦点、撤请求 */
    fun release() {
        onResumeFinished = null
        detachStandardResume()
        abandonFocus()
        player = null
    }

    fun cancelPendingResume(reason: String) {
        standardResume?.cancel(reason)
    }

    private fun detachStandardResume() {
        standardResume?.let {
            player?.removeListener(it)
            it.cancel("切换档位或释放服务")
        }
        standardResume = null
    }

    // ------------------------------------------------------------ 设置入口

    /** 切换档位并立即生效（设置页调用；写 prefs + 重套播放器） */
    fun setMode(newMode: FocusLossMode) {
        val ctx = resolveContext()
        if (ctx != null) {
            Prefs(ctx).focusLossMode = newMode.name
            modeInitialized = true
        }
        apply(newMode)
    }

    /** 切换「暂停时保留音频焦点」并立即生效；关掉时若正握着焦点则立刻归还 */
    fun setHoldFocusWhenPaused(enabled: Boolean) {
        resolveContext()?.let { Prefs(it).holdFocusWhenPaused = enabled }
        _holdFocusWhenPaused.value = enabled
        if (!enabled && focusHeldWhilePaused) abandonFocus()
    }

    // ------------------------------------------------------------ 内部实现

    private fun apply(newMode: FocusLossMode) {
        val p = player ?: run {
            _mode.value = newMode
            return
        }
        // 先撤掉旧档的请求，再换档
        detachStandardResume()
        abandonFocus()

        // 三档都自己管焦点：Media3 内建处理在永久丢失后，即使系统归还焦点也不会再播
        p.setAudioAttributes(
            androidx.media3.common.AudioAttributes.Builder()
                .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            /* handleAudioFocus = */ false,
        )

        _mode.value = newMode
        TrackVolume.setDucked(false)
        if (newMode == FocusLossMode.STANDARD) {
            standardResume = StandardFocusResume(
                checkNotNull(resolveContext()),
                p,
                onRequestResume = {
                    // 对方停了声音却占着焦点：重新申请把焦点拿回来，再起播
                    if (hasFocus || requestFocus()) p.play()
                },
            ) {
                onResumeFinished?.invoke()
            }.also { p.addListener(it) }
        }
        if (p.isPlaying) requestFocus()
    }

    /** [PlaybackService] 的 `onIsPlayingChanged` 挂钩：起播要焦点；用户停播才归还焦点 */
    fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) {
            focusHeldWhilePaused = false
            // 焦点归还后续播、或暂停期间一直握着焦点时，不必再申请一遍
            if (!hasFocus) requestFocus()
            return
        }
        val p = player
        val buffering = p?.playWhenReady == true && p.playbackState == Player.STATE_BUFFERING
        // 网络短暂缓冲（playWhenReady=true 且 STATE_BUFFERING）不交还焦点、不解除降音，避免反复抖动
        if (buffering) return
        // 标准档因失焦暂停、还在等焦点归还时不能撤请求：
        // 撤了就不再处于系统的焦点栈里，对方释放后系统也就不会通知我们。
        if (isResumePending) return
        // 用户主动暂停且开启保留：继续持有焦点，车机就不会认为音频已空闲而拉起默认音乐软件。
        if (AudioFocusPolicy.shouldHoldFocusWhenPaused(
                holdSetting = _holdFocusWhenPaused.value,
                hasFocus = hasFocus,
                resumePending = isResumePending,
                isBuffering = buffering,
            )
        ) {
            focusHeldWhilePaused = true
            DiagLog.log("FOCUS", "暂停保留音频焦点，避免车机默认音乐软件抢占")
            return
        }
        abandonFocus()
    }

    /** 申请焦点；返回是否拿到 */
    private fun requestFocus(): Boolean {
        val am = audioManager ?: return false
        val inCall = runCatching {
            val m = am.mode
            m == AudioManager.MODE_IN_CALL || m == AudioManager.MODE_IN_COMMUNICATION
        }.getOrDefault(false)
        if (inCall) {
            applyReaction(AudioFocusPolicy.Reaction.PAUSE)
            return false
        }
        // ⚠️ 必须直接写 `Build.VERSION.SDK_INT >= O`：先取到局部变量再比，lint 的
        // NewApi 检查认不出来，会误报下面几行（项目 lint 要求 Error = 0）。
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = request26 ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build(),
                )
                .setOnAudioFocusChangeListener(focusListener)
                .build()
                .also { request26 = it }
            runCatching { am.requestAudioFocus(req) }
                .getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                am.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
            }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        }
        hasFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (!hasFocus && _mode.value != FocusLossMode.KEEP_PLAYING) {
            applyReaction(AudioFocusPolicy.Reaction.PAUSE)
        }
        return hasFocus
    }

    private fun abandonFocus() {
        hasFocus = false
        focusHeldWhilePaused = false
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            request26?.let { runCatching { am.abandonAudioFocusRequest(it) } }
        } else {
            @Suppress("DEPRECATION")
            runCatching { am.abandonAudioFocus(focusListener) }
        }
        applyReaction(AudioFocusPolicy.Reaction.UNDUCK)
    }

    private fun applyReaction(reaction: AudioFocusPolicy.Reaction) {
        val p = player ?: return
        when (reaction) {
            AudioFocusPolicy.Reaction.DUCK -> TrackVolume.setDucked(true)
            AudioFocusPolicy.Reaction.UNDUCK -> TrackVolume.setDucked(false)
            AudioFocusPolicy.Reaction.PAUSE -> {
                TrackVolume.setDucked(false)
                runCatching { p.pause() }
            }
            AudioFocusPolicy.Reaction.NONE -> Unit
        }
    }
}
