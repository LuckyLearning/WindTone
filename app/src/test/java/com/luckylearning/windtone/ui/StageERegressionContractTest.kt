package com.luckylearning.windtone.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 「极致打磨」阶段 E 的源码级回归契约（性能向）。
 *
 * 这一批改动的收益都是**量级小但确定**的：正则编译次数、排序比较器里的重复归一、
 * 整份存档 JSON 的多余重写、后台仍在收集的 StateFlow。它们不会让功能测试变红 ——
 * 改回去也照常编译、照常通过 —— 所以只能把结构钉在源码层。
 */
class StageERegressionContractTest {

    private fun source(relative: String): File =
        listOf(File(relative), File("app/$relative")).firstOrNull { it.isFile }
            ?: error("找不到 $relative（当前目录 ${File(".").absolutePath}）")

    private fun src(path: String): String =
        source("src/main/java/com/luckylearning/windtone/$path").readText()

    @Test
    fun failoverHoistsRegexAndPrecomputesRankKeys() {
        val s = src("data/online/OnlineFailover.kt")
        // 三条归一 / 分词正则各自只允许出现一处，且都必须是对象级的 private val
        assertEquals(
            "归一/分词正则应只在对象级编译 3 次（BRACKET_SUBTITLE / PUNCT_SPACE / ARTIST_SEPARATOR）",
            3,
            s.lines().count { it.contains("= Regex(") },
        )
        assertFalse(
            "normalize/tokens 不得在调用时新建 Regex",
            s.contains("replace(Regex(") || s.contains("split(Regex("),
        )
        // 排序键预计算：比较器里不能再调用 titleScore / tokens
        val sortStart = s.indexOf("ranked.sortWith(")
        assertTrue("rankCandidates 应先把候选打成带排序键的中间结果再排序", sortStart > 0)
        val sortEnd = s.indexOf(")", s.indexOf("durationDelta", sortStart))
        val comparator = s.substring(sortStart, sortEnd)
        assertFalse("比较器里不得再调用 titleScore（每次比较都会重做归一）", comparator.contains("titleScore"))
        assertFalse("比较器里不得再调用 tokens（每次比较都会重切歌手）", comparator.contains("tokens("))
        assertTrue("候选的排序键应预先算好为 Ranked", s.contains("private class Ranked("))
    }

    @Test
    fun failoverPersistsOnlyAfterResolveSucceeds() {
        val s = src("data/online/OnlineFailover.kt")
        val resolveAt = s.indexOf("val resolved = OnlineResolver.resolve(track, preferred)")
        val putAt = s.indexOf("runCatching { store.put(track) }")
        assertTrue("换源必须仍会写入源内档案", resolveAt > 0 && putAt > 0)
        assertTrue(
            "store.put 必须晚于 resolve 成功：每 put 一次就整份重写 online_tracks.json，" +
                "给解析失败的候选落盘只有 IO 成本",
            putAt > resolveAt,
        )
    }

    @Test
    fun lyricUnescapeReusesCompiledRegex() {
        val s = src("data/online/OnlineLyrics.kt")
        assertFalse("unescapeHtml 每次调用都新建 Regex 会重复编译", s.contains("replace(Regex("))
        assertTrue("数字实体正则应提升为对象级常量", s.contains("HTML_DEC_ENTITY = Regex("))
        assertTrue("十六进制实体正则应提升为对象级常量", s.contains("HTML_HEX_ENTITY = Regex("))
        assertTrue("反转义仍要同时处理两种数字实体", s.contains(".replace(HTML_DEC_ENTITY)") && s.contains(".replace(HTML_HEX_ENTITY)"))
    }

    @Test
    fun downloadedTitleUsesHoistedRegex() {
        val s = src("data/DownloadedSongs.kt")
        assertTrue("身份哈希后缀正则应提升为对象级常量", s.contains("HASH_SUFFIX = Regex("))
        assertTrue("displayTitle 应复用预编译正则", s.contains("base.replace(HASH_SUFFIX"))
        assertFalse("displayTitle 不得在调用时新建 Regex", s.contains("replace(Regex("))
    }

    @Test
    fun coverUrlRegexIsHoisted() {
        val s = src("data/online/OnlineCoverUrls.kt")
        assertTrue("斜杠折叠正则应提升为对象级常量", s.contains("MULTI_SLASH = Regex("))
        assertTrue("kugouJsonUrl 应复用预编译正则", s.contains(".replace(MULTI_SLASH, \"/\")"))
        assertFalse("封面地址逐条解析，不得每次调用新建 Regex", s.contains("replace(Regex("))
    }

    @Test
    fun songlistFieldRegexIsCachedInsteadOfRecompiled() {
        // 歌单解析：固定模式提升为对象级常量；key/prop 是拼进模式的，按取值缓存编译结果
        val s = src("data/online/OnlineSonglists.kt")
        assertTrue("歌单信息固定模式应提升为对象级常量", s.contains("private val KG_SHEET_STRICT = Regex("))
        assertTrue(s.contains("private val KG_SHEET_BLOCK = Regex("))
        assertTrue(s.contains("private val KG_HTML_TITLE = Regex("))
        assertTrue(
            "字段 key 的模式应按取值缓存（同一 key 只编译一次）",
            s.contains("private val KG_FIELD_REGEX = java.util.concurrent.ConcurrentHashMap"),
        )
        val start = s.indexOf("internal fun extractKgSheetInfo(")
        val end = s.indexOf("internal fun parseKgDetail(", start)
        assertTrue("找不到 extractKgSheetInfo", start > 0 && end > start)
        val body = s.substring(start, end)
        assertFalse(
            "extractKgSheetInfo 内不得再现场编译正则",
            body.contains("Regex(\"\"\""),
        )
    }

    @Test
    fun uiCollectsStateWithLifecycle() {
        // 后台（STOPPED）时仍持续收集 StateFlow 会白白唤醒主线程做无意义的重组 / 状态更新。
        // 页面级状态统一改为 collectAsStateWithLifecycle（回到前台会自动恢复收集）。
        val files = listOf(
            "ui/DownloadManagerPage.kt",
            "ui/EqSheet.kt",
            "ui/OnlinePage.kt",
            "ui/PlaylistDownloadSheet.kt",
            "ui/SceneChips.kt",
            "ui/SettingsPages.kt",
            "ui/SheetsPlayback.kt",
        )
        for (f in files) {
            val s = src(f)
            assertFalse("$f 仍有不走生命周期的 collectAsState()", s.contains(".collectAsState()"))
            assertTrue(
                "$f 应改为 collectAsStateWithLifecycle()",
                s.contains("import androidx.lifecycle.compose.collectAsStateWithLifecycle"),
            )
        }
    }
}
