# 执行日志（WindTone 2.0 AI 自主开发）

> 按时间顺序记录实际执行的操作、命令与结果。凡未执行或未验证项均如实标注。

## H0 安全基线

- 确认仓库为 `main` @ `3c8c9bfa`（与 `origin/main` 同点），工作区干净。
- 不执行 stash / reset / checkout / clean；不读取或展示 `.github-token`、`keystore.properties`、`.toolchain`、`local.properties` 内容。
- 确认 `docs/` 未被 `.gitignore` 忽略（`git check-ignore` 返回未忽略），`docs/ai-upgrade/` 可入库。
- 未执行 `git push`、tag、PR、Release、合并。

## 环境阻塞与处理

- 首次 `./gradlew :app:compileDebugKotlin` 长时间无输出：`jstack` 显示 daemon 停在依赖下载 `DownloadAction.execute → SSLTransport.decode → timedRead`；本机 `~/.gradle/caches/modules-2` 初始仅约 122 MB。
- 经 `curl` 验证 `dl.google.com`、`repo1.maven.org` 直连可用但 **Gradle JVM 下载路径持续阻塞**；改用**本机** `~/.gradle/init.d/aliyun-mirror.gradle`（仓库外、不入库）把依赖仓库指向阿里云镜像后下载恢复正常（122 MB → 190 MB+），随后 `:app:compileDebugKotlin` 成功。仓库内 `settings.gradle.kts` 未改动。

## H1 基线构建与测试

| 命令 | 结果 | 备注 |
| --- | --- | --- |
| `./gradlew :app:compileDebugKotlin --console=plain` | **BUILD SUCCESSFUL**（3m 39s，16 tasks） | 首次使用镜像加速完成依赖下载；仅编译告警（`LxRuntime.kt:576 Cond is always true` 等） |
| `./gradlew :app:testDebugUnitTest --console=plain` | **BUILD SUCCESSFUL**（3m 12s，30 tasks） | 243 个测试类 XML / **1946** 项用例，0 失败 / 0 错误 / 0 跳过 |
| `./gradlew :app:assembleDebug` | 改动后最终验证（见 FINAL_REPORT） | |
| `./gradlew :app:lintDebug` | 改动后最终验证（见 FINAL_REPORT） | |

## 审计产出

- 已创建 `docs/ai-upgrade/00_AUDIT_SUMMARY.md`、`01_FEATURE_MATRIX.md`、`02_UI_GAP_ANALYSIS.md`、`03_ARCHITECTURE_MAP.md`、`04_RISK_REGISTER.md`、`05_EXECUTION_LOG.md`（本文件）。
- 最终报告将在收尾时写入 `docs/ai-upgrade/FINAL_REPORT.md`。

## H2–H6 开发记录

### 1. 歌单详情搜索口径统一（`LibraryLists.kt`）
- 现象：`PlaylistDetail` 的 `visible` 只用 `contains(title/artist/album)`，拼音全拼 / 首字母在歌单内搜不到，与主列表 `LibrarySearch`（文本 + 全拼 + 首字母三路）不一致。
- 处理：抽出 internal 纯函数 `playlistVisibleSongs(songs, query, sort, addedAt)`，搜索改走 `LibrarySearch.search`，排序（手动 / 添加时间 / 歌手）逻辑保持不变；`PlaylistSort` 改为 internal。
- 可测性：新增 `app/src/test/.../ui/PlaylistVisibleSongsTest.kt`（7 项：空查询保序、全拼命中、首字母命中、文本命中、添加时间倒序、歌手+标题排序、过滤叠加排序）。
- 无障碍：歌单搜索框前导/清空图标补 `cd_search` / 新增 `cd_clear_search` 描述；`query` 改 `rememberSaveable(info.id)`。

