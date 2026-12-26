package com.luckylearning.windtone.playback

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.data.SettingsDefaults
import com.luckylearning.windtone.diag.DiagLog
import com.luckylearning.windtone.lyrics.LockScreenLyricPublisher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/**
 * 播放过渡与响度平衡（v1.1.52）：切歌淡入淡出 + 曲间响度平衡的**服务端执行者**。
 *
 * 与 [AudioFx] 同一套「UI 与服务同进程、单例共享」的思路，但管的是
 * **播放器音量**（`player.volume`）而不是音频效果器：
 *  - **淡入淡出**：自动切歌时旧曲结尾线性淡出、新曲开头线性淡入（曲线见 [FadeRamp]）；
 *    手动操作（暂停 / 拖动进度 / 关开关）立即恢复基线音量，不跟用户抢手感。
 *  - **响度平衡**：开着的时候**先读曲目标签**（ReplayGain / iTunes Sound Check，
 *    见 [ReplayGainTags]），有标签就用标签；没有才按 RMS 把过响的歌压到统一响度
 *    （衰减制，数学见 [LoudnessScan]；分析见 [TrackLoudnessAnalyzer]，缓存见 [LoudnessCache]）。
 *    这和均衡器的「响度增强」（`eqLoudness` / `LoudnessEnhancer`）不是一回事，
 *    这里只乘 `player.volume`，不去动那条效果链。
 *
 * 两者的合成点只有一处：`volume = 响度因子 × 淡入淡出因子`。
 * 因子都落在 0..1，相乘不会有「抢音量」的问题。
 *
 * **为什么是进程内单例而不是走 MediaController**：`volume` 虽在 `Player`
 * 接口上，但斜坡需要毫秒级节奏且只在服务进程里有意义；本应用 UI 与服务
 * 同进程（`AudioFx` / `PlayerHandle` 已确立此先例），直接持引用最简单。
 */
object TrackVolume {

