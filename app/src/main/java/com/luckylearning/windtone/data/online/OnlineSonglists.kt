package com.luckylearning.windtone.data.online

import android.util.Log
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.online.script.readBodyCapped
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.online.source.Quality
import com.luckylearning.windtone.data.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 平台在线歌单（洛雪 `nav_songlist`）：按分类浏览各家公开歌单，点进去拿歌单内的歌。
 *
 * 与「我的列表」的区别（**不要混**）：
 * - 这里是**别人做的歌单**，只能看与播放，用户想留下就「收进我的列表」；
 * - 「我的列表」是本机的 `Playlist` 表（我喜欢的 / 最近播放 / 自建），在 `LibraryLists` 里。
 *
 * 与自定义音源脚本的关系和榜单一样：脚本只放行 `musicUrl`，没有 list 能力，
 * 所以歌单的三层接口（分类 / 歌单列表 / 歌单详情）必须客户端内置。
 * 接口实现照洛雪 `src/utils/musicSdk/{kw,tx,kg,mg}/songlist.js`，
 * 但四家都做过直连实测（2026-11-24），不是照抄。
 */
object OnlineSonglists {

    private const val TAG = "OnlineSonglists"

    /** 一页歌单数。洛雪 kw 是 36，其余对齐同一观感 */
    private const val LIST_PAGE = 36

    /** 歌单详情一次取多少首。洛雪 kw/mg 支持 100，tx 一次性给全 */
    private const val DETAIL_PAGE = 100

    /**
     * 失败归一化编码：数据层只产出这几个稳定码，界面按码映射成可操作文案
     * （无网络 / 超时 / 接口异常 / 解析失败 / 平台业务错误），不再把所有失败
     * 都显示成同一句「可能是网络或接口暂时不通」。空 `error` 仍表示成功（含真·空结果）。
     */
    object Errors {
        const val OFFLINE = "offline"
        const val TIMEOUT = "timeout"
        const val HTTP = "http"
        const val PARSE = "parse"
        const val PLATFORM = "platform"
        const val UNKNOWN = "failed"
    }

    /** 非 2xx 的 HTTP 响应：与网络异常/平台业务错误区分开，5xx 与 429 可重试。 */
    private class HttpStatusException(val code: Int) : IOException("HTTP $code")

    /** 把底层异常归一到 [Errors]。取消异常不在此处理（调用方用 runCatchingCancellable 原样抛出）。 */
    internal fun classifyFailure(e: Throwable): String = when (e) {
        is HttpStatusException -> Errors.HTTP
        is SocketTimeoutException, is InterruptedIOException -> Errors.TIMEOUT
        is UnknownHostException, is ConnectException -> Errors.OFFLINE
        is IOException -> Errors.OFFLINE
        is org.json.JSONException -> Errors.PARSE
        else -> Errors.UNKNOWN
    }

    val SOURCES: List<String> = listOf("kw", "tx", "kg", "mg", "wy")

    /**
     * 在线歌单的服务端排序语义。各家参数值不同（见 [sorts] / `fetchList`），
     * UI 只认这个统一枚举，具体 id 在数据层按平台映射。
     *
     * 2026-12-09 复核（真机反馈「最新/最热效果不对劲」时逐家抓包）：
     * - 酷狗 `getSpecial?t=<id>`：**t 一个参数兼两用** —— 带分类时 `t` 必须是分类 id，
     *   不带分类时才是排序位（推荐 5 / 最热 6 / 最新 7 / 热藏 3 / 飙升 8）。
     *   以前 `t=排序位&c=分类` 两个都传，实测 `c` 被服务端忽略 → 选分类不生效、
     *   切排序换的是全局池，正是「感觉效果不对劲」的来源；
     * - 酷我 `getRcmPlayList?order=<id>`：最新 new / 最热 hot，仅「无分类」推荐档生效；
     * - QQ：**没有排序能力**。以前拿 `category_id=3 / 2` 冒充最热/最新，实测 3 是
     *   「欧美」一类的真实分类，切过去只是换了个分类池，现全部撤掉，只留推荐与分类；
     * - 咪咕原版把排序注释掉了，没有排序参数；
     * - 网易云：**匿名明文接口没有排序能力**。2026-12-09 逐值实测 ——
     *   `order=hot` 与完全不传 order 返回同一份（687 条、前 5 个 id 完全一致，
     *   且 playCount 不是降序，说明服务端根本没按热度排）；`order=time/update/latest`
     *   同样被忽略；`order=new` 直接 `{"playlists":[],"total":0}`，GET / POST 都一样，
     *   网页版 `/discover/playlist?order=new` 页面本身也显示「暂无数据 + 登录」。
     *   所以这一家只保留默认推荐流，不给排序入口 —— 留着「最新」是点了必空的死档，
     *   「最热」也只是推荐流的别名（内容还会随时间漂移），都会误导用户。
     */
    enum class Sort {
        /** 推荐（接口默认顺序） */
        RECOMMEND,
        /** 最热（播放量优先） */
        HOT,
        /** 最新（发布时间优先） */
        NEW,
        /** 热藏（酷狗独有） */
        HOT_COLLECT,
        /** 飙升（酷狗独有） */
        RISE,
        ;

        /** 文案走资源，UI 里不写死中文（与 UserFacingCopy 同一约定） */
        fun labelRes(): Int = when (this) {
            RECOMMEND -> R.string.online_sort_recommend
            HOT -> R.string.online_sort_hot
            NEW -> R.string.online_sort_new
            HOT_COLLECT -> R.string.online_sort_hot_collect
            RISE -> R.string.online_sort_rise
        }
    }

    /** 该平台可用的排序项；空列表 = 界面不放排序入口。顺序即 UI 显示顺序。 */
    fun sorts(source: String): List<Sort> = when (source) {
        "kw" -> listOf(Sort.NEW, Sort.HOT) // 酷我 sortList 只有最新/最热，默认最新
        // QQ 的 get_category_content 没有排序参数，3/2 是真实分类（欧美等）不是「最热/最新」，
        // 冒充的入口已撤掉 —— 见 Sort 的注释
        "tx" -> emptyList()
        "kg" -> listOf(Sort.RECOMMEND, Sort.HOT, Sort.NEW, Sort.HOT_COLLECT, Sort.RISE)
        // 网易云匿名接口的 order 不生效（hot 等于不传、new 必空），不给入口，见 Sort 注释
        "wy" -> emptyList()
        else -> emptyList()
    }

    /** 换平台时回退到的默认排序。酷我没有「推荐」，默认走最新。 */
    fun defaultSort(source: String): Sort = when (source) {
        "kw" -> Sort.NEW
        else -> Sort.RECOMMEND
    }

    /**
     * 排序是否只在「无分类/推荐」档生效。酷狗也是：它的 `t` 一个参数兼两用，
     * 选了分类就只能拿分类 id，排序位没地方放。
     */
    fun sortNeedsNoTag(source: String): Boolean = source == "kw" || source == "tx" || source == "kg"

    /** 酷狗列表接口的 `t`：带分类时是分类 id，否则是排序位（1.3.33 修复见 [Sort] 注释） */
    internal fun kgT(tagId: String, sort: Sort): String =
        tagId.ifBlank {
            when (sort) {
                Sort.HOT -> "6"
                Sort.NEW -> "7"
                Sort.HOT_COLLECT -> "3"
                Sort.RISE -> "8"
                else -> "5"
            }
        }

    /**
     * 该平台是否有「全部/推荐」档（不传分类直接出歌单）。
     *
     * 只有咪咕不行：`musiclistplaza-listbytag?tagId=` 传空串实测直接回
     * `{"code":"299999","info":"tagId不能为空！"}`，它的分类表里也没有「全部」这一项。
     * 其余四家都有专门的空分类分支（酷我 getRcmPlayList / QQ GetRecommendWhole /
     * 酷狗 getSpecial?c= 实测可用 / 网易云 cat=全部）。
     *
     * 决定两件事：进来时默认落在「全部」还是必须选一个标签；弹层里放不放「全部」chip。
     * 「全部」档对咪咕来说点了必然失败，不能给它一个死入口。
     */
    fun supportsAll(source: String): Boolean = source != "mg"

    data class Tag(val id: String, val name: String)

    data class TagGroup(val name: String, val tags: List<Tag>)

    data class Sheet(
        val source: String,
        val id: String,
        val name: String,
        val cover: String = "",
        val author: String = "",
        /** 已格式化成「1.2万 / 134.6万」，各家给的是不同量纲的裸数字 */
        val playCount: String = "",
        val total: Int = 0,
        val desc: String = "",
        /** 平台给出的歌单更新时间（毫秒，0 = 接口未返回） */
        val updateTimeMs: Long = 0L,
        /** 平台给出的歌单标签 */
        val tags: List<String> = emptyList(),
    ) {
        /** 列表 key（与曲目 stableKey 不同域，前缀 `sheet:` 避免撞车） */
        val key: String get() = "sheet:$source:$id"
    }

    data class SheetPage(
        val items: List<Sheet>,
        val page: Int,
        val hasMore: Boolean,
        /** 非 null 表示这次请求失败，而不是「这一类真没有歌单」；界面据此决定给不给重试 */
        val error: String? = null,
    )

    /**
     * 歌单详情。
     *
     * [error] 非 null = 这次请求失败，**不是**「这个歌单是空的」。两者在界面上要分开：
     * 失败给「重试」，真空歌单给「暂无歌曲」。v1.3.33 之前失败被吞成空列表，
     * 用户点进去看到的是一张「空歌单」，只能退出去重进 —— 这也是当时「有的点开是空白」的来源。
     */
    data class Detail(
        val sheet: Sheet?,
        val tracks: List<OnlineTrack>,
        val error: String? = null,
        /** 这一页的页码（从 1 起）。QQ / 酷狗一次给全，页码保持 1 */
        val page: Int = 1,
        /**
         * 后面还有没取到的曲。界面滑到底再取，不放「加载更多」按钮。
         * 酷狗详情地址一次要到 9999 首，那是这家接口的上限，不再翻页。
         * 网易云明文详情一次拉到 10 万首再在本地按页切开。
         */
        val hasMore: Boolean = false,
        /**
         * 曲目没有取全（例如网易云补齐部分批次失败 / 提前达到接口上限）。
         * 与 [error] 不同：已有曲目仍可正常播放与保存，界面提示「部分曲目未加载」。
         */
        val partial: Boolean = false,
    )

    /** 错误状态码 / 无法解析：失败页，界面给重试。和「这一类真是空的」分开。 */
    internal fun failedPage(page: Int, reason: String) =
        SheetPage(emptyList(), page, hasMore = false, error = reason)