### 2. 歌词高亮色收敛到主题 token（`LyricsPane.kt` + `DesignTokens.kt`）
- 现象：`LyricLineItem` 以 `phonePlayer` 二选一硬编码 `Color.White` / `Color(0xE62C2C2E)`，与主题体系脱节。
- 处理：改从 `MaterialTheme.colorScheme` 派生（手机 `onSurface` / `surfaceContainerHigh` 0.90，车机 `primary` / `primary` 10%）；圆角用 `Radius.m` 取代裸 `16.dp`。视觉等值替换（`PhonePlayerColors.onSurface=#F5F5F7`、`surfaceContainerHigh=#2C2C2E`）。

### 3. 播放页与在线组件硬编码颜色收敛（`PlayerScreen.kt`、`OnlineComponents.kt`）
- `AppVisual.Player` 新增 `BackdropStops` / `VinylDisc` / `VinylSpindle`；`AppVisual.StatusOk` 取代在线源状态点内联绿 `0xFF34C759`。

### 4. 车机搜索补齐历史与键盘提交（`CarLibraryScreen.kt`、`AdaptiveShells.kt`）
- 车机保持「输入即时过滤」；新增 `onClearSearchHistory` 回调（经 `AdaptiveHeader` 透传 `lib::clearSearchHistory`）。
- 搜索态改 `Column`：TextField（IME Search 提交记录历史）+ 历史词大触控 chip（56dp 高，点击回填并过滤/记录）+ 清空历史按钮（56dp）。
- `searchMode` / `input` 改 `rememberSaveable`，配置变更不丢。
- 车机播放条封面与歌名点击补 `onClickLabel`（`los_cd_open_player`）。

### 5. 手机顶栏搜索态保全与自动聚焦（`LibraryHeader.kt`）
- `searchMode` / `searchDraft` 改 `rememberSaveable`；打开搜索态 `LaunchedEffect` 请求焦点（`runCatching` 兜底）。
- 保留 v1.3.76 已发布并测试锁定的「草稿提交 + 结果 chip」模型（`LibraryHeaderV1376UiTest` 继续通过），不改变手机与车机各自的既定搜索节奏。

### 6. 其他无障碍补全（`DownloadManagerPage.kt`、`OnlineTrackDetail.kt`）
- 两个清空搜索 IconButton（关闭图标）补 `contentDescription = R.string.cd_clear_search`。

### 逐次验证（开发中）
- `./gradlew :app:compileDebugKotlin` → BUILD SUCCESSFUL（48s）。
- `./gradlew :app:testDebugUnitTest --tests "*CarSearchHistoryUiTest" --tests "*PlaylistVisibleSongsTest" --tests "*LayoutContractTest" --tests "*CarNavRailTest" --tests "*LibraryHeaderV1376UiTest" --tests "*LibraryUiFixTest" --tests "*CarMetricsTest"` → BUILD SUCCESSFUL（1 次失败后修正测试顺序：先点清空历史再点历史词，重跑通过）。
- 全量回归（最终源码状态）：`./gradlew :app:compileDebugKotlin :app:compileDebugUnitTestKotlin :app:testDebugUnitTest --console=plain` → **BUILD SUCCESSFUL**（2m 7s）；245 类 / **1955** 项，0 失败 / 0 错误 / 0 跳过（基线 1946 + 新增 9）。
- `./gradlew :app:assembleDebug --console=plain` → **BUILD SUCCESSFUL**（51s）；APK：`app/build/outputs/apk/debug/WindTone-v1.3.77-debug.apk`，23,349,078 字节。
- `./gradlew :app:lintDebug --console=plain` → **BUILD SUCCESSFUL**（3m 37s）；0 Error / 0 Fatal，26 Warning（依赖版本 17、StaticFieldLeak 3、AGP 版本 2、VectorPath 2、OldTargetApi 1、ObsoleteSdkInt 1，均既有）。
- 详细内容与页面矩阵见 `FINAL_REPORT.md`。

## 第二轮收尾（H6 易用性 + 全量回归）

> 触发：用户确认调试包可用、明确「真机验证不用管，必要时用虚拟机自验、继续干该干的」，随后要求「把所有事情自己干完」。仍遵守 A3 红线：不 push / tag / PR / Release / commit。

