package com.luckylearning.windtone.data.online

import android.util.Base64
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random

/**
 * 在线歌曲评论区——照洛雪 `src/screens/Comment` + `src/utils/musicSdk/<源>/comment.js` 移植。
 *
 * ## 为什么不用脚本音源
 * 洛雪自定义脚本协议只有 `musicUrl` / `lyric` / `pic` 三个 action，**没有评论**；
 * 评论走的是内置音源各家的 `comment.js`。本文件就是那五份 JS 的 Kotlin 对应实现，
 * URL / 参数 / 加密必须逐字对齐，自改逻辑会「接口 200 但永远空列表」。
 *
 * ## 平台 ID 从哪来
 * 播放中的曲目是 [OnlineTrack]，`stableKey = lx:<源>:<id>`。评论需要的平台字段
 * （酷狗 hash、酷我 songmid、QQ topid、网易 songmid、咪咕 songId）都在 `raw` 里，
 * 由 BuiltInSearch 落库时保留。取不到对应字段就返回 null，界面显示「该歌曲暂无评论」。
 *
 * ## 只读
 * 与洛雪一致：只取列表（热门 / 最新），不点赞、不发表。
 */
object OnlineComments {

    /** 评论列表项：字段与洛雪 `Comment` 一一对应 */
    data class Comment(
        val id: String,
        val text: String,
        val userName: String,
        val avatar: String? = null,
        val userId: String? = null,
        val timeStr: String? = null,
        val location: String? = null,
        val likedCount: Int? = null,
        val replyNum: Int? = null,
        val images: List<String> = emptyList(),
        val reply: List<Comment> = emptyList(),
    )

    /** 一页结果：字段与洛雪 `CommentInfo` 一一对应 */
    data class Page(
        val source: String,
        val comments: List<Comment>,
        val total: Int,
        val page: Int,
        val limit: Int,
        val maxPage: Int,
    )

    enum class Kind { HOT, NEW }

    open class CommentException(message: String, cause: Throwable? = null) : Exception(message, cause)

    private val client = OnlineHttp.client(connectSeconds = 12, readSeconds = 15, callSeconds = 20)

    private const val MAX_RETRIES = 2

    /** 评论接口统一入口：识别不了源 / 取不到平台 ID 时返回 null（不是抛异常） */
    suspend fun load(track: OnlineTrack, kind: Kind, page: Int, limit: Int): Page? =
        withContext(Dispatchers.IO) {
            // runCatchingCancellable：普通 runCatching 会把 CancellationException 吞成
            // Result.failure，用户切页时协程收不到取消，白等一轮网络超时。
            runCatchingCancellable {
                retryComment(MAX_RETRIES) {
                    runCatchingCancellable { dispatch(track, kind, page, limit) }
                        .getOrElse { throw wrapError(it) }
                }
            }.getOrElse { if (it is UnsupportedComment) null else throw it }
        }

    private fun dispatch(track: OnlineTrack, kind: Kind, page: Int, limit: Int): Page =
        when (track.sourceId) {
            "kg" -> kg(track, kind, page, limit)
            "kw" -> kw(track, kind, page, limit)
            "tx" -> tx(track, kind, page, limit)
            "wy" -> wy(track, kind, page, limit)
            "mg" -> mg(track, kind, page, limit)
            else -> throw UnsupportedComment()
        }

    private fun wrapError(t: Throwable): Throwable = when (t) {
        is CommentException, is CancellationException -> t
        else -> CommentException("获取评论失败", t)
    }

