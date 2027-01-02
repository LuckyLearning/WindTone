// 注意：脚本里 `java` 会被 JavaPluginExtension 访问器遮蔽，必须显式 import
import java.util.Properties

plugins {
    // 依赖与插件的版本统一由 gradle/libs.versions.toml 管控，见该文件头部说明
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    // Baseline Profile 生成：提供 generate<Variant>BaselineProfile 任务，
    // 并把 :baselineprofile 模块跑出来的规则并入基线文件（见文件尾部 baselineProfile 块）
    alias(libs.plugins.androidx.baselineprofile)
}


/**
 * 版本号单一来源：改版本只改这两行即可。
 * CI（.github/workflows/android-release.yml）会从这里读取并与 tag 做一致性校验。
 *
 * ⚠️ 这两行**故意不放进 Version Catalog**：`scripts/release.sh` 与
 * `.github/release-notes` 渲染器都用 `grep` 按这个固定文本格式解析它们，
 * 搬到 TOML 会连带改掉整条发版链路。第三方依赖版本在 catalog 里，产品版本在这里。
 */
val appVersionName = "1.3.118"
val appVersionCode = 292

/**
 * ABI 分包开关。
 *
 * **只有 CI 显式传 `-PabiSplits=true` 时才开启**：
 *  - 开启后 assembleRelease 只产出 `WindTone-v<版本>-arm64-v8a.apk`（2026-12-24 起
 *    发版只提供 arm64-v8a；车机版同理产出 `-byd-iot-arm64-v8a.apk`，共 2 个包）；
 *  - 本地开发默认关闭，`assembleDebug` / `installDebug` 仍然只产出一个四 ABI 混合包，
 *    保留 x86 / x86_64 方便模拟器调试，不会因为多包让 IDE 部署麻烦。
 */
val abiSplitsEnabled = (findProperty("abiSplits") as String?)?.toBoolean() == true

/**
 * 启动诊断构建（**只给排障用，不进发版**）。
 *
 * `-PdiagBuild=true` 时 `BuildConfig.BOOT_DIAG = true`，应用每次冷启动都先停在
 * 一张纯原生 View 的诊断页上（设备信息 / 屏幕与 insets / 上一轮启动阶段表），
 * 点「进入应用」才走 Compose。
 *
 * 之所以做成构建开关而不是运行时开关：车机上「打开全黑」时用户根本点不到任何开关，
 * 只有把判断前移到构建期，才能保证那台机器上一定能看到这一页。
 * 默认 false —— 常规构建、CI 发版都拿不到这一页。
 */
val diagBuild = (findProperty("diagBuild") as String?)?.toBoolean() == true

/**
 * 软件渲染构建（`-PswRender=true`）。
 *
 * Compose 依赖硬件加速画布；部分车机 ROM 的 GL 驱动有问题时，画面会是纯黑但进程
 * 一切正常。这个开关把 `android:hardwareAccelerated` 置为 false 用来做 A/B 对照：
 * 若软件渲染包能正常显示，就能确定是 GPU/驱动一侧的问题。
 */
val swRenderBuild = (findProperty("swRender") as String?)?.toBoolean() == true

/**
 * 半屏对照测试构建（`-Pprobe=split`）。
 *
 * 车机上已经确认：**原生 View 能正常显示整页诊断信息，窗口与 insets 都正常**，
 * 但点了「进入应用」之后仍然全黑。这时候要回答的问题只剩一个：
 * 到底是 Compose 这条渲染链在这台机器上画不出东西，还是我们的界面代码把它画没了？
 *
 * 这个构建把屏幕上下各分一半：上半屏是纯原生 `TextView`，下半屏是一个最小化的
 * `ComposeView`（只有一个色块和一行字，不挂主题、不挂 ViewModel、不读 insets）。
 * 一张照片就能分辨三种情况：
 *   · 两半都有 → Compose 没问题，问题在我们的界面代码里（下一步二分 MainScreen）
 *   · 只有上半屏，下半屏是**黄色** → ComposeView 一像素都没画（渲染链问题）
 *   · 只有上半屏，下半屏是**黑色** → Compose 画了，但画出来的是黑（配色/图层问题）
 * 黄色的用法是故意的：它就是用来区分「什么都没画」与「画了黑的」。
 */
val probeBuild = (findProperty("probe") as String?).orEmpty()