### 7. 一次性提示统一到全局 Snackbar（`LibraryLists.kt`、`LibraryHeader.kt`）
- `PlaylistDetail` 的 5 处 `Toast.makeText`（导出成功/失败、整单下载的本地曲/不可用/跳过）改走 `postNotice(...)`，与库内其它操作共用 MainScreen 顶部 Snackbar。
- 手机顶栏语音听写在无识别服务时的兜底提示改为 `postNotice(voiceFallback)`，并移除只为 Toast 保留的 `LocalContext` 读取。
- 其余 Toast 保留在无 SnackbarHost 的场景：`PlaybackService`（服务）、`BootDiagView`（独立页面）、`AliyunPanDialogs`（外部跳转缺失提示）。

### 8. 歌单去重加二次确认（`LibraryLists.kt` + `strings.xml`）
- `PlaylistActionsMenu` 的「移除重复歌曲」由立即执行改为先弹 `AppDialog` 确认（标题复用 `pl_remove_duplicates`，正文 `pl_dedupe_confirm_body`，确认 `pl_dedupe_confirm_action`），确认后才调 `lib.dedupePlaylist(info.id)`。
- 动因：去重不可撤销且会立即摘掉歌单内多首关联，与「删除列表」同样属于应确认的破坏性操作。

### 9. 歌词偏移调节更好用（`SheetsPlayback.kt` + 新增测试）
- `LyricOffsetControl` 由单排 `-0.5s / +0.5s / 重置` 改为两排：上排标题 + 当前值 + 重置；下排 `-0.5s  -0.1s`（左）与 `+0.1s  +0.5s`（右）。
- 解决 100~300ms 级误差只能靠长按歌词行「对表」的问题，且不用隐藏长按手势（避免不可发现与测试不稳定）；`LyricOffsetControl` 改 `internal` 以便直接挂载测试。
- 新增 `app/src/test/.../ui/LyricOffsetControlTest.kt`（2 项）：
  - 粗调与细调按钮各自回调 -500 / -100 / +100 / +500 ms。
  - 偏移为 0 时「重置」禁用；非 0 时显示「当前 120 ms」并可点击触发重置。
- 验证：`./gradlew :app:testDebugUnitTest --tests "*LyricOffsetControlTest" --tests "*LayoutContractTest" --tests "*CarSearchHistoryUiTest" --tests "*LibraryHeaderV1376UiTest"` → BUILD SUCCESSFUL（2 项新增用例通过）。

### H6 其余项复核结论（未改代码）
- 歌单入口：抽屉「我的」`LxSection.MINE` 即本地歌单/收藏/最近/下载的家（本轮搜索修复后可达性正常）。
- 队列操作：播放页布局 `layoutSpec.queueInControls` 与车机侧栏均有队列键，`QueueSheet` 支持跳转/移除/移动/存为歌单/清空（清空已有二次确认）。
- 设置项：`SettingsPages` 六卡与子页未发现重复或矛盾开关；音效按输出设备自动挂档说明见 `SettingsPages:411`；危险操作（清空统计/收藏/播放记录等）已有确认。
- 真机验证：按用户指示不再作为本轮阻塞项；本机仍无设备/AVD/系统镜像，未新增真机结论。

### 第二轮最终回归
- `./gradlew :app:compileDebugKotlin :app:compileDebugUnitTestKotlin :app:testDebugUnitTest --console=plain` → **BUILD SUCCESSFUL**；246 类 / **1957** 项，0 失败 / 0 错误 / 0 跳过（较基线 +11）。
- `./gradlew :app:assembleDebug --console=plain` → **BUILD SUCCESSFUL**；APK 25,827,684 字节（22:50 构建）。
- `./gradlew :app:lintDebug --console=plain` → **BUILD SUCCESSFUL**；0 Error / 29 Warning（`GradleDependency` 20、`StaticFieldLeak` 3、`AndroidGradlePluginVersion` 2、`VectorPath` 2、`OldTargetApi` 1、`ObsoleteSdkInt` 1，均既有）。
- 真机实测（第三轮）见下。

