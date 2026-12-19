# WindTone 2.0 审计总览

> 审计基线：`main` @ `3c8c9bfa`（release: v1.3.77，versionCode 249）
> Apache-2.0 项目，单一 `app` 模块，纯 Kotlin + Jetpack Compose。

## 1. 项目体量

| 指标 | 数值 |
| --- | --- |
| 主源码 Kotlin 文件 | 373 个（`app/src/main/java`） |
| 单元测试 Kotlin 文件 | 244 个（`app/src/test`，JVM + Robolectric） |
| 仪器测试 Kotlin 文件 | 5 个（`app/src/androidTest`） |
| 最大单文件 | `PlaybackEngine.kt` ~1824 行、`PlayerScreen.kt` ~1683 行、`MainScreen.kt` ~1430 行、`LibraryLists.kt` ~1312 行、`LibraryCore.kt` ~1275 行、`Common.kt` ~1029 行 |
| 数据库 | Room schema **v9**，11 个实体（README 仍写 v5 / 9 表，已过时） |
| 设计系统 | `docs/ui/ui.css`（CSS token）+ `ui/theme/DesignTokens.kt` / `Theme.kt` / `AdaptiveTheme.kt` / `Density.kt` |
| 最低 / 目标 SDK | minSdk 24 / compileSdk 35 / targetSdk 35 |

## 2. 核心结论

1. **架构清晰、但大类过于集中**：单 `app` 模块 + 手写 `AppContainer` + 领域 ViewModel + `LibraryCore` 控制器。分层合理，主要风险在巨型文件（`PlayerScreen.kt`、`PlaybackEngine.kt`、`MainScreen.kt`）。
2. **真正阻断体验的不是编译错误，而是"两端一致性"**：
   - 手机 `LibraryHeader` 的搜索是**草稿提交式**（输入不过滤，回车/点搜索才过滤），车机 `CarLibraryHeader` 是**实时过滤**；且车机没有搜索历史与语音听写。
   - `PlaylistDetail` 的搜索只用 `contains(title/artist/album)`，绕过了 `LibrarySearch` 的拼音全拼/首字母匹配。
   - `LyricsPane` 的歌词高亮颜色随 `phonePlayer = !adaptiveFormFactor().isCar` 切换成两套硬编码色值，而非主题 token。
3. **设计系统双轨**：`docs/ui/ui.css` 与 `DesignTokens.kt` 已存在，但 `LyricsPane`、`OnlineComponents`、`PlayerScreen`、`SplitProbeView`、`BootDiagView`、`SettingsColors` 中仍有 13 处主题外硬编码 `Color(0x...)`（另 `Theme.kt` / `DesignTokens.kt` 内是 token 源头定义，属合理）。
4. **测试契约严密**：`LayoutContractTest` 以源码文本断言锁定布局契约（`CAR_TOUCH_TARGET: Dp = 76.dp`、`dockReserved = 56.dp`、`val carMode = player.carMode`、`AdaptiveNavRail(`/`AdaptiveHeader(`/`NowPlayingBar(` 等），改动必须保持这些字面形态。
5. **无 TODO/FIXME/HACK 残留**；Compose 正文硬编码中文为 0（全部 `stringResource`）；`contentDescription = null` 62 处，绝大多数是装饰性图标，仅少数交互控件需补语义描述。

## 3. 本轮（WindTone 2.0）优先改造项

| 编号 | 问题 | 位置 | 处理阶段 |
| --- | --- | --- | --- |
| A1 | 歌单详情搜索不走拼音三路 | `LibraryLists.kt` `PlaylistDetail` | H4/H6 |
| A2 | 手机/车机搜索交互不一致（草稿 vs 实时） | `LibraryHeader.kt`、`CarLibraryScreen.kt` | H4/H5 |
| A3 | 歌词高亮两套硬编码色值，深浅主题对比度不稳 | `LyricsPane.kt` | H3/H4 |
| A4 | 播放页/在线组件/诊断视图硬编码颜色 | `PlayerScreen.kt`、`OnlineComponents.kt`、`SplitProbeView.kt`、`BootDiagView.kt` | H3 |
| A5 | 车机搜索缺少历史/语音入口，操作发现性弱 | `CarLibraryScreen.kt` | H5 |
| A6 | 设置项/歌词偏移/音效等入口反馈不统一 | `SettingsScreen.kt`、`SettingsLyricsPage.kt`、`EqSheet.kt` | H6 |
| A7 | 文档过时（README schema v5、测试数 1700+） | `README.md`、`docs/` | H8 |

