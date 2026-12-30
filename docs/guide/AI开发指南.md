---
layout: default
title: AI 开发指南
nav_exclude: false
nav_order: 11
parent: 开发文档
---

# 听风 WindTone · AI 开发指南

> **读者**：在本仓库新开上下文接手的 AI 助手，也适用于新人开发者
> **目标**：一份读完即可直接改代码、提交、发版
> **当前版本**：v1.3.109（versionCode 283）
> **最后更新**：2026-12-30（校准能力全景与前景检测链路；清理 HLS 依赖、proguard 死规则、Prefs 旧键迁移与 SceneStash v1 兼容）

---

## 0. 30 秒速览

### 这是什么

**听风 WindTone**：以本地曲库为核心的 Android 音乐播放器（Kotlin + Jetpack Compose + Media3）。本机音频文件始终是主路径；在此之上提供可选的在线能力（在线搜索 / 歌单 / 排行榜 / 洛雪协议音源脚本 / 阿里云盘）、比亚迪车机语音适配，以及应用内更新（读公共分发仓库 `latest.json`）。隐私口径：本地曲库不联网、不上传个人数据；联网只发生在用户主动使用在线能力或检查更新时。

- 源码仓库：`https://github.com/LuckyLearning/WindTone`（**public**）
- 分发仓库：`https://github.com/LuckyLearning/Release`（`WindTone/<版本>/`，保留最近 5 个版本）
- 发布方式：打 `v*` tag → GitHub Actions 自动构建已签名 APK 并创建 Release，随后增量同步公共分发仓库

### 一句话架构

**四个分域 ViewModel 各自持有自己那块状态，共享底层服务由 `AppContainer`（应用级单例、手写服务定位器、`by lazy`）提供。**

```
Compose UI（MainScreen / PlayerScreen / Sheets / SettingsScreen）
   ↓ collectAsStateWithLifecycle，没有「万能 vm」
LibraryViewModel   PlayerViewModel     UpdateViewModel    SettingsViewModel
（曲库/扫描/浏览）  （播放，接口委托）   （更新，接口委托）  （维护/诊断/日志）
   ↓                   ↓                  ↓                  ↓
   └───────────────────┴──────────────────┴──────────────────┘
                            ↓
                    AppContainer（by lazy）
   ┌──────────────┬──────────────┬──────────────┬──────────────┐
 MusicRepository  PlaybackEngine  UpdateRepository  DataMaintenance
 （扫描/排序/搜索）（Media3+队列+音效）（检查/下载/安装） （快照/清理）
   ↓                    ↓
 MediaStoreScanner /    PlaybackService (MediaLibraryService)
 FolderScanner /          └─ voice/（小迪 / 酷我广播协议）
 FileScanner

 跨域共享：SongIndex（uri↔dbId + 每曲状态）· MessageBus（一次性提示）· SettingsRepository（设置写入门面）
```

**要点**：
- `PlayerViewModel` / `UpdateViewModel` 不写实现，用 Kotlin 接口委托（`PlayerActions by engine`）整体转出；真正逻辑在 `playback/PlaybackEngine.kt` 与 `data/UpdateRepository.kt` 这两个普通类里。
- `PlaybackEngine` 是应用级单例，不存在 `onCleared()`；退到后台由 `setAppForeground(false)` + 计时器自停承担节流。
- 跨域只经窄接口：状态走 `SongIndex`，瞬时提示走 `MessageBus`，设置写入走 `SettingsRepository`；没有任何域反向依赖另一个域的 UiState。

### 事实表（当前真值）

| 项目 | 值 |
|---|---|
| 包名 / namespace | `com.luckylearning.windtone`（普通 debug 加 `.debug`；车机版固定伪装为 `com.netease.cloudmusic.iot`，debug 也不加后缀） |
| 版本号定义 | **`app/build.gradle.kts` 顶部** `appVersionName` / `appVersionCode`（单一来源；CI 按固定文本格式解析） |
| 依赖与插件版本 | **`gradle/libs.versions.toml`**（Version Catalog）；构建脚本只写 `libs.*` 访问器 |
| 当前版本 | `1.3.109` / code `283` |
| minSdk / targetSdk / compileSdk | 24 / 35 / 35 |
| Java / Kotlin / AGP / Gradle | Java 17 编译目标（**JDK 21 运行**，GraalVM 会挂）/ Kotlin 2.0.21 / AGP 8.7.2 / Wrapper 8.9 |
| 签名库 | `.toolchain/keystore/windtone.jks`（alias `windtone`），本地与 CI 同一套；证书 SHA-256 `75EAECCD…6E7398` |
| 发版产物 | **2 个 `arm64-v8a` 包同目录**：`WindTone-v<版本>-arm64-v8a.apk`（普通版）+ `WindTone-v<版本>-byd-iot-arm64-v8a.apk`（车机版） |
| 本地 debug | 不分包，四 ABI 混合（arm64-v8a / armeabi-v7a / x86 / x86_64），车机版同理 |
| 数据库 | `music_player.db`，Room **v10**，**12 张表 / 10 DAO**（schema 快照在 `app/schemas/`，入库；v10 新增 `disliked_songs`） |
| 应用显示名 / 语言 | `听风`；**仅中文一份**（`values/strings.xml`，`resourceConfigurations = ["zh"]`） |
| 单元测试 | **286 类 / 2242 项**（纯 JVM + Robolectric，含 Compose 冒烟）；另有真机仪器测试，用 `bash scripts/device-test.sh` |
| 文档站 | `docs/` 已入库公开，按 `guide/ features/ design/ reference/ ui/ archive/` 分类；`pages.yml` 自动部署 |

### 兼容口径（2026-10-14 起）

产品已拍板 **不做跨版本数据兼容：软件重新手动安装即可**。因此代码里**没有迁移路径**：