    internal fun failedDetail(reason: String) =
        Detail(null, emptyList(), error = reason)

    /**
     * 这一页是满的、且总数还没到，才继续。
     * 总数未知时满页先当作还有下一页，下一页空了或全是重复就停。
     * 不满一页则停：避免接口忽略页码时把同一页无限往下拼。
     */
    internal fun detailHasMore(page: Int, pageSize: Int, loaded: Int, total: Int): Boolean {
        if (loaded <= 0 || loaded < pageSize) return false
        if (total > 0) return (page - 1) * pageSize + loaded < total
        return true
    }

    // 分类只请求一次：各家分类都是静态的，来回切平台不该每次重打接口
    private val tagCache = java.util.concurrent.ConcurrentHashMap<String, List<TagGroup>>()

    /**
     * 分类标签。空列表 = 这家暂时取不到（界面降级成「全部」一档）。
     * 网络失败时回落到磁盘缓存，保证离线冷启动仍能按上次的分类浏览。
     */
    suspend fun tags(source: String): List<TagGroup> = withContext(Dispatchers.IO) {
        tagCache[source]?.let { return@withContext it }
        val fetched = runCatchingCancellable { fetchTags(source) }
            .onFailure { Log.w(TAG, "分类失败 $source: ${it.message}") }
            .getOrDefault(emptyList())
        if (fetched.isNotEmpty()) {
            tagCache[source] = fetched
            OnlineDiscoverCache.saveTags(source, fetched)
            return@withContext fetched
        }
        val cached = OnlineDiscoverCache.loadTags(source).orEmpty()
        if (cached.isNotEmpty()) tagCache[source] = cached
        cached
    }

    suspend fun list(source: String, tagId: String, page: Int, sort: Sort = Sort.RECOMMEND): SheetPage =
        withContext(Dispatchers.IO) {
            val key = OnlineDiscoverCache.sheetPageKey(source, tagId, sort.name, page)
            val result = runCatchingCancellable { fetchList(source, tagId, page, sort) }
                .onFailure { Log.w(TAG, "歌单列表失败 $source/$tagId#$page/$sort: ${it.message}") }
            if (result.isSuccess) {
                val pageResult = result.getOrThrow()
                OnlineDiscoverCache.saveSheetPage(key, pageResult)
                pageResult
            } else {
                // 失败不能吞成「正常空页」：界面靠 error 区分要不要给重试按钮。
                // 但有磁盘缓存时先展示上次内容，离线也能继续浏览（停止自动加载下一页）。
                val e = result.exceptionOrNull()!!
                OnlineDiscoverCache.loadSheetPage(key)?.copy(hasMore = false)
                    ?: SheetPage(emptyList(), page, false, error = classifyFailure(e))
            }
        }

    suspend fun detail(source: String, id: String, page: Int = 1): Detail = withContext(Dispatchers.IO) {
        val cacheKey = OnlineDiscoverCache.detailKey(source, id, page)
        val result = runCatchingCancellable { fetchDetail(source, id, page) }
            .onFailure { Log.w(TAG, "歌单详情失败 $source/$id: ${it.message}") }
        val fresh = result.getOrNull()
        when {
            result.isSuccess && fresh != null -> {
                if (fresh.error == null) OnlineDiscoverCache.saveSheetDetail(cacheKey, fresh)
                fresh
            }
            else -> {
                // 网络失败时回落到上次成功的详情快照：已打开过的歌单断网也能看、能播缓存。
                OnlineDiscoverCache.loadSheetDetail(cacheKey)
                    ?.copy(hasMore = false)
                    ?: result.exceptionOrNull()?.let { Detail(null, emptyList(), error = classifyFailure(it)) }
                    ?: Detail(null, emptyList(), error = Errors.UNKNOWN)
            }
        }
    }

    data class AggregatedSearch(
        val items: List<OnlineSonglists.Sheet>,
        val failedSources: Map<String, String> = emptyMap(),
    )

    /**
     * 全平台聚合歌单搜索：并发请求各平台第一页，按 (平台:id) 去重并保持平台顺序。
     * 单个平台失败不影响其它平台结果。
     */
    suspend fun aggregateSearch(
        keyword: String,
        sources: List<String> = SOURCES,
        page: Int = 1,
    ): AggregatedSearch = withContext(Dispatchers.IO) {
        val q = keyword.trim()
        if (q.isEmpty()) return@withContext AggregatedSearch(emptyList())
        val results = coroutineScope {
            sources.map { src ->
                async { src to runCatchingCancellable { search(src, q, page) } }
            }.map { it.await() }
        }
        val seen = HashSet<String>()
        val items = ArrayList<Sheet>()
        val failed = LinkedHashMap<String, String>()
        results.forEach { (src, res) ->
            val pageRes = res.getOrNull()
            if (pageRes == null || pageRes.error != null) {
                if (pageRes?.error != null) failed[src] = pageRes.error
                else if (res.isFailure) failed[src] = classifyFailure(res.exceptionOrNull()!!)
                return@forEach
            }
            pageRes.items.forEach { if (seen.add(it.key)) items += it }
        }
        AggregatedSearch(items, failed)
    }

    /** 依据歌手关键词找相似歌单；无结果时回落到同平台默认推荐/热门列表。 */
    suspend fun similarByArtists(
        artistKeywords: List<String>,
        source: String,
    ): SheetPage {
        for (kw in artistKeywords.map { it.trim() }.filter { it.isNotEmpty() }.take(3)) {
            val r = aggregateSearch(kw, listOf(source), 1)
            if (r.items.isNotEmpty()) return SheetPage(r.items, 1, false)
        }
        return list(source, "", 1, defaultSort(source))
    }

    /** 按关键词搜当前平台的歌单。空关键词不打网络。 */
    suspend fun search(source: String, keyword: String, page: Int): SheetPage = withContext(Dispatchers.IO) {
        val q = keyword.trim()
        if (q.isEmpty()) return@withContext SheetPage(emptyList(), page, false)
        runCatchingCancellable { fetchSearch(source, q, page) }
            .onFailure { Log.w(TAG, "歌单搜索失败 $source/$q#$page: ${it.message}") }
            .getOrElse { failedPage(page, classifyFailure(it)) }
    }

    /**
     * 把歌单曲目按页取全，给「收进我的列表」用。
     *
     * 去重用 [HashSet]（O(1)），大歌单不再退化成 O(n²)。[onProgress] 每页回调
     * 「已收集 / 已知总数」，界面可显示进度；总数未知时返回 0。
     *
     * 中途某一页失败时：已收集到的曲目随 `Detail` 返回（`error != null` + 非空 tracks），
     * 由调用方决定是否部分保存 —— 以前是整次失败，大歌单一页抖动就白等一整轮。
     * 一页都没拿到时才是纯错误。
     * 400 页是接口忽略页码时的失控保护（最多约 4 万首），不是产品上的收歌上限。
     * 酷狗本身最多 9999 首，网易云明文详情最多 10 万首，都在各自接口里。
     */
    suspend fun collect(
        source: String,
        id: String,
        onProgress: ((collected: Int, total: Int) -> Unit)? = null,
    ): Detail = withContext(Dispatchers.IO) {
        invalidateDetail(source, id)
        collectFromPages({ page -> fetchDetail(source, id, page) }, onProgress)
    }

    /** [collect] 的分页核心：独立出来便于单测覆盖去重 / 进度 / 部分失败语义。 */
    internal suspend fun collectFromPages(
        fetch: suspend (Int) -> Detail,
        onProgress: ((collected: Int, total: Int) -> Unit)? = null,
    ): Detail {
        val acc = ArrayList<OnlineTrack>()
        val seen = HashSet<String>()
        var info: Sheet? = null
        var partial = false
        var page = 1
        var guard = 0
        while (guard++ < 400) {
            val d = try {
                fetch(page)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return Detail(
                    sheet = info,
                    tracks = acc.toList(),
                    error = classifyFailure(e),
                    partial = acc.isNotEmpty(),
                )
            }
            if (d.error != null) {
                return if (acc.isEmpty()) d
                else d.copy(sheet = info ?: d.sheet, tracks = acc.toList(), partial = true)
            }
            if (info == null) info = d.sheet
            partial = partial || d.partial
            val before = acc.size
            for (track in d.tracks) {
                if (seen.add(track.stableKey)) acc += track
            }
            val total = maxOf(info?.total ?: 0, d.sheet?.total ?: 0, acc.size)
            info = (info ?: d.sheet)?.copy(total = total)
            onProgress?.invoke(acc.size, info?.total ?: 0)
            if (!d.hasMore || d.tracks.isEmpty() || acc.size == before) {
                return Detail(info, acc.toList(), hasMore = false, partial = partial)
            }
            page++
        }
        // 400 页保护触发：不是正常结束，必须提示还有未取全的内容
        return Detail(info, acc.toList(), hasMore = false, partial = true)
    }

    // ---------------------------------------------------------------- 分类

    private suspend fun fetchTags(source: String): List<TagGroup> = when (source) {
        "kw" -> parseKwTags(
            httpGet(KW_TAGS_URL),
        )
        "tx" -> parseTxTags(
            httpGet(txUrl("""{"tags":{"method":"get_all_categories","param":{"qq":""},"module":"playlist.PlaylistAllCategoriesServer"}}""")),
        )
        "kg" -> parseKgTags(httpGet(KG_TAGS_URL))
        "mg" -> parseMgTags(httpGet(MG_TAGS_URL, MG_HEADERS))
        "wy" -> fetchWyTags()
        else -> emptyList()
    }

    private const val KW_TAGS_URL =
        "http://wapi.kuwo.cn/api/pc/classify/playlist/getTagList?cmd=rcm_keyword_playlist&user=0" +
            "&prod=kwplayer_pc_9.0.5.0&vipver=9.0.5.0&source=kwplayer_pc_9.0.5.0&loginUid=0&loginSid=0&appUid=76039576"

    private const val KG_TAGS_URL = "http://www2.kugou.kugou.com/yueku/v9/special/getSpecial?is_smarty=1&"

    private const val MG_TAGS_URL =
        "https://app.c.nf.migu.cn/pc/v1.0/template/musiclistplaza-taglist/release"

