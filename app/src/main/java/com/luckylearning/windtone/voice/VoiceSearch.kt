package com.luckylearning.windtone.voice

/**
 * 语音点歌的本地曲库匹配与排序（纯函数，泛型便于单测）。
 *
 * 车机下发的点歌指令通常把「歌名」和「歌手」分在两个字段里（如小迪的
 * `EXTRA_KEYWORDS_SEARCH=稻香` + `EXTRA_ARTIST_SEARCH=周杰伦`），但不同车型 / 版本
 * 也会整句塞进一个关键词（「播放周杰伦的稻香」）。本对象同时处理三种输入：
 *
 *  - 歌名 + 歌手分开：两个都命中的歌排最前，避免点到翻唱；
 *  - 只给歌手：返回该歌手在曲库里的全部歌曲；
 *  - 整句关键词：先剥掉口语前缀（[BydVoiceProtocol.cleanKeyword] 已完成），
 *    再尝试按「X的Y」拆成歌手 + 歌名。
 *
 * 排序是稳定排序：同分的歌保持原曲库顺序，本函数不改变传入列表。
 */
object VoiceSearch {

    private val ARTIST_SEPARATORS = charArrayOf('/', '、', ',', '，', '&', ';', '；', '|', ' ')
    private val WHITESPACE = Regex("\\s+")

    /** 归一化：小写、去空白、去常见中英文标点，避免「周杰伦 稻香」/「《稻香》」匹配不上。 */
    fun normalize(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val out = StringBuilder(raw.length)
        for (ch in raw.trim().lowercase()) {
            if (ch.isWhitespace() || ch == '\u3000') continue
            if (ch in "，。,.!！?？、；;:：\"'“”‘’「」『』《》()（）[]【】") continue
            out.append(ch)
        }
        return out.toString()
    }

    /**
     * 在 [items] 中按 [keyword] 与 [artist] 搜索并排序返回全部命中项。
     *
     * 入参 [titleOf] / [artistOf] 把业务对象投影成文本，调用方传 `Song::title` 等；
     * 这样本函数不依赖 Android 的 `Song`（其持有 `Uri`），可在纯 JVM 单测里覆盖。
     */
    fun <T> rank(
        items: List<T>,
        keyword: String?,
        artist: String?,
        titleOf: (T) -> String,
        artistOf: (T) -> String,
    ): List<T> {
        if (items.isEmpty()) return emptyList()
        val kw = normalize(keyword)
        var ar = normalize(artist)
        if (kw.isEmpty() && ar.isEmpty()) return emptyList()
        if (kw.isEmpty()) {
            val byArtist = rankByArtist(items, ar, artistOf)
            if (byArtist.isNotEmpty()) return byArtist
            // 歌手字段在曲库里完全没有命中（标签缺失/别名）：退回当普通关键词找一次
            return rank(items, artist, null, titleOf, artistOf)
        }
        // 小迪有时把同一个歌手名同时填进关键词与歌手字段
        if (ar.isNotEmpty() && kw == ar) ar = ""

        // 关键词里用空格隔开歌手与歌名（「周杰伦 稻香」 / 「稻香 周杰伦」）：
        // 逐个 token 当歌手、其余当歌名试一次，命中即按双条件排序返回
        if (ar.isEmpty()) {
            val tokens = keyword.orEmpty().trim().split(WHITESPACE).filter { it.isNotEmpty() }
            if (tokens.size >= 2) {
                for (i in tokens.indices) {
                    val candArtist = tokens[i]
                    val candTitle = tokens.filterIndexed { idx, _ -> idx != i }.joinToString("")
                    val split = rankCore(items, normalize(candTitle), normalize(candArtist), titleOf, artistOf)
                    if (split.isNotEmpty()) return split
                }
            }
        }

        if (ar.isEmpty() && kw.contains('的')) {
            // 先尝试「歌手 + 的 + 歌名」拆分；拆不准（纯歌名里带“的”，如《夜的第七章》）再走直接匹配
            for ((splitArtist, splitTitle) in splitByDe(kw)) {
                val split = rankCore(items, splitTitle, splitArtist, titleOf, artistOf)
                if (split.isNotEmpty()) return split
            }
        }
        return rankCore(items, kw, ar, titleOf, artistOf)
    }