- `MusicDb` 只挂 `fallbackToDestructiveMigration()`；改 schema **不写 Migration**，只把 `version +1` 并重导 schema 快照；结构对不上就整库重建（曲库重扫恢复，歌单 / 收藏 / 统计 / 偏移会丢，属已接受取舍）。
- Prefs 里没有遗留键搬迁逻辑；不再读取的键留着不清理，也不要为它写兼容分支。
- 因此也没有迁移回归测试。

### ⚠️ 五条铁律（2026-12-24 全面校准）

1. **包名 / DB 名 / Prefs 名 / 通知渠道 ID：普通版保持沿用，但「不能改」的旧命题已失效。**
   - **为什么旧铁律失效**：既然不做跨版本数据兼容（重装即可），改名不再涉及「老用户数据清零」；同时车机版已**刻意**把 `applicationId` 伪装为 `com.netease.cloudmusic.iot` 以进入小迪白名单。
   - **现行口径**：① 普通版包名、`music_player.db`、`music_player_prefs`、通知渠道 `local_music_player_playback` **默认继续沿用**，避免无谓的兼容/配置成本；② 只有明确的产品要求（如车机白名单）才可改 `applicationId`，改前必须确认签名与白名单约束；③ 车机白名单包名 `com.netease.cloudmusic.iot` 是**硬约束，不可改**；④ 改 DB schema 只需 `version +1` + 重导快照，不写 Migration。
2. **版本号只改 `app/build.gradle.kts` 顶部那两行**，别去改 `defaultConfig` 里的 `versionCode` / `versionName`。CI 与 `scripts/release.sh` 按顶部变量做正则匹配，改错会导致 tag 校验失败；**且只在用户明确要求发版时才改**。
3. **`docs/` 已入库且公开，不是本地私有目录**（旧「`.gitignore` 里，随便写」已失效）。
   - **现行口径**：① `docs/` 按主题归类存放（`guide/ features/ design/ reference/ ui/ archive/`），新增/归档同步 `docs/guide/DOC_INVENTORY.md` 与 `DELETIONS.md`；② 写入即公开，**严禁**放 token、口令、内网地址、本机绝对路径；③ `docs/ui/` 是**唯一视觉真源**，改 UI 前先改对应 HTML 并预览确认；④ `docs/guide/版本号发版规则.md` 是发版规则的唯一真源。
4. **过期没用的东西一律删掉，不要「先留着」**（2026-10-26）。默认动作是删，不是注释掉、不是标记 deprecated。符号零引用、被新实现取代、功能整体移除后遗留的状态/Prefs/文案/测试/文档段落，全删；文档归档进 `docs/archive/` 并在 `docs/guide/DELETIONS.md` 追加一行。
5. **GitHub 一律用本地 `.github-token` 对应脚本，禁止弹窗要账号**（2026-10-28 起，见 §0.2）。拉取、推送、发版、发布公共仓库、查 Actions/Release、应用内更新链路的 API 核验全部适用。

---

### 0.1 删除优于保留（铁律 4 展开）

| 命中即删 | 真实案例 |
|---|---|
| 零引用的类 / 函数 / 常量 / 字符串资源 | `CAR_SIDE_TILE`、`CAR_MAIN_BUTTON`（改用 `CarMetrics` 后无人读） |
| 被新实现取代的旧路径，**连同其测试** | `OverlayCollapseHelper.handlePositions` → `handleColumn` |
| 功能移除后遗留的状态 / Prefs / 动作 / 文案 / 文档段落 | M3U 在线列表整链、通知栏歌词、播放速度/变调/跳过静音/片头片尾 |
| 只为「留作参考」而保留的注释代码 | 旧尺寸常量 |

**必须保留**：① 对外契约（小组件 action、车机广播 action、通知渠道 ID 等已发布字符串）；② SharedPreferences 里的死键（不再读写即可，不主动清理、不写兼容分支）。

**四步执行**：全仓 grep 确认零引用（含 `R.string` 与 `getIdentifier`）→ 连测试一起删 → `./gradlew testDebugUnitTest` 全绿 → 记账（代码在提交信息写一句，文档在 `docs/guide/DELETIONS.md` 记一行）。

### 0.2 GitHub 鉴权（铁律 5 展开）

**本机 GCM 存有两个账号，裸跑 `git push` / `git pull` / `git fetch` 会弹「选哪个账号」并永久挂起（2026-12-24 实测 4 分钟无输出）。**

| 动作 | 正确做法 |
|---|---|
| 推送分支 / tag | `bash scripts/push.sh [remote] [branch]` |
| 拉取 / 同步 | `bash scripts/pull.sh [remote] [branch]`（fetch --prune + ff-only；分叉停手） |
| 发版 | `bash scripts/release.sh <patch\|minor\|major\|x.y.z> [--verify]`（内部调用 `push.sh`） |
| 发布公共分发仓库 | `bash scripts/publish-release-repo.sh`（本地读 `.github-token`；CI 读 `RELEASE_REPO_TOKEN`，后者优先） |
| 查 Release / Actions / 删 tag / verify | `Authorization: Bearer $TOKEN`，且只从 `.github-token` 提取 |

- 脚本通过临时 `GIT_ASKPASS` 传 token 并临时清空 `credential.helper`，token 不进 remote URL / git config / 命令行；`mktemp` 路径经 `cygpath -u` 归一，避免沙箱 safe-delete 拒绝带盘符路径污染退出码。
- **禁止**：裸跑 git 网络命令；弹 Vault / 账号确认卡 / `gh auth login`；把 token 写进 URL、配置、提交、日志；整文件 `cat .github-token`（文件可能含注释）。
- **唯一合法的 token 提取**：`TOKEN="$(grep -oE '(ghp_|github_pat_)[A-Za-z0-9_]+' .github-token | head -1)"`。
- `.github-token` 已 gitignore；模板见 `.github-token.example`。
- 本机沙箱默认拦截 `github.com` / `api.github.com` 的 TLS 握手，访问 GitHub 的命令需在沙箱外执行。

---

## 1. 产品与界面

