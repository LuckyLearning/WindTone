package com.luckylearning.windtone.playback

import android.media.AudioManager

/**
 * 音频焦点的**纯状态机**（不含任何播放器 / AudioManager 实例，可 JVM 单测）。
 *
 * 需求来源：本播放器播放 → 别的应用抢焦点 → 自动暂停并记住进度 → 别的应用释放 → 自动续播；
 * 但用户主动暂停 / 切歌后，绝不自动续播。
 *
 * 状态只有三个布尔，刻意保持最小：
 * - [focusGranted]：当前是否持有焦点；`requestAudioFocus` 去重就靠它。
 * - [resumeOnGain]：**只有因焦点丢失而自动暂停时**才为真。`AUDIOFOCUS_GAIN` 只在它为真时
 *   才允许恢复——这就是「用户主动暂停后不自动恢复」的核心保护。
 * - [ducked]：是否处于降音量态（DUCK 档）；GAIN 时先恢复音量。
 */
class AudioFocusStateMachine {

    var mode: FocusLossMode = FocusLossMode.STANDARD
        private set

    var focusGranted: Boolean = false
        private set

    val resumeOnGain: Boolean
        get() = _resumeOnGain

    private var _resumeOnGain = false

    var ducked: Boolean = false
        private set

    fun setMode(value: FocusLossMode) {
        mode = value
    }

    fun reset() {
        focusGranted = false
        _resumeOnGain = false
        ducked = false
    }

    /** 切歌 / 手动纠正后，主动撤销「等待恢复」标记（不产生任何播放器动作）。 */
    fun clearResumeFlag() {
        _resumeOnGain = false
    }

    /**
     * 焦点变化 → 动作列表。可返回多个动作（如 GAIN 先 UNDUCK 再 RESUME 不会发生，
     * 但 DUCK 档切回 STANDARD 时可能 UNDUCK + PAUSE），Driver 按序执行。
     *
     * @param change `AudioManager.AUDIOFOCUS_*` 常量
     * @param isPlaying 事件到来时播放器是否真在出声；没在播就不必暂停、也不该武装恢复。
     */
    fun onFocusChange(change: Int, isPlaying: Boolean): List<FocusAction> = when (change) {
        AudioManager.AUDIOFOCUS_GAIN,
        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
        AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE,
        -> onGain()

        AudioManager.AUDIOFOCUS_LOSS -> onPermanentLoss()

        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
        -> onTransientLoss(isPlaying)

        else -> emptyList()
    }

    private fun onGain(): List<FocusAction> {
        focusGranted = true
        if (ducked) {
            ducked = false
            // 降音量态优先恢复音量；此时 resumeOnGain 一般为 false（DUCK 档不暂停）。
            return listOf(FocusAction.UNDUCK)
        }
        if (_resumeOnGain) {
            _resumeOnGain = false
            return listOf(FocusAction.RESUME)
        }
        // 重复 GAIN（requestAudioFocus 的同步结果 + 监听器回调各来一次）幂等，什么都不做。
        return emptyList()
    }

    private fun onPermanentLoss(): List<FocusAction> {
        focusGranted = false
        _resumeOnGain = false // 永久丢失绝不自动恢复
        val actions = mutableListOf<FocusAction>()
        if (ducked) {
            ducked = false
            actions += FocusAction.UNDUCK
        }
        actions += FocusAction.PAUSE_FINAL
        return actions
    }

    private fun onTransientLoss(isPlaying: Boolean): List<FocusAction> {
        focusGranted = false
        return when (mode) {
            FocusLossMode.KEEP_PLAYING -> emptyList()
            FocusLossMode.DUCK -> {
                ducked = true
                listOf(FocusAction.DUCK)
            }
            FocusLossMode.STANDARD -> {
                // can-duck 也按「优先暂停」处理；只有真在播才暂停并武装恢复。
                if (isPlaying) {
                    _resumeOnGain = true
                    listOf(FocusAction.PAUSE_FOR_FOCUS)
                } else {
                    emptyList()
                }
            }
        }
    }

    /** 用户主动暂停：撤销恢复标记（GAIN 不再续播），并取消可能存在的降音量。 */
    fun onUserPause(): List<FocusAction> {
        _resumeOnGain = false
        if (ducked) {
            ducked = false
            return listOf(FocusAction.UNDUCK)
        }
        return emptyList()
    }

    /** 用户主动播放：这是全新的播放意图，撤销旧的恢复标记并在未持焦点时申请焦点。 */
    fun onUserPlay(): List<FocusAction> {
        _resumeOnGain = false
        val actions = mutableListOf<FocusAction>()
        if (ducked) {
            ducked = false
            actions += FocusAction.UNDUCK
        }
        if (!focusGranted) actions += FocusAction.REQUEST_FOCUS
        return actions
    }

    /** 用户切歌：绝不恢复「之前那首」。 */
    fun onUserTrackChange(): List<FocusAction> {
        _resumeOnGain = false
        return emptyList()
    }

    /** 播放结束 / 队列清空：归还焦点并复位。 */
    fun onPlaybackEnded(): List<FocusAction> {
        _resumeOnGain = false
        focusGranted = false
        val actions = mutableListOf<FocusAction>()
        if (ducked) {
            ducked = false
            actions += FocusAction.UNDUCK
        }
        actions += FocusAction.ABANDON_FOCUS
        return actions
    }

