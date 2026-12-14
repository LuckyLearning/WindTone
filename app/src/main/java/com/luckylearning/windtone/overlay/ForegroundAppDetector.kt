package com.luckylearning.windtone.overlay

import android.app.AppOpsManager
import android.app.UiModeManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * 前台应用检测的两个通道的「可用性探测 + 轮询」（v1.1.29，设计见 docs/设计-悬浮窗按应用隐藏.md）。
 *
 * 主通道是 [ForegroundAppService]（无障碍服务，事件即时、常驻）；本对象是备胎与仪表盘：
 *  · [usageStatsGranted] / [accessibilityEnabled] —— 诊断页显示两个通道各自的状态；
 *  · [currentForegroundPackage] —— 诊断页「当前前台」行、轮询共用的一次性查询；
 *  · [pollLoop] —— UsageStats 轮询（1.5s 一次），由 `LyricOverlayService` 在
 *    「有名单要判或记录开着」时启停；
 *  · [logcatReadable] —— 实测 logcat 可读性（诊断项）：万一迪丽放松了读取限制，
 *    就自动加成一个第三来源；读不了也只如实报告，不影响任何功能。
 *
 * ⚠️ **API 兼容**：`OPSTR_GET_USAGE_STATS` 常量是 API 29 才有的，`checkOpNoThrow(String,…)`
 * 也是。minSdk 24，所以常量用字面量，且 28 及以下走「查一秒内事件非空」的降级探测。
 */
internal object ForegroundAppDetector {

    private const val TAG = "WindToneFgDetect"

    /** `AppOpsManager.OPSTR_GET_USAGE_STATS` 的字面量（API 29 才有该常量） */
    private const val OPSTR_GET_USAGE_STATS = "android:get_usage_stats"

    private const val POLL_INTERVAL_MS = 1_500L

    /** [usageStatsGrantedCached] 的缓存有效期 */
    private const val USAGE_STATS_CACHE_MS = 3_000L

    /** `Settings.ACTION_ACCESSIBILITY_DETAILS_SETTINGS`（API 31）的字面量 */
    private const val ACTION_ACCESSIBILITY_DETAILS = "android.settings.ACCESSIBILITY_DETAILS_SETTINGS"

    /** 诊断页要显示的两个通道状态 */
    data class Status(
        val usageStats: Boolean,
        val accessibility: Boolean,
        val logcat: Boolean,
    )

    /**
     * 探测两个通道 + logcat 可读性。
     *
     * @param includeLogcat 是否探测 logcat。**默认 true，但每次重组都调用的 UI 必须
     *   传 false**：`logcatReadable()` 会 `fork/exec` 一个子进程并 `waitFor()`，
     *   单次典型 30~200ms 且阻塞调用线程。设置页曾把它放在 Composable 函数体里，
     *   结果车机上每次前台切换 / 每次拖动设置滑块都卡一次。
     */
    fun status(context: Context, includeLogcat: Boolean = true): Status = Status(
        usageStats = usageStatsGranted(context),
        accessibility = accessibilityEnabled(context),
        logcat = if (includeLogcat) logcatReadable() else false,
    )