### 1.1 能力全景

| 模块 | 能力 |
|---|---|
| 音乐库 | 三来源（MediaStore / SAF 目录 / 文件路径深度扫描）；五视图（歌曲·专辑·歌手·文件夹·歌单）；拼音与首字母搜索；6 种排序按视图分存；字母悬浮索引；扫描黑名单；默认不扫全盘 |
| 歌词 | 同名 `.lrc`/`.krc`/`.yrc`/`.txt` 旁挂、音频内嵌标签、原文+翻译双语、逐曲偏移、逐字歌词、字号缩放、桌面悬浮歌词（单条 / 全屏两形态，样式预设化、按应用隐藏） |
| 播放 | Media3 ExoPlayer + MediaLibraryService；后台播放、耳机/蓝牙控制；整队列与播放态持久化；默认播放方式（顺序/列表循环/单曲循环/随机）；队列播完暂停；静音时自动暂停并在恢复音量后续播；睡眠定时；音频焦点策略；场景化模式 |
| 音效 | 8 条音效方案、16 个内置预设 + 自定义 5/6/10 段 EQ、软 EQ、低音/环绕/响度/混响、立体声平衡、设备自动挂档、切歌淡入淡出 + 曲间响度平衡（ReplayGain 优先）+ A/B 对比原声；三页调音台 `EqSheet` |
| 在线 | 搜索 / 歌单 / 排行榜 / 洛雪 v2 自定义源脚本（QuickJS）/ 阿里云盘扫码授权 / 并行分片下载 / 边播边存 / 订阅自动更新 |
| 系统集成 | 桌面小组件、快捷设置磁贴、启动器快捷方式、桌面悬浮歌词、桌面歌词侧钮、崩溃日志与启动诊断、多队列快照 |
| 车机版 | `-PbydIot=true` 伪装包名接入小迪白名单；小迪 `com.byd.action.AUTOVOICE_*` 与酷我 `cn.kuwo.kwmusicauto.action.*` 双广播协议；状态注册上报；车机浏览树与 DiLink 专项适配（详见 `docs/design/车机版-比亚迪小迪.md`） |
| 更新 | 读公共分发仓库 `latest.json`（`assets` / `bydIotAssets`）→ 多线路下载 APK → SHA-256 校验 → FileProvider 安装 |

### 1.2 导航结构

```
MainActivity → MusicPlayerTheme（封面主色 / 主题模式）
  └── MainScreen
      ├── LxBackStack.root() = [LxFrame(HOME)]，手机与车机冷启动统一落 HomeScreen（首页 V2）
      ├── LibraryDrawer（手机左侧抽屉 / 车机常驻侧栏），共用 SourceMenus.groups()
      │   分组：听风（首页）→ 在线音乐（搜索/歌单/排行榜/我的列表）→ 本地音乐 / 设置
      ├── 本地曲库主界面：LibraryHeader + 五视图列表 + 底部迷你播放条
      ├── PlayerScreen（全屏播放页；手机三页横滑，车机独立布局）
      ├── AppOverlays（AppSheet 统一抽屉/弹窗：队列、播放设置、EqSheet 三页调音台、单曲操作等）
      └── SettingsScreen（一主多子，见 §6.2）
```

---

## 2. 技术栈与构建开关

### 2.1 版本来源

第三方依赖与插件版本**全部集中在 `gradle/libs.versions.toml`**，`build.gradle.kts` 只写 `libs.xxx.yyy` 访问器，**不出现字面版本号**。唯一例外是产品自身的 `appVersionName` / `appVersionCode`，保留在 `app/build.gradle.kts` 顶部供脚本解析。

- 关键版本：AGP 8.7.2 / Kotlin 2.0.21 / KSP 2.0.21-1.0.27 / Compose BOM 2024.10.01 / Media3 1.4.1 / Room 2.6.1 / OkHttp 4.12.0（仅在线域）
- Compose 库**故意不写 version**，由 BOM 统一对齐，引用时 `platform(libs.androidx.compose.bom)`；别名用 kebab-case 转点号访问器
- 刻意不引入：Hilt / Koin / Navigation Compose / Retrofit / Gson（更新检查用 `HttpURLConnection` + `org.json`；只中文，不做国际化）

### 2.2 `app/build.gradle.kts` 构建参数

| 参数 | 作用 |
|---|---|
| `-PabiSplits=true` | **仅发版使用**：开启 ABI 分包，`assembleRelease` 只产 `arm64-v8a` 单包；本地不传，`assembleDebug` 仍为四 ABI 混合包 |
| `-PbydIot=true` | 车机版：`applicationId = "com.netease.cloudmusic.iot"`、`BuildConfig.BYD_IOT = true`、debug 不加 `.debug`、文件名追加 `byd-iot` |
| `-PdiagBuild=true` | 每次冷启动先停在纯原生 View 的启动诊断页（排障用，不进发版） |
| `-PswRender=true` | 关闭 `android:hardwareAccelerated`，做 GPU/驱动问题的 A/B 对照 |
| `-Pprobe=<...>` | 半屏对照测试（上半原生 TextView、下半最小 ComposeView） |

车机构建命令：

```bash
./gradlew assembleDebug -PbydIot=true                        # 本地调试：四架构混合
./gradlew assembleRelease -PabiSplits=true                   # 普通发版包：仅 arm64-v8a
./gradlew assembleRelease -PabiSplits=true -PbydIot=true     # 车机发版包：仅 arm64-v8a
```

### 2.3 本机环境与常用命令

- **必须用非 GraalVM 的 JDK 21**：本机默认 `JAVA_HOME` 若指向 GraalVM，`JdkImageTransform` 会因 jlink 失败；用 `JAVA_HOME="C:/Users/stu_l/.jdks/openjdk-21.0.2"`（换机器请设自己的 `WINDTONE_JDK`）。编译目标是 Java 17，别混。
- Android SDK 在 `local.properties` 或 `.toolchain/android-sdk`（`scripts/sdk-setup.bat` 引导）；两者均 gitignore。

