package com.luckylearning.windtone.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.luckylearning.windtone.BuildConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.cancellation.CancellationException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import com.luckylearning.windtone.R
import com.luckylearning.windtone.ui.AppStrings

/** 清单中单个架构安装包的信息（大小与摘要各自独立，下载兜底时不能串用） */
data class ApkAsset(
    val abi: String,
    val name: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
)

/** 公共分发仓库中某个版本的信息 */
data class UpdateInfo(
    /** 版本号（已去掉 tag 的 v 前缀），如 1.1.29 */
    val version: String,
    /** 原始 tag 名，如 v1.1.29 */
    val tagName: String,
    /** 展示标题，如「听风 WindTone 1.1.29」 */
    val title: String,
    /** 更新说明（已整理为纯文本，可直接展示） */
    val notes: String,
    /** APK 下载直链（首选：本机 ABI 对应的那个包） */
    val apkUrl: String,
    /** APK 文件名，如 WindTone-v1.1.29-arm64-v8a.apk */
    val apkName: String,
    /**
     * 同一版本其它兼容候选包的直链，按「本机首选 ABI → universal」排序。
     * 首选 [apkUrl] 失败时依次尝试 —— 某个 ABI 的包可能没上传全。
     */
    val apkUrlFallbacks: List<String> = emptyList(),
    /** APK 字节数，0 表示未知 */
    val apkSizeBytes: Long,
    /** 发布时间（ISO 字符串） */
    val publishedAt: String,
    /** 该版本在公共仓库里的目录地址（浏览器可打开） */
    val releaseUrl: String,
    /** APK 的 SHA-256（小写十六进制），空串表示清单里没给 */
    val apkSha256: String = "",
    /** 兼容本机的候选安装包明细（各自携带独立的 sizeBytes 与 sha256） */
    val apkAssets: List<ApkAsset> = emptyList(),
) {
    /** 去重后的全部候选直链（首选在最前） */
    val allApkUrls: List<String> get() = (listOf(apkUrl) + apkUrlFallbacks).distinct()
}

sealed interface UpdateCheckResult {
    /** 有新版本可用 */
    data class Available(val info: UpdateInfo) : UpdateCheckResult

    /** 已是最新 */
    data class UpToDate(
        val latestVersion: String,
        /**
         * 这个结论来自镜像线路（直连失败后的兜底）。镜像有 CDN 缓存，
         * 刚发布的版本可能还没同步 —— 界面据此提示「可能有延迟」。
         */
        val viaMirror: Boolean = false,
    ) : UpdateCheckResult

    /** 检查失败（离线 / 未发布等），[reason] 可直接展示给用户 */
    data class Failed(val reason: String) : UpdateCheckResult
}

/**
 * 应用内更新。
 *
 * ## 数据从哪来（v1.1.30 起）
 *
 * 更新链路读**公共分发仓库** `LuckyLearning/Release` 里的静态文件：
 *
 * ```
 * https://raw.githubusercontent.com/LuckyLearning/Release/main/WindTone/latest.json
 * https://raw.githubusercontent.com/LuckyLearning/Release/main/WindTone/v1.1.30/WindTone-v1.1.30-arm64-v8a.apk
 * ```
 *
 * `latest.json` 由发布流水线生成（`scripts/publish-release-repo.sh`）。它同时给出
 * **每个包的大小与 SHA-256**，所以下载校验从「大小粗校验」升级成「大小 + 摘要」双校验。
 *
 * 好处：① 不需要任何鉴权；② 静态文件走 CDN，不消耗 GitHub REST API 配额。
 *
 * ## 关于「镜像 / 代理」（重要）
 *
 * **检查更新与下载安装包共用同一套线路**（[DownloadRoute]，默认自动）：
 * AUTO 下**国内优先**（jsDelivr Fastly/Gcore → gh-proxy.com → ghproxy.net），
 * 官方 `raw.githubusercontent.com` 放最后兜底。检查更新在 AUTO 下对多线**并行竞速**，
 * 谁先返回可用清单用谁，避免「先卡官方超时再换线」。
 *
 * 为什么默认不再先直连：本机 2026-10 在中国大陆实测 raw / 部分 ghproxy 常超时，
 * `fastly.jsdelivr.net` / `gcore.jsdelivr.net` 可达性明显更好。
 *
 * 镜像有 CDN 缓存，刚发布的版本可能稍有滞后：经非官方线路得到的「已是最新」
 * 结论会在界面注明「可能有延迟」，不会把新版本悄悄报成最新。手动选「直连 GitHub」
 * 仍只走官方，发版后立刻可见。
 *
 * 全流程只在用户点击「检查更新 / 下载」或启动时自动检查（可关闭）时发生，
 * 不上报任何设备信息，也不访问除 GitHub 与其加速镜像之外的任何域名。
 */
object UpdateChecker {

    private const val TAG = "UpdateChecker"

    /** 是否输出调试日志（Release 包默认关闭，避免刷 logcat） */
    private var verbose = false

    fun setVerbose(enabled: Boolean) {
        verbose = enabled
    }

    /** 本应用在公共仓库里的目录（`LuckyLearning/Release` 下的 `WindTone/`） */
    private val appBase: String
        get() = "https://raw.githubusercontent.com/${BuildConfig.RELEASE_OWNER}/${BuildConfig.RELEASE_REPO}/${BuildConfig.RELEASE_BRANCH}/${BuildConfig.RELEASE_APP_DIR}"

    /** 最新版本清单（唯一的检查入口） */
    private val manifestUrl: String
        get() = "$appBase/latest.json"

    /** 当前安装版本（来自 BuildConfig，与 build.gradle.kts 的 versionName 一致） */
    val currentVersion: String get() = BuildConfig.VERSION_NAME

    // ------------------------------------------------------------ 架构

    /**
     * 本机 CPU 架构（主 ABI 在最前）。
     *
     * 用 [android.os.Build.SUPPORTED_ABIS] 而不是 `Build.CPU_ABI`：前者是完整的优先级列表，
     * 64 位设备上第一个就是 arm64-v8a，能直接对上清单里的 `abi` 字段。
     * 单元测试环境下取不到（返回 null），此时给空列表，由 [orderAssets] 退到 universal。
     */
    internal fun deviceAbis(): List<String> =
        runCatching { android.os.Build.SUPPORTED_ABIS?.toList().orEmpty() }
            .getOrDefault(emptyList())

    /** 页面展示用的架构标签，如 `arm64-v8a`；取不到时返回空串 */
    fun primaryAbiLabel(): String = deviceAbis().firstOrNull().orEmpty()

