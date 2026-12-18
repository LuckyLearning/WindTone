package com.luckylearning.windtone.data.online

import android.util.Log
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.online.source.Quality
import com.luckylearning.windtone.data.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID

/**
 * 按歌手浏览：名单、歌曲、专辑。
 *
 * 脚本协议没有歌手能力，这里和榜单、歌单一样由客户端直连。
 * 各家筛选不是同一套，调用方用 [regions] / [genders] 决定界面上出现哪些项，
 * 不要把某家没有的「日本 / 韩国」拆开展示。
 *
 * 关注不是平台账号：本对象不登录、不调收藏歌手接口。
 */
object OnlineArtists {

    private const val TAG = "OnlineArtists"
    private const val PAGE = 30
    private const val SONG_PAGE = 50

    val SOURCES: List<String> = listOf("kw", "tx", "kg", "mg", "wy")

    enum class Region {
        CN, WEST, JP, KR, JK, OTHER;

        fun labelRes(): Int = when (this) {
            CN -> R.string.online_region_cn
            WEST -> R.string.online_region_west
            JP -> R.string.online_region_jp
            KR -> R.string.online_region_kr
            JK -> R.string.online_region_jk
            OTHER -> R.string.online_region_other
        }
    }

    enum class Gender {
        ALL, MALE, FEMALE, GROUP;

        fun labelRes(): Int = when (this) {
            ALL -> R.string.online_sort_all
            MALE -> R.string.online_gender_male
            FEMALE -> R.string.online_gender_female
            GROUP -> R.string.online_gender_group
        }
    }

    /** 咪咕没有可用的地区目录，只能按名字搜。 */
    fun supportsBrowse(source: String): Boolean = source != "mg"

    /** 网易云专辑明文接口会返回 -460，咪咕专辑点进去拿不到曲目。这两家不放专辑。 */
    fun supportsAlbums(source: String): Boolean = source == "kw" || source == "tx" || source == "kg"

    fun regions(source: String): List<Region> = when (source) {
        "wy", "tx", "kg" -> listOf(Region.CN, Region.WEST, Region.JP, Region.KR, Region.OTHER)
        // 酷我日韩是同一个分类（4/5/6），拆开显示会是空的或同一份名单
        "kw" -> listOf(Region.CN, Region.JK, Region.WEST)
        else -> emptyList()
    }

    /**
     * 当前平台、当前地区下能选的类型。
     * QQ 的「其他」只有 `other_other` 一档，没有男/女。
     * 酷我和 QQ 没有「地区 + 全部性别」这一个参数。
     */
    fun genders(source: String, region: Region): List<Gender> = when {
        source == "wy" || source == "kg" ->
            listOf(Gender.ALL, Gender.MALE, Gender.FEMALE, Gender.GROUP)
        source == "tx" && region == Region.OTHER -> emptyList()
        source == "tx" || source == "kw" ->
            listOf(Gender.MALE, Gender.FEMALE, Gender.GROUP)
        else -> emptyList()
    }

    fun defaultRegion(source: String): Region = regions(source).firstOrNull() ?: Region.CN

    fun defaultGender(source: String, region: Region): Gender =
        genders(source, region).firstOrNull() ?: Gender.ALL

    data class Artist(
        val source: String,
        val id: String,
        val name: String,
        val avatar: String = "",
        val songCount: Int = 0,
        val albumCount: Int = 0,
    ) {
        val key: String get() = "$source:$id"
    }

    data class ArtistPage(
        val items: List<Artist>,
        val page: Int,
        val hasMore: Boolean,
        val error: String? = null,
    )

    data class Album(
        val source: String,
        val id: String,
        val name: String,
        val cover: String = "",
        val artist: String = "",
        val date: String = "",
        val songCount: Int = 0,
    )

    data class AlbumPage(
        val items: List<Album>,
        val page: Int,
        val hasMore: Boolean,
        val error: String? = null,
    )

    data class TrackPage(
        val tracks: List<OnlineTrack>,
        val page: Int,
        val hasMore: Boolean,
        val total: Int = 0,
        val error: String? = null,
    )

    suspend fun artists(source: String, region: Region, gender: Gender, page: Int): ArtistPage =
        withContext(Dispatchers.IO) {
            if (!supportsBrowse(source)) {
                return@withContext ArtistPage(emptyList(), page, false, error = "unsupported")
            }
            runCatchingCancellable { fetchArtists(source, region, gender, page) }
                .onFailure { Log.w(TAG, "歌手列表失败 $source $region $gender#$page: ${it.message}") }
                .getOrElse { ArtistPage(emptyList(), page, false, error = it.message ?: "failed") }
        }

    /**
     * 按名字搜索歌手。所有音源都支持——各家 browse（地区/性别）只能翻热门名单，
     * 想直接找某个歌手必须走搜索。接口形态与同文件的 browse / 歌曲搜索同域名、同请求头，
     * 解析逐家钉在单测里；真机负责验证接口本身的可用性。
     */
    suspend fun search(source: String, keyword: String, page: Int): ArtistPage =
        withContext(Dispatchers.IO) {
            val q = keyword.trim()
            if (q.isEmpty()) return@withContext ArtistPage(emptyList(), page, false)
            runCatchingCancellable {
                when (source) {
                    "wy" -> fetchWyArtistSearch(q, page)
                    "kw" -> fetchKwArtistSearch(q, page)
                    "kg" -> fetchKgArtistSearch(q, page)
                    "tx" -> fetchTxArtistSearch(q, page)
                    "mg" -> fetchMgSearch(q, page)
                    else -> ArtistPage(emptyList(), page, false, error = "unsupported")
                }
            }
                .onFailure { Log.w(TAG, "歌手搜索失败 $source $q#$page: ${it.message}") }
                .getOrElse { ArtistPage(emptyList(), page, false, error = it.message ?: "failed") }
        }