```bash
export JAVA_HOME="${WINDTONE_JDK:-$JAVA_HOME}"

./gradlew help --offline --console=plain                     # 配置自检
./gradlew testDebugUnitTest --offline --console=plain        # 全量单测（274 类 / 2175 项）
./gradlew assembleDebug --offline                            # 本地 debug（四架构）
./gradlew :app:lintDebug --offline                           # 看 Error 级条目（构建成功 ≠ lint 干净）
bash scripts/device-test.sh                                  # 真机仪器测试
```

**离线构建**：依赖已在 `~/.gradle` 缓存，加 `--offline` 避免网络抖动；新加依赖须先联网构建一次。

---

## 3. 仓库结构

```
WindTone/                          ← 仓库根 == Gradle 根
├─ app/                            ← 唯一 Gradle 模块（app/schemas/ 入库）
│   └─ src/main/java/com/luckylearning/windtone/
│       ├─ AppContainer.kt / MusicApp.kt / MainActivity.kt
│       ├─ state/        UiState.kt（四域状态 + PlayMode / playModeOf 纯映射）
│       ├─ data/         Prefs / PrefsKeys / SettingsDefaults / SettingsRepository /
│       │                MusicRepository / 扫描器 / 歌词匹配 / 封面 / 更新 / 维护 / 崩溃日志
│       │   └─ db/       Entities / Daos / MusicDb（v9，11 表）
│       │   └─ online/   OkHttp 共享栈 + 洛雪协议音源脚本 + 阿里云盘
│       ├─ lyrics/       LRC / KRC / YRC / 内嵌标签 / 编码探测（纯 JVM 可单测）
│       ├─ playback/     PlaybackEngine / PlaybackService / QueueManager / PauseGuards /
│       │                AudioFx / EqPresets / TrackVolume / ReplayGain / SceneMode / SleepTimer
│       ├─ voice/        小迪 / 酷我广播协议解析、排序、执行、注册与状态上报
│       ├─ overlay/      桌面悬浮歌词服务、排版、位置、可见性与前台应用检测
│       ├─ ui/           四个分域 ViewModel + Compose 界面、设置页、EqSheet、在线分区
│       ├─ tile/ widget/ diag/ benchmark 支撑
├─ docs/                           ← 已入库公开，按主题分类（Pages 自动部署）
│   ├─ index.md / 404.md / _config.yml / _includes/ / _sass/   站点壳
│   ├─ guide/                      使用说明、开发指南、发版/构建/验证规范、盘点（10 篇）
│   ├─ features/                   各功能落地口径与边界（44 篇）
│   ├─ design/                     设计 / 方案 / 车机协议（12 篇）
│   ├─ reference/                  数据库设计、性能基线、竞品调研（4 篇）
│   ├─ ui/                         ⭐ 唯一视觉真源（119 屏：手机 106 / 车机 13）
│   └─ archive/                    已替代 / 已废弃文档
├─ scripts/
│   ├─ push.sh / pull.sh           ⭐ .github-token 脚本化推送 / 拉取（禁止裸 git）
│   ├─ release.sh                  改号 → 提交 → tag → 推送 + 远端实查（--verify 接验证链）
│   ├─ verify-release.sh           五步验证链：tag → CI → 2 资产 → latest.json → 双包验签
│   ├─ verify_apk.py               自解析 APK Signing Block 验签 + 核对包内版本串 / 包名
│   ├─ publish-release-repo.sh     CI/本地：增量发布公共分发仓库（只改目标软件目录 + README）
│   ├─ gen-release-manifest.py     生成 latest.json（assets / bydIotAssets）与 README 版本行
│   ├─ render-release-notes.sh     渲染发版说明（每版 v{版本}.md 优先）
│   ├─ device-test.sh / emulator.sh / sdk-setup.bat
│   └─ gen_icons.py / make-test-media.py / hash-apk.sh / retrace.sh / range_server.py
├─ .github/workflows/
│   ├─ android-release.yml         打 v* tag：lint Error 门禁 + 签名双包 + Release + 公共仓库
│   ├─ android-ci.yml              仅手动（full / lint / test）
│   └─ pages.yml                   docs/** → GitHub Pages
├─ gradle/libs.versions.toml       ⭐ 依赖与插件版本唯一来源；gradle/wrapper/ Wrapper 8.9
├─ README.md / LICENSE             MITNC-1.0
└─ .github-token / keystore.properties / local.properties / .toolchain/ / logs/ / release/
                                   ⚠️ 均已 gitignore，不入库
```

---

## 4. 数据层与设置

### 4.1 Room（`music_player.db`，v9，11 张表）

详细字段与红线见 `docs/reference/数据库设计-MusicDb.md`。

| 表 | 用途 |
|---|---|
| `songs` | **曲库本体**（非缓存）；`missingSince > 0` 软删，`excluded = 1` 用户主动移出（重扫不收复） |
| `folders` | 导入目录唯一事实源（顺序 `sort`、`songCount`、`excluded`） |
| `song_state` | 每曲宽表（收藏 / 统计 / 歌词偏移 / 标签覆盖），外键 CASCADE |
| `playlists` / `playlist_songs` | 自建歌单元信息与曲目顺序 |
| `queue_songs` / `player_state` | 整队列持久化 + 单行播放态（当前曲 / 进度 / 随机 / 循环 / 各守卫状态） |
| `search_history` / `listen_log` | 搜索历史（上限 10）/ 收听时长小时桶（保留 400 天） |
| `subscriptions` / `sheet_song_snapshot` | 在线歌单订阅与曲目快照 |

**身份约定**：`Song.stableKey = uri.toString()` 是自然键、算法永不改；`Song.dbId` 只在持久化边界用；**MediaItem 的 mediaId 用 URI 字符串**（播放器进程没有数据库）。`persistSongs` 必须保住已有行 `id`，否则收藏 / 歌单 / 队列全部失联。

