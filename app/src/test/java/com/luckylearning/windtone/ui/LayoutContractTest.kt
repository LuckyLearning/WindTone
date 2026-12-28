package com.luckylearning.windtone.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 布局契约：**禁止 `fillMaxSize()` 紧接着 `.width(...)` / `.height(...)`**。
 *
 * 起因（v1.1.13 的真机事故，2026-10-17）：宽屏双栏里那条分隔线写成了
 * `Modifier.fillMaxSize().width(1.dp)`。`fillMaxSize()` 是
 * `fillMaxWidth() + fillMaxHeight()`，所以它在 `Row` 里把**整行宽度**占满了；
 * 而 `Row` 只把「剩下的宽度」分给 `weight(...)` 的兄弟节点 —— 剩余为 0，
 * 于是左列表与右播放页的宽度双双变成 0：整屏只剩背景色。
 *
 * 表现：车机（1920×1080 / density 1.5 ⇒ 1280dp 宽）和平板（≥840dp）**打开全黑**，
 * 手机上一切正常 —— 因为双栏分支只在 `widthDp ≥ 840` 时才走。黑得很彻底，
 * 连顶栏文字都没有，看起来像「渲染坏了」，实际是布局把宽度吃光了。
 *
 * 为什么用源码扫描而不是渲染测试：`MainScreen` 依赖四个构造器私有的 ViewModel，
 * 在单测里没法拼出真身；而这条规则的坏处是**结构性**的（写了就必然 0 宽），
 * 扫一眼源码就能可靠拦住，比造一堆假 VM 更划算。
 * （真实渲染结果在模拟器上按 1920×1080 / 240dpi 复现并验证过，见 docs/guide/AI开发指南.md §13。）
 */
class LayoutContractTest {

    private fun sourceFile(relative: String): File =
        listOf(File(relative), File("app/$relative")).firstOrNull { it.isFile }
            ?: error("找不到 $relative（当前目录 ${File(".").absolutePath}）")

    private fun sourceDir(relative: String): File =
        listOf(File(relative), File("app/$relative")).firstOrNull { it.isDirectory }
            ?: error("找不到目录 $relative（当前目录 ${File(".").absolutePath}）")

    private fun uiSources(): List<File> =
        sourceDir("src/main/java/com/luckylearning/windtone/ui")
            .walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .toList()

    @Test
    fun noFillMaxSizeFollowedByFixedSize() {
        // 允许中间有换行/空白：`fillMaxSize()\n    .width(`
        val pattern = Regex("""fillMaxSize\(\s*\)\s*\.\s*(width|height)\s*\(""")
        val offenders = uiSources().mapNotNull { file ->
            pattern.find(file.readText())?.let { m ->
                "${file.name} → ${m.value.replace(Regex("\\s+"), "")}"
            }
        }
        assertTrue(
            "fillMaxSize() 后面接 width/height 会把同级 weight 挤成 0 宽/0 高" +
                "（车机黑屏就是这么来的）。要单轴填满请用 fillMaxWidth / fillMaxHeight：\n" +
                offenders.joinToString("\n"),
            offenders.isEmpty(),
        )
    }

    /**
     * v1.1.14：双栏整体停用。
     *
     * 车机（比亚迪宋 L DM-i）实测两条问题：左侧导航底部的「设置」被车机固定按钮栏
     * 压住点不到；用户也明确表示不要双栏。于是车机两栏（`CarHomeScreen`，已删除）与平板双栏
     * 一起下线，统一走单栏 + 抽屉导航。
     *
     * 这条测试防「顺手恢复」：MainScreen 里一旦又出现分隔线或车载两栏调用，
     * 必须同时恢复上一版那条 `fillMaxHeight().width(1.dp)` 的断言，否则黑屏会回来。
     */
    @Test
    fun noTwoPaneLayout() {
        val source = sourceFile("src/main/java/com/luckylearning/windtone/ui/MainScreen.kt").readText()
        assertFalse(
            "MainScreen 又出现 VerticalDivider —— 恢复双栏前先读 docs/guide/版本历史.md 的 v1.1.13/v1.1.14 两条",
            source.contains("VerticalDivider("),
        )
        assertFalse(
            "MainScreen 不应再调用车载两栏布局（v1.1.14 起停用，CarHomeScreen 已删除）",
            source.contains("CarHomeScreen("),
        )
    }

