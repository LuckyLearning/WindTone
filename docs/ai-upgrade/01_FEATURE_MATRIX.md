# 功能矩阵（审计基线 v1.3.77）

> 图例：✅ 已实现且本轮验证可用 / ◐ 部分实现或存在体验缺口 / ⏳ 待本轮改造 / ✖ 明确不做或被否决。

## 1. 曲库与浏览

| 能力 | 手机 | 车机 | 状态 | 备注 |
| --- | --- | --- | --- | --- |
| 本地歌曲列表 | ✅ | ✅ | 已改（v2） | `SongsList`，分页窗口 `SONG_PAGE_SIZE=200`，长按多选；当前播放项带三柱动效标识（暂停冻结，随系统动画缩放） |
| 空态 / 无结果引导 | ✅ | ✅ | 已改（v3） | 歌曲 / 分组 / 歌单详情：搜索或格式筛选无结果时显示「清除搜索 / 清除格式筛选」一键出口；分组视图不再把搜索无结果误报为「暂无分组」；车机档 `EmptyHint` / `LibraryEmptyHint` 标题升 `titleLarge`、主/次按钮 ≥76dp 高 × 240dp 宽（手机档不变） |
| 专辑 / 歌手 / 合辑艺人 / 流派 / 年代 / 文件夹 / 歌单视图 | ✅ | ✅ | 已有 | `LibraryViews` + `GroupListView`；车机复用同一导航壳 |
| 字母快速索引 | ✅ | ✖ | 已有 | 车机 `!carMode` 时不绘制（`LibraryLists.kt`） |
| 格式筛选（无损 / 有损 / 其他） | ✅ | ✅ | 已有 | `LibraryFormatFilter` |
| 排序（标题/歌手/专辑/时长/添加时间/播放次数…） | ✅ | ✅ | 已有 | `SortOrder` + `reversed`；`SortOrderPrefsTest` 覆盖 |
| 搜索 | ✅ | ✅ | 已改（v2） | 手机：草稿提交 + 结果 chip（v1.3.76 测试锁定）+ 状态跨配置保留 + 自动聚焦；车机：实时过滤 + 历史 chips / 清空 / IME 提交 + `rememberSaveable`；歌单详情搜索走 `LibrarySearch` 拼音三路 |
| 拼音全拼 / 首字母匹配 | ✅ | ✅ | 已有 | `LibrarySearch` + `PinyinIndex` |
| 搜索历史 | ✅ | ✅ | 已改（v2） | 车机 `CarLibraryHeader` 新增历史 chips（56dp 触控目标）与清空按钮，共用同一份 `searchHistory` |
| 语音听写搜索 | ✅ | ✖ | 已有（手机） | `RecognizerIntent`，无服务时聚焦输入框并经统一 Snackbar 提示 `lib_voice_unavailable` |
| 扫描范围选择 / 全量扫描进度 | ✅ | ✅ | 已改（v3） | `ScanScopeSheet`、`ScanningState`；首次进入 `ScanSetupView` 车机档标题/说明升档、主/次按钮 76dp 高且限宽 420dp（不再横跨整块车机屏） |
| 文件夹移除 / 排除 | ✅ | ✅ | 已有 | 移除扫描结果弹窗 |
| 曲库统计 / 格式容量 | ✅ | — | 已有 | `LibraryStatsScreen` |

## 2. 播放

