package com.luckylearning.windtone.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.pm.PackageInfoCompat
import com.luckylearning.windtone.BuildConfig
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.jar.JarFile

/**
 * 安装包完整性（v1.1.97）。
 *
 * ## 解决什么问题
 *
 * 这个项目是公开源码，混淆只能抬高逆向成本；真正能对付「拿官方 APK 改个名 / 塞后门再分发」的是**签名**——
 * 改包者必须重签名才能装到别人机器上，重签名就必然与官方证书不符。
 *
 * ## 做法与边界
 *
 * 启动时读自己的签名证书 SHA-256，与内置白名单比对；不符时**不崩溃、不封禁播放**，
 * 只做两件有实际意义的事：
 *  1. **停掉自更新**（改包版拿不到后续版本，也就没有持续分发价值）；
 *  2. 在「关于与诊断」页与诊断包里**如实标注**为非官方构建。
 *
 * 为什么不封更多功能：本仓库允许任何人自行编译（甚至二次开发），把播放/歌词这些核心能力封掉
 * 会误伤自编译用户，而改包者的真实收益主要来自"能持续更新、能挂广告"，掐更新链路才是要害。
 *
 * ## 与加固的关系
 *
 * 签名校验是加固的替代方案之一，且不改变 APK 签名、不影响覆盖安装 —— 这也是本版**不做加固**的原因。
 */
object AppIntegrity {

    private const val TAG = "WindToneIntegrity"

    /**
     * 官方发布证书的 SHA-256（大写十六进制，无分隔符）。
     *
     * ⚠️ 换签名证书时必须同步改这里，否则官方包会被自己判成"非官方"。
     * 该值与 `scripts/verify-release.sh` / `scripts/verify_apk.py` 校验的是同一个指纹。
     */
    private val TRUSTED_CERT_SHA256 = setOf(
        "75EAECCD7CAB0DB4E30170F52091B3BF80AC0F1D6F89235433EBE2B5876E7398",
    )

    /** 是否为官方签名构建；debug 包恒为 true（不干扰开发） */
    @Volatile
    var isOfficial: Boolean = true
        private set

    /** 当前 APK 的签名证书指纹；取不到时为 null */
    @Volatile
    var certSha256: String? = null
        private set

    /** 在 `Application.onCreate` 里调用一次即可（诊断页与更新检查都读这里的结果） */
    fun evaluate(context: Context) {
        if (BuildConfig.DEBUG) {
            isOfficial = true
            certSha256 = runCatching { readCertSha256(context) }.getOrNull()
            return
        }
        val sha = runCatching { readCertSha256(context) }.getOrNull()
        certSha256 = sha
        isOfficial = sha != null && sha in TRUSTED_CERT_SHA256
        if (!isOfficial) {
            Log.w(TAG, "非官方签名构建：cert=$sha，已停用自更新")
        }
    }

    /**
     * 校验一个**待安装的 APK 文件**是否为官方签名（应用内更新的最后一道闸门）。
     *
     * 为什么必须在下载时的文件 SHA-256 校验之外再做这一层：`latest.json` 里的摘要与 APK
     * 直链来自同一份清单，而 AUTO 线路会竞速采用第三方镜像的首个响应。若某镜像
     * 返回伪造清单（把摘要换成木马包的），文件 SHA-256 校验会「正确地」通过。
     * 签名证书是编译期固化在 APK 里的，攻击者无法在保留官方签名的前提下替换内容，
     * 因此它才是与清单无关的信任锚。
     *
     * 返回 false 时调用方必须拒绝安装；取不到签名（文件损坏 / ROM 拒绝解析）同样拒绝。
     */
    fun isTrustedApkFile(context: Context, apk: File): Boolean {
        // debug 构建用 debug key 签名，与发布白名单无关；自编译调试不该被拦住
        if (BuildConfig.DEBUG) return true
        return runCatching { verifyArchiveTrusted(context, apk) }.getOrDefault(false)
    }

