package com.luckylearning.windtone.data.online.script

import com.luckylearning.windtone.data.online.OnlineHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * 默认在线音源清单：直接读取 `https://github.com/pdone/lx-music-source` 的 README.md。
 *
 * ## 数据来源
 *
 * README 的「## 在线导入」段落中，每个 `### 音源名` 下给出两个代码块链接：
 * 第一个是 GitHub 原始地址（`raw.githubusercontent.com/.../<id>/latest.js`），
 * 第二个是 gh-proxy 加速地址（`https://gh-proxy.org/raw.githubusercontent.com/...`）。
 * 本对象只解析这些在线地址，不内置任何脚本；用户勾选条目（并可选原始 / 加速地址）后，
 * 才逐份下载并写入本机 [LxScriptStore]，与手动粘贴链接导入完全同一条入库链路。
 *
 * ## 镜像顺序
 *
 * 国内设备直连 `raw.githubusercontent.com` 经常超时，所以 README 优先经 gh-proxy /
 * jsDelivr 获取；导入时优先使用 README 给出的加速链接，失败再依次尝试原始链接、
 * README「其他加速站点」列出的镜像与 jsDelivr。最终以实际下载成功为准。
 */
object LxSourceCatalog {

    /** 展示给用户的来源地址（用户指定的仓库首页）。 */
    const val REPO_URL = "https://github.com/pdone/lx-music-source"

    private const val REPO_SLUG = "pdone/lx-music-source"
    private const val BRANCH = "main"
    private const val README_PATH = "README.md"

    /** 合法目录 id：仅允许字母 / 数字 / 下划线 / 连字符，避免拼接出意外路径。 */
    private val VALID_ID = Regex("^[A-Za-z0-9_-]+$")

    /** README「其他加速站点」段落给出的镜像前缀，用作 README 两个链接之外的回退。 */
    private val EXTRA_PROXY_PREFIXES = listOf(
        "https://gh-proxy.org/",
        "https://gh.llkk.cc/",
        "https://github.moeyy.xyz/",
        "https://ghproxy.cn/",
        "https://gh.api.99988866.xyz/",
        "https://ghp.ci/",
        "https://ghproxy.net/",
    )

    /** README 候选地址（镜像优先，全部失败才返回 null）。 */
    val catalogUrls: List<String> = listOf(
        "https://gh-proxy.org/raw.githubusercontent.com/$REPO_SLUG/$BRANCH/$README_PATH",
        "https://cdn.jsdelivr.net/gh/$REPO_SLUG@$BRANCH/$README_PATH",
        "https://raw.githubusercontent.com/$REPO_SLUG/$BRANCH/$README_PATH",
        "https://lx-ms.pages.dev/$README_PATH",
    )

    /** 清单中的一个音源条目。 */
    data class Entry(
        val id: String,
        val name: String,
        /** README 中为该音源列出的在线地址，按 README 原顺序（原始链接、加速链接）。 */
        val urls: List<String> = emptyList(),
    ) {
        val displayName: String get() = name.ifBlank { id }

        /** 用于「已导入」判定的来源标记，写进 [LxScript.homepage]。 */
        val homeUrl: String get() = "$REPO_URL/tree/$BRANCH/$id"

        /** 是否为 GitHub 原始链接（用于区分「原始 / 加速」与排定尝试顺序）。 */
        fun isOriginalUrl(url: String): Boolean = url.contains("raw.githubusercontent.com/") &&
            !url.contains("gh-proxy.org/") && EXTRA_PROXY_PREFIXES.none { url.startsWith(it) }

        /** README 给出的原始链接；若不存在，按仓库路径推导一个。 */
        val originalUrl: String
            get() = urls.firstOrNull { isOriginalUrl(it) }
                ?: "https://raw.githubusercontent.com/$REPO_SLUG/$BRANCH/$id/latest.js"

        /** README 给出的加速链接（第一个非原始链接）。 */
        val mirrorUrl: String?
            get() = urls.firstOrNull { !isOriginalUrl(it) }

        /** 默认推荐地址：国内优先加速链接，其次 README 原始链接。 */
        val preferredUrl: String
            get() = mirrorUrl ?: originalUrl

        /** 下载候选：README 加速 → README 原始 → README 列出的其他加速站点 → jsDelivr。 */
        val scriptUrls: List<String>
            get() {
                val readmeOrdered = urls.sortedBy { isOriginalUrl(it) }
                val extraMirrors = EXTRA_PROXY_PREFIXES
                    .filter { prefix -> urls.none { it.startsWith(prefix) } }
                    .map { prefix -> prefix + originalUrl.removePrefix("https://") }
                val jsdelivr = "https://cdn.jsdelivr.net/gh/$REPO_SLUG@$BRANCH/$id/latest.js"
                return (readmeOrdered + extraMirrors + jsdelivr).distinct()
            }
    }

