package com.luckylearning.windtone.overlay

import android.app.Application
import android.content.Intent
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 打开「使用情况访问 / 电池优化」设置页的候选顺序。
 *
 * 背景：比亚迪 DiLink 上部分标准 action 没有对应 Activity，旧实现直接 startActivity →
 * ActivityNotFoundException → 只弹一个 toast，用户没有任何出口。现在改成候选列表逐个试，
 * 最后兜底由路径向导按钮显式触发系统设置首页。
 *
 * 这里锁的是**列表结构**（首选标准 action、不把设置首页当成成功），
 * 真机上到底哪一项能打开只能靠 P0 清单验 —— 但「没有兜底」这种退化必须在这里拦住。
 */
@RunWith(RobolectricTestRunner::class)
class ForegroundAppDetectorTest {

    private val context: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun `使用情况访问候选首选标准 action 且不混入设置首页`() {
        val intents = ForegroundAppDetector.usageAccessIntents()
        assertEquals(Settings.ACTION_USAGE_ACCESS_SETTINGS, intents.first().action)
        assertTrue(intents.none { it.action == Settings.ACTION_SETTINGS })
        // 兜底是独立入口，由路径向导的按钮显式触发
        assertEquals(
            Settings.ACTION_SETTINGS,
            ForegroundAppDetector.systemSettingsIntent().action,
        )
    }

    @Test
    fun `电池优化三段候选：弹窗 → 白名单列表页 → 应用详情页`() {
        val intents = ForegroundAppDetector.batteryOptimizationIntents(context)
        assertEquals(
            listOf(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS,
                // DiLink 前两个都裁掉了，最后靠「应用信息 → 电池」这条路
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            ),
            intents.map { it.action },
        )
        assertEquals(
            "package:${context.packageName}",
            intents.first().data?.toString(),
        )
    }

    @Test
    fun `每个候选都带 NEW_TASK`() {
        // 从 Activity 之外启动时必须带 NEW_TASK，否则某些 ROM 会直接抛异常
        (ForegroundAppDetector.usageAccessIntents() +
            ForegroundAppDetector.batteryOptimizationIntents(context) +
            ForegroundAppDetector.systemSettingsIntent()).forEach { intent ->
            assertTrue(
                "缺少 FLAG_ACTIVITY_NEW_TASK: ${intent.action ?: intent.component}",
                intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0,
            )
        }
    }

    @Test
    fun `电池页识别排除充电与能量回收`() {
        // 实测误命中：DiLink 的「能量回收 / 充电」页名字里带 Power
        assertTrue(
            !ForegroundAppDetector.looksLikeBatteryPage(
                "com.byd.newenergy.energy.view.PowerRecharge.PowerRechargeDialogActivity",
            ),
        )
        // 真正的电池 / 省电 / 后台页要认
        assertTrue(ForegroundAppDetector.looksLikeBatteryPage("com.android.settings.BatterySaverSettings"))
        assertTrue(ForegroundAppDetector.looksLikeBatteryPage("com.byd.settings.PowerManagerActivity"))
        assertTrue(ForegroundAppDetector.looksLikeBatteryPage("com.x.Settings\$BackgroundManager"))
        // 只有 power 但语义不明的不算
        assertTrue(!ForegroundAppDetector.looksLikeBatteryPage("com.x.SomePowerActivity"))
        // 2026-11-03：车厂「应用启动管理」也是允许后台运行的入口（DiLink 走这条）
        assertTrue(
            ForegroundAppDetector.looksLikeBatteryPage(
                "com.byd.appstartmanagement.ui.AppStartManagementActivity",
            ),
        )
        assertTrue(ForegroundAppDetector.looksLikeBatteryPage("com.x.AutoStartSettings"))
        assertTrue(ForegroundAppDetector.looksLikeBatteryPage("com.x.appmanage.AppManageActivity"))
        // 桌面 / 启动器页面不能误认
        assertTrue(!ForegroundAppDetector.looksLikeBatteryPage("com.byd.launcher3.Launcher"))
    }
}