## 第三轮：真机实测（用户提供设备 + pdone/lx-music-source 音源仓库）

> 设备：小米平板 `23043RP34C`（pipa），Android 14 / SDK 34，1800×2880 400dpi，MIUI；已装调试包 `com.luckylearning.windtone.debug`（v1.3.77，与旧版 `com.luckylearning.windtone` v1.2.58 包名/签名不同，互不覆盖）。
> 说明：`connectedDebugAndroidTest` 在 MIUI 上会因测试 APK 安装弹窗失败，改用 `assembleDebugAndroidTest` + `adb install -r` + `am instrument` 直接执行。

### 10. 新增真机仪器测试 `LxRepoScriptDeviceTest`（2 项，真实网络）
- 覆盖「从 `github.com/pdone/lx-music-source` 下载脚本 → 写入 `LxScriptStore` → `LxSourceManager.reload` 注册 → 内置搜索 → `OnlineResolver.resolve` 取直链 → Range 请求验证返回音频字节」，测试前后备份并还原设备上的脚本清单。
- **实测结果（OK (2 tests)，49.8s）**：
  - 下载入口：`raw.githubusercontent.com` 在设备网络不可达；`gh-proxy.org` 镜像可用（README 给出的镜像地址），脚本大小 10,826–639,507 字节。
  - 5 份仓库脚本（fish / changqing / xinghai / yuningxi / hyw）全部在 QuickJS 真机环境加载成功，均注册 kw/kg/tx/wy/mg。
  - 取链并实际下载 64KB：**fish**（`fish_music 1.9.0`，kw 320k，HTTP 206 audio/mpeg）、**xinghai**（星海音乐源，kw 320k，HTTP 206）、**yuningxi**（lx-玉宁熙-Pro，kw 320k，HTTP 206）可播。
  - **changqing**（长青SVIP音源 1.3.0）：加载、注册、取链全部成功（返回 `http://yinyue.haitangw.net/kw/kw.php?...`），但该上游服务对所有档位返回 **HTTP 522（Cloudflare/TencentEdgeOne 源站超时）**；在同一时刻用 PC 直接请求同样 522 → 为第三方上游故障，不是 App 缺陷。
  - **hyw**：加载成功（注册 5 平台），取链未得到可播直链（上游同样不可用）。
- 既有 4 个设备测试类复跑：`KugouCoverDeviceTest`(4) + `LxScriptLoadDeviceTest`(1) + `LibraryLocalCountDeviceTest`(1) + `OnlineSonglistsDeviceTest`(6) → **OK (12 tests)**，19.4s（真实网络五平台歌单链路全部通过）。
- `MainActivityLaunchTest`（1 项）：设备解锁时单独运行 **OK (1 test)，18.0s**；当设备息屏自动上锁后（`mDreamingLockscreen=true`），`ActivityScenario.launch` 会一直等待 RESUMED（系统日志 `Abort background activity starts` / `TOP_SLEEPING`），导致整套测试挂住。
  - 修复（仅测试代码）：测试 Intent 增加 `SHOW_WHEN_LOCKED`（`0x00080000`，compileSdk 35 Kotlin 存根已隐藏该常量）+ 60 秒上限；超时后 `Assume` 跳过并输出「设备锁屏中=true，请点亮解锁后重跑」。
  - 锁屏状态下实跑验证：60.0s 后 `AssumptionViolatedException（设备锁屏中=true）`，instrumentation 正常结束 `OK (1 test)`，不再挂死。
- 设备显示设置临时调整（保持唤醒/息屏时间）已还原为原值 `30000ms`。

## 第四轮：UI 全面打磨（用户指示「对文档里的 UI 部分全面开发」）

### 11. 列表「当前播放」动效标识（`Common.kt` `SongRow` + `NowPlayingBars`）
- `SongRow` 原 `isPlaying` 参数完全未使用，当前曲仅靠文字变色加粗。新增 3 根 2.5dp×12dp 短柱：播放中按 620/780/900ms 错峰伸缩，暂停冻结为静态高低柱；动画值只在 `graphicsLayer` 读取（不逐帧重组）；`loopMs` 跟随系统动画缩放；`semantics` 描述「正在播放 / 已暂停」。

