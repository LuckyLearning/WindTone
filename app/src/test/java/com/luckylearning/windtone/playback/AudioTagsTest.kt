package com.luckylearning.windtone.playback

import com.luckylearning.windtone.lyrics.BinaryReader
import com.luckylearning.windtone.lyrics.EmbeddedTags
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * 端到端验收：AudioTags 写进去的标签，必须能被本项目自己的 EmbeddedTags 解析器读回来。
 * 这是「下载下来的歌曲能被正确识别并解析」的直接证明 —— 不是只验证字节写进去了。
 */
class AudioTagsTest {

    private val cover = ByteArray(64) { (it % 251).toByte() }.also {
        it[0] = 0xFF.toByte(); it[1] = 0xD8.toByte() // JPEG magic
    }

    private val meta = AudioTags.Meta(
        title = "晴天",
        artist = "周杰伦",
        album = "叶惠美",
        albumArtist = "周杰伦",
        year = 2003,
        genre = "流行",
        trackNo = 3,
        discNumber = 1,
        durationMs = 243000,
        comment = "来源：QQ音乐",
        lyrics = LRC,
    )

    private companion object {
        const val LRC = "[ti:晴天]\n[ar:周杰伦]\n[00:00.00]故事的小黄花\n[00:03.50]从出生那年就飘着"
    }

    // ------------------------------------------------------------ MP3 / ID3v2

    @Test
    fun `MP3 写入的 ID3 标签能被 EmbeddedTags 读回`() {
        val raw = mpegFrameBytes()
        val out = AudioTags.write(raw, meta, cover)
        assertTrue("必须真的写入了 ID3", out.size > raw.size)
        val r = EmbeddedTags.parse(BinaryReader.open(out), "mp3", "audio/mpeg", true)
        assertNotNull("解析器应识别出标签", r)
        assertEquals("晴天", r!!.title)
        assertEquals("周杰伦", r.artist)
        assertEquals("叶惠美", r.album)
        assertArrayEquals(cover, r.picture)
        assertTrue("USLT 歌词应能读回", r!!.lyricsText!!.contains("故事的小黄花"))
    }

    @Test
    fun `MP3 重复写入不会堆叠标签`() {
        val raw = mpegFrameBytes()
        val once = AudioTags.write(raw, meta, cover)
        val twice = AudioTags.write(once, meta, cover)
        // 第二次是替换旧 ID3，不是再插一份：两次写入后体积应当相同
        assertEquals(once.size, twice.size)
    }

    // ------------------------------------------------------------ FLAC

    @Test
    fun `FLAC 写入的 Vorbis Comment 与 PICTURE 能被读回`() {
        val raw = flacBytes()
        val out = AudioTags.write(raw, meta, cover)
        assertTrue(out.size > raw.size)
        val r = EmbeddedTags.parse(BinaryReader.open(out), "flac", "audio/flac", true)
        assertNotNull(r)
        assertEquals("晴天", r!!.title)
        assertEquals("周杰伦", r.artist)
        assertEquals("叶惠美", r.album)
        assertArrayEquals(cover, r.picture)
        assertTrue("Vorbis LYRICS 应能读回", r!!.lyricsText!!.contains("故事的小黄花"))
    }

    @Test
    fun `FLAC 重复写入不丢音频帧`() {
        val raw = flacBytes()
        val once = AudioTags.write(raw, meta, cover)
        val twice = AudioTags.write(once, meta, cover)
        // STREAMINFO + 音频帧恒保留，只有 comment/picture 被替换；两次体积相同
        assertEquals(once.size, twice.size)
    }

    // ------------------------------------------------------------ M4A / MP4

    @Test
    fun `M4A 写入的 ilst 能被读回`() {
        val raw = m4aBytes()
        val out = AudioTags.write(raw, meta, cover)
        assertTrue(out.size > raw.size)
        val r = EmbeddedTags.parse(BinaryReader.open(out), "m4a", "audio/mp4", true)
        assertNotNull(r)
        assertEquals("晴天", r!!.title)
        assertEquals("周杰伦", r.artist)
        assertEquals("叶惠美", r.album)
        assertTrue("©lyr 歌词应能读回", r.lyricsText!!.contains("故事的小黄花"))
    }

