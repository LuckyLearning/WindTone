package com.luckylearning.windtone.data.online

import org.json.JSONObject

/**
 * 在线封面地址的归一（纯函数，可单测）。
 *
 * 列表里「有的歌有图、有的没有」不是单一原因，这里按已经对上的几条分开处理：
 *
 * 1. **酷我 `pic.web` 不是图片。** 榜单和歌单把
 *    `http://artistpicserver.kuwo.cn/pic.web?...&rid=` 直接写进 `coverUrl`。
 *    它的响应体是一行图片 URL 文本。旧的下载把它当 JPEG 解码，必然失败，
 *    所以酷我榜单 / 歌单封面一直是占位，搜索（coverUrl 为空、会再请求一次）却有图。
 * 2. **`{size}` 模板。** 酷狗的 `Image` / `album_sizable_cover` 带 `{size}`，
 *    不替换就是 404。搜索在 [com.luckylearning.windtone.data.online.BuiltInSearch.kgCover]
 *    里替换过，榜单以前没走那条。
 * 3. **明文 http 被 CDN 拒绝。** 酷狗、QQ、咪咕的图床对 `http://` 经常 403，https 才稳定。
 *    酷我要按主机拆开（2026-11-25 对歌单列表实拉）：
 *    `img1.kuwo.cn` 的 https 返回 JPEG；`img1.kwcdn.kuwo.cn` 的 https 证书主机名对不上
 *    （Hostname mismatch），只有 http 能下到图。歌单解析以前把这两种都改成 https，
 *    kwcdn 那一批就停在占位图。这里按主机把协议改对，已经存成错误协议的地址也会在下载前改回来。
 * 4. **缺 Referer。** QQ 歌词接口已经带 `Referer: https://y.qq.com/`，
 *    同站的 `y.gtimg.cn` 封面不带就会间歇 403。酷狗、咪咕同样。
 * 5. **网易云原图过大。** `*.music.126.net` 不带 `param=宽y高` 时给的是原图（4~10MB），
 *    超过单张封面 4MB 上限会被判失败 → 歌手 / 榜单停在占位图，统一补 `param=720y720`。
 */
internal object OnlineCoverUrls {

    fun isKuwoResolver(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val u = url.lowercase()
        return "artistpicserver.kuwo.cn" in u && "pic.web" in u
    }

    /**
     * 从酷我 `pic.web` 地址里取出 `rid`。
     *
     * 歌单封面只有这个地址（没有 `OnlineTrack.songId` 可借），所以解析要能从 URL 自取。
     * 只接受纯数字，避免把 `rid=` 后面的其他参数（或空串）当 id 去请求。
     */
    fun kuwoRid(url: String?): String? {
        if (!isKuwoResolver(url)) return null
        val raw = url?.substringAfter("rid=", "").orEmpty()
            .substringBefore("&")
            .substringBefore("#")
            .trim()
        return raw.takeIf { it.isNotEmpty() && it.all { ch -> ch in '0'..'9' } }
    }

    /**
     * 能直接当图片下的地址。解析端点、空串、非 http 返回 null，
     * 调用方再决定要不要走酷我的二次请求。
     */
    fun normalizeImage(url: String?): String? {
        var u = url?.trim().orEmpty()
        if (u.isEmpty()) return null
        if (u.startsWith("//")) u = "https:$u"
        if (isKuwoResolver(u)) return null
        if (u.contains("{size}")) u = u.replace("{size}", "480")
        if (!u.startsWith("http://") && !u.startsWith("https://")) return null
        return withWySizeParam(upgradeKnownCdn(u))
    }

    /** 封面字段优先，没有再用 raw 里的 `img`。两边都是解析端点时返回 null。 */
    fun directImage(coverUrl: String?, rawImg: String?): String? =
        normalizeImage(coverUrl) ?: normalizeImage(rawImg)

    /**
     * 酷狗「只有 albumId / hash、没有封面地址」时的真实封面解析（v1.3.77）。
     *
     * ⚠️ 以前的 `imge.kugou.com/stdmusic/480/{albumId}.jpg` 实测是**默认黑胶占位图**：
     * 任何专辑号都返回同一张 17853 字节的黑胶唱片图，看起来「有图」，实际全是占位。
     * 真实封面路径带日期目录与随机文件名，只能从官方接口拿：
     *  - 专辑接口 `album/info` 的 `data.imgurl`（如 `.../stdmusic/{size}/20261211/xxx.jpg`）；
     *  - 歌曲接口 `getSongInfo` 的 `album_img`（无专辑号时兜底）。
     * 两者都是 `{size}` 模板，交给 [normalizeImage] 展开成 480 并升到 https。
     */
    fun kugouAlbumInfoUrl(albumId: String?): String? {
        val id = albumId?.trim().orEmpty()
        if (id.isEmpty() || id == "0" || !id.all { ch -> ch in '0'..'9' }) return null
        return "http://mobilecdn.kugou.com/api/v3/album/info?albumid=$id&version=9108"
    }