### 12. 空态一键清除（`LibraryLists.kt`、`MainScreen.kt`、`strings.xml`）
- `SongsList` / `GroupListView` / `PlaylistDetail`：搜索无结果显示「清除搜索」主按钮（回调 `lib.setQuery("")` / 清空歌单本地 `query`）；格式筛选为空中结果给「清除格式筛选」（`lib.setFormatFilter(LibraryFormatFilter.NONE)`）。
- `GroupListView` 搜索无结果改用与歌曲列表一致的「没有匹配的结果」文案，不再显示误导性的「暂无分组」。
- 新增字符串：`cd_now_playing_indicator`、`lib_lists_action_clear_search`、`lib_lists_action_clear_format`。

### 13. 车机无歌词态主按钮（`LyricsPane.kt`）
- `NoLyricsHint` 接收 `carMode`：车机档标题/正文升档，`搜索歌词` 由小号 `TextButton` 换为 `Button`（`heightIn(min = CAR_TOUCH_TARGET)`=76dp、`widthIn(min = 240.dp)`）；手机档保持文字按钮。

### 14. 设计系统收尾（`DesignTokens.kt`、`SettingsColors.kt` 及动效接线）
- 新增 `AppVisual.ContrastInkOnLight/OnDark`，`SettingsColors.contrastTint` 不再内联 `Color(0x…)` / `Color.White`；主题外仅剩 6 处诊断探针色（`SplitProbeView` 5、`BootDiagView` 1，有意保留）。
- `PlayerScreen.kt` 模式提示 `tween(180)` → `motionMs(AppVisual.Motion.FastMs)`；`OverlayGroupRows.kt` 箭头、`OnlineSheetPanes.kt` chevron 改 `motionMs(...)`；`OnlineComponents.kt` `AnimatedVisibility` 改 `MotionPrefs.ms(...)`。

### 15. 新增 UI 测试（Robolectric + Compose）
- `app/src/test/.../ui/UiPolishTest.kt`（6 项）：正在播放/已暂停/非当前曲三种标识；分组视图搜索无结果「清除搜索」回调；格式筛选无结果「清除格式筛选」回调；无歌词面板手机/车机档「搜索歌词」入口。
- `app/src/test/.../ui/UiPolishScreenshotTest.kt`（1 项）：渲染白天/黑夜快照 `app/build/screenshots/ui-polish/ui-polish-{light,dark}.png`，已人工核对：正在播放为红色跳动柱、暂停为灰色静态柱、无结果空态为唱片插画 + 「清除搜索」主按钮。

### 第四轮验证
- `./gradlew :app:compileDebugKotlin :app:compileDebugUnitTestKotlin :app:assembleDebug :app:assembleDebugAndroidTest --console=plain` → **BUILD SUCCESSFUL**（13s）。
- `./gradlew :app:testDebugUnitTest --console=plain` → **BUILD SUCCESSFUL**（1m 47s）；**248 类 / 1964 项**，0 失败 / 0 错误 / 0 跳过。
- `./gradlew :app:lintDebug --console=plain` → **BUILD SUCCESSFUL**（1m 55s）；**0 Error / 29 Warning**（`GradleDependency` 20、`StaticFieldLeak` 3、`AndroidGradlePluginVersion` 2、`VectorPath` 2、`OldTargetApi` 1、`ObsoleteSdkInt` 1，均既有；改动文件无新增告警）。
- 最终 APK：`app/build/outputs/apk/debug/WindTone-v1.3.77-debug.apk`，23,623,560 字节（23:45 构建）。


## 第五轮：队列弹层与车机大触控空态（按文档 E2/E4/F2 再开发）

