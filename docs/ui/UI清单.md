# docs/ui · UI 清单（全量屏幕索引）

> 对齐 **v1.3.84 · 2026-12-21**（按当前 Compose 实现全面重建）。本清单由各分章 HTML 里的 `<figure class="fig" id="scr-…">` 自动汇总而来，与页面 DOM 一一对应；**总屏数 119 屏 + 1 个规范页**（`07-spec.html`，无屏幕）。

> **导航 V2（当前实现，优先于下方旧清单中的导航描述）**：底部常驻四 Tab「发现 / 搜索 / 曲库 / 我的」+ 全局统一迷你播放条（悬浮于 Tab 上方）；左上角按钮**点击**打开贴左全高工具抽屉，仅含「收听记录（听歌日历、听歌报告）/ 曲库维护（曲库统计、重复歌曲清理、扫描范围）/ 系统设置（设置）」，**不支持侧滑手势打开**。手机与车机共用同一套四 Tab，仅调整列数、间距与触控区。各 Tab 独立保存分区栈、滚动位置与筛选状态；切 Tab 不重载数据。实现见 `NavigationV2.kt`、`MainScreen.kt`、`home/HomeV2Parts.kt`、`mine/MineScreenV2.kt`、`library/LibraryV2Header.kt`。
>
> **导航 V2 收口（2026-12-25）**：① 旧「我的列表」综合页 `MyListsPane` 下线，订阅歌单 / 歌单管理 / 不喜欢歌曲全部迁入新「我的」页（`mine/MineSubscriptionsV2.kt`、`mine/MinePlaylistsV2.kt`），智能列表从发现页 / 我的页单帧直达 `MINE + VIRTUAL` 曲目页；② 在线子页（歌单 / 排行榜 / 搜索 / 歌单详情 / 榜单详情 / 智能列表 / 歌手）统一改用 V2 子页顶栏 `Nav2SubTopBar`，歌单页去除旧发现快捷入口，排行榜改为双列渐变卡片；③ 个人歌单详情在 Tab 内容区内下钻（保留底部四 Tab 与迷你播放条），返回回到原 Tab 与原分段；④ 手机迷你播放条按 Ardot 终稿重做 `NavMiniPlayer`：70dp 外容器 + 56dp 白胶囊卡（圆角 28dp）、40dp 黑胶封面、「歌名 - 歌手」+「听风 · 正在播放 / 已暂停」、暂停/播放 + 播放队列两个按钮；底部 Tab 栏高 60dp、图标 24dp、「发现」为指南针图标。
>
> **导航 V2 跳转与页内标签修复（2026-12-25 二轮）**：① 页面跳转统一走 `LxBackStack` 去重，遵守「从哪里进入就返回哪里」——智能列表在当前 Tab 栈压 `MINE + VIRTUAL` 详情帧（发现页 / 曲库进入返回原页，我的页进入返回「我的」原分段）；曲库「去在线搜索」在当前栈压 `SEARCH + RESULTS`；切底部 Tab 自动关闭跨 Tab 的 `PlaylistDetail` 覆盖层；② 首帧直达详情：歌单 / 榜单 / 智能列表用 `sheetPending/sheetForUi`、`boardPending/boardForUi`、`mineVirtualId` 占位，点击后直接渲染详情加载态，不再先闪列表页；③ `OnlinePage` 改为常驻组合（`active = showOnline`，不可见时 `if (!active) return` 保留全部状态），切 Tab 再回来详情 / 筛选 / 滚动位置不丢；④ 发现页顶部「推荐 / 排行榜 / 歌单 / 最近播放」改为页内标签（`homeTab` 提升到 `MainScreen`），四宫格与「全部」也只改 `homeTab`，切换只换内容区、不压栈不重开整页；下钻详情返回仍停原标签；⑤ 曲库页仅根页（栈深 1 且 `LOCAL / NONE`）才渲染本地曲库，跨页下钻不被覆盖。
>
> **导航 V2 视觉收口（2026-12-25 三轮）**：① 歌单详情 / 分组详情（`PlaylistDetail` / `GroupDetail`）改为下钻层后根布局无底色，底下「我的」页红渐变头部与列表会透出来叠成一团；现两者根 `Column` 统一铺 `MaterialTheme.colorScheme.background` 不透明底色；② 「我的」页歌单 Tab 移除区块标题行重复的「+ 新建歌单」文字按钮，新建入口只在头部右上角「+」保留一个（其余页面核对无同类重复）。
>
> **移除 A-B / 逐句循环（2026-12-25）**：按用户要求整体移除循环区间功能——播放设置不再有「A-B 循环」分组（分组顺序为 当前歌曲 / 音效 / 场景 / 睡眠定时 / 歌词），播放页进度时间行恢复「开始时间 — 总时长」两段布局（无循环徽标），歌词长按直接进入「校准歌词偏移」弹窗（不再有「循环这一句 / 退出逐句循环」二级菜单）。实现文件 `playback/AbLoop.kt`、`PlayerActions` 相关成员、`PlayerUiState.abLoop*` 与对应字符串/单测已删除。