**迁移策略**：不写 Migration，`.fallbackToDestructiveMigration()` 兜底；改 schema 只需 `version +1` + 编译导出 `app/schemas/.../n+1.json`（入库）+ 同步 `docs/reference/数据库设计-MusicDb.md`。

### 4.2 Prefs 与设置默认值

`music_player_prefs` 同步读（`prefs.xxx`），**不引入监听器封装、不迁 DataStore**。新增偏好项 = `PrefsKeys.kt` 加 `KEY_*` + `Prefs.kt` 加属性 + `SettingsDefaults.kt` 加出厂常量（三处齐全，`SettingsDefaultsTest` 会对质）。

要点：
- 设置写入统一经 `SettingsRepository`（夹取与回读），`UiState.PlayerUiState` 中带 `defaultPlayMode` 等设置快照。
- 「恢复默认」写回值**只能**引用 `SettingsDefaults` 常量，行尾 ↺ 只在偏离出厂值时出现（`resetAction(needsReset) { … }` 把判据与写回放一处）。
- 当前出厂默认：主题跟随系统、动态取色关、`AUTO_RESUME = true`、`DEFAULT_PLAY_MODE = PlayMode.SEQUENTIAL`（顺序播放）、`QUEUE_END_PAUSE = false`、`MUTE_AUTO_PAUSE = false`、`SKIP_DISLIKED = true`（自动跳过不喜欢的歌曲）、`ONLINE_DISCOVER_SOURCE = "kw"`、`LYRIC_FETCH_SOURCE = "kw"`、`LYRIC_OVERLAY = false`、悬浮歌词单条宽 80%（留横向拖动余量）、逐字歌词关、自动检查更新开。
- **默认播放方式**：`PlayMode` 四档 `SEQUENTIAL / REPEAT_ALL / REPEAT_ONE / SHUFFLE`（`state/UiState.kt` 的 `targets()` + `playModeOf()`）。`QueueManager.startQueue` 在起播新队列时应用 `host.defaultPlayMode()`（显式随机入口强制覆盖）；`PlaybackEngine.setDefaultPlayMode()` 在设置中修改时立即应用到当前队列并补写播放态，不改写播放页手动切换持久化的上次模式。

---

## 5. 关键子系统

### 5.1 播放链路与两个暂停守卫

```
UI → PlayerViewModel（PlayerActions by playback）
   → PlaybackEngine → ensureController()（PlaybackConnection 懒连接）
   → controller.setMediaItems / prepare / play
   → PlaybackService : MediaLibraryService（前台服务、通知栏、车机浏览树、广播中转）
   → Player.Listener 回调 → engine 更新 player / progress / themeSeed 流
   → AudioFx 在 audioSessionId 变化时重新 attach
```

- **队列恢复**：`queue_songs` + `player_state` 由 `restoreQueueIfNeeded()` 尽力而为、可重试；**只有真的把队列摆上去才置 `queueRestored`**。是否顺手起播由 `AutoResume.shouldAutoResume()` 纯函数判定。
- **队列播完暂停**（`PauseGuards.kt` 的 `QueueEndGuardPolicy`）：列表循环/随机底层是 `REPEAT_MODE_ALL`，队在最后一首时临时把底层循环收成 `OFF`，自然播到队尾再恢复原模式并暂停，界面始终显示原模式；随机模式无「最后一首」下标，用 `shuffleRemaining` 切歌计数。切队列/切模式/关开关前必须先 `disarmQueueEndGuard()`。
- **静音时自动暂停**（`MuteAutoPause.kt`）：轮询 `STREAM_MUSIC` 音量与静音态（不用隐藏广播），音量为 0 时 `pause()` 并记 `awaitingUnmute`，恢复音量后自动 `play()`；任何非本功能发出的暂停都会清除意图并停止监听；仅在播放中或等待解除静音时运行协程。
- **性能约定**：`progress` 流 250ms 刷新，必须订阅到叶子组件；`overlay` 流独立承载悬浮歌词设置，订阅点也下沉到真正使用的子树，不要放 `MainScreen` 顶层。

### 5.2 音效（`playback/AudioFx.kt`）

四个效果器挂同一 `audioSessionId`；切歌换会话需重放状态（**先落盘、attach 时重放**）。

- 均衡器曲线自研：`EqPresets` 锚点在 **log 频率轴**插值到设备实际频段，不用平台英文预设（各 ROM 名不一致）。
- `EqState.equals` 是引用相等（带 `IntArray`），有意为之，别改 data class。
- `available` 与 `reverbAvailable` 分开报（存在 EQ 可用而混响被 ROM 裁剪的设备）。
- 恢复默认 = 「什么都没选过」，写回值与 `SettingsDefaults` 一一对应。
- `EqSheet` 三页调音台（方案 / 预设 / 频段与增强），统一用 `AppSheet` 弹层，仅顶部把手可拖拽。
- 播放过渡由 `TrackVolume` 管 `player.volume`（不依赖效果器可用性）：`FadeRamp` 淡入淡出（Media3 自动切歌 `AUTO_TRANSITION` 必须放行）+ 响度平衡（`ReplayGainReader` 标签优先，无标签回落 RMS，`LoudnessCache` 存 filesDir，**不进 Room**）。

### 5.3 比亚迪车机版（`voice/`）

