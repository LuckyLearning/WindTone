package com.luckylearning.windtone.lyrics

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

class EmbeddedTagsTest {

    @Test
    fun utf16leUsltWithAsciiLyricsDescriptionDecodesWithoutByteShift() {
        val expectedLyrics = "[00:01.00]故事的小黄花\n[00:03.50]Yesterday once more"
        val payload = ByteArrayOutputStream().apply {
            write(1) // UTF-16 with BOM
            write("eng".toByteArray(StandardCharsets.ISO_8859_1))
            write(utf16leWithBom("LYRICS"))
            write(byteArrayOf(0, 0)) // UTF-16 NUL terminator
            write(utf16leWithBom(expectedLyrics))
        }.toByteArray()
        val mp3 = id3v23Tag(id3v23Frame("USLT", payload))

        val res = EmbeddedTags.parse(BinaryReader.open(mp3), "mp3", "audio/mpeg", wantPicture = false)
        assertNotNull(res)
        assertEquals(expectedLyrics, res!!.lyricsText)
    }

    @Test
    fun utf16leTxxxWithAsciiLyricsDescriptionDecodesWithoutByteShift() {
        val expectedLyrics = "[00:00.00]晴天 Clear Day"
        val payload = ByteArrayOutputStream().apply {
            write(1) // UTF-16 with BOM
            write(utf16leWithBom("LYRICS"))
            write(byteArrayOf(0, 0)) // UTF-16 NUL terminator
            write(utf16leWithBom(expectedLyrics))
        }.toByteArray()
        val mp3 = id3v23Tag(id3v23Frame("TXXX", payload))

        val res = EmbeddedTags.parse(BinaryReader.open(mp3), "mp3", "audio/mpeg", wantPicture = false)
        assertNotNull(res)
        assertEquals(expectedLyrics, res!!.lyricsText)
    }

    @Test
    fun mp4IlstLyricsAtomSkips8ByteHeaderForUtf8AndUtf16AndHonorsWantPicture() {
        val coverBytes = ByteArray(64) { (it + 1).toByte() }.also {
            it[0] = 0xFF.toByte()
            it[1] = 0xD8.toByte()
        }

        // 1) UTF-8 (type=1) with non-zero 4-byte locale header
        val utf8Lyrics = "[00:00.00]稻香 UTF-8"
        val utf8Mp4 = buildMp4(
            lyrDataContent = concat(
                be32(1),               // 4-byte type/flags = UTF-8
                be32(0x01020304),      // 4-byte non-zero locale
                utf8Lyrics.toByteArray(StandardCharsets.UTF_8),
            ),
            titleDataContent = concat(
                be32(1),
                be32(0x00010002),
                "稻香".toByteArray(StandardCharsets.UTF_8),
            ),
            coverBytes = coverBytes,
        )
        val resUtf8NoPic = EmbeddedTags.parse(BinaryReader.open(utf8Mp4), "m4a", "audio/mp4", wantPicture = false)
        assertNotNull(resUtf8NoPic)
        assertEquals(utf8Lyrics, resUtf8NoPic!!.lyricsText)
        assertEquals("稻香", resUtf8NoPic.title)
        assertNull(resUtf8NoPic.picture)

        val resUtf8WithPic = EmbeddedTags.parse(BinaryReader.open(utf8Mp4), "m4a", "audio/mp4", wantPicture = true)
        assertNotNull(resUtf8WithPic)
        assertArrayEquals(coverBytes, resUtf8WithPic!!.picture)

        // 2) UTF-16BE (type=2) + UTF-16LE with BOM
        val utf16Lyrics = "[00:05.00]夜曲 UTF-16"
        val utf16BeMp4 = buildMp4(
            lyrDataContent = concat(
                be32(2),               // 4-byte type/flags = UTF-16BE
                be32(0),               // 4-byte locale
                utf16Lyrics.toByteArray(StandardCharsets.UTF_16BE),
            ),
            titleDataContent = null,
            coverBytes = null,
        )
        val resUtf16Be = EmbeddedTags.parse(BinaryReader.open(utf16BeMp4), "m4a", "audio/mp4", wantPicture = false)
        assertNotNull(resUtf16Be)
        assertEquals(utf16Lyrics, resUtf16Be!!.lyricsText)

        val utf16BomMp4 = buildMp4(
            lyrDataContent = concat(
                be32(1),
                be32(0),
                utf16leWithBom(utf16Lyrics),
            ),
            titleDataContent = null,
            coverBytes = null,
        )
        val resUtf16Bom = EmbeddedTags.parse(BinaryReader.open(utf16BomMp4), "m4a", "audio/mp4", wantPicture = false)
        assertNotNull(resUtf16Bom)
        assertEquals(utf16Lyrics, resUtf16Bom!!.lyricsText)
    }

    @Test
    fun malformedFlacPictureWithOverflowingMimeLenReturnsSafely() {
        val commentBlock = flacVorbisComment("LYRICS=[00:00.00]安全歌词", "TITLE=测试")
        // Malformed PICTURE block: pictureType=3, mimeLen=0x7FFFFFFA (would overflow p + mimeLen)
        val badPicBlock = ByteArrayOutputStream().apply {
            write(be32(3))
            write(be32(0x7FFFFFFA))
            write(ByteArray(32))
        }.toByteArray()

        val flac = ByteArrayOutputStream().apply {
            write("fLaC".toByteArray(StandardCharsets.ISO_8859_1))
            write(flacBlockHeader(type = 4, len = commentBlock.size, last = false))
            write(commentBlock)
            write(flacBlockHeader(type = 6, len = badPicBlock.size, last = true))
            write(badPicBlock)
        }.toByteArray()

        val res = EmbeddedTags.parse(BinaryReader.open(flac), "flac", "audio/flac", wantPicture = true)
        assertNotNull(res)
        assertEquals("[00:00.00]安全歌词", res!!.lyricsText)
        assertEquals("测试", res.title)
        assertNull(res.picture)
    }

