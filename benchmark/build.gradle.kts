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
 * ./gradlew -Pbenchmark :benchmark:connectedDebugAndroidTest
 * ```
 *
 * 注意任务名是 `connectedDebugAndroidTest` —— 本模块只有一个测试变体（debug），
 * 不存在 `connectedBenchmarkAndroidTest`（2026-12-14 实测修正，旧注释写错了）。
 *
 * 报告在 `benchmark/build/outputs/managed_device_android_test_additional_output/`
 * 或 `benchmark/build/reports/benchmark/` 下。
 *
 * ## 为什么基准仍测 debug 变体（以及发版级数字怎么拿）
 *
 * AGP 8.7 的 `com.android.test` 模块**固定只测 target 的 debug 变体**，两条路都走不通：
 *  · `testBuildType` 在 Kotlin DSL 里是 val，赋值会在脚本编译期报
 *    "Val cannot be reassigned"；
 *  · `targetVariant` 已 deprecated（打印 "all variants are now tested"），实测也不会
 *    生成对应变体的测试任务 —— 写了等于没写，属于假配置。
 *
 * 所以**本模块的数字仍然是 debug 包**，只能用于「同一构建类型的前后对比」，
 * 不能对外声称是发版性能。
 *
 * 要拿发版级数字（R8 + 资源压缩 + 混淆），走手动的 benchmark 变体：
 *
 * ```bash
 * ./gradlew :app:assembleBenchmark
 * # → app/build/outputs/apk/benchmark/WindTone-v<版本>-benchmark.apk
 * ```
 *
 * 该包与发版同源（`initWith(release)`），用 debug 密钥签名、自带 `profileable`，
 * `adb install` 后可用 `BootTrace` / `PerfMarks` 取各阶段时间戳，
 * 或用 `am start -W` / perfetto 手工采样对照。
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

    // 被测应用就是 :app。变体由 app 侧新增的 `benchmark` build type 承担
    // （`initWith(release)` + profileable，见 app/build.gradle.kts）。
    //
    // 注意两点（2026-12-14 实测）：
    //  · `com.android.test` 模块**没有**可写的 `testBuildType`（Kotlin DSL 里是 val，
    //    赋值会在脚本编译期报 "Val cannot be reassigned"）；
    //  · `targetVariant` 在 AGP 8.7 已 deprecated（会打印 "all variants are now tested"），
    //    写了也不起作用，就不写。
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