    /** 公共仓库里本软件的目录页面（检查失败时可引导用户手动打开） */
    fun releasePageUrl(): String = BuildConfig.RELEASE_PAGE_URL

    // ------------------------------------------------------------ 查询

    /**
     * 检查更新的候选线路（按尝试优先级）。
     *
     * - [DownloadRoute.AUTO]：jsDelivr（fastly → gcore → cdn）→ gh-proxy.com →
     *   ghproxy.net → 官方 raw 兜底。国内优先可达性；官方放最后避免先卡超时。
     * - [DownloadRoute.DIRECT]：只走官方直连（用户明确选的）。
     * - [DownloadRoute.JSDELIVR]：只走 fastly.jsdelivr.net。
     * - 其它指定镜像：只走那一条，与下载侧同语义。
     */
    internal fun checkCandidates(route: DownloadRoute = DownloadRoute.AUTO): List<String> {
        val base = manifestUrl
        val prefix = route.prefix
        if (prefix == null) {
            return buildList {
                jsdelivrHosts().forEach { host -> jsdelivr(base, host)?.let { add(it) } }
                MIRROR_PREFIXES.forEach { add(it + base) }
                add(base)
            }
        }
        if (prefix.startsWith(JSDELIVR_PREFIX_MARK)) {
            return listOfNotNull(jsdelivr(base, jsdelivrHostFromPrefix(prefix)))
        }
        return listOf(if (prefix.isEmpty()) base else prefix + base)
    }

    /**
     * 查询最新版本。永不抛异常，失败一律折成 [UpdateCheckResult.Failed]。
     *
     * - 手动指定单线路：探一次即可；
     * - [DownloadRoute.AUTO]：对 [checkCandidates] 多线**并行竞速**，谁先返回可用清单用谁，
     *   总耗时受 [CHECK_BUDGET_MS] 约束 —— 避免国内「先卡官方超时再换线」。
     *
     * 坏数据（代理错误页、半截 JSON）计为该线失败，不直接甩给用户。
     */
    suspend fun checkLatest(
        current: String = currentVersion,
        route: DownloadRoute = DownloadRoute.AUTO,
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        // v1.1.97：非官方签名构建（改包 / 二次分发）不再提供更新链路 ——
        // 这是签名校验唯一"卡住"的地方，播放等核心功能不受影响，避免误伤自编译用户。
        if (!AppIntegrity.isOfficial) {
            return@withContext UpdateCheckResult.Failed(
                AppStrings.s(R.string.uc_non_official, AppIntegrity.describe())
                    .ifEmpty { "当前安装包不是官方签名构建（${AppIntegrity.describe()}），已停用应用内更新" },
            )
        }
        val candidates = checkCandidates(route)
        // 单线路（手动指定）：顺序探一次即可
        if (candidates.size == 1) {
            return@withContext runCatchingCancellable { probeManifestUrl(candidates[0], current) }
                .getOrElse { foldCheckFailure(it) }
        }
        // AUTO：多线并行竞速——谁先返回可用清单用谁，避免国内「官方超时再换线」。
        raceManifestCheck(candidates, current)
    }

    /**
     * 对单条候选 URL 拉清单并解析；失败抛异常（含 [HttpFail] 以便汇总 HTTP 码）。
     */
    private fun probeManifestUrl(
        url: String,
        current: String,
        onConnection: ((HttpURLConnection) -> Unit)? = null,
    ): UpdateCheckResult {
        val resp = httpGet(url, accept = "application/json", onConnection = onConnection)
        try {
            if (resp.code != 200) throw HttpFail(resp.code, url)
            val parsed = parseManifest(resp.body, current, viaMirror = !isOfficialRaw(url))
            if (parsed is UpdateCheckResult.Failed) throw IOException(parsed.reason)
            return parsed
        } finally {
            if (onConnection == null) {
                runCatching { resp.connection.disconnect() }
            }
        }
    }

    /**
     * 多线并行：有新版本或官方线路给出结论立即胜出；全部失败或总预算耗尽则折成 Failed。
     *
     * **镜像的「已是最新」不立即定论**：jsDelivr 等 CDN 对分支引用（`@main`）有最长 12h 的
     * 强缓存，刚发版时个别节点仍可能返回旧清单（2026-12-22 v1.3.87 实测：gcore 仍读 1.3.86，
     * fastly 已是 1.3.87）。若按「谁先返回用谁」，旧缓存抢先就会把新版本报成「已是最新」。
     * 因此镜像返回的 [UpdateCheckResult.UpToDate] 先记为暂定结果并启动宽限窗口：
     * 期间其它线路给出新版本（或官方直连确认已最新）立即覆盖；都返回或宽限耗尽才用暂定结果。
     *
     * [probe] / [graceMs] 仅用于单测注入，生产走默认值。
     */
    internal suspend fun raceManifestCheck(
        candidates: List<String>,
        current: String,
        graceMs: Long = MIRROR_UPTODATE_GRACE_MS,
        probe: suspend (String, ((HttpURLConnection) -> Unit)?) -> UpdateCheckResult = { url, onConnection ->
            withContext(Dispatchers.IO) { probeManifestUrl(url, current, onConnection) }
        },
    ): UpdateCheckResult = coroutineScope {
        val winner = CompletableDeferred<UpdateCheckResult>()
        val tentative = AtomicReference<UpdateCheckResult.UpToDate?>(null)
        val settled = AtomicInteger(0)
        val failures = AtomicInteger(0)
        val n = candidates.size
        val lastError = AtomicReference<Throwable?>(null)
        // HttpURLConnection 阻塞在 connect/read 时，协程 cancel 只会置标志位，连接仍占用
        // IO 线程与 socket 直到各自超时（最长 10s）。登记每个连接，胜出/取消时主动 disconnect。
        val connections = java.util.Collections.synchronizedList(mutableListOf<HttpURLConnection>())
        // 宽限窗口：从竞速开始计时。若到点已有暂定的镜像结论且没有更好的结果，就用它。
        val graceJob = launch {
            delay(graceMs)
            tentative.get()?.let { winner.complete(it) }
        }
        val jobs = candidates.map { url ->
            launch(Dispatchers.IO) {
                try {
                    val result = probe(url) { conn ->
                        synchronized(connections) {
                            if (winner.isCompleted) conn.disconnect() else connections.add(conn)
                        }
                    }
                    if (result is UpdateCheckResult.UpToDate && result.viaMirror) {
                        // 可能是 CDN 旧缓存：暂存（同版本高低取更高者），等其它线路
                        tentative.updateAndGet { prev ->
                            if (prev == null || isNewer(result.latestVersion, prev.latestVersion)) result else prev
                        }
                        if (settled.incrementAndGet() >= n) {
                            tentative.get()?.let { winner.complete(it) }
                        }
                    } else {
                        winner.complete(result)
                    }
                } catch (t: Throwable) {
                    if (t is CancellationException) throw t
                    lastError.set(t)
                    failures.incrementAndGet()
                    if (settled.incrementAndGet() >= n) {
                        val fallback = tentative.get()
                        if (fallback != null) winner.complete(fallback)
                        else winner.complete(foldCheckFailure(lastError.get()))
                    }
                }
            }
        }
        try {
            withTimeoutOrNull(CHECK_BUDGET_MS) { winner.await() }
                ?: tentative.get()
                ?: foldCheckFailure(
                    lastError.get() ?: java.net.SocketTimeoutException(AppStrings.s(R.string.uc_timeout).ifEmpty { "连接更新服务器超时，请稍后重试，或点「打开发布页面」手动下载" }),
                )
        } finally {
            // 先断开所有还在途的连接，再取消协程：顺序反过来则连接注册可能晚于遍历
            synchronized(connections) {
                connections.forEach { runCatching { it.disconnect() } }
                connections.clear()
            }
            graceJob.cancel()
            jobs.forEach { it.cancel() }
        }
    }

