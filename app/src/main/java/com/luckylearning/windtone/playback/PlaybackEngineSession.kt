package com.luckylearning.windtone.playback

import com.luckylearning.windtone.data.runCatchingCancellable
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.luckylearning.windtone.data.CoverRepository
import com.luckylearning.windtone.data.LocalLyricsMatch
import com.luckylearning.windtone.data.ThemeColorExtractor
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import com.luckylearning.windtone.data.model.TrackFragment
import com.luckylearning.windtone.lyrics.Lyrics
import com.luckylearning.windtone.lyrics.LockScreenLyricPublisher
import com.luckylearning.windtone.overlay.LyricOverlayBridge
import com.luckylearning.windtone.overlay.LyricOverlayBus
import com.luckylearning.windtone.overlay.LyricOverlayService
import com.luckylearning.windtone.playback.parallel.ParallelDownloadRegistry
import com.luckylearning.windtone.state.PlaybackProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 会话内的周边动作：当前曲识别、歌词装载与自愈、封面、片头片尾跳过、进度轮询。
 *
 * 与 `PlaybackEngine*.kt` 同包并列，都是 [PlaybackEngine] 的扩展。这些方法共同点：
 * 每个都由「当前曲」派生，谁先谁后不改变对外契约，因此可以整体搬出而不动调用点。
 *
 * 末尾的若干常量原在 `companion object` 里；Kotlin 的扩展函数看不到对方的
 * `private` 常量，所以改成**包内顶层 internal const**——引用处仍是裸名，零改动。
 */

// ================================================================ 内部

/**
 * 按 MediaController 的真实队列取「接下来要播的远程歌」（v1.1.46）。
 *
 * 必须用 controller 的队列而不是 [currentQueue]：随机播放时两者顺序不同，按曲库顺序
 * 预取等于把没打算听的歌先下了一遍（费流量还挤占缓存）。
 */
internal fun PlaybackEngine.upcomingSongs(c: MediaController): List<Song> {
    val count = c.mediaItemCount
    if (count <= 1) return emptyList()
    val from = c.currentMediaItemIndex + 1
    if (from >= count) return emptyList()
    val to = minOf(count, from + 6)
    // 先用 MediaItem 自带的 URI 判 scheme：纯本地队列根本不需要预取，也就
    // 不必为每首各跑一次 songByMediaId —— 那是一次全曲库线性扫描，旧实现
    // 每 3 秒在主线程做 6 × N 次字符串比较（N = 曲库规模），只为最后被扔掉。
    val schemes = ArrayList<String?>(to - from)
    for (i in from until to) schemes += c.getMediaItemAt(i).localConfiguration?.uri?.scheme
    val picked = CachePrefetchPolicy.candidates(schemes)
    if (picked.isEmpty()) return emptyList()
    return picked.mapNotNull { songByMediaId(c.getMediaItemAt(from + it).mediaId) }
}

internal fun PlaybackEngine.songByMediaId(mediaId: String): Song? =
    currentQueue.firstOrNull { it.stableKey == mediaId }
        ?: librarySongs.firstOrNull { it.stableKey == mediaId }

/**
 * 当前曲若是远程歌，取它的 Song。暂停时用它把整首补齐；
 * 本地 / 占位地址不值得预取，直接返回 null。
 */
internal fun PlaybackEngine.currentRemoteSong(c: MediaController): Song? {
    val item = c.currentMediaItem ?: return null
    val uri = item.localConfiguration?.uri ?: return null
    if (!CachePrefetchPolicy.isRemote(uri.scheme)) return null
    return songByMediaId(item.mediaId)
}

/**
 * 边播边存用：以播放器**媒体项的真实 URI** 为准，队列里查不到（或仍是占位 URI）时
 * 用 metadata 拼一个最小 Song。这样冷启动恢复在线队列后也能落盘。
 */
