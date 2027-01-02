plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.kotlin.android)
    // producer 插件：给本模块挂上 `baselineProfile` 消费所需的 release 变体属性，
    // 同时负责把生成结果回传给 :app 的 generate*BaselineProfile 任务
    alias(libs.plugins.androidx.baselineprofile.producer)
}

/**
 * Baseline Profile 生成器模块（`com.android.test`，只跑生成器测试，不进 APK）。
 *
 * ## 它做什么
 *
 * 内含 [com.luckylearning.windtone.baselineprofile.BaselineProfileGenerator]：
 * 用 `BaselineProfileRule` 在设备上把「冷启动 + 四个主 Tab + 曲库列表滑动」走一遍，
 * 由 ART 采样出真正被执行的关键方法，产出 `baseline-prof.txt`。
 *
 * ## 怎么生成（设备 / 模拟器，API 28+）
 *
 * ```bash
 * ./gradlew :app:generateReleaseBaselineProfile
 * # 产出：app/src/release/generated/baselineProfiles/baseline-prof.txt（saveInSrc = true）
 * ```
 *
 * 首次生成需要联网解析 `androidx.benchmark.baselineprofile` 插件与 `baseline-macro-junit4`
 * （本机一次缓存后，后续可 `--offline`）。
 *
 * ## 为什么 `targetProjectPath = ":app"` 且自埋点
 *
 * 与 `:benchmark` 模块相同：`com.android.test` 只能测 `:app` 的一个变体，
 * Baseline Profile 插件会为它建立一个与 release 同源、但不开 R8 的 `nonMinifiedRelease`
 * 变体（profile 采集要求可调试 / 可 profile），签名沿用 debug 密钥。
 * `self-instrumenting` 让测试跑在同一个进程里（不用单独的 test APK 进程），
 * 否则采集到的规则会带上测试进程的类。
 *
 * ## 注意
 *
 * 该模块**始终被 settings.gradle.kts include**（`:app` 声明了 `baselineProfile(project(":baselineprofile"))`），
 * 但它不参与 `assembleRelease` / 发版链；常规构建不会执行这里的测试。
 */
android {
    namespace = "com.luckylearning.windtone.baselineprofile"
    compileSdk = 35

    defaultConfig {
        // BaselineProfileRule 需要 API 28+（profile 采集 / 安装 API 从 28 起）
        minSdk = 28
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

    targetProjectPath = ":app"
    experimentalProperties["android.experimental.self-instrumenting"] = true
}

dependencies {
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.test.runner)
    implementation(libs.androidx.test.uiautomator)
    implementation(libs.androidx.benchmark.macro.junit4)
}