    @Test
    fun `英文标题与中文歌词混合写入不乱码`() {
        val mixed = meta.copy(title = "YesterdayOnceMore", lyrics = "[00:00.00]Yesterday once more\n[00:02.00]昨日重现")
        val out = AudioTags.write(m4aBytes(), mixed, null)
        val r = EmbeddedTags.parse(BinaryReader.open(out), "m4a", "audio/mp4", false)
        assertNotNull(r)
        assertEquals("YesterdayOnceMore", r!!.title)
        assertTrue(r.lyricsText!!.contains("昨日重现"))
    }

    @Test
    fun `MP4 moov 在 mdat 之前时写入标签会同步平移 stco 采样偏移`() {
        val sample0 = byteArrayOf(0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77, 0x78)
        val sample1 = byteArrayOf(0x7A, 0x6B, 0x5C, 0x4D, 0x3E, 0x2F, 0x10, 0x01)
        val mdatPayload = ByteArray(12) { 0xAA.toByte() } + sample0 + ByteArray(8) { 0xBB.toByte() } + sample1
        val ftyp = atom("ftyp", "M4A ".toByteArray(StandardCharsets.ISO_8859_1) + AudioTags.be32(0))
        // 先用占位的 2 个 chunk offset 算出 moov 体积，再把真实的 mdat 文件内偏移填进 stco
        val placeholderMoov = moovWithStco(longArrayOf(0L, 0L))
        val mdatDataStart = ftyp.size + placeholderMoov.size + 8
        val origOff0 = (mdatDataStart + 12).toLong()
        val origOff1 = (mdatDataStart + 12 + sample0.size + 8).toLong()
        val moov = moovWithStco(longArrayOf(origOff0, origOff1))
        assertEquals(placeholderMoov.size, moov.size)
        val raw = ftyp + moov + atom("mdat", mdatPayload)

        // 校验原始偏移确实指向原始采样字节
        assertArrayEquals(sample0, raw.copyOfRange(origOff0.toInt(), origOff0.toInt() + sample0.size))
        assertArrayEquals(sample1, raw.copyOfRange(origOff1.toInt(), origOff1.toInt() + sample1.size))

        val out = AudioTags.write(raw, meta, cover)
        val delta = out.size - raw.size
        assertTrue("写入标签与封面后 moov 体积必须增长", delta > 0)

        val shiftedOffsets = readChunkOffsets(out)
        assertEquals(listOf(origOff0 + delta, origOff1 + delta), shiftedOffsets)
        // 用平移后的 stco 偏移去新容器里取样，必须仍然命中原始音频采样字节！
        val newOff0 = shiftedOffsets[0].toInt()
        val newOff1 = shiftedOffsets[1].toInt()
        assertArrayEquals(sample0, out.copyOfRange(newOff0, newOff0 + sample0.size))
        assertArrayEquals(sample1, out.copyOfRange(newOff1, newOff1 + sample1.size))

        val parsed = EmbeddedTags.parse(BinaryReader.open(out), "m4a", "audio/mp4", true)
        assertNotNull(parsed)
        assertEquals("晴天", parsed!!.title)
        assertArrayEquals(cover, parsed.picture)
    }

    @Test
    fun `MP4 mdat 在 moov 之前时写入标签不改动 stco 偏移`() {
        val sample0 = byteArrayOf(0x21, 0x43, 0x65, 0x87.toByte())
        val ftyp = atom("ftyp", "M4A ".toByteArray(StandardCharsets.ISO_8859_1) + AudioTags.be32(0))
        val mdat = atom("mdat", ByteArray(4) + sample0)
        val origOff = (ftyp.size + 8 + 4).toLong()
        val raw = ftyp + mdat + moovWithStco(longArrayOf(origOff))

        val out = AudioTags.write(raw, meta, cover)
        assertTrue(out.size > raw.size)
        val offsets = readChunkOffsets(out)
        assertEquals(listOf(origOff), offsets)
        assertArrayEquals(sample0, out.copyOfRange(origOff.toInt(), origOff.toInt() + sample0.size))
    }

    @Test
    fun `MP4 stco 加偏移溢出 32 位时自动升级为 co64 且偏移精确`() {
        val ftyp = atom("ftyp", "isom".toByteArray(StandardCharsets.ISO_8859_1) + AudioTags.be32(0))
        val nearMax = 0xFFFF_FFF0L
        val moov = moovWithStco(longArrayOf(nearMax))
        val raw = ftyp + moov + atom("mdat", ByteArray(32))

        val out = AudioTags.write(raw, meta, cover)
        val finalDelta = (out.size - raw.size).toLong()
        assertTrue("升级 co64 后总增量需大于 16 字节以触发溢出分支", finalDelta > 16L)
        val offsets = readChunkOffsets(out)
        assertEquals(listOf(nearMax + finalDelta), offsets)
    }

