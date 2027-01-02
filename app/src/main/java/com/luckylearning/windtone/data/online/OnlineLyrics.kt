package com.luckylearning.windtone.data.online

import com.luckylearning.windtone.data.runCatchingCancellable
import android.content.Context
import android.util.Log
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.data.SettingsDefaults
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.online.script.readBodyCapped
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.lyrics.LrcParser
import com.luckylearning.windtone.lyrics.Lyrics
import com.luckylearning.windtone.lyrics.LyricSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder

/**
 * 在线歌词：按音源分派到各家接口，统一产出 [Lyrics]。
 *
 * ## 为什么歌词由客户端取，而不是脚本
 * 洛雪 v2 自定义源的 `actions` 只有 `musicUrl`（实测 fish v1.9.0 五源全如此，见规划 §2.2.1），
 * 脚本**根本没有** `lyric` 动作。所以歌词必须和搜索一样由宿主内置实现 —— 这是「A 路线」的
 * 必然结果，也是它的好处：**脚本挂掉，歌词仍然能取**（脚本只负责直链）。
 *
 * ## 四家实现（2026-11-24 全部实测通过）
 *
 * | 源 | 接口 | 返回形态 |
 * |---|---|---|
 * | kw | `m.kuwo.cn/newh5/singles/songinfoandlrc?musicId=` | JSON `data.lrclist[]`，time 是**秒** |
 * | kg | `lyrics.kugou.com/search` → `/download?fmt=lrc` | `content` 为 base64 LRC |
 * | tx | `c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg` | JSON `lyric`（HTML 实体转义） |
 * | mg | 搜索结果里的 `lrcUrl` | 明文 LRC |
 *
 * 洛雪 kw 的活跃实现走 `mlyric.kuwo.cn/mobi.s` 并自行解密（`kw/util.js` 的 decodeLyric），
 * 这里改走新版的 JSON 接口：**明文、无加密、字段稳定**，省掉一整套解密链路。
 * 代价是它同时返回翻译行（同 time 多行），[kwLines] 已按洛雪的 `sortLrcArr` 语义
 * 取「同 time 的后者为主行、前者降为翻译」，不会出现两行同时高亮。
 *
 * ## 不做的事
 * - 不做字级（逐字）时间轴：全应用歌词精度只有逐行（红线 5），在线歌不破例。
 * - 不做歌词搜索/手选：取不到就是无歌词，交给播放页的「无歌词」态。
 */
object OnlineLyrics {

    private const val TAG = "OnlineLyrics"

    /** 单次取词上限。歌词属于「有更好、没有也能播」，不值得让用户等 */
    private const val TIMEOUT_MS = 6_000L
    /** 脚本取词的独立预算：脚本是可选路径，不能挤掉内置接口 */
    private const val SCRIPT_TIMEOUT_MS = 1_500L
    /** 首次落空后的快速重试间隔 */
    private const val RETRY_DELAY_MS = 400L
    /** 刚入库时另一个 store 实例可能还没看到文件落盘 */
    private const val TRACK_RECHECK_MS = 180L

    /** 内存缓存条目数。切歌来回切是常态，8 条足够覆盖一轮；只缓存**成功**结果 */
    private const val CACHE_SIZE = 8