    /**
     * `requestAudioFocus` 的同步结果。
     * - GRANTED：记录已持焦点；若此前因「延迟授权」武装过恢复，则现在恢复。
     * - FAILED：焦点没拿到，**绝不强行播放**——直接暂停。
     * - DELAYED：系统稍后给，先暂停并武装，等 GAIN 回调再续播（Android 12+ 延迟焦点）。
     */
    fun onFocusRequestResult(result: Int): List<FocusAction> = when (result) {
        AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
            focusGranted = true
            if (_resumeOnGain) {
                _resumeOnGain = false
                listOf(FocusAction.RESUME)
            } else {
                emptyList()
            }
        }
        AudioManager.AUDIOFOCUS_REQUEST_FAILED -> {
            focusGranted = false
            _resumeOnGain = false
            listOf(FocusAction.PAUSE_FINAL)
        }
        AUDIOFOCUS_REQUEST_DELAYED -> {
            focusGranted = false
            _resumeOnGain = true
            listOf(FocusAction.PAUSE_FOR_FOCUS)
        }
        else -> emptyList()
    }

    companion object {
        // 以下常量均为编译期内联的静态 int，纯 JVM 单测无需真实 Android 运行时。
        const val AUDIOFOCUS_REQUEST_DELAYED = 2 // AudioManager.AUDIOFOCUS_REQUEST_DELAYED (API 26)
        const val AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE = 4 // AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE
    }
}

/** 状态机要求对播放器做的最小动作。 */
enum class FocusAction {
    NONE,

    /** 因焦点丢失暂停，并记住当前曲目，等 GAIN 从原进度恢复。 */
    PAUSE_FOR_FOCUS,

    /** 暂停且不自动恢复（永久丢失 / 焦点申请失败）。 */
    PAUSE_FINAL,

    /** 恢复播放（前提是校验通过：仍是同一首、未重复播放）。 */
    RESUME,

    /** (重新)申请焦点。 */
    REQUEST_FOCUS,

    /** 归还焦点。 */
    ABANDON_FOCUS,

    /** 进入 / 退出降音量。 */
    DUCK,
    UNDUCK,
}

/** [AudioFocusDriver] 眼中的播放器视图，便于单测注入假对象。 */
interface FocusPlayerView {
    val isPlaying: Boolean
    val hasItem: Boolean
    val currentItemId: String?
    fun play()
    fun pause()
}

/**
 * 驱动状态机并把 [FocusAction] 落到播放器 / 焦点申请上。
 *
 * 线程契约：所有方法都必须在主线程调用（服务端 ExoPlayer 非线程安全）。
 * 本类本身不含线程切换——由 [AudioFocusController] 负责 post 到主线程。
 */
class AudioFocusDriver(
    private val player: FocusPlayerView,
    private val requestFocus: () -> Int,
    private val abandonFocus: () -> Unit,
    private val setDucked: (Boolean) -> Unit,
) {
    val state = AudioFocusStateMachine()

    /** 自动暂停那一刻的曲目 id；恢复前必须仍是这一首（场景 4：切歌后不续播旧曲）。 */
    private var armedItemId: String? = null

    fun setMode(mode: FocusLossMode) {
        state.setMode(mode)
    }

    fun onFocusChange(change: Int) {
        apply(state.onFocusChange(change, player.isPlaying))
    }

    fun onUserPause() {
        apply(state.onUserPause())
    }

    fun onUserPlay() {
        apply(state.onUserPlay())
    }

    fun onUserTrackChange() {
        armedItemId = null
        apply(state.onUserTrackChange())
    }

    fun onPlaybackEnded() {
        armedItemId = null
        apply(state.onPlaybackEnded())
    }

    /** 播放器真正开始出声时调用：确保已持焦点；没拿到就别硬播。 */
    fun onPlaybackStarted() {
        if (!state.focusGranted) {
            apply(state.onFocusRequestResult(requestFocus()))
        }
    }

    /** 供外部（如延迟授权结果）直接喂申请结果。 */
    fun onFocusRequestResult(result: Int) {
        apply(state.onFocusRequestResult(result))
    }

    val focusGranted: Boolean
        get() = state.focusGranted

    private fun apply(actions: List<FocusAction>) {
        for (action in actions) {
            when (action) {
                FocusAction.PAUSE_FOR_FOCUS -> {
                    armedItemId = player.currentItemId
                    setDucked(false)
                    player.pause()
                }
                FocusAction.PAUSE_FINAL -> {
                    armedItemId = null
                    setDucked(false)
                    player.pause()
                }
                FocusAction.RESUME -> {
                    // 恢复前的三道校验：播放器为空 / 没在播待恢复态 / 曲目已换 / 无播放项，都不续播。
                    if (player.isPlaying || !player.hasItem) {
                        state.clearResumeFlag()
                        armedItemId = null
                        continue
                    }
                    val current = player.currentItemId
                    if (armedItemId != null && current != armedItemId) {
                        state.clearResumeFlag()
                        armedItemId = null
                        continue
                    }
                    armedItemId = null
                    player.play()
                }
                FocusAction.DUCK -> setDucked(true)
                FocusAction.UNDUCK -> setDucked(false)
                FocusAction.REQUEST_FOCUS ->
                    apply(state.onFocusRequestResult(requestFocus()))
                FocusAction.ABANDON_FOCUS -> abandonFocus()
                FocusAction.NONE -> Unit
            }
        }
    }
}