    /** 拉取结果：[entries] 保持 README 原始顺序，[sourceUrl] 为实际命中的地址（便于排障展示）。 */
    data class Result(val entries: List<Entry>, val sourceUrl: String)

    /**
     * 解析 README「## 在线导入」段落中的音源与在线地址。
     *
     * 只接受 `### 音源名` 后紧随的代码块内的 `https?://.../latest.js`，
     * 跳过「其他加速站点」「数据来源」等非音源章节，避免误抓无关链接。
     */
    fun parseReadme(readme: String): List<Entry> {
        val importStart = readme.indexOf("## 在线导入")
        val section = if (importStart >= 0) {
            val after = readme.substring(importStart)
            val nextH2 = Regex("(?m)^##\\s+").find(after, 1)?.range?.first
            if (nextH2 != null) after.substring(0, nextH2) else after
        } else {
            readme
        }
        val blockRe = Regex("(?m)^###\\s+([^\\r\\n]+)[\\s\\S]*?(?=^###\\s+|\\z)")
        val urlRe = Regex("""```\s*(https?://[^\s`]+)\s*```""")
        val seen = HashSet<String>()
        return blockRe.findAll(section).mapNotNull { m ->
            val name = m.groupValues[1].trim()
            if (name == "其他加速站点") return@mapNotNull null
            val urls = urlRe.findAll(m.value)
                .map { it.groupValues[1].trim() }
                .filter { it.endsWith("/latest.js", ignoreCase = true) && !it.contains("/../") }
                .toList()
            val first = urls.firstOrNull() ?: return@mapNotNull null
            val id = first.substringBefore('?').trimEnd('/')
                .substringBeforeLast('/').substringAfterLast('/')
            if (!VALID_ID.matches(id) || !seen.add(id)) return@mapNotNull null
            Entry(id = id, name = name, urls = urls)
        }.toList()
    }

    /** 拉取 README 并解析在线音源清单。 */
    suspend fun fetchCatalog(
        download: suspend (String) -> String? = { url -> defaultDownload(url) },
    ): Result? {
        for (url in catalogUrls) {
            val body = runCatching { download(url) }.getOrNull() ?: continue
            val entries = parseReadme(body)
            if (entries.isNotEmpty()) return Result(entries, url)
        }
        return null
    }

    /**
     * 下载某个清单条目的脚本；优先尝试用户所选地址，失败按 [Entry.scriptUrls] 依次回退。
     * 过短响应或 HTML 错误页视为失败。
     */
    suspend fun fetchScript(
        entry: Entry,
        download: suspend (String) -> String? = { url -> defaultDownload(url) },
        preferredUrl: String? = null,
    ): String? {
        val candidates = buildList {
            if (!preferredUrl.isNullOrBlank()) add(preferredUrl)
            addAll(entry.scriptUrls)
        }.distinct()
        for (url in candidates) {
            val body = runCatching { download(url) }.getOrNull()?.trim()
            if (body.isNullOrEmpty()) continue
            if (body.length < 200) continue
            if (body.startsWith("<!DOCTYPE", ignoreCase = true) || body.startsWith("<html", ignoreCase = true)) continue
            return body
        }
        return null
    }

    private suspend fun defaultDownload(url: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val client = OnlineHttp.client(connectSeconds = 15, readSeconds = 20, callSeconds = 30)
            client.newCall(Request.Builder().url(url).build()).execute().use {
                if (!it.isSuccessful) return@withContext null
                it.body?.string()
            }
        }.getOrNull()
    }
}
