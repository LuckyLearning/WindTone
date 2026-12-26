package com.luckylearning.windtone.voice

import com.luckylearning.windtone.MusicApp
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.online.BuiltInSearch
import com.luckylearning.windtone.data.online.OnlineLibrary
import com.luckylearning.windtone.data.online.script.LxSourceManager
import com.luckylearning.windtone.data.online.source.OnlineSourceRegistry
import com.luckylearning.windtone.data.online.source.OnlineTrack

/**
 * 语音点歌的在线兜底：本地曲库没有命中时，用内置多源搜索找在线歌曲并入库起播。
 *
 * 为什么放独立对象：
 *  - [BydVoiceExecutor] 是纯 Kotlin / 泛型，避免在它里面直接依赖 Android 与网络；
 *    这里承担「在线搜索 → 排序去重 → 入库（拿到曲库 id）→ 交给播放器」的 Android 侧适配。
 *  - 搜索本身复用在线页的 [BuiltInSearch]（五家平台并发、不依赖音源脚本），
 *    取直链仍由播放层的 `OnlineResolver` / 音源脚本完成，不另建一条播放链路。
 *
 * 口径：
 *  - 只有本地完全没命中才会走到这里（本地优先，见 [BydVoiceExecutor]）；
 *  - 没导入音源脚本（或没有可播放地址）时直接返回空，由上层弹「未找到」，
 *    不在这里假装成功；
 *  - 搜索请求最多 1 次重试，车机弱网下宁可早点提示也不要一直卡着。
 */
object VoiceOnlineSearch {

    /** 一次语音点歌最多入队多少首在线匹配（避免把全平台几十首同名曲塞满队列） */
    private const val MAX_QUEUE = 12

    /** 每个平台最多取多少条候选（5 个平台 × 15 = 75 条候选，足够选出最佳匹配） */
    private const val SEARCH_LIMIT = 15

    /**
     * 在线搜索并返回已入库的 [Song] 列表（按匹配度从高到低，首个即最佳匹配）。
     * 任何失败都只返回空列表并通过 [log] 记录，不抛异常。
     */
    suspend fun search(
        app: MusicApp,
        keyword: String?,
        artist: String?,
        log: (String) -> Unit = {},
    ): List<Song> {
        val kw = keyword?.trim().orEmpty()
        val ar = artist?.trim().orEmpty()
        if (kw.isEmpty() && ar.isEmpty()) return emptyList()

        val report = runCatching { LxSourceManager.ensureLoaded(app) }
            .onFailure { log("加载音源失败：${it.message ?: it.javaClass.simpleName}") }
            .getOrNull()
        if (OnlineSourceRegistry.isEmpty) {
            log("在线搜索跳过：未导入音源脚本（已加载 ${report?.scripts ?: 0} 个脚本）")
            return emptyList()
        }

        // 酷我/酷狗等对「歌名 歌手」的空格拼接最稳；只有歌手时就直接搜歌手名；
        // 小迪有时把同一个名字同时塞进两个字段，避免搜成「周杰伦 周杰伦」。
        val query = when {
            kw.isEmpty() -> ar
            ar.isEmpty() || VoiceSearch.normalize(kw) == VoiceSearch.normalize(ar) -> kw
            else -> "$kw $ar"
        }
        log("在线搜索：$query")
        val results = runCatching {
            BuiltInSearch.search(query, limit = SEARCH_LIMIT, retries = 1)
        }.onFailure {
            log("在线搜索失败：${it.message ?: it.javaClass.simpleName}")
        }.getOrNull()
        if (results.isNullOrEmpty()) {
            log("在线搜索无返回")
            return emptyList()
        }

        val candidates = results.flatMap { it.tracks }
        if (candidates.isEmpty()) {
            val errors = results.mapNotNull { it.error }.distinct()
            log("在线搜索无结果" + if (errors.isEmpty()) "" else "（${errors.joinToString("；")}）")
            return emptyList()
        }
        val hits = pickCandidates(candidates, keyword, artist).take(MAX_QUEUE)
        if (hits.isEmpty()) {
            log("在线结果没有匹配项（候选 ${candidates.size} 首）")
            return emptyList()
        }
        val songs = runCatching { OnlineLibrary(app).upsertAll(hits) }
            .onFailure { log("在线曲目入库失败：${it.message ?: it.javaClass.simpleName}") }
            .getOrNull()
        if (songs.isNullOrEmpty()) return emptyList()
        log("在线匹配 ${songs.size} 首，首选《${songs.first().title}》")
        return songs
    }

    /**
     * 纯匹配 / 排序 / 去重（可单测）：
     *  - 排序复用 [VoiceSearch.rank] 的「歌手 + 歌名 > 歌名 > 歌手」口径；
     *  - 同一首歌在多个平台重复出现时只保留一首：优先非 VIP（能播），
     *    其次保持平台顺序（[BuiltInSearch.SOURCES]：kw → kg → tx → mg → wy）。
     */
    internal fun pickCandidates(
        candidates: List<OnlineTrack>,
        keyword: String?,
        artist: String?,
    ): List<OnlineTrack> {
        if (candidates.isEmpty()) return emptyList()
        val ranked = VoiceSearch.rank(
            candidates,
            keyword,
            artist,
            OnlineTrack::title,
            OnlineTrack::artist,
        )
        if (ranked.isEmpty()) return emptyList()
        val picked = LinkedHashMap<String, OnlineTrack>()
        for (track in ranked) {
            val key = VoiceSearch.normalize(track.title) + "|" +
                VoiceSearch.normalize(track.artist)
            val existing = picked[key]
            when {
                existing == null -> picked[key] = track
                // 同曲换一个能播的版本（VIP 标记因平台而异）
                existing.vip && !track.vip -> picked[key] = track
            }
        }
        return picked.values.toList()
    }
}
