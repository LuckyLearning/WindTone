# 架构地图

## 1. 顶层结构

```
:app（唯一业务模块）
└── com.luckylearning.windtone
    ├── AppContainer.kt          手写依赖容器（无 Hilt/Dagger）
    ├── MusicApp.kt              Application：初始化容器、通知通道、启动动作
    ├── MainActivity.kt          单 Activity + setContent；处理 intent / 权限 / 主题窗口
    ├── data/                    63 项：Room 实体与 DAO、仓库、扫描器、歌词匹配、在线源、设置存储
    │   ├── db/                  MusicDb（schema v9，fallbackToDestructiveMigration）
    │   ├── online/              在线曲库 / 阿里云盘数据层
    │   └── model/               Song 等领域模型
    ├── playback/                72 项：PlaybackEngine、MediaSessionService、音频焦点/续播策略
    ├── lyrics/                  LRC 解析、桌面悬浮歌词、来源
    ├── overlay/                 29 项：悬浮歌词服务、预设、前台应用状态绑定
    ├── state/                   UiState.kt（LibraryUiState / PlayerUiState / UpdateUiState）
    ├── ui/                      100 项：Compose 页面与组件
    │   ├── theme/               DesignTokens / Base(AdaptiveTheme) / Density / FormFactor / Theme / Type
    │   ├── library/             LibraryCore / PlaylistStore / Folder / Report / Selection 等控制器
    │   └── *.kt                 MainScreen、AdaptiveShells、CarLibraryScreen、LibraryHeader、
    │                            LibraryLists、Common、LyricsPane、PlayerScreen、Settings*
    ├── tile/                    快捷设置磁贴
    ├── widget/                  桌面小组件
    └── diag/                    启动/性能诊断
```

## 2. 状态与数据流

```
Room / DataStore-Prefs / MediaStore
        │
        ▼
AppContainer（repository、controller、engine、prefs 单例）
        │
 ├── LibraryCore（_library: MutableStateFlow<LibraryUiState>）── ui/library/*Actions
 ├── PlayerViewModel / PlayerController（PlayerUiState）── PlaybackEngine（Media3）
 ├── SettingsViewModel / SettingsPrefs
 └── UpdateViewModel
        │
        ▼
Compose：MainScreen 收集 StateFlow → AdaptiveShells / 各页面 → 回调到控制器
```

- **单一状态源**：界面只读 `UiState`，写操作经控制器方法更新 `MutableStateFlow`（`_library.update { }`）。
- **计价繁重计算**在 `Dispatchers.Default`（排序、拼音索引、分组过滤），IO 在 `Dispatchers.IO`，主线程只落状态。
- **播放层**：`PlaybackEngine` 封装 `ExoPlayer`，由 `PlaybackService` 托管 MediaSession，界面通过 `PlayerViewModel` 的 `MediaController` 驱动。
- **线程/安全**：`CoroutineSafety.kt`、`PlaybackEngine` 内同步块；`CoverRepository` 有同步缓存。

## 3. 设计系统与形态适配

- `DesignTokens.kt`：`Radius`、`Spacing`、`Motion`、`AppVisual`（玻璃底、语义色、封面渐变）。
- `Theme.kt`：浅/深 `ColorScheme` + `AppShapes`；`AdaptiveTheme.kt`：动态取色 / 主题模式 / 封面取色。
- `FormFactor.kt` / `Density.kt` / `CarMetrics.kt`：`LocalUiFormFactor`、`LocalUiDensity`；`adaptiveDensity().dockReserved = 56.dp`；车机两档 `CarMetrics`（紧凑条件 `height < 760dp || width < 1400dp`）。
- `AdaptiveShells.kt`：`AdaptiveNavRail / AdaptiveNavDrawer / AdaptiveHeader / NowPlayingBar` 按形态委托手机或车机实现；`MainScreen` 只调这些统一入口。
- `PlayerLayoutSpec.kt`：`from(formFactor, density, carMode)` 计算播放页内边距、行高、侧键显示等。

## 4. 数据库与持久化

- `MusicDb`（v9，11 实体）：`SongEntity`、`FolderEntity`、`SongStateEntity`、`PlaylistEntity`、`SubscriptionEntity`、`SubscriptionTrackEntity`、`PlaylistSongEntity`、`QueueSongEntity`、`PlayerStateEntity`、`SearchHistoryEntity`、`ListenLogEntity`。
- 策略：破坏性迁移（不保留历史迁移路径），所有表可由本地媒体重新扫描重建；歌单/覆盖状态/收藏/听歌日志为用户数据，必须保留写入语义。
- 偏好：`SharedPreferences` 封装（排序按视图、格式筛选、主题、歌词字号/偏移、车载模式等）。
- 用户真实音乐文件只读；删除/移动仅通过 SAF 与显式确认路径。

## 5. 契约测试（不得破坏）

`app/src/test/.../ui/LayoutContractTest.kt` 扫描源码文本，强制：

- `CAR_TOUCH_TARGET: Dp = 76.dp`、`dockReserved = 56.dp` 至少两处；
- `MainScreen` 使用 `adaptiveDensity().dockReserved`、`padding(bottom = bottomSafe)`，且不使用 `VerticalDivider(` / `CarHomeScreen(` / `CarViewTabs(`；
- `MainScreen` 经 `AdaptiveNavRail(` / `AdaptiveHeader(` / `NowPlayingBar(` 统一入口；`AdaptiveShells.kt` 委托给 `CarNavRail(` / `CarLibraryHeader(` / `CarPlayerBar(`；
- `val carMode = player.carMode` 与 `requestedOrientation` 存在；车机条不含 `AppIcons.Lyrics`；
- `OverlayStateBinder.kt` 订阅 `ForegroundAppState.currentPkg`，含 `debounce(foregroundStableMs)` 与 `combine(visuals, stableForegroundPkg, PanoState.open)`；
- 不声明无障碍服务；读取 `sys.byd.pano` 与 `/system/bin/getprop`。

其他契约：`CarMetricsTest`、`CarNavRailTest`、`SortOrderPrefsTest`、`LibraryHeaderV1376UiTest` 等 244 个测试文件。

## 6. 已知架构债（不在本轮大改范围）

- `PlayerScreen.kt`、`PlaybackEngine.kt`、`MainScreen.kt`、`LibraryLists.kt` 巨型文件：拆分会触碰大量契约与 UI 测试，本轮优先行为与视觉正确性，不做高风险大拆分。
- CI 仅 `workflow_dispatch`；无 Baseline Profile：属既有规划，不在本轮范围。
