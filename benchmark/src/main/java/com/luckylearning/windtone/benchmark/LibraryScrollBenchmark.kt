package com.luckylearning.windtone.benchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 曲库列表滚动基准：逐帧耗时与掉帧。
 *
 * 这一项对应的是「长列表 + 封面解码 + 拼音索引」这条最重的组合。项目为此做过
 * 好几轮优化（封面预算、位图边长、滚动期不解码），但过去只能靠用户说「有点卡」。
 *
 * 前提：设备上**要有曲库**（几百首以上才有代表性）。没有曲库时它测的是一条空列表，
 * 数字没有意义 —— 所以本测试只作为「同一台设备、同一份曲库、前后对比」用。
 *
 * 口径：6 次上滑，每次 300ms，统计 `FrameTimingMetric`（frameDurationCpuMs / frameOverrunMs）。
 */
@RunWith(AndroidJUnit4::class)
class LibraryScrollBenchmark {

    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun scrollSongList() = rule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        iterations = 5,
        startupMode = null,
        compilationMode = CompilationMode.Partial(),
    ) {
        pressHome()
        startActivityAndWait()
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        // 首屏要等曲库装载完（扫描/数据库读取在后台线程），否则滑的是一条空列表
        device.waitForIdle()
        Thread.sleep(2_000)

        val w = device.displayWidth
        val h = device.displayHeight
        repeat(6) {
            device.swipe(w / 2, (h * 0.75f).toInt(), w / 2, (h * 0.25f).toInt(), 24)
            Thread.sleep(300)
        }
    }

    private companion object {
        const val TARGET_PACKAGE = "com.luckylearning.windtone.debug"
    }
}