    /** 照洛雪 comment.js：失败最多重试 2 次（共 3 次请求）；取消与「不支持」不重试 */
    internal suspend fun <T> retryComment(times: Int, block: suspend () -> T): T {
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (e is UnsupportedComment || attempt >= times) throw e
                attempt++
                delay(180L * attempt)
            }
        }
    }

    private class UnsupportedComment : CommentException("该歌曲暂不支持评论")

    // ---------------------------------------------------------------- 酷狗
    // 洛雪：m.comment.service.kugou.com/r/v1/rank/{newest|topliked}
    // 签名：keyparam + 排序后的参数拼接 + body + keyparam，取 MD5
    private fun kg(track: OnlineTrack, kind: Kind, page: Int, limit: Int): Page {
        val raw = rawOf(track)
        // 洛雪 getHotComment({ hash })：评论接口要的是文件 hash，不是 Audioid
        val hash = raw.optString("hash").ifBlank { raw.optString("strMediaMid") }
        if (hash.isBlank()) throw UnsupportedComment()
        val path = if (kind == Kind.HOT) "topliked" else "newest"
        val params = listOf(
            "dfid" to "0",
            "mid" to "16249512204336365674023395779019",
            "clienttime" to System.currentTimeMillis().toString(),
            "uuid" to "0",
            "extdata" to hash,
            "appid" to "1005",
            "code" to "fc4be23b4e972707f36b8a828a93ba8a",
            "schash" to hash,
            "clientver" to "11409",
            "p" to page.toString(),
            "clienttoken" to "",
            "pagesize" to limit.toString(),
            "ver" to "10",
            "kugouid" to "0",
        )
        val query = params.joinToString("&") { "${it.first}=${it.second}" }
        val url = "http://m.comment.service.kugou.com/r/v1/rank/$path?$query&signature=${kgSign(query)}"
        val body = getJson(url, mapOf("User-Agent" to KG_UA))
        if (body.optInt("err_code", -1) != 0) throw CommentException("获取评论失败")
        val total = body.optInt("count")
        val list = body.optJSONArray("list")
        return Page(
            source = "kg",
            comments = kgComments(list),
            total = total,
            page = page,
            limit = limit,
            maxPage = maxOf(1, (total + limit - 1) / limit),
        )
    }

    private fun kgComments(list: org.json.JSONArray?): List<Comment> {
        if (list == null) return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val item = list.optJSONObject(i) ?: return@mapNotNull null
            val content = item.optString("content")
            if (content.isBlank() && item.optJSONArray("images") == null) return@mapNotNull null
            // 洛雪把「被回复的评论」翻转成一条 reply 楼：pcontent/puser 作为主项
            val pcontent = item.optString("pcontent")
            if (pcontent.isNotBlank()) {
                val main = Comment(
                    id = "p_${item.optString("id")}",
                    text = decodeName(pcontent),
                    userName = item.optString("puser"),
                    userId = item.optString("puser_id"),
                )
                return@mapNotNull main.copy(
                    reply = main.reply + Comment(
                        id = item.optString("id"),
                        text = decodeName(content),
                        userName = item.optString("user_name"),
                        avatar = item.optString("user_pic").takeIf { it.isNotBlank() },
                        userId = item.optString("user_id"),
                        likedCount = item.optJSONObject("like")?.optInt("likenum"),
                        timeStr = item.optLong("addtime").takeIf { it > 0 }?.let(::formatTime),
                        images = kgImages(item),
                    ),
                )
            }
            Comment(
                id = item.optString("id"),
                text = decodeName(content),
                userName = item.optString("user_name"),
                avatar = item.optString("user_pic").takeIf { it.isNotBlank() },
                userId = item.optString("user_id"),
                likedCount = item.optJSONObject("like")?.optInt("likenum"),
                replyNum = item.optInt("reply_num").takeIf { it > 0 },
                timeStr = item.optLong("addtime").takeIf { it > 0 }?.let(::formatTime),
                location = item.optString("location").takeIf { it.isNotBlank() },
                images = kgImages(item),
            )
        }
    }

    private fun kgImages(item: JSONObject): List<String> =
        item.optJSONArray("images")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("url")?.takeIf { u -> u.isNotBlank() } }
        } ?: emptyList()

    private fun kgSign(query: String): String {
        val parts = query.split('&').sorted()
        return md5Hex(KG_KEY + parts.joinToString("") + KG_KEY)
    }

    // ---------------------------------------------------------------- 酷我
    // 洛雪：ncomment.kuwo.cn/com.s?type=get_comment|get_rec_comment
    private fun kw(track: OnlineTrack, kind: Kind, page: Int, limit: Int): Page {
        val songmid = track.songId.ifBlank { rawOf(track).optString("songmid") }
        if (songmid.isBlank()) throw UnsupportedComment()
        val type = if (kind == Kind.HOT) "get_rec_comment" else "get_comment"
        val url = "http://ncomment.kuwo.cn/com.s?f=web&type=$type&aapiver=1" +
            "&prod=kwplayer_ar_10.5.2.0&digest=15&sid=$songmid" +
            "&start=${limit * (page - 1)}&msgflag=1&count=$limit&newver=3&uid=0"
        val body = getJson(url, mapOf("User-Agent" to KW_UA))
        if (body.optString("code") != "200") throw CommentException("获取评论失败")
        val hot = kind == Kind.HOT
        val total = body.optInt(if (hot) "hot_comments_counts" else "comments_counts")
        val list = body.optJSONArray(if (hot) "hot_comments" else "comments")
        return Page(
            source = "kw",
            comments = kwComments(list),
            total = total,
            page = page,
            limit = limit,
            maxPage = maxOf(1, (total + limit - 1) / limit),
        )
    }

    private fun kwComments(list: org.json.JSONArray?): List<Comment> {
        if (list == null) return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val item = list.optJSONObject(i) ?: return@mapNotNull null
            val image = item.optString("mpic").takeIf { it.isNotBlank() }
            Comment(
                id = item.optString("id"),
                text = item.optString("msg"),
                userName = item.optString("u_name"),
                avatar = item.optString("u_pic").takeIf { it.isNotBlank() },
                userId = item.optString("u_id"),
                likedCount = item.optInt("like_num"),
                timeStr = item.optString("time").toLongOrNull()?.times(1000)?.let(::formatTime),
                images = listOfNotNull(image?.let(::urlDecode)),
                reply = item.optJSONArray("child_comments")?.let { arr ->
                    (0 until arr.length()).mapNotNull { j ->
                        val c = arr.optJSONObject(j) ?: return@mapNotNull null
                        Comment(
                            id = c.optString("id"),
                            text = c.optString("msg"),
                            userName = c.optString("u_name"),
                            avatar = c.optString("u_pic").takeIf { it.isNotBlank() },
                            userId = c.optString("u_id"),
                            likedCount = c.optInt("like_num"),
                            timeStr = c.optString("time").toLongOrNull()?.times(1000)?.let(::formatTime),
                            images = listOfNotNull(c.optString("mpic").takeIf { it.isNotBlank() }),
                        )
                    }
                } ?: emptyList(),
            )
        }
    }

    // ---------------------------------------------------------------- QQ音乐
    // 洛雪：最新走 fcg_global_comment_h5.fcg(cmd=8)，热门走 musicu.fcg(GetHotCommentList)
    // topid 不是搜索结果的 songId，是 musicInfo 接口换来的——raw 里没存就现查一次
    private fun tx(track: OnlineTrack, kind: Kind, page: Int, limit: Int): Page {
        val raw = rawOf(track)
        val songmid = raw.optString("songmid").ifBlank { track.songId }
        if (songmid.isBlank()) throw UnsupportedComment()
        val topid = raw.optString("songId").takeIf { it.isNotBlank() }
            ?: txTopId(songmid)
            ?: throw UnsupportedComment()
        return if (kind == Kind.HOT) txHot(topid, page, limit) else txNew(topid, page, limit)
    }

    private fun txNew(topid: String, page: Int, limit: Int): Page {
        val form = mapOf(
            "uin" to "0", "format" to "json", "cid" to "205360772", "reqtype" to "2",
            "biztype" to "1", "topid" to topid, "cmd" to "8", "needmusiccrit" to "1",
            "pagenum" to (page - 1).toString(), "pagesize" to limit.toString(),
        )
        val body = postForm("http://c.y.qq.com/base/fcgi-bin/fcg_global_comment_h5.fcg", form,
            mapOf("User-Agent" to TX_UA))
        if (body.optInt("code", -1) != 0) throw CommentException("获取评论失败")
        val comment = body.optJSONObject("comment") ?: throw CommentException("获取评论失败")
        val total = comment.optInt("commenttotal")
        return Page(
            source = "tx",
            comments = txNewComments(comment.optJSONArray("commentlist")),
            total = total,
            page = page,
            limit = limit,
            maxPage = maxOf(1, (total + limit - 1) / limit),
        )
    }

    private fun txHot(topid: String, page: Int, limit: Int): Page {
        val payload = JSONObject().apply {
            put("comm", JSONObject().apply {
                put("cv", 4747474); put("ct", 24); put("format", "json")
                put("inCharset", "utf-8"); put("outCharset", "utf-8"); put("notice", 0)
                put("platform", "yqq.json"); put("needNewCode", 1); put("uin", 0)
            })
            put("req", JSONObject().apply {
                put("module", "music.globalComment.CommentRead")
                put("method", "GetHotCommentList")
                put("param", JSONObject().apply {
                    put("BizType", 1); put("BizId", topid); put("LastCommentSeqNo", "")
                    put("PageSize", limit); put("PageNum", page - 1); put("HotType", 1)
                    put("WithAirborne", 0); put("PicEnable", 1)
                })
            })
        }.toString()
        val body = postJson("https://u.y.qq.com/cgi-bin/musicu.fcg", payload, mapOf(
            "User-Agent" to TX_HOT_UA,
            "referer" to "https://y.qq.com/",
            "origin" to "https://y.qq.com",
        ))
        if (body.optInt("code", -1) != 0 || body.optJSONObject("req")?.optInt("code", -1) != 0) {
            throw CommentException("获取热门评论失败")
        }
        val comment = body.optJSONObject("req")?.optJSONObject("data")?.optJSONObject("CommentList")
            ?: throw CommentException("获取热门评论失败")
        val total = comment.optInt("Total")
        return Page(
            source = "tx",
            comments = txHotComments(comment.optJSONArray("Comments")),
            total = total,
            page = page,
            limit = limit,
            maxPage = maxOf(1, (total + limit - 1) / limit),
        )
    }

    /** 照洛雪 tx/musicInfo.js：songmid → topid（songId） */
    private fun txTopId(songmid: String): String? {
        val url = "https://c.y.qq.com/v8/fcg-bin/fcg_play_single_song.fcg?" +
            "songmid=$songmid&format=json&platform=yqq.json&neededMCRC=0"
        val body = runCatching { getJson(url, mapOf("User-Agent" to TX_UA, "referer" to "https://y.qq.com/")) }
            .getOrNull() ?: return null
        val data = body.optJSONArray("data")?.optJSONObject(0) ?: return null
        return data.optString("id").takeIf { it.isNotBlank() && it != "0" }
    }

    private fun txNewComments(list: org.json.JSONArray?): List<Comment> {
        if (list == null) return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val item = list.optJSONObject(i) ?: return@mapNotNull null
            val rootId = item.optString("rootcommentid")
            val commentId = item.optString("commentid")
            val isRoot = rootId == commentId
            val time = item.optString("time").let { if (it.length >= 10) it.toLongOrNull()?.times(1000) else null }
            Comment(
                id = "${rootId}_$commentId",
                text = replaceTxEmoji(item.optString("rootcommentcontent")).replace("\\n", "\n"),
                userName = item.optString("rootcommentnick").removePrefix("/"),
                avatar = item.optString("avatarurl").takeIf { it.isNotBlank() },
                userId = item.optString("encrypt_rootcommentuin"),
                likedCount = item.optInt("praisenum"),
                timeStr = if (isRoot) time?.let(::formatTime) else null,
                reply = item.optJSONArray("middlecommentcontent")?.let { arr ->
                    (0 until arr.length()).mapNotNull { j ->
                        val c = arr.optJSONObject(j) ?: return@mapNotNull null
                        Comment(
                            id = "sub_${rootId}_${c.optString("subcommentid")}",
                            text = replaceTxEmoji(c.optString("subcommentcontent")).replace("\\n", "\n"),
                            userName = c.optString("replynick").removePrefix("/"),
                            avatar = c.optString("avatarurl").takeIf { it.isNotBlank() },
                            userId = c.optString("encrypt_replyuin"),
                            likedCount = c.optInt("praisenum"),
                        )
                    }
                } ?: emptyList(),
            )
        }
    }

    private fun txHotComments(list: org.json.JSONArray?): List<Comment> {
        if (list == null) return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val item = list.optJSONObject(i) ?: return@mapNotNull null
            val seq = item.optString("SeqNo")
            val time = item.optString("PubTime").toLongOrNull()?.times(1000)
            Comment(
                id = "${seq}_${item.optString("CmId")}",
                text = replaceTxEmoji(item.optString("Content")).replace("\\n", "\n"),
                userName = item.optString("Nick"),
                avatar = item.optString("Avatar").takeIf { it.isNotBlank() },
                userId = item.optString("EncryptUin"),
                likedCount = item.optInt("PraiseNum"),
                location = item.optString("Location").takeIf { it.isNotBlank() },
                timeStr = time?.let(::formatTime),
                images = listOfNotNull(item.optString("Pic").takeIf { it.isNotBlank() }),
                reply = item.optJSONArray("SubComments")?.let { arr ->
                    (0 until arr.length()).mapNotNull { j ->
                        val c = arr.optJSONObject(j) ?: return@mapNotNull null
                        val t = c.optString("PubTime").toLongOrNull()?.times(1000)
                        Comment(
                            id = "sub_${c.optString("SeqNo")}_${c.optString("CmId")}",
                            text = replaceTxEmoji(c.optString("Content")).replace("\\n", "\n"),
                            userName = c.optString("Nick"),
                            avatar = c.optString("Avatar").takeIf { it.isNotBlank() },
                            userId = c.optString("EncryptUin"),
                            likedCount = c.optInt("PraiseNum"),
                            timeStr = t?.let(::formatTime),
                            images = listOfNotNull(c.optString("Pic").takeIf { it.isNotBlank() }),
                        )
                    }
                } ?: emptyList(),
            )
        }
    }

    // ---------------------------------------------------------------- 网易云
    // 洛雪：music.163.com/weapi/comment/resource/comments/get，表单经 weapi 加密
    private fun wy(track: OnlineTrack, kind: Kind, page: Int, limit: Int): Page {
        val songmid = track.songId.ifBlank { rawOf(track).optString("songmid") }
        if (songmid.isBlank()) throw UnsupportedComment()
        val rid = "R_SO_4_$songmid"
        val form = if (kind == Kind.HOT) {
            weapi(mapOf(
                "rid" to rid, "limit" to limit, "offset" to limit * (page - 1),
                "beforeTime" to System.currentTimeMillis().toString(),
            ))
        } else {
            weapi(mapOf(
                "cursor" to System.currentTimeMillis(), "offset" to 0, "orderType" to 1,
                "pageNo" to page, "pageSize" to limit, "rid" to rid, "threadId" to rid,
            ))
        }
        val body = postForm(
            if (kind == Kind.HOT) "https://music.163.com/weapi/v1/resource/hotcomments/$rid"
            else "https://music.163.com/weapi/comment/resource/comments/get",
            form,
            mapOf(
                "User-Agent" to WY_UA,
                "origin" to "https://music.163.com",
                "referer" to "https://music.163.com/",
            ),
        )
        if (body.optInt("code", -1) != 200) throw CommentException("获取评论失败")
        val data = if (kind == Kind.HOT) body else body.optJSONObject("data") ?: body
        val total = data.optInt(if (kind == Kind.HOT) "total" else "totalCount")
        val list = data.optJSONArray(if (kind == Kind.HOT) "hotComments" else "comments")
        return Page(
            source = "wy",
            comments = wyComments(list),
            total = total,
            page = page,
            limit = limit,
            maxPage = maxOf(1, (total + limit - 1) / limit),
        )
    }

    private fun wyComments(list: org.json.JSONArray?): List<Comment> {
        if (list == null) return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val item = list.optJSONObject(i) ?: return@mapNotNull null
            val user = item.optJSONObject("user")
            val own = Comment(
                id = item.optString("commentId"),
                text = replaceWyEmoji(item.optString("content")),
                userName = user?.optString("nickname").orEmpty(),
                avatar = user?.optString("avatarUrl")?.takeIf { it.isNotBlank() },
                userId = user?.optString("userId"),
                likedCount = item.optInt("likedCount"),
                timeStr = item.optLong("time").takeIf { it > 0 }?.let(::formatTime),
                location = item.optJSONObject("ipLocation")?.optString("location")?.takeIf { it.isNotBlank() },
            )
            // 洛雪把「回复某条评论」翻成主项 = 被回复内容，reply[0] = 本条内容
            val replied = item.optJSONArray("beReplied")?.optJSONObject(0)
            if (replied != null) {
                val ru = replied.optJSONObject("user")
                own.copy(
                    id = "${own.id}_r",
                    text = replaceWyEmoji(replied.optString("content")),
                    userName = ru?.optString("nickname").orEmpty(),
                    avatar = ru?.optString("avatarUrl")?.takeIf { it.isNotBlank() },
                    userId = ru?.optString("userId"),
                    timeStr = null,
                    location = replied.optJSONObject("ipLocation")?.optString("location")?.takeIf { it.isNotBlank() },
                    reply = listOf(own),
                )
            } else own
        }
    }

    // ---------------------------------------------------------------- 咪咕
    // 洛雪：MIGUM3.0/user/comment/stack/v1.0，翻页靠上一页最后一条 commentId（游标）
    private fun mg(track: OnlineTrack, kind: Kind, page: Int, limit: Int): Page {
        val songId = track.songId.ifBlank { rawOf(track).optString("songId") }
        if (songId.isBlank()) throw UnsupportedComment()
        val hot = kind == Kind.HOT
        val extra = if (hot) "&hotCommentStart=${limit * (page - 1)}"
        else "&commentId=" + (mgCursor[track.stableKey + kind] ?: "")
        val url = "https://app.c.nf.migu.cn/MIGUM3.0/user/comment/stack/v1.0?" +
            "pageSize=$limit&queryType=${if (hot) 2 else 1}&resourceId=$songId" +
            "&resourceType=2$extra"
        val body = getJson(url, mapOf("User-Agent" to MG_UA))
        if (body.optString("code") != "000000") throw CommentException("获取评论失败")
        val data = body.optJSONObject("data") ?: throw CommentException("获取评论失败")
        val total = data.optString(if (hot) "cfgHotCount" else "commentNums").toIntOrNull() ?: 0
        val list = data.optJSONArray(if (hot) "hotComments" else "comments")
        val comments = mgComments(list)
        // 最新评论用游标翻页：记住本页最后一条 id
        if (!hot && comments.isNotEmpty()) {
            mgCursor[track.stableKey + kind] = comments.last().id
        }
        return Page(
            source = "mg", comments = comments, total = total,
            page = page, limit = limit, maxPage = maxOf(1, (total + limit - 1) / limit),
        )
    }

    private val mgCursor = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** 换歌 / 下拉刷新时清游标——咪咕最新评论靠游标翻页，不清会跳到旧位置 */
    fun resetCursor(stableKey: String? = null) {
        synchronized(mgCursor) {
            if (stableKey == null) mgCursor.clear() else mgCursor.remove(stableKey + Kind.NEW)
        }
    }

    private fun mgComments(list: org.json.JSONArray?): List<Comment> {
        if (list == null) return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val item = list.optJSONObject(i) ?: return@mapNotNull null
            val user = item.optJSONObject("user")
            Comment(
                id = item.optString("commentId"),
                text = item.optString("commentInfo"),
                userName = user?.optString("nickName").orEmpty(),
                avatar = user?.let {
                    it.optString("middleIcon").ifBlank { it.optString("bigIcon") }
                        .ifBlank { it.optString("smallIcon") }
                }?.takeIf { it.isNotBlank() },
                userId = user?.optString("userId"),
                likedCount = item.optJSONObject("opNumItem")?.optInt("thumbNum"),
                replyNum = item.optInt("replyTotalCount").takeIf { it > 0 },
                timeStr = item.optString("commentTime").toLongOrNull()?.let(::formatTime),
                reply = item.optJSONArray("replyComments")?.let { arr ->
                    (0 until arr.length()).mapNotNull { j ->
                        val c = arr.optJSONObject(j) ?: return@mapNotNull null
                        val cu = c.optJSONObject("user")
                        Comment(
                            id = c.optString("replyId"),
                            text = c.optString("replyInfo"),
                            userName = cu?.optString("nickName").orEmpty(),
                            avatar = cu?.let {
                                it.optString("middleIcon").ifBlank { it.optString("bigIcon") }
                                    .ifBlank { it.optString("smallIcon") }
                            }?.takeIf { it.isNotBlank() },
                            userId = cu?.optString("userId"),
                            timeStr = c.optString("replyTime").toLongOrNull()?.let(::formatTime),
                        )
                    }
                } ?: emptyList(),
            )
        }
    }

    // ---------------------------------------------------------------- 公共工具

    internal fun rawOf(track: OnlineTrack): JSONObject =
        runCatching { JSONObject(track.raw) }.getOrDefault(JSONObject())

    internal fun decodeName(value: String): String = value
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").trim()

    private fun urlDecode(value: String): String = runCatching {
        java.net.URLDecoder.decode(value, "UTF-8")
    }.getOrDefault(value)

    private fun formatTime(timeMs: Long): String = runCatching {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(timeMs))
    }.getOrDefault("")

    internal fun md5Hex(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun b64(data: ByteArray): String = Base64.encodeToString(data, Base64.NO_WRAP)
    private fun b64Of(text: String): ByteArray = Base64.decode(text, Base64.NO_WRAP)

    /**
     * 照洛雪 `wy/utils/crypto.js` 的 weapi：
     * 1) secretKey = 16 位随机串
     * 2) params = AES(presetKey, AES(secretKey, JSON), CBC/PKCS7)
     * 3) encSecKey = RSA(secretKey 反转 + 左补零到 128 字节, NoPadding) 的 hex
     */
    internal fun weapi(obj: Map<String, Any?>): Map<String, String> {
        val text = JSONObject(obj).toString()
        // 洛雪：secretKey = String(Math.random()).substring(2, 18)（16 位数字串）
        val secretKey = (0 until 16).joinToString("") { Random.nextInt(10).toString() }
        val first = aesCbc(b64(text.toByteArray(Charsets.UTF_8)), WY_PRESET_KEY, WY_IV)
        // 洛雪 aesEncrypt(..., btoa(secretKey), iv)：JS 侧 btoa 后 native 再 base64 decode，
        // 到 AES 里就是 secretKey 原文字节——这里直接传原文字符串即可。
        val params = aesCbc(
            b64(first.toByteArray(Charsets.US_ASCII)),
            secretKey,
            WY_IV,
        )
        val reversed = secretKey.toByteArray(Charsets.US_ASCII).reversedArray()
        val padded = ByteArray(128 - reversed.size) + reversed
        val encSecKey = rsaNoPadding(padded).joinToString("") { "%02x".format(it) }
        return mapOf("params" to params, "encSecKey" to encSecKey)
    }

    /**
     * 网易 eapi：歌单详情等接口走 `/eapi/batch`，参数是 AES/ECB 的 hex 串。
     * 照洛雪 `wy/utils/crypto.js`：签名 = md5("nobody" + path + "use" + body + "md5forencrypt")，
     * 明文 = path + "-36cd479b6b5-" + body + "-36cd479b6b5-" + 签名。
     * JS 侧 native crypto 对 ECB 做 PKCS7 补齐，这里用 PKCS5Padding 等价。
     */
    internal fun eapi(path: String, obj: Map<String, Any?>): Map<String, String> {
        val text = JSONObject(obj).toString()
        val digest = md5Hex("nobody$path" + "use$text" + "md5forencrypt")
        val plain = "$path-36cd479b6b5-$text-36cd479b6b5-$digest"
        // GetInstance 抑制：AES/ECB/PKCS5Padding 是**确定性**算法，任何 provider 算出的
        // 字节都完全一致，不存在"换 provider 结果不同"的风险（那正是这条 lint 要防的）。
        // 指定 "BC" 反而多一个 NoSuchProviderException 失败面，且部分 ROM 的 provider 名不同。
        @Suppress("GetInstance")
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(EAPI_KEY.toByteArray(Charsets.US_ASCII), "AES"),
        )
        return mapOf("params" to cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02X".format(it) })
    }

    private fun aesCbc(dataB64: String, key: String, iv: String): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS7Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key.toByteArray(Charsets.US_ASCII), "AES"),
            IvParameterSpec(iv.toByteArray(Charsets.US_ASCII)),
        )
        return b64(cipher.doFinal(b64Of(dataB64)))
    }

    private fun rsaNoPadding(data: ByteArray): ByteArray {
        val spec = X509EncodedKeySpec(b64Of(WY_PUBLIC_KEY_B64))
        val pub = java.security.KeyFactory.getInstance("RSA").generatePublic(spec) as RSAPublicKey
        val cipher = Cipher.getInstance("RSA/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, pub)
        return cipher.doFinal(data)
    }

    private fun getJson(url: String, headers: Map<String, String>): JSONObject {
        val request = Request.Builder().url(url).apply {
            headers.forEach { addHeader(it.key, it.value) }
        }.build()
        val text = client.newCall(request).execute().use { it.body?.string().orEmpty() }
        if (text.isBlank()) throw CommentException("评论接口返回空")
        return JSONObject(text)
    }

    private fun postForm(url: String, form: Map<String, String>, headers: Map<String, String>): JSONObject {
        val body = form.map { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }
            .joinToString("&").toRequestBody("application/x-www-form-urlencoded".toMediaType())
        val request = Request.Builder().url(url).post(body).apply {
            headers.forEach { addHeader(it.key, it.value) }
        }.build()
        val text = client.newCall(request).execute().use { it.body?.string().orEmpty() }
        if (text.isBlank()) throw CommentException("评论接口返回空")
        return JSONObject(text)
    }

    private fun postJson(url: String, json: String, headers: Map<String, String>): JSONObject {
        val request = Request.Builder().url(url)
            .post(json.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .apply { headers.forEach { addHeader(it.key, it.value) } }.build()
        val text = client.newCall(request).execute().use { it.body?.string().orEmpty() }
        if (text.isBlank()) throw CommentException("评论接口返回空")
        return JSONObject(text)
    }

    // QQ `[em]e400846[/em]` → emoji（洛雪 emojis 表的高频子集）
    private val txEmojis = mapOf(
        "e400846" to "😘", "e400874" to "😴", "e400825" to "😃", "e400847" to "😙",
        "e400835" to "😍", "e400873" to "😳", "e400836" to "😎", "e400867" to "😭",
        "e400832" to "😊", "e400837" to "😏", "e400875" to "😫", "e400831" to "😉",
        "e400855" to "😡", "e400823" to "😄", "e400862" to "😨", "e400844" to "😖",
        "e400841" to "😓", "e400830" to "😈", "e400828" to "😆", "e400833" to "😋",
        "e400822" to "😀", "e400843" to "😕", "e400829" to "😇", "e400824" to "😂",
        "e400834" to "😌", "e400877" to "😷", "e400408" to "👍", "e400414" to "👎",
    )
    private val txEmojiRegex = Regex("\\[em\\](e\\d+)\\[/em\\]")
    private fun replaceTxEmoji(text: String): String =
        txEmojiRegex.replace(text) { txEmojis[it.groupValues[1]] ?: "" }

    private val wyEmojis = listOf(
        "大笑" to "😃", "可爱" to "😊", "色" to "😍", "亲亲" to "😙", "惊恐" to "😱",
        "流泪" to "😭", "呆" to "😳", "哀伤" to "😔", "呲牙" to "😁", "撇嘴" to "😒",
        "怒" to "😡", "汗" to "😓", "痛苦" to "😖", "口罩" to "😷", "大哭" to "😂",
        "爱心" to "❤️", "心碎" to "💔", "强" to "👍", "弱" to "👎", "拜" to "🙏",
        "狗" to "🐶", "猫" to "🐱", "猪" to "🐷", "兔子" to "🐰", "礼物" to "🎁",
    )
    private fun replaceWyEmoji(text: String): String {
        var out = text
        wyEmojis.forEach { out = out.replace("[${it.first}]", it.second) }
        return out
    }

    private const val KG_KEY = "OIlwieks28dk2k092lksi2UIkp"
    private const val KG_UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/107.0.0.0 Safari/537.36"
    private const val KW_UA = "Dalvik/2.1.0 (Linux; U; Android 9;)"
    private const val TX_UA = "Mozilla/5.0 (compatible; MSIE 9.0; Windows NT 6.1; WOW64; Trident/5.0)"
    private const val TX_HOT_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/113.0.0.0 Safari/537.36"
    private const val MG_UA = "Mozilla/5.0 (iPhone; CPU iPhone OS 13_2_3 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/13.0.3 Mobile/15E148 Safari/604.1"
    private const val WY_UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/60.0.3112.90 Safari/537.36"
    private const val WY_IV = "0102030405060708"
    private const val WY_PRESET_KEY = "0CoJUm6Qyw8W8jud"
    private const val EAPI_KEY = "e82ckenh8dichen8"
    // 洛雪 wy/utils/crypto.js 的 publicKey（去掉 PEM 头尾后的 base64）
    private const val WY_PUBLIC_KEY_B64 =
        "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDgtQn2JZ34ZC28NWYpAUd98iZ37BUrX/" +
            "aKzmFbt7clFSs6sXqHauqKWqdtLkF2KexO40H1YTX8z2lSgBBOAxLsvaklV8k4cBFK9snQ" +
            "XE9/DDaFt6Rr7iVZMldczhC0JNgTz+SHXT6CBHuX3e9SdB1Ua44oncaTWz7OBGLbCiK45wIDAQAB"
}