    fun kugouSongInfoUrl(hash: String?): String? {
        val h = hash?.trim().orEmpty()
        // 酷狗 hash 是 32 位十六进制；太短 / 带别的字符只可能是坏数据
        if (h.length < 16 || !h.all { ch -> ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F' }) return null
        return "http://m.kugou.com/app/i/getSongInfo.php?cmd=playInfo&hash=$h"
    }

    /** 解析专辑接口返回的 JSON，取出真实封面模板地址。 */
    fun parseKugouAlbumCover(json: String?): String? {
        val root = runCatching { JSONObject(json.orEmpty()) }.getOrNull() ?: return null
        val data = root.optJSONObject("data") ?: return null
        return kugouJsonUrl(data.optString("imgurl"))
    }

    /** 解析歌曲信息接口返回的 JSON，用 `album_img` 兜底。 */
    fun parseKugouSongCover(json: String?): String? {
        val root = runCatching { JSONObject(json.orEmpty()) }.getOrNull() ?: return null
        return kugouJsonUrl(root.optString("album_img"))
    }

    /**
     * 酷狗接口 JSON 里的 `/` 写成 `\/`，Android 的 org.json 解出来会变成连续多个斜杠
     * （实测 `stdmusic\/{size}\/x.jpg` → `stdmusic//{size}//x.jpg`，scheme 也变成 `http:////`）。
     * 先把转义与重复斜杠收拢回正常形态，再交给 [normalizeImage] 展开模板、升 https。
     */
    /** 转义折叠：多个连续斜杠收成一个。封面地址逐条解析，正则只编译一次 */
    private val MULTI_SLASH = Regex("/{2,}")

    private fun kugouJsonUrl(raw: String?): String? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        val collapsed = s.replace("\\/", "/").replace(MULTI_SLASH, "/")
        val fixed = when {
            collapsed.startsWith("https:/") -> "https://" + collapsed.removePrefix("https:/")
            collapsed.startsWith("http:/") -> "http://" + collapsed.removePrefix("http:/")
            else -> collapsed
        }
        return normalizeImage(fixed)
    }

    fun refererFor(url: String): String? {
        val host = hostOf(url)
        return when {
            host.endsWith("qq.com") || host.endsWith("gtimg.cn") -> "https://y.qq.com/"
            host.endsWith("kugou.com") -> "https://www.kugou.com/"
            host.endsWith("migu.cn") -> "https://music.migu.cn/"
            host.endsWith("kuwo.cn") -> "http://www.kuwo.cn/"
            else -> null
        }
    }

    fun hostOf(url: String): String {
        val rest = url.substringAfter("://", url)
        return rest.substringBefore("/").substringBefore(":").lowercase()
    }

    /** JPEG / PNG / GIF / WEBP / BMP 魔数。文本 URL 和 HTML 错误页都不是。 */
    fun looksLikeImage(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) return true
        if (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte()) return true
        if (bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte()) return true
        if (bytes[0] == 'B'.code.toByte() && bytes[1] == 'M'.code.toByte()) return true
        if (bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        ) return true
        return false
    }

    /**
     * 酷我 `pic.web` 的正文是一行 URL。图片魔数、HTML、多行都不当成地址，避免把错误页再请求一遍。
     */
    fun textUrl(bytes: ByteArray): String? {
        if (looksLikeImage(bytes) || bytes.size > 2048) return null
        val text = runCatching { bytes.toString(Charsets.ISO_8859_1).trim() }.getOrNull() ?: return null
        if (text.isEmpty() || text.length > 2048) return null
        if ('\n' in text || '\r' in text || '<' in text || ' ' in text) return null
        if (!text.startsWith("http://") && !text.startsWith("https://")) return null
        return normalizeImage(text)
    }

    /**
     * 网易云图床：不带 `param=宽y高` 时返回的是**原图**（热门歌手头像 / 新碟封面实测
     * 4.2~10MB），超过 [OnlineCover] 单张封面 4MB 的上限会被判失败 —— 网易云的歌手列表、
     * 榜单曲目因此停在首字占位图。统一补 `param=720y720`（实测 10MB 原图降到 ~0.6MB）；
     * 地址里已有 `param=` 的原样保留。
     */
    private fun withWySizeParam(url: String): String {
        if (!hostOf(url).endsWith("music.126.net")) return url
        if (url.contains("param=", ignoreCase = true)) return url
        val sep = if ('?' in url) '&' else '?'
        return "$url${sep}param=720y720"
    }

    /**
     * 按图床主机改协议。
     *
     * - `*.kwcdn.kuwo.cn`：证书不含这个主机名，https 握手失败，强制 http。
     * - `img*.kuwo.cn`（不含 kwcdn）：http 经常超时，https 能下到 JPEG，强制 https。
     * - 酷狗 / QQ / 咪咕 / 网易云：明文 http 经常 403 或超时，升到 https。
     * 其它主机保持原样。已经是目标协议的地址不会被改坏。
     */
    private fun upgradeKnownCdn(url: String): String {
        val host = hostOf(url)
        val scheme = when {
            host.endsWith("kwcdn.kuwo.cn") -> "http"
            host.startsWith("img") && host.endsWith("kuwo.cn") -> "https"
            host.endsWith("kugou.com") || host.endsWith("qq.com") ||
                host.endsWith("gtimg.cn") || host.endsWith("migu.cn") ||
                host.endsWith("music.126.net") -> "https"
            else -> return url
        }
        val rest = url.substringAfter("://", missingDelimiterValue = "")
        if (rest.isEmpty()) return url
        return "$scheme://$rest"
    }
}
