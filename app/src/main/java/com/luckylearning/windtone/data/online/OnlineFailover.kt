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

    // 归一化与分词的正则只编译一次。原实现每次调用都 `Regex(...)` 新建：
    // 换源是「播放失败 → 立刻找替代」的用户等待路径，几十个候选会触发上百次重复编译。
    private val BRACKET_SUBTITLE = Regex("[\\(（\\[【].*?[\\)）\\]】]")
    private val PUNCT_SPACE = Regex("[\\s\\p{Punct}·、，,。.!！?？'\"“”‘’~～-]")
    private val ARTIST_SEPARATOR = Regex("[、,/&;；\\s]+")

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
            val resolved = OnlineResolver.resolve(track, preferred) ?: continue
            // 换源结果也要进源内档案：后续队列恢复 / 重播按稳定键还能取到 raw。
            // 只在**解析成功**后才落盘：每 put 一次都会整份重写 online_tracks.json
            // （上千首时数 MB），给一个根本取不到直链的候选写 raw 只有成本没有收益。
            runCatching { store.put(track) }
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
        // 归一化（两次正则替换）与歌手切分都是正则运算。原实现把 titleScore / tokens
        // 写在 filter 与 compareBy 的 lambda 里：每个候选只进一次 filter，但排序比较器
        // 每次比较都会重新触发，n 个候选约 n·log n 次。这里每个候选只算一次，
        // 排序退化成纯数值比较 —— 换源是用户点下播放后的阻塞路径，省掉的正是这条路上的 CPU。
        val ranked = ArrayList<Ranked>(candidates.size)
        for (c in candidates) {
            if (c.stableKey == excludeKey || c.vip) continue
            val score = titleScore(c.title, normTitle)
            if (score <= 0) continue
            val candidateTokens = tokens(c.artist)
            if (artistTokens.isNotEmpty() && candidateTokens.none { t ->
                    t in artistTokens || artistTokens.any { a -> a.contains(t) || t.contains(a) }
                }
            ) {
                continue
            }
            ranked += Ranked(
                track = c,
                score = score,
                artistHits = candidateTokens.count { t -> t in artistTokens },
                otherPlatform = if (c.sourceId != excludePlatform) 1 else 0,
                // 时长越接近原曲越可能是同一版本；没有时长信息的排最后
                durationDelta = when {
                    durationMs <= 0L -> 0L
                    c.durationMs <= 0L -> Long.MAX_VALUE
                    else -> kotlin.math.abs(c.durationMs - durationMs)
                },
            )
        }
        ranked.sortWith(
            compareByDescending<Ranked> { it.score }
                .thenByDescending { it.artistHits }
                .thenByDescending { it.otherPlatform }
                .thenBy { it.durationDelta },
        )
        // distinctBy 放在排序之后：同一稳定键只留排名最高的那条
        val seen = HashSet<String>(ranked.size)
        val out = ArrayList<OnlineTrack>(ranked.size)
        for (r in ranked) if (seen.add(r.track.stableKey)) out += r.track
        return out
    }

    /** 排序用的中间结果：把每个候选的排序键预先算好，避免比较器里重复做正则 */
    private class Ranked(
        val track: OnlineTrack,
        val score: Int,
        val artistHits: Int,
        val otherPlatform: Int,
        val durationDelta: Long,
    )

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
        s = s.replace(BRACKET_SUBTITLE, "")
        s = s.replace(PUNCT_SPACE, "")
        return s
    }

    /** 歌手拆 token：多名歌手用 、 / , & 空格分隔 */
    private fun tokens(raw: String): Set<String> =
        raw.lowercase()
            .split(ARTIST_SEPARATOR)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toSet()
}