    /**
     * 一次搜全部音源：并发请求 [SOURCES]，按 [Artist.key] 去重后合并，任意一家成功即算成功。
     *
     * 歌手页的全局搜索不带音源/地区/性别过滤——各家热门名单只能翻本地榜单，
     * 「张韶涵」这种要一次看全平台的必须并发查完再并。某家超时/报错不影响其余结果；
     * 全军覆没才把错误抛回给界面（由调用方 runCatching 兜住显示「加载失败」）。
     */
    suspend fun searchAll(keyword: String): ArtistPage = withContext(Dispatchers.IO) {
        val q = keyword.trim()
        if (q.isEmpty()) return@withContext ArtistPage(emptyList(), 1, false)
        val pages = SOURCES.map { source ->
            async {
                runCatchingCancellable { search(source, q, 1) }.getOrElse {
                    Log.w(TAG, "全平台歌手搜索失败 $source $q: ${it.message}")
                    null
                }
            }
        }.awaitAll()
        mergeSearchPages(pages, SOURCES.size)
    }

    /**
     * 纯合并逻辑，从 [searchAll] 中抽出以便不打网络就能覆盖去重/部分失败/全失败。
     * 按 [Artist.key]（source:id）去重、保持首次出现的顺序；任意一家成功即算成功，
     * 全军覆没才回 error。一次性给全不分页：跨源翻页会打乱顺序。
     */
    internal fun mergeSearchPages(pages: List<ArtistPage?>, sourceCount: Int): ArtistPage {
        val merged = LinkedHashMap<String, Artist>()
        var failed = 0
        pages.forEach { page ->
            if (page == null || page.error != null) {
                failed++
                return@forEach
            }
            page.items.forEach { merged.putIfAbsent(it.key, it) }
        }
        val items = merged.values.toList()
        return if (items.isEmpty() && failed == sourceCount) {
            ArtistPage(emptyList(), 1, false, error = "failed")
        } else {
            ArtistPage(items, 1, false)
        }
    }

    suspend fun songs(source: String, artistId: String, page: Int): TrackPage =
        withContext(Dispatchers.IO) {
            runCatchingCancellable { fetchSongs(source, artistId, page) }
                .onFailure { Log.w(TAG, "歌手歌曲失败 $source/$artistId#$page: ${it.message}") }
                .getOrElse { TrackPage(emptyList(), page, false, error = it.message ?: "failed") }
        }

    suspend fun albums(source: String, artistId: String, page: Int): AlbumPage =
        withContext(Dispatchers.IO) {
            if (!supportsAlbums(source)) {
                return@withContext AlbumPage(emptyList(), page, false)
            }
            runCatchingCancellable { fetchAlbums(source, artistId, page) }
                .onFailure { Log.w(TAG, "歌手专辑失败 $source/$artistId#$page: ${it.message}") }
                .getOrElse { AlbumPage(emptyList(), page, false, error = it.message ?: "failed") }
        }

    suspend fun albumSongs(source: String, albumId: String, page: Int): TrackPage =
        withContext(Dispatchers.IO) {
            runCatchingCancellable { fetchAlbumSongs(source, albumId, page) }
                .onFailure { Log.w(TAG, "专辑歌曲失败 $source/$albumId#$page: ${it.message}") }
                .getOrElse { TrackPage(emptyList(), page, false, error = it.message ?: "failed") }
        }

    // ---------------------------------------------------------------- 名单

    private fun fetchArtists(source: String, region: Region, gender: Gender, page: Int): ArtistPage =
        when (source) {
            "wy" -> parseWyArtists(
                httpGet(
                    "https://music.163.com/api/v1/artist/list?type=${wyType(gender)}&area=${wyArea(region)}" +
                        "&initial=-1&limit=$PAGE&offset=${PAGE * (page - 1)}",
                    WY_HEADERS,
                ),
                page,
            )
            "kg" -> parseKgArtists(
                httpGet(
                    "http://mobilecdnbj.kugou.com/api/v5/singer/list?musician=0&type=${kgArea(region)}" +
                        "&sextype=${kgSex(gender)}&showtype=1&page=$page&pagesize=$PAGE" +
                        "&plat=0&version=9108",
                ),
                page,
            )
            "tx" -> parseTxArtists(
                httpGet(
                    "https://c.y.qq.com/v8/fcg-bin/v8.fcg?channel=singer&page=list&key=${txKey(region, gender)}" +
                        "&pagesize=80&pagenum=$page&format=json&g_tk=5381&loginUin=0&hostUin=0" +
                        "&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq&needNewCode=0",
                    mapOf("Referer" to "https://y.qq.com/"),
                ),
                page,
            )
            "kw" -> {
                val reqId = UUID.randomUUID().toString().replace("-", "")
                parseKwArtists(
                    httpGet(
                        "http://wapi.kuwo.cn/api/www/artist/artistInfo?category=${kwCategory(region, gender)}" +
                            "&pn=$page&rn=$PAGE&httpsStatus=1&plat=web_www&from=&reqId=$reqId",
                        mapOf("Referer" to "http://www.kuwo.cn/"),
                    ),
                    page,
                )
            }
            else -> ArtistPage(emptyList(), page, false, error = "unsupported")
        }

    internal fun wyArea(region: Region): Int = when (region) {
        Region.CN -> 7
        Region.WEST -> 96
        Region.JP -> 8
        Region.KR -> 16
        Region.OTHER, Region.JK -> 0
    }

    internal fun wyType(gender: Gender): Int = when (gender) {
        Gender.ALL -> -1
        Gender.MALE -> 1
        Gender.FEMALE -> 2
        Gender.GROUP -> 3
    }

    internal fun kgArea(region: Region): Int = when (region) {
        Region.CN -> 1
        Region.WEST -> 2
        Region.JP -> 5
        Region.KR -> 6
        Region.OTHER, Region.JK -> 4
    }

    internal fun kgSex(gender: Gender): Int = when (gender) {
        Gender.ALL -> 0
        Gender.MALE -> 1
        Gender.FEMALE -> 2
        Gender.GROUP -> 3
    }

    /** `cn_man_all`；「其他」只有 `other_other_all`。 */
    internal fun txKey(region: Region, gender: Gender): String {
        if (region == Region.OTHER) return "other_other_all"
        val area = when (region) {
            Region.CN -> "cn"
            Region.WEST -> "eu"
            Region.JP -> "j"
            Region.KR -> "k"
            Region.JK, Region.OTHER -> "cn"
        }
        val sex = when (gender) {
            Gender.MALE, Gender.ALL -> "man"
            Gender.FEMALE -> "woman"
            Gender.GROUP -> "team"
        }
        return "${area}_${sex}_all"
    }

