package com.luckylearning.windtone.data.online

import com.luckylearning.windtone.data.online.source.MusicSource
import com.luckylearning.windtone.data.online.source.OnlineSourceRegistry
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.online.source.Quality

/**
 * 在线曲「换源」：当前音源取不到直链 / 直链播放失败时，按同一首歌名 + 歌手
 * 去其它平台找一条能播的版本，并把它的直链记在原曲的稳定键名下。
 *
 * 为什么必须存在：此前一首在线歌在某一家没版权 / 接口挂了，播放失败后只剩
 * 「自动跳下一首」—— 用户点的明明是这首，实际听到的是下一首。同一首歌在五家
 * 平台基本都有，换一家就能播。
 *
 * 身份保持**原曲不变**（稳定键、收藏、歌单顺序、歌词偏移都不用动），只把
 * `OnlineUrlMemo` 里原键对应的直链换成换源拿到的地址。
 */
object OnlineFailover {

    /** 换源尝试的候选上限：再多就是几轮 8 秒超时，用户会觉得卡死 */
    const val MAX_CANDIDATES = 3

    data class Hit(
        val track: OnlineTrack,
        val resolved: ResolvedUrl,
    )

    /**
     * 给一首取不到直链的在线曲找可播的备选版本。
     *
     * @param excludeKey 原曲稳定键（不能把原曲自己当备选）
     * @param title      原曲歌名
     * @param artist     原曲歌手（空串时只按歌名匹配）
     * @param sourceId   原曲平台（排序时排到最后，优先换一家）
     */
    suspend fun findPlayable(
        store: OnlineTrackStore,
        excludeKey: String,
        title: String,
        artist: String,
        sourceId: String,
        preferred: Quality?,
        durationMs: Long = 0L,
        maxCandidates: Int = MAX_CANDIDATES,
    ): Hit? {
        val q = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (q.isBlank()) return null
        val available = OnlineSourceRegistry.platformIds.filter { it in BuiltInSearch.SOURCES }
        if (available.isEmpty()) return null
        val results = runCatching { BuiltInSearch.search(q, sources = available, limit = 10) }.getOrNull()
            ?: return null
        val candidates = rankCandidates(
            candidates = results.flatMap { it.tracks },
            title = title,
            artist = artist,
            excludeKey = excludeKey,
            excludePlatform = sourceId,
            durationMs = durationMs,
        )
        for (track in candidates.take(maxCandidates.coerceAtLeast(1))) {
            // 换源结果也要进源内档案：后续队列恢复 / 重播按稳定键还能取到 raw
            runCatching { store.put(track) }
            val resolved = OnlineResolver.resolve(track, preferred) ?: continue
            return Hit(track, resolved)
        }
        return null
    }

    /**
     * 候选排序（纯函数，可单测）。
     *
     * 规则：
     *  - 排除原曲自身、需会员（vip）的条目；
     *  - 歌名归一后必须相等（或短名被包含且长度足够）；歌手非空时必须与候选有交集；
     *  - 其它平台优先于同平台换 id；时长越接近越优先。
     */
    internal fun rankCandidates(
        candidates: List<OnlineTrack>,
        title: String,
        artist: String,
        excludeKey: String,
        excludePlatform: String,
        durationMs: Long = 0L,
    ): List<OnlineTrack> {
        val normTitle = normalize(title)
        if (normTitle.isBlank()) return emptyList()
        val artistTokens = tokens(artist)
        return candidates
            .asSequence()
            .filter { it.stableKey != excludeKey && !it.vip }
            .filter { titleScore(it.title, normTitle) > 0 }
            .filter { artistTokens.isEmpty() || tokens(it.artist).any { t -> t in artistTokens || artistTokens.any { a -> a.contains(t) || t.contains(a) } } }
            .sortedWith(
                compareByDescending<OnlineTrack> { titleScore(it.title, normTitle) }
                    .thenByDescending { tokens(it.artist).count { t -> t in artistTokens } }
                    .thenByDescending { if (it.sourceId != excludePlatform) 1 else 0 }
                    .thenBy {
                        // 时长越接近原曲越可能是同一版本；没有时长信息的排最后
                        when {
                            durationMs <= 0L -> 0L
                            it.durationMs <= 0L -> Long.MAX_VALUE
                            else -> kotlin.math.abs(it.durationMs - durationMs)
                        }
                    }
            )
            .distinctBy { it.stableKey }
            .toList()
    }

    private fun titleScore(candidate: String, normTitle: String): Int {
        val n = normalize(candidate)
        if (n.isBlank()) return 0
        if (n == normTitle) return 3
        if (normTitle.length >= 2 && n.contains(normTitle)) return 2
        if (n.length >= 2 && normTitle.contains(n)) return 1
        return 0
    }

    /** 归一：去空白、标点、全半角括号内容与常见版本后缀，转小写 */
    internal fun normalize(raw: String): String {
        var s = raw.lowercase()
        // 去掉括号类副标题：（Live）/ (伴奏) / [DJ版] 等不参与「是不是同一首」的判断
        s = s.replace(Regex("[\\(（\\[【].*?[\\)）\\]】]"), "")
        s = s.replace(Regex("[\\s\\p{Punct}·、，,。.!！?？'\"“”‘’~～-]"), "")
        return s
    }

    /** 歌手拆 token：多名歌手用 、 / , & 空格分隔 */
    private fun tokens(raw: String): Set<String> =
        raw.lowercase()
            .split(Regex("[、,/&;；\\s]+"))
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toSet()
}
