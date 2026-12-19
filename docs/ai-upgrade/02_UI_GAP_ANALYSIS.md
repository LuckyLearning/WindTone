# UI / UX 差距分析（收尾版）

> 对照：`docs/ui/ui.css`、`docs/ui/README.md`（88 屏：手机 78 / 车机 16）与当前 Compose 实现（v1.3.77 + 本轮 UI 打磨）。
> 状态口径：**已改（v2）**＝本轮/前两轮有实际改动并经测试；**已符合**＝审计后确认无需改动；**有意保留**＝有意不收敛并写明理由。

## 1. 设计系统（token 与 Compose Theme）

| 项 | 设计稿 / token | 代码现状 | 结论 |
| --- | --- | --- | --- |
| 品牌色 | `--accent: #FA2D48` | `AccentPink = Color(0xFFFA2D48)` | 一致 |
| 圆角 / 阴影 / 玻璃 | `--r-*` / `--glass-*` / `--shadow-*` | `Radius`→`AppShapes`、`AppVisual.glassBg/glassBorder/windShadow` | 一致 |
| 字体层级 | `--font-*` / `Type.kt` | `Type.kt` + 车机 `CarMetrics` / `Density` 独立档 | 基本一致（形态差异有意） |
| 硬编码颜色 | 仅 token 层 | 主题外 `Color(0x…)` 仅剩 6 处：`SplitProbeView.kt`(5) 与 `BootDiagView.kt`(1) | **有意保留**：诊断探针色（黄/品红/绿/暗紫）按设计“故意不跟主题走”，用于区分「没画/画黑」；UI 色板已 0 处硬编码 |
| 对比前景色 | 按底色亮度选黑白 | `SettingsColors.contrastTint` 改用 `AppVisual.ContrastInkOnLight/OnDark`（原 `Color(0xFF1B1B1B)`/`Color.White`） | 已改（v2） |
| 动效时长 / 减弱动画 | `--dur-1/2/3` + `prefers-reduced-motion` | `MotionPrefs` / `motionMs` / `loopMs` 统一；本轮把剩余 4 处裸 `tween(...)`（`PlayerScreen:810`、`OverlayGroupRows:65`、`OnlineSheetPanes:1885`、`OnlineComponents:76-79`）全部接入缩放 | 已改（v2） |
| 动态主题 | 跟随封面取色 | `AdaptiveTheme.kt` + `PlayerThemeGate` | 一致 |
| 歌词高亮 | 主题派生 | `LyricsPane.LyricLineItem` 改由 `MaterialTheme.colorScheme` 派生（手机固定深色主题 / 车机跟随主题） | 已改（v2） |
| 系统栏 | 主题切换不错乱 | `Theme.kt` 统一设置状态栏/导航栏 + `isAppearanceLight*`；播放页单独黑底 | 已符合 |

## 2. 手机端各页面

| 页面 | 状态 | 说明 |
| --- | --- | --- |
| 主界面 + 音乐库 | 已改（v2） | 搜索态 `rememberSaveable` + 自动聚焦；歌曲行新增「当前播放」三柱动效标识（正在播放跳动 / 暂停冻结为静态柱 / `graphicsLayer` 延迟读值不逐帧重组，`contentDescription` 随状态切换「正在播放 / 已暂停」） |
| 空态 / 无结果 | 已改（v2） | 歌曲列表、分组视图、歌单详情：搜索无结果 / 格式筛选为空时给出**一键清除**主按钮（`清除搜索` / `清除格式筛选`）；分组视图在搜索无结果时不再显示误导性的「暂无分组」 |
| 搜索 | 已符合（有意差异） | 手机保持 v1.3.76 已发布并被 `LibraryHeaderV1376UiTest` 锁定的「草稿提交 + 结果 chip」；车机为实时过滤 + 历史 chips；如需统一需单独立项改交互与测试 |
| 专辑 / 艺人 / 文件夹浏览 | 已符合 | `GroupListView` 卡片 + 细节沿用；空态已补一键清除 |
| 歌单列表 / 详情 | 已改（v2） | 搜索走 `LibrarySearch` 拼音三路；排序只读投影；去重加二次确认；空结果补清除搜索；Toast 统一为 Snackbar |
| 迷你播放器 | 已符合 | 玻璃卡片 + 可拖进度 + 左右滑切歌；既有测试覆盖 |
| 播放页 | 已改（v2） | 深色硬编码色收进 `AppVisual.Player.*`；`modeHint` 动效接入系统动画缩放；三页横滑 / 沉浸态 / 返回手势未改 |
| 歌词 | 已改（v2） | 高亮主题化；偏移控件新增 ±0.1s 细调（两排布局）；无歌词态保留「搜索歌词」入口 |
| 队列 / 操作弹层 | 已改（v3） | `QueueSheetBody` 抽出可测：**空队列**给出图标 + 「播放队列是空的」+ 下一步说明（清空 / 存为列表 / 打乱保持禁用，快照区可恢复）；当前曲行由 `▶` 字符换成与歌曲行共享的 `NowPlayingBars`（播放跳动 / 暂停冻结，带无障碍语义）；其余 `SongActionsSheet` / `PlayerOptionsSheet` / `SleepSheet` / `EqSheet` 已符合 |
| 设置 | 已符合 | 六卡分类 + 主页即时搜索（`SettingsSearchCatalog` / `SettingsSearch` 已接线）+ 子页下钻动效跟随动画缩放；危险操作二次确认复核通过 |
| 数据维护 / 诊断 | 已符合（有意保留） | 破坏性操作确认文案与反馈已复核；诊断探针色为有意保留 |