    /**
     * 底部必须给车机 Dock 留死高度：DiLink 的按钮栏不在 insets 里上报（navigationBars = 0），
     * 只在 `Box` 上套 `navigationBarsPadding()` 没用，「设置」照样被压住。
     */
    @Test
    fun mainScreenReservesCarDockHeight() {
        val source = sourceFile("src/main/java/com/luckylearning/windtone/ui/MainScreen.kt").readText()
        // UI v2 阶段三：旧的 `screenWidthDp >= 840` + `CAR_DOCK_RESERVED_HEIGHT` 局部常量
        // 已收进统一密度表。契约从「MainScreen 里有这个常量」改成「MainScreen 读密度表」，
        // 因为按宽度判会在车机竖屏漏让、手机横屏白让。
        assertTrue(
            "UI v2：Dock 让位必须读 adaptiveDensity().dockReserved，不要再按屏幕宽度单独判",
            source.contains("adaptiveDensity().dockReserved"),
        )
        assertTrue(
            "根布局必须把内容抬到 bottomSafe 之上（padding(bottom = bottomSafe)）",
            Regex("""padding\(bottom = bottomSafe\)""").containsMatchIn(source),
        )
        val density = sourceFile(
            "src/main/java/com/luckylearning/windtone/ui/theme/Density.kt",
        ).readText()
        assertTrue(
            "车机两档密度表都必须保留 56dp Dock 让位（DiLink 自绘浮层，insets 报 0）",
            Regex("""dockReserved = 56\.dp""").findAll(density).count() >= 2,
        )
    }

    /**
     * 导航 V2（Ardot 终稿）：手机与车机统一底部四 Tab + 左上角点击式工具抽屉。
     *
     * 历史沿革：
     *  · v1.1.14 因「底部按钮栏压住设置 / 像后台管理界面」否决双栏；
     *  · v1.1.19 改成单栏 + 顶部横向 Tab；
     *  · v3 曾恢复左常驻导航（车机专属）；
     *  · 导航 V2 按评审终稿彻底统一：手机与车机只用同一套底部四 Tab，
     *    工具与设置收进左上角点击抽屉，不响应侧滑，不再有车机专属导航或常驻侧栏。
     * 屏幕尺寸差异只体现在密度表（列数、间距、字号、触控热区）。
     */
    @Test
    fun carAndPhoneShareBottomTabsAndClickToolDrawer() {
        val main = sourceFile("src/main/java/com/luckylearning/windtone/ui/MainScreen.kt").readText()
        listOf("BottomTabBar(", "ToolDrawer(", "NowPlayingBar(", "LibraryV2Header(", "MineScreenV2(")
            .forEach { component ->
                assertTrue(
                    "MainScreen 必须挂载导航 V2 组件 $component",
                    main.contains(component),
                )
            }
        listOf("AdaptiveNavRail(", "AdaptiveHeader(", "CarViewTabs(", ".drawerSwipe(").forEach {
            assertFalse(
                "导航 V2 不允许再出现旧导航组件或侧滑手势：$it",
                main.contains(it),
            )
        }
        assertTrue(
            "车机模式必须能立即改屏幕方向（requestedOrientation），否则开关等于没反应",
            main.contains("requestedOrientation"),
        )
        assertTrue(
            "车载分支必须由播放状态的 carMode 驱动（v1.3.107 起经 derivedStateOf 读取 playerState）",
            Regex(
                """val carMode = player\.carMode|val carMode by remember \{ derivedStateOf \{ playerState\.value\.carMode \} \}""",
            ).containsMatchIn(main),
        )

        val nav = sourceFile("src/main/java/com/luckylearning/windtone/ui/NavigationV2.kt").readText()
        listOf(
            "internal enum class MainTab(",
            "internal fun BottomTabBar(",
            "internal fun ToolDrawer(",
            "R.string.nav2_tab_discover",
            "R.string.nav2_tab_library",
            "R.string.nav2_tab_mine",
        ).forEach { anchor ->
            assertTrue("NavigationV2 缺少契约锚点 $anchor", nav.contains(anchor))
        }
        assertFalse(
            "工具抽屉只能点击打开，不得注册横向拖拽/侧滑手势",
            nav.contains("detectHorizontalDragGestures") ||
                nav.contains("horizontalDragThreshold") ||
                nav.contains("draggable("),
        )
    }