/**
 * 比亚迪车机版（小迪语音适配）：
 *   ./gradlew assembleDebug   -PbydIot=true                        # 本地调试：四架构混合包
 *   ./gradlew assembleRelease -PabiSplits=true -PbydIot=true       # 发版：仅 arm64-v8a
 *
 * 开启后：
 *  - applicationId 伪装成车机白名单里的网易云车机版包名 `com.netease.cloudmusic.iot`
 *    （小迪默认音乐列表按白名单包名识别第三方播放器），debug 也不加 `.debug` 后缀，
 *    否则包名对不上白名单；产物文件名追加 `byd-iot` 以便与普通包区分；
 *  - 发版（`-PabiSplits=true`）与普通版一样只打 arm64-v8a：
 *    普通版 `WindTone-v<版本>-arm64-v8a.apk` + 车机版
 *    `WindTone-v<版本>-byd-iot-arm64-v8a.apk`，共 2 个包同目录同批 Release；
 *    应用内更新读同一份 `WindTone/latest.json`，分别取 `assets` 与 `bydIotAssets`；
 *  - 本地调试（`assembleDebug` 不带 `-PabiSplits`）仍保留四架构混合包。
 *
 * 默认 false —— 普通手机包完全不受影响。
 */
val bydIotBuild = (findProperty("bydIot") as String?)?.toBoolean() == true
val bydIotApplicationId = "com.netease.cloudmusic.iot"

/**
 * 实际生效的 ABI 分包开关。
 *
 * 发版（CI 传 `-PabiSplits=true`）时普通版与车机版统一只拆一个 arm64-v8a 包；
 * 本地调试不传该开关，仍打四架构混合包，方便模拟器 / 老设备调试。
 */
val abiSplitsActive = abiSplitsEnabled

/**
 * Room schema 导出目录。
 *
 * `app/schemas/<数据库类>/<版本>.json` 是各版本表结构的快照，入库备查。
 * 本项目**不做跨版本数据兼容**：`MusicDb` 只挂 `fallbackToDestructiveMigration()`，
 * 改表只把 `version + 1` 并重导快照，不写 Migration（结构对不上就整库重建）。
 */
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

/**
 * 签名配置：本地与 CI 使用**同一套**密钥（.toolchain/keystore/windtone.jks）。
 * 密钥本体不进仓库（已 gitignore），CI 侧以 Secrets 注入同样的值。
 *
 * 取值优先级（先命中者胜）：
 *   1. -P 命令行参数            （临时覆盖 / 换密钥调试）
 *   2. 环境变量 WINDTONE_*      （CI：来自 GitHub Secrets）
 *   3. 本地 keystore.properties （已 gitignore，开发机专属）
 *   4. 默认路径 .toolchain/keystore/windtone.jks
 * 口令全部缺失时 Release 不签名，assembleRelease 仍能产出未签名包。
 */
val localSigningProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

/** 依次从 -P 参数、环境变量、keystore.properties 取值。 */
fun signingValue(propName: String, envName: String, fileKey: String): String? =
    (findProperty(propName) as String?)?.takeIf { it.isNotBlank() }
        ?: System.getenv(envName)?.takeIf { it.isNotBlank() }
        ?: localSigningProps.getProperty(fileKey)?.takeIf { it.isNotBlank() }

val defaultKeystore = rootProject.file(".toolchain/keystore/windtone.jks")
// 相对路径一律相对仓库根解析（CI 传入的 RUNNER_TEMP 绝对路径原样使用）
val configuredKeystore = signingValue("keystorePath", "WINDTONE_KEYSTORE", "storeFile")
    ?.let { rootProject.file(it) }
val keystoreFile: File = listOfNotNull(configuredKeystore, defaultKeystore).firstOrNull { it.exists() }
    ?: configuredKeystore ?: defaultKeystore

val keystoreStorePassword = signingValue("keystorePassword", "WINDTONE_STORE_PASSWORD", "storePassword")
val keystoreKeyAlias = signingValue("keyAlias", "WINDTONE_KEY_ALIAS", "keyAlias")
val keystoreKeyPassword = signingValue("keyPassword", "WINDTONE_KEY_PASSWORD", "keyPassword")
    ?: keystoreStorePassword

