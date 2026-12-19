# 风险登记

| 编号 | 风险 | 概率 | 影响 | 缓解 |
| --- | --- | --- | --- | --- |
| R1 | 改动破坏 `LayoutContractTest` 的源码字面契约（`val carMode = player.carMode`、`CAR_TOUCH_TARGET: Dp = 76.dp`、入口函数名等） | 中 | 高（单测失败） | 任何触及 `MainScreen` / `CarLibraryScreen` / `CarMetrics` / `AdaptiveShells` 的修改后立即跑 `LayoutContractTest` 与 `CarMetricsTest` |
| R2 | 搜索改为实时过滤后，手机端与既有 Robolectric 测试（如 `LibraryHeaderV1376UiTest`）断言冲突 | 中 | 中 | 先读测试断言；保留提交语义（`onSubmitSearch` 仍记录历史）；只把过滤触发提前 |
| R3 | 歌词高亮改主题 token 后，手机播放页深色风格与车机浅色主题对比度不达标 | 中 | 中 | 分别取深/浅主题 `colorScheme` 的 `onSurface`/`onBackground` 与 `primary`，车机 `PlayerThemeGate` 下使用当前主题 surface 做底 |
| R4 | 改动 `PlaylistDetail` 搜索引入 `LibrarySearch` 依赖/性能问题 | 低 | 低 | `LibrarySearch.search` 为纯函数，O(n) 且带拼音索引；`remember(songs, query)` 已缓存，阈值 30 首以上才显示搜索 |
| R5 | Gradle 依赖下载/网络阻塞导致无法完成验证 | 中 | 高 | 已用本地 `~/.gradle/init.d` 镜像脚本恢复下载（不改仓库文件）；记录真实命令与结果 |
| R6 | 资源字符串缺失或 `values-night` 漏项 | 低 | 中 | 新增文案一律 `strings.xml` 同步 `values-night` 仅当已有该文件承载同名项；构建校验资源链接 |
| R7 | 误改用户数据/签名配置 | 低 | 极高 | 不读取/不修改 `.github-token`、`keystore.properties`、`.toolchain`、`local.properties`；不执行 `git push`/tag/Release |
| R8 | 巨型文件（`PlayerScreen.kt` 1683 行）改动位置偏差导致行为回归 | 低 | 中 | 小步精确替换 + 每次编译 + 相关 UI 测试；不做大范围重排 |
| R9 | 误提交临时产物（`build-baseline.log`、本机 init 脚本） | 低 | 中 | 结束时删除仓库内临时日志；`~/.gradle/init.d` 在仓库外；`git status` 检查 diff |
| R10 | 设计稿与实现不一致处被"按想象改造" | 低 | 中 | 以 `docs/ui/ui.css` token 与现有 `DesignTokens.kt` 为准，只收敛明显硬编码与不一致处 |