- `-PbydIot=true` 时伪装包名 `com.netease.cloudmusic.iot`（小迪白名单），与普通版同套代码、同批发版、同目录双包。
- 双广播协议：`com.byd.action.AUTOVOICE_*`（小迪原生，`EXTRA_KEYWORDS_SEARCH` / `EXTRA_ARTIST_SEARCH`）与 `cn.kuwo.kwmusicauto.action.*`（酷我车机，实测 DiLink 主要走这条，点歌键名按候选表依次取并回退第一个非系统字符串 extra）。
- 分层：`BydVoiceProtocol`（纯解析，action + extras → `VoiceCommand`）→ `VoiceSearch`（空格拆分「歌手 歌名」与「X的Y」、排序去重）→ `BydVoiceExecutor` → `PlaybackService`（处理 `ACTION_BYD_VOICE`）→ `BydVoiceBridge`（状态注册上报，保留 `EXTRA_PALY_STATE` 原拼写、`EXTRA_SERVICE_NAME = "$pkg/PlaybackService"`）；`BydVoiceReceiver` 与透明中转 `BydVoiceRelayActivity` 负责接收。
- 应用内更新：普通版只读 `latest.json` 的 `assets`，车机版只读 `bydIotAssets`，**缺失明确失败、不回退**，两包绝不串包。

### 5.4 应用内更新与公共分发仓库

- `UpdateRepository`（自有 scope、`UpdateUiState`、`UpdateActions` 接口）+ `UpdateChecker`（无状态 HTTP 逻辑）。
- 清单来自公共分发仓库 `WindTone/latest.json`（静态 raw/CDN，不消耗 `api.github.com` 配额）；`parseManifest` 按 `BuildConfig.BYD_IOT` 选 `assets` / `bydIotAssets`。
- 下载多线路（直连 raw → jsDelivr → ghproxy），8 秒内不足 512KB 判慢线路换下一条；校验 ZIP 头 → 字节数 → **SHA-256**；`FileProvider` authority 为 `${applicationId}.fileprovider`（debug/普通/车机自动隔离），`file_paths.xml` 只暴露 `cache-path updates/`。
- `plainNotes()` 同时吃下 Markdown 与 HTML（先剥标签再解实体）。

### 5.5 悬浮歌词（`overlay/`）

- 服务独立于界面存活；内容 / 排版 / 位置三层分工：`OverlayContentResolver.resolve()` → `Resolved`（**绝不含 positionMs**，否则去重失效）、`OverlayTextComposer.compose()` → `List<StyledLine>`、`OverlayPositioner.place()`（纯函数，夹取上限 = 屏宽 − 窗宽）。
- 显隐唯一纯函数 `OverlayVisibility.show(...)`，按应用隐藏命中即硬隐藏；按应用隐藏走 UsageStats 轮询（`ForegroundAppDetector`，需用户授权「使用情况访问」），360 全景隐藏读系统属性 `sys.byd.pano`（`PanoStateReader`，反射 getprop + 800ms 轮询）；检测不可用时 **fail-open**（不隐藏）。
- 「调整位置」60 秒超时经 `LyricOverlayBus.requestExitEditing()` 回传播放域，是唯一的服务 → 播放域反向通道。
- 服务被杀自愈：`PlaybackEngine.reviveOverlayIfNeeded()` 在进度 ticker 中 30 秒节流重建；灭屏广播只能在代码里动态注册，灭屏时直接置 INVISIBLE。
- 自检入口：设置 → 关于与更新 → 诊断与排障 →「调试」区（默认隐藏，「关于」卡连点 5 次解锁）→ 悬浮歌词自检。

### 5.6 启动诊断与崩溃日志

- `CrashLog.install()` 挂全局异常处理器，R8 保留行号；启动即崩时走纯 Android View 的 `BootDiagView`（**不用 Compose**，避免拿可能坏掉的链去报告问题）。
- `BootTrace` 把冷启动各阶段与首帧写入 `files/boot/trace.txt`，区分「进程崩了」与「进程活着但没画」；`MusicApp.onCreate` 每步 `runCatching` 降级继续。

### 5.7 其他集成

- 小组件与磁贴：小组件用**显式 Intent**，四个可点区域必须四个不同 `requestCode`（否则 `FLAG_UPDATE_CURRENT` 相互覆盖）；`TileService` 一个服务只有一个动作，「下一首」是独立服务。
- `AppShortcut`：静态快捷方式 / 小组件 / 磁贴共用的待处理动作通道（`MutableStateFlow`），就绪判据只认 `libraryLoaded` 与 `playlistsLoaded` 两个「结论」标志；`<intent>` 只写 action + extra，不写 `targetPackage` / `targetClass`（写了在所有 ROM 上点长按图标都会提示「未安装应用」）。

---

## 6. 代码约定

1. **状态只在 ViewModel / 引擎里**：Compose 只读 StateFlow + 回调；数据类加 `@Immutable`，字段 `val`，更新走 `copy()`。
2. **IO 一律 `Dispatchers.IO`**；`java.time` **禁用**（`minSdk = 24`，无脱糖，API 26 才可用，低版本直接 `NoClassDefFoundError`），用 `java.util.Calendar` + `TimeZone`。
3. **依赖版本走 Version Catalog**，禁止字面坐标字符串（§2.1）。
4. **文案单份中文**：全部进 `res/values/strings.xml`，不建 `values-xx/`，不写英文副本；`<plurals>` 只写 `other`；枚举标签走 `ui/UiText.kt` 的 `labelRes()` / `displayName()`；`stringResource` 不能在 `buildString` / `ifBlank` / `LaunchedEffect` / `remember` 回调里调用（先求值成局部 `val`）。
5. **改 UI 先改视觉真源**：`docs/ui/`（119 屏 + `07-spec.html`）。形态只认 `LocalUiFormFactor` / `LocalUiDensity`，间距/圆角/图标/海拔引用 `ui/theme/Tokens.kt`，字阶走 `AppTypography`，密度尺寸查 `ui/theme/Density.kt`。新增底部弹层一律用 `AppSheet`（统一玻璃底 + 70% 限高），弹窗限高用 `DialogMaxHeight`；抽屉/弹窗统一处理手势与返回键。
6. **设置页结构**：主页为分类入口卡（`CategoryRow`），子页含外观 / 播放 / 歌词 / 桌面悬浮歌词 / 曲库与存储 / 更新 / 关于与更新 / 诊断与排障（枚举 `SettingsPage`，子页返回先回主页）。**页面函数只组合分区**，`Settings*Sections.kt` 放具体行与弹窗状态。chevron 只给 `CategoryRow` 和「进入另一界面」的 `ActionRow`，`OptionRow` 不带箭头。
7. **入口收敛**：「设置」只有左侧抽屉一个入口；「检查更新」只在设置 → 更新；顶栏「⋮」只放就地动作。
8. **滚动位置保留**：设置页用按页存 `Int` 快照 + `ScrollState(pagePositions[pageIndex])`（别用多个 `rememberScrollState()` 切换）；库页分支多用 `rememberSaveableStateHolder()` 以视图名为 key；详情页刻意不托管。
9. **手势装饰器**：`Modifier.xxx(): Modifier = pointerInput(...) { … }` 的 block 里**只放手势检测**，不能再套一层 `pointerInput` / `graphicsLayer` / `clickable`（构造即丢弃，功能静默失效）；子级保留纵向手势时只用 `detectVerticalDragGestures`，横向原样上浮。新增手势必须配一条 Robolectric `performTouchInput { swipeLeft() }` 的真滑测试。
10. **跨域提示走 `MessageBus`**，不塞回 UiState；**新增 `.sh` 脚本补可执行位**：`git update-index --chmod=+x scripts/新脚本.sh`。
11. **敏感值绝不硬编码**：token、口令一律「本地 gitignore 文件 + CI Secrets」；仓库已 public，代码注释别写内网地址与真实凭据。
12. **文档写 `docs/`**（已入库公开，按主题归类），不得放私有信息；新增/归档同步 `DOC_INVENTORY.md` / `DELETIONS.md`。

