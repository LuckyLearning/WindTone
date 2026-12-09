// 依赖与插件的版本集中在 gradle/libs.versions.toml（Version Catalog）。
// Gradle 会自动把该文件注册成名为 `libs` 的目录，无需在这里 versionCatalogs { create("libs") }。
// 只在「想改名 / 想加载多个 catalog」时才需要显式声明。

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "WindTone"
include(":app")

// 性能基准模块默认**不参与配置**：它需要 macrobenchmark + uiautomator 依赖与一台真机/模拟器，
// 日常构建与发版链完全用不到。要看基线时显式 `./gradlew -Pbenchmark ... :benchmark:...`。
// 之所以做成开关而不是一直 include：多一个 module 会进配置阶段，多一份依赖解析失败的风险，
// 而发版链（scripts/release.sh → assembleRelease）必须只依赖 :app 能构建。
if (providers.gradleProperty("benchmark").isPresent) {
    include(":benchmark")
}
// AnyLyric 已独立为 standalone 仓库：https://github.com/LuckyLearning/anylyric