    /** 酷我：`data[]` 是分组，分组里 `data[]` 才是标签；tagId 形如 `173-10000`（id-digest） */
    internal fun parseKwTags(text: String): List<TagGroup> {
        val root = rootOf(text) ?: return emptyList()
        if (root.optInt("code") != 200) return emptyList()
        val groups = root.optJSONArray("data") ?: return emptyList()
        val out = mutableListOf<TagGroup>()
        for (i in 0 until groups.length()) {
            val g = groups.optJSONObject(i) ?: continue
            val items = g.optJSONArray("data") ?: continue
            val tags = mutableListOf<Tag>()
            for (j in 0 until items.length()) {
                val t = items.optJSONObject(j) ?: continue
                val id = t.optString("id")
                val digest = t.optString("digest")
                // digest=43 是「专区」，走的是另一个接口（er.s），详情拿不到，
                // 留在界面上只会让用户点进去看空白，直接不收
                if (id.isBlank() || digest == "43") continue
                val tagId = if (digest.isBlank()) id else "$id-$digest"
                tags += Tag(tagId, BuiltInSearch.decodeName(t.optString("name")))
            }
            if (tags.isNotEmpty()) out += TagGroup(g.optString("name"), tags)
        }
        return out
    }

    /** QQ：`tags.data.v_group[]`，每组的 `v_item[]` 是标签 */
    internal fun parseTxTags(text: String): List<TagGroup> {
        val root = rootOf(text) ?: return emptyList()
        val groups = root.optJSONObject("tags")?.optJSONObject("data")?.optJSONArray("v_group")
            ?: return emptyList()
        val out = mutableListOf<TagGroup>()
        for (i in 0 until groups.length()) {
            val g = groups.optJSONObject(i) ?: continue
            val items = g.optJSONArray("v_item") ?: continue
            val tags = mutableListOf<Tag>()
            for (j in 0 until items.length()) {
                val t = items.optJSONObject(j) ?: continue
                val id = t.optString("id")
                // id=0 是「全部」，category_id 传 0 会返回 2001，必须跳过
                if (id.isBlank() || id == "0" || id == "null") continue
                tags += Tag(id, BuiltInSearch.decodeName(t.optString("name")))
            }
            if (tags.isNotEmpty()) out += TagGroup(g.optString("group_name"), tags)
        }
        return out
    }

    /** 酷狗：`data.tagids` 是 {分组名: {id, data[]}}，标签 id 直接能用 */
    internal fun parseKgTags(text: String): List<TagGroup> {
        val tagids = rootOf(text)?.optJSONObject("data")?.optJSONObject("tagids") ?: return emptyList()
        val out = mutableListOf<TagGroup>()
        val names = tagids.keys()
        while (names.hasNext()) {
            val groupName = names.next()
            val items = tagids.optJSONObject(groupName)?.optJSONArray("data") ?: continue
            val tags = mutableListOf<Tag>()
            for (j in 0 until items.length()) {
                val t = items.optJSONObject(j) ?: continue
                val id = t.optString("id")
                if (id.isBlank()) continue
                tags += Tag(id, BuiltInSearch.decodeName(t.optString("name")))
            }
            if (tags.isNotEmpty()) out += TagGroup(groupName, tags)
        }
        return out
    }

    /** 咪咕：只有一个平铺列表，取 `texts[]` 的第 0 个名字 / 第 1 个 id */
    internal fun parseMgTags(text: String): List<TagGroup> {
        val root = rootOf(text) ?: return emptyList()
        if (root.optString("code") != "000000") return emptyList()
        val groups = root.optJSONArray("data") ?: return emptyList()
        val tags = mutableListOf<Tag>()
        for (i in 0 until groups.length()) {
            val items = groups.optJSONObject(i)?.optJSONArray("content") ?: continue
            for (j in 0 until items.length()) {
                val texts = items.optJSONObject(j)?.optJSONArray("texts") ?: continue
                if (texts.length() < 2) continue
                val name = texts.optString(0)
                val id = texts.optString(1)
                if (id.isBlank()) continue
                tags += Tag(id, BuiltInSearch.decodeName(name))
            }
        }
        return if (tags.isEmpty()) emptyList() else listOf(TagGroup("分类", tags))
    }

    // ---------------------------------------------------------------- 歌单列表

    private suspend fun fetchList(source: String, tagId: String, page: Int, sort: Sort): SheetPage = when (source) {
        "kw" -> {
            if (tagId.isBlank()) {
                // 无分类 = 推荐档：order 排序生效（实测 hot/new 顺序不同）。接口结构与
                // getTagPlayList 一致（data.data[]，digest=8），直接复用同一解析器。
                val order = if (sort == Sort.HOT) "hot" else "new"
                parseKwSheets(
                    httpGet(
                        "http://wapi.kuwo.cn/api/pc/classify/playlist/getRcmPlayList?loginUid=0&loginSid=0" +
                            "&appUid=76039576&&pn=$page&rn=$LIST_PAGE&order=$order",
                    ),
                    page,
                )
            } else {
                // 分类档：酷我 getTagPlayList 没有排序参数（传 order 实测无变化）
                val id = tagId.substringBefore('-')
                parseKwSheets(
                    httpGet(
                        "http://wapi.kuwo.cn/api/pc/classify/playlist/getTagPlayList?loginUid=0&loginSid=0" +
                            "&appUid=76039576&pn=$page&id=$id&rn=$LIST_PAGE",
                    ),
                    page,
                )
            }
        }
        "tx" -> {
            if (tagId.isBlank()) {
                // 推荐档走 GetRecommendWhole，返回结构 FeedRsp.List[].Playlist.basic，
                // 与分类档的 content.v_item[].basic 不同，单独解析
                parseTxRecommendSheets(httpGet(txUrl(txRecommendBody(page))), page)
            } else {
                parseTxCategorySheets(tagId.toIntOrNull() ?: 0, page)
            }
        }
        "kg" -> {
            // t 兼两用：有分类传分类 id，没分类才传排序位。`c` 传了也会被忽略，别再传。
            val t = kgT(tagId, sort)
            parseKgSheets(
                httpGet("http://www2.kugou.kugou.com/yueku/v9/special/getSpecial?is_ajax=1&cdn=cdn&t=$t&p=$page"),
                page,
            )
        }
        "mg" -> parseMgSheets(
            httpGet(
                "https://app.c.nf.migu.cn/pc/v1.0/template/musiclistplaza-listbytag/release" +
                    "?pageNumber=$page&templateVersion=2&tagId=$tagId",
                MG_HEADERS,
            ),
            page,
        )
        "wy" -> fetchWySheets(tagId, page)
        else -> SheetPage(emptyList(), page, false)
    }

    /**
     * QQ 推荐档 GetRecommendWhole 的请求体。
     *
     * 曾被写成三段三引号字符串拼接，漏掉 `playlist` 后的 `{`，拼出
     * `"playlist":"module":...` 这种非法 JSON —— 接口一直回 code 错误，而分类档
     * 写法正确、单测也只覆盖分类，直到真机测试走默认推荐档才暴露。
     * 抽成纯函数让单钉死「合法 JSON + 分页参数正确」，避免回归。
     */
    internal fun txRecommendBody(page: Int, pageSize: Int = LIST_PAGE): String {
        val from = (page - 1) * pageSize
        return """{"comm":{"cv":1602,"ct":20},"playlist":{"module":"music.playlist.PlaylistSquare","method":"GetRecommendWhole","param":{"IsReqFeed":true,"FeedReq":{"From":$from,"Size":$pageSize}}}}"""
    }

    /** QQ 分类档请求（排序 id 也走这里，实测最热=3、最新=2） */
    private suspend fun parseTxCategorySheets(categoryId: Int, page: Int): SheetPage {
        val body = """{"comm":{"cv":1602,"ct":20},"playlist":{"method":"get_category_content",""" +
            """"param":{"titleid":$categoryId,"caller":"0","category_id":$categoryId,""" +
            """"size":$LIST_PAGE,"page":${page - 1},"use_page":1},"module":"playlist.PlayListCategoryServer"}}"""
        return parseTxSheets(httpGet(txUrl(body)), page)
    }

    /** QQ 推荐档（GetRecommendWhole）：FeedRsp.List[].Playlist.basic */
    internal fun parseTxRecommendSheets(text: String, page: Int): SheetPage {
        val root = rootOf(text) ?: return failedPage(page, Errors.PARSE)
        if (root.optInt("code") != 0) return failedPage(page, Errors.PLATFORM)
        val feed = root.optJSONObject("playlist")?.optJSONObject("data")?.optJSONObject("FeedRsp")
            ?: return SheetPage(emptyList(), page, false)
        val list = feed.optJSONArray("List") ?: return SheetPage(emptyList(), page, false)
        val out = mutableListOf<Sheet>()
        for (i in 0 until list.length()) {
            val basic = list.optJSONObject(i)?.optJSONObject("Playlist")?.optJSONObject("basic") ?: continue
            val id = basic.optString("tid")
            if (id.isBlank()) continue
            val cover = basic.optJSONObject("cover")
            out += Sheet(
                source = "tx",
                id = id,
                name = BuiltInSearch.decodeName(basic.optString("title")),
                cover = cover?.optString("medium_url").orEmpty()
                    .ifBlank { cover?.optString("default_url").orEmpty() }
                    .ifBlank { cover?.optString("big_url").orEmpty() },
                author = BuiltInSearch.decodeName(basic.optJSONObject("creator")?.optString("nick").orEmpty()),
                playCount = formatCount(basic.optLong("play_cnt")),
                desc = BuiltInSearch.decodeName(basic.optString("desc")).replace("<br>", "\n"),
            )
        }
        val hasMore = feed.optBoolean("HasMore")
        return SheetPage(out, page, hasMore)
    }

