package com.luckylearning.windtone.overlay

import android.app.Application
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.data.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * [OverlayStateBinder] 的接线冒烟测试。
 *
 * 把引擎各路 StateFlow 合并后逐帧驱动窗口外观 / 可见性，原本埋在 LyricOverlayService 里。
 * 这里用假 Host 接住所有回调，验证：① observe() 真的订阅并消费了首帧；② 后续任意状态
 * 变化（这里切一次前台态）都会重新走 applyAppearance + applyVisibility 的接线。
 * 纯决策（可见性判定 / 行数上限）已由 OverlayVisibility / OverlayTextComposer 各自的单测覆盖。
 */
@RunWith(RobolectricTestRunner::class)
class OverlayStateBinderTest {
    private lateinit var app: Application
    private lateinit var host: FakeHost
    private lateinit var scope: CoroutineScope
    private lateinit var binder: OverlayStateBinder

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        LyricOverlayBus.clear()
        ForegroundAppState.reset()
        PanoState.reset()
        OverlayMetrics.reset()
        host = FakeHost(app)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        binder = OverlayStateBinder(host, scope, foregroundStableMs = 0L)
    }

    @After
    fun tearDown() {
        binder.dispose()
        scope.cancel()
        LyricOverlayBus.clear()
        ForegroundAppState.reset()
        PanoState.reset()
        OverlayMetrics.reset()
    }

    /**
     * 360 全景打开时收起、退出后恢复（v1.4.0）。
     *
     * 与前台包名一样，pano 状态是从第二条流写进来的 —— 不订阅它，切到 360 后
     * 就只能等下一句歌词碰巧重算，暂停 / 无歌词时永远不收起。
     */
    @Test
    fun `360 打开时收起悬浮窗，退出后恢复`() {
        LyricOverlayBus.setPreview(true)
        binder.observe()
        assertTrue("预览态下应显示悬浮窗", host.desiredVisible)

        PanoState.report(true)
        assertFalse("360 打开时应收起", host.desiredVisible)

        PanoState.report(false)
        assertTrue("360 退出后应恢复显示", host.desiredVisible)
    }

    @Test
    fun `关掉 360 隐藏开关后属性也拦不住悬浮窗`() {
        val prefs = Prefs(app)
        prefs.lyricOverlayHideWhenPano = false
        try {
            LyricOverlayBus.setPreview(true)
            binder.observe()
            PanoState.report(true)
            assertTrue("开关关闭时不应因 360 状态而隐藏", host.desiredVisible)
        } finally {
            prefs.lyricOverlayHideWhenPano = true
        }
    }

    @Test
    fun `observe 订阅后会消费首帧，驱动 applyAppearance 与 applyVisibility`() {
        binder.observe()
        assertTrue("observe 后应当消费首帧并调用 applyAppearance", host.applyAppearanceCount > 0)
        assertTrue("observe 后应当消费首帧并调用 applyVisibility", host.applyVisibilityCount > 0)
    }

    @Test
    fun `后续状态变化会重新走接线（切前台态触发一次重算）`() {
        binder.observe()
        val beforeAppearance = host.applyAppearanceCount
        LyricOverlayBus.setForeground(true)
        // v1.2.42：显隐未变时不再 applyVisibility；接线是否还在跑看 applyAppearance
        assertTrue("状态变化后应当再次调用 applyAppearance", host.applyAppearanceCount > beforeAppearance)
    }

    @Test
    fun `重复 observe 不抛异常且仍能消费状态`() {
        binder.observe()
        binder.observe() // 内部应先取消上一次订阅再重建
        LyricOverlayBus.bumpAppearance()
        assertTrue(host.applyVisibilityCount > 0)
    }

    
    @Test
    fun `显隐未变时不重复 applyVisibility`() {
        // 首帧必刷；之后仅外观版本变化、可见性不变时不应再 applyVisibility
        binder.observe()
        val afterFirst = host.applyVisibilityCount
        assertTrue("首帧应 applyVisibility", afterFirst > 0)
        LyricOverlayBus.bumpAppearance()
        assertEquals(
            "可见性未变时不应重复 applyVisibility",
            afterFirst,
            host.applyVisibilityCount,
        )
    }

    @Test
    fun `包名变化但字未变：不 renderLines 且记跳过`() {
        LyricOverlayBus.setPreview(true)
        binder.observe()
        val afterFirst = host.renderLinesCount
        assertTrue("preview first frame renders", afterFirst > 0)
        OverlayMetrics.reset()
        ForegroundAppState.report("com.example.nav")
        assertEquals(
            "same text must not re-renderLines",
            afterFirst,
            host.renderLinesCount,
        )
        val text = OverlayMetrics.summary()
        assertTrue("paint hit should count skip: $text", text.contains("跳过") && !text.contains("跳过 0 次"))
    }

    @Test
    fun `外观 bump 会再次 renderLines；状态未变不空刷`() {        // 预览态让首帧可见并走 paint（默认空内容 + 非预览会直接藏窗，不 render）
        LyricOverlayBus.setPreview(true)
        binder.observe()
        val afterFirst = host.renderLinesCount
        assertTrue("预览首帧应 renderLines", afterFirst > 0)
        val geoFirst = host.geometryCount
        assertTrue("首帧应 updateGeometryReport", geoFirst > 0)
        LyricOverlayBus.bumpAppearance()
        assertTrue("外观 bump 应再 renderLines", host.renderLinesCount > afterFirst)
        // 同值再 setForeground：StateFlow 去重，接线不应空转加计
        val beforeFg = host.renderLinesCount
        LyricOverlayBus.setForeground(false)
        LyricOverlayBus.setForeground(false)
        assertEquals(
            "foreground 同值不应额外 renderLines",
            beforeFg,
            host.renderLinesCount,
        )
    }

    /**
     * A-OV1：内容对象没换、四个标量也没变时，应当**一次字符串指纹都不拼**就判定「不用刷」。
     *
     * 这条路径由「前台包名反复跳动但歌词不变」触发（车机上 avc / 地图来回切就是这种）。
     * 断言方式：让前台包名在两个都不在名单里的值之间跳 4 次（每次都会重新跑一遍 collect），
     * 期间 renderLines 必须一次都不加，而跳过计数正好加 4。
     */
    @Test
    fun `同内容重入只记跳过，不重复刷字（A-OV1 快速判同）`() {
        LyricOverlayBus.setPreview(true)
        binder.observe()
        val rendersAfterFirstFrame = host.renderLinesCount
        assertTrue("预览首帧应 renderLines", rendersAfterFirstFrame > 0)

        OverlayMetrics.reset()
        repeat(4) { i ->
            ForegroundAppState.report(if (i % 2 == 0) "com.byd.launchermap" else "com.byd.sr")
        }

        assertEquals(
            "内容未变时不应重复 renderLines",
            rendersAfterFirstFrame,
            host.renderLinesCount,
        )
        val summary = OverlayMetrics.summary()
        assertTrue("应记录 4 次跳过，实际：$summary", summary.contains("跳过 4 次"))
        assertTrue("不应出现刷字计数增长，实际：$summary", summary.contains("刷字 0 次"))
    }

    /** A-OV2：每帧判定都要计数，否则诊断里看不出「判定 → 重算 → 变化」的收敛关系 */
    @Test
    fun `显隐判定每帧计数（A-OV2）`() {
        binder.observe()
        val summary = OverlayMetrics.summary()
        assertTrue("应输出显隐判定次数，实际：$summary", summary.contains("显隐判定"))
        assertTrue("判定次数应大于 0，实际：$summary", !summary.contains("显隐判定 0 次"))
    }

