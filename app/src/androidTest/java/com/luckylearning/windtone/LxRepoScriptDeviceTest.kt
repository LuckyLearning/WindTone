package com.luckylearning.windtone

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.luckylearning.windtone.data.online.BuiltInSearch
import com.luckylearning.windtone.data.online.OnlineHttp
import com.luckylearning.windtone.data.online.OnlineResolver
import com.luckylearning.windtone.data.online.OnlineUrlMemo
import com.luckylearning.windtone.data.online.source.OnlineSourceRegistry
import com.luckylearning.windtone.data.online.source.Quality
import com.luckylearning.windtone.data.online.script.LxScript
import com.luckylearning.windtone.data.online.script.LxScriptStore
import com.luckylearning.windtone.data.online.script.LxSourceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 真机实测「第三方 LX 音源仓库脚本」（github.com/pdone/lx-music-source）全链路：
 *
 * 下载脚本 → 写入 [LxScriptStore] → [LxSourceManager.reload] 注册音源 →
 * 内置搜索出曲目 → [OnlineResolver.resolve] 换直链 → 直链真实可下载。
 *
 * 仓库 README 同时给 `raw.githubusercontent.com` 与 `gh-proxy.org` 镜像两个入口；
 * 实测国内设备直连 raw.githubusercontent 不通，只能走镜像（见日志里的下载地址）。
 *
 * 网络依赖说明：各脚本的换链后端是第三方服务，可能临时 522/超时。所以：
 *  - [repoScripts_loadOnDevice] 只看「脚本加载 + 声明注册」这一 App 可控段，确定性断言；
 *  - [repoScripts_producePlayableUrl] 逐个尝试多份脚本，要求**至少一份**真能给出
 *    200/206 的音频字节，并把每份脚本的结果写进日志（失败不隐藏，但不因单个源抽风误报）。
 *
 * 保护既有数据：开始前备份设备上的脚本清单，结束后原样写回并重新加载。
 */
@RunWith(AndroidJUnit4::class)
class LxRepoScriptDeviceTest {

    private data class RepoScript(val name: String, val path: String)

    /**
     * 仓库里带 musicUrl 能力的脚本（按实测可播率排序，fish 放最前）。
     *
     * 2027-01-02 起含用户指定的三份：`fish` / `feichangdao`(非常刀) / `flower`(野花)。
     */
    private val repoScripts = listOf(
        RepoScript("fish", "fish/latest.js"),
        RepoScript("feichangdao", "feichangdao/latest.js"),
        RepoScript("flower", "flower/latest.js"),
        RepoScript("changqing", "changqing/latest.js"),
        RepoScript("xinghai", "xinghai/latest.js"),
        RepoScript("yuningxi", "yuningxi/latest.js"),
        RepoScript("hyw", "hyw/latest.js"),
    )

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val tag = "WindToneDeviceTest"

    private fun log(msg: String) = android.util.Log.i(tag, msg)

