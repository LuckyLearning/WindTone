package com.luckylearning.windtone.ui

import android.app.Application
import android.net.Uri
import android.os.Process
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.luckylearning.windtone.MusicApp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.AudioInfoCache
import com.luckylearning.windtone.data.AudioInspector
import com.luckylearning.windtone.data.DislikeIdentity
import com.luckylearning.windtone.data.FactPlaylist
import com.luckylearning.windtone.data.FactSubscription
import com.luckylearning.windtone.data.SongFacts
import com.luckylearning.windtone.data.ThemeMode
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import com.luckylearning.windtone.data.online.OnlineLibrary
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.runCatchingCancellable
import com.luckylearning.windtone.lyrics.Lyrics
import com.luckylearning.windtone.overlay.LyricOverlayBus
import com.luckylearning.windtone.playback.CurrentDislikeState
import com.luckylearning.windtone.playback.PlayerActions
import com.luckylearning.windtone.playback.SongDownloader
import com.luckylearning.windtone.state.OverlayUiState
import com.luckylearning.windtone.state.PlaybackProgress
import com.luckylearning.windtone.state.PlayerUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * 播放域 ViewModel：界面与 [com.luckylearning.windtone.playback.PlaybackEngine] 之间的那一层。
 *
 * 它自己不持有播放状态——状态在引擎里（应用级单例，生命周期长于界面）。
 * 动作面用 Kotlin 的 `by` 整块委托出去，所以这里没有四十个转发方法，
 * 只有「引擎之上还需要界面在场」的那点逻辑（目前只有歌词导出）。
 */