    /**
     * [usageStatsGranted] 的短期缓存版。
     *
     * 权限判定是一次 AppOps Binder 调用，而它被放在了两个热路径上：悬浮窗状态
     * 合并流每次歌词换行都要判一次「要不要起 UsageStats 兜底轮询」（未授权时
     * 每次都白跑），诊断页每次重组也探一次。授权状态一个会话内几乎不变，
     * 缓存 [USAGE_STATS_CACHE_MS] 足够 —— 用户刚在设置里授权后最多延迟 3 秒生效。
     */
    fun usageStatsGrantedCached(context: Context): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        val v = usageStatsCached
        if (v >= 0 && now - usageStatsCachedAt < USAGE_STATS_CACHE_MS) return v == 1
        val granted = usageStatsGranted(context)
        usageStatsCached = if (granted) 1 else 0
        usageStatsCachedAt = now
        return granted
    }

    @Volatile
    private var usageStatsCached = -1

    @Volatile
    private var usageStatsCachedAt = 0L

    /**
     * UsageStats 权限是否已授予。
     *
     * 授权页：`ACTION_USAGE_ACCESS_SETTINGS`（迪丽上有没有这一页未知，
     * 所以这只是备胎通道；诊断页会给出跳转与说明）。
     */
    fun usageStatsGranted(context: Context): Boolean = runCatching {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
            ?: return@runCatching false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            ) == AppOpsManager.MODE_ALLOWED
        } else {
            // 28 及以下：没有 String 版 checkOp。降级为「查得到事件即视为已授权」——
            // 未授权时 queryEvents 返回空，这个判据在实践中与权限状态一致。
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
                ?: return@runCatching false
            val now = System.currentTimeMillis()
            usm.queryEvents(now - 60_000, now).let { events ->
                var any = false
                val e = UsageEvents.Event()
                while (events.hasNextEvent()) {
                    events.getNextEvent(e)
                    any = true
                }
                any
            }
        }
    }.getOrDefault(false)

    /**
     * 无障碍服务是否已在系统设置里开启。
     *
     * 判据是 `ENABLED_ACCESSIBILITY_SERVIES` 里有没有本服务的组件名
     * （`包名/com.luckylearning.windtone.overlay.ForegroundAppService`）。
     * 用户在设置里开 / 关都会反映在这里，所以诊断页的状态行是实时的。
     */
    fun accessibilityEnabled(context: Context): Boolean = runCatching {
        val expected = "${context.packageName}/${ForegroundAppService::class.java.name}"
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty()
        enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }.getOrDefault(false)

    /**
     * 跳系统「无障碍设置」页（v1.1.81：多候选 + 兜底，返回是否真的打开了）。
     *
     * 车机（比亚迪 DiLink 等）大量没有 `ACTION_ACCESSIBILITY_SETTINGS` 对应的 Activity，
     * 直接 startActivity 会抛 ActivityNotFoundException —— 旧实现只弹一个 toast，
     * 用户面前就是一个**没有出口**的提示。
     *
     * 现在按可能性从高到低逐个试：标准 action → API 31+ 的本服务详情页 →
     * 各家设置应用的显式组件 → 系统设置首页。全都失败才回 false，
     * 由调用方给出「手动路径 + 使用情况权限」的替代方案。
     */
    fun openAccessibilitySettings(context: Context): Boolean =
        startFirstResolvable(context, accessibilitySettingsIntents(context), "无障碍设置")

    /** 候选 Intent（顺序即优先级；测试可直接断言顺序与兜底项） */
    fun accessibilitySettingsIntents(context: Context): List<Intent> = buildList {
        add(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        // API 31+：直达本服务的开关页，比「列表页里翻到听风」少一步。
        // 用字面量而不是 Settings.ACTION_ACCESSIBILITY_DETAILS_SETTINGS：
        // 常量在部分 SDK 的 android.jar 里解析不到（本工程 compileSdk 35 上实测 Unresolved），
        // 而这串 action 是平台稳定值。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(
                Intent(ACTION_ACCESSIBILITY_DETAILS)
                    .putExtra(
                        Intent.EXTRA_COMPONENT_NAME,
                        android.content.ComponentName(context, ForegroundAppService::class.java),
                    )
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        // 各家设置应用的显式入口：resolve 不到会在 startFirstResolvable 里被跳过。
        // ⚠️ 这里**不放** ACTION_SETTINGS 兜底：兜底必须由调用方显式选择
        // （先给路径向导，用户点「打开系统设置」再去），否则「成功打开设置首页」
        // 会被当成「无障碍页打开了」，用户落在设置首页、没有任何指引。
        ACCESSIBILITY_ACTIVITIES.forEach { (pkg, cls) ->
            add(Intent().setClassName(pkg, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        // 上一轮排障报告（DiLink 5.0 / Android 12）实测：比亚迪的无障碍页不在
        // com.android.settings，而在 **com.byd.carsettings** 的
        // com.byd.systemsettings.accessibility.AccessibilityMainActivity。
        // 硬编码只覆盖已知机型，所以再补一层**动态发现**：把设置类应用里名字含
        // accessibility 的 Activity 全找出来逐个试（见 discoverAccessibilityActivities）。
        discoverAccessibilityActivities(context).forEach { cn ->
            add(Intent().setComponent(cn).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }.distinctBy { it.component?.flattenToString() ?: it.action }

    /**
     * 动态发现「无障碍」相关 Activity（OEM 改名 / 换应用时的通用兜底）。
     *
     * 取数路径：启动器里可见、且包名或应用名像「设置」的应用 → 枚举其 Activity →
     * 名字里含 `accessib` 的收进来。Android 11+ 的包可见性由「能从桌面点到」天然满足，
     * 不需要 QUERY_ALL_PACKAGES。
     *
     * 只返回**显式组件**（不带 action 的 Intent 无法被猜测命中），由调用方逐个 resolve。
     */
    fun discoverAccessibilityActivities(context: Context): List<android.content.ComponentName> {
        val pm = context.packageManager
        val settingsPackages = runCatching {
            pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                0,
            )
        }.getOrDefault(emptyList())
            .mapNotNull { it.activityInfo?.packageName }
            .distinct()
            .filter { pkg ->
                val label = runCatching {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                }.getOrDefault("")
                pkg.contains("setting", ignoreCase = true) ||
                    pkg.contains("byd.carsettings", ignoreCase = true) ||
                    label.contains("设置") ||
                    label.contains("Setting", ignoreCase = true)
            }

        return settingsPackages.flatMap { pkg ->
            val info = runCatching { pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES) }.getOrNull()
            info?.activities.orEmpty()
                .mapNotNull { it.name }
                .filter { it.contains("accessib", ignoreCase = true) }
                .map { android.content.ComponentName(pkg, it) }
        }.distinct().take(8)
    }

    /** 只打开「系统设置首页」（路径向导里的按钮用） */
    fun openSystemSettings(context: Context): Boolean =
        startFirstResolvable(context, listOf(systemSettingsIntent()))

    /** 系统设置首页的 Intent（单独暴露，便于测试断言「兜底是显式选择」） */
    fun systemSettingsIntent(): Intent =
        Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * 是否已在「电池优化」白名单（v1.1.83）。
     *
     * 车机（DiLink）在息屏 / 待机后会冻结后台，1.5 秒轮询就断了 —— 这也是
     * `LyricOverlayService` 前台服务之外唯一还需要用户手动给的一项。
     */
    fun ignoringBatteryOptimizations(context: Context): Boolean = runCatching {
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .isIgnoringBatteryOptimizations(context.packageName)
    }.getOrDefault(false)

    /**
     * 申请「忽略电池优化」。
     *
     * 优先系统弹窗（`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`，需要清单里声明
     * `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`）；有些车机把弹窗裁了，退回白名单列表页，
     * 让用户自己在列表里勾选。返回是否成功打开了某个页面。
     */
    fun requestIgnoreBatteryOptimizations(context: Context): Boolean =
        startFirstResolvable(context, batteryOptimizationIntents(context), "电池优化")

    /**
     * 申请白名单的候选（v1.1.84 起三段）：
     * 1. 系统弹窗（最省事）；
     * 2. 白名单列表页（弹窗被裁的 ROM）；
     * 3. **本应用详情页** —— 车机（DiLink 实测）前两个都打不开，而「应用信息 → 电池 /
     *    耗电管理 → 允许后台活动」几乎每台车机都保留，这是最后的可走路径。
     */
    // BatteryLife：lint 不建议 App 主动引导用户关电池优化，通用应用确实如此。
    // 但本应用是**后台长时间播放**的音乐/车机应用：被 ROM 冻结就等于「放着放着没声了」，
    // 用户主动点「允许后台活动」是这个场景唯一可用的解法。所以这里保留引导。
    @Suppress("BatteryLife")
    fun batteryOptimizationIntents(context: Context): List<Intent> {
        val pm = context.packageManager
        val requestDialog = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            .setData(android.net.Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val whitelistPage = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val appDetails = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(android.net.Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val discovered = discoverBatteryActivities(context).map { cn ->
            // 车机把上面三段都裁掉时，从设置类应用里**动态找**电池 / 省电 / 后台管理页，
            // 逻辑与无障碍的动态发现同源（DiLink 这类 ROM 改名比换实现勤快得多）。
            Intent().setComponent(cn).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        // 2026-11-03：DiLink5 上标准三段（申请弹窗 / 白名单列表页 / 应用详情页）实测
        // **都会**提示「多媒体不支持」—— 仅靠重排顺序解决不了。车厂自带的「应用启动管理」
        // （com.byd.appstartmanagement）才是这台车上真正能「允许后台运行」的入口，
        // 所以车机上把它放在最前面；包不存在时 `getLaunchIntentForPackage` 返回 null，自然跳过。
        val vendorAppStart = APP_START_MANAGEMENT_PACKAGES.mapNotNull { pkg ->
            runCatching { pm.getLaunchIntentForPackage(pkg) }.getOrNull()
                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val ordered = if (isCarHeadUnit(context)) {
            vendorAppStart + discovered + listOf(appDetails, whitelistPage, requestDialog)
        } else {
            listOf(requestDialog, whitelistPage, appDetails) + vendorAppStart + discovered
        }
        return ordered.distinctBy { it.component?.flattenToString() ?: it.action }
    }

    /**
     * 车厂自带的「应用启动管理 / 自启动管理」包名（2026-11-03）。
     *
     * DiLink5 实测：标准电池白名单、应用详情页都会被系统拒成「多媒体不支持」，
     * 但自带的「应用启动管理」（`com.byd.appstartmanagement`）可以逐应用允许
     * 自启动 / 后台活动 —— 这是这台车上真正可用的入口。
     *
     * 已知包名优先（`getLaunchIntentForPackage` 拿不到就跳过），其余机型再由
     * [discoverBatteryActivities] 动态补。
     */
    private val APP_START_MANAGEMENT_PACKAGES = listOf(
        "com.byd.appstartmanagement",
        "com.byd.appmanager",
        "com.byd.bydsettings",
        "com.byd.power",
        "com.byd.carsettings",
    )

    /**
     * 是否运行在车机（汽车 UI 模式）上。
     *
     * 用途不是"识别车型"，而是决定**系统设置页的跳转顺序**：车机常把标准申请页裁掉、
     * 或直接拒绝（DiLink5 上 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` 会提示「多媒体不支持」）。
     *
     * 三个判据任一成立即算车机：`UiModeManager` 当前为 CAR；系统声明 `FEATURE_AUTOMOTIVE`；
     * 品牌 / 机型串里含 `byd` / `dilink`。
     *
     * 第三条是**必要兜底**：上一轮 DiLink5 诊断包实测，系统虽声明了 automotive 特性，
     * 但个别固件的 `UiModeManager` 并不报 CAR。若不认 BYD，就会继续落到「多媒体不支持」的死页。
     * 本项目就是面向比亚迪车机，认品牌没有误伤风险；都不成立时返回 false（手机 / 平板）。
     */
    fun isCarHeadUnit(context: Context): Boolean = runCatching {
        val brand = listOf(Build.MANUFACTURER, Build.BRAND, Build.MODEL, Build.DEVICE)
            .joinToString(" ").lowercase()
        val knownCar = brand.contains("byd") || brand.contains("dilink")
        val carUi = (context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)
            ?.currentModeType == Configuration.UI_MODE_TYPE_CAR
        val automotive = context.packageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)
        knownCar || carUi || automotive
    }.getOrDefault(false)

    /**
     * 动态发现「电池 / 省电 / 后台管理」相关 Activity（v1.1.87）。
     *
     * 只认名字里带 battery / power / optimiz / background 的页面 —— 宁可少找，
     * 不要去点一个语焉不详的系统页面。
     */
    fun discoverBatteryActivities(context: Context): List<android.content.ComponentName> {
        val pm = context.packageManager
        val settingsPackages = runCatching {
            pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                0,
            )
        }.getOrDefault(emptyList())
            .mapNotNull { it.activityInfo?.packageName }
            .distinct()
            .filter { pkg ->
                val label = runCatching {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                }.getOrDefault("")
                val looksSettings = pkg.contains("setting", ignoreCase = true) ||
                    label.contains("设置") ||
                    label.contains("Setting", ignoreCase = true)
                // 2026-11-03：车厂常把「允许后台运行」放进自带的「应用启动管理 / 权限管理」
                // （DiLink 是 com.byd.appstartmanagement），包名与标签都不带「设置」，
                // 旧过滤会把它整个漏掉。这里按包名特征补上，并保留全部 byd 应用兜底。
                val looksAppManager = listOf(
                    "appstart", "appmanage", "autostart", "startmanage",
                    "permission", "security",
                ).any { pkg.contains(it, ignoreCase = true) }
                looksSettings || looksAppManager || pkg.contains("byd", ignoreCase = true)
            }

        // v1.1.89 收紧：`power` 单用会把「能量回收 / 充电」页也捞进来
        // （实测命中了 com.byd.newenergy.energy.view.PowerRecharge.PowerRechargeDialogActivity），
        // 所以 power 必须与 save/manager/usage/consumption 同现才算；充电 / 能量类一律排除。
        return settingsPackages.flatMap { pkg ->
            val info = runCatching { pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES) }.getOrNull()
            info?.activities.orEmpty()
                .mapNotNull { it.name }
                .filter { looksLikeBatteryPage(it) }
                .map { android.content.ComponentName(pkg, it) }
        }.distinct().take(6)
    }

    /**
     * 类名像不像「电池 / 省电 / 后台管理」页（v1.1.89 抽出成纯函数，便于单测）。
     *
     * 为什么不能只用 `power` 一个词：DiLink 上实测会把
     * `...newenergy.energy.view.PowerRecharge.PowerRechargeDialogActivity`
     * （能量回收 / 充电）也当成电池页 —— 点进去是充电设置，用户只会更困惑。
     * 所以充电 / 能量类一律排除，`power` 必须与 manager / usage / consumption 同现。
     */
    internal fun looksLikeBatteryPage(className: String): Boolean {
        val lower = className.lowercase()
        // 充电 / 能量类一律排除；桌面也别误认（部分设置应用里有 Launcher 命名的页面）
        val excluded = listOf("recharge", "charge", "energy", "newenergy", "launcher", "home")
        if (excluded.any { lower.contains(it) }) return false
        val strong = listOf(
            "battery", "optimiz", "background", "powersave", "power_save",
            // 2026-11-03：DiLink 把「允许后台运行」放在自带的「应用启动管理」里
            // （com.byd.appstartmanagement），类名多为 AppStart/AutoStart/StartManagement，
            // 不含 battery/power —— 旧过滤把这条路整个漏掉了，才会只剩「多媒体不支持」的死页。
            "appstart", "autostart", "auto_start", "startmanage", "startup",
            "appmanage", "app_manage", "keepalive", "keep_alive", "selfstart", "self_start",
            "restrict",
        )
        if (strong.any { lower.contains(it) }) return true
        val powerQualified = listOf("powermanager", "powerusage", "powerconsumption", "power_settings")
        return lower.contains("power") && powerQualified.any { lower.contains(it) }
    }

    // ---------------------------------------------------------------- 后台限制探测

    /** 当前是否处于省电模式（车机低电量时也会限后台） */
    fun powerSaveMode(context: Context): Boolean = runCatching {
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager).isPowerSaveMode
    }.getOrDefault(false)

    /** 系统是否把这个应用标成「限制后台活动」（API 28+，用户/车厂显式设置过） */
    fun backgroundRestricted(context: Context): Boolean? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            (context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager)
                .isBackgroundRestricted
        } else {
            null
        }
    }.getOrNull()

    /**
     * `android:runAnyInBackground` 的 AppOps 模式（v1.1.87）。
     *
     * 车厂常常不用「电池优化白名单」而用 AppOps 直接压后台（DiLink 就是），
     * 所以「白名单没加」不代表后台被限 —— 这一行才是真正的判据之一。
     */
    fun runInBackgroundMode(context: Context): String {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
            ?: return "取不到 AppOpsManager"
        // v1.1.89：DiLink 上 `android:runAnyInBackground` 会抛 IllegalArgumentException
        // （这个 op 在它的 AppOps 表里没登记）。逐个试两个历史名称，全不行就如实说「不支持」，
        // 而不是把异常类名当成结论。
        val ops = listOf("android:runAnyInBackground", "android:runInBackground")
        for (op in ops) {
            val result = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    appOps.unsafeCheckOpNoThrow(op, Process.myUid(), context.packageName)
                } else {
                    @Suppress("DEPRECATION")
                    appOps.checkOpNoThrow(op, Process.myUid(), context.packageName)
                }
            }
            if (result.isSuccess) {
                return when (val mode = result.getOrThrow()) {
                    AppOpsManager.MODE_ALLOWED -> "允许(0)  [$op]"
                    AppOpsManager.MODE_IGNORED -> "被忽略/拒绝(1)  [$op]"
                    AppOpsManager.MODE_ERRORED -> "报错(2)  [$op]"
                    AppOpsManager.MODE_DEFAULT -> "默认(3)  [$op]"
                    else -> "MODE_$mode  [$op]"
                }
            }
        }
        return "本机不支持该查询（两个 op 名都不认）"
    }

    /**
     * 跳系统「使用情况权限」页（多候选 + 兜底）。
     *
     * 这是无障碍不可用时的**等效通道**（轮询 1.5 秒，够判「切到哪个应用」），
     * 所以它必须比无障碍更容易打开。
     */
    fun openUsageAccessSettings(context: Context): Boolean =
        startFirstResolvable(context, usageAccessIntents(), "使用情况访问")

    fun usageAccessIntents(): List<Intent> = buildList {
        add(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        USAGE_ACCESS_ACTIVITIES.forEach { (pkg, cls) ->
            add(Intent().setClassName(pkg, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }.distinctBy { it.component?.flattenToString() ?: it.action }

    /**
     * 系统**当前认为在运行**的无障碍服务（v1.1.86）。
     *
     * 与 [accessibilityEnabled] 的区别很关键：后者读 Secure 设置，只说明「用户勾过」；
     * 车机若把服务进程杀掉而没有重新绑定，设置里仍然是勾着的，但这里会空 ——
     * 这正是「无障碍开着却不生效」的典型形态。
     */
    fun activeAccessibilityServices(context: Context): List<String> = runCatching {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE)
            as? android.view.accessibility.AccessibilityManager
            ?: return@runCatching emptyList()
        am.getEnabledAccessibilityServiceList(
            android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK,
        ).mapNotNull { info ->
            info.resolveInfo?.serviceInfo?.let { "${it.packageName}/${it.name}" }
        }
    }.getOrDefault(emptyList())

    /** 本机是否**存在**无障碍设置页（车机常被裁掉；仅用于如实展示状态，不影响跳转） */
    fun canOpenAccessibilityPage(context: Context): Boolean =
        accessibilitySettingsIntents(context).any { resolvable(context, it) }


    private fun resolvable(context: Context, intent: Intent): Boolean = runCatching {
        context.packageManager.resolveActivity(intent, 0) != null
    }.getOrDefault(false)

    /**
     * 逐个尝试，返回是否有一个成功启动。
     *
     * 先 `resolveActivity` 过滤（不抛异常的判断），再 startActivity；
     * startActivity 仍可能因权限 / 导出限制失败，所以还要包一层 runCatching 继续试下一个。
     */
    private fun startFirstResolvable(
        context: Context,
        intents: List<Intent>,
        label: String = "OPEN",
    ): Boolean {
        var tried = 0
        for (intent in intents) {
            val resolvable = runCatching {
                context.packageManager.resolveActivity(intent, 0) != null
            }.getOrDefault(false)
            if (!resolvable) continue
            tried += 1
            val ok = runCatching { context.startActivity(intent) }.isSuccess
            if (ok) {
                // v1.1.89：把「打开成功」也记一条 —— 用户反馈「点不开」时，
                // 这条能区分「没找到页面」与「找到了但启动失败」。
                com.luckylearning.windtone.diag.DiagLog.log(
                    "OPEN",
                    "$label 打开成功：$tried/${intents.size} ${intent.component ?: intent.action}",
                )
                return true
            }
            com.luckylearning.windtone.diag.DiagLog.log(
                "OPEN",
                "$label 启动失败（可解析但起不来）：${intent.component ?: intent.action}",
            )
        }
        com.luckylearning.windtone.diag.DiagLog.log("OPEN", "$label 全部失败：可解析的有 $tried 个")
        return false
    }

    /** 常见 ROM 的无障碍设置页组件（找不到就跳过，不报错） */
    private val ACCESSIBILITY_ACTIVITIES = listOf(
        "com.android.settings" to "com.android.settings.Settings\$AccessibilitySettingsActivity",
        "com.android.settings" to "com.android.settings.accessibility.AccessibilitySettings",
        "com.android.settings" to "com.android.settings.Settings\$AccessibilitySettings",
        // 比亚迪 DiLink 5.0（Android 12）实测：设置应用是 com.byd.carsettings，
        // 无障碍页是 com.byd.systemsettings.accessibility.AccessibilityMainActivity
        // （由排障报告「设置类应用」一栏发现，2026-10-24）。
        "com.byd.carsettings" to "com.byd.systemsettings.accessibility.AccessibilityMainActivity",
        "com.byd.carsettings" to "com.byd.systemsettings.accessibility.DescriptionActivity",
        "com.byd.settings" to "com.byd.settings.Settings\$AccessibilitySettingsActivity",
        "com.byd.settings" to "com.byd.settings.accessibility.AccessibilitySettings",
    )

    private val USAGE_ACCESS_ACTIVITIES = listOf(
        "com.android.settings" to "com.android.settings.Settings\$UsageAccessSettingsActivity",
        "com.android.settings" to "com.android.settings.usage.UsageAccessSettings",
        "com.byd.settings" to "com.byd.settings.Settings\$UsageAccessSettingsActivity",
    )

    /**
     * 当前前台应用的包名（UsageStats，一次性查询最近 10 秒的最后一个 ACTIVITY_RESUMED）。
     *
     * 拿不到（未授权 / 系统刚起还没有事件）返回 null —— 调用方按「不知道」处理，
     * **不猜、不隐藏**。
     */
    fun currentForegroundPackage(context: Context): String? = runCatching {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return@runCatching null
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(now - 10_000, now)
        var pkg: String? = null
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                pkg = e.packageName
            }
        }
        pkg
    }.getOrNull()

    /**
     * 轮询循环：每 1.5s 查一次前台应用，发现切换就回调。
     *
     * 只在「有名单要判 / 记录开着」且 UsageStats 已授权时由
     * `LyricOverlayService` 启动；协程一取消就退，不再查一个字节。
     */
    suspend fun pollLoop(context: Context, onSwitch: (String) -> Unit) {
        val appContext = context.applicationContext
        while (currentCoroutineContext().isActive) {
            // `queryEvents` 是跨进程 Binder 调用（要取回最近 10 秒窗口里的全部事件）。
            // 调用方 `LyricOverlayService` 的 scope 是 `Dispatchers.Main.immediate`，
            // 原先这里每 1.5 秒就在主线程做一次 IPC —— 车机上常年不停，
            // 与 Compose 帧、悬浮窗 `updateViewLayout` 抢同一根线程，属于
            // 「逻辑正确但一定掉帧」。查询放 IO，状态写回留在主线程。
            val pkg = withContext(Dispatchers.IO) { currentForegroundPackage(appContext) }
            if (pkg != null && ForegroundAppState.report(pkg)) {
                onSwitch(pkg)
            }
            delay(POLL_INTERVAL_MS)
        }
    }

    /**
     * logcat 可读性实测（诊断项，不作为正式通道）。
     *
     * Android 4.1 起应用默认只能读自己的日志；读全量要 `READ_LOGS`（adb 授予）。
     * 这里尝试起一个 50ms 的 logcat：读得到非空输出就报告「可读」——
     * 多数定制 ROM 是读不到的，如实报告即可，不影响任何功能。
     */
    fun logcatReadable(): Boolean = runCatching {
        val process = ProcessBuilder("logcat", "-t", "1").redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()
        output.isNotBlank()
    }.getOrElse { e ->
        Log.d(TAG, "logcat 不可读（预期如此）", e)
        false
    }
}