internal fun PlaybackEngine.savableSongOf(c: MediaController): Song? {
    val item = c.currentMediaItem ?: return null
    val uri = item.localConfiguration?.uri ?: return null
    if (!CachePrefetchPolicy.isRemote(uri.scheme)) return null
    val known = songByMediaId(item.mediaId)
    if (known != null && CachePrefetchPolicy.isRemote(known.uri.scheme)) return known
    val title = item.mediaMetadata.title?.toString().orEmpty()
    return Song(
        id = 0L,
        uri = uri,
        title = title.ifBlank { uri.lastPathSegment.orEmpty() },
        artist = item.mediaMetadata.artist?.toString(),
        album = item.mediaMetadata.albumTitle?.toString(),
        displayName = title.ifBlank { uri.lastPathSegment.orEmpty() },
        source = SongSource.ONLINE,
    )
}

internal fun PlaybackEngine.syncCurrentSong(force: Boolean = false) {
    val c = controller ?: return
    val mediaId = c.currentMediaItem?.mediaId ?: run {
        stats.flushListen()
        _player.update { it.copy(current = null, lyrics = Lyrics.EMPTY) }
        LyricOverlayBridge.clear()
        lastSavableSong = null
        return
    }
    if (!force && currentLyricsSong == mediaId) return
    val song = currentQueue.firstOrNull { it.stableKey == mediaId }
        ?: currentQueue.firstOrNull {
            it.uri.toString() == c.currentMediaItem?.localConfiguration?.uri?.toString()
        }
        ?: librarySongs.firstOrNull { it.stableKey == mediaId }
        ?: return

    // 并行分片只服务「当前这一首」（v1.1.47）：本地文件传 null，等于关掉这层
    ParallelDownloadRegistry.setCurrentKey(
        if (TrackFragment.parse(song.uri.fragment) == null && CachePrefetchPolicy.isRemote(song.uri.scheme)) {
            ParallelDownloadRegistry.keyOf(song.uri)
        } else {
            null
        },
    )

    stats.flushListen()
    saveQueue()
    currentLyricsSong = mediaId
    _player.update {
        it.copy(
            current = song,
            durationMs = song.durationMs,
            queueSize = c.mediaItemCount,
            lyricOffsetMs = index.lyricOffsetOf(song),
        )
    }
    startPositionTicker()
    loadLyrics(song)
    loadArtwork(song)
    enrichAliyun(song)
    // 媒体项可能刚补链成 https；以真实 URI 记一份给「切歌后落盘」用
    lastSavableSong = savableSongOf(c)
}

internal fun PlaybackEngine.loadLyrics(song: Song) {
    lyricsJob?.cancel()
    val seq = ++lyricsSeq
    rawLyrics = Lyrics.EMPTY
    _player.update { it.copy(lyrics = Lyrics.EMPTY, lyricsLoading = true) }
    lyricsJob = scope.launch {
        // 取消异常现在由 runCatchingCancellable 原样抛出：切歌时旧请求直接终止，不再白跑。
        // 序号是第二道防线 —— 挡住「取消还没生效、协程已经拿到结果」的那一帧，
        // 否则切歌瞬间会把旧歌（或空）的歌词写回去。
        var raw = runCatchingCancellable { lyricsLoader.load(song) }.getOrDefault(Lyrics.EMPTY)
        // 网盘/在线曲：云侧车与远程内嵌都空时，尝试本机曲库同名曲（不联网搜词）。
        // 全库 filter 是 O(n) 的活，切到 Default 跑 —— 否则每切到一首无歌词的曲，
        // 主线程就要在万首库里扫一遍找同名歌，切歌会有可感卡顿。
        if (raw.isEmpty) {
            val match = withContext(Dispatchers.Default) {
                val found = LocalLyricsMatch.find(librarySongs, song)
                if (found != null && found.stableKey != song.stableKey) found else null
            }
            if (match != null) {
                raw = runCatchingCancellable { lyricsLoader.load(match) }.getOrDefault(Lyrics.EMPTY)
            }
        }
        if (seq != lyricsSeq) return@launch
        rawLyrics = raw
        _player.update {
            it.copy(lyrics = raw, lyricsLoading = false)
        }

        // 2026-11-25：在线曲首屏第一次落空很常见（网络未热 / 音源刚加载 / 曲目刚入库）。
        // 旧实现只取一次，UI 就停在「无歌词」，用户切走再切回才恢复。
        // 这里空着再给一次机会：切歌或关闭播放页都会 cancel 本 job，不会串到下一首。
        if (raw.isEmpty && song.isOnline) {
            delay(1_200L)
            if (seq != lyricsSeq || _player.value.lyrics.lines.isNotEmpty()) return@launch
            val retry = runCatchingCancellable { lyricsLoader.load(song) }.getOrDefault(Lyrics.EMPTY)
            if (seq != lyricsSeq || retry.isEmpty) return@launch
            rawLyrics = retry
            _player.update { it.copy(lyrics = retry, lyricsLoading = false) }
        }
    }
}