    private fun <T> rankByArtist(items: List<T>, artistQuery: String, artistOf: (T) -> String): List<T> {
        return items.mapNotNull { item ->
            val s = artistScore(artistOf(item), artistQuery)
            if (s > 0) item to s else null
        }.sortedByDescending { it.second }.map { it.first }
    }

    private fun <T> rankCore(
        items: List<T>,
        kw: String,
        ar: String,
        titleOf: (T) -> String,
        artistOf: (T) -> String,
    ): List<T> {
        if (kw.isEmpty() && ar.isEmpty()) return emptyList()
        if (kw.isEmpty()) return rankByArtist(items, ar, artistOf)
        val scored = ArrayList<Pair<T, Int>>()
        for (item in items) {
            val ts = titleScore(titleOf(item), kw)
            val ars = if (ar.isEmpty()) 0 else artistScore(artistOf(item), ar)
            when {
                // 歌名 + 歌手都命中：最高优先级，避免播成同名的翻唱
                ts > 0 && ar.isNotEmpty() && ars > 0 -> scored += item to (1000 + ts * 10 + ars)
                // 歌名命中、歌手没对上：降权保留（曲库的歌手标签可能缺失 / 是合辑写法）
                ts > 0 && ar.isNotEmpty() -> scored += item to (ts * 10 + ars)
                // 没给歌手时，关键词本身可能就是歌手名（「播放周杰伦」）
                ts > 0 -> scored += item to (ts * 10)
                ar.isEmpty() -> {
                    val byArtist = artistScore(artistOf(item), kw)
                    if (byArtist > 0) scored += item to byArtist
                }
                else -> {
                    // 关键词与歌手字段都指向歌手名（或关键词是别名）：两者都命中才收
                    val asKeywordArtist = artistScore(artistOf(item), kw)
                    if (asKeywordArtist > 0 && ars > 0) scored += item to (500 + asKeywordArtist + ars)
                }
            }
        }
        return scored.sortedByDescending { it.second }.map { it.first }
    }

    /** 歌名匹配分：完全相等 > 前缀 > 包含；空串 / 无关为 0。 */
    private fun titleScore(title: String, query: String): Int {
        val t = normalize(title)
        if (t.isEmpty() || query.isEmpty()) return 0
        return when {
            t == query -> 100
            t.startsWith(query) -> 85
            t.contains(query) -> 70
            else -> 0
        }
    }

    /** 歌手匹配分：支持「周杰伦、费玉清」这类多歌手标签按分隔符拆分比较。 */
    private fun artistScore(artist: String, query: String): Int {
        val a = normalize(artist)
        if (a.isEmpty() || query.isEmpty()) return 0
        if (a == query) return 40
        val parts = a.split(*ARTIST_SEPARATORS).filter { it.isNotEmpty() }
        return when {
            parts.any { it == query } -> 36
            a.contains(query) || parts.any { it.contains(query) } -> 30
            query.contains(a) && a.length >= 2 -> 12
            else -> 0
        }
    }

    /** 把「周杰伦的稻香」拆成 (歌手=周杰伦, 歌名=稻香)；多个「的」时逐个位置尝试。 */
    private fun splitByDe(keyword: String): List<Pair<String, String>> {
        val result = ArrayList<Pair<String, String>>()
        var idx = keyword.indexOf('的')
        while (idx >= 0) {
            val left = keyword.substring(0, idx).trim()
            val right = keyword.substring(idx + 1).trim()
            if (left.isNotEmpty() && right.isNotEmpty()) result += left to right
            idx = keyword.indexOf('的', idx + 1)
        }
        return result
    }
}
