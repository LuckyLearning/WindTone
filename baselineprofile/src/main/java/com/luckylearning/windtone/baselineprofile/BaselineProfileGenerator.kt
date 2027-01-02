package com.luckylearning.windtone.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Baseline Profile 生成器：把用户冷启动后最常走的几条路径在设备上真实走一遍，
 * 让 ART 采出关键方法规则（`baseline-prof.txt` / `startup-prof.txt`），随包发布做 AOT 预热。
 *
 * ## 为什么要拆成两个测试方法
 *
 * `BaselineProfileRule.collect` 在 benchmark 1.3.x 里 **一次调用只产出一份 profile**：
 * `includeInStartupProfile = true` 时产物按 `-startup-prof` 命名，只覆盖「进程启动 → 首帧」
 * 这一段（实测 `baseline-prof.txt` 与 `startup-prof.txt` 逐字节相同、且 `androidx.compose.*`
 * 规则数为 0 —— 说明 Compose 首帧之后的内容压根没被采到）。因此：
 *
 *  - [startupProfile]：只做 `pressHome() + startActivityAndWait()`，产出 startup profile；
 *  - [baselineProfile]：首帧之后继续走 UI（四个主 Tab + 曲库列表滚动），产出完整基线。
 *
 * 两个产物由 `androidx.baselineprofile` 插件分别合并到
 * `app/src/release/generated/baselineProfiles/{baseline,startup}-prof.txt`。
 *
 * ## 交互只采样、不做断言
 *
 * 所有 UI 交互都用 `runCatching` 包住并带超时：某台设备上控件找不到 / 文案变了，
 * 应当额外少采几条规则，而不是让整个生成任务失败。`startActivityAndWait()` 是硬要求。
 *
 * 产出不要手改：改了 UI 结构就重跑 `:app:generateReleaseBaselineProfile`。
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    /** 启动 profile：进程冷启动到首帧（`startup-prof.txt`） */
    @Test
    fun startupProfile() {
        rule.collect(
            packageName = PACKAGE,
            includeInStartupProfile = true,
        ) {
            pressHome()
            startActivityAndWait()
        }
    }

    /** 完整基线：首帧之后把四个主 Tab 与曲库列表滚动都走一遍（`baseline-prof.txt`） */
    @Test
    fun baselineProfile() {
        rule.collect(packageName = PACKAGE) {
            pressHome()
            startActivityAndWait()
            device.waitForIdle()

            // 主界面首帧之后 Compose 才开始组合首屏内容；等底部 Tab 出现再交互
            runCatching { device.wait(Until.hasObject(By.text(TAB_DISCOVER)), 8_000) }

            // 四个主 Tab 依次切换（等首屏内容出来再点下一个）
            for (tab in TABS) {
                tapTab(tab)
            }

            // 曲库列表：上滑一屏再滑回，覆盖列表重组、封面解码与滚动
            runCatching {
                device.wait(Until.hasObject(By.text(TAB_LIBRARY)), 3_000)
                val list = device.findObject(By.scrollable(true))
                if (list != null) {
                    list.swipe(Direction.UP, 0.6f)
                    device.waitForIdle()
                    list.swipe(Direction.DOWN, 0.6f)
                    device.waitForIdle()
                }
            }

            // 回到默认首屏
            tapTab(TAB_DISCOVER)
        }
    }

    /** 点底部 Tab；找不到（文案改动 / 布局变化）时跳过，不让生成失败 */
    private fun MacrobenchmarkScope.tapTab(label: String) {
        runCatching {
            val node = device.findObject(By.text(label)) ?: return@runCatching
            node.click()
            device.waitForIdle()
        }
    }

    private companion object {
        /** 发版包名（基线生成跑的是 nonMinifiedRelease 变体，没有 `.debug` 后缀） */
        const val PACKAGE = "com.luckylearning.windtone"

        const val TAB_DISCOVER = "发现"
        const val TAB_LIBRARY = "曲库"

        /** 底部四个主 Tab 的文案（与 res/values/strings.xml 的 nav2_tab_* / online_tab_search 一致） */
        val TABS = listOf(TAB_DISCOVER, "搜索", TAB_LIBRARY, "我的")
    }
}
