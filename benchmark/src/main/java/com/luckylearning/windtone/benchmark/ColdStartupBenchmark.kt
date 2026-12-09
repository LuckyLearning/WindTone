package com.luckylearning.windtone.benchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 冷启动基准：从「点图标」到「首帧可见」。
 *
 * 为什么专门盯这一项：车机上出现过 12 秒冷启动（`BootTrace` 显示 `activity:onCreate`
 * 在 11.5 秒才到，之前一片空白）。那次只能靠先后两版包二分。有了这条基准，
 * 「这一版是不是又拖慢了启动」在本地就能回答。
 *
 * 口径：
 *  - `StartupMode.COLD`：每次杀掉进程再启动，不测温启动；
 *  - `CompilationMode.Partial()`：模拟真实用户第一次装完后的 JIT 状态（不是全 AOT 的理想值）；
 *  - 5 次迭代取中位数，首轮自动丢弃。
 *
 * 注意：跑的是 `:app` 的 **debug** 变体（见 `benchmark/build.gradle.kts` 的说明），
 * 绝对值会比发版包大，**只看同一台设备上的前后对比**。
 */
@RunWith(AndroidJUnit4::class)
class ColdStartupBenchmark {

    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun coldStartupToFirstFrame() = rule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(StartupTimingMetric()),
        iterations = 5,
        startupMode = StartupMode.COLD,
        compilationMode = CompilationMode.Partial(),
    ) {
        pressHome()
        startActivityAndWait()
    }

    private companion object {
        /** debug applicationId（`app/build.gradle.kts` 里 `applicationIdSuffix = ".debug"`） */
        const val TARGET_PACKAGE = "com.luckylearning.windtone.debug"
    }
}