## 怎么用

- **屏 id** 即锚点：`01-main.html#scr-local-songs` 可直接打开对应屏幕；`index.html#scr-xxx` 会由 `ui.js` 自动兜底跳转到所属分章（需 HTTP 预览）。
- **形态**：手机 360×762（`.phone`）/ 车机 1000×600（`.fig.car` → `.cbox`）/ 宽 720（`.fig.wide`）/ 系统界面（小组件、通知、磁贴、桌面菜单）。
- **Compose 来源 / 关键参数**：抄自每屏 `.cap em`，用于回代码核对；详细状态机、显隐联动与已删除项见各屏下方 `.note` 与 `07-spec.html`。
- **规范**：颜色 / 字阶 / 令牌 / 导航 / 车机尺寸 / 歌词排版 / 已移除的过时项 → `07-spec.html`；文件作用与维护约定 → `README.md`；编辑器 / 模拟器验证 → `verify.html`。

## 章节屏数

| 章节 | 文件 | 屏数 |
|---|---|---|
| 一、主界面 | `01-main.html` | 14 |
| 二、播放页 | `02-player.html` | 7 |
| 三、弹层与状态 | `03-sheets.html` | 20 |
| 四、设置页 | `04-settings.html` | 21 |
| 五、系统集成 | `05-extras.html` | 6 |
| 六、车机版 | `06-car.html` | 13 |
| 七、颜色与尺寸规范 | `07-spec.html` | 0（规范页） |
| 八、悬浮歌词 | `08-floating-lyrics.html` | 17 |
| 九、云盘·工具 | `09-online.html` | 21 |
| **合计** | — | **119 屏 + 1 规范页** |

## 快速入口（跨章常用）

- **设置 → 歌词 → 桌面悬浮歌词**：`04-settings.html#scr-set-lyrics`（入口）· `04-settings.html#scr-set-overlay`（默认态）· `08-floating-lyrics.html`（七大分组展开态、八套预设、速选面板、调整态）
- **播放设置弹层（Tune）**：`03-sheets.html#scr-options`（总览）· `08-floating-lyrics.html#scr-ov-options`（歌词分组两行：开关 + 歌词设置入口）
- **歌词设置弹层**：`03-sheets.html#scr-lyric-setup`（字号 / 偏移 / 悬浮窗样式 / 导出 LRC / 更多歌词设置）
- **悬浮窗样式速选面板**：`08-floating-lyrics.html#scr-ov-style-sheet`（命中）· `#scr-ov-style-modified`（自定义可还原）
- **阿里云盘**：`09-online.html#scr-aliyun-connect`（未登录）· `#scr-aliyun-browser`（已登录）· `#scr-aliyun-qr`（扫码）
- **下载**：`04-settings.html#scr-set-online` / `#scr-set-online-download`（设置）· `09-online.html#scr-dm-downloaded`（管理）· `#scr-dl-sheet`（整单弹层）
- **曲库工具**：`09-online.html#scr-ls`（曲库统计）· `#scr-lr`（收听报告）· `#scr-cal`（听歌日历）· `#scr-dup-empty`（重复清理）
- **车机播放页**：`06-car.html#scr-car-player-art` / `-lyrics` / `-immersive` / `-info`

## 历史删除项（旧清单里可能有、现已不存在）

- 旧版「底部三 Tab（发现 / 搜索 / 我的）」、旧「无底部 Tab 的侧滑抽屉 / 车机常驻侧栏」→ 现为底部四 Tab（发现 / 搜索 / 曲库 / 我的）+ 左上角点击工具抽屉（导航 V2）。
- 旧「我的」页账号 / 登录 / 同步入口、「导入外部歌单」、发现页「为你推荐歌单」假个性化文案 → 已移除；曲库页「我喜欢的音乐」快捷卡 → 已移除（归属「我的」页）。
- 旧「我的列表」综合页（`MyListsPane`，含收藏 / 最近 / 订阅歌单 / 歌单管理）、歌单页顶部旧发现快捷入口（我的收藏 / 最近播放 / 边播边存 / 本地音乐 / 歌手 / 排行榜）→ 导航 V2 起已下线；对应能力迁入底部四 Tab 与新「我的」页。
- 旧全屏覆盖式个人歌单详情（盖住底部四 Tab）→ 现为 Tab 内容区内下钻页，底部 Tab 与迷你播放条常驻。
- 旧 188px 车机导航栏、车机左下角「播放页」按钮、v1.2.8 旧项、v1.3.83 的 208/300dp 文字导航 → 曾改为 `CarNavRail` / `CarPlayerBar` / `CarViewTabs`，**导航 V2 起车机专属导航全部停用**，统一走底部四 Tab + 工具抽屉（见文首「导航 V2」）；快捷卡收敛为 2 枚（收藏 / 最近）。
- `flow.html`（流程页）→ 不再重建；导航与覆盖层规则在 `07-spec.html#spec-nav`。
- 旧 `index.html.bak-20261015`、旧 `ui.css` / `ui-sprite.js` → 已重写。
- 设置页「双语歌词切换 / 逐字歌词开关 / 已唱颜色」→ 已从 `SettingsLyricsPage` 删除（逐字仅保留在悬浮窗「正文」分组内）。
- 「驾驶中简化（FR-08）」→ 已否决，不实现。
- 歌词时间轴偏移旧「±100ms」描述 → 现为 `-0.5s / -0.1s / +0.1s / +0.5s` 步进（逐曲记忆）。
- 桌面歌词 / 悬浮窗「±100ms」步进旧稿 → 同上。