// ---------------------------------------------------------------- 第三方凭据
fun credential(envName: String, fileName: String): String {
    val fromFile = rootProject.file(fileName).takeIf { it.exists() }?.readText()?.trim().orEmpty()
    return fromFile.ifBlank { System.getenv(envName).orEmpty() }.trim()
}


// 阿里云盘开放平台（在线播放）的 ClientId / ClientSecret：
//   · 本机开发：工程根目录下的 aliyunClientId / aliyunClientSecret（已 gitignore，不入库）
//   · CI 构建：仓库 Secrets 注入的环境变量 ALIYUN_CLIENT_ID / ALIYUN_CLIENT_SECRET
// 都没有时留空 —— 应用里阿里云盘入口会显示「当前构建未配置应用凭据」，
val aliyunClientId = credential("ALIYUN_CLIENT_ID", "aliyunClientId")
val aliyunClientSecret = credential("ALIYUN_CLIENT_SECRET", "aliyunClientSecret")

android {
    namespace = "com.luckylearning.windtone"
    compileSdk = 35

    defaultConfig {
        applicationId = if (bydIotBuild) bydIotApplicationId else "com.luckylearning.windtone"
        minSdk = 24
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
        vectorDrawables { useSupportLibrary = true }
        // 本应用**只提供中文**（2026-11-24 拍板，不再维护英文副本）：界面文案单份放在
        // 默认 values/ 下，因此这里只保留 zh，把三方库的几十种语言资源一并裁掉。
        // 新增文案直接写中文到 values/strings.xml，不要再建 values-xx 目录。
        resourceConfigurations += listOf("zh")
        // 本地日常构建（未传 -PabiSplits）出一个四 ABI 混合包；发版 CI（-PabiSplits=true）
        // 只拆 arm64-v8a 单包（见下方 splits.abi）。两者不能同时设 abiFilters，
        // 否则 AGP 会报「ndk abiFilters 与 splits abi filters 冲突」。
        if (!abiSplitsActive) {
            ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64") }
        }
        // 仪器化测试跑在模拟器/真机上；JVM 单测（Robolectric）不需要它
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // 应用内更新：安装包由公共分发仓库
        // LuckyLearning/Release 按 <软件>/<版本> 目录分发（只保留最近 5 个版本）。
        // 普通版与车机版（-PbydIot=true）都读同一份 WindTone/latest.json：
        // 普通版取 assets，车机版取可选字段 bydIotAssets，各 1 个 arm64-v8a 包；
        // 两个包名安装身份不同，绝不能把对方包当选中的安装包（见 UpdateChecker.parseManifest）。
        buildConfigField("String", "RELEASE_OWNER", "\"LuckyLearning\"")
        buildConfigField("String", "RELEASE_REPO", "\"Release\"")
        buildConfigField("String", "RELEASE_BRANCH", "\"main\"")
        buildConfigField("String", "RELEASE_APP_DIR", "\"WindTone\"")
        buildConfigField(
            "String",
            "RELEASE_PAGE_URL",
            "\"https://github.com/LuckyLearning/Release/tree/main/WindTone\""
        )


        // 阿里云盘（在线播放）：Key 从文件/环境变量读，见文件顶部 credential()
        buildConfigField("String", "ALIYUN_CLIENT_ID", "\"$aliyunClientId\"")
        buildConfigField("String", "ALIYUN_CLIENT_SECRET", "\"$aliyunClientSecret\"")

        // 启动诊断页（见文件顶部 diagBuild 的说明），默认关闭
        buildConfigField("boolean", "BOOT_DIAG", diagBuild.toString())
        // 车机版标记（见文件顶部 bydIotBuild 的说明），默认 false
        buildConfigField("boolean", "BYD_IOT", bydIotBuild.toString())
        // 半屏对照（见文件顶部 probeBuild 的说明），空串 = 正常构建
        buildConfigField("String", "PROBE", "\"$probeBuild\"")
        // 硬件加速开关由构建参数决定（见 swRenderBuild），供 A/B 对照
        manifestPlaceholders["hwAccel"] = if (swRenderBuild) "false" else "true"
    }

    signingConfigs {
        if (keystoreFile.exists() && keystoreStorePassword != null) {
            create("release") {
                storeFile = keystoreFile
                storePassword = keystoreStorePassword
                keyAlias = keystoreKeyAlias
                keyPassword = keystoreKeyPassword
            }
        }
    }

    buildTypes {
        release {
            // R8：代码压缩 + 混淆 + 资源压缩（预期 10.1MB -> 6~7MB）
            isMinifyEnabled = true
            isShrinkResources = true
            if (keystoreFile.exists() && keystoreStorePassword != null) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            // 车机版必须保持伪装包名精确等于白名单包名，不能追加 .debug
            if (!bydIotBuild) applicationIdSuffix = ".debug"
        }

        /**
         * 性能基准变体（**只服务 `-Pbenchmark` 链路，永不发版**）。
         *
         * 之前 `:benchmark` 只能测 debug 包：绝对值比发版包大，跨版本对比会掩盖回退。
         * 这个变体 `initWith(release)`，R8、资源压缩、混淆都与发版一致 ——
         * 代价是每次基准都要完整跑一遍 R8，换来「测到的数字就是用户拿到的包」。
         *
         * 签名固定用 debug 密钥：基准包要能装到设备上，而 release 密钥在部分开发机 /
         * CI 之外可能缺失（缺失时 release 退回未签名，装不上）。用 debug 密钥同时也
         * 保证与 `:benchmark` 测试包的签名一致。
         *
         * `matchingFallbacks`：被依赖的 library 模块没有同名变体时回落到 release。
         */
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = false
    }

    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf(
            "-opt-in=kotlin.RequiresOptIn",
            "-opt-in=androidx.media3.common.util.UnstableApi",
        )
    }

    buildFeatures {
        compose = true
        // 应用内更新需要读取 BuildConfig.VERSION_NAME / GITHUB_*
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "/META-INF/LICENSE*",
                "META-INF/*.kotlin_module"
            )
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
        // 只 lint 主源码：否则 AGP 会生成 DebugUnitTestLintModel / AndroidTestLintModel，
        // 进而解析 testRuntimeClasspath、下载 Robolectric 的 nativeruntime-dist-compat(~150MB)。
        // 发版 CI 只跑 lintDebug，这个大文件曾被 Maven Central 429 限流打断出包；
        // 单测仍由本地 / Android CI 全量跑，不受影响。
        ignoreTestSources = true
    }

    /**
     * ABI 分包（仅 `-PabiSplits=true` 时生效，见文件顶部说明）。
     *
     * **发版只提供 arm64-v8a**（2026-12-24 用户拍板）：普通版与车机版各 1 个
     * arm64-v8a 包，共 2 个包；本地调试构建不传该开关，仍是四架构混合包。
     */
    splits {
        abi {
            isEnable = abiSplitsActive
            reset()
            include("arm64-v8a")
            isUniversalApk = false
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        // Room 迁移/DAO 回归测试需要真实 SQLite 与应用 Context，走 Robolectric
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.useJUnit()
            // 失败用例打全堆栈：CI（JDK 17）与本地（JDK 21）行为有差异时，
            // 只有 "AssertionError at Xxx.kt:56" 这种一行字没法定位是哪条断言
            it.testLogging {
                events("failed")
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            }
        }
    }
}