private class FakeHost(app: Application) : OverlayStateBinder.Host {
        var applyAppearanceCount = 0
        var applyVisibilityCount = 0
        private val prefs = Prefs(app)

        override val container = FrameLayout(app)
        override val lyricView = TextView(app)
        override val layoutParams = null
        override var screenInteractive = true
        override var editing = false
        override var pendingPositionSave = false
        override var desiredVisible = false

        override fun prefs() = prefs

        /**
         * 行数自适应在服务里算（要 dp / 字号 / 屏幕尺寸），替身直接返回用户档位；
         * 「自动」= 0 在这里换成 3，模拟「高度也是自动」时的兜底值。
         */
        override fun resolveLineCount(prefs: Prefs, full: Boolean): Int {
            val configured = prefs.lyricOverlayLines
            return if (configured > 0) configured else OverlayLineFit.STRIP_FALLBACK_LINES
        }

        override fun applyAppearance(p: Prefs) {
            applyAppearanceCount++
        }

        override fun syncForegroundTracking(hiddenApps: Set<String>, logEnabled: Boolean) {}
        override fun applyVisibility() {
            applyVisibilityCount++
        }

        override fun applyTitle(content: LyricOverlayBus.Content, p: Prefs) = false
        override fun applyPosition() {}
        var renderLinesCount = 0
        var geometryCount = 0

        override fun renderLines(
            tv: TextView,
            lines: List<OverlayTextComposer.StyledLine>,
            emphasize: Boolean,
            full: Boolean,
        ): Boolean {
            renderLinesCount++
            return true
        }

        override fun renderWordSpan(progressMs: Long): Boolean = false

        override fun updateGeometryReport() { geometryCount++ }
        override fun refreshModeChrome() {}
        override fun armEditingTimeout() {}
        override fun cancelEditingTimeout() {}
    }
}