class PlayerViewModel(private val app: Application) :
    AndroidViewModel(app),
    PlayerActions by (app as MusicApp).container.playback {

    private val container = (app as MusicApp).container
    private val engine = container.playback
    private val messages = container.messages

    /** 音频技术参数缓存：三页横滑来回翻时不重复解析（含「解析失败」的结论） */
    private val audioInfoCache = AudioInfoCache()

    val player: StateFlow<PlayerUiState> = engine.player

    /**
     * 悬浮窗那一整块的状态（开关 / 行为 / 外观 50 项）。
     *
     * 与 [player] 分开订阅：设置页只关心它，播放页 / 主界面只关心 [player] ——
     * 改一个字号的广播半径从「整棵界面树」缩到「悬浮歌词设置页」。
     */
    val overlay: StateFlow<OverlayUiState> = engine.overlay

    val progress: StateFlow<PlaybackProgress> = engine.progress

    /** 当前歌曲的不喜欢状态（独立流，不随播放进度变化而查询） */
    val dislikeState: StateFlow<CurrentDislikeState> = engine.dislikeState

    /** 点播已标记歌曲时的待确认分支（自动跳过开启时弹出） */
    data class PendingDislikePlay(
        val identity: DislikeIdentity,
        val title: String,
        val queue: List<Song>,
        val startIndex: Int,
    )

    private val _pendingDislikePlay = MutableStateFlow<PendingDislikePlay?>(null)
    val pendingDislikePlay: StateFlow<PendingDislikePlay?> = _pendingDislikePlay.asStateFlow()

    /** 封面主色（动态主题的种子色）；未开启动态主题时为 null */
    val themeSeed: StateFlow<Int?> = engine.themeSeed

    /** 界面明暗模式（跟随系统 / 浅色 / 深色，v1.2.5）：最外层换肤订阅它 */
    val themeMode: StateFlow<ThemeMode> = engine.themeMode

    /** Material You 跟随壁纸取色（Android 12+）：最外层换肤订阅它 */
    val materialYouEnabled: StateFlow<Boolean> = engine.materialYouEnabled

    /** 桌面悬浮窗的运行状态：设置页据此显示「运行中 / 启动失败原因」 */
    val overlayHealth: StateFlow<LyricOverlayBus.Health> = container.playback.overlayHealth

    /**
     * 读取「歌曲信息」页需要的**轻量**派生数据（歌单归属 / 播放统计 / 标签）。
     *
     * 只在信息页可见时调用一次。刻意做成挂起函数而不是状态流：
     * 页内没有「数据实时变化」的诉求，进页拉一次、离页丢弃最简单，
     * 也不会为了一个弹页把三张表全订阅起来。
     *
     * ⚠️ v1.2.57 起**不再包含音频技术参数**：那一步要开 `MediaExtractor`，
     * 无损容器还要解码 3 秒 PCM 判假无损（云盘曲目会触发网络 Range），
     * 是本页最重的一环。现在它单独走 [loadSongAudioInfo]，由界面在轻量数据
     * 落地之后再补 —— 先让页面有内容，重活不许和首帧 / 翻页动画抢资源。
     */
    suspend fun loadSongFacts(song: Song): SongFacts = withContext(Dispatchers.IO) {
        val songId = song.dbId
        val playlists = if (songId > 0L) {
            container.db.playlistDao().playlistsContaining(songId)
                .map { FactPlaylist(it.id, it.name) }
        } else {
            emptyList()
        }
        // 在线曲才可能在订阅歌单里：本地曲的 stableKey 不在 subscription_tracks 中出现
        val subscriptions = if (song.isOnline) {
            container.db.subscriptionDao().subscriptionsContaining(song.stableKey)
                .map { FactSubscription(it.source, it.sheetId, it.name, it.cover) }
        } else {
            emptyList()
        }
        val state = if (songId > 0L) container.db.songStateDao().bySongId(songId) else null
        // 流派 / 年代 / 合辑艺人 / 碟号自 v8 起是 songs 表的列：从数据库构造的 Song 自带，
        // 不需要再从 Prefs 缓存盖回来
        SongFacts(
            playlists = playlists,
            subscriptions = subscriptions,
            playCount = state?.playCount ?: 0,
            lastPlayedAt = state?.lastPlayedAt ?: 0L,
            playedMs = state?.playedMs ?: 0L,
            genre = song.genre,
            year = song.year,
            albumArtist = song.albumArtist,
            discNumber = song.discNumber,
        )
    }

    /**
     * 读取「歌曲信息」页的**重量**派生数据：音频技术参数（容器 / 编码 / 采样率 /
     * 位深 / 码率 / 大小 / 假无损结论）。
     *
     * 两点刻意为之：
     *  1. **低优先级线程**：解析要解 3 秒 PCM 做 FFT，CPU 占用不小；不降优先级的话
     *     在车机（4 核 A55 一类）上会和界面抢核，翻页落位那一下直接掉帧。
     *     同一线程池的其它 IO 任务很多，所以跑完必须把原优先级还回去。
     *  2. **结果进内存缓存**（[AudioInfoCache]）：三页横滑很容易来回翻，
     *     同一首歌不重复解析；`null` 也缓存，避免反复重试注定失败的解析。
     */
    suspend fun loadSongAudioInfo(song: Song): AudioInspector.Info? {
        audioInfoCache.get(song.stableKey)?.let { return it.info }
        val info = withContext(Dispatchers.IO) {
            val tid = Process.myTid()
            val original = runCatching { Process.getThreadPriority(tid) }.getOrDefault(Process.THREAD_PRIORITY_DEFAULT)
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
            try {
                AudioInspector.inspect(app, song)
            } finally {
                // Dispatchers.IO 的线程是复用的：不还回去会连带拖慢后面的数据库 / 文件读写
                runCatching { Process.setThreadPriority(original) }
            }
        }
        audioInfoCache.put(song.stableKey, info)
        return info
    }

    /**
     * 播放页「下载当前歌曲」：把正在听的这一首交给下载任务（v1.3.76，v1.3.77 接入下载管理）。
     *
     * 结果通过 MessageBus 弹提示，界面只管调用。本地曲 / 未配置目录 / 未授权等情况
     * 都给出明确文案，而不是静默无反应；任务开始后可在「下载管理」查看进度。
     */
    fun downloadCurrentSong() {
        val song = engine.player.value.current ?: return
        viewModelScope.launch {
            when (SongDownloader.download(app, song)) {
                SongDownloader.Result.Started -> messages.post("已开始下载：${song.title}")
                SongDownloader.Result.AlreadySaved -> messages.post("这首歌已在下载目录")
                SongDownloader.Result.NotOnline -> messages.post("本地歌曲无需下载")
                SongDownloader.Result.NoDirectory -> messages.post("请先在设置中选择下载目录")
                SongDownloader.Result.NoPermission -> messages.post("下载目录无写入权限，请重新选择")
                SongDownloader.Result.NoWifi -> messages.post("当前不是 Wi-Fi 网络，已暂停下载")
                SongDownloader.Result.NoSource -> messages.post("暂无法解析该歌曲，下载失败")
                SongDownloader.Result.Failed -> messages.post("下载失败，请稍后重试")
            }
        }
    }

    /** 播放页展开 / 再次进入时的歌词兜底：只在当前曲没有歌词时重载一次 */
    fun ensureLyrics() = engine.ensureLyrics()

    /** 搜索歌词选中后立即替换当前歌词（并持久化，下次播放优先使用） */
    override fun applySearchedLyrics(stableKey: String, text: String): Boolean =
        engine.applySearchedLyrics(stableKey, text)

    /** 恢复自动获取的歌词 */
    override fun clearSearchedLyrics(stableKey: String) = engine.clearSearchedLyrics(stableKey)

    /**
     * 评论区要的是源内原始信息（酷狗 hash / QQ topid / 网易 songmid 都只在 raw 里），
     * 曲库里的 Song 只有稳定键，所以必须先从 OnlineTrackStore 取回原条目。
     * 本地曲直接返回 null，界面据此显示「不支持评论」。
     */
    suspend fun onlineTrackOf(song: Song): OnlineTrack? {
        if (song.source != SongSource.ONLINE) return null
        return withContext(Dispatchers.IO) {
            runCatchingCancellable { OnlineLibrary(app).trackOf(song.stableKey) }.getOrNull()
        }
    }

    /** 把当前歌词导出成 LRC 文件（带翻译行的双语歌词会同时导出） */
    fun exportLyrics(target: Uri) {
        viewModelScope.launch {
            val state = engine.player.value
            // 用原始歌词而不是 state.lyrics：后者可能已被「双语歌词」设置裁成单语，
            // 按那种结果导出会把译文永久丢掉（文件一旦写出去就找不回来了）。
            val lyrics = engine.lyricsForExport()
            if (lyrics.isEmpty) {
                messages.post("当前歌曲没有歌词")
                return@launch
            }
            val text = buildExportLrc(lyrics, state.current?.title.orEmpty(), state.current?.artistOrUnknown.orEmpty())
            runCatching {
                app.contentResolver.openOutputStream(target)?.use {
                    it.write(text.toByteArray(Charsets.UTF_8))
                }
                messages.post("歌词已导出为 LRC")
            }.onFailure { messages.post("导出失败：${it.message}") }
        }
    }

    // ---------------------------------------------------------------- 不喜欢（仅当前歌曲可新增标记）

    /** 完整播放页当前歌曲的「不喜欢 / 取消不喜欢」操作；切歌竞态由 UseCase 二次校验拦截。 */
    fun toggleCurrentDisliked() {
        val snapshot = engine.dislikeSkip.snapshotOfCurrent() ?: return
        if (snapshot.identity == null) {
            messages.post(
                AppStrings.s(R.string.dislike_missing_identity).ifEmpty { "缺少歌曲名称或歌手信息，无法标记" },
            )
            return
        }
        val wasDisliked = engine.dislikeState.value.disliked
        viewModelScope.launch {
            if (!container.dislikes.markCurrent(snapshot, !wasDisliked)) return@launch
            if (wasDisliked) {
                messages.post(AppStrings.s(R.string.dislike_unmarked).ifEmpty { "已取消不喜欢" })
            } else {
                val marked = AppStrings.s(R.string.dislike_marked).ifEmpty { "已将当前歌曲标记为不喜欢" }
                val undo = AppStrings.s(R.string.dislike_undo).ifEmpty { "撤销" }
                messages.postWithAction(marked, undo) {
                    viewModelScope.launch { container.dislikes.markCurrent(snapshot, false) }
                }
                // 自动跳过开启且当前仍是目标曲目时立即跳过，否则不打扰已切到的新歌
                if (player.value.skipDisliked &&
                    engine.dislikeSkip.snapshotOfCurrent()?.mediaId == snapshot.mediaId
                ) {
                    engine.dislikeSkip.onCurrentMarked(snapshot.mediaId)
                }
            }
        }
    }

    /**
     * 点播单曲时的不喜欢分支：自动跳过开启且目标已标记，先询问是否「取消不喜欢并播放」。
     * 经管理列表「播放并恢复」调用时已先取消标记，不会命中本分支。
     */
    override fun playQueue(queue: List<Song>, startIndex: Int) {
        val target = queue.getOrNull(startIndex)
        val identity = target?.let { DislikeIdentity.of(it.title, it.artist) }
        if (identity != null && player.value.skipDisliked) {
            // 已命中缓存的直接走同步分支：起播不必先等一次协程调度 + 数据库查询，
            // 切歌单时旧歌能更早停下。未命中才回落到异步查询。
            when (container.dislikes.peekDisliked(identity)) {
                true -> _pendingDislikePlay.value = PendingDislikePlay(identity, target.title, queue, startIndex)
                false -> engine.playQueue(queue, startIndex)
                null -> viewModelScope.launch {
                    if (container.dislikes.isDisliked(identity)) {
                        _pendingDislikePlay.value = PendingDislikePlay(identity, target.title, queue, startIndex)
                    } else {
                        engine.playQueue(queue, startIndex)
                    }
                }
            }
            return
        }
        engine.playQueue(queue, startIndex)
    }

    fun confirmPlayDisliked() {
        val pending = _pendingDislikePlay.value ?: return
        _pendingDislikePlay.value = null
        viewModelScope.launch {
            container.dislikes.unmark(pending.identity)
            engine.playQueue(pending.queue, pending.startIndex)
        }
    }

    fun cancelPendingDislikePlay() {
        _pendingDislikePlay.value = null
    }
}