---

## 7. 发版与验证

> 规则唯一真源：`docs/guide/版本号发版规则.md`。**只在用户明确要求发版时才执行本节。**

### 7.1 标准流程

```bash
bash scripts/release.sh patch --verify   # ★ 推荐：发版 + 自动跑完验证链
bash scripts/release.sh patch            # 只发不等 CI
bash scripts/release.sh 1.5.2            # 指定版本号
bash scripts/release.sh patch --dry      # 预演
```

脚本动作：改 `appVersionName` / `appVersionCode`（+1）→ 提交 → 打 `v<版本>` tag → `push.sh` 推送 + REST 实查远端 →（`--verify`）跑 `verify-release.sh`。tag 必须等于 `versionName`（CI 硬校验）。发版说明按本版真实改动写进 `.github/release-notes/v{版本}.md`（只放更新内容；本地缺文件会报错）。

**同一版本号重发**：先删远端旧 Release 与 tag、本地 `git tag -d`，再跑 `release.sh`；`versionCode` 会 +1。已发过的同名版本 versionName 相同，应用内更新检测不到差异，需手动下载覆盖安装。

### 7.2 CI 与产物

`android-release.yml`（tag 触发，runner 固定 `ubuntu-24.04`）：读版本号 → 校验 tag → 还原签名密钥 → `lintDebug` Error 门禁 → 普通版 `assembleRelease -PabiSplits=true`、车机版 `assembleRelease -PabiSplits=true -PbydIot=true` → 收集 `dist/` 两个 `arm64-v8a` 包 → 创建 GitHub Release（源码 zip/tar.gz 由 GitHub 自动生成，不移除）→ 调用 `publish-release-repo.sh` 增量同步公共仓库。

CI Secrets 4 项：`KEYSTORE_BASE64` / `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`；换密钥须同步本地 `keystore.properties` 与 Secrets。

**公共仓库增量发布**：clone `main` → 重建 `WindTone/v$VERSION/` → `git add -A -- WindTone README.md` → 普通 `push`，**不做 force push、不刷新其他软件目录时间戳**。

### 7.3 验证链（每次发版必走）

```bash
bash scripts/verify-release.sh vX.Y.Z            # 等 CI + 后半段
bash scripts/verify-release.sh vX.Y.Z --skip-ci  # CI 已知完成
python scripts/verify_apk.py vX.Y.Z LuckyLearning/WindTone arm64-v8a
```

核对内容：① 远端 tag 存在；② 工作流 `success`；③ Release 恰有 **2 个资产**：`WindTone-vX.Y.Z-arm64-v8a.apk` 与 `WindTone-vX.Y.Z-byd-iot-arm64-v8a.apk`；④ 公共仓库 `WindTone/latest.json` 指向本版，`assets` 与 `bydIotAssets` 各 1 个 arm64 包，`sha256` 逐一吻合；⑤ 两包签名证书 SHA-256 均为 `75EAECCD…6E7398`、包内版本串为本版，车机包包名为 `com.netease.cloudmusic.iot`。

⚠️ **别只比字节数**：zipalign 对齐会让连续几版大小完全相同；`verify_apk.py` 会解压 `AndroidManifest.xml` 找 UTF-16LE 版本串再核一次。构建成功但装不上，多数是 CI 缺 `KEYSTORE_BASE64`（只是 warning，不阻断构建）或口令缺失导致未签名。

---

## 8. 常见任务手册