    private fun fetch(url: String): Pair<String?, String> {
        val client = OnlineHttp.client(connectSeconds = 15, readSeconds = 20, callSeconds = 30)
        return runCatching {
            client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null to "HTTP ${resp.code}"
                resp.body?.string() to ""
            }
        }.getOrElse { null to (it.message ?: it.javaClass.simpleName) }
    }

    /**
     * 下载一份仓库脚本。raw.githubusercontent 在国内设备上常超时/被重置，
     * 按「gh-proxy 镜像 → jsDelivr CDN → 官方 raw」顺序试，返回（脚本内容, 成功的 URL）。
     */
    private suspend fun downloadRepoScript(path: String): Pair<String?, String> {
        val urls = listOf(
            "https://gh-proxy.org/raw.githubusercontent.com/pdone/lx-music-source/main/$path",
            "https://cdn.jsdelivr.net/gh/pdone/lx-music-source@main/$path",
            "https://raw.githubusercontent.com/pdone/lx-music-source/main/$path",
        )
        for (url in urls) {
            val (body, err) = withContext(Dispatchers.IO) { fetch(url) }
            if (!body.isNullOrBlank() && body.length > 200) {
                log("下载成功 $path <- $url (len=${body.length})")
                return body to url
            }
            log("下载失败 $path <- $url (${err.ifBlank { "空响应" }})")
        }
        return null to ""
    }

    private fun scriptIdOf(name: String) = "custom:device-repo-$name"

    /** 读出设备上的脚本清单并备份；供 finally 还原 */
    private fun backup(store: LxScriptStore): List<LxScript> {
        val all = store.all()
        log("备份既有脚本: ${all.size} 份 -> ${all.map { it.name }}")
        return all
    }

    @Test
    fun repoScripts_loadOnDevice() = runBlocking {
        val store = LxScriptStore(context)
        val original = backup(store)
        val loaded = mutableListOf<Pair<RepoScript, LxScript>>()
        try {
            for (repo in repoScripts) {
                val (code, url) = downloadRepoScript(repo.path)
                assertTrue("仓库脚本 ${repo.path} 所有下载入口均失败", !code.isNullOrBlank())
                val (name, version) = LxScript.parseMeta(code!!)
                log("脚本 ${repo.name}: @name=$name, @version=$version, 来源=$url")
                assertTrue("${repo.name} 缺少 @name", name.isNotBlank())
                // 不按源码文本搜 "musicUrl"：仓库脚本大多混淆过，声明的动作名是运行时拼出来的。
                // 是否具备换直链能力，交给下面的 reload + 注册表断言（LxSourceManager 只注册
                // 声明了 musicUrl 的源，注册出来就说明声明被正确解析）。
                store.upsert(
                    LxScript(
                        id = scriptIdOf(repo.name),
                        name = name,
                        code = code,
                        version = version,
                        description = "device test import from pdone/lx-music-source",
                        homepage = "https://github.com/pdone/lx-music-source",
                        addedAt = System.currentTimeMillis(),
                        enabled = true,
                    ),
                )
                loaded += repo to LxScript(id = scriptIdOf(repo.name), name = name, code = "")
            }
            val report = LxSourceManager.reload(context)
            log("加载结果: scripts=${report.scripts}, sources=${report.sources}, errors=${report.errors}")
            report.errors.forEach { android.util.Log.w(tag, "加载错误: $it") }

            for ((repo, script) in loaded) {
                val ownErrors = report.errors.filter { it.startsWith(script.name) }
                assertTrue("${repo.name} 加载报错: $ownErrors", ownErrors.isEmpty())
                val platforms = listOf("kw", "tx", "wy", "kg", "mg").filter { platform ->
                    OnlineSourceRegistry.sourcesFor(platform).any { it.ownerId == script.id }
                }
                log("已注册 ${repo.name}(${script.name}): $platforms")
                assertTrue("${repo.name} 未注册任何平台音源", platforms.isNotEmpty())
            }
        } finally {
            restore(store, original)
        }
    }

    @Test
    fun repoScripts_producePlayableUrl() = runBlocking {
        val store = LxScriptStore(context)
        val original = backup(store)
        var playable: String? = null
        val summary = mutableListOf<String>()
        try {
            for (repo in repoScripts) {
                val (code, srcUrl) = downloadRepoScript(repo.path)
                if (code.isNullOrBlank()) {
                    summary += "${repo.name}: 下载失败"
                    continue
                }
                val (name, version) = LxScript.parseMeta(code)
                val id = scriptIdOf(repo.name)
                store.upsert(
                    LxScript(
                        id = id, name = name, code = code, version = version,
                        description = "device test import from pdone/lx-music-source",
                        homepage = "https://github.com/pdone/lx-music-source",
                        addedAt = System.currentTimeMillis(), enabled = true,
                    ),
                )
                val report = LxSourceManager.reload(context)
                val ownErrors = report.errors.filter { it.startsWith(name) }
                if (ownErrors.isNotEmpty()) {
                    summary += "${repo.name}: 加载失败 $ownErrors"
                    log("${repo.name} 加载失败: $ownErrors (来源 $srcUrl)")
                    continue
                }
                val platforms = listOf("kw", "wy", "tx", "kg", "mg").filter { platform ->
                    OnlineSourceRegistry.sourcesFor(platform).any { it.ownerId == id }
                }
                if (platforms.isEmpty()) {
                    summary += "${repo.name}: 未注册平台"
                    continue
                }
                OnlineUrlMemo.clear()

                var done = false
                // 每份脚本最多试两个平台：脚本的上游通常一个平台挂了其它也一样，避免白等
                for (platform in platforms.take(2)) {
                    if (done) break
                    // 走用户「给该平台指定脚本」的同一入口，避免被设备上其它脚本抢先
                    LxSourceManager.chooseSource(context, platform, id)
                    val search = BuiltInSearch.search("晴天", sources = listOf(platform), limit = 10)
                        .firstOrNull() ?: continue
                    for (track in search.tracks.take(2)) {
                        val got = withTimeoutOrNull(30_000L) {
                            OnlineResolver.resolve(track, preferred = Quality.Q320)
                        }
                        if (got == null || got.ownerId != id) continue
                        log(
                            "${repo.name}: 取链成功 ${track.title}-${track.artist} " +
                                "[$platform/${got.quality.shortLabel}] -> ${got.url.take(150)}",
                        )
                        // 只取前 64KB 验证直链真的返回音频字节
                        val probe = withContext(Dispatchers.IO) {
                            runCatching {
                                val client = OnlineHttp.client(connectSeconds = 15, readSeconds = 20, callSeconds = 30)
                                client.newCall(
                                    Request.Builder().url(got.url).header("Range", "bytes=0-65535").build(),
                                ).execute().use { resp ->
                                    Triple(resp.code, resp.header("Content-Type").orEmpty(), resp.body?.bytes()?.size ?: 0)
                                }
                            }.getOrNull()
                        }
                        log("${repo.name}: 直链探测 $probe")
                        if (probe != null && (probe.first == 200 || probe.first == 206) && probe.third >= 512) {
                            summary += "${repo.name}: 可播（$platform ${got.quality.shortLabel}，HTTP ${probe.first}，" +
                                "${probe.third} 字节，type=${probe.second}）"
                            playable = "${repo.name} | $platform | ${got.quality.shortLabel} | ${got.url}"
                            done = true
                            break
                        }
                        summary += "${repo.name}: 取链成功但直链不可用（HTTP ${probe?.first}，${probe?.third ?: 0} 字节）"
                        // 同平台换一首大概率仍是同一个上游，直接换平台/脚本，避免白等超时
                        break
                    }
                }
                if (!done) {
                    summary += "${repo.name}: 未能取到可播直链"
                }
            }
        } finally {
            restore(store, original)
        }
        summary.forEach { log("实测汇总 → $it") }
        assertTrue(
            "仓库脚本中没有一份能产出可播直链：$summary",
            playable != null,
        )
    }

    private suspend fun restore(store: LxScriptStore, original: List<LxScript>) {
        runCatching {
            store.save(original)
            LxSourceManager.reload(context)
            OnlineUrlMemo.clear()
        }
    }
}