/**
 * 断点续播后的**歌词自愈**（v1.1.18）。
 *
 * 真机上出现过：重开后当前曲与队列都恢复了，歌词却是空的，下一曲再切回来才有 ——
 * 模拟器上复现不了。恢复链路里 [syncCurrentSong] → [loadLyrics] 只跑一次，
 * 那一次读到空就永远停在空态（下一次换歌才会重新加载）。而冷启动那一刻
 * 文件系统 / MediaStore / 外置存储可能还没就绪（车机尤其明显，杀进程也狠），
 * 同一个文件隔几秒再读就正常了。
 *
 * 与其猜具体哪个环节慢，不如按**结果**自愈：恢复完成后分三个周期复查，
 * 当前曲的歌词仍是「空且不在加载中」就重载一次。任何一次换歌都会更新
 * [currentLyricsSong]，自愈随即失效 —— 它只盯着恢复时那一首。
 */
internal fun PlaybackEngine.scheduleLyricsHeal(targetKey: String) {
    healLyricsJob?.cancel()
    healLyricsJob = scope.launch {
        for (delayMs in longArrayOf(2_000L, 5_000L, 10_000L)) {
            delay(delayMs)
            // 换过歌（用户主动切 / 自动接续）：自愈只管恢复时那一首，收手
            if (currentLyricsSong != targetKey) return@launch
            val st = _player.value
            if (st.lyricsLoading) continue // 上一次重载还没回来，下个周期再看
            if (st.lyrics.lines.isNotEmpty()) return@launch // 已经有了
            val cur = st.current ?: return@launch
            Log.i(TAG, "歌词自愈：当前曲歌词为空，重载一次（${cur.displayName}）")
            loadLyrics(cur)
        }
    }
}

/**
 * 睡眠定时的「渐弱收尾」。
 *
 * 文档一直承诺「淡出渐弱」，而历史实现是到点直接 `pause` —— 睡着前最后一秒
 * 声音被硬生生掐断，在安静环境里很突兀。这里在到点前 [SLEEP_FADE_MS]
 * 内把 [Player.volume] 线性压到 0，再交给 `SleepTimer.fireAction` 暂停，
 * 暂停后剩余时间归零 → 音量自动回到 1（否则下一次手动播放会**全程静音**）。
 *
 * 音量是纯播放域概念：全工程只有这里写 `volume`，不存在与用户设置的「系统音量」打架。
 */
internal fun PlaybackEngine.applySleepFade(remainingMs: Long) {
    val target = when {
        remainingMs <= 0L -> 1f
        remainingMs >= SLEEP_FADE_MS -> 1f
        else -> (remainingMs.toFloat() / SLEEP_FADE_MS).coerceIn(0f, 1f)
    }
    TrackVolume.setSleepFadeFactor(target)
    if (PlayerHandle.player == null) {
        val c = controller ?: return
        if (c.volume != target) c.volume = target
    }
}