    private fun foldCheckFailure(error: Throwable?): UpdateCheckResult {
        val http = error as? HttpFail
        return when {
            http?.code == 404 -> UpdateCheckResult.Failed(
                AppStrings.s(R.string.uc_no_release).ifEmpty { "公共仓库还没有发布版本" },
            )
            http != null -> UpdateCheckResult.Failed(
                AppStrings.s(R.string.uc_check_http, http.code).ifEmpty { "检查更新失败（HTTP ${http.code}）" },
            )
            else -> UpdateCheckResult.Failed(
                describe(error ?: IOException(AppStrings.s(R.string.uc_net_fallback).ifEmpty { "网络异常" })),
            )
        }
    }

    /** HTTP 非 2xx，用于竞速失败汇总。 */
    private class HttpFail(val code: Int, val url: String) : IOException("HTTP $code")

    /**
     * 解析 `latest.json` 并做出结论。纯函数、可单测。
     *
     * 清单结构（由发布脚本生成，`schema` 目前是 1）：
     * ```json
     * { "schema":1, "version":"1.3.92", "versionCode":266, "tag":"v1.3.92",
     *   "publishedAt":"2026-12-24T07:00:00Z", "notes":"…",
     *   "assets":[{"abi":"arm64-v8a","file":"WindTone-v1.3.92-arm64-v8a.apk",
     *              "size":3023626,"sha256":"…"}],
     *   "bydIotAssets":[{"abi":"arm64-v8a","file":"WindTone-v1.3.92-byd-iot-arm64-v8a.apk",
     *                    "size":5800000,"sha256":"…"}] }
     * ```
     *
     * 普通版与车机版（`-PbydIot=true`）共用同一份 `WindTone/latest.json`、同一版本目录：
     *  - 普通版（[bydIot] = false）只读顶层 `assets`（1 个 arm64-v8a 包）；
     *  - 车机版（[bydIot] = true）只读可选字段 `bydIotAssets`（1 个 arm64-v8a 车机包）。
     * 两个包名安装身份不同，**绝不能把对方包当候选**，所以分字段存放而不是靠 ABI 区分；
     * 旧版普通包不认识 `bydIotAssets`（未知字段被忽略），也永远不会误下到车机包。
     *
     * ⚠️ `schema` 只做「忽略未知字段」的前向兼容：这是分发渠道，客户端散落在旧版本上，
     * **新字段必须可选、旧端不能被新清单弄崩**。
     */
    internal fun parseManifest(
        body: String,
        current: String,
        abis: List<String> = deviceAbis(),
        viaMirror: Boolean = false,
        bydIot: Boolean = BuildConfig.BYD_IOT,
    ): UpdateCheckResult {
        val json = runCatching { JSONObject(body) }.getOrNull()
            ?: return UpdateCheckResult.Failed(AppStrings.s(R.string.uc_bad_manifest).ifEmpty { "版本清单格式不正确" })
        val version = normalizeVersion(json.optString("version"))
        if (version.isBlank()) return UpdateCheckResult.Failed(AppStrings.s(R.string.uc_no_version).ifEmpty { "版本清单里没有版本号" })
        if (!isNewer(version, current)) return UpdateCheckResult.UpToDate(version, viaMirror)

        val tag = json.optString("tag").trim().ifBlank { "v$version" }
        if (!isSafeSegment(tag)) {
            return UpdateCheckResult.Failed(AppStrings.s(R.string.uc_bad_manifest).ifEmpty { "版本清单格式不正确" })
        }
        val versionDir = "$appBase/$tag"
        val assetsArray = if (bydIot) json.optJSONArray("bydIotAssets") else json.optJSONArray("assets")
        val ordered = orderAssetItems(assetsArray, abis)
        if (ordered.isEmpty()) return UpdateCheckResult.Failed(AppStrings.s(R.string.uc_no_apk).ifEmpty { "新版本没有附带 APK 安装包" })

        val knownAbis = abis.filter { it.isNotBlank() }
        val compatible = if (knownAbis.isNotEmpty()) {
            ordered.filter { it.abi in knownAbis || it.abi == "universal" || it.abi.isBlank() }
                .ifEmpty { ordered }
        } else {
            ordered
        }
        val apkAssets = compatible.map { item ->
            ApkAsset(
                abi = item.abi,
                name = item.file,
                url = "$versionDir/${item.file}",
                sizeBytes = item.size,
                sha256 = item.sha,
            )
        }
        val first = apkAssets.first()
        return UpdateCheckResult.Available(
            UpdateInfo(
                version = version,
                tagName = tag,
                title = json.optString("displayName").ifBlank { "WindTone" } +
                    (if (bydIot) " 车机版" else "") + " $version",
                notes = plainNotes(json.optString("notes")),
                apkUrl = first.url,
                apkName = first.name,
                apkUrlFallbacks = apkAssets.drop(1).map { it.url },
                apkSizeBytes = first.sizeBytes,
                publishedAt = json.optString("publishedAt"),
                releaseUrl = versionDir.replace(
                    "https://raw.githubusercontent.com/",
                    "https://github.com/",
                ).replace(
                    "/${BuildConfig.RELEASE_BRANCH}/",
                    "/tree/${BuildConfig.RELEASE_BRANCH}/",
                ),
                apkSha256 = first.sha256,
                apkAssets = apkAssets,
            )
        )
    }

    private data class AssetItem(val abi: String, val file: String, val size: Long, val sha: String)