    data class State(
        val fadeEnabled: Boolean = false,
        val fadeDurationMs: Int = SettingsDefaults.FADE_DURATION_MS,
        val loudnessBalance: Boolean = false,
        val replayGainMode: ReplayGainMode = ReplayGainMode.TRACK,
        /** 是否有曲目正在后台做响度分析（界面可不展示；保留给诊断） */
        val analyzing: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()

    /**
     * 曲尾轮询间隔。
     *
     * 它只负责「判断是否进入淡出区间」，真正拉音量的是 [RAMP_STEP_MS] 那条
     * 独立斜坡（40ms 一档），所以检测间隔不需要 100ms —— 250ms 最坏只是晚
     * 250ms 开始淡出，而唤醒次数降到原来的 40%。
     */
    private const val TICK_MS = 250L
    private const val RAMP_STEP_MS = 40L

    /** 标签缓存里的「查过了，没有」。0 是合法的 0 dB 标签，不能拿来当缺失。 */
    private const val TAG_ABSENT = Int.MIN_VALUE

    private var prefs: Prefs? = null
    private var cache: LoudnessCache? = null
    /** 曲目模式标签缓存。值为 [TAG_ABSENT] 表示查过、该模式无可用标签。 */
    private var trackTagCache: LoudnessCache? = null
    /** 专辑模式标签缓存（与曲目缓存同一次读标签写入，切模式不重读文件）。 */
    private var albumTagCache: LoudnessCache? = null
    private var appContext: Context? = null
    private var player: Player? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    // limitedParallelism 在 coroutines 1.8.1 仍是实验 API，显式 opt-in：
    // 音量分析要和主线程、和其他 IO 隔离开，独占一路串行执行
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val analyzeScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private var tickJob: Job? = null
    private var fadeJob: Job? = null
    private var analyzeJob: Job? = null
    private var warmupJob: Job? = null
    private var analyzingKey: String? = null
    private var lastTransitionMediaId: String? = null

    /** 当前曲目的响度音量因子（0..1；1 = 无补偿 / 未分析 / 功能关） */
    @Volatile private var loudnessFactor = 1f

    /**
     * 音频焦点「降音量让行」因子（AudioFocusPolicy.DUCK 档）：
     * 焦点丢失时所有音量统一再乘它，归还时回 1。乘法叠加
     * 响度因子 / 淡入淡出斜坡，互不抢 `player.volume` 的写权。
     */
    @Volatile private var duckFactor = 1f

    /** 定时关闭末段渐弱因子（0..1；1 = 未进入渐弱区间） */
    @Volatile private var sleepFactor = 1f

    /** 最近一次写入的基础播放因子（斜坡进行中为斜坡当前值，平时为 [loudnessFactor]） */
    @Volatile private var lastPlaybackFactor = 1f

    /** 正在执行淡出（曲尾斜坡中）；用于挡住 tick 的重复触发 */
    @Volatile private var fadingOut = false

    private val tagPending = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    private val listener = object : Player.Listener {

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (LockScreenLyricPublisher.isUpdating) return
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED &&
                mediaItem?.mediaId != null &&
                mediaItem.mediaId == lastTransitionMediaId
            ) {
                return
            }
            lastTransitionMediaId = mediaItem?.mediaId
            cancelFade()
            // 基线先按新曲重算（响度因子可能变化），再决定要不要淡入
            applyLoudnessFor(mediaItem?.mediaId)
            val p = prefs
            if (p != null && p.fadeEnabled &&
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && mediaItem != null
            ) {
                startFadeIn()
            } else {
                setVolumeNow(loudnessFactor)
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                // 淡出没开就不起轮询。旧实现无条件 `startTick()`，播放期间每秒
                // 唤醒 10 次协程，而 `tick()` 里绝大多数用户走到的只是一句
                // `!p.fadeEnabled` 的早退 —— 一天下来约 86 万次空转。
                // 开关本身在 [setFadeEnabled] 里补启，用户打开后立刻生效。
                if (prefs?.fadeEnabled == true) startTick()
            } else {
                // 暂停即收手：停在半坡的音量会让「按暂停」看起来像「声音坏了」
                stopTick()
                cancelFade()
                setVolumeNow(loudnessFactor)
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            // ⚠️ 自动切歌也会走这里（reason = AUTO_TRANSITION）：那一case由
            // onMediaItemTransition 负责淡入，这里再拉基线会把淡入踩掉。
            // 只处理真正的用户拖动与其余跳变：立即回到基线，不跟手过招。
            if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) return
            cancelFade()
            setVolumeNow(loudnessFactor)
        }
    }

    // ------------------------------------------------------------ 生命周期

    /** UI / 引擎侧初始化（幂等）：只建 Prefs 与缓存，不碰播放器 */
    fun init(context: Context) {
        if (prefs != null) return
        val app = context.applicationContext
        appContext = app
        prefs = Prefs(app)
        cache = LoudnessCache(File(app.filesDir, "loudness_cache.txt"))
        // N6：分模式两份缓存。旧单文件 replaygain_cache.txt 不再读（会自然过期被忽略）。
        trackTagCache = LoudnessCache(File(app.filesDir, "replaygain_track_cache.txt"))
        albumTagCache = LoudnessCache(File(app.filesDir, "replaygain_album_cache.txt"))
        refreshState()
    }

    /** 服务侧绑定（[PlaybackService.onCreate] 调用）；内部会兜一次 [init] */
    fun attach(player: Player, context: Context) {
        init(context)
        if (this.player === player) return
        this.player = player
        lastTransitionMediaId = player.currentMediaItem?.mediaId
        player.addListener(listener)
        // 服务刚起 / 换播放器实例：立刻对当前曲对齐基线
        applyLoudnessFor(lastTransitionMediaId)
        setVolumeNow(loudnessFactor)
    }

    /** 服务销毁：停斜坡、停轮询；音量随播放器一起销毁，无需归位 */
    fun release() {
        tickJob?.cancel(); tickJob = null
        fadeJob?.cancel(); fadeJob = null
        analyzeJob?.cancel(); analyzeJob = null
        warmupJob?.cancel(); warmupJob = null
        analyzingKey = null
        lastTransitionMediaId = null
        fadingOut = false
        duckFactor = 1f
        sleepFactor = 1f
        lastPlaybackFactor = 1f
        _state.update { it.copy(analyzing = false) }
        player = null
    }

    // ------------------------------------------------------------ 设置入口（EqSheet 调用）

    fun setFadeEnabled(enabled: Boolean) {
        prefs?.fadeEnabled = enabled
        refreshState()
        if (!enabled) {
            cancelFade()
            setVolumeNow(loudnessFactor)
            stopTick()
        } else if (player?.isPlaying == true) {
            // 开着且正在播：onIsPlayingChanged 不会再触发一次，这里补启
            startTick()
        }
    }

    fun setFadeDurationMs(ms: Int) {
        val range = SettingsDefaults.FADE_DURATION_RANGE
        prefs?.fadeDurationMs = ms.coerceIn(range.start, range.endInclusive)
        refreshState()
    }

    fun setLoudnessBalance(enabled: Boolean) {
        prefs?.loudnessBalance = enabled
        refreshState()
        // 开启：对当前曲立即生效（没分析过就排队分析）；关闭：回到原音量
        applyLoudnessFor(player?.currentMediaItem?.mediaId)
        if (!fadingOut && fadeJob == null) setVolumeNow(loudnessFactor)
    }

    fun setReplayGainMode(mode: ReplayGainMode) {
        prefs?.replayGainMode = mode
        refreshState()
        applyLoudnessFor(player?.currentMediaItem?.mediaId)
        if (!fadingOut && fadeJob == null) setVolumeNow(loudnessFactor)
    }

    /**
     * 音频焦点「降音量让行」（[AudioFocusController] 调用）：
     * true 时所有音量统一再乘 [AudioFocusPolicy.DUCK_VOLUME]，false 恢复。
     * 若此刻没有淡变斜坡在跑，立即重套基线；有斜坡就让斜坡的下一拍自然带上。
     */
    fun setDucked(value: Boolean) {
        val target = if (value) AudioFocusPolicy.DUCK_VOLUME else 1f
        if (duckFactor == target) return
        duckFactor = target
        setVolumeNow(currentPlaybackFactor())
        // 诊断：把「焦点让行降到 20% / 焦点归还恢复」写进诊断日志，
        // 车上反馈「语音点歌后音量变了」时能分清是应用降音还是系统媒体音量被改。
        // 只在车机语音调试开关开启时记录，平时不产生任何诊断开销。
        if (com.luckylearning.windtone.voice.VoiceDebugLog.enabled) {
            DiagLog.log("VOLUME", if (value) "焦点让行：播放器音量 ×0.2" else "焦点归还：恢复播放器音量")
        }
    }

    /**
     * 定时关闭末段渐弱因子（[PlaybackEngine] 调用）：
     * 与响度因子、淡入淡出斜坡、焦点降音量统一相乘，不再旁路直写 `player.volume`。
     */
    fun setSleepFadeFactor(factor: Float) {
        val clamped = factor.coerceIn(0f, 1f)
        if (sleepFactor == clamped) return
        sleepFactor = clamped
        setVolumeNow(currentPlaybackFactor())
    }

    private fun currentPlaybackFactor(): Float =
        if (!fadingOut && fadeJob == null) loudnessFactor else lastPlaybackFactor

    // ------------------------------------------------------------ 内部实现

    private fun refreshState() {
        val p = prefs ?: return
        _state.update {
            it.copy(
                fadeEnabled = p.fadeEnabled,
                fadeDurationMs = p.fadeDurationMs,
                loudnessBalance = p.loudnessBalance,
                replayGainMode = p.replayGainMode,
            )
        }
    }

    private fun cachesReady(): Boolean =
        cache?.isLoaded == true &&
            trackTagCache?.isLoaded == true &&
            albumTagCache?.isLoaded == true

    private fun scheduleCacheWarmup(stableKey: String) {
        if (warmupJob?.isActive == true) return
        warmupJob = analyzeScope.launch {
            cache?.preload()
            trackTagCache?.preload()
            albumTagCache?.preload()
            scope.launch {
                val currentId = player?.currentMediaItem?.mediaId ?: stableKey
                applyLoudnessFor(currentId)
                if (!fadingOut && fadeJob == null) setVolumeNow(loudnessFactor)
            }
        }
    }

    /**
     * 按当前曲目重算响度因子。
     *
     * 标签优先：缓存里已有标签就用标签，不再看 RMS。还没查过标签时，先临时用
     * RMS（有的话），同时去读标签；确认没有标签之后才排队做 RMS 分析。
     * 不读 `eqLoudness`。冷启动缓存尚未读盘时异步预热，避免阻塞主线程。
     */
    private fun applyLoudnessFor(stableKey: String?) {
        val p = prefs ?: run { loudnessFactor = 1f; return }
        if (!p.loudnessBalance || stableKey.isNullOrEmpty()) {
            loudnessFactor = 1f
            return
        }
        if (!cachesReady()) {
            loudnessFactor = 1f
            scheduleCacheWarmup(stableKey)
            return
        }
        val mode = p.replayGainMode
        val modeCache = if (mode == ReplayGainMode.ALBUM) albumTagCache else trackTagCache
        // 用曲目缓存是否已写入作为「是否读过标签」的哨兵（两侧同次写入）。
        val readSentinel = trackTagCache?.gainMb(stableKey)
        val storedTag = modeCache?.gainMb(stableKey)
        val rms = cache?.gainMb(stableKey)
        when {
            readSentinel == null -> {
                loudnessFactor = if (rms != null) LoudnessScan.attenuationFactorMb(rms) else 1f
                requestTagRead(stableKey)
            }
            storedTag == null || storedTag == TAG_ABSENT -> {
                val gain = ReplayGainTags.resolveGainMb(null, rms)
                loudnessFactor = if (gain != null) LoudnessScan.attenuationFactorMb(gain) else 1f
                if (rms == null) requestAnalyze(stableKey)
            }
            else -> {
                val gain = ReplayGainTags.resolveGainMb(storedTag, rms)
                loudnessFactor = if (gain != null) LoudnessScan.attenuationFactorMb(gain) else 1f
            }
        }
    }

    /** 读当前曲的音量标签。URI 在主线程取好；读完若还停在这首上，立刻重算音量。 */
    private fun requestTagRead(stableKey: String) {
        if (trackTagCache?.gainMb(stableKey) != null) return
        if (!tagPending.add(stableKey)) return
        val uri = player?.currentMediaItem?.localConfiguration?.uri
        val context = appContext
        if (uri == null || context == null) {
            tagPending.remove(stableKey)
            if (uri == null) {
                analyzeScope.launch {
                    trackTagCache?.put(stableKey, TAG_ABSENT)
                    albumTagCache?.put(stableKey, TAG_ABSENT)
                }
            }
            return
        }
        analyzeScope.launch {
            // ⚠️ remove 必须在 finally 里：tagPending 无上限、无淘汰，一旦某个 key
            // 因异常没被移除，它就永久留在集合里 —— 此后 requestTagRead 的
            // `if (!tagPending.add(...)) return` 会永远提前返回，这首歌的音量标签
            // 从此再也不会被读取，静默降级。磁盘写满 / 存储被拔在车机上并不罕见。
            try {
                val gains = ReplayGainReader.readGains(context, uri)
                if (gains == null || gains.isEmpty()) {
                    trackTagCache?.put(stableKey, TAG_ABSENT)
                    albumTagCache?.put(stableKey, TAG_ABSENT)
                } else {
                    val trackMb = gains.preferredDb(ReplayGainMode.TRACK)?.let(ReplayGainTags::toGainMb)
                    val albumMb = gains.preferredDb(ReplayGainMode.ALBUM)?.let(ReplayGainTags::toGainMb)
                    trackTagCache?.put(stableKey, trackMb ?: TAG_ABSENT)
                    albumTagCache?.put(stableKey, albumMb ?: TAG_ABSENT)
                }
            } finally {
                tagPending.remove(stableKey)
            }
            scope.launch {
                if (player?.currentMediaItem?.mediaId == stableKey && !fadingOut) {
                    applyLoudnessFor(stableKey)
                    if (fadeJob == null) setVolumeNow(loudnessFactor)
                }
            }
        }
    }

    /**
     * 后台分析当前曲。URI 必须在主线程先取好（[Player] 不是线程安全的）；
     * 快速切歌时取消上一首尚未完成的分析任务，让新曲立刻排上；
     * 分析完若用户还停在这首曲子上，直接把因子应用到音量。
     */
    private fun requestAnalyze(stableKey: String) {
        val uri = player?.currentMediaItem?.localConfiguration?.uri ?: return
        val context = appContext ?: return
        if (analyzeJob?.isActive == true && analyzingKey == stableKey) return
        analyzeJob?.cancel()
        analyzingKey = stableKey
        _state.update { it.copy(analyzing = true) }
        val job = analyzeScope.launch {
            val thisJob = coroutineContext[Job]
            try {
                val gain = TrackLoudnessAnalyzer.analyze(context, uri)
                if (gain != null) {
                    cache?.put(stableKey, gain)
                    scope.launch {
                        if (player?.currentMediaItem?.mediaId == stableKey && !fadingOut) {
                            applyLoudnessFor(stableKey)
                            if (fadeJob == null) setVolumeNow(loudnessFactor)
                        }
                    }
                }
            } finally {
                scope.launch {
                    if (analyzeJob === thisJob) {
                        analyzeJob = null
                        analyzingKey = null
                        _state.update { it.copy(analyzing = false) }
                    }
                }
            }
        }
        analyzeJob = job
    }

    /**
     * 曲尾轮询：只在「开着淡出、正在播、还有下一首、已进入淡出区间」时出手。
     * 平时这是一次 100ms 的空转（几次内存读），不在意。
     */
    private fun tick() {
        val p = prefs ?: return
        val pl = player ?: return
        if (!p.fadeEnabled || fadingOut) return
        if (!pl.isPlaying || !pl.hasNextMediaItem()) return
        val duration = pl.duration
        if (duration <= 0) return // 直播流等未知时长：不淡出
        val fadeMs = p.fadeDurationMs
        val remaining = duration - pl.currentPosition
        if (remaining in 1..fadeMs) startFadeOut(remaining)
    }

    private fun startTick() {
        if (tickJob?.isActive == true) return
        tickJob = scope.launch {
            while (true) {
                delay(TICK_MS)
                tick()
            }
        }
    }

    private fun stopTick() {
        tickJob?.cancel(); tickJob = null
    }

    /** 曲尾淡出：从当前音量线性降到 0，曲目自然结束时过渡到下一首 */
    private fun startFadeOut(totalMs: Long) {
        if (totalMs <= 0) return
        fadingOut = true
        fadeJob?.cancel()
        fadeJob = scope.launch {
            var elapsed = 0L
            while (elapsed < totalMs) {
                setVolumeNow(loudnessFactor * FadeRamp.fadeOutFactor(totalMs - elapsed, totalMs))
                delay(RAMP_STEP_MS)
                elapsed += RAMP_STEP_MS
            }
            setVolumeNow(0f)
        }
    }

    /** 新曲淡入：从 0 线性升到基线（响度因子） */
    private fun startFadeIn() {
        val fadeMs = prefs?.fadeDurationMs?.toLong() ?: return
        if (fadeMs <= 0) return
        fadeJob?.cancel()
        fadeJob = scope.launch {
            var elapsed = 0L
            while (elapsed < fadeMs) {
                setVolumeNow(loudnessFactor * FadeRamp.fadeInFactor(elapsed, fadeMs))
                delay(RAMP_STEP_MS)
                elapsed += RAMP_STEP_MS
            }
            setVolumeNow(loudnessFactor)
        }
    }

    private fun cancelFade() {
        fadingOut = false
        fadeJob?.cancel()
        fadeJob = null
    }

    private fun setVolumeNow(factor: Float) {
        lastPlaybackFactor = factor
        runCatching { player?.volume = (factor * duckFactor * sleepFactor).coerceIn(0f, 1f) }
    }
}
