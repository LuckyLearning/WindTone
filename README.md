# 听风 WindTone

Android 原生本地音乐播放器 —— Kotlin + Jetpack Compose，**数据全部留在本机**。

支持 MP3 / FLAC / WAV / M4A / OGG / Opus 等常见格式；歌词支持独立 `.lrc` 文件与音频内嵌标签，兼容 KRC / YRC（酷狗 / 网易云）格式，并支持原文 + 翻译的双语歌词。

[![Android CI](https://github.com/LuckyLearning/WindTone/actions/workflows/android-ci.yml/badge.svg)](https://github.com/LuckyLearning/WindTone/actions/workflows/android-ci.yml)
[![Release APK](https://github.com/LuckyLearning/WindTone/actions/workflows/android-release.yml/badge.svg)](https://github.com/LuckyLearning/WindTone/actions/workflows/android-release.yml)
[![下载](https://img.shields.io/badge/下载-公共仓库-5B4BE0)](https://github.com/LuckyLearning/Release/tree/main/WindTone)
[![License](https://img.shields.io/github/license/LuckyLearning/WindTone)](LICENSE)

---

## 下载安装

源码本仓库公开；安装包单独放在公共分发仓库 **[LuckyLearning/Release](https://github.com/LuckyLearning/Release/tree/main/WindTone)**（按「软件 / 版本」分目录，只保留最近 5 个版本）。每个版本固定提供 **2 个包**（均为 `arm64-v8a`、Release 签名包，R8 混淆 + 资源压缩）：

| 文件 | 说明 |
|---|---|
| `WindTone-vX.Y.Z-arm64-v8a.apk` | **普通版**（绝大多数 64 位 ARM 手机 / 车机） |
| `WindTone-vX.Y.Z-byd-iot-arm64-v8a.apk` | **比亚迪车机版**（小迪语音适配，包名伪装为 `com.netease.cloudmusic.iot`） |

> 发版不再提供 `armeabi-v7a` / `x86` / `x86_64`；本地调试构建（`assembleDebug`）仍保留四架构混合包。

> **升级前请看**：同一套数据表结构（当前 `schema v9`）之间覆盖升级数据完整保留；
> 一旦版本改变了表结构，应用会**重建数据库**——曲库重新扫描即可恢复，但**歌单、收藏、
> 播放统计、歌词偏移会清空**。本应用**不做跨版本数据迁移**，这是既定取舍。

### 比亚迪车机版（小迪语音适配）

GitHub Release 与公共分发仓库的**同一个版本目录**里都提供 2 个包（均为 `arm64-v8a`）：
普通版 `WindTone-vX.Y.Z-arm64-v8a.apk` + 车机版 `WindTone-vX.Y.Z-byd-iot-arm64-v8a.apk`。
车机包沿用同一套代码，仅把 `applicationId` 伪装成小迪白名单里的 `com.netease.cloudmusic.iot`，
并接入小迪原生 `AUTOVOICE_*` 与酷我车机 `cn.kuwo.kwmusicauto.action.*` 两套广播协议，
支持语音点歌、上一曲 / 下一曲、暂停 / 继续、播放收藏、随机播放等。本地构建：

```bash
./gradlew assembleDebug -PbydIot=true                               # 调试包：四架构混合（WindTone-vX.Y.Z-byd-iot-debug.apk）
./gradlew assembleRelease -PabiSplits=true -PbydIot=true            # 发版包：仅 arm64-v8a
```

车机版和普通版共用同一份 `WindTone/latest.json`（车机包列在可选字段 `bydIotAssets`，
普通版只读 `assets`），每次发版同步发布；车机版可直接在应用内检查并安装车机版新包。

> ⚠️ 若车机自带官方网易云音乐车机版，同包名不同签名会冲突，需先卸载官方版再装车机版。
> 详见 [docs/design/车机版-比亚迪小迪.md](docs/design/车机版-比亚迪小迪.md)。

---

## 文档

完整的功能说明、界面效果图与开发文档在文档站：**<https://luckylearning.github.io/WindTone/>**

文档站使用 [Just the Docs](https://just-the-docs.github.io/just-the-docs/)（`docs/` + GitHub Actions Pages）。

| 文档 | 内容 |
|---|---|
| [功能说明](https://luckylearning.github.io/WindTone/guide/功能说明.html) | 音乐库 / 格式支持 / 歌词 / 播放 / 桌面组件 / 设置页 |
| [界面效果图](https://luckylearning.github.io/WindTone/ui/) | 97 屏设计基准（手机 79 / 车机 18，按章分文件），改动 UI 前必读 |
| [权限与更新](https://luckylearning.github.io/WindTone/guide/权限与更新.html) | 权限清单、`.lrc` 获取条件、应用内更新机制、已知限制 |
| [版本历史](https://luckylearning.github.io/WindTone/guide/版本历史.html) | 每个版本改了什么 |
| [AI 开发指南](https://luckylearning.github.io/WindTone/guide/AI开发指南.html) | 项目约定、架构分层与踩坑记录 |
| [数据库设计](https://luckylearning.github.io/WindTone/reference/数据库设计-MusicDb.html) | MusicDb schema 与各表职责 |
| [发版规则](https://luckylearning.github.io/WindTone/guide/版本号发版规则.html) | 版本号规则与发版流程（一键发版 + 验证链） |
| [功能规划（存档）](https://github.com/LuckyLearning/WindTone/blob/main/docs/archive/功能规划.md) | 各期规划与已否决的方案 |

---

## 技术栈

| 项 | 选择 |
|---|---|
| 语言 / UI | Kotlin 2.0.21 + Jetpack Compose（Material 3，BOM 2024.10.01） |
| 播放内核 | Media3 1.4.1（`MediaSessionService` / ExoPlayer） |
| 本地存储 | Room 2.6.1（KSP），schema v9，11 张表 |
| 构建 | AGP 8.7.2 / Gradle 8.9；依赖与插件版本统一由 Version Catalog 管控 |
| 最低版本 | Android 7.0（API 24），compileSdk / targetSdk 35 |
| 架构 | 分域 ViewModel（播放 / 曲库 / 设置 / 更新）+ 手写服务定位器 `AppContainer`，无 Hilt / Koin |
| 网络 | 两类用途：① 访问 `api.github.com` 检查 / 下载更新；② 使用在线音乐时向所选音源或平台请求搜索、播放地址、歌词与封面（不中转、不采集）。网络层用 OkHttp |
| 单元测试 | **251 类 / 1976 项**（JVM + Robolectric，另有 6 个真机仪器测试类），lint Error 级 0 |

---

## 源码结构

```
WindTone/
├─ .github/workflows/
│  ├─ android-ci.yml            仅手动触发（workflow_dispatch）：单测 + lint + debug 构建校验
│  ├─ android-release.yml       打 v* tag：lint Error 门禁 + 签名 Release + 创建 Release
│  └─ pages.yml                 文档站：docs/ → GitHub Pages
├─ app/src/main/java/com/luckylearning/windtone/
│  ├─ AppContainer.kt           依赖装配（手写服务定位器）
│  ├─ data/                     数据层（扫描 / 数据库 / 封面 / 歌词匹配 / 更新 / 维护 / 删除）
│  ├─ lyrics/                   歌词引擎（纯 JVM，可直接单测）
│  ├─ playback/                 播放引擎、播放服务与音效
│  ├─ state/                    界面状态模型（四个域共用）
│  ├─ ui/                       Compose 界面与四个分域 ViewModel
│  ├─ overlay/ widget/ tile/    悬浮歌词 / 桌面小部件 / 快捷磁贴
│  └─ MusicApp.kt MainActivity.kt
├─ app/src/test/                251 类 / 1976 项单元测试
├─ docs/                        文档站源目录（按 guide/ features/ design/ reference/ ui/ archive/ 分类，GitHub Pages 发布目录）
├─ scripts/                     图标生成、本地 SDK 引导、发版与推送助手
├─ gradle/                      Wrapper + `libs.versions.toml`（依赖与插件版本唯一来源）
└─ .toolchain/                  本地专属：Android SDK + 签名库（已 gitignore）
```

| 模块 | 关键文件 | 说明 |
|---|---|---|
| 歌词解析 | `lyrics/LrcParser.kt` · `KrcParser.kt` · `EmbeddedTags.kt` · `TextCodec.kt` | LRC / KRC / YRC、内嵌标签、编码嗅探 |
| 歌词装配 | `lyrics/LyricsLoader.kt` | **唯一加载漏斗**：旁挂 / 内嵌多来源的取词优先级 |
| 音乐库聚合 | `data/MusicRepository.kt` | 按扫描范围分流、三来源合并去重 |
| 数据库 | `data/db/MusicDb.kt` | Room schema v9：11 表（曲库 / 目录 / 每曲状态 / 歌单 / 歌单曲目 / 队列 / 播放态 / 搜索历史 / 收听日志 / 平台订阅 / 订阅曲目快照） |
| 应用内更新 | `data/UpdateChecker.kt` | 公共分发仓库 `latest.json` 查询（直连不通退镜像）、APK 下载校验、FileProvider 安装 |
| 播放引擎 | `playback/PlaybackEngine.kt` | 应用级单例：队列持久化与恢复、播放统计、歌词装载、全部播放动作（尾随 `PlayerActions` 接口） |
| 音效 / 定时 | `playback/AudioFx.kt` · `EqPresets.kt` · `ReverbPresets.kt` · `SleepTimer.kt` | 均衡器（16 个内置预设 + 自定义频段）与增强音效（低音 / 环绕 / 响度 / 混响）、三档睡眠定时；弹层在 `ui/EqSheet.kt` |
| 设置页 | `ui/SettingsScreen.kt` + `SettingsPages / SettingsLyricsPage / SettingsSystemPages / SettingsRows / SettingsColors / SettingsDialogs` | 顶层编排（一主六子）+ 各子页正文 / 行组件 / 歌词配色 / 对话框 |

---

## 本地构建

### 环境要求

- JDK 17 或 21
- Android SDK：platform 35 + build-tools 35.0.0
- Gradle 8.9（用仓库自带的 wrapper 即可）
- AGP 8.7.2 / Kotlin 2.0.21 / Compose BOM 2024.10.01 / Media3 1.4.1
  —— 依赖与插件的版本统一由 `gradle/libs.versions.toml`（Gradle Version Catalog）管控，升级只需改该文件中的一个版本号

### Android Studio

直接 `Open` 本仓库根目录即可（仓库根就是 Gradle 工程根）。
`local.properties` 不入库，Android Studio 会自动生成，或用下面的脚本指向自带的 SDK。

### 命令行

```bash
# 单元测试（纯 JVM + Robolectric，不需要设备）
./gradlew :app:testDebugUnitTest

# 出包
./gradlew :app:assembleDebug :app:assembleRelease

# lint 报告（构建成功 ≠ lint 干净，看 app/build/reports/lint-results-debug.xml）
./gradlew :app:lintDebug

# 真机仪器测试（逐类安装 debug/androidTest 包并 adb am instrument；绕过 MIUI 安装弹窗）
bash scripts/device-test.sh                # 全量 6 类；可跟类名；--no-build 复用现有 APK
```

产出：`app/build/outputs/apk/release/WindTone-v<版本>.apk`（Debug 为 `.../debug/WindTone-v<版本>-debug.apk`）

Windows 下首次可先跑 `scripts\sdk-setup.bat` 把 SDK 装到 `.toolchain\android-sdk`。

### 文档站

`docs/` 目录同时是文档源与 GitHub Pages 发布目录，由 `.github/workflows/pages.yml` 在 `main` 分支推送时自动部署。
本地预览装好 Jekyll 后 `cd docs && jekyll serve` 即可，无需构建步骤。

> 签名密钥与 CI Secrets **只放在 GitHub Secrets / 本机 gitignore 文件**，从不入库。发版与 Secrets 名称见 [docs/guide/版本号发版规则.md](docs/guide/版本号发版规则.md)；一次性公开预检已归档：[docs/archive/转public检查清单.md](docs/archive/转public检查清单.md)。

---

## 贡献与公开协作

- 协议：[MIT + NO CLAUDE License（MITNC-1.0）](LICENSE)。
- 约定与踩坑：[docs/guide/AI开发指南.md](docs/guide/AI开发指南.md)（含 git / 发版 / 测试铁律）。
- 转 public 前检查项（已归档）：[docs/archive/转public检查清单.md](docs/archive/转public检查清单.md)。
- 推送本仓库请用 scripts/push.sh + 本地 .github-token（见 .github-token.example）；**不要**把 token 写进 remote URL 或提交。
- Issue / PR 欢迎；改 UI 前请先对照 [界面效果图](https://luckylearning.github.io/WindTone/ui/)。

## License

[MIT + NO CLAUDE License（MITNC-1.0）](LICENSE)
