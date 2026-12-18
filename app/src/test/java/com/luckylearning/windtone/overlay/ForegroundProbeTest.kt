package com.luckylearning.windtone.overlay

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.ui.AppStrings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 排障报告的版式与结论（i18n 后正文走 `fp_*`；v1.3.51 移除无障碍段）。
 *
 * 为什么要测这份文本：车机问题只能靠用户把报告贴回来，**少一行关键事实**就会
 * 多一轮往返。这里把「结论段必须回答哪几件事」「不可解析的候选必须打叉」
 * 「360 属性与隐藏开关必须呈现」逐条钉住。
 *
 * 取数部分（[ForegroundProbe.collect]）依赖真实 PM/系统设置，只能在真机验；
 * 版式与推荐逻辑是纯函数，放在这里锁（Robolectric zh-rCN 对齐中文断言）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, qualifiers = "zh-rCN")
class ForegroundProbeTest {

    @Before
    fun setUp() {
        AppStrings.init(ApplicationProvider.getApplicationContext())
    }

    private fun facts(
        usageAccessPageResolvable: Boolean = false,
        usageStatsGranted: Boolean = false,
        panoOpen: Boolean = false,
        panoRaw: String = "",
        hideWhenPano: Boolean = true,
        currentForeground: String? = null,
        liveForeground: String? = null,
        hiddenApps: List<String> = emptyList(),
        recentSwitches: List<Pair<String, Long>> = emptyList(),
        ignoringBatteryOptimizations: Boolean = false,
        powerSaveMode: Boolean = false,
        backgroundRestricted: Boolean? = false,
        runInBackgroundMode: String = "默认(3)",
        batteryCandidates: List<ForegroundProbe.Candidate> = emptyList(),
        candidates: List<ForegroundProbe.Candidate> = listOf(
            ForegroundProbe.Candidate("使用情况", "android.settings.USAGE_ACCESS_SETTINGS", usageAccessPageResolvable),
        ),
    ) = ForegroundProbe.Facts(
        collectedAt = 1_700_000_000_000L,
        manufacturer = "BYD",
        model = "DiLink 4.0",
        device = "byd",
        androidRelease = "10",
        sdkInt = 29,
        appPackage = "com.luckylearning.windtone",
        appVersion = "1.3.51",
        usageAccessPageResolvable = usageAccessPageResolvable,
        hideWhenPano = hideWhenPano,
        panoOpen = panoOpen,
        panoRaw = panoRaw,
        usageStatsMode = "MODE_DEFAULT(3)",
        usageStatsGranted = usageStatsGranted,
        currentForeground = currentForeground,
        candidates = candidates,
        logcatReadable = false,
        liveForeground = liveForeground,
        hiddenApps = hiddenApps,
        recentSwitches = recentSwitches,
        ignoringBatteryOptimizations = ignoringBatteryOptimizations,
        powerSaveMode = powerSaveMode,
        backgroundRestricted = backgroundRestricted,
        runInBackgroundMode = runInBackgroundMode,
        batteryCandidates = batteryCandidates,
    )

    @Test
    fun `360 属性打开且开关开时结论指向零权限通道`() {
        val report = ForegroundProbe.buildReport(facts(panoOpen = true, panoRaw = "1"))
        assertTrue(report.contains("360 全景：已打开（sys.byd.pano=1，隐藏开关=是）"))
        assertTrue(report.contains("当前可用方案：360 全景属性（无需权限）"))
    }

    @Test
    fun `360 属性读不到时如实呈现原值为空`() {
        val report = ForegroundProbe.buildReport(facts())
        assertTrue(report.contains("360 全景：未打开（sys.byd.pano=（空），隐藏开关=是）"))
    }

    @Test
    fun `使用情况授权结论与页面解析结果如实呈现`() {
        val report = ForegroundProbe.buildReport(facts(usageAccessPageResolvable = true, usageStatsGranted = true))
        assertTrue(report.contains("使用情况访问：已授权"))
        assertTrue(report.contains("使用情况访问页：可解析"))
        assertTrue(report.contains("当前可用方案：使用情况访问（按应用隐藏，延迟约 1.5 秒）"))
    }

    @Test
    fun `两个通道都不可用时结论是默认放行`() {
        val report = ForegroundProbe.buildReport(facts())
        assertTrue(report.contains("当前可用方案：360 属性不可读，且未授权使用情况访问；悬浮窗按默认放行"))
    }