    @Test
    fun flacSkipsPictureWhenWantPictureIsFalse() {
        val commentBlock = flacVorbisComment("LYRICS=[00:00.00]只要歌词")
        val validPicData = ByteArray(48) { it.toByte() }
        val picBlock = ByteArrayOutputStream().apply {
            write(be32(3))
            val mime = "image/jpeg".toByteArray(StandardCharsets.ISO_8859_1)
            write(be32(mime.size))
            write(mime)
            write(be32(0)) // descLen
            write(ByteArray(16)) // w, h, depth, colors
            write(be32(validPicData.size))
            write(validPicData)
        }.toByteArray()

        val flac = ByteArrayOutputStream().apply {
            write("fLaC".toByteArray(StandardCharsets.ISO_8859_1))
            write(flacBlockHeader(type = 6, len = picBlock.size, last = false))
            write(picBlock)
            write(flacBlockHeader(type = 4, len = commentBlock.size, last = true))
            write(commentBlock)
        }.toByteArray()

        val noPic = EmbeddedTags.parse(BinaryReader.open(flac), "flac", "audio/flac", wantPicture = false)
        assertNotNull(noPic)
        assertEquals("[00:00.00]只要歌词", noPic!!.lyricsText)
        assertNull(noPic.picture)

        val withPic = EmbeddedTags.parse(BinaryReader.open(flac), "flac", "audio/flac", wantPicture = true)
        assertNotNull(withPic)
        assertArrayEquals(validPicData, withPic!!.picture)
    }

    @Test
    fun boundedBinaryReaderCapsReadAtRemainingBytes() {
        val src = ByteArray(16) { (it + 1).toByte() }
        val reader = BinaryReader.open(src)
        reader.position = 4
        val slice = reader.readBytes(10 * 1024 * 1024)
        assertNotNull(slice)
        assertEquals(12, slice!!.size)
        assertNull(reader.readBytes(16))
    }

    // ---------------------------------------------------------------- helpers

    private fun utf16leWithBom(text: String): ByteArray =
        byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(StandardCharsets.UTF_16LE)

    private fun id3v23Frame(id: String, payload: ByteArray): ByteArray =
        concat(id.toByteArray(StandardCharsets.ISO_8859_1), be32(payload.size), byteArrayOf(0, 0), payload)

    private fun id3v23Tag(vararg frames: ByteArray): ByteArray {
        val body = concat(*frames)
        val size = body.size
        val syncSafe = byteArrayOf(
            ((size ushr 21) and 0x7F).toByte(),
            ((size ushr 14) and 0x7F).toByte(),
            ((size ushr 7) and 0x7F).toByte(),
            (size and 0x7F).toByte(),
        )
        return concat("ID3".toByteArray(StandardCharsets.ISO_8859_1), byteArrayOf(3, 0, 0), syncSafe, body)
    }

    private fun buildMp4(
        lyrDataContent: ByteArray?,
        titleDataContent: ByteArray?,
        coverBytes: ByteArray?,
    ): ByteArray {
        val items = ArrayList<ByteArray>()
        if (lyrDataContent != null) {
            items += mp4Atom("\u00A9lyr", mp4Atom("data", lyrDataContent))
        }
        if (titleDataContent != null) {
            items += mp4Atom("\u00A9nam", mp4Atom("data", titleDataContent))
        }
        if (coverBytes != null) {
            items += mp4Atom("covr", mp4Atom("data", concat(be32(13), be32(0), coverBytes)))
        }
        val ilst = mp4Atom("ilst", concat(*items.toTypedArray()))
        val meta = mp4Atom("meta", concat(be32(0), ilst))
        val udta = mp4Atom("udta", meta)
        val moov = mp4Atom("moov", udta)
        val ftyp = mp4Atom("ftyp", concat("M4A ".toByteArray(StandardCharsets.ISO_8859_1), be32(0)))
        return concat(ftyp, moov)
    }

    private fun mp4Atom(type: String, content: ByteArray): ByteArray =
        concat(be32(8 + content.size), type.toByteArray(StandardCharsets.ISO_8859_1), content)

    private fun flacBlockHeader(type: Int, len: Int, last: Boolean): ByteArray = byteArrayOf(
        ((if (last) 0x80 else 0) or (type and 0x7F)).toByte(),
        ((len ushr 16) and 0xFF).toByte(),
        ((len ushr 8) and 0xFF).toByte(),
        (len and 0xFF).toByte(),
    )

    private fun flacVorbisComment(vararg entries: String): ByteArray {
        val out = ByteArrayOutputStream()
        val vendor = "test".toByteArray(StandardCharsets.UTF_8)
        out.write(le32(vendor.size))
        out.write(vendor)
        out.write(le32(entries.size))
        for (e in entries) {
            val b = e.toByteArray(StandardCharsets.UTF_8)
            out.write(le32(b.size))
            out.write(b)
        }
        return out.toByteArray()
    }

    private fun be32(v: Int): ByteArray = byteArrayOf(
        (v ushr 24).toByte(),
        (v ushr 16).toByte(),
        (v ushr 8).toByte(),
        v.toByte(),
    )

    private fun le32(v: Int): ByteArray = byteArrayOf(
        v.toByte(),
        (v ushr 8).toByte(),
        (v ushr 16).toByte(),
        (v ushr 24).toByte(),
    )

    private fun concat(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (p in parts) out.write(p)
        return out.toByteArray()
    }
}