    private fun isSafeSegment(value: String): Boolean =
        value.isNotBlank() && !value.contains('/') && !value.contains('\\') && !value.contains("..")

    private fun orderAssetItems(
        assets: org.json.JSONArray?,
        abis: List<String>,
    ): List<AssetItem> {
        if (assets == null) return emptyList()
        val items = (0 until assets.length()).mapNotNull { i ->
            val o = assets.optJSONObject(i) ?: return@mapNotNull null
            val file = o.optString("file").trim()
            if (!isSafeSegment(file)) return@mapNotNull null
            AssetItem(o.optString("abi").trim(), file, o.optLong("size", 0L), o.optString("sha256").trim())
        }
        if (items.isEmpty()) return emptyList()

        val known = abis.filter { it.isNotBlank() }
        val score: (AssetItem) -> Int = { item ->
            val idx = known.indexOf(item.abi)
            when {
                idx >= 0 -> idx              // 本机 ABI，按优先级
                item.abi == "universal" -> 100
                else -> 200                  // 别的 ABI，最后尝试
            }
        }
        return items.sortedBy(score)
    }

    /**
     * 按「本机 ABI 优先顺序 → universal → 其它」排列清单里的包，返回 (文件名, 大小, sha256)。
     *
     * 不能只取第一个：清单是按 ABI 顺序生成的，而设备该装哪个由**设备自己**说了算。
     * universal 放最后兜底，其它 ABI 的包排在 universal 之后（装了也能跑，只是不是最优）。
     */
    internal fun orderAssets(
        assets: org.json.JSONArray?,
        abis: List<String>,
    ): List<Triple<String, Long, String>> =
        orderAssetItems(assets, abis).map { Triple(it.file, it.size, it.sha) }

    // ------------------------------------------------------------ 下载

    /**
     * 下载安装包的候选线路（按尝试优先级排列）。
     *
     * 两个维度相乘：
     *  - **包名维度**（[urls]）：本机 ABI 包 → 其它包 → universal，见 [orderAssets]；
     *  - **线路维度**（[route]）：由用户在「设置 → 更新 → 下载线路」里选择，默认 [DownloadRoute.AUTO]：
     *    · [DownloadRoute.AUTO]：国内 CDN/镜像优先，官方直连最后兜底；某条**报错**时落到下一条；
     *    · [DownloadRoute.DIRECT]：只走 GitHub 官方直链；
     *    · [DownloadRoute.JSDELIVR] / 其它指定镜像：**只走这一条**。
     *
     * v1.1.74 起**不再做速度自动切换**（旧版起步慢就中断换线）：下载中途换线会让进度
     * 反复清零，用户困惑；慢线路由用户在下载弹窗里点「切换线路」手动解决。
     * 跨线路失败时保留 `.part` 并用 Range 续传（见 [downloadOnce]）。
     *
     * 镜像只做字节转发，不改动文件内容，且下载后仍有 [verifyApk] 兜底校验。
     */
    internal fun downloadCandidates(
        urls: List<String>,
        route: DownloadRoute = DownloadRoute.AUTO,
    ): List<String> {
        val out = LinkedHashSet<String>()
        urls.forEach { url ->
            val mirrors = mirrorUrls(url)
            if (mirrors.isEmpty()) {
                out.add(url)
                return@forEach
            }
            val prefix = route.prefix
            when {
                prefix == null -> {
                    // AUTO：国内镜像/CDN 优先，官方直连最后兜底
                    mirrors.forEach { out.add(it) }
                    out.add(url)
                }
                prefix.startsWith(JSDELIVR_PREFIX_MARK) -> {
                    val host = jsdelivrHostFromPrefix(prefix)
                    out.add(jsdelivr(url, host) ?: url)
                }
                else -> {
                    // 手动指定：只给这一条（空前缀 = 直链）
                    out.add(if (prefix.isEmpty()) url else prefix + url)
                }
            }
        }
        return out.toList().ifEmpty { urls }
    }

    /** 单 URL 版本（测试与简单场景用） */
    internal fun downloadCandidates(
        apkUrl: String,
        route: DownloadRoute = DownloadRoute.AUTO,
    ): List<String> = downloadCandidates(listOf(apkUrl), route)

    /**
     * 一个直链的可用镜像。非 GitHub 资源（含自定义直链）返回空列表 = 不套镜像。
     *
     * jsDelivr 走**仓库文件**通道（`cdn.jsdelivr.net/gh/<owner>/<repo>@<branch>/<path>`），
     * 对 raw 直链来说前缀不能简单拼接，必须重排成 `owner/repo@branch/path`；
     * ghproxy 一类是「整串 URL 当路径」，直接加前缀即可。
     */
    private fun mirrorUrls(url: String): List<String> {
        if (!url.startsWith("https://", ignoreCase = true)) return emptyList()
        val list = mutableListOf<String>()
        // CDN 节点按国内可达性排序（本机 2026-10 实测：fastly/gcore 通，cdn.jsdelivr 常超时）
        jsdelivrHosts().forEach { host -> jsdelivr(url, host)?.let { list.add(it) } }
        if (url.contains("githubusercontent.com/") || url.contains("github.com/")) {
            MIRROR_PREFIXES.forEach { list.add(it + url) }
        }
        return list
    }

    /** 是否官方 raw 直链（用于 viaMirror 标记与竞速判定） */
    internal fun isOfficialRaw(url: String): Boolean =
        url.startsWith("https://raw.githubusercontent.com/", ignoreCase = true)

    /** jsDelivr CDN 主机列表（AUTO 竞速与下载共用） */
    private fun jsdelivrHosts(): List<String> = listOf(
        "fastly.jsdelivr.net",
        "gcore.jsdelivr.net",
        "cdn.jsdelivr.net",
    )

    private fun jsdelivrHostFromPrefix(prefix: String): String =
        when (prefix.removePrefix(JSDELIVR_PREFIX_MARK)) {
            "gcore" -> "gcore.jsdelivr.net"
            "cdn" -> "cdn.jsdelivr.net"
            else -> "fastly.jsdelivr.net"
        }

    /** raw 直链 → jsDelivr 仓库文件链接；不是 raw 直链时返回 null */
    private fun jsdelivr(url: String, host: String = "fastly.jsdelivr.net"): String? {
        val prefix = "https://raw.githubusercontent.com/"
        if (!url.startsWith(prefix, ignoreCase = true)) return null
        val parts = url.substring(prefix.length).split('/', limit = 4)
        if (parts.size < 4) return null
        val (owner, repo, branch, path) = parts
        if (owner.isBlank() || repo.isBlank() || branch.isBlank() || path.isBlank()) return null
        return "https://$host/gh/$owner/$repo@$branch/$path"
    }