    internal fun parseKwSheets(text: String, page: Int): SheetPage {
        val root = rootOf(text) ?: return failedPage(page, Errors.PARSE)
        if (root.optInt("code") != 200) return failedPage(page, Errors.PLATFORM)
        val data = root.optJSONObject("data")
        val list = data?.optJSONArray("data") ?: return SheetPage(emptyList(), page, false)
        val total = data.optInt("total")
        val out = mutableListOf<Sheet>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optString("id")
            val digest = item.optString("digest")
            // digest=8 是平台歌单，详情走 pl.svc；5/13 是用户列表 / 专辑，详情要另找接口
            if (id.isBlank() || (digest.isNotBlank() && digest != "8")) continue
            out += Sheet(
                source = "kw",
                id = id,
                name = BuiltInSearch.decodeName(item.optString("name")),
                // 协议按图床主机归一：kwcdn 必须留在 http，img*.kuwo.cn 升到 https
                cover = OnlineCoverUrls.normalizeImage(item.optString("img")).orEmpty(),
                author = BuiltInSearch.decodeName(item.optString("uname")),
                playCount = formatCount(item.optLong("listencnt")),
                total = item.optInt("total"),
                desc = BuiltInSearch.decodeName(item.optString("desc")),
            )
        }
        val hasMore = total > 0 && page * LIST_PAGE < total
        return SheetPage(out, page, hasMore)
    }

    internal fun parseTxSheets(text: String, page: Int): SheetPage {
        val root = rootOf(text) ?: return failedPage(page, Errors.PARSE)
        if (root.has("code") && root.optInt("code") != 0) return failedPage(page, Errors.PLATFORM)
        val playlist = root.optJSONObject("playlist")
        if (playlist != null && playlist.has("code") && playlist.optInt("code") != 0) {
            return failedPage(page, Errors.PLATFORM)
        }
        val content = playlist?.optJSONObject("data")?.optJSONObject("content")
            ?: return SheetPage(emptyList(), page, false)
        val total = content.optInt("total_cnt")
        val list = content.optJSONArray("v_item") ?: return SheetPage(emptyList(), page, false)
        val out = mutableListOf<Sheet>()
        for (i in 0 until list.length()) {
            val basic = list.optJSONObject(i)?.optJSONObject("basic") ?: continue
            val id = basic.optString("tid")
            if (id.isBlank()) continue
            val cover = basic.optJSONObject("cover")
            out += Sheet(
                source = "tx",
                id = id,
                name = BuiltInSearch.decodeName(basic.optString("title")),
                cover = cover?.optString("medium_url").orEmpty()
                    .ifBlank { cover?.optString("default_url").orEmpty() }
                    .ifBlank { cover?.optString("big_url").orEmpty() },
                author = BuiltInSearch.decodeName(
                    basic.optJSONObject("creator")?.optString("nick").orEmpty(),
                ),
                playCount = formatCount(basic.optLong("play_cnt")),
                desc = BuiltInSearch.decodeName(basic.optString("desc")).replace("<br>", "\n"),
            )
        }
        val hasMore = total > 0 && page * LIST_PAGE < total
        return SheetPage(out, page, hasMore)
    }

    internal fun parseKgSheets(text: String, page: Int): SheetPage {
        val root = rootOf(text) ?: return failedPage(page, Errors.PARSE)
        if (!root.has("status") || root.optInt("status") != 1) return failedPage(page, Errors.PLATFORM)
        val list = root.optJSONArray("special_db") ?: return SheetPage(emptyList(), page, false)
        val out = mutableListOf<Sheet>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optString("specialid")
            if (id.isBlank()) continue
            out += Sheet(
                source = "kg",
                id = id,
                name = BuiltInSearch.decodeName(item.optString("specialname")),
                // 酷狗封面模板里带 {size} 占位，不替换会拿到 0 字节图
                cover = item.optString("img").replace("{size}", "480")
                    .replaceFirst("http://", "https://"),
                author = BuiltInSearch.decodeName(item.optString("nickname")),
                playCount = item.optString("total_play_count"),
                total = item.optInt("song_count"),
                desc = BuiltInSearch.decodeName(item.optString("intro")),
            )
        }
        // 酷狗不给总数，返回整页就当作还有下一页
        return SheetPage(out, page, out.size >= 10)
    }

    internal fun parseMgSheets(text: String, page: Int): SheetPage {
        val root = rootOf(text) ?: return failedPage(page, Errors.PARSE)
        if (root.optString("code") != "000000") return failedPage(page, Errors.PLATFORM)
        val blocks = root.optJSONObject("data")?.optJSONArray("contentItemList")
            ?: return SheetPage(emptyList(), page, false)
        val out = mutableListOf<Sheet>()
        for (i in 0 until blocks.length()) {
            val items = blocks.optJSONObject(i)?.optJSONArray("itemList") ?: continue
            for (j in 0 until items.length()) {
                val item = items.optJSONObject(j) ?: continue
                // actionUrl 形如 mgmusic://song-list-info?id=211267917&logId=...
                val id = Regex("""[?&]id=(\d+)""").find(item.optString("actionUrl"))
                    ?.groupValues?.get(1).orEmpty()
                if (id.isBlank()) continue
                out += Sheet(
                    source = "mg",
                    id = id,
                    name = BuiltInSearch.decodeName(item.optString("title")),
                    cover = item.optString("imageUrl").replaceFirst("http://", "https://"),
                    author = BuiltInSearch.decodeName(item.optString("subTitle")),
                    playCount = item.optJSONArray("barList")?.optJSONObject(0)?.optString("title").orEmpty(),
                )
            }
        }
        val hasMore = root.optJSONObject("data")?.optString("nextPageUrl")?.isNotBlank() == true
        return SheetPage(out, page, hasMore)
    }

    // ---------------------------------------------------------------- 歌单详情

    private suspend fun fetchDetail(source: String, id: String, page: Int): Detail = when (source) {
        "kw" -> parseKwDetail(
            httpGet(
                "http://nplserver.kuwo.cn/pl.svc?op=getlistinfo&pid=$id&pn=${page - 1}&rn=$DETAIL_PAGE" +
                    "&encode=utf8&keyset=pl2012&identity=kuwo&pcmp4=1&vipver=MUSIC_9.0.5.0_W1&newver=1",
            ),
            page,
        )
        // QQ 这份接口一次给全，没有页码。第 2 页起直接空，避免把同一份再拼一遍
        "tx" -> parseTxDetail(
            httpGet(
                "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?type=1&json=1&utf8=1" +
                    "&onlysong=0&new_format=1&disstid=$id&loginUin=0&hostUin=0&format=json&inCharset=utf8" +
                    "&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0",
                mapOf("Referer" to "https://y.qq.com/"),
            ),
        ).let { if (page > 1) it.copy(tracks = emptyList(), page = page, hasMore = false) else it }
        // 酷狗这份 HTML 一次要到 9999 首，这是该接口的上限，没有下一页参数可用
        "kg" -> parseKgDetail(
            httpGet("http://www2.kugou.kugou.com/yueku/v9/special/single/$id-5-9999.html"),
        ).let { if (page > 1) it.copy(tracks = emptyList(), page = page, hasMore = false) else it }
        "mg" -> parseMgDetail(
            httpGet(
                "https://app.c.nf.migu.cn/MIGUM3.0/resource/playlist/song/v2.0" +
                    "?pageNo=$page&pageSize=$DETAIL_PAGE&playlistId=$id",
                MG_HEADERS,
            ),
            page,
        )
        "wy" -> fetchWyDetail(id, page)
        else -> Detail(null, emptyList())
    }

    internal fun parseKwDetail(text: String, page: Int = 1): Detail {
        val root = rootOf(text) ?: return failedDetail(Errors.PARSE)
        // 推荐池里较新的歌单（`getRcmPlayList` 出来的那些）响应里**没有 result 字段**，
        // 只有老接口才带 `result=ok`。以前无条件要求 result=ok，这些歌单全被当成失败，
        // 详情页一片空白 —— 真机「有的歌单点开是空白」就是它。现在以 musiclist 为准。
        val rows = root.optJSONArray("musiclist")
        if (rows == null && root.optString("result") != "ok") return failedDetail(Errors.PLATFORM)
        val info = Sheet(
            source = "kw",
            id = root.optString("id"),
            name = BuiltInSearch.decodeName(root.optString("title")),
            cover = root.optString("pic").replaceFirst("http://", "https://"),
            author = BuiltInSearch.decodeName(root.optString("uname")),
            playCount = formatCount(root.optLong("playnum")),
            total = root.optInt("total"),
            desc = BuiltInSearch.decodeName(root.optString("info")),
            updateTimeMs = firstPositiveLong(root, "update_time", "updateTime", "updatetime", "mtime"),
            tags = parseSheetTags(root.optJSONArray("tags")),
        )
        val list = rows ?: return Detail(info, emptyList(), page = page, hasMore = false)
        val out = mutableListOf<OnlineTrack>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val songId = item.optString("id")
            if (songId.isBlank()) continue
            val title = BuiltInSearch.decodeName(item.optString("name"))
            val artist = BuiltInSearch.decodeName(item.optString("artist"))
            val album = BuiltInSearch.decodeName(item.optString("album"))
            val qualities = kwQualities(item.optString("N_MINFO"))
            val types = JSONArray()
            qualities.forEach { types.put(JSONObject().put("type", it.id)) }
            val raw = JSONObject().apply {
                put("source", "kw")
                put("songmid", songId)
                put("name", title)
                put("singer", artist)
                put("albumId", item.optString("albumid"))
                put("albumName", album)
                put("duration", item.optInt("duration"))
                put("types", types)
            }
            out += OnlineTrack(
                sourceId = "kw",
                songId = songId,
                title = title,
                artist = artist,
                album = album.takeIf { it.isNotBlank() && it != "null" },
                durationMs = item.optLong("duration") * 1000L,
                qualities = qualities,
                raw = raw.toString(),
                coverUrl = "http://artistpicserver.kuwo.cn/pic.web?corp=kuwo&type=rid_pic&pictype=500&size=500&rid=$songId",
            )
        }
        return Detail(
            info,
            out,
            page = page,
            hasMore = detailHasMore(page, DETAIL_PAGE, out.size, info.total),
        )
    }

    /** 酷我 `N_MINFO`：`level:p,bitrate:320,format:mp3,size:9.1Mb;...`，按 bitrate 定档 */
    private fun kwQualities(minfo: String): List<Quality> {
        if (minfo.isBlank()) return listOf(Quality.Q128)
        val found = LinkedHashSet<Quality>()
        for (seg in minfo.split(';')) {
            val bitrate = Regex("""bitrate:(\d+)""").find(seg)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            when (bitrate) {
                4000 -> found += Quality.FLAC24
                2000, 1000 -> found += Quality.FLAC
                320 -> found += Quality.Q320
                128 -> found += Quality.Q128
            }
        }
        // 只报 ogg/特殊码率的曲目（bitrate 192/100 之类）也要能播，兜底给 128k
        if (found.isEmpty()) found += Quality.Q128
        return found.toList()
    }

    internal fun parseTxDetail(text: String): Detail {
        val root = rootOf(text) ?: return failedDetail(Errors.PARSE)
        if (root.has("code") && root.optInt("code") != 0) return failedDetail(Errors.PLATFORM)
        val cd = root.optJSONArray("cdlist")?.optJSONObject(0) ?: return Detail(null, emptyList())
        val info = Sheet(
            source = "tx",
            id = cd.optString("disstid"),
            name = BuiltInSearch.decodeName(cd.optString("dissname")),
            cover = cd.optString("logo").replaceFirst("http://", "https://"),
            author = BuiltInSearch.decodeName(cd.optString("nickname")),
            playCount = formatCount(cd.optLong("visitnum")),
            total = cd.optInt("songnum"),
            desc = BuiltInSearch.decodeName(cd.optString("desc")).replace("<br>", "\n"),
            updateTimeMs = firstPositiveLong(cd, "updatetime", "updateTime", "mtime", "modifyTime"),
            tags = parseSheetTags(cd.optJSONArray("tags")),
        )
        val list = cd.optJSONArray("songlist") ?: return Detail(info, emptyList())
        val out = mutableListOf<OnlineTrack>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val mid = item.optString("mid")
            if (mid.isBlank()) continue
            val title = BuiltInSearch.decodeName(item.optString("name"))
            val singerArr = item.optJSONArray("singer")
            val artist = (0 until (singerArr?.length() ?: 0))
                .mapNotNull { singerArr?.optJSONObject(it)?.optString("name") }
                .filter { it.isNotBlank() }
                .joinToString("、")
            val albumObj = item.optJSONObject("album")
            val album = BuiltInSearch.decodeName(albumObj?.optString("name").orEmpty())
            // 洛雪对 QQ 只用 128k/320k/flac 三档，这里保持同样顺序让脚本按档取
            val qualities = listOf(Quality.Q320, Quality.Q128)
            val raw = JSONObject().apply {
                put("source", "tx")
                put("songmid", mid)
                put("name", title)
                put("singer", artist)
                put("albumId", albumObj?.optString("id").orEmpty())
                put("albumMid", albumObj?.optString("mid").orEmpty())
                put("albumName", album)
                put("duration", item.optInt("interval"))
                put("types", JSONArray().apply {
                    qualities.forEach { put(JSONObject().put("type", it.id)) }
                })
            }
            out += OnlineTrack(
                sourceId = "tx",
                songId = mid,
                title = title,
                artist = artist,
                album = album.takeIf { it.isNotBlank() },
                durationMs = item.optLong("interval") * 1000L,
                qualities = qualities,
                raw = raw.toString(),
                coverUrl = albumObj?.optString("mid").orEmpty().let { albumMid ->
                    if (albumMid.isBlank()) "" else
                        "https://y.gtimg.cn/music/photo_new/T002R500x500M000$albumMid.jpg"
                },
            )
        }
        return Detail(info, out)
    }

    /**
     * 酷狗歌单页 `global.data = [...]` 的多套兜底匹配。
     * 原实现只认唯一的 `global.data = (\[...\]);`，页面少一个空格、换 `var data`
     * 或改成 JSON 字段就会把整张歌单判成失败；这里按优先级逐套尝试。
     */
    private val KG_DATA_PATTERNS = listOf(
        Regex("""global\.data\s*=\s*(\[[\s\S]*?\])\s*;"""),
        Regex("""var\s+data\s*=\s*(\[[\s\S]*?\])\s*;"""),
        Regex(""""data"\s*:\s*(\[[\s\S]*?\])\s*[,}]"""),
    )

    /**
     * 歌单页取歌单名 / 封面的固定模式（原先每次解析都新建，一个歌单页要编译 6–10 条）。
     */
    private val KG_SHEET_STRICT = Regex("""global = \{[\s\S]+?name: "(.+)"[\s\S]+?pic: "(.+)"[\s\S]+?\};""")
    private val KG_SHEET_BLOCK = Regex("""global\s*=\s*\{([\s\S]*?)\};""")
    private val KG_HTML_TITLE = Regex("""<title[^>]*>([^<]+)</title>""")

    /**
     * 字段名 / meta 属性只在固定取值（`name` / `pic` 与 `og:title` / `og:image`）上出现，
     * 模式里需要拼进去。按 key 缓存编译结果：同一个 key 全进程只编译一次。
     */
    private val KG_FIELD_REGEX = java.util.concurrent.ConcurrentHashMap<String, Regex>()
    private val KG_META_FIRST = java.util.concurrent.ConcurrentHashMap<String, Regex>()
    private val KG_META_SECOND = java.util.concurrent.ConcurrentHashMap<String, Regex>()

    private fun kgFieldRegex(key: String): Regex = KG_FIELD_REGEX.computeIfAbsent(key) {
        Regex("""\b${java.util.regex.Pattern.quote(it)}\s*:\s*["']([^"']*)["']""")
    }

    private fun kgMetaRegex(prop: String): Pair<Regex, Regex> {
        val first = KG_META_FIRST.computeIfAbsent(prop) {
            Regex("""<meta[^>]+property=["']${java.util.regex.Pattern.quote(it)}["'][^>]+content=["']([^"']*)["']""")
        }
        val second = KG_META_SECOND.computeIfAbsent(prop) {
            Regex("""<meta[^>]+content=["']([^"']*)["'][^>]+property=["']${java.util.regex.Pattern.quote(it)}["']""")
        }
        return first to second
    }

    internal fun extractKgData(text: String): JSONArray? {
        for (re in KG_DATA_PATTERNS) {
            val raw = re.find(text)?.groupValues?.get(1) ?: continue
            runCatching { JSONArray(raw) }.getOrNull()?.let { return it }
        }
        return null
    }

    /**
     * 酷狗歌单页的歌单名与封面。
     * 先按原 `var global = { name, pic }` 结构取，再兼容字段顺序/单引号，
     * 最后退到 og:title / og:image 与 `<title>`，避免样式微调就整张空白。
     */
    internal fun extractKgSheetInfo(text: String): Pair<String, String> {
        val strict = KG_SHEET_STRICT.find(text)
        if (strict != null) return strict.groupValues[1] to strict.groupValues[2]
        val block = KG_SHEET_BLOCK.find(text)?.groupValues?.get(1).orEmpty()
        fun field(src: String, key: String): String =
            kgFieldRegex(key).find(src)?.groupValues?.get(1).orEmpty()
        fun meta(prop: String): String {
            val (first, second) = kgMetaRegex(prop)
            return first.find(text)?.groupValues?.get(1)
                ?: second.find(text)?.groupValues?.get(1).orEmpty()
        }
        val title = KG_HTML_TITLE.find(text)?.groupValues?.get(1).orEmpty()
        val name = field(block, "name").ifBlank { meta("og:title") }.ifBlank { title }
        val pic = field(block, "pic").ifBlank { meta("og:image") }
        return name to pic
    }

    internal fun parseKgDetail(text: String): Detail {
        // 酷狗歌单详情是 HTML，歌单数据以 `global.data = [...]` 内嵌在页面里（洛雪同样用正则取）
        val list = extractKgData(text) ?: return failedDetail(Errors.PARSE)
        val (rawName, rawPic) = extractKgSheetInfo(text)
        val info = Sheet(
            source = "kg",
            id = "",
            name = BuiltInSearch.decodeName(rawName),
            cover = rawPic.replaceFirst("http://", "https://"),
            total = list.length(),
        )
        val out = mutableListOf<OnlineTrack>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val hash = item.optString("hash")
            if (hash.isBlank()) continue
            val title = BuiltInSearch.decodeName(item.optString("songname"))
            val artist = BuiltInSearch.decodeName(item.optString("singername"))
            val album = BuiltInSearch.decodeName(item.optString("album_name"))
            val qualities = mutableListOf<Quality>()
            val types = JSONArray()
            if (item.optLong("filesize") > 0) {
                qualities += Quality.Q128
                types.put(JSONObject().put("type", Quality.Q128.id).put("hash", hash))
            }
            val hash320 = item.optString("hash_320")
            if (item.optLong("filesize_320") > 0 && hash320.isNotBlank()) {
                qualities += Quality.Q320
                types.put(JSONObject().put("type", Quality.Q320.id).put("hash", hash320))
            }
            val flacHash = item.optString("hash_flac")
            if (item.optLong("filesize_flac") > 0 && flacHash.isNotBlank()) {
                qualities += Quality.FLAC
                types.put(JSONObject().put("type", Quality.FLAC.id).put("hash", flacHash))
            }
            if (qualities.isEmpty()) continue
            val raw = JSONObject().apply {
                put("source", "kg")
                put("hash", hash)
                put("name", title)
                put("singer", artist)
                put("albumId", item.optString("album_id"))
                put("albumName", album)
                // 酷狗 duration 是毫秒，脚本按洛雪习惯乘以 1000 会差 1000 倍，这里统一给秒
                put("duration", item.optLong("duration") / 1000L)
                put("types", types)
            }
            out += OnlineTrack(
                sourceId = "kg",
                songId = hash,
                title = title,
                artist = artist,
                album = album.takeIf { it.isNotBlank() },
                durationMs = item.optLong("duration"),
                qualities = qualities,
                raw = raw.toString(),
            )
        }
        return Detail(info, out)
    }

    internal fun parseMgDetail(text: String, page: Int = 1): Detail {
        val root = rootOf(text) ?: return failedDetail(Errors.PARSE)
        if (root.optString("code") != "000000") return failedDetail(Errors.PLATFORM)
        val data = root.optJSONObject("data")
        val total = jsonInt(data, "totalCount")
        val list = data?.optJSONArray("songList")
            ?: return Detail(
                Sheet(source = "mg", id = "", name = "", total = total),
                emptyList(),
                page = page,
                hasMore = false,
            )
        val out = mutableListOf<OnlineTrack>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val copyrightId = item.optString("copyrightId")
            if (copyrightId.isBlank()) continue
            val title = BuiltInSearch.decodeName(item.optString("songName"))
            val singerArr = item.optJSONArray("singerList")
            val artist = (0 until (singerArr?.length() ?: 0))
                .mapNotNull { singerArr?.optJSONObject(it)?.optString("name") }
                .filter { it.isNotBlank() }
                .joinToString("、")
            val album = BuiltInSearch.decodeName(item.optString("album"))
            val img = item.optString("img3").let {
                if (it.isBlank()) "" else "https://d.musicapp.migu.cn${it.replaceFirst("http://", "")}"
                    .replace("https://d.musicapp.migu.cnhttps://", "https://")
            }
            val qualities = listOf(Quality.Q320, Quality.Q128)
            val raw = JSONObject().apply {
                put("source", "mg")
                put("copyrightId", copyrightId)
                put("name", title)
                put("singer", artist)
                put("albumName", album)
                put("duration", item.optLong("duration"))
                put("lrcUrl", item.optString("lrcUrl"))
                put("types", JSONArray().apply {
                    qualities.forEach { put(JSONObject().put("type", it.id)) }
                })
            }
            out += OnlineTrack(
                sourceId = "mg",
                songId = copyrightId,
                title = title,
                artist = artist,
                album = album.takeIf { it.isNotBlank() },
                durationMs = item.optLong("duration") * 1000L,
                qualities = qualities,
                raw = raw.toString(),
                coverUrl = img,
            )
        }
        val knownTotal = if (total > 0) total else out.size
        return Detail(
            Sheet(source = "mg", id = "", name = "", total = knownTotal),
            out,
            page = page,
            hasMore = detailHasMore(page, DETAIL_PAGE, out.size, total),
        )
    }

    // ---------------------------------------------------------------- 网易云（明文 api）

    private const val WY_SONGLIST_UA =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/60.0.3112.90 Safari/537.36"
    private val WY_SONGLIST_HEADERS = mapOf(
        "User-Agent" to WY_SONGLIST_UA,
        "origin" to "https://music.163.com",
        "referer" to "https://music.163.com/",
    )

    /**
     * 网易云歌单三层统一走**明文 api**（`/api/playlist` 下的 catalogue / list 与 v6 detail），
     * 不走洛雪那套 weapi/eapi。
     *
     * 原因与 [BuiltInSearch.getWy] 相同：weapi 需要 AES+RSA 两层加密且依赖 cookie，
     * 无登录态的裸请求容易拿到空结果 / `-460`；一旦探测失败，网易云整个从发现页消失
     * （v1.3.26 的真机反馈就是这么来的）。明文接口返回结构完整、无需加密，实测稳定。
     * 规划文档里记了这条与洛雪的**有意差异**，不要当 bug 改回去。
     */
    private suspend fun wyGet(path: String): String =
        runCatchingCancellable { httpGet("https://music.163.com$path", WY_SONGLIST_HEADERS) }.getOrDefault("")

    /** 分类：`categories` 是「编号→分组名」的映射，`sub[]` 每项用 `category` 指向分组 */
    private suspend fun fetchWyTags(): List<TagGroup> = parseWyTags(wyGet("/api/playlist/catalogue"))

    internal fun parseWyTags(text: String): List<TagGroup> {
        val cat = rootOf(text) ?: return emptyList()
        if (cat.optInt("code") != 200) return emptyList()
        val categories = cat.optJSONObject("categories") ?: return emptyList()
        val sub = cat.optJSONArray("sub") ?: return emptyList()
        val groups = LinkedHashMap<String, MutableList<Tag>>()
        for (i in 0 until sub.length()) {
            val item = sub.optJSONObject(i) ?: continue
            val name = item.optString("name").takeIf { it.isNotBlank() } ?: continue
            // category 是数字编号，categories 用字符串键；缺映射时归到「其他」而不是丢掉
            val parent = categories.optString(item.optInt("category").toString()).ifBlank { "其他" }
            groups.getOrPut(parent) { mutableListOf() } += Tag(name, name)
        }
        return groups.map { (name, tags) -> TagGroup(name, tags) }
    }

    /**
     * 网易云的**默认推荐流**。这里刻意不传 `order`：匿名明文接口对 order 不认账
     * （`hot` 与不传完全相同，`new` 直接空），传了只会让人误以为在排序。
     * 排序入口已在 [sorts] 里撤掉，详见 [Sort] 的注释。
     */
    private suspend fun fetchWySheets(tagId: String, page: Int): SheetPage {
        val text = wyGet(
            "/api/playlist/list?cat=${URLEncoder.encode(tagId.ifBlank { "全部" }, "UTF-8")}" +
                "&limit=$LIST_PAGE&offset=${LIST_PAGE * (page - 1)}&total=true",
        )
        return parseWySheets(text, page)
    }

    internal fun parseWySheets(text: String, page: Int): SheetPage {
        val root = rootOf(text)
            ?: return SheetPage(emptyList(), page, false, error = Errors.PARSE)
        if (root.optInt("code") != 200) {
            return SheetPage(emptyList(), page, false, error = Errors.PLATFORM)
        }
        val arr = root.optJSONArray("playlists") ?: return SheetPage(emptyList(), page, false)
        val items = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Sheet(
                source = "wy",
                id = id,
                name = BuiltInSearch.decodeName(o.optString("name")),
                cover = o.optString("coverImgUrl").replaceFirst("http://", "https://"),
                author = BuiltInSearch.decodeName(o.optJSONObject("creator")?.optString("nickname").orEmpty()),
                playCount = formatCount(o.optLong("playCount")),
                total = o.optInt("trackCount"),
                desc = BuiltInSearch.decodeName(o.optString("description")),
            )
        }
        // more 是接口直接给的「还有下一批」，比拿 total 反算可靠
        return SheetPage(items, page, root.optBoolean("more", false))
    }

    /**
     * 详情：`/api/v6/playlist/detail` 一次拉全（`n=100000`，洛雪同样做法），本地按页切片。
     * 好处是翻页不再打接口，且 `tracks` 已经带封面与时长，列表能直接出图。
     */
    private suspend fun fetchWyDetail(id: String, page: Int): Detail {
        wyCacheGet(id)?.let { cached ->
            return sliceWy(Detail(cached.info, cached.tracks, partial = cached.partial), page)
        }
        val text = wyGet("/api/v6/playlist/detail?id=$id&n=100000&s=0")
        val parsed = parseWyFull(text, id)
        if (parsed.error == null && parsed.sheet != null) {
            // v6 匿名接口的 tracks 只给前 10 首，但 trackIds 给全量（实测 68 首只回 10 首）。
            // 不补齐的话用户点开歌单只看到 10 首，滑到底也没有更多 —— 用 song/detail 按 id 补。
            val full = completeWyTracks(text, parsed)
            wyCachePut(id, full.sheet!!, full.tracks, full.partial)
            return sliceWy(full, page)
        }
        return sliceWy(parsed, page)
    }

    /**
     * 用 `playlist.trackIds` 补齐 [full] 里缺的曲目。
     *
     * v6 详情的 `tracks` 与 `trackIds` 数量不一致（匿名请求只回前 10 首 tracks），
     * 缺的那些用 `/api/song/detail?ids=[...]` 批量取（GET，最多每批 100 个）。
     * 补齐后按 trackIds 的原始顺序重排，保持歌单顺序 = 作者意图。
     *
     * 任何一步失败都安全降级为原 [full]：补齐是「锦上添花」，不该让整张歌单打不开。
     */
    private suspend fun completeWyTracks(text: String, full: Detail): Detail {
        val root = rootOf(text) ?: return full
        val trackIds = root.optJSONObject("playlist")?.optJSONArray("trackIds") ?: return full
        val orderedIds = (0 until trackIds.length()).mapNotNull { i ->
            trackIds.optJSONObject(i)?.optString("id")
                ?.takeIf { it.isNotBlank() && it != "null" && it != "0" }
        }
        if (orderedIds.isEmpty()) return full
        val byId = LinkedHashMap<String, OnlineTrack>()
        full.tracks.forEach { if (!byId.containsKey(it.songId)) byId[it.songId] = it }
        val missing = orderedIds.filter { !byId.containsKey(it) }.distinct()
        // 不再截断到 600 首：按 100 首一批把缺的全部补上。单批失败不再静默吞掉，
        // 记为 batchFailed，由 [orderWyTracks] 标 partial，界面提示「部分曲目未加载」。
        var batchFailed = false
        for (batch in missing.chunked(100)) {
            val idsJson = batch.joinToString(",", "[", "]")
            val detailText = wyGet("/api/song/detail?ids=${URLEncoder.encode(idsJson, "UTF-8")}")
            val detailRoot = rootOf(detailText)
            if (detailRoot == null || detailRoot.optInt("code") != 200) {
                batchFailed = true
                continue
            }
            val songs = detailRoot.optJSONArray("songs")
            if (songs == null) {
                batchFailed = true
                continue
            }
            for (i in 0 until songs.length()) {
                val track = wyDetailSongToTrack(songs.optJSONObject(i) ?: continue) ?: continue
                if (!byId.containsKey(track.songId)) byId[track.songId] = track
            }
        }
        return orderWyTracks(orderedIds, byId, full, batchFailed)
    }

    /**
     * 按 `trackIds` 原始顺序组装补齐后的曲目（纯函数，单测钉死）。
     * - 全部命中且无批次失败 → `partial = false`；
     * - 有缺失或某批失败 → 保留已拿到部分并标 `partial = true`，不再静默少歌。
     */
    internal fun orderWyTracks(
        orderedIds: List<String>,
        byId: Map<String, OnlineTrack>,
        full: Detail,
        batchFailed: Boolean,
    ): Detail {
        val ordered = orderedIds.mapNotNull { byId[it] }
        if (ordered.isEmpty()) {
            return full.copy(partial = full.partial || orderedIds.isNotEmpty())
        }
        val partial = batchFailed || ordered.size < orderedIds.size
        return full.copy(
            tracks = ordered,
            sheet = full.sheet?.copy(total = maxOf(full.sheet.total, ordered.size)),
            partial = partial,
        )
    }

    /** `/api/song/detail` 的 song 用的是旧字段名（album / artists / hMusic…），与 v6 的 al/ar/h 不同 */
    internal fun wyDetailSongToTrack(o: JSONObject): OnlineTrack? {
        val songId = o.optString("id").takeIf { it.isNotBlank() && it != "null" } ?: return null
        val title = BuiltInSearch.decodeName(o.optString("name"))
        val album = o.optJSONObject("album")
        val artists = o.optJSONArray("artists")
        val artist = (0 until (artists?.length() ?: 0))
            .mapNotNull { artists?.optJSONObject(it)?.optString("name") }
            .filter { it.isNotBlank() }.joinToString("、")
        val qualities = mutableListOf<Quality>()
        if (o.optJSONObject("lMusic") != null || o.optJSONObject("mMusic") != null) qualities += Quality.Q128
        if (o.optJSONObject("hMusic") != null) qualities += Quality.Q320
        if (o.optJSONObject("sqMusic") != null) qualities += Quality.FLAC
        if (o.optJSONObject("hrMusic") != null) qualities += Quality.FLAC24
        val fee = o.optInt("fee", 0)
        return OnlineTrack(
            sourceId = "wy",
            songId = songId,
            title = title,
            artist = artist,
            album = album?.optString("name")?.takeIf { it.isNotBlank() },
            durationMs = o.optLong("duration"),
            qualities = qualities,
            raw = JSONObject().apply {
                put("source", "wy")
                put("songmid", songId)
                put("name", title)
                put("singer", artist)
                put("albumId", album?.optString("id").orEmpty())
                put("albumName", album?.optString("name").orEmpty())
                put("duration", o.optLong("duration"))
                put("fee", fee)
            }.toString(),
            coverUrl = album?.optString("picUrl")?.replaceFirst("http://", "https://")
                ?.takeIf { it.startsWith("http") },
            vip = fee == 1 || fee == 4,
        )
    }

    /** 收进 / 重试前丢掉这一张的全文缓存，避免同步到过期曲目。 */
    internal fun invalidateDetail(source: String, id: String) {
        if (source == "wy") synchronized(wyCache) { wyCache.remove(id) }
        OnlineDiscoverCache.removeSheetDetail(source, id)
    }

    internal fun parseWyDetail(text: String, id: String, page: Int): Detail =
        sliceWy(parseWyFull(text, id), page)

    internal fun parseWyFull(text: String, id: String): Detail {
        val root = rootOf(text) ?: return failedDetail(Errors.PARSE)
        if (root.optInt("code") != 200) return failedDetail(Errors.PLATFORM)
        val pl = root.optJSONObject("playlist") ?: return Detail(null, emptyList())
        val info = Sheet(
            source = "wy",
            id = pl.optString("id").ifBlank { id },
            name = BuiltInSearch.decodeName(pl.optString("name")),
            cover = pl.optString("coverImgUrl").replaceFirst("http://", "https://"),
            author = BuiltInSearch.decodeName(pl.optJSONObject("creator")?.optString("nickname").orEmpty()),
            playCount = formatCount(pl.optLong("playCount")),
            total = pl.optInt("trackCount"),
            desc = BuiltInSearch.decodeName(pl.optString("description")),
            updateTimeMs = firstPositiveLong(pl, "updateTime", "trackUpdateTime"),
            tags = parseSheetTags(pl.optJSONArray("tags")),
        )
        val arr = pl.optJSONArray("tracks") ?: return Detail(info, emptyList())
        val all = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val album = o.optJSONObject("al")
            val artist = o.optJSONArray("ar")?.let { arr2 ->
                (0 until arr2.length()).mapNotNull { arr2.optJSONObject(it)?.optString("name") }
                    .filter { it.isNotBlank() }.joinToString("、")
            }.orEmpty()
            val qualities = mutableListOf<Quality>()
            // v6 的 track 直接带三档标记；缺失时留空，交给音源声明
            if (o.optLong("l") != 0L || o.optLong("m") != 0L || o.optLong("h") != 0L) {
                qualities += Quality.Q128
            }
            if (o.optLong("h") != 0L || o.optLong("m") != 0L) qualities += Quality.Q320
            if (o.optLong("sq") != 0L) qualities += Quality.FLAC
            if (o.optLong("hr") != 0L) qualities += Quality.FLAC24
            OnlineTrack(
                sourceId = "wy",
                songId = o.optString("id"),
                title = BuiltInSearch.decodeName(o.optString("name")),
                artist = artist,
                album = album?.optString("name")?.takeIf { it.isNotBlank() },
                durationMs = o.optLong("dt"),
                qualities = qualities,
                raw = JSONObject().apply {
                    put("source", "wy")
                    put("songmid", o.optString("id"))
                    put("name", o.optString("name"))
                    put("singer", artist)
                    put("albumId", album?.optString("id") ?: "")
                    put("albumName", album?.optString("name") ?: "")
                    put("duration", o.optLong("dt"))
                    put("fee", o.optInt("fee", 0))
                }.toString(),
                coverUrl = album?.optString("picUrl")?.replaceFirst("http://", "https://")
                    ?.takeIf { it.startsWith("http") },
                vip = o.optInt("fee", 0) == 1 || o.optInt("fee", 0) == 4,
            )
        }
        return Detail(info, all)
    }

    private fun sliceWy(full: Detail, page: Int): Detail {
        if (full.error != null) return full.copy(page = page)
        val from = (page - 1) * DETAIL_PAGE
        val slice = full.tracks.drop(from).take(DETAIL_PAGE)
        return full.copy(
            tracks = slice,
            page = page,
            // 翻页只在已拉回的 tracks 里切。明文接口 n=100000 是这家一次能给的上限。
            hasMore = detailHasMore(page, DETAIL_PAGE, slice.size, full.tracks.size),
        )
    }

    /**
     * 同一张网易云歌单的全文缓存：详情一次拉全，翻页不再重复打接口。
     * 按 id 的多条 LRU + TTL：以前只存最后一张且永不过期，切到另一张再切回来就要重打接口。
     */
    internal data class WyFull(
        val info: Sheet,
        val tracks: List<OnlineTrack>,
        val partial: Boolean = false,
        val fetchedAt: Long = 0L,
    )

    private const val WY_CACHE_MAX = 8
    private const val WY_CACHE_TTL_MS = 10 * 60 * 1000L

    private val wyCache = object : LinkedHashMap<String, WyFull>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, WyFull>?): Boolean =
            size > WY_CACHE_MAX
    }

    internal fun wyCacheGet(id: String, now: Long = System.currentTimeMillis()): WyFull? =
        synchronized(wyCache) {
            val entry = wyCache[id] ?: return null
            if (now - entry.fetchedAt > WY_CACHE_TTL_MS) {
                wyCache.remove(id)
                return null
            }
            entry
        }

    internal fun wyCachePut(
        id: String,
        info: Sheet,
        tracks: List<OnlineTrack>,
        partial: Boolean = false,
        now: Long = System.currentTimeMillis(),
    ) {
        synchronized(wyCache) {
            wyCache[id] = WyFull(info, tracks, partial, now)
        }
    }

    internal fun wyCacheSizeForTest(): Int = synchronized(wyCache) { wyCache.size }

    internal fun clearWyCacheForTest() {
        synchronized(wyCache) { wyCache.clear() }
    }

    // ---------------------------------------------------------------- 歌单搜索

    private suspend fun fetchSearch(source: String, keyword: String, page: Int): SheetPage = when (source) {
        "kw" -> parseKwSearch(
            httpGet(
                "http://search.kuwo.cn/r.s?client=kt&all=${enc(keyword)}" +
                    "&pn=${page - 1}&rn=$LIST_PAGE&ft=playlist&encoding=utf8&rformat=json" +
                    "&vermerge=1&mobi=1",
            ),
            page,
        )
        "kg" -> parseKgSearch(
            httpGet(
                "http://mobilecdnbj.kugou.com/api/v3/search/special?version=9108" +
                    "&keyword=${enc(keyword)}&page=$page&pagesize=$LIST_PAGE&showtype=10&plat=0&filter=0",
            ),
            page,
        )
        "tx" -> parseTxSearch(fetchTxSearch(keyword, page), page)
        "mg" -> parseMgSearch(fetchMgSearch(keyword, page), page)
        "wy" -> parseWySearch(
            wyGet(
                "/api/search/get?s=${enc(keyword)}&type=1000&limit=$LIST_PAGE" +
                    "&offset=${LIST_PAGE * (page - 1)}",
            ),
            page,
        )
        else -> failedPage(page, Errors.PLATFORM)
    }

    /** 酷我 `ft=playlist`：`abslist[]`，id 在 playlistid，封面 pic 可能是 kwcdn */
    internal fun parseKwSearch(text: String, page: Int): SheetPage {
        val root = rootOf(text) ?: return failedPage(page, Errors.PARSE)
        val list = root.optJSONArray("abslist") ?: return SheetPage(emptyList(), page, false)
        val total = jsonInt(root, "TOTAL")
        val out = mutableListOf<Sheet>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optString("playlistid").ifBlank { item.optString("DC_TARGETID") }
            if (id.isBlank()) continue
            val pic = item.optString("pic").ifBlank { item.optString("hts_pic") }
            out += Sheet(
                source = "kw",
                id = id,
                name = BuiltInSearch.decodeName(item.optString("name")),
                cover = OnlineCoverUrls.normalizeImage(pic).orEmpty(),
                author = BuiltInSearch.decodeName(item.optString("nickname")),
                playCount = formatCount(jsonLong(item, "playcnt")),
                total = jsonInt(item, "songnum"),
                desc = BuiltInSearch.decodeName(item.optString("intro")),
            )
        }
        val hasMore = if (total > 0) page * LIST_PAGE < total else out.size >= LIST_PAGE
        return SheetPage(out, page, hasMore && out.isNotEmpty())
    }

    internal fun parseKgSearch(text: String, page: Int): SheetPage {
        val root = rootOf(text) ?: return failedPage(page, Errors.PARSE)
        if (!root.has("status") || root.optInt("status") != 1) return failedPage(page, Errors.PLATFORM)
        val data = root.optJSONObject("data") ?: return SheetPage(emptyList(), page, false)
        val list = data.optJSONArray("info") ?: return SheetPage(emptyList(), page, false)
        val total = jsonInt(data, "total")
        val out = mutableListOf<Sheet>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optString("specialid")
            if (id.isBlank()) continue
            out += Sheet(
                source = "kg",
                id = id,
                name = BuiltInSearch.decodeName(item.optString("specialname")),
                cover = item.optString("imgurl").replace("{size}", "480").replaceFirst("http://", "https://"),
                author = BuiltInSearch.decodeName(item.optString("nickname")),
                playCount = formatCount(jsonLong(item, "playcount")),
                total = jsonInt(item, "songcount"),
                desc = BuiltInSearch.decodeName(item.optString("intro")),
            )
        }
        val hasMore = if (total > 0) page * LIST_PAGE < total else out.size >= LIST_PAGE
        return SheetPage(out, page, hasMore && out.isNotEmpty())
    }

    /** QQ 桌面搜索 `search_type=3` 才是歌单；签名与曲目搜索同一套 zzcSign */
    private suspend fun fetchTxSearch(keyword: String, page: Int): String {
        val data = JSONObject().apply {
            put("comm", JSONObject().apply {
                put("_channelid", "0"); put("_os_version", "6.2.9200-2")
                put("ct", "19"); put("cv", "2151")
                put("guid", "1F70E520B2EAA7D25E11760783C53CA9")
                put("patch", "118"); put("psrf_access_token_expiresAt", 0)
                put("psrf_qqaccess_token", ""); put("psrf_qqopenid", "")
                put("psrf_qqunionid", ""); put("tmeAppID", "qqmusic")
                put("tmeLoginType", 0); put("uin", "0")
                put("wid", "7223299733393904640")
            })
            put("music.search.SearchCgiService", JSONObject().apply {
                put("module", "music.search.SearchCgiService")
                put("method", "DoSearchForQQMusicDesktop")
                put("param", JSONObject().apply {
                    put("grp", 1)
                    put("num_per_page", LIST_PAGE)
                    put("page_num", page)
                    put("query", keyword)
                    put("remoteplace", "txt.newclient.top")
                    put("search_type", 3)
                    put("searchid", txSheetSearchId())
                })
            })
        }.toString()
        val sign = BuiltInSearch.zzcSign(data)
        return httpPost(
            "https://u.y.qq.com/cgi-bin/musics.fcg?sign=$sign",
            data,
            mapOf("User-Agent" to "QQMusic 14090508(android 12)"),
        )
    }

    internal fun parseTxSearch(text: String, page: Int): SheetPage {
        val root = rootOf(text) ?: return failedPage(page, Errors.PARSE)
        if (root.optInt("code", -1) != 0) return failedPage(page, Errors.PLATFORM)
        val svc = root.optJSONObject("music.search.SearchCgiService") ?: return failedPage(page, Errors.PLATFORM)
        if (svc.optInt("code", -1) != 0) return failedPage(page, Errors.PLATFORM)
        val data = svc.optJSONObject("data")
        val list = data?.optJSONObject("body")?.optJSONObject("songlist")?.optJSONArray("list")
        val sum = data?.optJSONObject("meta")?.let { jsonInt(it, "sum") } ?: 0
        if (list == null) return SheetPage(emptyList(), page, false)
        val out = mutableListOf<Sheet>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optString("dissid")
            if (id.isBlank()) continue
            out += Sheet(
                source = "tx",
                id = id,
                name = BuiltInSearch.decodeName(item.optString("dissname")),
                cover = item.optString("imgurl").replaceFirst("http://", "https://"),
                author = BuiltInSearch.decodeName(item.optJSONObject("creator")?.optString("name").orEmpty()),
                playCount = item.optString("listennumstr").ifBlank { formatCount(jsonLong(item, "listennum")) },
                total = jsonInt(item, "song_count"),
                desc = BuiltInSearch.decodeName(item.optString("introduction")),
            )
        }
        val hasMore = if (sum > 0) page * LIST_PAGE < sum else out.size >= LIST_PAGE
        return SheetPage(out, page, hasMore && out.isNotEmpty())
    }

    /**
     * 咪咕搜索的签名与 [BuiltInSearch] 曲目搜索相同，只把 searchSwitch 里的 songlist 打开。
     * 签名不覆盖 switch，改这一位不会把 sign 算坏。
     */
    private suspend fun fetchMgSearch(keyword: String, page: Int): String {
        val time = System.currentTimeMillis().toString()
        val deviceId = "963B7AA0D21511ED807EE5846EC87D20"
        val sign = md5Hex(
            keyword + "6cdc72a439cef99a3418d2a78aa28c73" +
                "yyapp2d16148780a1dcc7408e06336b98cfd50$deviceId$time",
        )
        val switch = URLEncoder.encode(
            """{"song":0,"album":0,"singer":0,"tagSong":0,"mvSong":0,"bestShow":0,"songlist":1,"lyricSong":0}""",
            "UTF-8",
        )
        val url = "https://jadeite.migu.cn/music_search/v3/search/searchAll?isCorrect=0" +
            "&isCopyright=1&searchSwitch=$switch&pageSize=$LIST_PAGE&text=${enc(keyword)}" +
            "&pageNo=$page&sort=0&sid=USS"
        return httpGet(
            url,
            mapOf(
                "uiVersion" to "A_music_3.6.1",
                "deviceId" to deviceId,
                "timestamp" to time,
                "sign" to sign,
                "channel" to "0146921",
            ),
        )
    }

    internal fun parseMgSearch(text: String, page: Int): SheetPage {
        val root = rootOf(text) ?: return failedPage(page, Errors.PARSE)
        if (root.optString("code") != "000000") return failedPage(page, Errors.PLATFORM)
        val data = root.optJSONObject("songListResultData")
        val list = data?.optJSONArray("result") ?: return SheetPage(emptyList(), page, false)
        val out = mutableListOf<Sheet>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val id = item.optString("id")
            if (id.isBlank()) continue
            out += Sheet(
                source = "mg",
                id = id,
                name = BuiltInSearch.decodeName(item.optString("name")),
                cover = item.optString("musicListPicUrl").replaceFirst("http://", "https://"),
                author = BuiltInSearch.decodeName(item.optString("userName")),
                playCount = formatCount(jsonLong(item, "playNum")),
                total = jsonInt(item, "musicNum"),
                desc = BuiltInSearch.decodeName(item.optString("intro")),
            )
        }
        val hasMore = !root.optBoolean("end", true) && out.isNotEmpty()
        return SheetPage(out, page, hasMore)
    }

    /** 网易云 `type=1000` 是歌单。结构和分类列表一样，只是多套了一层 result */
    internal fun parseWySearch(text: String, page: Int): SheetPage {
        val root = rootOf(text) ?: return failedPage(page, Errors.PARSE)
        if (root.optInt("code", -1) != 200 && root.optJSONObject("result") == null) {
            return failedPage(page, Errors.PLATFORM)
        }
        if (root.has("code") && root.optInt("code") != 200) return failedPage(page, Errors.PLATFORM)
        val result = root.optJSONObject("result") ?: return SheetPage(emptyList(), page, false)
        val arr = result.optJSONArray("playlists") ?: return SheetPage(emptyList(), page, false)
        val total = jsonInt(result, "playlistCount")
        val items = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Sheet(
                source = "wy",
                id = id,
                name = BuiltInSearch.decodeName(o.optString("name")),
                cover = o.optString("coverImgUrl").replaceFirst("http://", "https://"),
                author = BuiltInSearch.decodeName(o.optJSONObject("creator")?.optString("nickname").orEmpty()),
                playCount = formatCount(o.optLong("playCount")),
                total = o.optInt("trackCount"),
                desc = BuiltInSearch.decodeName(o.optString("description")),
            )
        }
        val hasMore = if (total > 0) page * LIST_PAGE < total else items.size >= LIST_PAGE
        return SheetPage(items, page, hasMore && items.isNotEmpty())
    }

    private fun txSheetSearchId(): String {
        val guid = (0 until 32).joinToString("") { (0..15).random().toString(16).uppercase() }
        return guid + (0..99999).random().toString().padStart(5, '0')
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun md5Hex(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    // ---------------------------------------------------------------- 工具

    /** QQ 的接口要求 `data` 是一段 URL 编码后的 JSON，且签名/参数要紧凑无空格 */
    private fun txUrl(dataJson: String): String =
        "https://u.y.qq.com/cgi-bin/musicu.fcg?loginUin=0&hostUin=0&format=json&inCharset=utf-8" +
            "&outCharset=utf-8&notice=0&platform=wk_v15.json&needNewCode=0&data=" +
            URLEncoder.encode(dataJson, "UTF-8")

    /** 「1.2万 / 134.6万 / 1.3亿」，四家给的量纲不同，统一成中文习惯 */
    internal fun formatCount(num: Long): String = when {
        num <= 0 -> ""
        num >= 100_000_000 -> "%.1f亿".format(num / 100_000_000.0).replace(".0亿", "亿")
        num >= 10_000 -> "%.1f万".format(num / 10_000.0).replace(".0万", "万")
        else -> num.toString()
    }

    private fun firstPositiveLong(o: JSONObject, vararg keys: String): Long {
        for (k in keys) {
            val v = o.optLong(k, 0L)
            if (v > 0L) return v
        }
        return 0L
    }

    /** 平台歌单标签数组：兼容字符串数组与对象数组（取 name/title）。 */
    internal fun parseSheetTags(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val raw = arr.opt(i)
            val text = when (raw) {
                is JSONObject -> raw.optString("name").ifBlank { raw.optString("title") }
                is String -> raw
                else -> ""
            }
            val v = BuiltInSearch.decodeName(text.trim()).take(20)
            if (v.isNotEmpty() && v !in out) out += v
        }
        return out.take(8)
    }

    private fun rootOf(text: String): JSONObject? = runCatching { JSONObject(text) }.getOrNull()

    /** 各家把数字和数字字符串混着给，optInt 碰到字符串会当成 0 */
    private fun jsonInt(obj: JSONObject?, key: String): Int = jsonLong(obj, key).toInt()

    private fun jsonLong(obj: JSONObject?, key: String): Long {
        if (obj == null) return 0L
        return when (val raw = obj.opt(key)) {
            is Number -> raw.toLong()
            is String -> raw.toLongOrNull() ?: 0L
            else -> 0L
        }
    }

    private val MG_HEADERS = mapOf(
        "User-Agent" to "Mozilla/5.0 (iPhone; CPU iPhone OS 13_2_3 like Mac OS X) AppleWebKit/605.1.15 " +
            "(KHTML, like Gecko) Version/13.0.3 Mobile/15E148 Safari/604.1",
        "Referer" to "https://m.music.migu.cn/",
    )

    private val client = OnlineHttp.client(connectSeconds = 10, readSeconds = 20, callSeconds = 30)

    /**
     * 网络重试策略：最多 3 次尝试，退避 250ms / 500ms。
     * 只重试可恢复的失败（IO 异常、5xx、429）；4xx 与解析/业务错误不重试，避免放大无效请求。
     * 与 [BuiltInSearch.searchOne] 的 3 次退避口径一致。
     */
    private const val HTTP_ATTEMPTS = 3
    private const val HTTP_RETRY_BASE_MS = 250L
    private const val MAX_RESPONSE_BYTES = 8 * 1024 * 1024

    private suspend fun httpGet(url: String, headers: Map<String, String> = emptyMap()): String {
        val b = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120 Mobile Safari/537.36")
        headers.forEach { (k, v) -> b.header(k, v) }
        return executeWithRetry(b.build())
    }

    private suspend fun httpPost(url: String, body: String, headers: Map<String, String>): String {
        val b = Request.Builder().url(url)
        headers.forEach { (k, v) -> b.header(k, v) }
        val request = b.post(body.toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())).build()
        return executeWithRetry(request)
    }

    private suspend fun executeWithRetry(request: Request): String {
        var last: Throwable? = null
        for (attempt in 0 until HTTP_ATTEMPTS) {
            try {
                return executeCancellable(request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
                if (attempt == HTTP_ATTEMPTS - 1 || !isRetryable(e)) throw e
                delay(HTTP_RETRY_BASE_MS shl attempt)
            }
        }
        throw last ?: IOException("request failed")
    }

    private fun isRetryable(e: Throwable): Boolean = when (e) {
        is HttpStatusException -> e.code == 429 || e.code >= 500
        is IOException -> true
        else -> false
    }

    /**
     * 异步执行一次请求并举成挂起调用：协程取消时立即 `call.cancel()`，
     * 不再像阻塞的 `execute()` 那样霸着 IO 线程把连接跑完（快速切平台/分类时旧请求会积压）。
     */
    private suspend fun executeCancellable(request: Request): String = suspendCancellableCoroutine { cont ->
        val call = client.newCall(request)
        cont.invokeOnCancellation { runCatching { call.cancel() } }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use { resp ->
                        if (!resp.isSuccessful) {
                            if (cont.isActive) cont.resumeWithException(HttpStatusException(resp.code))
                            return@use
                        }
                        val charset = resp.body?.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
                        val text = String(readBodyCapped(resp, MAX_RESPONSE_BYTES), charset)
                        if (cont.isActive) cont.resume(text)
                    }
                } catch (t: Throwable) {
                    if (cont.isActive) cont.resumeWithException(t)
                }
            }
        })
    }
}