## 3. 车机端各页面

| 页面 | 状态 | 说明 |
| --- | --- | --- |
| 车机首页 / 音乐库 | 已改（v3） | 左导航（188/300dp）+ 内容区 + `CarPlayerBar`；搜索实时过滤 + 历史 chips（56dp 高）+ 清空历史 + IME 提交；空库 / 无结果 / 首次扫描引导复用共享组件并启用 `carMode`：标题 `titleLarge`、正文 `bodyMedium`、主/次按钮 ≥76dp 高 × 240dp 宽（扫描引导限宽 420dp） |
| 车机播放页 | 已改（v2） | 歌词高亮随主题（浅/深/动态）取色；**无歌词态**：小号 `TextButton` 换为 ≥`CAR_TOUCH_TARGET`(76dp) 高、≥240dp 宽的实心主按钮，标题/正文升档（此前行驶中按不准） |
| 车机导航壳 / Dock 安全区 | 已符合 | `AdaptiveShells` 统一入口；`dockReserved = 56.dp`、`CAR_TOUCH_TARGET = 76.dp` 均保持（`LayoutContractTest` 通过） |
| 车机设置 | 已符合 | 复用手机设置 + 加宽 ≤1100dp + 左下常驻「播放页」 |
| 车机悬浮歌词 | 已符合 | `LyricOverlayService`，3 套预设；FR-08 不做 |

## 4. 无障碍与文案

- 新增 `cd_now_playing_indicator`（正在播放）/ `lib_lists_action_clear_search`（清除搜索）/ `lib_lists_action_clear_format`（清除格式筛选）；暂停态复用既有 `tile_paused`（已暂停）。
- 新增的播放标识挂 `semantics { contentDescription = … }` 并随播放态切换；空态清除按钮为带文字的主按钮，非纯图标。
- Compose 正文硬编码中文仍为 0；`LinearProgressIndicator`/装饰图标 `contentDescription = null` 维持既有口径。
- 对比度：播放标识暂停态用 `colorScheme.onSurfaceVariant`（随主题取色，不在 token 写死灰）；空态按钮用主题 `Button`。Robolectric 渲染快照 `app/build/screenshots/ui-polish/ui-polish-{light,dark}.png` 已人工核对可读性。

## 5. 后续可选项（未纳入本轮）

1. 手机/车机搜索节奏统一（改 `LibraryHeaderV1376UiTest` 与 chip 显隐，需产品拍板）。
2. `SettingsSearchCatalog` 增补更多低频子项条目（当前覆盖六卡 + 30 条主要设置项）。
3. `docs/ui/UI清单.md` 中「车机阿里云盘未登录态」细稿。
4. 按 `docs/ui/README.md` 硬约定「UI 改动先改效果图」：本轮队列空态与车机空态/扫描引导的 Compose 改动尚未回写 `docs/ui/03-sheets.html` / `01-main.html` 新增屏；未改设计稿是刻意的（避免大段手写 HTML 失真），后续补细稿时一并对齐。