---

## 一、主界面（01-main.html，14 屏）

| # | 屏 id | 标题 | 形态 | Compose 来源 / 关键参数 |
|---|---|---|---|---|
| 1 | `scr-lx-sheets` | ① 歌单页（启动默认页） | 手机 360×762 | OnlinePage.kt · LxSection.SHEETS · DiscoverShortcuts + SonglistPane |
| 2 | `scr-lx-search` | ② 搜索（本地与在线结果同屏） | 手机 360×762 | OnlineSearchPane.kt · SearchBody |
| 3 | `scr-lx-boards` | ③ 排行榜 | 手机 360×762 | OnlineBoardPanes.kt · LxSection.BOARDS |
| 4 | `scr-lx-mine` | ④ 我的列表（虚拟列表 + 本地音乐 + 自建/收藏） | 手机 360×762 | OnlineMinePanes.kt · MyListsPane |
| 5 | `scr-lx-artists` | ⑤ 歌手（从歌单页快捷入口进入，不进抽屉） | 手机 360×762 | OnlineArtistPanes.kt · LxSection.ARTISTS |
| 6 | `scr-lx-detail` | ⑥ 在线列表详情（歌单 / 榜单 / 我的列表详情复用） | 手机 360×762 | OnlineSheetPanes.kt · SheetDetailPane · LxStackedDetail |
| 7 | `scr-lx-sources` | ⑦ 音源管理（设置 → 在线播放 → 音源管理） | 手机 360×762 | OnlineSourcesPane.kt · LxSection.SOURCES |
| 8 | `scr-drawer` | ⑧ 侧边抽屉（右侧滑出，宽 280dp） | 手机 360×762 | LibraryDrawer.kt · SourceMenus.groups() |
| 9 | `scr-local-songs` | ⑨ 本地音乐 · 歌曲（默认视图） | 手机 360×762 | MainScreen.kt listArea → LibraryHeader（视图 chips）+ SongsList / SongRow |
| 10 | `scr-local-search` | ⑩ 本地音乐 · 搜索态 | 手机 360×762 | LibraryHeader.kt searchMode / searchDraft · LibraryLists.kt query |
| 11 | `scr-local-album` | ⑪ 本地音乐 · 专辑视图（网格 / 列表双版式） | 手机 360×762 | LibraryLists.kt · GroupListView → GroupAlbumArea（网格仅非车机） |
| 12 | `scr-local-folder` | ⑫ 本地音乐 · 文件夹（分组行 + 移除扫描结果） | 手机 360×762 | LibraryLists.kt · GroupRowsColumn · FolderScanner.kt |
| 13 | `scr-local-group` | ⑬ 分组详情（专辑） | 手机 360×762 | LibraryLists.kt · GroupDetail + DiscSectionHeader |
| 14 | `scr-playlist-detail` | ⑭ 本地列表详情（全屏覆盖层，支持拖动排序） | 手机 360×762 | LibraryLists.kt · PlaylistDetail · ReorderablePlaylist |

## 二、播放页（02-player.html，7 屏）

| # | 屏 id | 标题 | 形态 | Compose 来源 / 关键参数 |
|---|---|---|---|---|
| 1 | `scr-player-art` | ① 播放页 · 图片页（默认页 PlayerPane.ART） | 手机 360×762 | PlayerScreen.kt · PlayerPanes.CoverLyricPane |
| 2 | `scr-player-lyrics` | ② 播放页 · 歌词页（PlayerPane.LYRICS） | 手机 360×762 | PlayerScreen.kt · LyricsPane.kt · LyricLineItem |
| 3 | `scr-player-info` | ③ 播放页 · 信息页（PlayerPane.INFO） | 手机 360×762 | PlayerPanes.kt · SongInfoPane（信息来自 loadSongFacts / loadSongAudioInfo） |
| 4 | `scr-player-immersive` | ④ 播放页 · 沉浸态（歌词页 5 秒无操作） | 手机 360×762 | PlayerScreen.kt · immersive = showLyrics && immersiveOn |
| 5 | `scr-player-vol` | ⑤ 播放页 · 音量浮层 | 手机 360×762 | PlayerScreen.kt · VolumeHud（约 1.2s 自动消失） |
| 6 | `scr-player-nolyric` | ⑥ 播放页 · 暂无歌词 | 手机 360×762 | LyricsPane.kt · NoLyricsHint(onSearchLyrics) |
| 7 | `scr-player-plain` | ⑦ 播放页 · 纯文本歌词 / 加载中 | 手机 360×762 | LyricsPane.kt · PlainLyrics · LyricsLoading |