## 4. 环境与验证说明

- 构建环境：Windows，JDK 17（Corretto 17.0.8.1 / `E:\workspace\jdk\jdk-17`），Android SDK 通过 `local.properties` 指向本机 SDK。
- 本机 Gradle 依赖缓存初始仅有约 122 MB 的构建插件，直连 Google Maven 出现 SSL 长读阻塞；通过**本地**（`~/.gradle/init.d/aliyun-mirror.gradle`，不入库）切换到阿里云镜像后恢复下载。
- 所有构建/测试命令与真实结果见 `05_EXECUTION_LOG.md` 与最终 `FINAL_REPORT.md`；未执行的验证不会标记为通过。

## 5. 安全边界

- 不触碰 `.github-token`、keystore、`.toolchain`、`local.properties` 内容。
- 不执行 `git push`、tag、Release、PR、合并。
- 不修改 `applicationId` / `namespace` / 包名；不新增账号、云同步、推荐等大功能。
- 所有改动仅涉及源码、资源与文档；不改写用户音乐文件、不删除既有个人数据。

## 6. 收尾同步（最终状态）

> 第 1–5 节为基线审计快照；以下为四轮开发后的最终状态，与 `FINAL_REPORT.md` / `05_EXECUTION_LOG.md` 一致。

| 指标 | 基线 | 最终 |
| --- | --- | --- |
| 主源码 Kotlin 文件 | 373 | 373（未新增文件，均为原地修改） |
| 单元测试 Kotlin 文件 | 244 | **252**（+PlaylistVisibleSongsTest / CarSearchHistoryUiTest / LyricOffsetControlTest / UiPolishTest / UiPolishScreenshotTest / QueueSheetBodyTest / CarEmptyStateTest / QueueAndCarScreenshotTest） |
| 仪器测试 Kotlin 文件 | 5 | **6**（+LxRepoScriptDeviceTest） |
| 单元测试项 | 1946 / 243 类 | **1976 / 251 类**，0 失败 / 0 错误 / 0 跳过（第五轮 +4 队列弹层、+4 车机空态/扫描引导、+4 渲染快照） |
| 主题外硬编码 `Color(0x…)`（源码） | 13（含 SettingsColors、PlayerScreen、OnlineComponents、LyricsPane） | **6**（仅 `SplitProbeView` 5、`BootDiagView` 1，诊断探针，有意保留）；`SettingsColors.contrastTint` 改 `AppVisual.ContrastInkOnLight/OnDark` |
| 未接系统动画缩放的裸 `tween` | 4 处 | **0**（全部经 `motionMs` / `MotionPrefs.ms`） |
| lint | 0 Error / 26 Warning | **0 Error / 29 Warning**（均既有依赖/版本/旧 API 类告警，改动文件无新增） |
| Room schema | v9 / 11 实体 | v9 / 11 实体（未变） |
| 调试 APK | — | 23,623,748 字节（`WindTone-v1.3.77-debug.apk`，第五轮最终构建 2026-12-20 00:09） |

剩余审计项 A1–A7 的落点：
- A1 歌单搜索三路 → 已改（`playlistVisibleSongs` + `LibrarySearch`），7 项单测。
- A2 手机/车机搜索节奏差异 → 保留各自模型，车机补历史 chips / 清空 / 键盘提交 / 状态保全；手机保留 v1.3.76 草稿提交模型并补 saveable + 自动聚焦。
- A3 歌词色值 → 已主题化（`MaterialTheme.colorScheme`）。
- A4 播放页/在线组件/诊断色 → 播放页与在线组件 token 化；诊断探针 6 处保留。
- A5 车机搜索发现性 → 已补历史 / 清空 / 提交语义 / 播放条点击语义；语音入口未新增（车机无语音服务）。
- A6 设置与反馈统一 → 提示统一 `postNotice`、去重二次确认、歌词偏移 ±100ms 细调；其余复核结论见 `05_EXECUTION_LOG.md`。
- A7 文档过时 → README schema / 测试规模已同步；`docs/ai-upgrade/` 全套产出。