    /**
     * 导航 V2 收口（2026-12-25）：旧「我的列表」综合页下线，全部子页走新框架。
     *
     * 防回归：
     *  1. `OnlinePage` 的 MINE 分区不得再渲染 `MyListsPane`（发现页点歌单会先闪旧列表页）；
     *  2. 订阅歌单 / 歌单管理必须挂在新「我的」页；
     *  3. 在线子页统一使用 V2 顶栏，手机迷你播放条使用 Ardot 终稿的黑胶胶囊样式；
     *  4. 个人歌单详情在 Tab 内容区内下钻，不再用全屏覆盖层盖掉底部四 Tab。
     */
    @Test
    fun navigationV2DetailsStayInsideTabs() {
        val online = sourceFile("src/main/java/com/luckylearning/windtone/ui/OnlinePage.kt").readText()
        assertFalse(
            "OnlinePage 不得再组合旧「我的列表」综合页 MyListsPane",
            online.contains("MyListsPane("),
        )
        assertTrue(
            "在线子页统一使用 V2 顶栏 Nav2SubTopBar",
            online.contains("Nav2SubTopBar("),
        )
        val mine = sourceFile("src/main/java/com/luckylearning/windtone/ui/mine/MineScreenV2.kt").readText()
        assertTrue("新「我的」页必须承载歌单管理区", mine.contains("MinePlaylistsSection("))
        assertTrue("新「我的」页必须承载订阅歌单区", mine.contains("MineSubscriptionsSection("))
        assertFalse(
            "新建歌单只在头部右上角「+」保留一个入口，歌单区块不得再放重复的文字按钮",
            mine.contains("\"+ \" + stringResource(R.string.nav2_new_playlist)"),
        )
        val libraryLists = sourceFile("src/main/java/com/luckylearning/windtone/ui/LibraryLists.kt").readText()
        val opaqueDetailRoots = Regex(
            "Column\\(Modifier\\.fillMaxSize\\(\\)\\.background\\(MaterialTheme\\.colorScheme\\.background\\)\\)",
        ).findAll(libraryLists).count()
        assertTrue(
            "歌单详情 / 分组详情在 Tab 内容区下钻，根布局必须铺不透明底色（否则底下的「我的」页透出来）",
            opaqueDetailRoots >= 2,
        )
        val main = sourceFile("src/main/java/com/luckylearning/windtone/ui/MainScreen.kt").readText()
        assertTrue(
            "打开智能列表应在当前 Tab 栈压 MINE+VIRTUAL 详情（返回原路回到来源页）",
            main.contains("LxBackStack.open(lxStack, LxSection.MINE, LxDetail.VIRTUAL)"),
        )
        assertTrue(
            "在线页必须常驻组合（active 控制可见性），切 Tab 不丢歌单 / 榜单详情",
            main.contains("active = visible") && main.contains("TabTransitionHost("),
        )
        assertTrue(
            "在线页不可见时直接返回（只保留状态、不渲染不取数）",
            online.contains("if (!active) return"),
        )
        assertTrue(
            "在线页首帧就要按外部请求渲染详情（不再先画列表再滑入详情）",
            online.contains("val sheetPending = requestedSheet != null") &&
                online.contains("val sheetForUi = if (sheetPending) requestedSheet else openSheet") &&
                online.contains("val boardForUi = if (boardPending) requestedBoard else openBoard"),
        )
        val home = sourceFile("src/main/java/com/luckylearning/windtone/ui/home/HomeScreen.kt").readText()
        assertTrue(
            "发现页四标签是页内标签：由主界面托管 tab / onSelectTab，只切内容区",
            home.contains("tab: Int = 0") && home.contains("onSelectTab: (Int) -> Unit") &&
                home.contains("HomeV2CategoryChips("),
        )
        assertTrue(
            "发现页标签托管在主界面（下钻详情返回仍停在原标签）",
            main.contains("var homeTab by rememberSaveable") && main.contains("tab = homeTab"),
        )
        assertFalse(
            "发现页不得再把「歌单 / 排行榜」标签做成整页跳转",
            main.contains("onOpenOnlineSheets = { navigate(LxBackStack.select") ||
                main.contains("onOpenOnlineBoards = { navigate(LxBackStack.select"),
        )
        val nav = sourceFile("src/main/java/com/luckylearning/windtone/ui/NavigationV2.kt").readText()
        assertTrue("手机迷你播放条必须使用 Ardot 终稿 NavMiniPlayer", nav.contains("internal fun NavMiniPlayer("))
        assertTrue("迷你播放条右侧队列键打开播放队列", nav.contains("onShowQueue"))
    }