| 能力 | 手机 | 车机 | 状态 | 备注 |
| --- | --- | --- | --- | --- |
| 播放 / 暂停 / 上一首 / 下一首 / 拖动进度 | ✅ | ✅ | 已有 | Media3 `MediaController` + `PlaybackEngine` |
| 迷你 / 底部播放条 | ✅ | ✅ | 已有 | 手机 `MiniPlayer`（46dp 封面 + 手势）；车机 `CarPlayerBar`（80dp 封面 + 88dp 主按钮） |
| 播放页（封面 / 歌词 / 信息三页横滑） | ✅ | ✅ | 已有 | `PlayerScreen` + `PlayerSwipe` |
| 沉浸态（歌词态 5 秒无操作） | ✅ | ✅ | 已有 | 车机 `CAR_IMMERSIVE_DELAY_MS`；返回键先复位 `keepAwake` |
| 歌词（LRC / 内嵌 / 纯文本 / 无歌词） | ✅ | ✅ | 已改（v2） | 高亮色改由主题色板派生（浅/深/动态主题一致）；无歌词态含 `lyrics_search` 入口（车机档升为 ≥76dp 主按钮） |
| 歌词偏移 / 字号 | ✅ | ✅ | 已改（v2） | 播放设置弹层偏移新增 ±0.1s 细调（±0.5s 粗调保留）；`LyricOffsetControlTest` 覆盖 |
| 悬浮歌词（桌面 / 车机） | ✅ | ✅ | 已有 | `LyricOverlayService` + 预设池（车内 3 套） |
| 均衡器与音效 | ✅ | ✅ | 已有 | `EqSheet`，需先开始播放 |
| 睡眠定时 / 播放设置 | ✅ | ✅ | 已有 | `SleepSheet`、`PlayerOptionsSheet` |
| 播放模式（顺序/单曲/随机） | ✅ | ✅ | 已有 | 模式提示 `modeHint` |
| 队列 / 加入下一首 / 全部入队 | ✅ | ✅ | 已改（v3） | `QueueSheet` + `SongActionsSheet`；队列弹层空队列给出引导（不再留白，快照区仍可恢复），当前曲沿用共享「三柱」播放标识（正在播放跳动 / 暂停冻结），清空仍需二次确认 |
| 音频焦点 / 自动续播 | ✅ | ✅ | 已有 | 标准焦点事件驱动；`AutoResume`、`AudioFocusPolicy` |
| 车载模式开关 | ✅ | ✅ | 已有 | 设置 → 外观 → 车载模式；`player.carMode` |

## 3. 歌单与数据维护

| 能力 | 状态 | 备注 |
| --- | --- | --- |
| 歌单新建 / 重命名 / 删除 / 置顶 | ✅ | `PlaylistManageDialogs` |
| 歌单导入（M3U）/ 导出 / 备份恢复 | ✅ | JSON 通过 `CreateDocument` |
| 歌单内排序（手动 / 添加时间 / 歌手） | ✅ | `PlaylistSort`，仅手动排序允许拖动 |
| 歌单内搜索 | ✅ | 已改（v2）：`LibrarySearch.search` 三路口径，抽出 `playlistVisibleSongs` |
| 歌单去重 / 合并 / 批量选择 | ✅ | `PlaylistActionsMenu`；去重先过确认弹窗 |
| 重复歌曲清理 | ✅ | `DuplicateCleanupScreen` |
| 听歌日历 / 收听报告 | ✅ | `ListenCalendarScreen`、`ListeningReportScreen` |
| 下载管理 | ✅ | `DownloadManagerPage` |
| 音频信息 / 编辑元数据 / 选封面 | ✅ | `SongInfoSheet`、`EditSongDialog` |

## 4. 在线与更新

| 能力 | 状态 | 备注 |
| --- | --- | --- |
| 在线音乐（歌单 / 榜单 / 搜索 / 来源） | ✅ | `OnlinePage`、`OnlineBoardPanes`、`OnlineSearchPane` |
| 阿里云盘（扫码登录 / 浏览 / 播放） | ✅ | `AliyunPanPage` + `AliyunQrLoginDialog` |
| 百度网盘 | ✖ | 已删除，不恢复 |
| 应用内更新（检查 / 下载 / 安装包持久化） | ✅ | `UpdateViewModel`；下载线路可选 |
| 桌面小组件 / 快捷设置磁贴 / 媒体通知 | ✅ | `MusicWidgetProvider`、`PlaybackTileService`、`PlaybackService` |

## 5. 设置

| 能力 | 状态 | 备注 |
| --- | --- | --- |
| 六卡分类设置主页 → 子页 | ✅ | `SettingsPages`；车机复用同一套，左下常驻「播放页」 |
| 主题（跟随系统 / 浅 / 深 / 跟随封面取色） | ✅ | `Theme.kt` + `AdaptiveTheme.kt` |
| 外观 / 播放 / 歌词 / 音乐库 / 关于与诊断 / 实验室 | ✅ | 各子页集中注册在 `SettingsPages` |
| 蓝牙自动车载（BYD 等） | ✅ | `BtAutoCarSettings`；读取 `sys.byd.pano` |
| 诊断 / 前台日志 / 悬浮窗检测 | ✅ | `SettingsDiagnosticsPage`、`OverlayStateBinder` |

## 6. 明确不做（沿用既有否决）

- 百度网盘、驾驶中简化（FR-08）、网络搜词、智能歌单、交叉淡入淡出、加固壳 / L2 字符串加密、Dashboard「从未播放 / 很久没听」。
- 不新增账号体系、云同步、推荐算法、NAS/云盘等大功能。
