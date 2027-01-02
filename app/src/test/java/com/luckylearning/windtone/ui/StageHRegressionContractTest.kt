package com.luckylearning.windtone.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 「极致打磨」阶段 H 的源码级回归契约（I/O 边界 / 并发 / 本地化向）。
 *
 * 这一批修复同样不会让功能测试变红：改回去照常编译、界面照常跑。
 * 把结构钉在源码层，防止后来者又把「整份文件读进内存」「Locale 依赖时间戳」
 * 「失败留半截文件」「每次调用重编译一堆正则」抄回来。
 */
class StageHRegressionContractTest {

    private fun source(relative: String): File =
        listOf(File(relative), File("app/$relative")).firstOrNull { it.isFile }
            ?: error("找不到 $relative（当前目录 ${File(".").absolutePath}）")

    private fun src(path: String): String =
        source("src/main/java/com/luckylearning/windtone/$path").readText()

    private fun between(text: String, startMarker: String, endMarker: String): String {
        val start = text.indexOf(startMarker)
        val end = text.indexOf(endMarker, start + startMarker.length)
        assertTrue("找不到 $startMarker … $endMarker", start >= 0 && end > start)
        return text.substring(start, end)
    }

    @Test
    fun exportLyricsTimestampIsLocaleIndependent() {
        val s = src("ui/PlayerViewModel.kt")
        assertTrue("导出歌词应走可单测的 buildExportLrc", s.contains("buildExportLrc("))
        val body = between(s, "internal fun buildExportLrc(", "\n}")
        assertFalse(
            "不得用依赖默认 Locale 的 .format() 写 LRC 时间戳",
            body.contains("]\".format(") || body.contains("]%s\".format("),
        )
        assertTrue(
            "LRC 时间戳必须固定 Locale.US（与 OnlineSongSaver.lrcTime 同口径）",
            body.contains("String.format(Locale.US"),
        )
    }

    @Test
    fun userFileImportsAreBounded() {
        val dialog = src("ui/PlaylistManageDialogs.kt")
        val importStart = dialog.indexOf("internal fun PlaylistImportDialog(")
        assertTrue("找不到 PlaylistImportDialog", importStart > 0)
        val importDialog = dialog.substring(importStart)
        assertFalse(
            "歌单备份文件不得用 readText() 无上限整份读入",
            importDialog.contains(".readText()"),
        )
        assertTrue("歌单备份文件必须走有界读取", importDialog.contains("readUtf8Capped("))
        assertTrue("读失败 / 超限必须有用户可见提示", importDialog.contains("pl_import_read_failed"))

        val eq = src("ui/EqSheetPages.kt")
        val importStart2 = eq.indexOf("ActivityResultContracts.OpenDocument()")
        assertTrue("找不到 EQ 导入入口", importStart2 > 0)
        val region = eq.substring(importStart2, minOf(eq.length, importStart2 + 1500))
        assertFalse("EQ 预设导入不得用 readBytes() 无上限整份读入", region.contains("readBytes()"))
        assertTrue("EQ 预设导入必须走有界读取", region.contains("readUtf8Capped("))

        val backup = src("data/PlaylistBackup.kt")
        assertTrue("封面复制必须有字节上限", backup.contains("MAX_COVER_COPY_BYTES"))
        val store = between(backup, "private class CoverStore(", "    }\n\n    /**")
        assertTrue("封面复制必须有界", store.contains("copyCapped("))
        assertTrue("超限 / 失败必须清理半截文件", store.contains("out.delete()"))
    }

    @Test
    fun songIndexIsThreadSafeForCrossThreadWrites() {
        val s = src("data/SongIndex.kt")
        assertTrue(
            "idByUri 必须有并发安全的读（无锁 idOf(song) 会与 IO 线程 remember 竞争）",
            s.contains("ConcurrentHashMap<String, Long>"),
        )
        val statesStart = s.indexOf("@Synchronized\n    fun replaceStates(")
        val statesEnd = s.indexOf("fun lyricOffsetOf(", statesStart)
        assertTrue("找不到状态写方法段", statesStart > 0 && statesEnd > statesStart)
        val states = s.substring(statesStart, statesEnd)
        for (fn in listOf("fun replaceStates(", "fun transformStates(", "fun bump(", "fun dropStates(", "fun clearStates(")) {
            assertTrue(
                "$fn 必须 @Synchronized（读旧整表→写新整表是原子操作）",
                states.contains("@Synchronized\n    $fn"),
            )
        }
    }

    @Test
    fun updateCheckerPlainNotesReusesCompiledRegexes() {
        val s = src("data/UpdateChecker.kt")
        val body = between(s, "fun plainNotes(raw: String): String {", "/** 去掉 HTML 标签")
        assertFalse("plainNotes 不得每次调用重新编译正则", body.contains("Regex("))
        assertTrue("正则模式应提升为对象常量", s.contains("private val RE_HTML_ROW = Regex("))
        assertTrue("HTML 实体解码同样复用常量", s.contains("private val RE_ENTITY = Regex("))
    }
}
