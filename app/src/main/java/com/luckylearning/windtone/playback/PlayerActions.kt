package com.luckylearning.windtone.playback

import com.luckylearning.windtone.data.PlayerPane
import com.luckylearning.windtone.data.ThemeMode
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.lyrics.Lyrics
import com.luckylearning.windtone.state.PlayMode

/**
 * Playback actions facade for UI / ViewModel (`by` delegation).
 */
interface PlayerActions : OverlayActions {
    fun restoreQueueIfNeeded()

    /** 开机后台起播：不经界面恢复上次队列并直接开播（v1.1.24） */
    fun startPlaybackInBackground()
    fun playQueue(queue: List<Song>, startIndex: Int)

    /**
     * 记下当前队列的来源（供队列弹层显示「来自 · 歌单名」）。
     *
     * 与 [playQueue] 拆开而不是加参数：起播的调用点有二十多处，加一个可选参数
     * 会让所有 `playerVm::playQueue` 方法引用失效，改动面与收益不成比例。
     */
    fun setQueueOrigin(origin: String)

    /** 随机播放一整批歌（先切成「随机 + 列表循环」再起播），见 [PlaybackEngine.playShuffled] */
    fun playShuffled(songs: List<Song>)
    fun togglePlay()

    /** 明确播放（车机语音 `MEDIA_PLAY` / 「继续播放」；空队列时由调度方回退到后台恢复起播） */
    fun play()

    /** 明确暂停（车机语音 `MEDIA_PAUSE`；同时取消焦点 / 静音等待续播） */
    fun pause()
    fun next()
    fun previous()
    fun seekTo(ms: Long)

    /**
     * N2：相对当前位置快进 / 快退（毫秒，可负）。
     * 边界夹到 0～duration，走与 [seekTo] 同一路径。
     */
    fun seekBy(deltaMs: Long)
    fun cyclePlayMode()
    fun playNext(song: Song)

    /**
     * 把一整组歌插到当前曲之后，保持传入顺序（歌单详情「下一首播放」）。
     *
     * 与循环调 [playNext] 不等价：那样每首都插到当前之后，后插的会把先插的顶远，顺序反转。
     */
    fun playNextAll(songs: List<Song>)
    fun enqueue(songs: List<Song>)
    fun refreshQueue()
    fun jumpToQueue(index: Int)
    fun removeQueueItem(index: Int)
    fun moveQueueItem(from: Int, to: Int)
    /** A3：清空播放队列 */
    fun clearQueue()
    /** A4：打乱队列物理顺序（非随机播放模式） */
    fun shuffleQueueOrder()

    // ---- 多播放队列快照（竞品借鉴：Musicolet / Symfonium） ----

    /** 把当前队列（顺序 + 当前曲 + 进度）存成命名快照；同名覆盖 */
    fun saveQueueSnapshot(name: String)

    /** 恢复命名快照：按主键回表（自动跳过已删除的歌）并起播到保存的位置 */
    fun restoreQueueSnapshot(name: String)

    fun deleteQueueSnapshot(name: String)
    fun sleepAfter(minutes: Int)
    fun sleepEndOfSong()

    /** 播完当前专辑（当前曲剩余 + 队列里后续同专辑曲目） */
    fun sleepEndOfAlbum()

    /** 播完当前队列（当前曲剩余 + 队列里当前索引之后全部曲目） */
    fun sleepEndOfQueue()

    /** 再播 N 首后暂停（当前正在播的算第 1 首；N 经 clampSongCount） */
    fun sleepAfterSongs(count: Int)
    fun cancelSleep()

    /** 「打开应用继续上次播放」：冷启动恢复队列后是否自动起播（v1.1.16） */
    fun setAutoResume(enabled: Boolean)

    /** 开机后台起播（默认关） */
    fun setAutoPlayOnBoot(enabled: Boolean)

