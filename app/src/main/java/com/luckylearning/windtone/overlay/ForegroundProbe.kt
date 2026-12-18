package com.luckylearning.windtone.overlay

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.util.Log
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.ui.AppStrings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 悬浮窗隐藏通道的**现场取证报告**（v1.1.82，v1.3.51 移除无障碍通道）。
 *
 * 起因：比亚迪 DiLink 把「使用情况访问」设置页裁掉过时，用户点按钮只看到一句
 * 「打不开」；远程又看不到车机里到底有什么，只能靠猜。这个报告把三件事一次说清：
 *
 *  1. **权限通道能不能用** —— UsageStats 的 AppOps 模式、设置页能否解析；
 *  2. **零权限通道的状态** —— `sys.byd.pano` 当前值与「360 全景时隐藏」开关；
 *  3. **按应用隐藏的实际输入** —— 当前前台包名、隐藏名单、最近切换、后台限制。
 *
 * v1.3.51 起 360 隐藏不再依赖无障碍服务：原「无障碍页 / 服务声明 / 看护 / adb 开启」
 * 整段报告删除（服务已不存在，留着只会误导排障）。
 *
 * 纯函数 [buildReport] 只吃 [Facts]，不碰框架 —— 报告格式可以在 JVM 单测里钉死；
 * [collect] 负责取数。两者分开是为了「报告里少一行」这种退化能被测试拦住。
 */
internal object ForegroundProbe {

    private const val TAG = "WindToneProbe"

    /** 取到的全部事实（全部来自系统查询，不含推断） */
    data class Facts(
        val collectedAt: Long,
        val manufacturer: String,
        val model: String,
        val device: String,
        val androidRelease: String,
        val sdkInt: Int,
        val appPackage: String,
        val appVersion: String,
        /** 使用情况访问页：能否解析 */
        val usageAccessPageResolvable: Boolean,
        /** 「360 全景时隐藏」开关 */
        val hideWhenPano: Boolean = false,
        /** 360 全景是否打开（读 sys.byd.pano） */
        val panoOpen: Boolean = false,
        /** sys.byd.pano 原始值（空串 = 读不到） */
        val panoRaw: String = "",
        /** 轮询看到的前台包名 */
        val liveForeground: String? = null,
        /** 当前「不显示悬浮窗的应用」名单 */
        val hiddenApps: List<String> = emptyList(),
        /** 最近的前台切换（旧的在前，最多 20 条）：判断事件到底有没有来 */
        val recentSwitches: List<Pair<String, Long>> = emptyList(),
        /** 省电模式（车机低电时也会限后台） */
        val powerSaveMode: Boolean = false,
        /** 系统是否显式标记「限制后台活动」；null = 该版本查不到 */
        val backgroundRestricted: Boolean? = null,
        /** AppOps android:runAnyInBackground 的模式（车厂常用它代替电池白名单） */
        val runInBackgroundMode: String = "—",
        /** 电池优化页的候选解析结果 */
        val batteryCandidates: List<Candidate> = emptyList(),
        /** UsageStats 的 AppOps 模式（数值 + 人话） */
        val usageStatsMode: String,
        /** UsageStats 是否视为已授权 */
        val usageStatsGranted: Boolean,
        /** 是否在电池优化白名单里（车机杀后台的首要嫌疑） */
        val ignoringBatteryOptimizations: Boolean,
        /** 当前前台包名（null = 查不到/未授权） */
        val currentForeground: String?,
        /** 候选 Intent 的逐条解析结果（顺序即尝试顺序） */
        val candidates: List<Candidate>,
        /** logcat 是否可读（可读就有第三个信息来源） */
        val logcatReadable: Boolean,
    )

    data class Candidate(
        val label: String,
        val target: String,
        val resolvable: Boolean,
    )

    /** 取数（每项都 runCatching，任何一项失败只影响那一行，不整份失败） */
    fun collect(context: Context): Facts {
        val pm = context.packageManager
        val appVersion = runCatching {
            pm.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "—"

        val usageCandidates = ForegroundAppDetector.usageAccessIntents()

        fun resolvable(intent: Intent): Boolean = runCatching {
            pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) != null
        }.getOrDefault(false)

        val mode = runCatching {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val m = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    "android:get_usage_stats",
                    Process.myUid(),
                    context.packageName,
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow("android:get_usage_stats", Process.myUid(), context.packageName)
            }
            when (m) {
                AppOpsManager.MODE_ALLOWED -> "MODE_ALLOWED(0)"
                AppOpsManager.MODE_IGNORED -> "MODE_IGNORED(1)"
                AppOpsManager.MODE_ERRORED -> "MODE_ERRORED(2)"
                AppOpsManager.MODE_DEFAULT -> "MODE_DEFAULT(3)"
                else -> "MODE_$m"
            }
        }.getOrElse { AppStrings.s(R.string.fp_query_failed, it.javaClass.simpleName) }