    @Test
    fun `MP4 含 64 位扩展大小 mdat 或分片 moof 时安全处理`() {
        val ftyp = atom("ftyp", "isom".toByteArray(StandardCharsets.ISO_8859_1) + AudioTags.be32(0))
        val sample = byteArrayOf(9, 8, 7, 6)
        val largeMdatPayload = ByteArray(16) + sample
        val largeMdatSize = 16L + largeMdatPayload.size
        val largeMdat = AudioTags.be32(1) +
            "mdat".toByteArray(StandardCharsets.ISO_8859_1) +
            AudioTags.be64(largeMdatSize) +
            largeMdatPayload
        val placeholderMoov = moovWithStco(longArrayOf(0L))
        val origOff = (ftyp.size + placeholderMoov.size + 16 + 16).toLong()
        val raw64 = ftyp + moovWithStco(longArrayOf(origOff)) + largeMdat

        val out64 = AudioTags.write(raw64, meta, null)
        val delta = out64.size - raw64.size
        val shifted = readChunkOffsets(out64).single().toInt()
        assertEquals((origOff + delta).toInt(), shifted)
        assertArrayEquals(sample, out64.copyOfRange(shifted, shifted + sample.size))

        // 含 moof 的分片 MP4 原样返回，不破坏相对偏移
        val fragmented = ftyp + moovWithStco(longArrayOf(32L)) + atom("moof", atom("tfhd", ByteArray(8))) + atom("mdat", ByteArray(16))
        assertArrayEquals(fragmented, AudioTags.write(fragmented, meta, cover))
    }

    // ------------------------------------------------------------ 兜底

    @Test
    fun `未知格式原样返回 不损坏音频`() {
        val raw = byteArrayOf(1, 2, 3, 4, 5)
        assertArrayEquals(raw, AudioTags.write(raw, meta, cover))
    }

    @Test
    fun `封面 mime 识别正确`() {
        val png = ByteArray(64) { it.toByte() }.also {
            it[0] = 0x89.toByte(); it[1] = 'P'.code.toByte(); it[2] = 'N'.code.toByte(); it[3] = 'G'.code.toByte()
        }
        val out = AudioTags.write(mpegFrameBytes(), meta, png)
        val r = EmbeddedTags.parse(BinaryReader.open(out), "mp3", null, true)
        assertArrayEquals(png, r!!.picture)
    }

    // ------------------------------------------------------------ 文件级流式写入（真实容器）

    @Test
    fun `文件级写入真实 FLAC 后标签与封面仍可读回`() {
        val src = File("src/test/resources/fixtures/audio/sample.flac")
        val dst = File.createTempFile("wt-flac", ".flac").apply { deleteOnExit() }
        assertTrue(AudioTags.writeFile(src, dst, meta, cover))
        // ffmpeg 默认写 8KB PADDING，我们重写时会丢掉它，所以文件不一定变大；
        // 只要求「内容确实被改写过」，能读回标签才是判据。
        assertFalse(dst.readBytes().contentEquals(src.readBytes()))
        val r = EmbeddedTags.parse(BinaryReader.open(dst.readBytes()), "flac", "audio/flac", true)
        assertNotNull(r)
        assertEquals("晴天", r!!.title)
        assertEquals("周杰伦", r.artist)
        assertEquals("叶惠美", r.album)
        assertTrue("歌词应内嵌", r.lyricsText!!.contains("故事的小黄花"))
        assertArrayEquals(cover, r.picture)
    }

    @Test
    fun `文件级写入真实 MP3 后标签可读回`() {
        val src = File("src/test/resources/fixtures/audio/sample.mp3")
        val dst = File.createTempFile("wt-mp3", ".mp3").apply { deleteOnExit() }
        assertTrue(AudioTags.writeFile(src, dst, meta, cover))
        val r = EmbeddedTags.parse(BinaryReader.open(dst.readBytes()), "mp3", "audio/mpeg", true)
        assertNotNull(r)
        assertEquals("晴天", r!!.title)
        assertEquals("周杰伦", r.artist)
        assertTrue("歌词应内嵌", r.lyricsText!!.contains("故事的小黄花"))
    }

