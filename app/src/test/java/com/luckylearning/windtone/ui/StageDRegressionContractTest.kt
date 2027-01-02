package com.luckylearning.windtone.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 「全面极致审查」阶段 D 的源码级回归契约。
 *
 * 这些缺陷的共同点：编译、lint 与既有单测都能通过，但真机/车机上会表现为
 * 崩溃（未捕获的 ActivityNotFoundException）、ANR（点击时主线程 fork 子进程）、
 * 静默丢数据（多实例覆盖写存档）或退出时 native 崩溃（先释放播放器依赖的资源）。
 * 因此把关键结构钉在源码层，防止后续重构悄悄改回去。
 */
class StageDRegressionContractTest {

    private fun source(relative: String): File =
        listOf(File(relative), File("app/$relative")).firstOrNull { it.isFile }
            ?: error("找不到 $relative（当前目录 ${File(".").absolutePath}）")

    private fun src(path: String): String =
        source("src/main/java/com/luckylearning/windtone/$path").readText()

    @Test
    fun heavyProbeWorkStaysOffMainThread() {
        val s = src("ui/SettingsSystemPages.kt")
        assertFalse(
            "logcat 探测会 fork 子进程并 waitFor，必须包在 withContext(Dispatchers.IO) 里",
            s.contains("scope.launch { logcatProbe = ForegroundAppDetector.logcatReadable() }"),
        )
        assertTrue(
            "logcat 探测应在 IO 线程执行",
            s.contains("logcatProbe = withContext(Dispatchers.IO) {"),
        )
        assertTrue(
            "车机排障报告（ForegroundProbe.collect 会 fork logcat/getprop）必须整体放在 IO",
            s.contains("val (report, path) = withContext(Dispatchers.IO) {"),
        )
        assertFalse(
            "不得在 onClick 主线程里同步调用 ForegroundProbe.collect",
            s.contains("val facts = ForegroundProbe.collect(context)\n                val report"),
        )
    }

    @Test
    fun coroutineCancellationIsRethrownInUiCollectors() {
        val lyrics = src("ui/LyricsPane.kt")
        assertTrue(
            "歌词自动滚动协程捕获 Throwable 时必须先重抛 CancellationException",
            lyrics.contains("catch (ce: kotlinx.coroutines.CancellationException)"),
        )
        val sources = src("ui/OnlineSourcesPane.kt")
        assertTrue(
            "音源导入协程捕获 Throwable 时必须先重抛 CancellationException",
            sources.contains("catch (ce: kotlinx.coroutines.CancellationException)"),
        )
    }

    @Test
    fun playbackServiceReleasesPlayerBeforeItsDependencies() {
        val s = src("playback/PlaybackService.kt")
        val destroy = s.substring(s.indexOf("override fun onDestroy()"))
            .lineSequence()
            .filterNot { it.trimStart().startsWith("//") }
            .joinToString("\n")
        val playerRelease = destroy.indexOf("session.player.release()")
        val cacheRelease = destroy.indexOf("OnlineMediaCache.release()")
        val audioFxRelease = destroy.indexOf("AudioFx.release()")
        val parallelRelease = destroy.indexOf("ParallelDownloadRegistry.setCurrentKey(null)")
        assertTrue("onDestroy 必须显式释放会话播放器", playerRelease >= 0)
        assertTrue("播放器必须先于 SimpleCache 释放", playerRelease < cacheRelease)
        assertTrue("播放器必须先于 AudioFx 释放", playerRelease < audioFxRelease)
        assertTrue("播放器必须先于并行分片通道释放", playerRelease < parallelRelease)
        assertTrue(
            "延迟清占位标记的 Runnable 要在 onDestroy 撤销",
            s.contains("bootFinishCleanup?.let") && s.contains("removeCallbacks(it)"),
        )
    }

    @Test
    fun parallelDownloadOpensFileLazilyAndDegradesSafely() {
        val s = src("playback/parallel/ParallelDownload.kt")
        assertFalse(
            "不得在构造器里就地 RandomAccessFile，否则目录不可用时异常会冒到 DataSource.open",
            s.contains("private val reader = RandomAccessFile(file, \"rw\")"),
        )
        assertTrue("读句柄应延迟打开", s.contains("private var reader: RandomAccessFile? = null"))
        assertTrue("关闭后读取应抛 IOException 而不是操作已关闭句柄", s.contains("if (readerClosed) throw IOException"))
        val reg = src("playback/parallel/ParallelDownloadRegistry.kt")
        assertTrue(
            "并行分片构造 / 启动失败必须降级为 null（退回单连接）",
            reg.contains("}.getOrNull()") && reg.contains("并行分片初始化失败"),
        )
    }

    @Test
    fun defensiveFixesStayInPlace() {
        assertTrue(
            "measureLatency 候选为空时不得抛 NoSuchElementException",
            src("data/UpdateChecker.kt").contains("checkCandidates(route).firstOrNull() ?: return null"),
        )
        val focus = src("playback/StandardFocusResume.kt")
        assertTrue(
            "注销耳机广播失败不能打断取消流程",
            focus.contains("noisyRegistered") && focus.contains("runCatching { context.unregisterReceiver(noisyReceiver) }"),
        )
        val main = src("ui/MainScreen.kt")
        assertTrue(
            "深度扫描设置跳转必须兜住 ActivityNotFoundException 并有详情页兜底",
            main.contains("val opened = runCatching {") &&
                main.contains("android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS"),
        )
        val store = src("data/online/OnlineTrackStore.kt")
        assertTrue(
            "在线曲目存档必须进程内共享一份状态，避免多实例互相覆盖写",
            store.contains("private fun sharedState(path: String)") && store.contains("synchronized(st.lock)"),
        )
    }
}