/** 把封面字节塞进通知栏/锁屏的媒体元数据（只替换元数据，不打断播放），并做主题取色 */
internal fun PlaybackEngine.loadArtwork(song: Song) {
    artworkJob?.cancel()
    artworkJob = scope.launch {
        val bytes = CoverRepository.loadRaw(app, song) ?: run {
            _themeSeed.value = null
            return@launch
        }
        // 主题取色（与封面解码并行做，失败不影响播放）
        if (prefs.dynamicTheme) {
            val seed = withContext(Dispatchers.Default) { ThemeColorExtractor.extract(bytes) }
            _themeSeed.value = seed
        }
        val c = controller ?: return@launch
        val prePlayer: Player = PlayerHandle.player ?: c
        val preIndex = prePlayer.currentMediaItemIndex
        if (preIndex < 0 || preIndex >= prePlayer.mediaItemCount) return@launch
        val preItem = prePlayer.getMediaItemAt(preIndex)
        if (preItem.mediaId != song.stableKey) return@launch
        if (preItem.mediaMetadata.artworkData != null) return@launch
        // 只装缩略后的字节：通知栏大图标 256px，装原件（可达 8MB）会让锁屏歌词
        // 每换一行都把整份图搬一次 Binder，还会撞 TransactionTooLargeException。
        val packed = withContext(Dispatchers.Default) {
            CoverRepository.downscaleForNotification(bytes)
        } ?: return@launch
        val targetPlayer: Player = PlayerHandle.player ?: (controller ?: return@launch)
        val index = targetPlayer.currentMediaItemIndex
        if (index < 0 || index >= targetPlayer.mediaItemCount) return@launch
        val item = targetPlayer.getMediaItemAt(index)
        if (item.mediaId != song.stableKey) return@launch
        if (item.mediaMetadata.artworkData != null) return@launch
        if (targetPlayer === controller) {
            nextTransitionIsSameItemReplace = true
        }
        runCatching {
            targetPlayer.replaceMediaItem(index, PlaybackConnection.withArtwork(item, packed))
        }.onFailure {
            nextTransitionIsSameItemReplace = false
        }
    }
}

/**
 * 播放进度计时器。
 *
 * 关键设计：进度只写 [_progress]，不再写 [_player]。
 * 原先每 250ms 更新一次 PlayerUiState，而主界面顶层订阅了它，
 * 导致整个界面每秒被重组 4 次——这是 v2.1 最大的性能问题。
 * 同时把进度落盘从「每 250ms」降频到「每 5 秒」。
 *
 * 计时器**会在退到后台且没在播时自行结束**（应用级单例没有 `onCleared` 可依赖，
 * 不能像以前那样靠界面销毁来停表）；回到前台或重新播放时由
 * [setAppForeground] / [onIsPlayingChanged] 重新拉起。
 */

/** H2：片头固定秒 seek（每曲一次；用户已拖过片头则不拉回） */
internal fun PlaybackEngine.maybeApplyIntroSkip(c: MediaController) {
    val mediaId = c.currentMediaItem?.mediaId
    val rawDuration = c.duration
    val duration = if (rawDuration > 0) rawDuration else (_player.value.current?.durationMs ?: 0L)
    val pos = c.currentPosition.coerceAtLeast(0L)
    val target = IntroOutroSkip.shouldApplyIntro(
        alreadyApplied = mediaId != null && mediaId == introAppliedMediaId,
        positionMs = pos,
        introSec = prefs.skipIntroSeconds,
        durationMs = duration,
    ) ?: return
    runCatching { c.seekTo(target) }
    if (mediaId != null) introAppliedMediaId = mediaId
}

/** H2：片尾窗口内切下一首；每曲最多触发一次。**调用方负责保证当前确实在播** */
internal fun PlaybackEngine.maybeApplyOutroSkip(c: MediaController, positionMs: Long) {
    val mediaId = c.currentMediaItem?.mediaId
    if (mediaId != null && mediaId == outroFiredMediaId) return
    val rawDuration = c.duration
    val duration = if (rawDuration > 0) rawDuration else (_player.value.current?.durationMs ?: 0L)
    if (!IntroOutroSkip.shouldSkipOutro(positionMs, duration, prefs.skipOutroSeconds)) return
    if (mediaId != null) outroFiredMediaId = mediaId
    runCatching {
        // 这里**不要**再 `play()`：`seekToNextMediaItem()` 本身保持 playWhenReady，
        // 以前那句 `if (!c.playWhenReady) c.play()` 会把用户的暂停覆盖掉
        // （片尾窗口内按暂停 → 被无视 → 下一首直接响）。
        c.seekToNextMediaItem()
    }
}