/**
 * 把歌词拼成可导出的 LRC 文本（带翻译行的双语歌词会把译文作为同时间戳的第二行写出）。
 *
 * 时间戳必须固定 [java.util.Locale.US]：阿拉伯语 / 波斯语等默认语言下 `String.format`
 * 会把 `%02d` 输出成当地数字（٠١٢…），导出的 `.lrc` 时间轴任何解析器都认不出
 * （与 `OnlineSongSaver.lyricsToLrc` 同一口径）。
 */
internal fun buildExportLrc(lyrics: Lyrics, title: String, artist: String): String {
    val sb = StringBuilder()
    sb.append("[ti:").append(title).append("]\n")
    sb.append("[ar:").append(artist).append("]\n")
    if (!lyrics.synced) {
        lyrics.lines.forEach { sb.append(it.text).append('\n') }
        return sb.toString()
    }
    for (line in lyrics.lines) {
        val t = line.timeMs.coerceAtLeast(0L)
        val mm = t / 60_000
        val ss = (t % 60_000) / 1000
        val xx = (t % 1000) / 10
        sb.append(String.format(Locale.US, "[%02d:%02d.%02d]%s", mm, ss, xx, line.text)).append('\n')
        line.translation?.let { tr ->
            sb.append(String.format(Locale.US, "[%02d:%02d.%02d]%s", mm, ss, xx, tr)).append('\n')
        }
    }
    return sb.toString()
}