    @Test
    fun `候选不可解析时打叉，可解析时标注可解析`() {
        val report = ForegroundProbe.buildReport(
            facts(candidates = listOf(ForegroundProbe.Candidate("使用情况", "android.settings.USAGE_ACCESS_SETTINGS", true))),
        )
        assertTrue(report.contains("[可解析] 使用情况：android.settings.USAGE_ACCESS_SETTINGS"))
        val blocked = ForegroundProbe.buildReport(
            facts(candidates = listOf(ForegroundProbe.Candidate("使用情况", "android.settings.USAGE_ACCESS_SETTINGS", false))),
        )
        assertTrue(blocked.contains("[  ×  ] 使用情况：android.settings.USAGE_ACCESS_SETTINGS"))
    }

    @Test
    fun `电池优化与前台包名如实呈现`() {
        val report = ForegroundProbe.buildReport(facts(currentForeground = "com.byd.launcher"))
        assertTrue(report.contains("电池优化白名单：未加入"))
        assertTrue(report.contains("当前前台包名：com.byd.launcher"))
    }

    @Test
    fun `名单命中时报告直接说命中`() {
        val report = ForegroundProbe.buildReport(
            facts(liveForeground = "com.byd.media", hiddenApps = listOf("com.byd.media")),
        )
        assertTrue(report.contains("名单是否命中：是"))
        assertTrue(report.contains("← 当前正是它"))
    }

    @Test
    fun `名单为空时说明这是预期不生效`() {
        val report = ForegroundProbe.buildReport(facts())
        assertTrue(report.contains("名单为空，功能不生效是预期"))
    }

    @Test
    fun `没有收到事件时明确说没收到`() {
        val report = ForegroundProbe.buildReport(facts(liveForeground = null))
        assertTrue(report.contains("事件看到的前台：（还没有收到任何事件）"))
    }

    @Test
    fun `最近切换按时间列出包名`() {
        val report = ForegroundProbe.buildReport(
            facts(recentSwitches = listOf("com.byd.launcher" to 0L, "com.byd.media" to 60_000L)),
        )
        assertTrue(report.contains("com.byd.launcher"))
        assertTrue(report.contains("com.byd.media"))
    }

    @Test
    fun `后台限制段列出白名单状态与 AppOps 模式`() {
        val report = ForegroundProbe.buildReport(
            facts(
                runInBackgroundMode = "被忽略/拒绝(1)",
                backgroundRestricted = true,
                batteryCandidates = listOf(
                    ForegroundProbe.Candidate(
                        "电池优化",
                        "android.settings.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
                        false,
                    ),
                ),
            ),
        )
        assertTrue(report.contains("[后台限制]"))
        assertTrue(report.contains("电池优化白名单：未加入"))
        assertTrue(report.contains("AppOps runAnyInBackground：被忽略/拒绝(1)"))
        assertTrue(report.contains("系统标记「限制后台活动」：是"))
        assertTrue(report.contains("[  ×  ] android.settings.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"))
    }

    @Test
    fun `系统版本查不到后台限制时如实说明`() {
        val report = ForegroundProbe.buildReport(facts(backgroundRestricted = null))
        assertTrue(report.contains("查不到（系统版本较低）"))
    }

    @Test
    fun `prune 只保留最近三份 fg_probe 且不误删 diag 文件`() {
        val dir = java.nio.file.Files.createTempDirectory("fg_probe_prune_test").toFile()
        try {
            val diag = java.io.File(dir, "diag_20260101_000001.txt").apply {
                writeText("diag")
                setLastModified(1_000L)
            }
            val p1 = java.io.File(dir, "fg_probe_20260101_000001.txt").apply {
                writeText("1")
                setLastModified(2_000L)
            }
            val p2 = java.io.File(dir, "fg_probe_20260101_000002.txt").apply {
                writeText("2")
                setLastModified(3_000L)
            }
            val p3 = java.io.File(dir, "fg_probe_20260101_000003.txt").apply {
                writeText("3")
                setLastModified(4_000L)
            }
            val p4 = java.io.File(dir, "fg_probe_20260101_000004.txt").apply {
                writeText("4")
                setLastModified(5_000L)
            }

            ForegroundProbe.prune(dir)

            assertTrue("diag 文件绝不能被 fg_probe 清理误删", diag.exists())
            assertFalse("最旧的 fg_probe 文件应被淘汰", p1.exists())
            assertTrue(p2.exists())
            assertTrue(p3.exists())
            assertTrue(p4.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
