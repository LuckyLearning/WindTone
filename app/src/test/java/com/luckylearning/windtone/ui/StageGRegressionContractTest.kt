package com.luckylearning.windtone.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 「极致打磨」阶段 G 的源码级回归契约（健壮性 / 去重向）。
 *
 * 这一批改动同样不会让功能测试变红：改回去照常编译。把结构钉在源码层，
 * 避免后来者把「短连接各抄一份」「runCatching 吞取消」「写失败假装成功」再抄回来。
 */
class StageGRegressionContractTest {

    private fun source(relative: String): File =
        listOf(File(relative), File("app/$relative")).firstOrNull { it.isFile }
            ?: error("找不到 $relative（当前目录 ${File(".").absolutePath}）")

    private fun src(path: String): String =
        source("src/main/java/com/luckylearning/windtone/$path").readText()

    @Test
    fun tileAndWidgetShareSingleControllerConnection() {
        val helper = src("playback/MediaControllerSession.kt")
        assertTrue("共享连接应构造 SessionToken + MediaController", helper.contains("MediaController.Builder("))
        assertTrue("失败 / 超时必须释放 future", helper.contains("MediaController.releaseFuture("))
        val callers = listOf(
            "tile/PlaybackTileService.kt",
            "tile/FavoriteTileService.kt",
            "tile/NextTrackTileService.kt",
            "widget/MusicWidgetProvider.kt",
        )
        for (f in callers) {
            val s = src(f)
            assertFalse("$f 不应各自构造 MediaController（应走 MediaControllerSession）", s.contains("MediaController.Builder("))
            assertFalse("$f 不应各自释放 future（应走 Session.release）", s.contains("MediaController.releaseFuture("))
            assertTrue("$f 应使用共享连接", s.contains("MediaControllerSession.connect("))
            assertTrue("$f 用完必须释放会话", s.contains(".release()"))
        }
    }

    @Test
    fun voiceCancellationIsNotSwallowed() {
        val executor = src("voice/BydVoiceExecutor.kt")
        assertFalse(
            "在线兜底不得用会吞掉 CancellationException 的 runCatching",
            executor.contains("val onlineHits = runCatching {"),
        )
        assertTrue("应使用 runCatchingCancellable", executor.contains("runCatchingCancellable"))

        val bridge = src("voice/BydVoiceBridge.kt")
        val start = bridge.indexOf("private fun executeCommand(")
        val end = bridge.indexOf("private fun executorFor(", start)
        assertTrue("找不到 executeCommand", start > 0 && end > start)
        val body = bridge.substring(start, end)
        assertFalse("executeCommand 不得用 runCatching 包住挂起调用", body.contains("runCatching {"))
        assertTrue("必须显式重抛取消异常", body.contains("CancellationException"))
    }

    @Test
    fun trackStoreKeepsDurabilityOnWriteFailure() {
        val s = src("data/online/OnlineTrackStore.kt")
        assertTrue(
            "appendLocked 应返回是否落盘成功",
            s.contains("private fun appendLocked(st: SharedState, ops: List<Op>): Boolean"),
        )
        assertTrue(
            "追加失败必须退回整表快照",
            s.contains("val appended = appendLocked(st, ops)") && s.contains("if (!appended"),
        )
        assertTrue("只有真的写进日志才计条数", s.contains("if (ok) st.journalRecords += ops.size"))

        val compactStart = s.indexOf("private fun compactLocked(")
        val compactEnd = s.indexOf("private class SharedState", compactStart)
        assertTrue("找不到 compactLocked", compactStart > 0 && compactEnd > compactStart)
        val compact = s.substring(compactStart, compactEnd)
        assertTrue("快照写失败不得清零日志计数", compact.contains("if (!wrote)"))
        assertTrue(
            "只有日志确实删掉后才清零计数",
            compact.contains("if (!journal.exists()) st.journalRecords = 0"),
        )
    }

    @Test
    fun audioSaveChecksCacheBeforeCreatingTargetDocument() {
        val s = src("playback/OnlineSongSaver.kt")
        val start = s.indexOf("private fun copyToDirectory(")
        val end = s.indexOf("private fun metaOf(", start)
        assertTrue("找不到 copyToDirectory", start > 0 && end > start)
        val body = s.substring(start, end)
        val cacheAt = body.indexOf("OnlineMediaCache.cacheForPrefetch(context)")
        val createAt = body.indexOf("DocumentsContract.createDocument(")
        assertTrue("copyToDirectory 应使用缓存与 SAF 创建文档", cacheAt > 0 && createAt > 0)
        assertTrue(
            "必须先确认缓存可用再创建目标文档，否则会在下载目录留下 0 字节同名文件并被当成已下载",
            cacheAt < createAt,
        )
        assertTrue("创建后的失败路径必须删除目标文档", body.contains("if (!ok) docUri?.let"))
    }

    @Test
    fun lrcTimestampIsLocaleIndependent() {
        val s = src("playback/OnlineSongSaver.kt")
        val start = s.indexOf("private fun lrcTime(")
        val end = s.indexOf("internal fun sanitizeFileName(", start)
        assertTrue("找不到 lrcTime", start > 0 && end > start)
        val body = s.substring(start, end)
        assertTrue("LRC 时间戳必须固定 Locale.US", body.contains("String.format(Locale.US"))
        assertFalse("不得用依赖默认 Locale 的 .format() 写时间戳", body.contains("]\".format("))

        assertTrue("文件名非法字符正则应提升为对象级常量", s.contains("UNSAFE_FILE_CHARS = Regex("))
        val sanitizeStart = s.indexOf("internal fun sanitizeFileName(")
        val sanitizeEnd = s.indexOf("internal fun extensionOf(", sanitizeStart)
        assertTrue("找不到 sanitizeFileName", sanitizeStart > 0 && sanitizeEnd > sanitizeStart)
        val sanitize = s.substring(sanitizeStart, sanitizeEnd)
        assertFalse("sanitizeFileName 不得每次调用新建 Regex", sanitize.contains("Regex("))
    }

    @Test
    fun lockScreenLrcCacheKeysByIdentity() {
        val s = src("lyrics/LockScreenLyricPublisher.kt")
        assertFalse("不得用 identityHashCode 拼会碰撞的缓存键", s.contains("identityHashCode"))
        assertTrue(
            "缓存应为不可变（歌词对象 + 文本）对，按引用命中",
            s.contains("private class LrcCache(") && s.contains("it.lyrics === lyrics"),
        )
    }
}