    /** 华语 1/2/3，日韩 4/5/6，欧美 7/8/9。没有「其他」这一档。 */
    internal fun kwCategory(region: Region, gender: Gender): Int {
        val base = when (region) {
            Region.CN -> 1
            Region.JK -> 4
            Region.WEST -> 7
            else -> 1
        }
        val offset = when (gender) {
            Gender.FEMALE -> 1
            Gender.GROUP -> 2
            else -> 0
        }
        return base + offset
    }

    internal fun parseWyArtists(text: String, page: Int): ArtistPage {
        val root = rootOf(text) ?: return failedArtists(page, "bad")
        if (root.optInt("code", -1) != 200) return failedArtists(page, "code")
        val arr = root.optJSONArray("artists") ?: return ArtistPage(emptyList(), page, false)
        val items = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = jsonId(o, "id")
            val name = o.optString("name")
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            Artist(
                source = "wy",
                id = id,
                name = name,
                avatar = https(o.optString("picUrl").ifBlank { o.optString("img1v1Url") }),
            )
        }
        return ArtistPage(items, page, root.optBoolean("more", false) && items.isNotEmpty())
    }

    internal fun parseKgArtists(text: String, page: Int): ArtistPage {
        val root = rootOf(text) ?: return failedArtists(page, "bad")
        if (root.optInt("status", 0) != 1 && root.optInt("errcode", 0) != 0) {
            return failedArtists(page, "code")
        }
        val data = root.optJSONObject("data") ?: return failedArtists(page, "bad")
        val arr = data.optJSONArray("info") ?: return ArtistPage(emptyList(), page, false)
        val total = jsonInt(data, "total")
        val items = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = jsonId(o, "singerid")
            val name = o.optString("singername")
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            Artist(
                source = "kg",
                id = id,
                name = name,
                avatar = BuiltInSearch.kgCover(o.optString("imgurl")).orEmpty(),
            )
        }
        val hasMore = if (total > 0) page * PAGE < total else items.size >= PAGE
        return ArtistPage(items, page, hasMore && items.isNotEmpty())
    }

    internal fun parseTxArtists(text: String, page: Int): ArtistPage {
        val root = rootOf(text) ?: return failedArtists(page, "bad")
        if (root.has("code") && root.optInt("code") != 0) return failedArtists(page, "code")
        val data = root.optJSONObject("data") ?: return failedArtists(page, "bad")
        val arr = data.optJSONArray("list") ?: return ArtistPage(emptyList(), page, false)
        val total = jsonInt(data, "total")
        val items = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val mid = o.optString("Fsinger_mid")
            val name = o.optString("Fsinger_name")
            if (mid.isBlank() || name.isBlank()) return@mapNotNull null
            Artist(
                source = "tx",
                id = mid,
                name = name,
                avatar = "https://y.gtimg.cn/music/photo_new/T001R300x300M000$mid.jpg",
            )
        }
        val hasMore = if (total > 0) (page - 1) * items.size.coerceAtLeast(1) + items.size < total
        else items.size >= 80
        return ArtistPage(items, page, hasMore && items.isNotEmpty())
    }

    internal fun parseKwArtists(text: String, page: Int): ArtistPage {
        val root = rootOf(text) ?: return failedArtists(page, "bad")
        if (root.optInt("code", -1) != 200) return failedArtists(page, "code")
        val data = root.optJSONObject("data") ?: return failedArtists(page, "bad")
        val arr = data.optJSONArray("artistList") ?: return ArtistPage(emptyList(), page, false)
        val total = jsonInt(data, "total")
        val items = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = jsonId(o, "id")
            val name = o.optString("name")
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            Artist(
                source = "kw",
                id = id,
                name = name,
                avatar = https(o.optString("pic300").ifBlank { o.optString("pic") }),
            )
        }
        val hasMore = if (total > 0) page * PAGE < total else items.size >= PAGE
        return ArtistPage(items, page, hasMore && items.isNotEmpty())
    }

    internal fun parseMgArtists(text: String, page: Int): ArtistPage {
        val root = rootOf(text) ?: return failedArtists(page, "bad")
        if (root.optString("code") != "000000") return failedArtists(page, "code")
        val data = root.optJSONObject("singerResultData") ?: return ArtistPage(emptyList(), page, false)
        val arr = data.optJSONArray("result") ?: return ArtistPage(emptyList(), page, false)
        val items = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = jsonId(o, "id")
            val name = o.optString("name")
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            Artist(
                source = "mg",
                id = id,
                name = name,
                avatar = mgAvatar(o.opt("singerPicUrl")),
                songCount = jsonInt(o, "songCount"),
                albumCount = jsonInt(o, "albumCount"),
            )
        }
        val ended = root.optBoolean("end", true)
        return ArtistPage(items, page, !ended && items.isNotEmpty())
    }

    // ---------------------------------------------------------------- 歌曲

    private fun fetchSongs(source: String, artistId: String, page: Int): TrackPage = when (source) {
        "wy" -> parseWySongs(
            httpGet(
                "https://music.163.com/api/v1/artist/songs?id=${enc(artistId)}&limit=$SONG_PAGE" +
                    "&offset=${SONG_PAGE * (page - 1)}&order=hot",
                WY_HEADERS,
            ),
            page,
        )
        "kg" -> parseKgSongs(
            httpGet(
                "http://mobiles.kugou.com/api/v5/singer/song?singerid=${enc(artistId)}&page=$page&pagesize=$SONG_PAGE",
            ),
            page,
        )
        "tx" -> parseTxSongs(
            httpGet(txMusicu(txSongBody(artistId, (page - 1) * SONG_PAGE, SONG_PAGE)), TX_HEADERS),
            page,
            SONG_PAGE,
        )
        "kw" -> {
            val reqId = UUID.randomUUID().toString().replace("-", "")
            val encId = enc(artistId)
            parseKwSongs(
                httpGet(
                    "http://wapi.kuwo.cn/api/www/artist/artistMusic?artistid=$encId" +
                        "&rn=$SONG_PAGE&pn=$page&httpsStatus=1&reqId=$reqId",
                    mapOf("Referer" to "http://www.kuwo.cn/singer_detail/$encId"),
                ),
                page,
            )
        }
        "mg" -> parseMgSongs(
            httpGet(
                "https://app.c.nf.migu.cn/bmw/singer/song/v1.0?pageNo=$page&singerId=${enc(artistId)}&type=1",
                MG_HEADERS,
            ),
            page,
        )
        else -> TrackPage(emptyList(), page, false, error = "unsupported")
    }

    internal fun parseWySongs(text: String, page: Int): TrackPage {
        val root = rootOf(text) ?: return failedTracks(page, "bad")
        if (root.optInt("code", -1) != 200) return failedTracks(page, "code")
        val arr = root.optJSONArray("songs") ?: return TrackPage(emptyList(), page, false)
        val total = jsonInt(root, "total")
        val tracks = (0 until arr.length()).mapNotNull { wyTrack(arr.optJSONObject(it)) }
        val hasMore = if (total > 0) page * SONG_PAGE < total else tracks.size >= SONG_PAGE
        return TrackPage(tracks, page, hasMore && tracks.isNotEmpty(), total)
    }

    private fun wyTrack(item: JSONObject?): OnlineTrack? {
        if (item == null) return null
        val songId = jsonId(item, "id")
        if (songId.isBlank()) return null
        val title = item.optString("name")
        val artists = item.optJSONArray("artists") ?: item.optJSONArray("ar")
        val artist = joinNames(artists, "name")
        val album = item.optJSONObject("album") ?: item.optJSONObject("al")
        val fee = item.optInt("fee", 0)
        val qualities = mutableListOf<Quality>()
        if (item.optJSONObject("lMusic") != null) qualities += Quality.Q128
        if (item.optJSONObject("hMusic") != null || item.optJSONObject("mMusic") != null) {
            qualities += Quality.Q320
        }
        if (item.optJSONObject("sqMusic") != null) qualities += Quality.FLAC
        if (item.optJSONObject("hrMusic") != null) qualities += Quality.FLAC24
        val raw = JSONObject().apply {
            put("source", "wy")
            put("songmid", songId)
            put("name", title)
            put("singer", artist)
            put("albumId", album?.let { jsonId(it, "id") }.orEmpty())
            put("albumName", album?.optString("name").orEmpty())
            put("duration", item.optLong("duration"))
            put("fee", fee)
            put("copyrightId", item.optInt("copyrightId"))
        }
        return OnlineTrack(
            sourceId = "wy",
            songId = songId,
            title = title,
            artist = artist,
            album = album?.optString("name")?.takeIf { it.isNotBlank() },
            durationMs = item.optLong("duration"),
            qualities = qualities,
            raw = raw.toString(),
            coverUrl = https(album?.optString("picUrl").orEmpty()).ifBlank { null },
            vip = fee == 1 || fee == 4,
        )
    }

    internal fun parseKgSongs(text: String, page: Int): TrackPage {
        val root = rootOf(text) ?: return failedTracks(page, "bad")
        if (root.optInt("status", 0) != 1 && root.optInt("errcode", 0) != 0) return failedTracks(page, "code")
        val data = root.optJSONObject("data") ?: return failedTracks(page, "bad")
        val arr = data.optJSONArray("info") ?: return TrackPage(emptyList(), page, false)
        val total = jsonInt(data, "total")
        val tracks = (0 until arr.length()).mapNotNull { kgTrack(arr.optJSONObject(it)) }
        val hasMore = if (total > 0) page * SONG_PAGE < total else tracks.size >= SONG_PAGE
        return TrackPage(tracks, page, hasMore && tracks.isNotEmpty(), total)
    }

    private fun kgTrack(item: JSONObject?): OnlineTrack? {
        if (item == null) return null
        val hash = item.optString("hash")
        if (hash.isBlank()) return null
        val audioId = jsonId(item, "audio_id").ifBlank { hash }
        val filename = item.optString("filename")
        val title = item.optString("songname").ifBlank {
            filename.substringAfter(" - ", filename).trim()
        }
        val artist = item.optString("singername").ifBlank {
            filename.substringBefore(" - ", "").trim()
        }.ifBlank {
            joinNames(item.optJSONArray("authors"), "author_name")
        }
        val album = item.optString("album_name")
        val qualities = mutableListOf<Quality>()
        val types = JSONArray()
        fun add(quality: Quality, fileHash: String, size: Long) {
            if (fileHash.isBlank()) return
            if (size <= 0 && quality != Quality.Q128) return
            qualities += quality
            types.put(JSONObject().put("type", quality.id).put("hash", fileHash))
        }
        add(Quality.Q128, hash, item.optLong("filesize").coerceAtLeast(1))
        add(Quality.Q320, item.optString("320hash"), item.optLong("320filesize", item.optLong("filesize_320")))
        add(Quality.FLAC, item.optString("sqhash").ifBlank { item.optString("hash_flac") },
            item.optLong("sqfilesize").takeIf { it > 0 } ?: item.optLong("filesize_flac"))
        add(Quality.FLAC24, item.optString("hash_super"), item.optLong("filesize_super"))
        if (qualities.isEmpty()) {
            qualities += Quality.Q128
            types.put(JSONObject().put("type", Quality.Q128.id).put("hash", hash))
        }
        val cover = BuiltInSearch.kgCover(
            item.optString("album_sizable_cover").ifBlank { item.optString("imgurl") },
        )
        val durationSec = item.optLong("duration")
        val raw = JSONObject().apply {
            put("source", "kg")
            put("songmid", audioId)
            put("hash", hash)
            put("name", title)
            put("singer", artist)
            put("albumId", jsonId(item, "album_id"))
            put("albumName", album)
            put("duration", durationSec)
            put("types", types)
            if (!cover.isNullOrBlank()) put("img", cover)
        }
        return OnlineTrack(
            sourceId = "kg",
            songId = audioId,
            title = title,
            artist = artist,
            album = album.takeIf { it.isNotBlank() },
            durationMs = durationSec * 1000L,
            qualities = qualities,
            raw = raw.toString(),
            coverUrl = cover,
        )
    }

    internal fun parseTxSongs(text: String, page: Int, pageSize: Int = SONG_PAGE): TrackPage {
        val root = rootOf(text) ?: return failedTracks(page, "bad")
        val req = root.optJSONObject("req") ?: return failedTracks(page, "bad")
        if (req.optInt("code", -1) != 0) return failedTracks(page, "code")
        val data = req.optJSONObject("data") ?: return failedTracks(page, "bad")
        val arr = data.optJSONArray("songList") ?: return TrackPage(emptyList(), page, false)
        val total = jsonInt(data, "totalNum")
        val tracks = (0 until arr.length()).mapNotNull { i ->
            val wrap = arr.optJSONObject(i) ?: return@mapNotNull null
            txTrack(wrap.optJSONObject("songInfo") ?: wrap)
        }
        val hasMore = if (total > 0) (page - 1) * pageSize + tracks.size < total else tracks.size >= pageSize
        return TrackPage(tracks, page, hasMore && tracks.isNotEmpty(), total)
    }

    private fun txTrack(item: JSONObject?): OnlineTrack? {
        if (item == null) return null
        val mid = item.optString("mid")
        if (mid.isBlank()) return null
        val file = item.optJSONObject("file") ?: JSONObject()
        val album = item.optJSONObject("album") ?: JSONObject()
        val albumMid = album.optString("mid")
        val title = item.optString("title").ifBlank { item.optString("name") }
        val artist = joinNames(item.optJSONArray("singer"), "name")
        val qualities = mutableListOf<Quality>()
        if (file.optLong("size_128mp3") > 0) qualities += Quality.Q128
        if (file.optLong("size_320mp3") > 0) qualities += Quality.Q320
        if (file.optLong("size_flac") > 0) qualities += Quality.FLAC
        if (file.optLong("size_hires") > 0) qualities += Quality.FLAC24
        if (qualities.isEmpty()) qualities += Quality.Q128
        val cover = if (albumMid.isNotBlank()) {
            "https://y.gtimg.cn/music/photo_new/T002R500x500M000$albumMid.jpg"
        } else ""
        val raw = JSONObject().apply {
            put("source", "tx")
            put("songmid", mid)
            put("songId", item.opt("id"))
            put("strMediaMid", file.optString("media_mid").ifBlank { mid })
            put("albumMid", albumMid)
            put("name", title)
            put("singer", artist)
            put("albumName", album.optString("name"))
            put("interval", item.optInt("interval"))
            put("img", cover)
            put("types", JSONArray().apply {
                qualities.forEach { put(JSONObject().put("type", it.id)) }
            })
        }
        return OnlineTrack(
            sourceId = "tx",
            songId = mid,
            title = title,
            artist = artist,
            album = album.optString("name").takeIf { it.isNotBlank() },
            durationMs = item.optLong("interval") * 1000L,
            qualities = qualities,
            raw = raw.toString(),
            coverUrl = cover.ifBlank { null },
        )
    }

    internal fun parseKwSongs(text: String, page: Int): TrackPage {
        val root = rootOf(text) ?: return failedTracks(page, "bad")
        if (root.optInt("code", -1) != 200) return failedTracks(page, "code")
        val data = root.optJSONObject("data") ?: return failedTracks(page, "bad")
        val arr = data.optJSONArray("list") ?: data.optJSONArray("musicList")
            ?: return TrackPage(emptyList(), page, false)
        val total = jsonInt(data, "total")
        val tracks = kwTracks(arr)
        val hasMore = if (total > 0) page * SONG_PAGE < total else tracks.size >= SONG_PAGE
        return TrackPage(tracks, page, hasMore && tracks.isNotEmpty(), total)
    }

    private fun kwTracks(arr: JSONArray): List<OnlineTrack> {
        val out = mutableListOf<OnlineTrack>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val id = jsonId(item, "rid").ifBlank { item.optString("musicrid").removePrefix("MUSIC_") }
            if (id.isBlank()) continue
            val title = item.optString("name")
            val artist = item.optString("artist")
            val album = item.optString("album")
            val qualities = mutableListOf(Quality.Q320, Quality.Q128)
            if (item.optBoolean("hasLossless")) qualities.add(0, Quality.FLAC)
            val raw = JSONObject().apply {
                put("source", "kw")
                put("songmid", id)
                put("name", title)
                put("singer", artist)
                put("albumId", jsonId(item, "albumid"))
                put("albumName", album)
                put("duration", item.optInt("duration"))
                put("types", JSONArray().apply {
                    qualities.forEach { put(JSONObject().put("type", it.id)) }
                })
            }
            out += OnlineTrack(
                sourceId = "kw",
                songId = id,
                title = title,
                artist = artist,
                album = album.takeIf { it.isNotBlank() },
                durationMs = item.optLong("duration") * 1000L,
                qualities = qualities,
                raw = raw.toString(),
                coverUrl = "http://artistpicserver.kuwo.cn/pic.web?corp=kuwo&type=rid_pic&pictype=500&size=500&rid=$id",
            )
        }
        return out
    }

    internal fun parseMgSongs(text: String, page: Int): TrackPage {
        val root = rootOf(text) ?: return failedTracks(page, "bad")
        if (root.optString("code") != "000000") return failedTracks(page, "code")
        val data = root.optJSONObject("data") ?: return failedTracks(page, "bad")
        val blocks = data.optJSONArray("contents") ?: return TrackPage(emptyList(), page, false)
        val out = mutableListOf<OnlineTrack>()
        val seen = HashSet<String>()
        for (i in 0 until blocks.length()) {
            val inner = blocks.optJSONObject(i)?.optJSONArray("contents") ?: continue
            for (j in 0 until inner.length()) {
                val row = inner.optJSONObject(j) ?: continue
                val song = row.optJSONObject("songItem") ?: continue
                val songId = jsonId(song, "songId")
                if (songId.isBlank() || !seen.add(songId)) continue
                val title = song.optString("songName").ifBlank { row.optString("txt") }
                val artist = row.optString("txt2")
                val album = row.optString("txt3")
                val copyrightId = song.optString("copyrightId").ifBlank { song.optString("contentId") }
                val qualities = mutableListOf<Quality>()
                song.optJSONArray("audioFormats")?.let { arr ->
                    for (k in 0 until arr.length()) {
                        when (arr.optJSONObject(k)?.optString("formatType")) {
                            "PQ" -> qualities += Quality.Q128
                            "HQ" -> qualities += Quality.Q320
                            "SQ" -> qualities += Quality.FLAC
                            "ZQ24" -> qualities += Quality.FLAC24
                        }
                    }
                }
                if (qualities.isEmpty()) {
                    qualities += Quality.Q320
                    qualities += Quality.Q128
                }
                val cover = https(row.optString("img"))
                val raw = JSONObject().apply {
                    put("source", "mg")
                    put("songmid", songId)
                    put("copyrightId", copyrightId)
                    put("name", title)
                    put("singer", artist)
                    put("albumName", album)
                    put("albumId", jsonId(song, "albumId"))
                    put("img", cover)
                    put("types", JSONArray().apply {
                        qualities.forEach { put(JSONObject().put("type", it.id)) }
                    })
                }
                out += OnlineTrack(
                    sourceId = "mg",
                    songId = songId,
                    title = title,
                    artist = artist,
                    album = album.takeIf { it.isNotBlank() },
                    qualities = qualities,
                    raw = raw.toString(),
                    coverUrl = cover.ifBlank { null },
                )
            }
        }
        val next = data.optJSONObject("header")?.optString("nextPageUrl").orEmpty()
        return TrackPage(out, page, next.isNotBlank() && out.isNotEmpty())
    }

    // ---------------------------------------------------------------- 专辑

    private fun fetchAlbums(source: String, artistId: String, page: Int): AlbumPage = when (source) {
        "kw" -> {
            val reqId = UUID.randomUUID().toString().replace("-", "")
            val encId = enc(artistId)
            parseKwAlbums(
                httpGet(
                    "http://wapi.kuwo.cn/api/www/artist/artistAlbum?artistid=$encId" +
                        "&rn=$PAGE&pn=$page&httpsStatus=1&reqId=$reqId",
                    mapOf("Referer" to "http://www.kuwo.cn/singer_detail/$encId/album"),
                ),
                page,
            )
        }
        "kg" -> parseKgAlbums(
            httpGet("http://mobiles.kugou.com/api/v5/singer/album?singerid=${enc(artistId)}&page=$page&pagesize=$PAGE"),
            page,
        )
        "tx" -> parseTxAlbums(
            httpGet(
                txMusicu(txAlbumListBody(artistId, (page - 1) * PAGE, PAGE)),
                TX_HEADERS,
            ),
            page,
        )
        else -> AlbumPage(emptyList(), page, false, error = "unsupported")
    }

    internal fun parseKwAlbums(text: String, page: Int): AlbumPage {
        val root = rootOf(text) ?: return failedAlbums(page, "bad")
        if (root.optInt("code", -1) != 200) return failedAlbums(page, "code")
        val data = root.optJSONObject("data") ?: return failedAlbums(page, "bad")
        val arr = data.optJSONArray("albumList") ?: return AlbumPage(emptyList(), page, false)
        val total = jsonInt(data, "total")
        val items = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = jsonId(o, "albumid")
            val name = o.optString("album")
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            Album(
                source = "kw",
                id = id,
                name = name,
                cover = https(o.optString("pic")),
                artist = o.optString("artist"),
                date = o.optString("releaseDate"),
            )
        }
        val hasMore = if (total > 0) page * PAGE < total else items.size >= PAGE
        return AlbumPage(items, page, hasMore && items.isNotEmpty())
    }

    internal fun parseKgAlbums(text: String, page: Int): AlbumPage {
        val root = rootOf(text) ?: return failedAlbums(page, "bad")
        val data = root.optJSONObject("data") ?: return failedAlbums(page, "bad")
        val arr = data.optJSONArray("info") ?: return AlbumPage(emptyList(), page, false)
        val total = jsonInt(data, "total")
        val items = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = jsonId(o, "albumid")
            val name = o.optString("albumname")
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            Album(
                source = "kg",
                id = id,
                name = name,
                cover = BuiltInSearch.kgCover(o.optString("imgurl")).orEmpty(),
                artist = o.optString("singername"),
                date = o.optString("publishtime"),
                songCount = jsonInt(o, "songcount"),
            )
        }
        val hasMore = if (total > 0) page * PAGE < total else items.size >= PAGE
        return AlbumPage(items, page, hasMore && items.isNotEmpty())
    }

    internal fun parseTxAlbums(text: String, page: Int): AlbumPage {
        val root = rootOf(text) ?: return failedAlbums(page, "bad")
        val req = root.optJSONObject("req") ?: return failedAlbums(page, "bad")
        if (req.optInt("code", -1) != 0) return failedAlbums(page, "code")
        val data = req.optJSONObject("data") ?: return failedAlbums(page, "bad")
        val arr = data.optJSONArray("albumList") ?: return AlbumPage(emptyList(), page, false)
        val total = jsonInt(data, "total")
        val items = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val mid = o.optString("albumMid")
            val name = o.optString("albumName")
            if (mid.isBlank() || name.isBlank()) return@mapNotNull null
            Album(
                source = "tx",
                id = mid,
                name = name,
                cover = "https://y.gtimg.cn/music/photo_new/T002R500x500M000$mid.jpg",
                artist = o.optString("singerName"),
                date = o.optString("publishDate"),
                songCount = jsonInt(o, "totalNum"),
            )
        }
        val hasMore = if (total > 0) (page - 1) * PAGE + items.size < total else items.size >= PAGE
        return AlbumPage(items, page, hasMore && items.isNotEmpty())
    }

    private fun fetchAlbumSongs(source: String, albumId: String, page: Int): TrackPage = when (source) {
        "kw" -> {
            val reqId = UUID.randomUUID().toString().replace("-", "")
            val text = httpGet(
                "http://wapi.kuwo.cn/api/www/album/albumInfo?albumId=${enc(albumId)}&pn=$page&rn=$SONG_PAGE" +
                    "&httpsStatus=1&reqId=$reqId",
                mapOf("Referer" to "http://www.kuwo.cn/"),
            )
            parseKwSongs(text, page)
        }
        "kg" -> parseKgSongs(
            httpGet(
                "http://mobilecdnbj.kugou.com/api/v3/album/song?albumid=${enc(albumId)}&page=$page" +
                    "&pagesize=$SONG_PAGE&version=9108&plat=0",
            ),
            page,
        )
        "tx" -> parseTxSongs(
            httpGet(
                txMusicu(txAlbumSongsBody(albumId, (page - 1) * SONG_PAGE, SONG_PAGE)),
                TX_HEADERS,
            ),
            page,
        )
        else -> TrackPage(emptyList(), page, false, error = "unsupported")
    }

    // ---------------------------------------------------------------- 按名搜索歌手

    /** 网易云：明文 /api/search/get，type=100=歌手，结果在 result.artists（与歌单 type=1000 同构）。 */
    private fun fetchWyArtistSearch(keyword: String, page: Int): ArtistPage = parseWyArtistSearch(
        httpGet(
            "https://music.163.com/api/search/get?s=${enc(keyword)}&type=100" +
                "&limit=$PAGE&offset=${PAGE * (page - 1)}",
            WY_HEADERS,
        ),
        page,
    )

    internal fun parseWyArtistSearch(text: String, page: Int): ArtistPage {
        val root = rootOf(text) ?: return failedArtists(page, "bad")
        if (root.optInt("code", -1) != 200) return failedArtists(page, "code")
        val result = root.optJSONObject("result") ?: return ArtistPage(emptyList(), page, false)
        val arr = result.optJSONArray("artists") ?: return ArtistPage(emptyList(), page, false)
        val total = jsonInt(result, "artistCount")
        val items = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = jsonId(o, "id")
            val name = o.optString("name")
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            Artist(
                source = "wy", id = id, name = name,
                avatar = https(o.optString("picUrl").ifBlank { o.optString("img1v1Url") }),
                albumCount = jsonInt(o, "albumSize"),
            )
        }
        val hasMore = if (total > 0) page * PAGE < total else items.size >= PAGE
        return ArtistPage(items, page, hasMore && items.isNotEmpty())
    }

    /** 酷我：wapi 的 searchArtistByKeyWord，data.list[]，字段与 browse 的 artistList 一致。 */
    private fun fetchKwArtistSearch(keyword: String, page: Int): ArtistPage {
        val reqId = UUID.randomUUID().toString().replace("-", "")
        return parseKwArtistSearch(
            httpGet(
                "http://wapi.kuwo.cn/api/www/search/searchArtistByKeyWord?keyWord=${enc(keyword)}" +
                    "&pn=$page&rn=$PAGE&httpsStatus=1&plat=web_www&from=&reqId=$reqId",
                mapOf("Referer" to "http://www.kuwo.cn/"),
            ),
            page,
        )
    }

    internal fun parseKwArtistSearch(text: String, page: Int): ArtistPage {
        val root = rootOf(text) ?: return failedArtists(page, "bad")
        if (root.optInt("code", -1) != 200) return failedArtists(page, "code")
        val data = root.optJSONObject("data") ?: return failedArtists(page, "bad")
        val arr = data.optJSONArray("list") ?: return ArtistPage(emptyList(), page, false)
        val total = jsonInt(data, "total")
        val items = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = jsonId(o, "id")
            val name = o.optString("name")
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            Artist(
                source = "kw", id = id, name = name,
                avatar = https(o.optString("pic300").ifBlank { o.optString("pic") }),
                songCount = jsonInt(o, "songCount"),
                albumCount = jsonInt(o, "albumCount"),
            )
        }
        val hasMore = if (total > 0) page * PAGE < total else items.size >= PAGE
        return ArtistPage(items, page, hasMore && items.isNotEmpty())
    }

    /** 酷狗：v5 search/singer，data.info[]，字段与 browse 的 singer/list 一致。 */
    private fun fetchKgArtistSearch(keyword: String, page: Int): ArtistPage = parseKgArtistSearch(
        httpGet(
            "http://mobilecdnbj.kugou.com/api/v5/search/singer?keyword=${enc(keyword)}" +
                "&page=$page&pagesize=$PAGE&showtype=1&plat=0&version=9108",
        ),
        page,
    )

    internal fun parseKgArtistSearch(text: String, page: Int): ArtistPage {
        val root = rootOf(text) ?: return failedArtists(page, "bad")
        if (root.optInt("status", 0) != 1 && root.optInt("errcode", 0) != 0) return failedArtists(page, "code")
        val data = root.optJSONObject("data") ?: return failedArtists(page, "bad")
        val arr = data.optJSONArray("info") ?: return ArtistPage(emptyList(), page, false)
        val total = jsonInt(data, "total")
        val items = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = jsonId(o, "singerid")
            val name = o.optString("singername")
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            Artist(
                source = "kg", id = id, name = name,
                avatar = BuiltInSearch.kgCover(o.optString("imgurl")).orEmpty(),
            )
        }
        val hasMore = if (total > 0) page * PAGE < total else items.size >= PAGE
        return ArtistPage(items, page, hasMore && items.isNotEmpty())
    }

    /** QQ：musicu.fcg 的 search.singer，req.data.singer_list[]（Fsinger_mid / Fsinger_name）。 */
    private fun fetchTxArtistSearch(keyword: String, page: Int): ArtistPage {
        val start = (page - 1) * PAGE
        // 关键词是用户输入，可能带引号 / 反斜杠，交给 JSONObject 转义后再 URL 编码，
        // 不能直接拼进字符串模板，否则 JSON 会被截断。
        val body = JSONObject().apply {
            put(
                "req",
                JSONObject().apply {
                    put("module", "music.search.SearchSinger")
                    put("method", "SearchSinger")
                    put(
                        "param",
                        JSONObject().apply {
                            put("query", keyword)
                            put("page", page)
                            put("num", PAGE)
                            put("start", start)
                        },
                    )
                },
            )
            put("comm", JSONObject().apply {
                put("ct", 24)
                put("cv", 0)
            })
        }
        return parseTxArtistSearch(
            httpGet(txMusicu(body.toString()), TX_HEADERS),
            page,
        )
    }

    internal fun parseTxArtistSearch(text: String, page: Int): ArtistPage {
        val root = rootOf(text) ?: return failedArtists(page, "bad")
        val req = root.optJSONObject("req") ?: return failedArtists(page, "bad")
        if (req.optInt("code", -1) != 0) return failedArtists(page, "code")
        val data = req.optJSONObject("data") ?: return ArtistPage(emptyList(), page, false)
        val arr = data.optJSONArray("singer_list") ?: data.optJSONArray("list")
            ?: return ArtistPage(emptyList(), page, false)
        val total = jsonInt(data, "total")
        val items = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val mid = o.optString("singer_mid").ifBlank { o.optString("Fsinger_mid") }
            val name = o.optString("singer_name").ifBlank { o.optString("Fsinger_name") }
            if (mid.isBlank() || name.isBlank()) return@mapNotNull null
            Artist(
                source = "tx", id = mid, name = name,
                avatar = "https://y.gtimg.cn/music/photo_new/T001R300x300M000$mid.jpg",
            )
        }
        val hasMore = if (total > 0) page * PAGE < total else items.size >= PAGE
        return ArtistPage(items, page, hasMore && items.isNotEmpty())
    }

    // ---------------------------------------------------------------- 咪咕搜索

    private fun fetchMgSearch(keyword: String, page: Int): ArtistPage {
        val time = System.currentTimeMillis().toString()
        val deviceId = "963B7AA0D21511ED807EE5846EC87D20"
        val sign = md5(
            keyword + "6cdc72a439cef99a3418d2a78aa28c73" +
                "yyapp2d16148780a1dcc7408e06336b98cfd50$deviceId$time",
        )
        val switch = URLEncoder.encode(
            """{"song":0,"album":0,"singer":1,"tagSong":0,"mvSong":0,"bestShow":0,"songlist":0,"lyricSong":0}""",
            "UTF-8",
        )
        val url = "https://jadeite.migu.cn/music_search/v3/search/searchAll?isCorrect=0" +
            "&isCopyright=1&searchSwitch=$switch&pageSize=$PAGE&text=${enc(keyword)}" +
            "&pageNo=$page&sort=0&sid=USS"
        return parseMgArtists(
            httpGet(
                url,
                mapOf(
                    "uiVersion" to "A_music_3.6.1",
                    "deviceId" to deviceId,
                    "timestamp" to time,
                    "sign" to sign,
                    "channel" to "0146921",
                    "Referer" to "https://music.migu.cn/",
                ),
            ),
            page,
        )
    }

    // ---------------------------------------------------------------- 工具

    internal fun txSongBody(artistId: String, begin: Int, num: Int): String = JSONObject().put(
        "req",
        JSONObject()
            .put("module", "musichall.song_list_server")
            .put("method", "GetSingerSongList")
            .put(
                "param",
                JSONObject()
                    .put("singerMid", artistId)
                    .put("order", 1)
                    .put("begin", begin)
                    .put("num", num),
            ),
    ).toString()

    internal fun txAlbumListBody(artistId: String, begin: Int, num: Int): String = JSONObject().put(
        "req",
        JSONObject()
            .put("module", "music.musichallAlbum.AlbumListServer")
            .put("method", "GetAlbumList")
            .put(
                "param",
                JSONObject()
                    .put("singerMid", artistId)
                    .put("order", 0)
                    .put("begin", begin)
                    .put("num", num)
                    .put("songNumTag", 0)
                    .put("singerID", 0),
            ),
    ).toString()

    internal fun txAlbumSongsBody(albumId: String, begin: Int, num: Int): String = JSONObject().put(
        "req",
        JSONObject()
            .put("module", "music.musichallAlbum.AlbumSongList")
            .put("method", "GetAlbumSongList")
            .put(
                "param",
                JSONObject()
                    .put("albumMid", albumId)
                    .put("begin", begin)
                    .put("num", num)
                    .put("order", 2),
            ),
    ).toString()

    private fun txMusicu(dataJson: String): String =
        "https://u.y.qq.com/cgi-bin/musicu.fcg?data=" + URLEncoder.encode(dataJson, "UTF-8")

    private fun failedArtists(page: Int, reason: String) =
        ArtistPage(emptyList(), page, false, error = reason)

    private fun failedAlbums(page: Int, reason: String) =
        AlbumPage(emptyList(), page, false, error = reason)

    private fun failedTracks(page: Int, reason: String) =
        TrackPage(emptyList(), page, false, error = reason)

    private fun joinNames(arr: JSONArray?, key: String): String {
        if (arr == null) return ""
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString(key) }
            .filter { it.isNotBlank() }
            .joinToString("、")
    }

    private fun mgAvatar(raw: Any?): String {
        val arr = raw as? JSONArray ?: return https(raw?.toString().orEmpty())
        var best = ""
        for (i in 0 until arr.length()) {
            val img = arr.optJSONObject(i)?.optString("img").orEmpty()
            if (img.length > best.length) best = img
        }
        return https(best)
    }

    private fun https(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isBlank() || trimmed == "null") return ""
        return trimmed.replaceFirst("http://", "https://")
    }

    private fun jsonId(obj: JSONObject, key: String): String {
        val raw = obj.opt(key) ?: return ""
        return when (raw) {
            is Number -> raw.toLong().toString()
            else -> raw.toString().takeIf { it.isNotBlank() && it != "null" }.orEmpty()
        }
    }

    private fun jsonInt(obj: JSONObject?, key: String): Int {
        if (obj == null) return 0
        return when (val raw = obj.opt(key)) {
            is Number -> raw.toInt()
            is String -> raw.toIntOrNull() ?: 0
            else -> 0
        }
    }

    private fun rootOf(text: String): JSONObject? =
        text.trim().takeIf { it.startsWith("{") }?.let { runCatching { JSONObject(it) }.getOrNull() }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun md5(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private val WY_HEADERS = mapOf(
        "Referer" to "https://music.163.com/",
        "Origin" to "https://music.163.com",
    )
    private val TX_HEADERS = mapOf("Referer" to "https://y.qq.com/")
    private val MG_HEADERS = mapOf(
        "Referer" to "https://music.migu.cn/",
        "channel" to "0146921",
    )

    private val client = OnlineHttp.client(connectSeconds = 10, readSeconds = 15, callSeconds = 20)

    private fun httpGet(url: String, headers: Map<String, String> = emptyMap()): String {
        val b = Request.Builder()
            .url(url)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36",
            )
        headers.forEach { (k, v) -> b.header(k, v) }
        return responseText(client.newCall(b.build()).execute())
    }
}