## 三、弹层与状态（03-sheets.html，20 屏）

| # | 屏 id | 标题 | 形态 | Compose 来源 / 关键参数 |
|---|---|---|---|---|
| 1 | `scr-setup` | ① 首次进入 · 选择音乐位置 | 手机 360×762 | LibraryHeader.kt · ScanSetupView（扫描范围 UNSET 且曲库为空） |
| 2 | `scr-scanning` | ② 扫描中 · 骨架屏 | 手机 360×762 | LibraryHeader.kt · ScanningState + Common.LibrarySkeleton |
| 3 | `scr-empty` | ③ 空态 / 搜索无结果（一键清除 · 去在线搜） | 手机 360×762 | Common.EmptyHint · LibraryLists.kt 空态按钮 |
| 4 | `scr-select` | ④ 多选选择栏（SelectionBar） | 手机 360×762 | MainScreenParts.kt · SelectionBar / SelectionAction |
| 5 | `scr-queue` | ⑤ 播放队列（底部弹层，最高 60% 屏高） | 手机 360×762 | SheetsPlayback.kt · QueueSheet → QueueSheetBody |
| 6 | `scr-queue-empty` | ⑥ 播放队列 · 空态 | 手机 360×762 | SheetsPlayback.kt · QueueEmptyHint |
| 7 | `scr-options` | ⑦ 播放设置弹层（播放页 Tune 打开） | 手机 360×762 | SheetsPlayback.kt · PlayerOptionsSheet |
| 8 | `scr-eq` | ⑧ 均衡器与音效 · 快速听感（三页调音台默认页，另含频段曲线 / 细节过渡） | 手机 360×762 | EqSheet.kt · EqSheet / EqSheetContent / EqPageTabs；EqSheetPages.kt · EqQuickPage / EqCurvePage / EqDetailsPage / EqPresetManagerDialog（需先开始播放，否则提示不可用） |
| 9 | `scr-sleep` | ⑨ 睡眠定时 | 手机 360×762 | SheetsPlayback.kt · SleepSheet |
| 10 | `scr-songactions` | ⑩ 歌曲操作弹层（长按 / 行尾 ⋮） | 手机 360×762 | SheetsSong.kt · SongActionsSheet |
| 11 | `scr-songinfo` | ⑪ 音频信息弹层 | 手机 360×762 | SheetsSong.kt · SongInfoSheet → AudioInspector |
| 12 | `scr-addplaylist` | ⑫ 加入列表 | 手机 360×762 | SheetsPlaylist.kt · AddToPlaylistSheet |
| 13 | `scr-lyrics-search` | ⑬ 搜索歌词 | 手机 360×762 | LyricsSearchSheet.kt · LyricsSearchSheet |
| 14 | `scr-comment` | ⑭ 评论（全屏覆盖层） | 手机 360×762 | CommentSheet.kt · CommentSheet（热门 / 最新） |
| 15 | `scr-scanscope` | ⑮ 扫描范围 | 手机 360×762 | SheetsScanScope.kt · ScanScopeSheet（抽屉「更多 → 扫描范围」） |
| 16 | `scr-dlg-newplaylist` | ⑯ 对话框 · 新建 / 重命名列表 | 手机 360×762 | SheetsPlaylist.kt · NewPlaylistDialog（重命名复用） |
| 17 | `scr-dlg-editsong` | ⑰ 对话框 · 编辑歌曲信息 | 手机 360×762 | SheetsSong.kt · EditSongDialog |
| 18 | `scr-dlg-delete` | ⑱ 对话框 · 删除 / 移除（危险操作确认） | 手机 360×762 | LibraryLists.kt 删除确认（仅文件夹视图可触发）· 库维护同类 |
| 19 | `scr-playlist-menu` | ⑲ 本地列表 ⋮ 操作菜单 | 手机 360×762 | SheetsPlaylist.kt · PlaylistActionsMenu |
| 20 | `scr-lyric-setup` | ⑳ 歌词设置弹层 | 手机 360×762 | SheetsLyrics.kt · LyricSetupSheet → LyricSetupBody（字号 / 偏移 / 样式 / 导出 / 更多设置） |

## 四、设置页（04-settings.html，21 屏）

