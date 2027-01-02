package com.luckylearning.windtone.voice

import com.luckylearning.windtone.data.runCatchingCancellable

/**
 * 车机语音指令执行器（与 Android / 播放器解耦，泛型 + 注入依赖，便于单测）。
 *
 * 职责：
 *  - 按 [VoiceCommand.type] 调用 [BydVoiceActions]（生产环境适配到 [PlaybackEngine]）；
 *  - 点歌时先用 [VoiceSearch] 在**本地曲库**排序命中并起播；
 *    本地完全没有命中且注入的 [onlineSearch] 可用时，再查在线曲库（本地优先）；
 *  - 同一句点歌指令 2 秒内只执行一次（车机常连发两条相同广播，避免播两遍）；
 *  - 把关键步骤交给 [onLog]，找不到歌时回调 [onNotFound]（生产环境弹一句提示）。
 *
 * 线程：由调用方在单线程（主线程）作用域串行调用；[corpus] / [favorites] / [onlineSearch]
 * 是 suspend，由生产实现切到数据库线程、网络线程或由 Room 自行调度。
 */
interface BydVoiceActions<T> {
    fun playQueue(queue: List<T>, startIndex: Int)
    fun playShuffled(songs: List<T>)
    fun play()
    fun pause()
    fun togglePlay()
    fun next()
    fun previous()
    fun openApp()
}

class BydVoiceExecutor<T>(
    private val actions: BydVoiceActions<T>,
    private val corpus: suspend () -> List<T>,
    private val favorites: suspend () -> List<T>,
    private val titleOf: (T) -> String,
    private val artistOf: (T) -> String,
    /**
     * 本地曲库没命中时的在线兜底：返回已经按匹配度排序好的候选（首个即最佳匹配）。
     * 没接在线能力 / 没导入音源时返回空列表；null 表示不启用在线的场景（如纯单测）。
     */
    private val onlineSearch: (suspend (keyword: String?, artist: String?) -> List<T>)? = null,
    private val now: () -> Long = { System.currentTimeMillis() },
    private val onLog: (String) -> Unit = {},
    private val onNotFound: (String) -> Unit = {},
) {

    private var lastSearchKey: String? = null
    private var lastSearchAt: Long = 0L

    suspend fun execute(command: VoiceCommand) {
        when (command.type) {
            VoiceCommandType.SearchPlay -> searchPlay(command)
            VoiceCommandType.Play -> actions.play()
            VoiceCommandType.Pause -> actions.pause()
            VoiceCommandType.TogglePlay -> actions.togglePlay()
            VoiceCommandType.Next -> actions.next()
            VoiceCommandType.Previous -> actions.previous()
            VoiceCommandType.PlayFavorite -> playFavorite()
            VoiceCommandType.PlayRandom -> playRandom()
            VoiceCommandType.OpenApp -> actions.openApp()
        }
    }

    private suspend fun searchPlay(command: VoiceCommand) {
        val keyword = command.keyword?.trim().orEmpty()
        val artist = command.artist?.trim().orEmpty()
        val name = keyword.ifEmpty { artist }
        if (name.isEmpty()) return

        val key = "${keyword.lowercase()}|${artist.lowercase()}"
        val at = now()
        if (key == lastSearchKey && at - lastSearchAt in 0 until DEDUPE_WINDOW_MS) {
            onLog("2 秒内重复点歌已忽略：$name${if (artist.isEmpty()) "" else " / $artist"}")
            return
        }
        lastSearchKey = key
        lastSearchAt = at

        val songs = corpus()
        val hits = VoiceSearch.rank(songs, keyword, artist, titleOf, artistOf)
        if (hits.isNotEmpty()) {
            val first = titleOf(hits.first())
            onLog("匹配 ${hits.size} 首，起播《$first》")
            actions.playQueue(hits, 0)
            return
        }

        // 本地优先：只有本地一首都没命中才查在线，避免「本地有却去播在线」
        val online = onlineSearch
        if (online != null) {
            onLog("本地未命中：$name${if (artist.isEmpty()) "" else " / $artist"}，尝试在线搜索")
            // runCatchingCancellable：取消必须原样抛出，否则已取消的语音请求还会继续走「未找到」提示
            val onlineHits = runCatchingCancellable {
                online(keyword.ifEmpty { null }, artist.ifEmpty { null })
            }.onFailure {
                onLog("在线搜索异常：${it.message ?: it.javaClass.simpleName}")
            }.getOrDefault(emptyList())
            if (onlineHits.isNotEmpty()) {
                val first = titleOf(onlineHits.first())
                onLog("在线匹配 ${onlineHits.size} 首，起播《$first》")
                actions.playQueue(onlineHits, 0)
                return
            }
        }

        onLog("未找到：$name${if (artist.isEmpty()) "" else " / $artist"}")
        onNotFound(name)
    }

    private suspend fun playFavorite() {
        val list = favorites()
        if (list.isEmpty()) {
            onLog("收藏列表为空")
            onNotFound("我的收藏")
            return
        }
        onLog("播放我的收藏 ${list.size} 首")
        actions.playQueue(list, 0)
    }

    private suspend fun playRandom() {
        val songs = corpus()
        if (songs.isEmpty()) {
            onLog("曲库为空，无法随机播放")
            onNotFound("随机播放")
            return
        }
        onLog("随机播放曲库 ${songs.size} 首")
        actions.playShuffled(songs)
    }

    companion object {
        /** 同一句点歌指令的去重窗口（与车机连发两条广播的间隔经验值一致）。 */
        const val DEDUPE_WINDOW_MS = 2_000L
    }
}