    @Test
    fun `带 ID3 壳的 FLAC 会去掉壳并按 FLAC 写标签`() {
        val id3 = "ID3".toByteArray(StandardCharsets.ISO_8859_1) + byteArrayOf(3, 0, 0, 0, 0, 0, 0)
        val withShell = id3 + flacBytes()
        val out = AudioTags.write(withShell, meta, cover)
        assertEquals("fLaC", String(out, 0, 4, StandardCharsets.ISO_8859_1))
        val r = EmbeddedTags.parse(BinaryReader.open(out), "flac", "audio/flac", false)
        assertEquals("周杰伦", r!!.artist)
    }

    // ------------------------------------------------------------ 最小容器构造

    /** 一段假 MPEG 帧：同步字 + 若干字节，够探测为 MP3 即可。 */
    private fun mpegFrameBytes(): ByteArray =
        byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00.toByte()) + ByteArray(128) { it.toByte() }

    /** fLaC + 一个 34 字节 STREAMINFO block（last=true）+ 假音频帧。 */
    private fun flacBytes(): ByteArray {
        val streamInfo = ByteArray(34) { it.toByte() }
        val header = byteArrayOf(
            0x80.toByte(), // last=true, type=0
            0, 0, 34,
        )
        return "fLaC".toByteArray(StandardCharsets.ISO_8859_1) + header + streamInfo + ByteArray(256) { it.toByte() }
    }

    /** ftyp + 空 moov；写入器会在 moov 内建 udta/meta/ilst。 */
    private fun m4aBytes(): ByteArray {
        val ftyp = atom("ftyp", "isom".toByteArray(StandardCharsets.ISO_8859_1) + AudioTags.be32(0))
        val moov = atom("moov", ByteArray(0))
        return ftyp + moov + atom("mdat", ByteArray(64))
    }

    private fun atom(type: String, content: ByteArray): ByteArray {
        val size = 8 + content.size
        val s = AudioTags.be32(size)
        return byteArrayOf(s[0], s[1], s[2], s[3]) +
            type.toByteArray(StandardCharsets.ISO_8859_1) + content
    }

    private fun moovWithStco(offsets: LongArray): ByteArray {
        val entries = java.io.ByteArrayOutputStream()
        entries.write(AudioTags.be32(0)) // version + flags
        entries.write(AudioTags.be32(offsets.size))
        for (off in offsets) {
            entries.write(AudioTags.be32(off.toInt()))
        }
        val stco = atom("stco", entries.toByteArray())
        val stbl = atom("stbl", stco)
        val minf = atom("minf", stbl)
        val mdia = atom("mdia", minf)
        val trak = atom("trak", mdia)
        return atom("moov", trak)
    }

    private fun readChunkOffsets(mp4: ByteArray): List<Long> {
        fun u32(pos: Int): Long =
            ((mp4[pos].toLong() and 0xFFL) shl 24) or
                ((mp4[pos + 1].toLong() and 0xFFL) shl 16) or
                ((mp4[pos + 2].toLong() and 0xFFL) shl 8) or
                (mp4[pos + 3].toLong() and 0xFFL)

        fun u64(pos: Int): Long = (u32(pos) shl 32) or u32(pos + 4)

        fun findIn(from: Int, to: Int, target: String): Pair<Int, Int>? {
            var p = from
            while (p + 8 <= to) {
                val rawSize = u32(p)
                val type = String(mp4, p + 4, 4, StandardCharsets.ISO_8859_1)
                val header: Int
                val end: Int
                when (rawSize) {
                    1L -> {
                        header = 16
                        end = p + u64(p + 8).toInt()
                    }
                    0L -> {
                        header = 8
                        end = to
                    }
                    else -> {
                        header = 8
                        end = p + rawSize.toInt()
                    }
                }
                if (type == target) return (p + header) to end
                p = end
            }
            return null
        }

        val moov = findIn(0, mp4.size, "moov") ?: error("missing moov")
        val trak = findIn(moov.first, moov.second, "trak") ?: error("missing trak")
        val mdia = findIn(trak.first, trak.second, "mdia") ?: error("missing mdia")
        val minf = findIn(mdia.first, mdia.second, "minf") ?: error("missing minf")
        val stbl = findIn(minf.first, minf.second, "stbl") ?: error("missing stbl")
        val stco = findIn(stbl.first, stbl.second, "stco")
        if (stco != null) {
            val count = u32(stco.first + 4).toInt()
            return (0 until count).map { i -> u32(stco.first + 8 + i * 4) }
        }
        val co64 = findIn(stbl.first, stbl.second, "co64") ?: error("missing stco/co64")
        val count = u32(co64.first + 4).toInt()
        return (0 until count).map { i -> u64(co64.first + 8 + i * 8) }
    }
}