        val prefs = Prefs(context)
        return Facts(
            collectedAt = System.currentTimeMillis(),
            manufacturer = Build.MANUFACTURER.orEmpty(),
            model = Build.MODEL.orEmpty(),
            device = Build.DEVICE.orEmpty(),
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            appPackage = context.packageName,
            appVersion = appVersion,
            usageAccessPageResolvable = usageCandidates.any(::resolvable),
            hideWhenPano = prefs.lyricOverlayHideWhenPano,
            panoOpen = PanoStateReader.isOpen(),
            panoRaw = PanoStateReader.readRaw().orEmpty(),
            liveForeground = ForegroundAppState.currentPkg.value,
            hiddenApps = prefs.lyricOverlayHiddenApps.sorted(),
            recentSwitches = ForegroundAppState.recent().map { it.pkg to it.atMillis },
            powerSaveMode = ForegroundAppDetector.powerSaveMode(context),
            backgroundRestricted = ForegroundAppDetector.backgroundRestricted(context),
            runInBackgroundMode = ForegroundAppDetector.runInBackgroundMode(context),
            batteryCandidates = ForegroundAppDetector.batteryOptimizationIntents(context).map {
                Candidate(AppStrings.s(R.string.fp_label_battery), describe(it), resolvable(it))
            },
            usageStatsMode = mode,
            usageStatsGranted = ForegroundAppDetector.usageStatsGranted(context),
            ignoringBatteryOptimizations = ForegroundAppDetector.ignoringBatteryOptimizations(context),
            currentForeground = ForegroundAppDetector.currentForegroundPackage(context),
            candidates = usageCandidates.map {
                Candidate(AppStrings.s(R.string.fp_label_usage), describe(it), resolvable(it))
            } + Candidate(
                AppStrings.s(R.string.fp_label_settings_home),
                Settings.ACTION_SETTINGS,
                resolvable(ForegroundAppDetector.systemSettingsIntent()),
            ),
            logcatReadable = ForegroundAppDetector.logcatReadable(),
        )
    }

    private fun describe(intent: Intent): String =
        intent.component?.let { "${it.packageName}/${it.className}" }
            // 2026-11-03：车厂「应用启动管理」用的是 `getLaunchIntentForPackage`，
            // 没有显式 component，只有 package + MAIN/LAUNCHER；不带上包名的话
            // 报告里会变成一串看不懂的 `android.intent.action.MAIN`。
            ?: intent.`package`?.let { "$it (launch)" }
            ?: intent.action.orEmpty()

    /**
     * 报告正文（纯函数，单测直接喂 [Facts]）。
     *
     * 版式刻意保持「一行一个事实、冒号右边是取值」，方便用户整段复制粘贴回来，
     * 也方便我们用肉眼比对两台车的差异。
     */
    fun buildReport(facts: Facts): String {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(facts.collectedAt))
        val sb = StringBuilder()
        fun s(id: Int, vararg args: Any) = AppStrings.s(id, *args)
        fun mark(ok: Boolean) = if (ok) s(R.string.fp_resolvable) else s(R.string.fp_not_resolvable)

        sb.appendLine(s(R.string.fp_report_title))
        sb.appendLine(s(R.string.fp_collected_at, time))
        sb.appendLine(s(R.string.fp_device, facts.manufacturer, facts.model, facts.device))
        sb.appendLine(s(R.string.fp_system, facts.androidRelease, facts.sdkInt))
        sb.appendLine(s(R.string.fp_app, facts.appPackage, facts.appVersion))
        sb.appendLine()

        sb.appendLine(s(R.string.fp_sec_conclusion))
        sb.appendLine(
            s(
                R.string.fp_usage,
                s(if (facts.usageStatsGranted) R.string.fp_usage_granted else R.string.fp_usage_denied),
            ),
        )
        sb.appendLine(
            s(
                R.string.fp_pano,
                s(if (facts.panoOpen) R.string.fp_pano_open else R.string.fp_pano_closed),
                facts.panoRaw.ifBlank { s(R.string.fp_empty) },
                yesNo(facts.hideWhenPano),
            ),
        )
        sb.appendLine(s(R.string.fp_recommend, recommend(facts)))
        sb.appendLine()

        sb.appendLine(s(R.string.fp_sec_usage))
        sb.appendLine(s(R.string.fp_usage_appops, facts.usageStatsMode))
        sb.appendLine(s(R.string.fp_usage_judged, yesNo(facts.usageStatsGranted)))
        sb.appendLine(
            s(
                R.string.fp_usage_page,
                s(if (facts.usageAccessPageResolvable) R.string.fp_resolvable else R.string.fp_not_resolvable),
            ),
        )
        sb.appendLine(
            s(
                R.string.fp_fg_pkg,
                facts.currentForeground ?: s(R.string.fp_fg_unavailable),
            ),
        )
        sb.appendLine(s(R.string.fp_logcat, yesNo(facts.logcatReadable)))
        sb.appendLine()

        sb.appendLine(s(R.string.fp_sec_bg))
        sb.appendLine(
            s(
                R.string.fp_battery_whitelist,
                s(if (facts.ignoringBatteryOptimizations) R.string.fp_battery_in else R.string.fp_battery_out),
            ),
        )
        sb.appendLine(s(R.string.fp_power_save, yesNo(facts.powerSaveMode)))
        sb.appendLine(
            s(
                R.string.fp_bg_restricted,
                when (facts.backgroundRestricted) {
                    true -> s(R.string.fp_bg_restricted_yes)
                    false -> s(R.string.fp_bg_restricted_no)
                    null -> s(R.string.fp_bg_restricted_unknown)
                },
            ),
        )
        sb.appendLine(s(R.string.fp_run_bg_appops, facts.runInBackgroundMode))
        sb.appendLine(s(R.string.fp_battery_candidates))
        if (facts.batteryCandidates.isEmpty()) {
            sb.appendLine(s(R.string.fp_no_candidates))
        } else {
            facts.batteryCandidates.forEach {
                sb.appendLine(s(R.string.fp_candidate_line, mark(it.resolvable), it.target))
            }
        }
        sb.appendLine()

        sb.appendLine(s(R.string.fp_sec_hidden))
        if (facts.hiddenApps.isEmpty()) {
            sb.appendLine(s(R.string.fp_hidden_empty))
        } else {
            facts.hiddenApps.forEach { pkg ->
                val tail = if (pkg == facts.liveForeground) s(R.string.fp_hidden_hit) else ""
                sb.appendLine(s(R.string.fp_hidden_item, pkg, tail))
            }
        }
        sb.appendLine(s(R.string.fp_live_fg, facts.liveForeground ?: s(R.string.fp_no_events)))
        sb.appendLine(
            s(
                R.string.fp_list_hit,
                yesNo(facts.liveForeground != null && facts.liveForeground in facts.hiddenApps),
            ),
        )
        sb.appendLine()

        sb.appendLine(s(R.string.fp_sec_switches))
        if (facts.recentSwitches.isEmpty()) {
            sb.appendLine(s(R.string.fp_switches_empty))
        } else {
            val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
            facts.recentSwitches.takeLast(20).forEach { (pkg, at) ->
                sb.appendLine("${fmt.format(Date(at))}  $pkg")
            }
        }
        sb.appendLine()

        sb.appendLine(s(R.string.fp_sec_candidates))
        facts.candidates.forEach {
            sb.appendLine(s(R.string.fp_candidate_labeled, mark(it.resolvable), it.label, it.target))
        }
        sb.appendLine()
        sb.appendLine(s(R.string.fp_report_end))
        return sb.toString()
    }

    private fun recommend(facts: Facts): String = when {
        facts.panoOpen && facts.hideWhenPano -> AppStrings.s(R.string.fp_rec_pano_active)
        facts.usageStatsGranted -> AppStrings.s(R.string.fp_rec_usage)
        facts.usageAccessPageResolvable -> AppStrings.s(R.string.fp_rec_open_usage)
        else -> AppStrings.s(R.string.fp_rec_no_channel)
    }

    private fun yesNo(v: Boolean) =
        AppStrings.s(if (v) R.string.fp_yes else R.string.fp_no)

    /**
     * 把报告落盘到应用私有目录（卸载即清），返回路径。
     *
     * 车机上「复制粘贴」不一定方便，落盘后可用文件管理器 / USB 取走，
     * 也便于连续多次采集后对比。
     */
    private const val KEEP_FILES = 3

    fun saveToFile(context: Context, report: String): String? = runCatching {
        val dir = java.io.File(context.getExternalFilesDir(null) ?: context.filesDir, "diagnostics")
        if (!dir.exists()) dir.mkdirs()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = java.io.File(dir, "fg_probe_$stamp.txt")
        file.writeText(report)
        prune(dir)
        file.absolutePath
    }.getOrElse {
        Log.w(TAG, AppStrings.s(R.string.fp_save_failed), it)
        null
    }

    internal fun prune(dir: java.io.File) {
        val files = dir.listFiles()?.filter { it.isFile && it.name.startsWith("fg_probe_") } ?: return
        if (files.size <= KEEP_FILES) return
        files.sortedWith(
            compareByDescending<java.io.File> { it.lastModified() }.thenByDescending { it.name },
        )
            .drop(KEEP_FILES)
            .forEach { runCatching { it.delete() } }
    }
}