| # | 屏 id | 标题 | 形态 | Compose 来源 / 关键参数 |
|---|---|---|---|---|
| 1 | `scr-set-root` | ① 设置主页（三组 · 7 张分类卡） | 手机 360×762 | SettingsScreen.kt · SettingsRootPage · SettingsMenuOrder.DEFAULT · SettingsGroup |
| 2 | `scr-set-search` | ② 设置搜索 · 命中 | 手机 360×762 | SettingsRootPage · SettingsSearch.filter（有 query 时只渲染命中项） |
| 3 | `scr-set-search-empty` | ③ 设置搜索 · 无匹配 | 手机 360×762 | SettingsRootPage · set_search_empty |
| 4 | `scr-set-appearance` | ④ 外观 | 手机 360×762 | SettingsPages.kt · SettingsAppearancePage |
| 5 | `scr-set-playback` | ⑤ 播放 | 手机 360×762 | SettingsPages.kt · SettingsPlaybackPage · DeviceSchemeSettingsSection |
| 6 | `scr-set-lyrics` | ⑥ 歌词 | 手机 360×762 | SettingsLyricsPage.kt · 播放页歌词 / 悬浮歌词入口 |
| 7 | `scr-set-overlay` | ⑦ 悬浮歌词页（折叠分组） | 手机 360×762 | SettingsOverlayPage.kt · OverlayGroup + OverlayPresetCard（手机预设池 P1–P5） |
| 8 | `scr-set-library` | ⑧ 曲库与存储 | 手机 360×762 | SettingsPages.kt · SettingsLibraryPage · SettingsLibrarySections.kt |
| 9 | `scr-set-about` | ⑨ 关于与更新 | 手机 360×762 | SettingsAboutSections.kt · AboutVersionSection / UpdateEntrySection / BackgroundRunSection / PrivacyNoticeSection / DiagnosticsEntrySection |
| 10 | `scr-set-update` | ⑩ 更新 | 手机 360×762 | SettingsSystemPages.kt · SettingsUpdatePage |
| 11 | `scr-set-diagnosis-locked` | ⑪ 诊断与排障 · 未解锁 | 手机 360×762 | SettingsSystemPages.kt · SettingsDiagnosisPage（debugUnlocked = false） |
| 12 | `scr-set-diagnosis` | ⑫ 诊断与排障 · 已解锁 | 手机 360×762 | SettingsDiagnosisPage（debugUnlocked = true） |
| 13 | `scr-set-online` | ⑬ 在线播放（音质 · 来源 · 播放缓存） | 手机 360×762 | SettingsOnlinePage.kt · 在线音质 / 来源 / 播放缓存 |
| 14 | `scr-set-online-download` | ⑭ 在线播放（下载管理 · 边播边存 · 订阅） | 手机 360×762 | SettingsOnlinePage.kt · 下载管理分区 |
| 15 | `scr-set-lab` | ⑮ 实验室功能 | 手机 360×762 | SettingsLabPage.kt · set_lab_title / bt_car_lyric_title |
| 16 | `scr-set-menu-order` | ⑯ 调整菜单顺序 | 手机 360×762 | SettingsOnlinePage.kt · SettingsMenuOrderPage（仅调整设置主页分类卡） |
| 17 | `scr-set-dlg-carmode` | ⑰ 车载模式说明弹窗 | 手机 360×762 | SettingsAppearancePage · onInfo → AppDialog（仅「知道了」） |
| 18 | `scr-set-dlg-shortaudio` | ⑱ 过滤短音频 · 最短时长 | 手机 360×762 | LocalLibrarySection · AppDialog + OutlinedTextField |
| 19 | `scr-set-dlg-cache` | ⑲ 缓存上限（步进对话框） | 手机 360×762 | SettingsOnlinePage.kt · AppDialog + Stepper |
| 20 | `scr-set-dlg-danger` | ⑳ 危险操作确认（清空曲库） | 手机 360×762 | LibraryDangerZoneSection · AppDialog（confirmButton 用 error 色） |
| 21 | `scr-set-dlg-route` | ㉑ 下载线路对话框 | 手机 360×762 | SettingsUpdatePage · AppDialog（单选 + 测试延迟） |

## 五、系统集成（05-extras.html，6 屏）

| # | 屏 id | 标题 | 形态 | Compose 来源 / 关键参数 |
|---|---|---|---|---|
| 1 | `scr-widget` | ① 桌面小组件（MusicWidgetProvider） | 桌面小组件 | widget_music.xml · 4×1 横向条，minWidth 250dp / minHeight 40dp，可横向纵向拉伸 |
| 2 | `scr-launcher-shortcuts` | ② 桌面图标长按快捷方式 | 桌面长按菜单 | res/xml/shortcuts.xml · play_all / shuffle / favorites（隐式意图，不写死包名） |
| 3 | `scr-notif` | ③ 媒体播放通知（Media3 默认媒体通知） | 系统通知 | PlaybackService : MediaLibraryService · onUpdateNotification → MediaStyle |
| 4 | `scr-notif-overlay` | ④ 悬浮歌词常驻通知 | 系统通知 | overlay/OverlayNotification.kt · 前台服务 mediaPlayback · 静默、最低优先级 |
| 5 | `scr-qs-tiles` | ⑤ 快捷设置磁贴（4 个 QS Tile） | 快捷设置磁贴 | tile/PlaybackTileService · NextTrackTileService · FavoriteTileService · LyricOverlayTileService |
| 6 | `scr-snack` | ⑥ 顶部 Snackbar（含撤销） | 手机 · 顶部 Snackbar | MainScreen.kt · SnackbarHost(TopCenter, statusBarsPadding) · MessageBus |

