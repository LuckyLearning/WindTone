package com.luckylearning.windtone.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.3.113「下载更新弹窗被改坏」的源码级回归契约。
 *
 * v1.3.110 的「全局动效打磨」（9004b5a0）一次性改了三处结构：
 *  1. `AppDialog` 从 M3 `AlertDialog` 换成自绘 `Dialog` + `AnimatedVisibility`，
 *     把 60+ 调用点（无一显式传 `properties`）的默认宽度、点外部关闭、insets
 *     与 dismiss 时序全部改掉，外层 `verticalScroll` 还和调用方 `text` 内的滚动嵌套；
 *  2. `LinearProgressIndicator` 换成自绘 `AppLinearProgress`，后者没有默认高度，
 *     只传 `fillMaxWidth()` 的调用点进度条被压成 0 高；
 *  3. `MainScreen` 用 `AnimatedContent` 包住整棵曲库主内容，切换选择态时双份重内容树。
 *
 * 这些缺陷的形态是「编译、lint、纯函数测试全绿，只有真机界面坏」，所以在源码层
 * 把关键结构钉死，防止再次「顺手打磨」时悄悄改回去。
 */
class DialogRegressionContractTest {

    private fun source(relative: String): File =
        listOf(File(relative), File("app/$relative")).firstOrNull { it.isFile }
            ?: error("找不到 $relative（当前目录 ${File(".").absolutePath}）")

    private fun ui(name: String): String =
        source("src/main/java/com/luckylearning/windtone/ui/$name").readText()

    @Test
    fun appDialogKeepsMaterial3Semantics() {
        val src = ui("AppOverlays.kt")
        assertTrue("AppDialog 必须回到经过线上验证的 M3 AlertDialog", src.contains("AlertDialog("))
        assertFalse(
            "AppDialog 不得再自绘 Dialog：60+ 调用点都依赖 M3 的 DialogProperties 默认值",
            Regex("""\bDialog\(""").containsMatchIn(src),
        )
        assertFalse(
            "AppDialog 不得再叠外层 verticalScroll：调用方 text 内自带滚动容器会形成嵌套滚动",
            src.contains("import androidx.compose.foundation.verticalScroll"),
        )
        assertFalse(
            "AppDialog 不得再用 shown + delay 的延迟 dismiss 状态机",
            src.contains("rememberUpdatedState") || src.contains("kotlinx.coroutines.delay"),
        )
        assertTrue("流畅模式视觉降级必须保留", src.contains("LocalSmoothFlags.current.fxOff"))
    }

    @Test
    fun linearProgressHasDefaultHeight() {
        val src = ui("MotionKit.kt")
        assertTrue(
            "AppLinearProgress 必须有默认高度，否则只传 fillMaxWidth() 的调用点进度条为 0 高、不可见",
            src.contains("defaultMinSize(minHeight = 4.dp)"),
        )
        assertFalse(
            "dialogEnter / dialogExit 随 AppDialog 回退已无引用，不应留死代码",
            src.contains("internal fun dialogEnter") || src.contains("internal fun dialogExit"),
        )
        val dialogs = ui("SettingsDialogs.kt")
        assertTrue(
            "下载更新弹窗的进度条必须带语义标签，供 UpdateDialogUiTest 断言可见高度",
            dialogs.contains("testTag = \"update-download-progress\""),
        )
    }

    @Test
    fun sheetDismissEffectDoesNotRestartOnFlagChange() {
        val src = ui("AppSheet.kt")
        assertTrue("弹层退场必须有一次性的 shown 驱动协程", src.contains("LaunchedEffect(shown)"))
        assertFalse(
            "退场协程不得把 navInstant 放进 key：流畅开关在退场途中变化会重复回调 onDismissRequest",
            src.contains("LaunchedEffect(shown, navInstant)"),
        )
    }

    @Test
    fun libraryListIsNotWrappedInAnimatedContent() {
        val src = ui("MainScreen.kt")
        assertFalse(
            "曲库主内容不得被 AnimatedContent 包裹（过渡期双份重内容树，掉帧与状态冲突）",
            src.contains("label = \"library-selection\""),
        )
        assertTrue("曲库主内容必须仍常驻组合", src.contains("listArea()"))
    }

    @Test
    fun controlLevelMotionsHonorSmoothInstant() {
        val kit = ui("MotionKit.kt")
        assertTrue(
            "控件级动效必须统一读流畅即时标志（v1.3.107 要求全端起效、无卡顿拖影）",
            kit.contains("private fun instantSwap()"),
        )
        assertTrue(
            "AnimatedIcon 的图标交换必须收敛到即时",
            kit.contains("iconSwapTransform(instant || instantNow)"),
        )
        val branches = Regex("val instantNow = instantSwap\\(\\)").findAll(kit).count()
        assertTrue(
            "AnimatedIcon / AnimatedTintText / AnimatedTabIndicator / AnimatedTintIcon 均需即时分支，实际 $branches",
            branches >= 4,
        )
        val snaps = Regex("if \\(instantNow\\) snap\\(\\)").findAll(kit).count()
        assertTrue(
            "颜色 / 指示条插值必须有即时 snap 分支，不能只依赖系统动画缩放，实际 $snaps",
            snaps >= 3,
        )
        val parts = ui("MainScreenParts.kt")
        assertFalse(
            "选中计数高频变化不得用 AnimatedContent 交叉淡入淡出（文字缩放重影 + 行抖动）",
            parts.contains("label = \"selection-count\""),
        )
        assertTrue("选中计数必须仍是稳定单行文本", parts.contains("ms_selected_count"))
    }
}