/**
 * Baseline Profile（ART 预编译规则）配置。
 *
 * 为什么需要：没有它时，用户冷启动 / 首次进入每个页面走的都是解释执行 + JIT，
 * 启动与首帧要等 JIT 热起来。基线规则随 APK 发布，由 `profileinstaller` 在设备上
 * 首次启动后触发后台 dexopt，把那批关键方法提前 AOT 编译 —— 这是不重写代码的前提下
 * 启动与首帧最大的一笔确定收益。
 *
 * 生成（需要一台 API 28+ 的设备 / 模拟器，本仓库用 `wt_phone` AVD 验证过）：
 *   ./gradlew :app:generateReleaseBaselineProfile -Pbenchmark
 * 产出写入 `app/src/release/generated/baselineProfiles/baseline-prof.txt`（`saveInSrc = true`），
 * 入库后 release 构建自动带上。规则由 `:baselineprofile` 模块里的生成器测试采集，
 * 只跑它需要 `settings.gradle.kts` 里 `:baselineprofile` 被 include。
 *
 * `saveInSrc` 的意义：产物进源码树（可审阅、可 diff），而不是只躺在 build/ 里随清理消失。
 */
baselineProfile {
    saveInSrc = true
}

/**
 * APK 产物命名。
 *
 *  - 不分包（本地调试）：`WindTone-v<版本>.apk`（debug 追加 `-debug`，四 ABI 混合包）
 *  - 发版分包：`WindTone-v<版本>-arm64-v8a.apk`（只拆 arm64-v8a，不再产出其它 ABI）
 *  - 车机版（`-PbydIot=true`）在版本号后追加 `byd-iot`：
 *    发版 `WindTone-v<版本>-byd-iot-arm64-v8a.apk`；本地调试
 *    `WindTone-v<版本>-byd-iot-debug.apk`（四 ABI 混合包）
 *    （发版时普通版 + 车机版共 2 个包，同目录 / 同一批 Release 资产）
 *
 * 命名必须与 GitHub Releases 与 `latest.json` 里的资产名一致 —— 应用内更新
 * （UpdateChecker）按包名从清单里选取对应资产。
 */