    /**
     * A-B 循环 / 逐句循环功能已按用户要求整体移除（2026-12-25）。
     * 防回归：ticker 不得再出现区间 seek，播放页 / 播放设置不得再出现 A-B 入口，
     * 实现文件也不得被加回来。
     */
    @Test
    fun abLoopFeatureIsRemoved() {
        val session = sourceFile("src/main/java/com/luckylearning/windtone/playback/PlaybackEngineSession.kt").readText()
        assertFalse("进度 ticker 不应再有区间循环 seek", session.contains("abLoop"))
        val engine = sourceFile("src/main/java/com/luckylearning/windtone/playback/PlaybackEngine.kt").readText()
        assertFalse("引擎不应再有 A-B 循环状态", engine.contains("abLoop"))
        val actions = sourceFile("src/main/java/com/luckylearning/windtone/playback/PlayerActions.kt").readText()
        assertFalse("动作接口不应再有 A-B 循环成员", actions.contains("AbLoop"))
        val player = sourceFile("src/main/java/com/luckylearning/windtone/ui/PlayerScreen.kt").readText()
        assertFalse("播放页不应再有 A-B / 逐句循环入口", player.contains("abLoop") || player.contains("loopLyricLine"))
        val sheets = sourceFile("src/main/java/com/luckylearning/windtone/ui/SheetsPlayback.kt").readText()
        assertFalse("播放设置不应再有 A-B 分组", sheets.contains("abLoop"))
        assertFalse(
            "A-B 循环实现文件应已删除",
            sourceDir("src/main/java/com/luckylearning/windtone/playback").resolve("AbLoop.kt").exists(),
        )
    }

    /**
     * v1.3.51 起不再声明无障碍服务：360 隐藏改读车机系统属性，零权限。
     *
     * 防两个回归：
     *  1. 有人把无障碍服务声明加回来（清单里重新出现 `ForegroundAppService`）；
     *  2. 属性读取的两条路（反射 / getprop）被删掉一条，失去 OEM 兼容兜底。
     */
    @Test
    fun noAccessibilityServiceIsDeclaredAndPanoReaderIsPresent() {
        val manifest = sourceFile("src/main/AndroidManifest.xml").readText()
        assertFalse(
            "v1.3.51 起不应再声明无障碍服务（隐藏 360 无需权限）",
            manifest.contains("ForegroundAppService") || manifest.contains("BIND_ACCESSIBILITY_SERVICE"),
        )
        val reader = sourceFile(
            "src/main/java/com/luckylearning/windtone/overlay/PanoStateReader.kt",
        ).readText()
        assertTrue("必须读 sys.byd.pano", reader.contains("sys.byd.pano"))
        assertTrue("getprop 兜底不能被删", reader.contains("/system/bin/getprop"))
    }

    /**
     * v1.1.29 回归：**悬浮窗服务必须订阅前台包名，不能只在判可见性时读一次 `.value`**。
     *
     * 真机反馈「名单勾了几个，但没起效，悬浮窗还在」。根因不是判定逻辑（`OverlayVisibility`
     * 单测全绿），而是**通道没接上**：检测端（无障碍服务 / UsageStats 轮询）只往
     * `ForegroundAppState.currentPkg` 写值，而状态接线（v1.1.37 重构后落在
     * `OverlayStateBinder` 的 combine 里）只有 content / editing / foreground /
     * preview / appearance 五路 ——
     * 「写包名」不产生任何一路的事件，于是切到名单应用后**没有任何东西触发重判**，
     * 只能等下一句歌词（暂停或歌词无变化时永不发生）碰巧重算。
     *
     * 这类缺陷的形态是「代码全对、就是没接上」，纯函数测试永远抓不到，
     * 所以在源码层钉一句：`currentPkg` 必须作为 combine 的输入出现。
     * ⚠️ 重构把接线搬去 [OverlayStateBinder] 时，这条断言的锚点要跟着搬家 ——
     * 否则测的是空文件，永远绿着骗人。
     */
    @Test
    fun overlayServiceSubscribesToForegroundPackage() {
        val src = sourceFile("src/main/java/com/luckylearning/windtone/overlay/OverlayStateBinder.kt").readText()
        assertTrue(
            "OverlayStateBinder 必须订阅 ForegroundAppState.currentPkg（否则按应用隐藏不生效）",
            src.contains("ForegroundAppState.currentPkg"),
        )
        assertTrue(
            "前台包名须 debounce 稳定后再进 combine；360 属性通道必须一起订阅",
            src.contains("debounce(foregroundStableMs)") &&
                src.contains("combine(visuals, stableForegroundPkg, PanoState.open)"),
        )
        assertFalse(
            "判可见性时不要再直接读 ForegroundAppState.currentPkg.value（那是快照，收不到后续变化）",
            src.contains("pkg = ForegroundAppState.currentPkg.value"),
        )
    }
}