    /**
     * 下载 APK 到 `cacheDir/updates/`。
     * 下载前会清空该目录，避免历史版本堆积；先写 `.part` 再做完整性校验后才改名。
     *
     * **线路由 [route] 决定**（见 [downloadCandidates]）：自动模式下按顺序逐条尝试，
     * 但**只在线路真正报错**（连不上 / HTTP 错误 / 校验失败）时才换下一条 ——
     * v1.1.74 起不再做速度自动切换（旧版起步 [STALL 已移除] 起步慢就中断换线，
     * 会让进度反复清零），慢线路由用户在下载弹窗里点「切换线路」手动解决。
     * 手动指定线路时只用那一条，失败即报错。
     * 全部线路失败时抛最后一次的错误，由界面引导用户浏览器手动下载。
     *
     * @param route 下载线路（设置页可选，默认自动降级）
     * @param onProgress 参数为 (已下载字节, 总字节)，总字节为 0 时表示长度未知
     * @param onLineFallback 某条线路**报错**即将切换时回调 (即将尝试的线路序号, 候选总数)，
     *   供界面提示「正在换线路」；进度条会从头重新计数
     * @param checkCancelled 下载中由调用方轮询的取消探针（v1.1.74，供「切换线路」
     *   中止旧下载用）：返回 true 时尽快抛出、让出下载通道。每个 64KB 分块查一次。
     */
    private data class AssetDownloadPlan(
        val asset: ApkAsset,
        val target: File,
        val part: File,
        val candidates: List<String>,
    )

    suspend fun download(
        context: Context,
        info: UpdateInfo,
        route: DownloadRoute = DownloadRoute.AUTO,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
        onLineFallback: (Int, Int) -> Unit = { _, _ -> },
        checkCancelled: () -> Boolean = { false },
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, DIR_NAME).apply { if (!exists()) mkdirs() }

        val assetsToTry = info.apkAssets.ifEmpty {
            info.allApkUrls.map { u ->
                ApkAsset(
                    abi = "",
                    name = u.substringAfterLast('/').ifBlank { info.apkName },
                    url = u,
                    sizeBytes = info.apkSizeBytes,
                    sha256 = info.apkSha256,
                )
            }
        }
        val plans = assetsToTry.map { asset ->
            val safeName = asset.name
                .ifBlank { info.apkName.ifBlank { "WindTone-v${info.version}.apk" } }
                .replace(Regex("[^A-Za-z0-9._\\-]"), "_")
            val target = File(dir, safeName)
            val part = File(dir, "$safeName.part")
            val candidates = downloadCandidates(listOf(asset.url), route)
            AssetDownloadPlan(asset, target, part, candidates)
        }
        val keepNames = plans.flatMapTo(HashSet()) { listOf(it.target.name, it.part.name) }

        // 清掉其它版本残留；每个资产各自维护独立的 .part，绝不跨 ABI 拼接字节
        dir.listFiles()?.forEach { f ->
            if (f.name !in keepNames) runCatching { f.delete() }
        }