androidComponents {
    onVariants(selector().all()) { variant ->
        val suffix = if (variant.buildType == "release") "" else "-${variant.buildType}"
        variant.outputs.forEach { output ->
            val impl = output as? com.android.build.api.variant.impl.VariantOutputImpl ?: return@forEach
            val abi = impl.filters
                .firstOrNull { it.filterType == com.android.build.api.variant.FilterConfiguration.FilterType.ABI }
                ?.identifier
            val flavorTag = if (bydIotBuild) "byd-iot" else null
            val extra = when {
                abi != null -> abi
                abiSplitsActive -> "universal"
                else -> null
            }
            val parts = buildList {
                add("WindTone")
                add("v$appVersionName")
                flavorTag?.let(::add)
                extra?.let(::add)
            }
            val debugSuffix = suffix.trimStart('-').takeIf { it.isNotEmpty() }?.let { "-$it" }.orEmpty()
            impl.outputFileName.set(parts.joinToString("-") + debugSuffix + ".apk")
        }
    }
}

dependencies {
    // 坐标与版本全部来自 gradle/libs.versions.toml（Version Catalog）。
    // 这里只写 libs.xxx 访问器 —— 任何字面版本号出现在本块都算破坏约定。

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)

    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(libs.androidx.documentfile)

    // Compose：BOM 对齐全部 compose-* 版本，故下面的库都不带版本号
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    // 显式拉到 1.1.0：Compose BOM 带的 1.0.1 里 libandroidx.graphics.path.so 未按 16KB 页对齐
    implementation(libs.androidx.graphics.path)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.common)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.pinyin4j)

    // 阿里云盘扫码授权：本地生成登录二维码（见 data/aliyun/AliyunQrLogin.kt）
    implementation(libs.zxing.core)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.guava)

    // 在线音源域（搜索 / 取直链 / 歌词 / 封面）与自定义源脚本的 request 桥。
    // 选它的理由是可取消 + 二进制响应 + 超时三件事都要自己写，且写不好就是长期负债；
    // **播放链路不经过它**，仍走 Media3 内置 HTTP 栈（见 docs/archive/规划-在线音乐与音源接入.md D4）。
    implementation(libs.okhttp)
    // 洛雪 v2 自定义源脚本运行时。wrapper AAR 自带 armeabi-v7a / arm64-v8a / x86 / x86_64 四套 so。
    implementation(libs.quickjs)

    // 单元测试（lyrics/ 包为纯 JVM 逻辑，可直接跑）
    testImplementation(libs.junit)
    // Robolectric：让 Room（真实 SQLite）能在 JVM 单测里跑，用于 DAO / CASCADE 回归测试
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    // Compose UI 冒烟测试：Robolectric + compose rule → 不需要模拟器就能
    // 断言「某块界面渲染出来了」「点某个按钮触发了哪个回调」
    testImplementation(libs.androidx.compose.ui.test.junit4)
    // createComposeRule() 需要一个空壳 ComponentActivity，由它提供（只进 debug 变体）
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // 仪器化冒烟测试（模拟器 / 真机）：ActivityScenario 启动主界面，
    // 验证 Room / PlaybackEngine / ViewModel 这棵应用图能真正装配起来。
    // JDK 侧已缓存，离线也能解析。
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.monitor)

    // Baseline Profile 运行时安装器：随包发布，首次启动后异步校验并安装基线规则
    implementation(libs.androidx.profileinstaller)

    // Baseline Profile 规则生成器（独立测试模块，只在跑 generate*BaselineProfile 时用到）
    baselineProfile(project(":baselineprofile"))
}
