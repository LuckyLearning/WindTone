package com.luckylearning.windtone.data.online

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.online.source.Quality
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.zip.CRC32

/**
 * 源内原始信息的存档回归。
 *
 * 重点验证「跨实例读回」：它决定用户重启应用后还能不能从曲库直接点播一首上次搜到的歌。
 * 只测同实例内存命中是没有意义的 —— 内存里本来就有。
 */
@RunWith(RobolectricTestRunner::class)
class OnlineTrackStoreTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun track(songId: String, raw: String = """{"songmid":"$songId"}""") = OnlineTrack(
        sourceId = "kw",
        songId = songId,
        title = "晴天 $songId",
        artist = "周杰伦",
        album = "叶惠美",
        durationMs = 269_000L,
        qualities = listOf(Quality.Q320, Quality.FLAC),
        raw = raw,
        vip = false,
    )

    @Test
    fun `写入后换一个实例仍能读回全部字段`() = runBlocking {
        val original = track("228908")
        OnlineTrackStore(context).put(original)

        // 模拟进程重启：新实例从文件装载
        val restored = OnlineTrackStore(context).get(original.stableKey)

        assertEquals(original, restored)
        assertEquals("""{"songmid":"228908"}""", restored!!.raw)
        assertEquals(listOf(Quality.Q320, Quality.FLAC), restored.qualities)
    }

    @Test
    fun `同一稳定键重复写入是覆盖`() = runBlocking {
        val store = OnlineTrackStore(context)
        store.put(track("1", raw = """{"v":1}"""))
        store.put(track("1", raw = """{"v":2}"""))

        assertEquals("""{"v":2}""", store.get("lx:kw:1")!!.raw)
        assertEquals(1, store.size())
    }

    @Test
    fun `prune 只保留仍在曲库里的条目`() = runBlocking {
        val store = OnlineTrackStore(context)
        store.putAll(listOf(track("1"), track("2"), track("3")))

        store.prune(setOf("lx:kw:1", "lx:kw:3"))

        assertEquals(2, store.size())
        assertNull("被清掉的条目不能再读出来", store.get("lx:kw:2"))
        // 清理结果同样要落盘，否则下次重启又回来了
        assertEquals(2, OnlineTrackStore(context).size())
    }

    @Test
    fun `两个实例先后写入不会互相覆盖`() = runBlocking {
        // 复现旧实现的数据竞争：b 先装载（拿到空快照并缓存在自己的内存里），
        // a 再写入 10，最后 b 写入 11 —— 旧实现会用 b 的旧快照整文件覆盖，10 被悄悄抹掉。
        val b = OnlineTrackStore(context)
        assertNull(b.get("lx:kw:10"))
        val a = OnlineTrackStore(context)
        a.put(track("10"))
        b.put(track("11"))

        val fresh = OnlineTrackStore(context)
        assertEquals("a 写入的条目不能被 b 的旧快照覆盖", track("10"), fresh.get("lx:kw:10"))
        assertEquals("b 自己的写入也要在", track("11"), fresh.get("lx:kw:11"))
    }

    @Test
    fun `文件损坏时不抛异常，按空存档处理`() = runBlocking {
        java.io.File(context.filesDir, "online_tracks.json").writeText("{ 这不是 json")

        val store = OnlineTrackStore(context)
        assertEquals(0, store.size())
        // 坏文件之后还能正常写入
        store.put(track("9"))
        assertEquals(1, store.size())
    }

    // ---------------------------------------------------------------- 追加日志

    private fun snapshotFile() = File(context.filesDir, "online_tracks.json")
    private fun journalFile() = File(context.filesDir, "online_tracks.journal")

    private fun crc32Hex(text: String): String {
        val crc = CRC32()
        crc.update(text.toByteArray(Charsets.UTF_8))
        return crc.value.toString(16).padStart(8, '0')
    }

    /** 拼一条 CRC 合法的日志行，用于模拟「压缩中崩溃后残留的旧日志」 */
    private fun recordLine(json: String): String = "${crc32Hex(json)} $json\n"

    @Test
    fun `追加写入不会重写快照`() = runBlocking {
        val store = OnlineTrackStore(context)
        store.put(track("1"))
        store.put(track("2"))
        store.put(track("3"))

        assertFalse("未到压缩阈值不应写快照", snapshotFile().exists())
        assertEquals("每次 put 只追加一行", 3, journalFile().readLines().size)
        assertEquals(3, OnlineTrackStore(context).size())
    }

    @Test
    fun `内容相同的重复写入不落日志`() = runBlocking {
        val store = OnlineTrackStore(context)
        store.put(track("1"))
        store.put(track("1"))
        assertEquals(1, journalFile().readLines().size)
    }

    @Test
    fun `日志尾部残行装载时被裁掉且后续写入不受影响`() = runBlocking {
        val store = OnlineTrackStore(context)
        store.put(track("1"))
        store.put(track("2"))
        // 模拟写到一半被杀：追加一条没有换行收尾的半截记录
        journalFile().appendBytes(
            """ab12cd34 {"o":"p","q":3,"k":"lx:kw:3","t":{"s":"kw","i":"3"""".toByteArray(Charsets.UTF_8),
        )

        val reloaded = OnlineTrackStore(context)
        assertEquals(2, reloaded.size())
        assertEquals("残行必须被裁掉", 2, journalFile().readLines().size)

        reloaded.put(track("4"))
        val fresh = OnlineTrackStore(context)
        assertEquals("裁尾之后的新写入必须可读", track("4"), fresh.get("lx:kw:4"))
        assertEquals(3, fresh.size())
    }

    @Test
    fun `CRC 不符的日志行被整行跳过，其余记录照常生效`() = runBlocking {
        val store = OnlineTrackStore(context)
        store.put(track("1"))
        store.put(track("2"))
        store.put(track("3"))
        val lines = journalFile().readLines()
        // 篡改第 2 行的内容但不改 CRC（模拟位翻转 / 手工编辑）
        val tampered = lines[1].replace("\"i\":\"2\"", "\"i\":\"9\"")
        assertNotEquals("第 2 行应确实被改动过", lines[1], tampered)
        journalFile().writeText(lines[0] + "\n" + tampered + "\n" + lines[2] + "\n")

        val fresh = OnlineTrackStore(context)
        assertEquals(2, fresh.size())
        assertNotNull(fresh.get("lx:kw:1"))
        assertNull("CRC 不符的行必须整行丢弃", fresh.get("lx:kw:9"))
        assertNotNull(fresh.get("lx:kw:3"))
    }

    @Test
    fun `压缩后快照带 seq，残留旧日志被幂等忽略`() = runBlocking {
        val store = OnlineTrackStore(context, compactRecords = 2)
        store.put(track("1"))
        store.put(track("2")) // 触发压缩：快照 seq = 2，日志被删
        store.put(track("3")) // 追加 q = 3

        assertTrue("压缩后必须写出快照", snapshotFile().exists())
        assertEquals(2L, JSONObject(snapshotFile().readText()).getLong("seq"))

        // 模拟「快照已改名、日志还没删就崩溃」：把压缩前的旧记录（q <= 快照 seq）塞回日志
        val stale = recordLine(
            """{"o":"p","q":1,"k":"lx:kw:1","t":{"s":"kw","i":"1","t":"旧内容","raw":"stale"}}""",
        )
        journalFile().writeText(stale + journalFile().readText())

        val fresh = OnlineTrackStore(context)
        assertEquals("q <= 快照 seq 的残留记录不得覆盖快照", track("1"), fresh.get("lx:kw:1"))
        assertEquals(track("3"), fresh.get("lx:kw:3"))
        assertEquals(3, fresh.size())
    }

    @Test
    fun `超出容量上限的淘汰同样落日志`() = runBlocking {
        val store = OnlineTrackStore(context, maxEntries = 2)
        store.put(track("1"))
        store.put(track("2"))
        store.put(track("3"))

        val fresh = OnlineTrackStore(context)
        assertEquals(2, fresh.size())
        assertNull("最旧的条目应被淘汰", fresh.get("lx:kw:1"))
        assertNotNull(fresh.get("lx:kw:2"))
        assertNotNull(fresh.get("lx:kw:3"))
    }

    @Test
    fun `旧版快照没有 seq 与日志也能读出并继续追加`() = runBlocking {
        val legacy = """{"v":1,"tracks":[{"s":"kw","i":"7","t":"旧存档","a":"歌手","al":"专辑",""" +
            """"d":1000,"q":[320],"vip":false,"raw":"{\"songmid\":\"7\"}"}]}"""
        snapshotFile().writeText(legacy)

        val store = OnlineTrackStore(context)
        val old = store.get("lx:kw:7")
        assertNotNull("旧版快照必须能被读出来", old)
        assertEquals("旧存档", old!!.title)
        assertEquals("""{"songmid":"7"}""", old.raw)

        store.put(track("8"))
        val fresh = OnlineTrackStore(context)
        assertEquals(2, fresh.size())
        assertNotNull(fresh.get("lx:kw:8"))
    }

    @Test
    fun `clear 后旧日志不再重放`() = runBlocking {
        val store = OnlineTrackStore(context)
        store.put(track("1"))
        store.put(track("2"))
        store.clear()

        assertEquals(0, OnlineTrackStore(context).size())
        assertFalse("清空后旧日志必须删掉", journalFile().exists())
        store.put(track("3"))
        val fresh = OnlineTrackStore(context)
        assertEquals(1, fresh.size())
        assertNull(fresh.get("lx:kw:1"))
    }

    @Test
    fun `日志写失败时退回整表快照，重启后数据不丢`() = runBlocking {
        // 用同名目录占住日志路径：FileOutputStream(journal, true) 必然失败
        assertTrue("占位目录应创建成功", journalFile().mkdirs())
        val store = OnlineTrackStore(context)
        store.put(track("1"))

        assertTrue("日志写不进时必须写出快照兜底", snapshotFile().isFile)
        assertEquals(1L, JSONObject(snapshotFile().readText()).getLong("seq"))

        // 模拟进程重启：清掉共享状态后只能从磁盘重新装载
        store.clearSharedStateForTest()
        val reloaded = OnlineTrackStore(context)
        assertEquals(1, reloaded.size())
        assertEquals(track("1"), reloaded.get("lx:kw:1"))
    }

    @Test
    fun `快照写失败时保留日志与计数，不丢已写入的记录`() = runBlocking {
        // 用同名目录占住快照路径：压缩写快照必然失败
        assertTrue("占位目录应创建成功", snapshotFile().mkdirs())
        val store = OnlineTrackStore(context, compactRecords = 2)
        store.put(track("1"))
        store.put(track("2")) // 触发压缩，但快照写失败
        store.put(track("3"))

        assertTrue("压缩失败不得删日志", journalFile().isFile)
        assertEquals("三条记录都应在日志里", 3, journalFile().readLines().size)

        store.clearSharedStateForTest()
        val reloaded = OnlineTrackStore(context)
        assertEquals("快照写失败后重启只能重放日志，三条都必须还在", 3, reloaded.size())
        assertEquals(track("3"), reloaded.get("lx:kw:3"))
    }

    @Test
    fun `日志被截断到任意字节都不抛异常且只丢掉残缺尾巴`() = runBlocking {
        val store = OnlineTrackStore(context)
        store.put(track("1"))
        store.put(track("2"))
        store.put(track("3"))
        val full = journalFile().readBytes()
        val lines = journalFile().readText().split("\n").filter { it.isNotEmpty() }
        // 每条完整行（含换行）的结束偏移
        val ends = ArrayList<Int>()
        var acc = 0
        for (line in lines) {
            acc += line.toByteArray(Charsets.UTF_8).size + 1
            ends += acc
        }
        assertTrue("应有 3 条完整记录", ends.size == 3 && ends.last() == full.size)

        for (cut in full.size - 1 downTo 1) {
            journalFile().writeBytes(full.copyOf(cut))
            val expected = ends.count { it <= cut }
            val fresh = OnlineTrackStore(context)
            assertEquals("截到 $cut 字节时应能读出 $expected 条", expected, fresh.size())
            val lastGood = ends.lastOrNull { it <= cut } ?: 0
            assertEquals(
                "残行必须被裁掉，日志长度回到最后一条完整记录之后",
                lastGood,
                journalFile().length().toInt(),
            )
        }
    }
}
