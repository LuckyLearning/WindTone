package com.luckylearning.windtone.diag

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.state.LibraryUiState
import com.luckylearning.windtone.ui.AppStrings
import com.luckylearning.windtone.state.OverlayUiState
import com.luckylearning.windtone.state.PlayerUiState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 诊断包的版式与内容（v1.1.88；i18n 第 24 批外壳走 `dr_*`）。
 *
 * 这份文本是**唯一**的回传载体：用户在车机上问「为什么」，我们只能靠它判断。
 * 所以这里锁三件事：
 *  1. 七个小节一个都不能少（少一节就少一条排查线索）；
 *  2. 空数据要给出可读的占位，而不是空白或 null；
 *  3. 不能把 URL / token 这类东西带出去（只报音源类型）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "zh-rCN")
class DiagnosticsReportTest {

    private val context: Application = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        AppStrings.init(context)
    }

    private fun report(): String = DiagnosticsReport.build(
        DiagnosticsReport.collect(
            context = context,
            player = PlayerUiState(),
            overlay = OverlayUiState(),
            library = LibraryUiState(),
        ),
    )

    @Test
    fun `七个小节齐全`() {
        val text = report()
        listOf("[环境]", "[权限]", "[播放]", "[悬浮窗]", "[曲库]", "=== 听风 · 前台识别排障报告 ===", "[事件日志")
            .forEach { assertTrue("缺少小节：$it", text.contains(it)) }
    }

    @Test
    fun `空数据给出占位而不是空白`() {
        val text = report()
        assertTrue(text.contains("曲目：（无）"))
        assertTrue(text.contains("音源：（无）"))
        assertTrue(text.contains("状态：（空）") || text.contains("状态：—") || text.contains("状态："))
    }

    @Test
    fun `不打印完整 URL，只报音源类型`() {
        val text = report()
        assertFalse("诊断包不应出现 http 链接", text.contains("http://"))
        assertFalse(text.contains("https://"))
        assertFalse(text.contains("token", ignoreCase = true))
    }

    @Test
    fun `报告里有安装包签名一行`() {
        assertTrue(report().contains("安装包签名："))
    }

    @Test
    fun `事件日志为空时说明原因`() {
        DiagLog.clear()
        val text = report()
        assertTrue(text.contains("（空：进程刚启动"))
    }

    @Test
    fun `事件日志按时间顺序带标签`() {
        DiagLog.clear()
        DiagLog.log("FG", "前台 → com.a")
        DiagLog.log("OVERLAY", "可见性 隐藏（前台=com.a）")
        val text = report()
        assertTrue(text.contains("[FG] 前台 → com.a"))
        assertTrue(text.contains("[OVERLAY] 可见性 隐藏（前台=com.a）"))
        val fg = text.indexOf("[FG]")
        val overlay = text.indexOf("[OVERLAY]")
        assertTrue("旧事件应排在前面", fg < overlay)
    }

    @Test
    fun `含性能与播放质量两段`() {
        val text = report()
        assertTrue("缺性能段", text.contains("[性能]"))
        assertTrue("缺播放质量段", text.contains("[播放质量]"))
    }

    @Test
    fun `含一键取证与 mapping 版本`() {
        val text = report()
        assertTrue(text.contains("[一键取证]"))
        assertTrue(text.contains("adb"))
        assertTrue(text.contains("mapping-v") || text.contains("mapping："))
    }

    /**
     * v1.2.12 新增 `[内存]` 段。
     *
     * 这一段是车机上唯一能量化内存的入口（那类设备不给 adb），所以**字段名也要锁住** ——
     * 改名字等于让历史回传的包与新包无法对比。
     */
    @Test
    fun `含场景段且字段齐全`() {
        val text = report()
        assertTrue("缺场景段", text.contains("[场景]"))
        assertTrue("缺当前", text.contains("当前："))
        assertTrue("缺冷启动计划", text.contains("冷启动计划："))
        assertTrue("缺 Prefs.sceneId", text.contains("Prefs.sceneId："))
        assertTrue("缺 Prefs.sceneStash", text.contains("Prefs.sceneStash："))
        assertTrue("缺最近切换", text.contains("最近切换"))
        assertTrue(text.indexOf("[播放]") < text.indexOf("[场景]"))
        assertTrue(text.indexOf("[场景]") < text.indexOf("[悬浮窗]"))
    }

    @Test
    fun `含内存画像段且指标齐全`() {
        val text = report()
        assertTrue("缺内存段", text.contains("[内存]"))
        assertTrue("缺 Java 堆", text.contains("Java 堆："))
        assertTrue("缺 native 堆", text.contains("native 堆："))
        assertTrue("缺系统可用", text.contains("系统可用："))
        assertTrue("缺位图缓存", text.contains("封面位图缓存："))
        assertTrue("缺原始缓存", text.contains("封面原始缓存："))
        assertTrue("缺命中率", text.contains("命中 "))
        // 段位顺序：内存段必须在 [权限] 之前，否则在长报告里会被翻页漏看
        assertTrue(text.indexOf("[内存]") < text.indexOf("[权限]"))
    }


    @Test
    fun `含软EQ段且字段齐全`() {
        val text = report()
        assertTrue("缺软EQ段", text.contains("[软EQ]"))
        assertTrue("缺相位", text.contains("相位："))
        assertTrue("缺 Prefs.softEqUserConfirm", text.contains("Prefs.softEqUserConfirm："))
        assertTrue("缺曲线", text.contains("曲线："))
        assertTrue("缺 SoftEqSpike", text.contains("SoftEqSpike.ENABLED："))
        assertTrue("缺 soft_eq_user_confirm 键名", text.contains("soft_eq_user_confirm"))
        // 段位：场景之后、悬浮窗之前（E5）
        assertTrue(text.indexOf("[场景]") < text.indexOf("[软EQ]"))
        assertTrue(text.indexOf("[软EQ]") < text.indexOf("[悬浮窗]"))
    }

    @Test
    fun `prune 只清理超出上限的 diag 文件且不误删 fg_probe 文件`() {
        val dir = java.nio.file.Files.createTempDirectory("diag_prune_test").toFile()
        try {
            val probe = java.io.File(dir, "fg_probe_20260101_000001.txt").apply {
                writeText("probe")
                setLastModified(1_000L)
            }
            val d1 = java.io.File(dir, "diag_20260101_000001.txt").apply {
                writeText("1")
                setLastModified(2_000L)
            }
            val d2 = java.io.File(dir, "diag_20260101_000002.txt").apply {
                writeText("2")
                setLastModified(3_000L)
            }
            val d3 = java.io.File(dir, "diag_20260101_000003.txt").apply {
                writeText("3")
                setLastModified(4_000L)
            }
            val d4 = java.io.File(dir, "diag_20260101_000004.txt").apply {
                writeText("4")
                setLastModified(5_000L)
            }

            DiagnosticsReport.prune(dir)

            assertTrue("fg_probe 文件绝不能被 diag 清理误删", probe.exists())
            assertFalse("最旧的 diag 文件应被淘汰", d1.exists())
            assertTrue(d2.exists())
            assertTrue(d3.exists())
            assertTrue(d4.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

}
