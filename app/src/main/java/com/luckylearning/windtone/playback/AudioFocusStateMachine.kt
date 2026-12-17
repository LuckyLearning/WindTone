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
     * 把已经发出去、但当时还不能执行的恢复重新武装。
     *
     * 歌单起播会先异步解析直链，GAIN 到来时播放器里可能还没有目标曲目；
     * 这时不能把恢复标记清掉，否则曲目落地后会停在暂停、只剩缓冲在跑网速。
     */
    fun armResume() {
        _resumeOnGain = true
    }

    /**
     * 焦点变化 → 动作列表。可返回多个动作（如 GAIN 先 UNDUCK 再 RESUME 不会发生，
     * 但 DUCK 档切回 STANDARD 时可能 UNDUCK + PAUSE），Driver 按序执行。
     *
     * @param change `AudioManager.AUDIOFOCUS_*` 常量
     * @param isPlaying 事件到来时播放器是否真在出声；没在播就不必暂停、也不该武装恢复。
     */
    fun onFocusChange(change: Int, isPlaying: Boolean): List<FocusAction> {
        // 「继续播放」忽略一切丢失（含永久丢失）。提前返回，避免把 focusGranted 清掉后再
        // 在下一次出声时重新申请、申请失败又把用户暂停。
        if (mode == FocusLossMode.KEEP_PLAYING && !isGain(change)) return emptyList()
        return when (change) {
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
    }

    private fun isGain(change: Int): Boolean = when (change) {
        AudioManager.AUDIOFOCUS_GAIN,
        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
        AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE,
        -> true
        else -> false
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

    /**
     * 用户是否要求出声。缓冲中 [isPlaying] 仍是 false，但 playWhenReady 已经是 true——
     * 这时丢焦点也必须暂停并武装恢复，不能等真正出声后再补申请。
     */
    val playWhenReady: Boolean
        get() = isPlaying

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

    /**
     * 用户刚刚主动按下播放。恢复时不跟「暂停那一刻的旧 id」比——
     * 歌单解析会把队列换成另一批 mediaId，比中了就会拒绝出声。
     */
    private var acceptAnyItem = false

    /**
     * `requestAudioFocus` 返回 GRANTED 的同一轮里，部分系统会紧接着丢一个
     * CAN_DUCK / LOSS_TRANSIENT。这不是别的应用来抢，后面也不会再跟一个 GAIN。
     *
     * v1.3.65 只用 [echoWindow] 盖住「申请返回前已经入队」的回调。真机上这条回声
     * 经常在 `requestAudioFocus` 返回之后才 post 到主线程，关窗消息排在它前面，
     * 窗已经关了。歌单还在缓冲（playWhenReady 已是 true、isPlaying 仍是 false），
     * 状态机把它当成要暂停，playWhenReady 被打回 false，只剩下载在跑。
     * [startupGuard] 从 GRANTED 一直留到控制器排空这两轮主线程消息，盖住这种迟到回声。
     */
    private var echoWindow = false
    private var startupGuard = false

    fun setMode(mode: FocusLossMode) {
        state.setMode(mode)
    }

    fun onFocusChange(change: Int) {
        if ((echoWindow || startupGuard) && isTransientLoss(change)) return
        val wantsAudio = player.isPlaying || player.playWhenReady
        apply(state.onFocusChange(change, wantsAudio))
    }

    /** 在调用 `requestAudioFocus` 之前打开，让同步/已入队的瞬时丢失回声被丢掉。 */
    internal fun openEchoWindow() {
        echoWindow = true
    }

    /** 申请返回之后 post 到主线程再关：排在回声后面，不会把回声本身放过去。 */
    internal fun closeEchoWindow() {
        echoWindow = false
    }

    /**
     * 播放器已经真正出声之后再关。起播保护要盖住「申请返回之后几百毫秒才到」的回声，
     * 不能在 GRANTED 的下一轮主线程消息里就撤，否则歌单还在缓冲就会被暂停。
     */
    internal fun endStartupGuard() {
        startupGuard = false
    }

    fun onUserPause() {
        acceptAnyItem = false
        startupGuard = false
        armedItemId = null
        apply(state.onUserPause())
    }

    fun onUserPlay() {
        // 这是一次新的播放意图，不是「把刚才因焦点暂停的那首续上」。
        armedItemId = null
        acceptAnyItem = true
        apply(state.onUserPlay())
    }

    fun onUserTrackChange() {
        acceptAnyItem = false
        armedItemId = null
        apply(state.onUserTrackChange())
    }

    fun onPlaybackEnded() {
        acceptAnyItem = false
        startupGuard = false
        armedItemId = null
        apply(state.onPlaybackEnded())
    }

    /** 播放器真正开始出声时调用：确保已持焦点；没拿到就别硬播。 */
    fun onPlaybackStarted() {
        // 这次播放已经 GRANTED 时不要再申请。回声若把 focusGranted 清掉再申请一次，
        // 第二次会赶在已经出声时暂停，而回声不会再送 GAIN。
        if (!state.focusGranted && !startupGuard) {
            onRequestResult(requestFocus())
        }
        // 已经出声：之后的焦点暂停要记住「这一首」，不能再把任何新 id 都当成这次播放。
        if (state.focusGranted) acceptAnyItem = false
    }

    /**
     * 曲目落地或进入缓冲/可播时调用。
     * GAIN 先到、歌单还没解析完时，恢复被暂缓；这里补上那一次 play()。
     */
    fun onContentReady() {
        if (!player.hasItem || player.isPlaying) return
        if (!state.focusGranted || !state.resumeOnGain) return
        apply(listOf(FocusAction.RESUME))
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
                    // 用户主动播放被延迟焦点按住时，不要记下「还没换上的旧队列 id」。
                    if (!acceptAnyItem) armedItemId = player.currentItemId
                    setDucked(false)
                    player.pause()
                }
                FocusAction.PAUSE_FINAL -> {
                    acceptAnyItem = false
                    armedItemId = null
                    setDucked(false)
                    player.pause()
                }
                FocusAction.RESUME -> {
                    if (player.isPlaying) {
                        state.clearResumeFlag()
                        armedItemId = null
                        acceptAnyItem = false
                        continue
                    }
                    if (!player.hasItem) {
                        // 歌单直链还在解析：标记已被 onGain 消费，这里重新武装，等曲目落地再播。
                        state.armResume()
                        continue
                    }
                    val current = player.currentItemId
                    if (!acceptAnyItem && armedItemId != null && current != armedItemId) {
                        state.clearResumeFlag()
                        armedItemId = null
                        continue
                    }
                    armedItemId = null
                    acceptAnyItem = false
                    state.clearResumeFlag()
                    player.play()
                }
                FocusAction.DUCK -> setDucked(true)
                FocusAction.UNDUCK -> setDucked(false)
                FocusAction.REQUEST_FOCUS -> onRequestResult(requestFocus())
                FocusAction.ABANDON_FOCUS -> abandonFocus()
                FocusAction.NONE -> Unit
            }
        }
    }

    private fun onRequestResult(result: Int) {
        if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) startupGuard = true
        apply(state.onFocusRequestResult(result))
    }

    private fun isTransientLoss(change: Int): Boolean =
        change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ||
            change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK
}