| 任务 | 步骤 |
|---|---|
| **加设置项** | `PrefsKeys` 加键 → `Prefs` 加属性 → `SettingsDefaults` 加出厂值 → `SettingsRepository` 加读写 → `UiState` / `PlayerActions` / `PlaybackEngine`（播放域）或对应 VM → 在对应 `Settings*Sections.kt` 加 Section + `SettingsSearch.kt` 加搜索条目 + `strings.xml` 加中文文案 → 同步 `MainScreen` 调用点 → 补 `SettingsDefaultsTest` / `SettingsScreenTest` |
| **改 DB schema** | `Entities.kt` 改实体 → `Daos.kt` 补方法 → `MusicDb.kt` `version +1`（不写 Migration）→ 编译导出 schema 快照入库 → 全量单测 → 同步 `docs/reference/数据库设计-MusicDb.md` |
| **加依赖** | `libs.versions.toml` `[versions]` 加版本（同类复用）+ `[libraries]` 加 kebab-case 别名（BOM 管的不写 version）→ `app/build.gradle.kts` 用 `libs.*` 引用 → `./gradlew :app:dependencies --configuration debugRuntimeClasspath` + `testDebugUnitTest assembleDebug` 校验 |
| **加单测** | 纯逻辑放 `app/src/test/...` 用 JUnit 4；碰 DB / 播放 / Compose 用 `@RunWith(RobolectricTestRunner::class)`（Compose 冒烟**必须** `@Config(sdk=[34], qualifiers="w360dp-h640dp-xhdpi")` + `@GraphicsMode(NATIVE)`，一个测试只调一次 `setContent`）；断言中文的 UI 测试加 `qualifiers = "zh-w360dp-h640dp-xhdpi"` |
| **排查「装不上」** | ① `apksigner verify --print-certs` 看签名是否为 `windtone.jks`；② 与已装版本 SHA-256 比对；③ 查是否未签名（§7.3）；④ `output-metadata.json` 核 `applicationId` / `versionCode`；车机版另确认包名是否为 `com.netease.cloudmusic.iot` |
| **排查悬浮歌词没反应** | 先用设置 → 诊断与排障 → 调试 →「悬浮歌词自检」逐环节看结论（授权 / 开关 / 服务存活 / 窗口挂载 / 失败原因 / 前台隐藏 / 内容 / 几何尺寸）；「自检全绿但看不见」重点查窗口是否被推到屏幕外、底板对比度 |
| **改车机语音协议** | 只改 `voice/BydVoiceProtocol.kt` 纯解析并补单测，执行逻辑放 `BydVoiceExecutor`，状态上报放 `BydVoiceBridge`（注意 `EXTRA_PALY_STATE` 为车机侧既有拼写，勿改） |

---

## 9. 踩坑速记（改相关代码前必读）

| 坑 | 结论 |
|---|---|
| `JAVA_HOME` 指向 GraalVM 21 | AGP 的 `JdkImageTransform` jlink 失败；换 OpenJDK 21 |
| Windows 提交丢 `gradlew` / `.sh` 可执行位 | Linux runner 退出码 126；`git update-index --chmod=+x` |
| `setup-android@v3` 默认装 `tools` | 该包已下架，`sdkmanager` 退出码 1；显式 `packages: 'platform-tools'` |
| 裸 `git push` 挂起 | 本机 GCM 双账号弹窗；一律 `scripts/push.sh`（§0.2） |
| `push.sh` 推成功却返回 1 | `mktemp` 混合斜杠路径被沙箱拒绝删除 → EXIT trap 污染退出码 → tag 未推；已用 `cygpath -u` + `|| true` 根治，并由 `release.sh` REST 实查兜底 |
| `fillMaxSize().width(1.dp)` | 在 `Row` 中吃满整行宽度、`weight` 子节点挤成 0 宽 → 车机全黑；`LayoutContractTest` 已禁 |
| 车机 Dock 压住底部按钮 | 车机 `navigationBars` insets 实测为 0；大屏根布局须留 `CAR_DOCK_RESERVED_HEIGHT = 56dp` |
| 手势装饰器套两层 `pointerInput` | 内层构造即丢弃，手势从不安装；新增手势必须配真滑测试 |
| Compose 冒烟测试点击打偏 | Robolectric 默认 LEGACY 图形后端下 `Modifier.shadow` 会吞触摸；开 `@GraphicsMode(NATIVE)` + `qualifiers` |
| 封面解码尺寸乘 2 | `roundToPx()` 已是物理像素；解码尺寸 = 显示尺寸，两级内存缓存按堆比例，绝不写死 MB |
| 悬浮窗 `100%` 宽度 | 夹取上限 = 屏宽 − 窗宽 = 0，横向彻底拖不动；默认 80% 不可改回 100% |
| `stringResource` 在非组合回调里调用 | 会崩；先在 `@Composable` 作用域求值成局部 `val` 再传入 |
| 无脑重跑 `release.sh` | 版本号已改时会使 `versionCode` 再 +1；先看卡在哪一步再补推 |
| 切换 `-PbydIot=true` 构建 | 与普通版共用同一 variant 输出目录，会互相清空；最后构建目标包，或分别用独立输出 |

---

## 10. 接手检查清单

- [ ] 读 §0 事实表、兼容口径与**五条铁律**
- [ ] `cat app/build.gradle.kts`（版本、ABI / 车机开关、签名、BuildConfig）
- [ ] `cat gradle/libs.versions.toml`（依赖与插件全部版本）
- [ ] 看 `AppContainer.kt`（谁提供什么）、`state/UiState.kt`（四域状态与 `PlayMode`）
- [ ] 看 `data/db/`（v9 表结构）、`data/Prefs.kt` + `SettingsDefaults.kt`（偏好与出厂值）
- [ ] 跑 `./gradlew testDebugUnitTest` 确认环境可用（先设非 GraalVM 的 JDK 21）
- [ ] `git status` + `git log --oneline -10` 确认分支状态
- [ ] 涉及 GitHub 操作时先读 §0.2；涉及发版时读 §7 与 `docs/guide/版本号发版规则.md`
- [ ] 涉及 UI 改动先读 `docs/ui/` 对应屏幕；涉及车机语音先读 `docs/design/车机版-比亚迪小迪.md`

**动手前自检**：改 DB schema 有没有 `version +1` 并重导快照？新加高频 UI 有没有订阅 `progress` 而不是 `player`？新增设置项有没有同步 `SettingsDefaults`（否则「恢复默认」漂移）？新增中文文案是否只落 `values/strings.xml`？新增 `.sh` 补可执行位了吗？跨域提示是否走 `MessageBus`？

---

*本文档随仓库入库并发布到 GitHub Pages；历史删除/归档记录见 `docs/guide/DELETIONS.md`，版本沿革见 `docs/guide/版本历史.md`。*