### 16. 队列弹层空态与当前曲标识（`SheetsPlayback.kt`、`Common.kt`、`MainScreen.kt`、`strings.xml`）
- 抽出 `internal fun QueueSheetBody(...)`（不含 `ModalBottomSheet` 外壳），`QueueSheet` 仅负责包 `AppSheet` 并注入 `QueueSnapshotsSection()`；副作用依赖可留空，便于 Robolectric 直接挂载。
- **空队列**不再是一片空白：`QueueEmptyHint()` 显示圆形图标 + 「播放队列是空的」+ 「从曲库点一首歌开始播放，队列会显示在这里。也可以在上方的队列快照里恢复之前存下的队列。」（新字符串 `queue_empty_body`，标题复用 `qm_queue_empty`）；清空 / 存为列表 / 打乱顺序保持禁用，快照区仍可用。
- 当前曲行首由 `▶` 字符换成与歌曲行共享的 `NowPlayingBars(isPlaying)`（`Common.kt` 改 `internal`）：播放时三柱跳动、暂停冻结为静态柱并切到 `onSurfaceVariant`；非当前曲序号改为 `onSurfaceVariant`。`QueueSheet` 新增 `isPlaying` 参数，`MainScreen` 传 `player.isPlaying`。

### 17. 车机空态 / 首次扫描引导大触控（`Common.kt`、`LibraryEmptyCta.kt`、`LibraryLists.kt`、`LibraryHeader.kt`、`MainScreen.kt`）
- `EmptyHint` / `LibraryEmptyHint` 新增 `carMode`：车机档标题 `titleLarge`、正文 `bodyMedium`（行高 24sp），主/次按钮 `heightIn(min = CAR_TOUCH_TARGET)`=76dp、`widthIn(min = 240.dp)`、文字 `titleMedium`；手机档尺寸不变。
- `SongsList` / `GroupListView` 所有空态调用点（空库、格式筛选为空、搜索无结果、无分组）透传 `carMode`。
- `ScanSetupView` 新增 `carMode`：标题 `titleLarge`、说明 `bodyMedium`、主/次按钮 76dp 高并 `widthIn(max = 420.dp)`（车机横屏不再把按钮拉满整屏）；扫描中状态字号同步升档。

### 18. 新增测试
- `app/src/test/.../ui/QueueSheetBodyTest.kt`（4 项）：空队列显示引导且三个操作禁用；当前曲「正在播放 → 已暂停」切换 + 非当前曲序号 + 点击行回调下标；清空队列二次确认；下移 / 移除回调下标。
- `app/src/test/.../ui/CarEmptyStateTest.kt`（4 项，1024×600 mdpi）：车机无结果态主按钮 ≥76dp×240dp 可点击；车机空库引导主/次按钮均满足大触控；车机首次扫描引导两个按钮 ≥76dp×240dp；手机空态保持原样渲染。
- `app/src/test/.../ui/QueueAndCarScreenshotTest.kt`（4 项，渲染快照到 `app/build/screenshots/ui-round5/`）：队列空态白天/黑夜、队列有当前曲白天/黑夜、车机扫描引导、车机空库引导；已人工查看 6 张 PNG：空态引导居中可读、当前曲为红色三柱、禁用按钮为弱化色、车机 76dp 按钮宽 420dp 居中不溢出。

### 第五轮验证
- `./gradlew :app:compileDebugKotlin :app:compileDebugUnitTestKotlin :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest --console=plain` → **BUILD SUCCESSFUL**（2m 11s）；**251 类 / 1976 项**，0 失败 / 0 错误 / 0 跳过（较第四轮 +3 类 / +12 项）。
- `./gradlew :app:lintDebug --console=plain` → **BUILD SUCCESSFUL**（2m 6s）；**0 Error / 29 Warning**（与第四轮同一组既有告警，改动文件无新增）。注：收尾时删除的本地镜像 init 脚本为运行 lint 临时重建，跑完已再次删除。
- 最终 APK：`app/build/outputs/apk/debug/WindTone-v1.3.77-debug.apk`，**23,623,748 字节**（2026-12-20 00:09 构建）。