## 六、车机版（06-car.html，13 屏）

| # | 屏 id | 标题 | 形态 | Compose 来源 / 关键参数 |
|---|---|---|---|---|
| 1 | `scr-car-library` | ① 车机曲库 · 全部歌曲 | 车机 1000×600 | MainScreen → CarNavRail(96dp) + CarLibraryHeader(+CarViewTabs) + CarQuickCards(2) + SongsList(large) + CarPlayerBar |
| 2 | `scr-car-view-menu` | ② 视图 Tab（标题下常驻 7 项） | 车机 1000×600 | CarLibraryHeader → CarViewTabs · LazyRow 7 视图 |
| 3 | `scr-car-search` | ③ 车机搜索态（边输边过滤 + 搜索历史） | 车机 1000×600 | CarLibraryHeader.searchMode · car_search_hint |
| 4 | `scr-car-albums` | ④ 车机 · 专辑 / 分组视图 | 车机 1000×600 | GroupListView · 列表视图（车机下专辑也走分组行 + 6 列网格示意） |
| 5 | `scr-car-groups` | ⑤ 车机 · 歌手 / 文件夹 / 列表分组行（GroupRowsColumn） | 车机 1000×600 | LibraryLists.kt · GroupRowsColumn（carMode 行高与字号升档） |
| 6 | `scr-car-player-art` | ⑥ 车机播放页 · 图片页（默认 ART） | 车机 1000×600 | PlayerScreen.kt · PlayerPane.ART + CarSideActions + SceneChipsRow(large) + 三段式控制 |
| 7 | `scr-car-player-lyrics` | ⑦ 车机播放页 · 歌词页（左歌词 + 右黑胶） | 车机 1000×600 | PlayerPane.LYRICS → Row(PlayerLyrics weight 1.08 + CarVinylPane weight 0.92) |
| 8 | `scr-car-player-immersive` | ⑧ 车机播放页 · 沉浸歌词（歌词页 5 秒无操作） | 车机 1000×600 | PlayerScreen.kt · immersive = showLyrics && immersiveOn；任意触摸恢复 |
| 9 | `scr-car-player-info` | ⑨ 车机播放页 · 信息页（INFO） | 车机 1000×600 | PlayerPanes.kt · SongInfoPane(carMode = true)：封面 84dp，标签 15sp / 值 17sp / 分组 16sp |
| 10 | `scr-car-settings` | ⑩ 车机设置页（与手机同一套 SettingsScreen） | 车机 1000×600 | 限宽 1100dp 居中 · 水平 padding 32dp · 底部预留 84dp · 顶栏返回 + 标题 titleLarge Bold |
| 11 | `scr-car-empty` | ⑪ 车机曲库空态（全盘扫描未找到音频） | 车机 1000×600 | Common.kt · EmptyHint(carMode = true) · 按钮 ≥76dp × 240dp |
| 12 | `scr-car-select` | ⑫ 车机多选（长按进入）+ 折叠的危险操作 | 车机 1000×600 | MainScreenParts.kt · SelectionBar（车机「更多操作」展开）+ SongRow(large, checked) |
| 13 | `scr-car-aliyun` | ⑬ 车机 · 阿里云盘（未登录） | 车机 1000×600 | AliyunPanPage · NotLoggedInBody + CarNavRail（阿里云盘选中态） |

## 八、悬浮歌词（08-floating-lyrics.html，17 屏）