        val totalCandidates = plans.sumOf { it.candidates.size }
        var attemptIndex = 0
        var lastError: Throwable? = null
        for (plan in plans) {
            for (candidate in plan.candidates) {
                if (checkCancelled()) throw IOException(DOWNLOAD_ABORTED_MSG)
                attemptIndex++
                try {
                    val responseTotal = downloadOnce(candidate, plan.part, onProgress, checkCancelled)
                    verifyApk(plan.part, plan.asset.sizeBytes, responseTotal, plan.asset.sha256)
                    if (!plan.part.renameTo(plan.target)) {
                        plan.part.copyTo(plan.target, overwrite = true)
                        plan.part.delete()
                    }
                    dir.listFiles()?.forEach { f ->
                        if (f.name != plan.target.name && f.name.endsWith(".part")) {
                            runCatching { f.delete() }
                        }
                    }
                    return@withContext plan.target
                } catch (t: Throwable) {
                    if (t is CancellationException) throw t
                    lastError = t
                    // 校验失败（内容坏了）才丢掉半截；网络失败保留当前资产的 .part 给下一条镜像续传
                    val msg = t.message.orEmpty()
                    if ("安装包" in msg || "APK" in msg || "SHA" in msg || "大小不符" in msg) {
                        runCatching { plan.part.delete() }
                    }
                    if (checkCancelled()) throw IOException(DOWNLOAD_ABORTED_MSG)
                    if (verbose) Log.w(TAG, "下载线路失败，切换下一条: $candidate", t)
                    if (attemptIndex < totalCandidates) {
                        onLineFallback(attemptIndex + 1, totalCandidates)
                    }
                }
            }
        }
        throw lastError ?: IOException("所有下载线路均失败")
    }

    /**
     * 下载单个候选线路到 [part]，返回响应声明的总字节数（0 = 未知）。
     *
     * 支持 Range 续传：已有 `.part` 时带 `Range: bytes=N-`；206 续写，200 覆写，
     * 416 丢掉半截重来。同一资产跨镜像换线时内容同 SHA-256，续传安全。
     */
    private fun downloadOnce(
        url: String,
        part: File,
        onProgress: (Long, Long) -> Unit,
        checkCancelled: () -> Boolean,
    ): Long {
        val existing = if (part.exists()) part.length().coerceAtLeast(0L) else 0L
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = DOWNLOAD_CONNECT_TIMEOUT_MS
                readTimeout = DOWNLOAD_READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "WindTone-Android/$currentVersion")
                setRequestProperty("Accept", "application/octet-stream")
                if (existing > 0L) {
                    setRequestProperty("Range", "bytes=$existing-")
                }
            }
            val code = conn.responseCode
            when (code) {
                200 -> {
                    // 服务端忽略 Range 或返回全文：从头覆写
                    if (existing > 0L) runCatching { part.delete() }
                    return writeDownloadBody(
                        conn, part, append = false, startAt = 0L,
                        onProgress, checkCancelled,
                    )
                }
                206 -> {
                    return writeDownloadBody(
                        conn, part, append = true, startAt = existing,
                        onProgress, checkCancelled,
                    )
                }
                416 -> {
                    // 半截文件与服务端对不上：丢掉重来（无 Range）
                    runCatching { part.delete() }
                    if (existing > 0L) {
                        return downloadOnce(url, part, onProgress, checkCancelled)
                    }
                    throw IOException("HTTP 416")
                }
                else -> throw IOException("HTTP $code")
            }
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * 把响应体写入 [part]；[append]=true 时从 [startAt] 续写（配合 206）。
     * @return 文件总字节（已知时），否则 0
     */
    private fun writeDownloadBody(
        conn: HttpURLConnection,
        part: File,
        append: Boolean,
        startAt: Long,
        onProgress: (Long, Long) -> Unit,
        checkCancelled: () -> Boolean,
    ): Long {
        val contentLen = conn.contentLengthLong.takeIf { it > 0 } ?: 0L
        val total = parseContentRangeTotal(conn.getHeaderField("Content-Range"))
            ?: when {
                !append && contentLen > 0 -> contentLen
                append && contentLen > 0 -> startAt + contentLen
                else -> 0L
            }
        var downloaded = startAt
        onProgress(downloaded, total)
        part.parentFile?.mkdirs()
        conn.inputStream.use { input ->
            FileOutputStream(part, append).use { out ->
                val buf = ByteArray(64 * 1024)
                var n = input.read(buf)
                while (n > 0) {
                    out.write(buf, 0, n)
                    downloaded += n
                    onProgress(downloaded, total)
                    if (checkCancelled()) throw IOException(DOWNLOAD_ABORTED_MSG)
                    n = input.read(buf)
                }
                out.flush()
            }
        }
        return total
    }

    /** 解析 `Content-Range: bytes 0-99/1234` 里的总长；解析失败返回 null */
    internal fun parseContentRangeTotal(contentRange: String?): Long? {
        if (contentRange.isNullOrBlank()) return null
        val slash = contentRange.lastIndexOf('/')
        if (slash < 0 || slash == contentRange.lastIndex) return null
        val totalRaw = contentRange.substring(slash + 1).trim()
        if (totalRaw == "*") return null
        return totalRaw.toLongOrNull()?.takeIf { it > 0 }
    }

    /**
     * 校验下载到的文件。
     *
     * 三层，从便宜到贵：
     *  1. APK 是 zip，头 2 字节应为 `PK`；且不能小于 100KB（防代理返回错误页）；
     *  2. 大小：优先用清单声明的字节数（[expectedSize]），否则用响应头；
     *  3. **SHA-256**：清单给了摘要就逐字节比 —— 这是唯一能发现「内容被中间环节替换」的检查，
     *     镜像线路越多越需要它（镜像只该转发字节）。
     */
    internal fun verifyApk(file: File, expectedSize: Long, responseSize: Long, expectedSha256: String) {
        if (!file.exists() || file.length() < 100 * 1024) {
            throw IOException("下载的安装包不完整")
        }
        val head = ByteArray(4)
        file.inputStream().use { it.read(head) }
        val isZip = head[0] == 0x50.toByte() && head[1] == 0x4B.toByte()
        if (!isZip) throw IOException("下载的文件不是有效的 APK")

        // 有任何一个可信的大小基准时，做严格比对；不一致说明下载被截断或代理返回了错误页
        val basis = when {
            expectedSize > 0 -> expectedSize
            responseSize > 0 -> responseSize
            else -> 0L
        }
        if (basis > 0L && file.length() != basis) {
            throw IOException("安装包大小不符（${file.length()} / $basis），请重新下载")
        }
        if (expectedSha256.isNotBlank()) {
            val actual = sha256Of(file)
            if (!actual.equals(expectedSha256.trim(), ignoreCase = true)) {
                throw IOException("安装包校验失败（SHA-256 不一致），可能被中间环节改动，请换线路重试")
            }
        }
    }

    /** 文件 SHA-256（小写十六进制） */
    internal fun sha256Of(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    // ------------------------------------------------------------ 安装

    /** Android 8.0+ 需要用户先允许「安装未知应用」 */
    fun canInstall(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
        } else {
            true
        }

    /** 交给系统安装器。失败返回带原因的 [Result] */
    fun install(context: Context, apk: File): Result<Unit> = runCatching {
        // 最后一道闸门：文件 SHA-256 的基准来自 latest.json，而 AUTO 线路会取第三方
        // 镜像的首个响应 —— 若镜像同时伪造清单与安装包，摘要校验会「正确地」放行。
        // 签名证书固化在 APK 内、无法随清单伪造，是与应用来源无关的信任锚。
        if (!AppIntegrity.isTrustedApkFile(context, apk)) {
            throw IOException(AppStrings.s(R.string.uc_bad_signature).ifEmpty { "安装包签名校验失败" })
        }
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apk,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            // clipData 不是装饰：部分 ROM（车机居多）的安装器只认 clipData 里的
            // grant，单靠 FLAG_GRANT_READ_URI_PERMISSION 会读不到文件，
            // 表现为「安装器一闪而过 / 一直转圈」，用户只能杀掉应用重来。
            clipData = android.content.ClipData.newRawUri("apk", uri)
        }
        context.startActivity(intent)
    }.onFailure { if (verbose) Log.w(TAG, "拉起安装器失败", it) }

    /** 跳转到「安装未知应用」授权页 */
    fun unknownSourcesIntent(context: Context): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            null
        }

    // ------------------------------------------------------------ 工具

    /** 一次 GET 的结果：状态码、响应头、正文、连接（供 finally 断开） */
    private class HttpResp(
        val code: Int,
        val headers: Map<String, List<String>>,
        val body: String,
        val connection: HttpURLConnection,
    )

    /**
     * 测一条线路的延迟（v1.1.74，「下载线路」弹窗的「测试延迟」用）。
     *
     * 对该线路的**首个候选 URL**（即 `latest.json`，只有几 KB）发一次带 Range 的小请求，
     * 计时到拿到响应首包为止 —— 只衡量「这条线通不通、快不快」，不比下载大文件的速度。
     * 失败 / 超时 / 非 2xx 一律返回 `null`（界面显示「超时」）。
     */
    fun measureLatency(route: DownloadRoute): Long? {
        // 候选为空（例如 jsDelivr 重排失败）时直接视为测不通，不让 first() 抛 NoSuchElementException。
        val url = checkCandidates(route).firstOrNull() ?: return null
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = PING_TIMEOUT_MS
                readTimeout = PING_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "WindTone-Android/$currentVersion")
                setRequestProperty("Range", "bytes=0-1023") // 只要一小段，拿到首包就断开
            }
            val startedAt = System.currentTimeMillis()
            val code = conn.responseCode
            val elapsed = System.currentTimeMillis() - startedAt
            if (code in 200..299 || code == 206) elapsed else null
        } catch (t: Throwable) {
            if (verbose) Log.w(TAG, "测延迟失败：${route.label}", t)
            null
        } finally {
            runCatching { conn?.inputStream?.close() }
            runCatching { conn?.errorStream?.close() }
            conn?.disconnect()
        }
    }

    /**
     * 统一的 GET 请求：不抛状态码异常，404 也照常返回，由调用方决定文案；
     * 真正的 IO 异常仍然抛出，由调用方翻译。
     */
    private fun httpGet(
        url: String,
        accept: String,
        configure: (HttpURLConnection) -> Unit = {},
        onConnection: ((HttpURLConnection) -> Unit)? = null,
    ): HttpResp {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            // 清单只有几 KB：超时给短一点，多出来的时间留给后续镜像线路。
            // 旧版 10s/15s 且只有一条线，国内直连被阻断时用户要干等 25 秒才看到「超时」。
            connectTimeout = CHECK_CONNECT_TIMEOUT_MS
            readTimeout = CHECK_READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("Accept", accept)
            setRequestProperty("User-Agent", "WindTone-Android/$currentVersion")
            configure(this)
        }
        onConnection?.invoke(conn)
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use {
                readCappedText(it, MAX_MANIFEST_CHARS, failOnOverflow = code in 200..299)
            }.orEmpty()
            HttpResp(code, conn.headerFields.orEmpty(), body, conn)
        } catch (t: Throwable) {
            conn.disconnect()
            throw t
        } finally {
            // 连接由调用方在读完之后断开；这里只兜住异常路径，避免重复 disconnect
        }
    }

    internal fun readCappedText(
        reader: java.io.Reader,
        maxChars: Int = MAX_MANIFEST_CHARS,
        failOnOverflow: Boolean = true,
    ): String {
        val sb = StringBuilder()
        val buf = CharArray(8 * 1024)
        while (sb.length < maxChars) {
            val toRead = minOf(buf.size, maxChars - sb.length)
            val n = reader.read(buf, 0, toRead)
            if (n < 0) break
            sb.append(buf, 0, n)
        }
        if (sb.length >= maxChars && reader.read() >= 0 && failOnOverflow) {
            throw IOException("清单响应过大（超过 ${maxChars / 1024} KB）")
        }
        return sb.toString()
    }

    /** 语义化版本比较：3.10.0 > 3.9.2。非数字段按 0 处理 */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = parseVersion(candidate)
        val b = parseVersion(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun normalizeVersion(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V").trim()

    private fun parseVersion(raw: String): List<Int> =
        normalizeVersion(raw)
            .substringBefore('-')
            .substringBefore('+')
            .split('.')
            .map { it.trim().toIntOrNull() ?: 0 }

    fun plainNotes(raw: String): String {
        if (raw.isBlank()) return ""
        var s = raw.replace("\r\n", "\n")

        // ---- 表格：HTML 与 Markdown 都折成「• 单元格 · 单元格」 ----
        // HTML 的 <tr>：表头（th）与数据（td）同等对待，否则两条通道对不上
        s = RE_HTML_ROW.replace(s) { row ->
            val cells = RE_HTML_CELL.findAll(row.groupValues[1])
                .map { stripTags(it.groupValues[1]).trim() }
                .filter { it.isNotEmpty() }
                .toList()
            if (cells.isEmpty()) "" else "\n• " + cells.joinToString(" · ")
        }
        // Markdown 的 | a | b |：对齐行（| --- | --- |）整行丢掉，其余折成同一种形式
        // 行首行尾一律用 `[ \t]` 而不是 `\s`：`\s` 会吃掉换行，把两行粘成一行
        s = RE_MD_ALIGN_ROW.replace(s, "")
        s = RE_MD_TABLE_ROW.replace(s) { row ->
            val cells = row.groupValues[1].split('|').map { it.trim() }.filter { it.isNotEmpty() }
            if (cells.isEmpty()) "" else "• " + cells.joinToString(" · ")
        }

        // ---- HTML → 文本 ----
        s = RE_HTML_BR.replace(s, "\n")
        s = RE_HTML_BLOCK_CLOSE.replace(s, "\n")
        s = RE_HTML_LI.replace(s, "• ")
        // 先剥标签再解实体：反过来的话，正文里被转义的 &lt; 会变成尖括号被吃掉
        s = stripTags(s)
        s = decodeHtmlEntities(s)

        // ---- Markdown → 文本 ----
        s = RE_MD_HEADING.replace(s, "")
        s = RE_MD_BULLET.replace(s, "• ")
        s = RE_MD_BOLD_STAR.replace(s) { it.groupValues[1] }
        s = RE_MD_BOLD_UNDER.replace(s) { it.groupValues[1] }
        s = RE_MD_CODE.replace(s) { it.groupValues[1] }
        s = RE_MD_LINK.replace(s) { it.groupValues[1] }

        // ---- 收尾：去行首尾空白，连续空行压成一条 ----
        s = RE_TRAILING_SPACE_BEFORE_NL.replace(s, "\n")
        s = RE_LEADING_SPACE.replace(s, "")
        s = RE_BLANK_LINES.replace(s, "\n")
        return s.trim()
    }

    /** 去掉 HTML 标签（单个 `<...>` 视为标签；Release 说明里不存在裸的 `<`） */
    private fun stripTags(s: String): String = RE_ANY_TAG.replace(s, "")

    /**
     * 解码 HTML 实体。认不出的实体**原样保留** —— 宁可显示 `&foo;`，
     * 也不要因为不认识就直接吞掉（信息丢了更难查）。
     */
    private fun decodeHtmlEntities(s: String): String =
        RE_ENTITY.replace(s) { m ->
            val body = m.groupValues[1]
            val decoded = when {
                body.startsWith("#x") || body.startsWith("#X") ->
                    codePoint(body.drop(2).toIntOrNull(16))
                body.startsWith("#") -> codePoint(body.drop(1).toIntOrNull())
                else -> ENTITIES[body.lowercase()]
            }
            decoded ?: m.value
        }

    private fun codePoint(code: Int?): String? =
        if (code == null || code <= 0) null
        else runCatching { String(Character.toChars(code)) }.getOrNull()

    /** 常用命名实体；不追求全覆盖，认不出的会原样保留 */
    private val ENTITIES = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
        "nbsp" to " ", "middot" to "·", "hellip" to "…", "mdash" to "—",
        "ndash" to "–", "times" to "×", "copy" to "©", "reg" to "®",
        "trade" to "™", "laquo" to "«", "raquo" to "»", "deg" to "°",
    )

    // Release 说明排版用的正则：模式都是固定的，提升为常量，避免每次排版都重新编译十几遍
    private val RE_HTML_ROW = Regex("<tr[^>]*>(.*?)</tr>", RegexOption.DOT_MATCHES_ALL)
    private val RE_HTML_CELL = Regex("<t[hd][^>]*>(.*?)</t[hd]>", RegexOption.DOT_MATCHES_ALL)
    private val RE_MD_ALIGN_ROW = Regex("(?m)^[ \\t]*\\|[ \\t:|-]*\\|[ \\t]*$")
    private val RE_MD_TABLE_ROW = Regex("(?m)^[ \\t]*\\|(.+)\\|[ \\t]*$")
    private val RE_HTML_BR = Regex("(?i)<br[^>]*>")
    private val RE_HTML_BLOCK_CLOSE =
        Regex("(?i)</(p|div|h[1-6]|ul|ol|li|table|thead|tbody|tr|blockquote|pre)>")
    private val RE_HTML_LI = Regex("(?i)<li[^>]*>")
    private val RE_MD_HEADING = Regex("(?m)^[ \\t]*#{1,6}[ \\t]*")
    private val RE_MD_BULLET = Regex("(?m)^[ \\t]*[-*+][ \\t]+")
    private val RE_MD_BOLD_STAR = Regex("\\*\\*(.+?)\\*\\*")
    private val RE_MD_BOLD_UNDER = Regex("__(.+?)__")
    private val RE_MD_CODE = Regex("`([^`]+)`")
    private val RE_MD_LINK = Regex("!?\\[([^\\]]*)]\\([^)]*\\)")
    private val RE_TRAILING_SPACE_BEFORE_NL = Regex("[ \\t]+\\n")
    private val RE_LEADING_SPACE = Regex("(?m)^[ \\t]+")
    private val RE_BLANK_LINES = Regex("\\n{2,}")
    private val RE_ANY_TAG = Regex("<[^>]*>")
    private val RE_ENTITY = Regex("&(#x?[0-9a-fA-F]+|[a-zA-Z][a-zA-Z0-9]*);")

    /**
     * 把下载失败翻译成用户可操作的一句话。
     * 手动指定线路时点明是哪条线、并告诉用户去哪里换。
     */
    internal fun describeDownloadFailure(route: DownloadRoute, error: Throwable?): String {
        val base = error?.message?.ifBlank { null }
            ?: AppStrings.s(R.string.uc_net_fallback).ifEmpty { "网络异常" }
        return if (route == DownloadRoute.AUTO) {
            AppStrings.s(R.string.uc_dl_fail_auto, base).ifEmpty {
                "下载失败：$base\n可到「设置 → 更新 → 下载线路」换一条线路，或点「在浏览器中查看发布页」手动下载。"
            }
        } else {
            AppStrings.s(R.string.uc_dl_fail_route, route.label, base).ifEmpty {
                "「${route.label}」线路下载失败：$base\n" +
                    "可到「设置 → 更新 → 下载线路」换成「自动」或其它线路后重试。"
            }
        }
    }

    /** 把异常翻译成用户能看懂、且**能照着做**的一句话 */
    private fun describe(t: Throwable): String = when (t) {
        // DNS 污染在国内很常见，表现就是「网络明明通着却解析不了」，
        // 直接说「网络不可用」会让用户去白折腾路由器。
        is java.net.UnknownHostException ->
            AppStrings.s(R.string.uc_dns).ifEmpty { "无法解析更新服务器地址，请检查网络后重试" }
        is java.net.SocketTimeoutException ->
            AppStrings.s(R.string.uc_timeout).ifEmpty {
                "连接更新服务器超时，请稍后重试，或点「打开发布页面」手动下载"
            }
        is javax.net.ssl.SSLException ->
            AppStrings.s(R.string.uc_ssl).ifEmpty { "安全连接失败，请检查网络环境" }
        is IOException -> AppStrings.s(
            R.string.uc_io,
            t.message ?: AppStrings.s(R.string.uc_retry_later).ifEmpty { "请稍后重试" },
        ).ifEmpty { "网络异常：${t.message ?: "请稍后重试"}" }
        else -> AppStrings.s(
            R.string.uc_check_fail,
            t.message ?: t.javaClass.simpleName,
        ).ifEmpty { "检查更新失败：${t.message ?: t.javaClass.simpleName}" }
    }

    /**
     * 把字节数格式化成 MB，用于界面展示。
     * 大小未知时返回空串 —— 调用点都是「… · ${formatSize(…)}」的拼接形式，
     * 返回空串能让分隔符一并消失，不会显示成「· 未知大小」。
     */
    fun formatSize(bytes: Long): String =
        if (bytes <= 0) "" else "%.2f MB".format(bytes / 1024.0 / 1024.0)

    private const val DIR_NAME = "updates"

    /** DownloadRoute.prefix 里 jsDelivr 的特殊标记（不是 URL 前缀拼接） */
    private const val JSDELIVR_PREFIX_MARK = "jsdelivr:"

    /**
     * GitHub 加速镜像前缀（整串 URL 拼接）。
     * 顺序：国内探测里相对更稳的 gh-proxy.com 在前，ghproxy.net 备用。
     */
    private val MIRROR_PREFIXES = listOf(
        "https://gh-proxy.com/",
        "https://ghproxy.net/",
    )

    /** 检查更新：单条线路的连接 / 读取超时。清单只有几 KB，竞速下可更短 */
    private const val CHECK_CONNECT_TIMEOUT_MS = 4_000
    private const val CHECK_READ_TIMEOUT_MS = 6_000

    /** 检查更新的总预算（并行竞速上限） */
    private const val CHECK_BUDGET_MS = 12_000L

    /**
     * 镜像线返回「已是最新」后的宽限窗口（毫秒）。
     *
     * 镜像 CDN 可能缓存旧清单（最长 12h）：先到的旧结论不能立刻定论，
     * 留一点时间等其它线路返回真实版本；窗口内拿到新版本立刻采用。
     */
    private const val MIRROR_UPTODATE_GRACE_MS = 2_500L

    /** 下载：连接 / 读取超时（大文件；失败后换下一条线路） */
    private const val DOWNLOAD_CONNECT_TIMEOUT_MS = 10_000
    private const val DOWNLOAD_READ_TIMEOUT_MS = 25_000

    /** 测延迟：连接 / 读取超时（结果只要个大概，超时即视为线路不通） */
    private const val PING_TIMEOUT_MS = 4_000

    /** 清单响应体的最大字符数（正常 latest.json 仅几 KB，限制 512 KB 防止恶意镜像无限吐字节 OOM） */
    internal const val MAX_MANIFEST_CHARS = 512 * 1024

    /** 「切换线路」中止旧下载时抛出的标记文案（调用方据此不把它当失败展示） */
    internal const val DOWNLOAD_ABORTED_MSG = "下载已取消（切换线路）"
}