    private val cache = object : LinkedHashMap<String, Lyrics>(CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Lyrics>) =
            size > CACHE_SIZE
    }

    private val client = OnlineHttp.client(connectSeconds = 6, readSeconds = 8, callSeconds = 10)

    /**
     * 取一首在线歌的歌词。非在线歌一律返回 null（由 [com.luckylearning.windtone.data.LyricsLoader]
     * 走原有的侧车 / 内嵌链路）。
     *
     * 取词顺序对齐「歌词默认获取平台」设置：脚本 lyric → 默认平台（跨平台按歌名 + 歌手检索后取词）
     * → 歌曲所属平台。缓存键带上平台，切换默认平台后不会命中旧平台的结果。
     */
    suspend fun fetch(context: Context, song: Song): Lyrics? {
        if (!song.isOnline) return null
        val preferred = runCatching { Prefs(context).lyricFetchSource }
            .getOrDefault(SettingsDefaults.LYRIC_FETCH_SOURCE)
        val cacheKey = song.stableKey + "|" + preferred
        synchronized(cache) { cache[cacheKey] }?.let { return it }

        val track = trackOfWithRetry(context, song.stableKey) ?: return null
        val text = fetchTextWithRetry(track, preferred) ?: return null
        val lyrics = parse(text)
        if (lyrics.lines.isEmpty()) return null

        synchronized(cache) { cache[cacheKey] = lyrics }
        return lyrics
    }

    /**
     * 取源内原始信息。刚入库的那一瞬，另一个 [OnlineTrackStore] 实例可能还没看到
     * 文件落盘 —— 一次 180ms 的复查比把「暂时没有」当成「永远没有」便宜得多。
     */
    private suspend fun trackOfWithRetry(context: Context, key: String): OnlineTrack? {
        runCatchingCancellable { OnlineLibrary(context).trackOf(key) }.getOrNull()?.let { return it }
        delay(TRACK_RECHECK_MS)
        return runCatchingCancellable { OnlineLibrary(context).trackOf(key) }.getOrNull()
    }

    /**
     * 取词并做一次快速重试。
     *
     * 首次进入 / 切歌时冷启动的 DNS、TLS、脚本加载都可能让第一次落空；
     * 旧实现只取一次，于是 UI 停在「无歌词」，直到用户切走再切回。
     * 成功结果仍会进 [cache]，重试不会把失败也缓存住。
     */
    private suspend fun fetchTextWithRetry(track: OnlineTrack, preferred: String?): String? {
        withTimeoutOrNull(TIMEOUT_MS) {
            runCatchingCancellable { fetchText(track, preferred) }.getOrNull()
        }?.takeIf { it.isNotBlank() }?.let { return it }
        delay(RETRY_DELAY_MS)
        return withTimeoutOrNull(TIMEOUT_MS) {
            runCatchingCancellable { fetchText(track, preferred) }.getOrNull()
        }?.takeIf { it.isNotBlank() }
    }

    /**
     * 给「搜索歌词」用：按任意搜索结果取歌词正文，不要求这首歌已经在曲库里。
     *
     * 候选本身就是用户从某个平台挑的，所以只走该候选自己的平台，不再跨平台替换。
     * 失败/超时返回 null，由界面提示换一个候选。
     */
    suspend fun fetchTextFor(track: OnlineTrack): String? = withContext(Dispatchers.IO) {
        fetchTextWithRetry(track, preferred = null)?.takeIf { it.isNotBlank() }
    }


    /**
     * 给本地 / 网盘曲兜底（v1.3.101）：文件侧车、内嵌歌词、本地同名曲都没有时，
     * 按「歌词默认获取平台」联网搜一次，再把命中的候选交给该候选所属平台的歌词接口。
     *
     * 为什么要有这条：此前「歌词默认获取平台」只在 `song.isOnline` 时生效，本地曲走完
     * 文件链路就直接判无歌词；用户设了酷狗后仍显示「暂无歌词」，点手动「搜索歌词」
     * 第一条就能取到 —— 同一套匹配与取词能力，只是自动链路没接上。
     *
     * 匹配口径与跨平台取词一致（[pickBestCandidate]：歌名严格归一化 + 歌手重合校验），
     * 宁可不取也不套错词。平台顺序：默认平台优先，其余平台按 [BuiltInSearch.SOURCES]
     * 顺序兜底；`BuiltInSearch.search` 内部并发搜索，末位平台也能在同一个等待窗口内出结果。
     */
    suspend fun fetchForLocal(context: Context, song: Song): Lyrics = withContext(Dispatchers.IO) {
        if (song.isOnline) return@withContext Lyrics.EMPTY
        val preferred = runCatching { Prefs(context).lyricFetchSource }
            .getOrDefault(SettingsDefaults.LYRIC_FETCH_SOURCE)
        val cacheKey = song.stableKey + "|" + preferred + "|local"
        synchronized(cache) { cache[cacheKey] }?.let { return@withContext it }

        val keyword = searchKeyword(song.title, song.artist)
        if (keyword.isEmpty()) return@withContext Lyrics.EMPTY
        val results = withTimeoutOrNull(TIMEOUT_MS) {
            runCatchingCancellable {
                BuiltInSearch.search(
                    keyword,
                    sources = lyricPlatformOrder(preferred),
                    limit = 5,
                    retries = 1,
                )
            }.getOrNull()
        }.orEmpty()

        for (result in results) {
            val best = pickBestCandidate(song.title, song.artist, result.tracks) ?: continue
            val text = withTimeoutOrNull(TIMEOUT_MS) {
                runCatchingCancellable { fetchFromOwnSource(best) }.getOrNull()
            }?.takeIf { it.isNotBlank() } ?: continue
            val lyrics = parse(text)
            if (lyrics.isEmpty) continue
            synchronized(cache) { cache[cacheKey] = lyrics }
            return@withContext lyrics
        }
        Lyrics.EMPTY
    }

    /** 取词搜索词：歌名 + 歌手，去首尾空白、丢空段。 */
    internal fun searchKeyword(title: String?, artist: String?): String =
        listOf(title.orEmpty(), artist.orEmpty())
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" ")

    /** 歌词平台尝试顺序：默认平台（合法时）排最前，其余按内置源顺序跟随。 */
    internal fun lyricPlatformOrder(preferred: String?): List<String> {
        val head = preferred?.takeIf { it in BuiltInSearch.SOURCES }
        return if (head == null) BuiltInSearch.SOURCES
        else listOf(head) + BuiltInSearch.SOURCES.filter { it != head }
    }

    // ---------------------------------------------------------------- 分派

    /**
     * 取词顺序：**先问脚本，再走内置**。
     *
     * 脚本若声明了 `lyric` 能力（v2 规范允许，虽然 fish 这类只做直链的源没有），
     * 它给的词通常和音源侧最贴（同一版本、同一时间轴）；脚本没声明该能力时
     * [com.luckylearning.windtone.data.online.OnlineResolver.lyric] 立即返回 null，
     * 不产生任何网络请求，所以这条前置检查是零成本的。
     */
    private suspend fun fetchText(track: OnlineTrack, preferred: String?): String? {
        // 脚本只有声明 lyric 能力时才会真执行；给它 1.5s 预算，
        // 慢/卡不能把后面的内置接口一起拖过总超时（首次无词的另一条来路）。
        withTimeoutOrNull(SCRIPT_TIMEOUT_MS) { OnlineResolver.lyric(track) }
            ?.takeIf { it.isNotBlank() }?.let { return it }
        // 默认平台优先：与歌曲所属平台不同时，按歌名 + 歌手在该平台检索一首可靠的匹配曲目再取词；
        // 取不到（没搜到 / 同名不匹配 / 该平台无词）就回退到歌曲所属平台。
        val preferredSource = preferred?.takeIf {
            it != track.sourceId && it in BuiltInSearch.SOURCES
        }
        if (preferredSource != null) {
            fetchFromPlatform(track, preferredSource)?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return fetchFromOwnSource(track)
    }

    /** 在指定平台按歌名 + 歌手检索候选，挑出最可靠的一首再走该平台自己的歌词接口 */
    private suspend fun fetchFromPlatform(track: OnlineTrack, source: String): String? =
        fetchFromPlatform(track.title, track.artist, source)

    private suspend fun fetchFromPlatform(title: String?, artist: String?, source: String): String? {
        val keyword = searchKeyword(title, artist)
        if (keyword.isEmpty()) return null
        val candidates = runCatchingCancellable {
            BuiltInSearch.search(keyword, sources = listOf(source), limit = 5, retries = 1)
        }.getOrNull().orEmpty().flatMap { it.tracks }
        val best = pickBestCandidate(title, artist, candidates) ?: return null
        return fetchFromOwnSource(best)
    }

    /**
     * 跨平台歌词匹配：只接受**歌名对得上**的候选，避免把同名不同歌 / 翻唱版的歌词套上去。
     *
     * 归一化只做「转小写 + 只保留字母数字（含中文）」，忽略空格与标点；
     * 歌名完全相等给最高分；包含关系必须同时有歌手重合才算数（如「晴天 (Live)」vs「晴天」）。
     * 双方都有歌手信息而完全不重合时直接淘汰（不同歌手的同名曲不套词）。
     */
    internal fun pickBestCandidate(track: OnlineTrack, candidates: List<OnlineTrack>): OnlineTrack? =
        pickBestCandidate(track.title, track.artist, candidates)

    internal fun pickBestCandidate(
        title: String?,
        artist: String?,
        candidates: List<OnlineTrack>,
    ): OnlineTrack? {
        if (candidates.isEmpty()) return null
        val wantTitle = normalizeKey(title.orEmpty())
        if (wantTitle.isEmpty()) return null
        val wantArtists = artistsOf(artist.orEmpty())
        return candidates.mapNotNull { c ->
            val candTitle = normalizeKey(c.title)
            if (candTitle.isEmpty()) return@mapNotNull null
            val titleScore = when {
                candTitle == wantTitle -> 30
                candTitle.contains(wantTitle) || wantTitle.contains(candTitle) -> 10
                else -> return@mapNotNull null
            }
            val candArtists = artistsOf(c.artist)
            // 双方都有歌手信息时，必须至少有一位歌手对得上；一方缺失时不强求
            val shared = if (wantArtists.isEmpty() || candArtists.isEmpty()) 0 else {
                wantArtists.count { w -> candArtists.any { it == w || it.contains(w) || w.contains(it) } }
            }
            val mismatch = wantArtists.isNotEmpty() && candArtists.isNotEmpty() && shared == 0
            if (mismatch) return@mapNotNull null
            // 只是包含关系（带 Live / 伴奏等后缀）时，还必须有歌手重合
            if (titleScore < 30 && shared == 0) return@mapNotNull null
            (titleScore + shared) to c
        }.maxByOrNull { it.first }?.second
    }

    private fun normalizeKey(raw: String): String =
        raw.lowercase().filter { it.isLetterOrDigit() }

    private fun artistsOf(raw: String): Set<String> =
        raw.lowercase().split('、', '/', ',', '，', '&', ';', '；', ' ')
            .map { it.filter { ch -> ch.isLetterOrDigit() } }
            .filter { it.isNotEmpty() }
            .toSet()

    /** 只走曲目所属平台自己的歌词接口 */
    private fun fetchFromOwnSource(track: OnlineTrack): String? = when (track.sourceId) {
        "kw" -> getKw(track.songId)
        "kg" -> getKg(track)
        "tx" -> getTx(track.songId)
        "mg" -> getMg(track)
        "wy" -> getWy(track)
        else -> null
    }

    /** 原始文本 → [Lyrics]。纯文本（无时间轴）也算有效，只是不能跟唱 */
    private fun parse(text: String): Lyrics {
        val body = text.trim().removePrefix("\uFEFF")
        if (body.isEmpty()) return Lyrics.EMPTY
        return if (LrcParser.hasTimeline(body)) {
            LrcParser.parse(body, LyricSource.ONLINE)
        } else {
            LrcParser.plainText(body, LyricSource.ONLINE)
        }
    }

    // ---------------------------------------------------------------- 酷我

    /**
     * `lrclist` 的 `time` 是秒（字符串，可带小数），需要自己拼成 LRC。
     * 同一时间出现两行是「原文 + 翻译」，洛雪的做法是：后者留作主行，前者顺延到下一个时间点当翻译。
     * 这里只保留主行 —— 本产品的歌词渲染只吃单行 + 可选 translation，
     * 而酷我这个接口的翻译质量不稳定（经常把版权信息也塞进来），留原文更稳。
     */
    private fun getKw(songId: String): String? {
        val url = "https://m.kuwo.cn/newh5/singles/songinfoandlrc?musicId=${enc(songId)}&httpsStatus=1"
        val body = httpGet(url) ?: return null
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val list = root.optJSONObject("data")?.optJSONArray("lrclist") ?: return null
        val out = StringBuilder()
        val seen = HashSet<String>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val lyric = item.optString("lineLyric")
            if (lyric.isBlank()) continue
            val seconds = item.optString("time").toDoubleOrNull() ?: continue
            val stamp = formatStamp(seconds)
            // 同时间点只留第一行（sortLrcArr 的语义：后行覆盖前行，剩下的是翻译）
            if (!seen.add(stamp)) continue
            out.append(stamp).append(lyric).append('\n')
        }
        return out.toString().takeIf { it.isNotBlank() }
    }

    internal fun formatStamp(seconds: Double): String {
        val total = if (seconds < 0) 0.0 else seconds
        val m = (total / 60).toInt()
        val s = total - m * 60
        // 必须锁 Locale.US：默认区域在阿拉伯语/印地语环境会输出本地数字，
        // LRC 解析器只认 ASCII 数字，整份歌词会一行都定位不到
        return "[%02d:%05.2f]".format(java.util.Locale.US, m, s)
    }

    // ---------------------------------------------------------------- 酷狗

    /**
     * 两段式：`search` 拿候选（id + accesskey），`download` 拿 base64 LRC。
     * 候选可能几十条（同名不同版本），取第一条 —— 排序本身就是按 hash 精确匹配优先的。
     */
    private fun getKg(track: OnlineTrack): String? {
        val hash = runCatching { JSONObject(track.raw).optString("hash") }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: return null
        val keyword = enc(track.title)
        val duration = track.durationMs.takeIf { it > 0 } ?: 0L
        val searchUrl = "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc" +
            "&keyword=$keyword&hash=${enc(hash)}&timelength=$duration&lrctxt=1"
        val body = httpGet(searchUrl, KG_HEADERS) ?: return null
        val cands = runCatching { JSONObject(body).optJSONArray("candidates") }.getOrNull()
            ?: return null
        if (cands.length() == 0) return null
        val cand = cands.optJSONObject(0) ?: return null
        val id = cand.optString("id")
        val accessKey = cand.optString("accesskey")
        if (id.isBlank() || accessKey.isBlank()) return null
        val dlUrl = "https://lyrics.kugou.com/download?ver=1&client=pc" +
            "&id=${enc(id)}&accesskey=${enc(accessKey)}&fmt=lrc&charset=utf8"
        val dl = httpGet(dlUrl, KG_HEADERS) ?: return null
        val content = runCatching { JSONObject(dl).optString("content") }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            String(android.util.Base64.decode(content, android.util.Base64.DEFAULT), Charsets.UTF_8)
        }.getOrNull()
    }

    /** 酷狗歌词接口对 UA / 风控头很敏感，缺了会直接返回空 candidates */
    private val KG_HEADERS = mapOf(
        "User-Agent" to "KuGou2012-9020-ExpandSearchManager",
        "KG-RC" to "1",
        "KG-THash" to "expand_search_manager.cpp:852736169:451",
    )

    // ---------------------------------------------------------------- QQ

    /**
     * 经典 `fcg_query_lyric_new` 接口。`nobase64=1` 让它直接给明文 LRC，
     * 代价是内容按 HTML 实体转义（`&#58;` / `&apos;`），必须反转义后再交给解析器，
     * 否则一行里出现「&#58;」这种字面量。
     */
    private fun getTx(songMid: String): String? {
        val url = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg" +
            "?songmid=${enc(songMid)}&format=json&nobase64=1&g_tk=5381" +
            "&loginUin=0&hostUin=0&platform=yqq&needNewCode=0"
        val body = httpGet(url, mapOf("Referer" to "https://y.qq.com/")) ?: return null
        val lyric = runCatching { JSONObject(body).optString("lyric") }.getOrNull()
        if (lyric.isNullOrBlank()) return null
        return unescapeHtml(lyric)
    }

    // 反转义用的两条正则只编译一次：unescapeHtml 每取一份歌词都会跑，原文里
    // 数字实体并不少见；原实现每次调用新建 Regex，等于每份歌词多两次正则编译。
    private val HTML_DEC_ENTITY = Regex("&#(\\d+);")
    private val HTML_HEX_ENTITY = Regex("&#x([0-9a-fA-F]+);")

    private fun unescapeHtml(value: String): String = value
        .replace("&apos;", "'").replace("&quot;", "\"")
        .replace("&lt;", "<").replace("&gt;", ">")
        .replace("&nbsp;", " ").replace("&amp;", "&")
        .replace("&#39;", "'")
        .replace(HTML_DEC_ENTITY) { m -> m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: m.value }
        .replace(HTML_HEX_ENTITY) { m ->
            m.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: m.value
        }

    // ---------------------------------------------------------------- 咪咕

    internal fun validLyricUrl(rawUrl: String?): String? {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.length > 4096) return null
        val parsed = trimmed.toHttpUrlOrNull() ?: return null
        return if (parsed.scheme == "http" || parsed.scheme == "https") parsed.toString() else null
    }

    /**
     * 咪咕的搜索结果里直接带 `lrcUrl`（明文 LRC，实测可用），优先用它；
     * 老条目没有该字段时退回 `getLyric` 接口。
     */
    private fun getMg(track: OnlineTrack): String? {
        val raw = runCatching { JSONObject(track.raw) }.getOrNull()
        val lrcUrl = validLyricUrl(raw?.optString("lrcUrl"))
        if (lrcUrl != null) {
            httpGet(lrcUrl, MG_HEADERS)?.takeIf { it.isNotBlank() }?.let { return it }
        }
        val copyrightId = raw?.optString("copyrightId").orEmpty().ifBlank { track.songId }
        val url = "https://music.migu.cn/v3/api/music/audioPlayer/getLyric?copyrightId=${enc(copyrightId)}"
        val body = httpGet(url, MG_HEADERS) ?: return null
        return runCatching { JSONObject(body).optString("lyrics") }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private val MG_HEADERS = mapOf(
        "Referer" to "https://music.migu.cn/",
        "User-Agent" to "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36",
        "channel" to "0146921",
    )

    /**
     * 网易云歌词：明文 `/api/song/lyric`，一次同时拿到原文与翻译。
     *
     * `tlyric` 里常有「有时间戳但没内容」的空行，直接拼进主文本会阻断
     * [LrcParser] 的「相邻两行、时间一致 = 原文 + 翻译」配对（遇到空文本就 break），
     * 所以先按空行过滤，再整段附加 —— 时间戳与原文完全相同，配对是零误差的。
     */
    private fun getWy(track: OnlineTrack): String? {
        val url = "https://music.163.com/api/song/lyric?os=pc&id=${enc(track.songId)}" +
            "&lv=-1&kv=-1&tv=-1"
        val body = httpGet(url, WY_HEADERS) ?: return null
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        if (root.optInt("code") != 200) return null
        val main = root.optJSONObject("lrc")?.optString("lyric").orEmpty()
        if (main.isBlank()) return null
        val trans = root.optJSONObject("tlyric")?.optString("lyric").orEmpty()
        if (trans.isBlank()) return main
        val useful = trans.lineSequence()
            .filter { it.isNotBlank() && it.substringAfter(']', "").isNotBlank() }
            .joinToString("\n")
        return if (useful.isBlank()) main else (main.trimEnd() + "\n" + useful).trim()
    }

    private val WY_HEADERS = mapOf(
        "Referer" to "https://music.163.com/",
        "User-Agent" to DEFAULT_UA,
    )

    // ---------------------------------------------------------------- 网络

    private const val MAX_LYRIC_BYTES = 2 * 1024 * 1024

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun httpGet(url: String, headers: Map<String, String> = emptyMap()): String? = runCatching {
        val parsed = url.toHttpUrlOrNull()
        if (parsed == null || (parsed.scheme != "http" && parsed.scheme != "https")) return@runCatching null
        val builder = Request.Builder()
            .url(parsed)
            .header("User-Agent", DEFAULT_UA)
        headers.forEach { (k, v) -> builder.header(k, v) }
        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                Log.w(TAG, "歌词请求失败 ${response.code}：$url")
                return@use null
            }
            val charset = response.body?.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
            String(readBodyCapped(response, MAX_LYRIC_BYTES), charset)
        }
    }.onFailure { Log.w(TAG, "歌词请求异常：$url", it) }.getOrNull()

    private const val DEFAULT_UA =
        "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
}