    /** 队列播完暂停（默认关；列表循环 / 随机走过一轮也停在队尾） */
    fun setQueueEndPause(enabled: Boolean)

    /** 静音时自动暂停（默认关；媒体音量为 0 时自动暂停） */
    fun setMuteAutoPause(enabled: Boolean)

    /** 起播新队列时的默认播放方式；设置页切换后立即应用到当前队列 */
    fun setDefaultPlayMode(mode: PlayMode)
    fun openPlayer()
    fun closePlayer()
    fun setLyricOffset(deltaMs: Int)
    fun resetLyricOffset()
    fun setLyricOffsetAbsolute(offsetMs: Int)
    fun setLyricScale(scale: Float)

    /** 用户在「搜索歌词」里选定的正文；按 stableKey 持久化，下次播放优先使用。返回是否真的应用到当前曲。 */
    fun applySearchedLyrics(stableKey: String, text: String): Boolean

    /** 清掉手动歌词，回到自动获取链路 */
    fun clearSearchedLyrics(stableKey: String)

    /** 点歌词行是否跳转（默认关） */
    fun setLyricTapSeeks(enabled: Boolean)

    /** 车机播放页歌词页是否隐藏右侧旋转封面（默认关；隐藏后歌词占满整行宽度） */
    fun setCarHideVinyl(hidden: Boolean)

    /** 歌词页是否在无操作后自动隐藏（收起顶栏与控制键，触摸立即恢复；默认开） */
    fun setLyricAutoHide(enabled: Boolean)

    /**
     * 双语歌词显示模式：0 中英都显示 / 1 只显示中文 / 2 只显示英文（v1.1.18）。
     * 只影响显示；歌词文件与导出不受影响。
     */

    /** 未经「双语歌词」过滤的原始歌词（导出用：译文要一起写进 LRC） */
    fun lyricsForExport(): Lyrics

    /** 播放页中部停在第几页（信息 / 图片 / 歌词）：落盘，下次进播放页保持 */
    fun setPlayerPane(pane: PlayerPane)
    fun setCarMode(enabled: Boolean)

    /**
     * 界面明暗模式：跟随系统 / 浅色 / 深色（v1.2.5）。
     *
     * 语义是「是否允许越过系统」——选浅色或深色时，即使系统是另一种模式也照用户的选择画。
     * 当前值经 [com.luckylearning.windtone.playback.PlaybackEngine.themeMode] 流式暴露给
     * `MainActivity`，改完当场换肤，不要求重启。
     */
    fun setThemeMode(mode: ThemeMode)
    fun inspectAudio(song: Song)
    fun clearAudioInfo()

    /**
     * 当前在线曲换个音源重播（v1.3.80）：同一首歌去其它平台找可播地址。
     * 本地曲 / 离线曲不走这里，界面只在在线曲显示入口。
     */
    fun switchOnlineSource()

    /**
     * 设置在线音质偏好（`""` = 最高可用），并立刻按新档位重载当前在线曲。
     * 取不到新档位时继续播原链接，并提示失败，不中断播放。
     */
    fun setOnlineQuality(qualityId: String)

    /**
     * 切换某平台音源脚本后重载当前在线曲：按当前音质偏好重新取址并原地替换，
     * 保持进度与播放状态；取不到时继续播原链接，不打断播放。
     */
    fun reloadOnlineSource()

    /** 「刚听过」区点歌：马上播放这一首（尽量复用队列里的位置，否则插到当前曲之后切过去） */
    fun replayRecent(song: Song)

    /** 播放时自动跳过不喜欢的歌曲（默认开；关闭后仍保留标记） */
    fun setSkipDisliked(enabled: Boolean)

    /** 打开应用默认进入播放页（默认关；下次冷启动生效） */
    fun setOpenPlayerOnLaunch(enabled: Boolean)

    /** 播放页默认进入歌词页（默认关；打开时当前页若不在歌词页则立即切过去） */
    fun setDefaultLyricsPane(enabled: Boolean)
}