/**
 * 进度轮询（v1.2.40 重写为分层节流）。
 *
 * 原实现是「播放中 200ms 一轮，每轮把 position / buffered / duration / isPlaying
 * 全取一遍，再挨个做六件事」。在车机上这是常驻 CPU 的最大单项：每秒 5 轮 ×
 * 至少 4 次 Media3 跨进程调用，外加每轮 new 一个进度对象广播给整个播放页。
 *
 * 重写按「谁真的需要多高的频率」分层：
 *  - 位置（进度条）：500ms 足够 —— 5 分钟的歌每轮只走 1/600，肉眼分辨不出
 *  - 缓冲段：2s —— 只用来画缓冲条，快了没有意义
 *  - 时长：换轨才变，按 mediaId 缓存失效
 *  - 收听统计：1s —— 内部按时间差累加，降频不影响总量
 *  - 睡眠淡出 / 锁屏歌词：只在真的有事做时才算，且各留一次「收尾」边沿
 *
 * 两个边沿（sleepFadeWasActive / lastHadLyrics）不能省：跳过调用的同时，
 * 必须保证「定时被取消 → 音量复位」「这首歌没歌词 → 清掉上一首的锁屏文案」
 * 这两种收尾动作各执行一次，否则会留下状态残留。
 */
internal fun PlaybackEngine.startPositionTicker() {
    if (positionJob?.isActive == true) return
    positionJob = scope.launch {
        var lastSavedAt = SystemClock.elapsedRealtime()
        var lastBufferedAt = 0L
        var lastStatsAt = 0L
        var bufferedMs = 0L
        var durationKey: String? = null
        var cachedDuration = 0L
        var sleepFadeWasActive = false
        var lastHadLyrics = false
        while (isActive) {
            val c = controller ?: break
            val pos = c.currentPosition.coerceAtLeast(0L)
            // C2 A-B：到 B 则 seek 回 A（媒体时间轴，与变速兼容）
            val abSeek = abLoop.seekIfNeeded(pos)
            if (abSeek != null) {
                runCatching { c.seekTo(abSeek) }
            }
            val playing = c.isPlaying
            // H2：片尾跳过只在**真的在播**时判定。原先无条件调用，加上函数内部的
            // `play()` 兜底，用户在片尾窗口内按暂停会被覆盖并直接切歌起播。
            // 放在 playing 之后还能省掉一次跨进程 isPlaying。
            if (playing) maybeApplyOutroSkip(c, pos)
            val now = SystemClock.elapsedRealtime()

            // 缓冲位置：只给进度条画缓冲段用，2s 一取
            if (now - lastBufferedAt >= BUFFERED_INTERVAL_MS) {
                lastBufferedAt = now
                bufferedMs = c.bufferedPosition.coerceAtLeast(0L)
            }
            // 时长：换轨才重新取；仍是 0 说明还没准备好，下轮继续试
            val mediaId = c.currentMediaItem?.mediaId
            if (mediaId != durationKey || cachedDuration <= 0L) {
                durationKey = mediaId
                cachedDuration = c.duration
            }
            val duration = if (cachedDuration > 0) {
                cachedDuration
            } else {
                _player.value.current?.durationMs ?: 0L
            }

            _progress.value = PlaybackProgress(pos, duration, bufferedMs)

            // 后台预取（v1.1.46 / A11）：默认关（prefs.onlineCachePrefetch）；
            // 开时仍要缓冲领先 20 秒（或已暂停）才动手，每 3 秒最多规划一次。
            // 之所以放在这条 ticker 里：这里刚好有最新 position / buffered / isPlaying，
            // 不必再开一条计时器。预取失败一律静默，不影响播放。
            if (now - lastPrefetchPlanAt >= CachePrefetchPolicy.PLAN_INTERVAL_MS) {
                lastPrefetchPlanAt = now

                // 边播边存（默认关）：播放中只在缓存已完整时做纯磁盘复制；
                // 开关关掉时取消在途补齐，不让后台继续吃带宽。
                val saveDir = prefs.onlineSaveDirectoryUri
                val saveEnabled = OnlineSongSaver.enabled(app, saveDir)
                if (!saveEnabled && lastSaveEnabled) {
                    runCatching { OnlineSongSaver.cancelAll() }
                }
                lastSaveEnabled = saveEnabled
                if (saveEnabled) {
                    savableSongOf(c)?.let { current ->
                        if (OnlineSongSaver.isCacheComplete(app, current)) {
                            runCatching {
                                OnlineSongSaver.enqueue(
                                    app,
                                    current,
                                    saveDir,
                                    completeCache = false,
                                    lyrics = rawLyrics,
                                )
                            }
                        }
                    }
                }

                if (!prefs.onlineCachePrefetch) {
                    // 关预取时停掉可能还在跑的任务，避免设置关掉后仍占带宽
                    runCatching { CachePrefetcher.cancel() }
                } else if (!ParallelDownloadRegistry.isActive() &&
                    CachePrefetchPolicy.shouldStart(
                        playing,
                        bufferedMs - pos,
                        // 缺口指播放位置往前还不够 20 秒，不是「整首歌还没下完」。
                        // 缓冲窗口最多 120 秒，用文件结尾判断会让后面两首永远等不到预取。
                        currentTailOpen = duration > 0L &&
                            bufferedMs + 1_000L < duration &&
                            bufferedMs - pos < CachePrefetchPolicy.MIN_AHEAD_MS,
                    )
                ) {
                    runCatching {
                        CachePrefetcher.plan(
                            app,
                            current = currentRemoteSong(c),
                            upcoming = upcomingSongs(c),
                            paused = !playing,
                        )
                    }
                }
            }

            // 15 秒一存（原 5 秒）：断点续播不需要秒级精度，而这是播放全程唯一
            // 一条持续写入 —— 每小时从 720 次降到 240 次 WAL 提交。
            // 切歌 / 暂停 / 进程收尾另有落盘，不会因此丢掉整首的进度。
            if (pos > 0 && now - lastSavedAt >= POSITION_SAVE_INTERVAL_MS) {
                lastSavedAt = now
                val id = mediaId?.let { TrackFragment.parse(it.removePrefix("aliyun:")) }
                scope.launch {
                    withContext(Dispatchers.IO) {
                        runCatchingCancellable { store.updatePosition(pos, System.currentTimeMillis()) }
                        if (id != null && duration > 0L) {
                            runCatching { aliyunTracks.rememberDuration(id.first, id.second, duration) }
                        }
                    }
                }
            }

            // 收听统计按时间差累加，1s 一记总量不变，省掉每轮的比对与累加
            if (now - lastStatsAt >= STATS_INTERVAL_MS) {
                lastStatsAt = now
                stats.accumulateListening(mediaId, playing)
            }
            // 睡眠定时淡出：只有定时真的在跑才每轮拉音量（一次 binder 调用）；
            // 定时结束/被取消后再补最后一轮，把音量复位回 1f。
            val remaining = SleepTimer.remainingMs.value
            if (remaining > 0L || sleepFadeWasActive) {
                applySleepFade(remaining)
                sleepFadeWasActive = remaining > 0L
            }
            // 悬浮歌词：与进度同频驱动，去重在 LyricOverlayBridge 内部按内容比对完成。
            // 转发逻辑抽到 OverlayTickHelper，开关关闭时直接跳过。
            if (prefs.lyricOverlay) {
                OverlayTickHelper.publishLyric(pos, playing, _player.value, _overlay.value.wordByWord)
                // 逐字：把本次已读到的 pos 与本地时间戳推到独立时钟（零额外 binder）。
                // 仅在开关打开时推，省掉关着时的一条 StateFlow 更新。
                // 必须与 OverlayContentResolver 同一口径：它用 pos + 用户歌词偏移选行，
                // 字级时间也在同一坐标系里，否则用户调偏移后「行对了、字错位」。
                if (prefs.wordByWord) {
                    com.luckylearning.windtone.overlay.LyricOverlayBus.publishWordClock(
                        progressMs = pos + _player.value.lyricOffsetMs,
                        playing = playing,
                        atRealtimeMs = now,
                    )
                }
            }
            // H4：通知栏 / 锁屏 SYNOPSIS（与悬浮窗同源时间轴；不依赖悬浮窗开关）
            // 发布侧按「文案 + 句内时间窗」去重：同句不 replaceMediaItem，也不反复跑 resolver。
            // 没歌词时只在「上一首还有」的那一轮跑一次，把残留文案清掉。
            val hasLyrics = _player.value.lyrics.lines.isNotEmpty()
            if (hasLyrics || lastHadLyrics) {
                // btCarTitle = 车载蓝牙歌词（实验）：同一支发布器顺带改写 AVRCP 的 title。
                // 优先走进程内 ExoPlayer（保留 localConfiguration，不跨 Binder 重跑 resolve）。
                val targetPlayer: Player = PlayerHandle.player ?: c
                runCatching { LockScreenLyricPublisher.publish(targetPlayer, _player.value, pos, prefs.btCarLyric) }
                lastHadLyrics = hasLyrics
            }
            // 顺便看一眼服务还在不在（进程被 ROM 杀掉的情况）——带 30 秒节流，
            // 正常情况下就是读一个 volatile boolean。决策抽到 OverlayTickHelper。
            if (OverlayTickHelper.shouldReviveOverlay(
                    prefs.lyricOverlay, LyricOverlayService.serviceAlive,
                    lastOverlayReviveAt, now, OVERLAY_REVIVE_INTERVAL_MS,
                )
            ) {
                lastOverlayReviveAt = now
                LyricOverlayBridge.sync(app, true)
            }

            if (!playing && !appForeground) break
            // 播放中 500ms、暂停 2s；暂停那一路只在后台等自愈，前台暂停基本不动
            delay(if (playing) TICK_PLAYING_MS else TICK_PAUSED_MS)
        }
    }
}


    internal const val TAG = "PlaybackEngine"

    /** 同一条在线曲补链失败到第几次就放弃重试（转成正常失败提示） */
    internal const val MAX_ONLINE_FILL_ATTEMPTS = 3

    /**
     * 悬浮窗服务被系统杀掉后的重建节流间隔。
     *
     * 有节流才敢在 ticker 里无脑调用：ROM 若持续拒绝挂窗（比如授权被悄悄撤销），
     * 没有节流会退化成「每 200ms 尝试启动一次前台服务」的灾难。
     */
    internal const val OVERLAY_REVIVE_INTERVAL_MS = 30_000L

    /** 睡眠定时到点前的渐弱时长：10 秒内线性降为 0（文档承诺的「淡出渐弱」） */
    internal const val SLEEP_FADE_MS = 10_000L

    /** 播放位置落盘间隔 */
    internal const val POSITION_SAVE_INTERVAL_MS = 15_000L

    /**
     * 进度轮询主频（v1.2.40）。
     *
     * 原来是 200ms。降频依据：进度条走完一首 5 分钟的歌要 600 轮（500ms）
     * 而不是 1500 轮（200ms），每一轮的宽度仍只有全长的 1/600 —— 在 1920px
     * 宽的车机屏上就是 3px，人眼分辨不出，但每秒少掉 3 次跨进程调用和
     * 3 次整页重组。歌词行推进同样够用：行间最短间隔远大于 500ms。
     */
    internal const val TICK_PLAYING_MS = 500L

    /** 暂停后的轮询间隔：只在后台等自愈，前台暂停时进度不动，没必要勤快 */
    internal const val TICK_PAUSED_MS = 2_000L

    /** 缓冲位置的重取间隔：只用来画缓冲条 */
    internal const val BUFFERED_INTERVAL_MS = 2_000L

    /** 收听统计的累加间隔：内部按时间差累加，降频不改变总量 */
    internal const val STATS_INTERVAL_MS = 1_000L