    private fun verifyArchiveTrusted(context: Context, apk: File): Boolean {
        if (!apk.isFile) return false
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val info = pm.getPackageArchiveInfo(apk.absolutePath, flags) ?: return false
        if (!isMatchingPackage(context.packageName, info.packageName)) {
            Log.w(TAG, "APK 包名不匹配：archive=${info.packageName}, installed=${context.packageName}")
            return false
        }
        val installedVersionCode = runCatching {
            PackageInfoCompat.getLongVersionCode(pm.getPackageInfo(context.packageName, 0))
        }.getOrNull()
        val archiveVersionCode = PackageInfoCompat.getLongVersionCode(info)
        if (!isNonDowngrade(installedVersionCode, archiveVersionCode)) {
            Log.w(TAG, "拒绝降级安装包：archive=$archiveVersionCode < installed=$installedVersionCode")
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo ?: return false
            val signers = if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.apkContentsSigners ?: signingInfo.signingCertificateHistory
            }
            if (signers.isNullOrEmpty()) return false
            return signers.all { sha256Hex(it.toByteArray()) in TRUSTED_CERT_SHA256 }
        } else {
            @Suppress("DEPRECATION")
            val signatures = info.signatures
            if (signatures.isNullOrEmpty()) return false
            if (!signatures.all { sha256Hex(it.toByteArray()) in TRUSTED_CERT_SHA256 }) {
                return false
            }
            // API 24–27 上 PackageArchiveInfo(GET_SIGNATURES) 仅读 META-INF 证书块而不逐项核对摘要（Janus 等风险），
            // 这里显式用 JarFile(verify=true) 把所有非目录条目流读到底，触发 JCA JarVerifier 全量验签。
            return verifyJarSignatures(apk, TRUSTED_CERT_SHA256)
        }
    }

    internal fun basePackageName(packageName: String): String =
        packageName.removeSuffix(".debug")

    internal fun isMatchingPackage(installedPackage: String, archivePackage: String?): Boolean =
        !archivePackage.isNullOrBlank() &&
            (archivePackage == installedPackage || archivePackage == basePackageName(installedPackage))

    internal fun isNonDowngrade(installedVersionCode: Long?, archiveVersionCode: Long): Boolean =
        installedVersionCode == null || archiveVersionCode >= installedVersionCode

    internal fun verifyJarSignatures(
        apk: File,
        trustedCertSha256: Set<String> = TRUSTED_CERT_SHA256,
    ): Boolean = runCatching {
        JarFile(apk, true).use { jar ->
            val buf = ByteArray(16 * 1024)
            var hasDex = false
            val entries = jar.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                jar.getInputStream(entry).use { input ->
                    while (input.read(buf) != -1) {
                        // 读到 EOF 以触发 JarVerifier 核对 MANIFEST.MF / CERT.SF 摘要
                    }
                }
                val upper = entry.name.uppercase(Locale.ROOT)
                if (upper.startsWith("META-INF/")) continue
                val certs = entry.certificates
                if (certs.isNullOrEmpty()) return@runCatching false
                if (sha256Hex(certs[0].encoded) !in trustedCertSha256) return@runCatching false
                if (entry.name == "classes.dex") hasDex = true
            }
            hasDex
        }
    }.getOrDefault(false)

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02X".format(it) }

    /** 给用户/诊断看的一句话 */
    fun describe(): String {
        val cert = certSha256
        return when {
            isOfficial -> "官方签名"
            cert == null -> "无法读取签名（已停用自更新）"
            else -> "非官方签名（${cert.take(12)}…，已停用自更新）"
        }
    }

    private fun readCertSha256(context: Context): String? {
        val pm = context.packageManager
        val pkg = context.packageName
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
                .signingInfo
                ?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures
        }
        val bytes = signatures?.firstOrNull()?.toByteArray() ?: return null
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02X".format(it) }
    }
}
