package com.luckylearning.windtone.data.online

/**
 * 从用户粘贴的文本中识别「一张在线歌单」：平台链接、`平台:id`、纯数字 ID 或分享口令。
 *
 * 只做纯文本解析，不发网络请求。支持五家平台常见的歌单分享链接形态：
 *  - 酷我：`kuwo.cn/playlist_detail/<id>`、`m.kuwo.cn/.../mylist_detail?id=<id>`
 *  - 酷狗：`kugou.com/yy/special/single/<id>.html`、`special.html?specialid=<id>`
 *  - QQ：`y.qq.com/n/ryqq/playlist/<id>`、`taoge.html?id=<id>`、`disstid=<id>`
 *  - 网易云：`music.163.com/playlist?id=<id>`、`music.163.com/#/playlist?id=<id>`
 *  - 咪咕：`music.migu.cn/v3/music/playlist/<id>`、`.../playlist/...?id=<id>`
 *
 * 无法识别时返回 null，调用方仍按普通关键词搜索处理。
 */
object SheetImport {

    data class Ref(val source: String, val id: String) {
        val sheetKey: String get() = "sheet:$source:$id"
    }

    private val SOURCES = setOf("kw", "kg", "tx", "mg", "wy")

    private val URL_RE = Regex("""https?://[^\s<>"'，。；！？）)】》]+""", RegexOption.IGNORE_CASE)

    private val EXPLICIT_RE = Regex(
        """(?i)(?<![a-z0-9])(?:sheet\s*[:：]\s*)?(kw|kg|tx|mg|wy)\s*[:：]\s*([a-z0-9_-]{1,64})(?![a-z0-9_])""",
    )

    private val ALIAS_COLON_RE = Regex(
        """(酷我音乐|酷我|酷狗音乐|酷狗|QQ音乐|qq音乐|网易云音乐|网易云|咪咕音乐|咪咕)\s*[:：]\s*([a-z0-9_-]{1,64})""",
        RegexOption.IGNORE_CASE,
    )

    private val LABELED_ID_RE = Regex(
        """(?i)(?:歌单\s*(?:id|编号|号)|(?:id|playlistid|disstid|specialid)|编号)\s*[:：=]?\s*([a-z0-9_-]{2,64})""",
    )

    private val LONG_NUMBER_RE = Regex("""\d{5,20}""")

    private val PURENUMBER_RE = Regex("""\d{1,20}""")

    fun parse(input: String, defaultSource: String = "kw"): Ref? {
        val text = input.trim()
        if (text.isEmpty()) return null
        val fallback = defaultSource.lowercase().takeIf { it in SOURCES } ?: "kw"

        // 1) 纯数字 ID：按当前平台打开
        if (PURENUMBER_RE.matches(text)) return Ref(fallback, text)

        // 2) 显式平台:id（含 sheet:kw:123）
        EXPLICIT_RE.find(text)?.let { m ->
            val source = m.groupValues[1].lowercase()
            val id = m.groupValues[2].trim()
            if (source in SOURCES && id.isNotEmpty()) return Ref(source, id)
        }
        ALIAS_COLON_RE.find(text)?.let { m ->
            val source = sourceOfAlias(m.groupValues[1])
            val id = m.groupValues[2].trim()
            if (source != null && id.isNotEmpty()) return Ref(source, id)
        }

        // 3) 链接（分享文本里通常夹在口令与文案之间，逐个 URL 尝试）
        for (raw in URL_RE.findAll(text).map { it.value }.toList()) {
            parseUrl(raw)?.let { return it }
        }

        // 4) 带平台名的分享口令：优先找「歌单id / 编号 / id」，再退回唯一的长数字
        val platform = sourceOfText(text) ?: return null
        LABELED_ID_RE.find(text)?.let { m ->
            val id = m.groupValues[1].trim()
            if (id.any { it.isDigit() }) return Ref(platform, id)
        }
        val nums = LONG_NUMBER_RE.findAll(text).map { it.value }.distinct().toList()
        if (nums.size == 1) return Ref(platform, nums[0])

        return null
    }

    private fun parseUrl(raw: String): Ref? {
        val url = raw.trimEnd('.', ',', ';', '!', '?', ')', ']', '}', '，', '。', '；', '！', '？', '）', '】', '》')
        val host = Regex("""(?i)^https?://([^/?#:]+)""").find(url)?.groupValues?.get(1)?.lowercase()
            ?: return null
        val source = sourceOfHost(host) ?: return null
        val path = url.substringAfter("://", "").substringAfter('/', "")
        val lower = url.lowercase()

        fun query(vararg names: String): String? {
            val re = Regex(
                """[?&#](?:${names.joinToString("|")})=(\d{1,20})(?=$|[&#])""",
                RegexOption.IGNORE_CASE,
            )
            return re.find(url)?.groupValues?.get(1)
        }

        fun pathId(vararg patterns: String): String? {
            for (p in patterns) {
                Regex(p, RegexOption.IGNORE_CASE).find(path)?.let { return it.groupValues[1] }
            }
            return null
        }

        val id = when (source) {
            "kw" -> pathId("""playlist_detail/(\d{1,20})""", """/mylist_detail/(\d{1,20})""")
                ?: if ("playlist" in lower || "mylist" in lower) query("id", "pid", "playlistid") else null
            "kg" -> pathId(
                """(?:special/single|pllist/info|playlist/detail)/(\d{1,20})""",
                """special/single/(\d{1,20})""",
            ) ?: if ("special" in lower || "pllist" in lower || "playlist" in lower) {
                query("specialid", "specialId", "id")
            } else {
                null
            }
            "tx" -> pathId("""/playlist/(\d{1,20})""", """(?:taoge|playlist)[^\d]{0,30}(\d{6,20})""")
                ?: if ("taoge" in lower || "playlist" in lower || "disst" in lower) {
                    query("id", "disstid", "diss_tid")
                } else {
                    null
                }
            "wy" -> pathId("""/playlist/(\d{1,20})""")
                ?: if ("playlist" in lower) query("id") else null
            "mg" -> pathId("""/playlist/(\d{1,20})""", """/playlist/detail/(\d{1,20})""")
                ?: if ("playlist" in lower) query("id", "playlistId", "playlistid") else null
            else -> null
        } ?: return null
        return Ref(source, id)
    }

    private fun sourceOfHost(host: String): String? = when {
        host.endsWith("kuwo.cn") || host.endsWith("kuwo.com") -> "kw"
        host.endsWith("kugou.com") || host.endsWith("kugou.cn") -> "kg"
        host.endsWith("qq.com") -> "tx"
        host.endsWith("music.163.com") || host == "163cn.tv" || host.endsWith(".163cn.tv") -> "wy"
        host.endsWith("migu.cn") || host.endsWith("migu.com") -> "mg"
        else -> null
    }

    private fun sourceOfAlias(alias: String): String? = when {
        alias.startsWith("酷我") -> "kw"
        alias.startsWith("酷狗") -> "kg"
        alias.equals("QQ音乐", ignoreCase = true) -> "tx"
        alias.startsWith("网易云") -> "wy"
        alias.startsWith("咪咕") -> "mg"
        else -> null
    }

    private fun sourceOfText(text: String): String? {
        val lower = text.lowercase()
        return when {
            "酷我" in text -> "kw"
            "酷狗" in text -> "kg"
            "qq音乐" in lower || "qq 音乐" in lower -> "tx"
            "网易云" in text -> "wy"
            "咪咕" in text -> "mg"
            else -> null
        }
    }
}
