plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.kotlin.android)
}

/**
 * 性能基准模块（默认不参与构建，见 `settings.gradle.kts` 里的 `-Pbenchmark` 开关）。
 *
 * ## 它解决什么问题
 *
 * 项目里已经有一整套「事后看」的手段：`BootTrace`（各启动阶段时间戳）、`BootDiagView`
 * （黑屏时的原生诊断页）、`PerfMarks`（关键路径打点）、诊断包。但这些都是**出了事才去看**。
 * 车机那次 12 秒冷启动，只能靠用户拍照 + 二分构建才定位到「系统侧 vs 我们侧」——
 * 因为没有一条能在改动前后**自动比对**的基线。
 *
 * 本模块用 Macrobenchmark 把三件事变成可重复的数字：
 *  1. 冷启动到首帧（`StartupTimingMetric`）；
 *  2. 播放页三页横滑的帧耗时（`FrameTimingMetric`）；
 *  3. 歌词滚动 / 悬浮窗刷新时的掉帧（同上，配合 `CompilationMode`）。
 *
 * ## 怎么跑（需要一台连上的设备）
 *
 * ```bash
 * ./gradlew -Pbenchmark :benchmark:connectedBenchmarkAndroidTest
 * ```
 *
 * 报告在 `benchmark/build/outputs/managed_device_android_test_additional_output/`
 * 或 `benchmark/build/reports/benchmark/` 下。
 *
 * ## 为什么跑 debug 而不是 release
 *
 * 正式包要走 R8 + 资源压缩，本地每次基准都全量 R8 代价太大；debug 的数字绝对值偏大，
 * 但**同一构建类型的前后对比**足以回答「这次改动让冷启动变慢了吗」。
 * 真要做发版级基线，再给 app 加一个 `benchmark` build type（initWith release）并把
 * `testBuildType` 改成它 —— 那是后续的事，不影响现在这条链路。
 */
android {
    namespace = "com.luckylearning.windtone.benchmark"
    compileSdk = 35

    defaultConfig {
        minSdk = 24
        targetSdk = 35
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    // 被测应用就是 :app。测试模块默认打 debug 变体（com.android.test 的约定），
    // 不需要（也不能）在这里再写 testBuildType。
    targetProjectPath = ":app"

    // 自埋点的基准测试（不需要单独的 test APK 进程）
    experimentalProperties["android.experimental.self-instrumenting"] = true
}

dependencies {
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.test.runner)
    implementation(libs.androidx.test.monitor)
    implementation(libs.androidx.test.uiautomator)
    implementation(libs.androidx.benchmark.macro.junit4)
}