| # | 屏 id | 标题 | 形态 | Compose 来源 / 关键参数 |
|---|---|---|---|---|
| 1 | `scr-ov-options` | ① 播放设置弹层 · 歌词分组（已开启） | 手机 360×762 | PlayerOptionsSheet → SectionLabel(po_section_lyrics) → OptionRow(桌面悬浮歌词) + ActionRow(歌词设置) |
| 2 | `scr-ov-options-off` | ② 播放设置弹层 · 歌词分组（未授权） | 手机 360×762 | po_desktop_lyrics_need_perm · 点按 OptionRow 立即跳系统授权页 · 歌词设置入口保留 |
| 3 | `scr-ov-style-sheet` | ③ 悬浮窗样式速选面板（命中预设） | 手机 360×762 | OverlayStyleSheet · FilterChip（手机池 P1–P5）· 差异参数卡 · 更多设置… |
| 4 | `scr-ov-style-modified` | ④ 悬浮窗样式速选面板（自定义可还原） | 手机 360×762 | ov_style_modified「参数已被手动修改。恢复「%1$s」原样」 |
| 5 | `scr-ov-presets` | ⑤ 八套预设参数总览（P1–P5 手机 · C1–C3 车机专属） | 宽 720 | OverlayPresets.kt · OverlayPreset.ALL · displayName（车机带 🚗 标）· summary() 摘要格式：N 行 · {textSp}sp · 底板 {bgAlphaPercent}% · 圆角 {dp}dp [· 标题][· 车机] |
| 6 | `scr-ov-desk` | ⑥ 桌面悬浮效果预览（P2 / P5 / P4） | 宽 720 | 悬浮窗画在系统最上层（TYPE_APPLICATION_OVERLAY）· App 内自动隐藏 · 开启瞬间有 6 秒预览 |
| 7 | `scr-ov-set-default` | ⑦ 设置页默认态（开关开 · 正文组默认展开） | 手机 360×762 | SettingsOverlayPage · rememberSaveable groupStyle=false / groupPosition=false / groupText=true / groupSecondary=false / groupTitle=false / groupBackground=false / groupBehavior=false / groupHandles=false |
| 8 | `scr-ov-set-style` | ⑧ 外观与预设（展开） | 手机 360×762 | OverlayGroup(overlay_group_style) · GroupLabel(style_presets) · OverlayPresetCard（手机池 P1–P5，chunked(2)）· OverlayDisplaySection · OverlayStyleScopeSection |
| 9 | `scr-ov-set-position` | ⑨ 位置与尺寸（展开） | 手机 360×762 | OverlayGroup(position_and_size) · 全屏高度 SwitchRow 置顶 · 单条 / 全屏两套滑块 · 调整悬浮歌词位置 |
| 10 | `scr-ov-set-title` | ⑩ 标题块（展开） | 手机 360×762 | OverlayGroup(overlay_group_title) · 显示歌名与歌手 · 标题内容 / 位置 / 对齐 / 字号 / 颜色 / 描边 |
| 11 | `scr-ov-set-frame` | ⑪ 窗框（展开） | 手机 360×762 | OverlayGroup(overlay_group_frame) · 背景不透明度 / 背景色 / 圆角 / 边框 / 文字描边 |
| 12 | `scr-ov-set-behavior` | ⑫ 行为（展开） | 手机 360×762 | OverlayGroup(behavior) · overlay_summary_behavior「暂停后%1$s · 淡入 %2$dms」 |
| 13 | `scr-ov-set-handles` | ⑬ 侧钮（车机模式额外出现） | 手机 360×762 | OverlayGroup(oh_show_handles) · if (carMode) 才出现 · oh_show_collapse / oh_show_play_pause / oh_show_player / oh_order_* |
| 14 | `scr-ov-set-perm` | ⑭ 未授权 / 关闭（下方全部不渲染） | 手机 360×762 | requires_the_display_over_other · 点开关跳系统授权页 · 打开失败提示 Surface |
| 15 | `scr-ov-dlg-reset` | ⑮ 「全部恢复默认？」确认弹窗 | 手机 360×762 | restore_all_defaults_2 · all_floating_lyric_styling_shape |
| 16 | `scr-ov-adjust` | ⑯ 调整位置态（桌面 · 可拖动 → 自动锁定） | 手机 360×762 | adjust_floating_lyric_position → finish_adjusting · pe_overlay_auto_locked「悬浮歌词已自动锁定位置…」 |
| 17 | `scr-ov-car` | ⑰ 车机桌面上的悬浮歌词 + 左侧三颗侧钮 | 宽 720 | oh_show_handles / oh_show_collapse / oh_show_play_pause / oh_show_player · 仅车载模式（carMode） |

## 九、云盘·工具（09-online.html，21 屏）

| # | 屏 id | 标题 | 形态 | Compose 来源 / 关键参数 |
|---|---|---|---|---|
| 1 | `scr-aliyun-connect` | ① 未登录 · 连接你的阿里云盘 | 手机 360×762 | AliyunPanPage.NotLoggedInBody · 云徽 84dp WindGradient · 扫码授权（渐变胶囊）/ 手动粘贴令牌（tonal）/ 打开阿里云盘 App |
| 2 | `scr-aliyun-qr` | ② 扫码登录阿里云盘（二维码对话框） | 手机 360×762 | AliyunQrLoginDialog · aqr_title / aqr_status_scan / aqr_new_code / aqr_web_token |
| 3 | `scr-aliyun-paste` | ③ 粘贴刷新令牌（手动兜底） | 手机 360×762 | AliyunPanDialogs.kt · aliyun_paste_token_title / aliyun_paste_token_body / aliyun_refresh_token_field |
| 4 | `scr-aliyun-browser` | ④ 已登录 · 云盘浏览 | 手机 360×762 | AliyunPanPage.LoggedInBody · 账号卡（云徽 + 昵称 + 当前盘 + 刷新）· 盘切换 · 搜索 · 上级 / 播放本目录全部 · 最近播放 · 云盘列表 · 目录条目 |
| 5 | `scr-aliyun-menu` | ⑤ 顶栏 ⋮ 菜单（已登录） | 手机 360×762 | aliyun_menu_open_app / aliyun_menu_scan_playlist / aliyun_menu_probe / aliyun_menu_sign_out |
| 6 | `scr-aliyun-scan` | ⑥ 扫描为列表 · 进行中 | 手机 360×762 | aliyun_scan_progress_count / aliyun_progress_scanning / aliyun_stop |
| 7 | `scr-aliyun-save` | ⑦ 保存为列表（扫描完成） | 手机 360×762 | AliyunPanDialogs.kt · aliyun_save_as_playlist / aliyun_save_playlist_body / aliyun_playlist_name_label |
| 8 | `scr-aliyun-probe` | ⑧ 播放自检（测直链）结果 | 手机 360×762 | aliyun_probe_title · aliyun_probe_ok_hint / aliyun_probe_url_fail / aliyun_probe_no_playable_file · aliyun_got_it |
| 9 | `scr-aliyun-error` | ⑨ 错误对话框「没能完成」 | 手机 360×762 | aliyun_error_title · 网络 / 授权 / 目录错误 · 确定 |
| 10 | `scr-dm-downloaded` | ⑩ 下载管理 · 已下载（目录已设置） | 手机 360×762 | DownloadManagerPage · DirectoryRow + DmTabRow + ActionBar + DownloadedSongRow |
| 11 | `scr-dm-unset` | ⑪ 下载管理 · 未设置下载目录（空态） | 手机 360×762 | dm_dir_unset / dm_dir_unset_hint / dm_pick_dir · dm_downloaded_empty_title / hint |
| 12 | `scr-dm-active` | ⑫ 下载管理 · 下载中（任务卡 + 逐曲状态 + 仅 Wi-Fi） | 手机 360×762 | dm_tasks_title / dm_cancel_all / DownloadTaskCard / DownloadTrackCard / WifiSwitchCard |
| 13 | `scr-dm-manage` | ⑬ 已下载 · 多选管理态 | 手机 360×762 | SelectionBar · dm_select_count / dm_select_all / dm_select_delete / dm_select_done · 长按进入 |
| 14 | `scr-dm-delete` | ⑭ 删除已下载歌曲 · 确认 | 手机 360×762 | dm_delete_title / dm_delete_text_many / dm_delete_confirm / dm_cancel |
| 15 | `scr-dl-sheet` | ⑮ 整单离线下载弹层（歌单详情点「下载」） | 手机 360×762 | PlaylistDownloadSheet.kt · dl_title · 目录状态 · 下载音质 · 仅 Wi-Fi · 已离线 / 进度 / 操作 |
| 16 | `scr-dup-empty` | ⑯ 重复歌曲清理 · 初始（判定口径说明） | 手机 360×762 | DuplicateCleanupScreen.kt · 返回 + 标题「重复歌曲清理」· dup_rules · 开始扫描 |
| 17 | `scr-dup-result` | ⑰ 重复歌曲清理 · 扫描结果 | 手机 360×762 | dup_found「发现 N 组重复，可移出 M 首」· GroupCard / CopyRow（保留 · 移出）· dup_remove_n |
| 18 | `scr-dup-confirm` | ⑱ 移出重复歌曲 · 确认对话框 | 手机 360×762 | dup_confirm_title「移出 N 首重复歌曲？」· dup_confirm_body · dup_confirm_action「移出」/ cancel「取消」 |
| 19 | `scr-cal` | ⑲ 听歌日历（月度热力格 + 当日摘要） | 手机 360×762 | ListenCalendarScreen.kt · cal_title · 月份切换 · MonthSummary · HeatGrid · cal_pick_day / cal_day_listened / cal_day_empty / cal_hint |
| 20 | `scr-lr` | ⑳ 收听报告（近 7 / 30 天 · 全部 / 本地 / 洛雪 / 云盘） | 手机 360×762 | ListeningReportScreen.kt · lib_listening_report · lr_span_days · StatGrid · DayCurve · HourBars · TopList |
| 21 | `scr-ls` | ㉑ 曲库格式与容量（曲库统计） | 手机 360×762 | LibraryStatsScreen.kt · ls_title · StatCard（5 项）· 按占用排序 FormatBar · 无损 / 有损 · footnote |


---

*生成方式：解析各分章页 `figure.fig`（id + `.cap b` + `.cap em`）；新增 / 改名屏幕后请同步本文件，或按同样规则重新生成。*
