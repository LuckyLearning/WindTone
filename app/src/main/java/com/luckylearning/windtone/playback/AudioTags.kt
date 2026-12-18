package com.luckylearning.windtone.playback

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets

/**
 * 把歌曲元信息、封面与歌词**内嵌进音频文件本身**，让「边播边存」的下载目录只有一个文件：
 * 音频。这样把文件拷到任何播放器，歌手 / 专辑 / 封面 / 歌词都跟着走，不依赖我们的旁车。
 *
 * 只做**写入**，读取完全交给系统 [android.media.MediaMetadataRetriever] 与项目已有的
 * EmbeddedTags 解析器 —— 所以这里严格按各容器标准格式写，能被两者识别。
 *
 * 支持（歌词由 [Meta.lyrics] 提供，LRC 文本）：
 *  - MP3  → ID3v2.3（TIT2 / TPE1 / TALB / TPE2 / TYER / TCON / TRCK / TPOS / USLT + APIC 封面）
 *  - FLAC → VORBIS_COMMENT（含 LYRICS）+ PICTURE 两个 metadata block
 *  - M4A  → moov.udta.meta.ilst（©nam / ©ART / ©aART / ©alb / ©day / ©gen / trkn / ©lyr / covr）
 *
 * 三条硬约束：
 *  1. **绝不损坏音频**：任何解析 / 写入异常一律返回原始字节（catch-all），
 *     大不了标签丢了，音频照常能播。
 *  2. **幂等**：替换已有的同类标签块（ID3v2 / VORBIS_COMMENT / PICTURE / ilst item），
 *     不重复堆叠；其它 block（STREAMINFO / SEEKTABLE / moov 里的 trak 等）原样保留。
 *     SEEKTABLE 之所以能原样搬走：它的 `offset` 是以**首帧头**为基准算的（RFC 9639 §8.5.1），
 *     与 metadata 区长度无关，改标签不会让它失效。
 *  3. **纯 JVM**：无 Android 依赖，单测直接在 JVM 跑。
 */
object AudioTags {

    data class Meta(
        val title: String? = null,
        val artist: String? = null,
        val album: String? = null,
        val albumArtist: String? = null,
        val year: Int? = null,
        val genre: String? = null,
        val trackNo: Int? = null,
        val discNumber: Int? = null,
        /** 时长（毫秒）：MP3 写 ID3v2.3 TLEN，FLAC/M4A 容器自身已带、不重复写。 */
        val durationMs: Long? = null,
        /** 备注/来源：MP3 COMM、FLAC COMMENT、M4A ©cmt；放「音源 / 平台」等文本。 */
        val comment: String? = null,
        /**
         * LRC 文本歌词，内嵌进音频文件本身。
         * MP3 → ID3v2.3 USLT；FLAC → Vorbis `LYRICS`；M4A → `©lyr`。
         * 读取端见 `lyrics/EmbeddedTags`（USLT / LYRICS_KEYS / ©lyr 均已支持）。
         */
        val lyrics: String? = null,
    )

    /**
     * 把 [meta] 与 [cover] 写进 [audio]。
     * 不能识别的格式、或任何一步出错 → 原样返回 [audio]（音频一定保住）。
     */
    fun write(audio: ByteArray, meta: Meta, cover: ByteArray?): ByteArray {
        if (audio.isEmpty()) return audio
        return runCatching {
            when {
                isFlac(audio) -> writeFlac(audio, meta, cover)
                isMp3(audio) -> writeMp3(audio, meta, cover)
                isMp4(audio) -> writeMp4(audio, meta, cover)
                else -> audio
            }
        }.getOrDefault(audio)
    }

    /**
     * **文件级**写入：把 [src] 重新写成带标签的 [dst]，音频数据流式搬运。
     *
     * 为什么需要它：边播边存的音频动辄 20~50MB，[write] 的 ByteArray 版本要把整首读进堆，
     * 超过 `maxMemory/8` 就只能放弃打标签——真机表现就是「无损文件全部未知歌手、没有封面」。
     * 这里改成 FLAC / MP3 只读元数据区、音频帧用固定缓冲区搬，内存占用与文件大小无关。
     *
     * M4A 的 `moov` 可能在文件尾部，流式重排风险高，仍走内存路径；超过 [MP4_INLINE_LIMIT]
     * 直接返回 false（调用方原样落盘，宁可不打标签也不 OOM）。
     *
     * @return true 表示 [dst] 是完整可播的带标签文件；false 表示未处理，调用方应使用 [src]。
     */
    fun writeFile(src: File, dst: File, meta: Meta, cover: ByteArray?): Boolean = runCatching {
        if (!src.isFile || src.length() <= 0L) return false
        RandomAccessFile(src, "r").use { raf ->
            val head = ByteArray(minOf(12L, raf.length()).toInt())
            raf.seek(0)
            raf.readFully(head)
            when {
                flacOffset(head) >= 0 -> writeFlacStream(raf, dst, meta, cover)
                isMp3(head) -> writeMp3Stream(raf, dst, meta, cover)
                isMp4(head) -> {
                    if (src.length() > MP4_INLINE_LIMIT) return false
                    val tagged = write(src.readBytes(), meta, cover)
                    dst.writeBytes(tagged)
                    true
                }
                else -> false
            }
        }
    }.getOrDefault(false)

    // ------------------------------------------------------------ 格式探测

    /** ID3v2 标签总长（含 10 字节头与可选 footer）；无标签返回 0。只读头部 10 字节即可算。 */
    internal fun id3Length(a: ByteArray): Int {
        if (a.size < 10 || ascii(a, 0, 3) != "ID3") return 0
        val ver = a[3].toInt() and 0xFF
        val flags = a[5].toInt() and 0xFF
        return 10 + syncSafeRead(a, 6) + if (ver >= 4 && (flags and 0x10) != 0) 10 else 0
    }

    internal fun isMp3(a: ByteArray): Boolean {
        val id3 = id3Length(a)
        if (id3 > 0) {
            // 「ID3 头 + fLaC」是部分平台给 FLAC 套的 ID3 壳，按 FLAC 处理
            if (id3 + 4 <= a.size && ascii(a, id3, 4) == "fLaC") return false
            return true
        }
        // MPEG 帧同步字：0xFF + (111xxxxxx)
        if (a.size >= 2 && a[0] == 0xFF.toByte() && (a[1].toInt() and 0xE0) == 0xE0) return true
        return false
    }

    /** FLAC 魔数偏移：0 = 直接以 `fLaC` 开头；>0 = 前面有 ID3v2 壳；-1 = 不是 FLAC。 */
    internal fun flacOffset(a: ByteArray): Int {
        if (a.size >= 4 && ascii(a, 0, 4) == "fLaC") return 0
        val id3 = id3Length(a)
        if (id3 > 0 && id3 + 4 <= a.size && ascii(a, id3, 4) == "fLaC") return id3
        return -1
    }

    internal fun isFlac(a: ByteArray): Boolean = flacOffset(a) >= 0

    internal fun isMp4(a: ByteArray): Boolean =
        a.size >= 12 && ascii(a, 4, 4) == "ftyp"

    // ------------------------------------------------------------ MP3 / ID3v2.3

    private fun writeMp3(a: ByteArray, meta: Meta, cover: ByteArray?): ByteArray {
        val pos = id3Length(a).coerceAtMost(a.size)
        val frames = mp3Frames(meta, cover)
        if (frames.isEmpty()) return a
        val body = concat(*frames.toTypedArray())
        // ID3v2.3 头：ID3 + 版本(3,0) + flags(0) + syncsafe(帧区长度，含 footer 时另算)
        val header = concat("ID3".toBytes(), byteArrayOf(3, 0, 0), syncSafe(body.size))
        return concat(header, body, a.copyOfRange(pos, a.size))
    }

    /** ID3v2.3 帧集合；数组顺序即写入顺序。 */
    private fun mp3Frames(meta: Meta, cover: ByteArray?): ArrayList<ByteArray> {
        val frames = ArrayList<ByteArray>()
        meta.title?.takeIf { it.isNotBlank() }?.let { frames += textFrame("TIT2", it) }
        meta.artist?.takeIf { it.isNotBlank() }?.let { frames += textFrame("TPE1", it) }
        meta.album?.takeIf { it.isNotBlank() }?.let { frames += textFrame("TALB", it) }
        meta.albumArtist?.takeIf { it.isNotBlank() }?.let { frames += textFrame("TPE2", it) }
        meta.year?.takeIf { it > 0 }?.let { frames += textFrame("TYER", it.toString()) }
        meta.genre?.takeIf { it.isNotBlank() }?.let { frames += textFrame("TCON", it) }
        meta.trackNo?.takeIf { it > 0 }?.let { frames += textFrame("TRCK", it.toString()) }
        meta.discNumber?.takeIf { it > 0 }?.let { frames += textFrame("TPOS", it.toString()) }
        meta.durationMs?.takeIf { it > 0 }?.let { frames += textFrame("TLEN", it.toString()) }
        meta.comment?.takeIf { it.isNotBlank() }?.let { frames += commentFrame(it) }
        meta.lyrics?.takeIf { it.isNotBlank() }?.let { frames += usltFrame(it) }
        cover?.takeIf { it.isNotEmpty() }?.let { frames += apicFrame(it) }
        return frames
    }

    /** 文本帧：encoding=3(UTF-8) + 文本；v2.3 帧长度用普通 BE32（不是 syncsafe）。 */
    private fun textFrame(id: String, text: String): ByteArray {
        val payload = concat(byteArrayOf(3), text.toByteArray(StandardCharsets.UTF_8))
        return concat(id.toBytes(), be32(payload.size), byteArrayOf(0, 0), payload)
    }

    /** COMM（ID3v2.3 备注）：encoding=3(UTF-8) + 语言("eng") + 空描述(0 结尾) + 文本。 */
    private fun commentFrame(text: String): ByteArray {
        val payload = concat(
            byteArrayOf(3),
            "eng".toBytes(),
            byteArrayOf(0),
            text.toByteArray(StandardCharsets.UTF_8),
        )
        return concat("COMM".toBytes(), be32(payload.size), byteArrayOf(0, 0), payload)
    }

    /**
     * USLT（ID3v2.3 非同步歌词）：encoding=3(UTF-8) + 语言("eng") + 空描述(0 结尾) + LRC 文本。
     * 读取端 extractUslt 从 data[4] 起找描述终止符，解码余下字节 —— 布局与它严格对齐。
     */
    private fun usltFrame(lyrics: String): ByteArray {
        val payload = concat(
            byteArrayOf(3),
            "eng".toBytes(),
            byteArrayOf(0),
            lyrics.toByteArray(StandardCharsets.UTF_8),
        )
        return concat("USLT".toBytes(), be32(payload.size), byteArrayOf(0, 0), payload)
    }

    /** APIC：encoding + MIME(0 结尾) + 图片类型(3=正面封面) + 描述(0 结尾) + 图片字节。 */
    private fun apicFrame(cover: ByteArray): ByteArray {
        val mime = mimeOf(cover)
        val payload = concat(
            byteArrayOf(0),
            concat(mime.toByteArray(StandardCharsets.ISO_8859_1), byteArrayOf(0)),
            byteArrayOf(3, 0),
            cover,
        )
        return concat("APIC".toBytes(), be32(payload.size), byteArrayOf(0, 0), payload)
    }

    // ------------------------------------------------------------ FLAC

    private fun writeFlac(a: ByteArray, meta: Meta, cover: ByteArray?): ByteArray {
        val base = flacOffset(a)
        if (base < 0) return a
        val out = ByteArrayOutputStream()
        // 输出统一去掉「ID3 壳」：FLAC 规范不允许前置 ID3，留着反而让严格的解析器认不出。
        out.write("fLaC".toBytes())
        var p = base + 4
        var last = false
        var sawStreamInfo = false
        // STREAMINFO(type 0) 必须是第一个 block，先原样写出；其余 block 收集起来重建。
        val keep = ArrayList<Pair<Int, ByteArray>>()
        while (!last && p + 4 <= a.size) {
            val h = a[p].toInt() and 0xFF
            last = (h and 0x80) != 0
            val type = h and 0x7F
            val len = be24(a, p + 1)
            p += 4
            if (p + len > a.size) return a
            val data = a.copyOfRange(p, p + len)
            p += len
            if (type == 0) {
                // 先写 STREAMINFO，last 恒为 false —— 后面一定还会跟 VORBIS_COMMENT
                out.write(blockHeader(len, 0, false))
                out.write(data)
                sawStreamInfo = true
            } else if (type != 4 && type != 6 && type != 5) {
                // 丢掉旧的 VORBIS_COMMENT/PICTURE/CUESHEET，保留 SEEKTABLE / APPLICATION
                // （SEEKTABLE 的偏移以首帧头为基准，RFC 9639 §8.5.1，不会因 metadata 变长而失效）
                keep += type to data
            }
        }
        if (!sawStreamInfo) return a // 没有 STREAMINFO 的不是合法 FLAC，别动
        val vc: ByteArray = vorbisComment(meta)
        val pic: ByteArray? = cover?.takeIf { it.isNotEmpty() }?.let { flacPicture(it) }
        val all = ArrayList<Pair<Int, ByteArray>>(keep)
        all += 4 to vc
        if (pic != null) all += 6 to pic
        all.forEachIndexed { i, (type, data) ->
            out.write(blockHeader(data.size, type, i == all.size - 1))
            out.write(data)
        }
        // 音频帧原样接在 metadata 之后
        out.write(a, p, a.size - p)
        return out.toByteArray()
    }

    /** VORBIS_COMMENT：vendor + 注释列表 + framing byte。 */
    private fun vorbisComment(meta: Meta): ByteArray {
        val vendor = "WindTone".toByteArray(StandardCharsets.UTF_8)
        val entries = ArrayList<String>()
        meta.title?.takeIf { it.isNotBlank() }?.let { entries += "TITLE=$it" }
        meta.artist?.takeIf { it.isNotBlank() }?.let { entries += "ARTIST=$it" }
        meta.album?.takeIf { it.isNotBlank() }?.let { entries += "ALBUM=$it" }
        meta.albumArtist?.takeIf { it.isNotBlank() }?.let { entries += "ALBUMARTIST=$it" }
        meta.year?.takeIf { it > 0 }?.let { entries += "DATE=$it" }
        meta.genre?.takeIf { it.isNotBlank() }?.let { entries += "GENRE=$it" }
        meta.trackNo?.takeIf { it > 0 }?.let { entries += "TRACKNUMBER=$it" }
        meta.discNumber?.takeIf { it > 0 }?.let { entries += "DISCNUMBER=$it" }
        meta.comment?.takeIf { it.isNotBlank() }?.let { entries += "COMMENT=$it" }
        // 读取端 LYRICS_KEYS 含 LYRICS；一行一条 LRC 作为单个值写入（Vorbis 允许值含换行）。
        meta.lyrics?.takeIf { it.isNotBlank() }?.let { entries += "LYRICS=$it" }
        val out = ByteArrayOutputStream()
        out.write(le32(vendor.size)); out.write(vendor)
        out.write(le32(entries.size))
        for (e in entries) {
            val b = e.toByteArray(StandardCharsets.UTF_8)
            out.write(le32(b.size)); out.write(b)
        }
        // FLAC 的 VORBIS_COMMENT 块**不带** framing bit（那只属于 Ogg Vorbis 注释头）：
        // 多写 1 字节会让块实际内容与头部声明长度不符，严格解析器可能整块丢弃。
        return out.toByteArray()
    }

    /** FLAC PICTURE block 的 data：type=3 + MIME + 描述 + 尺寸 + 图片字节。 */
    private fun flacPicture(cover: ByteArray): ByteArray {
        val mime = mimeOf(cover).toByteArray(StandardCharsets.ISO_8859_1)
        val out = ByteArrayOutputStream()
        out.write(be32(3)) // 3 = front cover
        out.write(be32(mime.size)); out.write(mime)
        out.write(be32(0)) // 描述长度
        out.write(be32(0)); out.write(be32(0)); out.write(be32(0)); out.write(be32(0)) // w/h/depth/colors
        out.write(be32(cover.size)); out.write(cover)
        return out.toByteArray()
    }

    // ------------------------------------------------------------ 文件级流式写入

    /** M4A 走内存重排的上限；再大就放弃打标签，宁可没标签也不 OOM。 */
    private const val MP4_INLINE_LIMIT = 96L * 1024 * 1024

    /** 单个 metadata block 的软上限；PADDING 超过它直接跳过。 */
    private const val BLOCK_SOFT_LIMIT = 8 * 1024 * 1024

    /**
     * FLAC 流式重写：只把 metadata 区读进内存（通常几百 KB），音频帧用固定缓冲区搬运。
     * 顺带丢掉旧的 PADDING，写完的文件通常比原文件更小。
     */
    private fun writeFlacStream(raf: RandomAccessFile, dst: File, meta: Meta, cover: ByteArray?): Boolean {
        raf.seek(headId3Length(raf).toLong())
        val magic = ByteArray(4)
        raf.readFully(magic)
        if (ascii(magic, 0, 4) != "fLaC") return false
        var streamInfo: ByteArray? = null
        val keep = ArrayList<Pair<Int, ByteArray>>()
        while (true) {
            val h = raf.read()
            if (h < 0) return false
            val last = (h and 0x80) != 0
            val type = h and 0x7F
            val lenBytes = ByteArray(3)
            raf.readFully(lenBytes)
            val len = be24(lenBytes, 0)
            if (len > BLOCK_SOFT_LIMIT) {
                // 只有 PADDING 允许超限：直接跳过（不搬进新文件）
                if (type != 1) return false
                raf.seek(raf.filePointer + len)
            } else {
                val data = ByteArray(len)
                raf.readFully(data)
                when (type) {
                    0 -> streamInfo = data
                    1 -> Unit          // 旧 PADDING：丢弃
                    4, 5, 6 -> Unit    // 旧注释 / CUESHEET / 封面：丢弃后重建
                    else -> keep += type to data
                }
            }
            if (last) break
        }
        val info = streamInfo ?: return false
        val audioOffset = raf.filePointer
        val vc = vorbisComment(meta)
        val pic = cover?.takeIf { it.isNotEmpty() }?.let { flacPicture(it) }
        val tail = ArrayList<Pair<Int, ByteArray>>(keep)
        tail += 4 to vc
        if (pic != null) tail += 6 to pic
        dst.outputStream().buffered(128 * 1024).use { out ->
            out.write("fLaC".toBytes())
            out.write(blockHeader(info.size, 0, false))
            out.write(info)
            tail.forEachIndexed { i, (type, data) ->
                out.write(blockHeader(data.size, type, i == tail.size - 1))
                out.write(data)
            }
            raf.seek(audioOffset)
            raf.copyRemainingTo(out)
        }
        return true
    }

    /** MP3 流式重写：ID3 标签区在内存里重建，音频帧按 128KB 缓冲搬运。 */
    private fun writeMp3Stream(raf: RandomAccessFile, dst: File, meta: Meta, cover: ByteArray?): Boolean {
        val pos = headId3Length(raf)
        val frames = mp3Frames(meta, cover)
        if (frames.isEmpty()) return false
        val body = concat(*frames.toTypedArray())
        dst.outputStream().buffered(128 * 1024).use { out ->
            out.write(concat("ID3".toBytes(), byteArrayOf(3, 0, 0), syncSafe(body.size)))
            out.write(body)
            raf.seek(pos.toLong())
            raf.copyRemainingTo(out)
        }
        return true
    }

    private fun headId3Length(raf: RandomAccessFile): Int {
        val head = ByteArray(10)
        raf.seek(0)
        if (raf.read(head) < 10) return 0
        return id3Length(head)
    }

    private fun RandomAccessFile.copyRemainingTo(out: java.io.OutputStream) {
        val buf = ByteArray(128 * 1024)
        while (true) {
            val n = read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
    }

    // ------------------------------------------------------------ M4A / MP4 ilst

    private class Atom(val type: String, val start: Int, val header: Int, val size: Int) {
        val contentStart: Int get() = start + header
        val end: Int get() = start + size
    }

    private class ShiftResult(val bytes: ByteArray, val upgradedToCo64: Boolean)

    private fun writeMp4(a: ByteArray, meta: Meta, cover: ByteArray?): ByteArray {
        val top = atoms(a, 0, a.size)
        val moov = top.firstOrNull { it.type == "moov" } ?: return a
        if (hasFragmentedMp4Boxes(a, top, moov)) return a
        val baseMoov = rebuildMoov(a, moov, meta, cover) ?: return a
        val mdatAfterMoov = top.any { it.type == "mdat" && it.start > moov.start }
        val mdatBeforeMoov = top.any { it.type == "mdat" && it.start < moov.start }
        val oldMoovSize = moov.end - moov.start
        var finalMoov = baseMoov
        var delta = baseMoov.size - oldMoovSize
        if (mdatAfterMoov && delta != 0) {
            val minOffsetToShift = if (mdatBeforeMoov) moov.start.toLong() else 0L
            var forceCo64 = false
            var converged = false
            repeat(3) {
                if (!converged) {
                    val shifted = shiftMoovChunkOffsets(
                        b = baseMoov,
                        delta = delta.toLong(),
                        minOffsetToShift = minOffsetToShift,
                        forceCo64 = forceCo64,
                    ) ?: return a
                    if (shifted.upgradedToCo64) forceCo64 = true
                    val actualDelta = shifted.bytes.size - oldMoovSize
                    finalMoov = shifted.bytes
                    if (actualDelta == delta) {
                        converged = true
                    } else {
                        delta = actualDelta
                    }
                }
            }
            if (!converged) return a
        }
        val out = ByteArrayOutputStream()
        var p = 0
        for (atom in top) {
            if (atom === moov) {
                if (atom.start > p) out.write(a, p, atom.start - p)
                out.write(finalMoov)
                p = atom.end
            }
        }
        if (p < a.size) out.write(a, p, a.size - p)
        return out.toByteArray()
    }

    private val FRAGMENT_CONTAINER_TYPES = setOf(
        "moov", "trak", "mdia", "minf", "stbl", "mvex", "moof", "traf",
    )

    private fun hasFragmentedMp4Boxes(a: ByteArray, top: List<Atom>, moov: Atom): Boolean {
        if (top.any { it.type == "moof" || it.type == "tfhd" }) return true
        return containsFragmentBoxIn(a, moov)
    }

    private fun containsFragmentBoxIn(a: ByteArray, container: Atom): Boolean {
        for (child in atoms(a, container.contentStart, container.end)) {
            if (child.type == "moof" || child.type == "tfhd" || child.type == "mvex") return true
            if (child.type in FRAGMENT_CONTAINER_TYPES && containsFragmentBoxIn(a, child)) return true
        }
        return false
    }

    private fun shiftMoovChunkOffsets(
        b: ByteArray,
        delta: Long,
        minOffsetToShift: Long,
        forceCo64: Boolean,
    ): ShiftResult? {
        val moov = atoms(b, 0, b.size).singleOrNull { it.type == "moov" } ?: return null
        var upgraded = false
        val parts = ArrayList<ByteArray>()
        for (c in atoms(b, moov.contentStart, moov.end)) {
            if (c.type == "trak") {
                val res = shiftContainer(b, c, listOf("mdia", "minf", "stbl"), 0, delta, minOffsetToShift, forceCo64)
                    ?: return null
                if (res.upgradedToCo64) upgraded = true
                parts += res.bytes
            } else {
                parts += b.copyOfRange(c.start, c.end)
            }
        }
        return ShiftResult(atom("moov", concat(*parts.toTypedArray())), upgraded)
    }

    private fun shiftContainer(
        b: ByteArray,
        box: Atom,
        path: List<String>,
        depth: Int,
        delta: Long,
        minOffsetToShift: Long,
        forceCo64: Boolean,
    ): ShiftResult? {
        var upgraded = false
        val parts = ArrayList<ByteArray>()
        val children = atoms(b, box.contentStart, box.end)
        if (depth < path.size) {
            val want = path[depth]
            for (c in children) {
                if (c.type == want) {
                    val res = shiftContainer(b, c, path, depth + 1, delta, minOffsetToShift, forceCo64)
                        ?: return null
                    if (res.upgradedToCo64) upgraded = true
                    parts += res.bytes
                } else {
                    parts += b.copyOfRange(c.start, c.end)
                }
            }
        } else {
            for (c in children) {
                when (c.type) {
                    "stco" -> {
                        val res = shiftStco(b, c, delta, minOffsetToShift, forceCo64) ?: return null
                        if (res.upgradedToCo64) upgraded = true
                        parts += res.bytes
                    }
                    "co64" -> {
                        val shifted = shiftCo64(b, c, delta, minOffsetToShift) ?: return null
                        parts += shifted
                    }
                    else -> parts += b.copyOfRange(c.start, c.end)
                }
            }
        }
        return ShiftResult(atom(box.type, concat(*parts.toTypedArray())), upgraded)
    }

    private fun shiftStco(
        b: ByteArray,
        stco: Atom,
        delta: Long,
        minOffsetToShift: Long,
        forceCo64: Boolean,
    ): ShiftResult? {
        val cs = stco.contentStart
        if (cs + 8 > stco.end) return null
        val versionFlags = b.copyOfRange(cs, cs + 4)
        if (versionFlags[0].toInt() != 0) return null
        val countLong = beU32(b, cs + 4)
        if (countLong < 0L || cs.toLong() + 8L + countLong * 4L != stco.end.toLong()) return null
        val count = countLong.toInt()
        val shifted = LongArray(count)
        var needCo64 = forceCo64
        for (i in 0 until count) {
            val raw = beU32(b, cs + 8 + i * 4)
            val next = if (raw >= minOffsetToShift) raw + delta else raw
            if (next < 0L) return null
            if (next > 0xFFFF_FFFFL) needCo64 = true
            shifted[i] = next
        }
        return if (needCo64) {
            val payload = ByteArray(8 + count * 8)
            System.arraycopy(versionFlags, 0, payload, 0, 4)
            System.arraycopy(be32(count), 0, payload, 4, 4)
            for (i in 0 until count) {
                System.arraycopy(be64(shifted[i]), 0, payload, 8 + i * 8, 8)
            }
            ShiftResult(atom("co64", payload), upgradedToCo64 = true)
        } else {
            val payload = ByteArray(8 + count * 4)
            System.arraycopy(versionFlags, 0, payload, 0, 4)
            System.arraycopy(be32(count), 0, payload, 4, 4)
            for (i in 0 until count) {
                System.arraycopy(be32(shifted[i].toInt()), 0, payload, 8 + i * 4, 4)
            }
            ShiftResult(atom("stco", payload), upgradedToCo64 = false)
        }
    }

    private fun shiftCo64(
        b: ByteArray,
        co64: Atom,
        delta: Long,
        minOffsetToShift: Long,
    ): ByteArray? {
        val cs = co64.contentStart
        if (cs + 8 > co64.end) return null
        val versionFlags = b.copyOfRange(cs, cs + 4)
        if (versionFlags[0].toInt() != 0) return null
        val countLong = beU32(b, cs + 4)
        if (countLong < 0L || cs.toLong() + 8L + countLong * 8L != co64.end.toLong()) return null
        val count = countLong.toInt()
        val payload = ByteArray(8 + count * 8)
        System.arraycopy(versionFlags, 0, payload, 0, 4)
        System.arraycopy(be32(count), 0, payload, 4, 4)
        for (i in 0 until count) {
            val raw = be64read(b, cs + 8 + i * 8)
            if (raw < 0L) return null
            val next = if (raw >= minOffsetToShift) {
                if (delta > 0L && raw > Long.MAX_VALUE - delta) return null
                raw + delta
            } else {
                raw
            }
            if (next < 0L) return null
            System.arraycopy(be64(next), 0, payload, 8 + i * 8, 8)
        }
        return atom("co64", payload)
    }

    private fun rebuildMoov(a: ByteArray, moov: Atom, meta: Meta, cover: ByteArray?): ByteArray? {
        val children = atoms(a, moov.contentStart, moov.end)
        var udta: Atom? = null
        var found = false
        val parts = ArrayList<ByteArray>()
        var p = moov.contentStart
        for (c in children) {
            if (c.type == "udta") {
                udta = c
                rebuildUdta(a, c, meta, cover)?.let { parts += it } ?: return null
                found = true
            } else {
                parts += a.copyOfRange(c.start, c.end)
            }
            p = c.end
        }
        if (!found) {
            udta = null
            val newUdta = makeUdta(meta, cover)
            parts += newUdta
        }
        val content = concat(*parts.toTypedArray())
        return atom("moov", content)
    }

    private fun rebuildUdta(a: ByteArray, udta: Atom, meta: Meta, cover: ByteArray?): ByteArray? {
        val children = atoms(a, udta.contentStart, udta.end)
        val parts = ArrayList<ByteArray>()
        var found = false
        for (c in children) {
            if (c.type == "meta") {
                rebuildMeta(a, c, meta, cover)?.let { parts += it } ?: return null
                found = true
            } else {
                parts += a.copyOfRange(c.start, c.end)
            }
        }
        if (!found) parts += makeMeta(meta, cover)
        return atom("udta", concat(*parts.toTypedArray()))
    }

    private fun rebuildMeta(a: ByteArray, metaAtom: Atom, meta: Meta, cover: ByteArray?): ByteArray? {
        // meta 的内容前 4 字节是 version/flags，之后才是子 atom
        val cs = metaAtom.contentStart
        if (cs + 4 > metaAtom.end) return null
        val versionFlags = a.copyOfRange(cs, cs + 4)
        val children = atoms(a, cs + 4, metaAtom.end)
        val parts = ArrayList<ByteArray>()
        var found = false
        for (c in children) {
            if (c.type == "ilst") {
                rebuildIlst(a, c, meta, cover)?.let { parts += it } ?: return null
                found = true
            } else {
                parts += a.copyOfRange(c.start, c.end)
            }
        }
        if (!found) parts += makeIlst(meta, cover)
        return atom("meta", concat(versionFlags, *parts.toTypedArray()))
    }

    private fun rebuildIlst(a: ByteArray, ilst: Atom, meta: Meta, cover: ByteArray?): ByteArray? {
        val items = atoms(a, ilst.contentStart, ilst.end).toMutableList()
        val wanted = wantedItems(meta, cover)
        val seen = HashSet<String>()
        val result = ArrayList<ByteArray>()
        for (item in items) {
            val payload = a.copyOfRange(item.start, item.end)
            if (item.type in wanted) {
                // 同名 item 用新值替换（wantedItems 里已构造好），避免重复堆叠
                if (seen.add(item.type)) result += wanted.getValue(item.type)
            } else {
                result += payload
            }
        }
        for ((type, bytes) in wanted) if (seen.add(type)) result += bytes
        return atom("ilst", concat(*result.toTypedArray()))
    }

    private fun makeUdta(meta: Meta, cover: ByteArray?): ByteArray = atom("udta", makeMeta(meta, cover))
    private fun makeMeta(meta: Meta, cover: ByteArray?): ByteArray =
        atom("meta", concat(be32(0), makeIlst(meta, cover)))
    private fun makeIlst(meta: Meta, cover: ByteArray?): ByteArray =
        atom("ilst", concat(*wantedItems(meta, cover).values.toTypedArray()))

    private fun wantedItems(meta: Meta, cover: ByteArray?): LinkedHashMap<String, ByteArray> {
        val m = LinkedHashMap<String, ByteArray>()
        meta.title?.takeIf { it.isNotBlank() }?.let { m["\u00A9nam"] = textItem("\u00A9nam", it) }
        meta.artist?.takeIf { it.isNotBlank() }?.let { m["\u00A9ART"] = textItem("\u00A9ART", it) }
        meta.album?.takeIf { it.isNotBlank() }?.let { m["\u00A9alb"] = textItem("\u00A9alb", it) }
        meta.albumArtist?.takeIf { it.isNotBlank() }?.let { m["aART"] = textItem("aART", it) }
        meta.year?.takeIf { it > 0 }?.let { m["\u00A9day"] = textItem("\u00A9day", it.toString()) }
        meta.genre?.takeIf { it.isNotBlank() }?.let { m["\u00A9gen"] = textItem("\u00A9gen", it) }
        meta.trackNo?.takeIf { it > 0 }?.let { m["trkn"] = trackItem(it) }
        meta.comment?.takeIf { it.isNotBlank() }?.let { m["\u00A9cmt"] = textItem("\u00A9cmt", it) }
        meta.lyrics?.takeIf { it.isNotBlank() }?.let { m["\u00A9lyr"] = textItem("\u00A9lyr", it) }
        cover?.takeIf { it.isNotEmpty() }?.let { m["covr"] = coverItem(it) }
        return m
    }

    /** data atom：version=1(UTF-8) + locale=0 + 文本字节。 */
    private fun textItem(type: String, text: String): ByteArray {
        val payload = text.toByteArray(StandardCharsets.UTF_8)
        val data = atom("data", concat(byteArrayOf(0, 0, 0, 1), be32(0), payload))
        return atom(type, data)
    }

    /** trkn：data(version=0) + 8 字节 [保留, 曲目号, 总数, 保留]（各 BE16）。 */
    private fun trackItem(track: Int): ByteArray {
        val body = concat(be16(0), be16(track.coerceAtMost(0xFFFF)), be16(0), be16(0))
        val data = atom("data", concat(be32(0), be32(0), body))
        return atom("trkn", data)
    }

    /** covr：data version/flags = 0x0000000D(JPEG) 或 0x0000000E(PNG)。 */
    private fun coverItem(cover: ByteArray): ByteArray {
        val flag = if (isPng(cover)) byteArrayOf(0, 0, 0, 14) else byteArrayOf(0, 0, 0, 13)
        val data = atom("data", concat(flag, be32(0), cover))
        return atom("covr", data)
    }

    private fun atom(type: String, content: ByteArray): ByteArray =
        concat(be32(8 + content.size), type.toBytes(), content)

    /** 解析 [from, to) 范围内的一层 atom（支持 ISO/IEC 14496-12 64 位 largesize 与末尾开放式 size=0）。 */
    private fun atoms(a: ByteArray, from: Int, to: Int): List<Atom> {
        val out = ArrayList<Atom>()
        var p = from
        while (p >= 0 && p + 8 <= to && to <= a.size) {
            val rawSize = beU32(a, p)
            val header: Int
            val boxSize: Int
            when (rawSize) {
                0L -> {
                    header = 8
                    boxSize = to - p
                }
                1L -> {
                    if (p + 16 > to) break
                    val largeSize = be64read(a, p + 8)
                    if (largeSize < 16L || largeSize > (to - p).toLong()) break
                    header = 16
                    boxSize = largeSize.toInt()
                }
                else -> {
                    if (rawSize < 8L || rawSize > (to - p).toLong()) break
                    header = 8
                    boxSize = rawSize.toInt()
                }
            }
            out += Atom(ascii(a, p + 4, 4), p, header, boxSize)
            p += boxSize
        }
        return out
    }

    // ------------------------------------------------------------ 二进制工具

    internal fun be32(v: Int): ByteArray = byteArrayOf(
        (v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte(),
    )

    internal fun be64(v: Long): ByteArray = byteArrayOf(
        (v ushr 56).toByte(), (v ushr 48).toByte(), (v ushr 40).toByte(), (v ushr 32).toByte(),
        (v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte(),
    )

    private fun be16(v: Int): ByteArray = byteArrayOf((v ushr 8).toByte(), v.toByte())

    private fun le32(v: Int): ByteArray = byteArrayOf(
        v.toByte(), (v ushr 8).toByte(), (v ushr 16).toByte(), (v ushr 24).toByte(),
    )

    private fun beU32(a: ByteArray, at: Int): Long =
        ((a[at].toLong() and 0xFF) shl 24) or ((a[at + 1].toLong() and 0xFF) shl 16) or
            ((a[at + 2].toLong() and 0xFF) shl 8) or (a[at + 3].toLong() and 0xFF)

    private fun be64read(a: ByteArray, at: Int): Long {
        var v = 0L
        for (i in 0 until 8) {
            v = (v shl 8) or (a[at + i].toLong() and 0xFF)
        }
        return v
    }

    private fun be24(a: ByteArray, at: Int): Int =
        ((a[at].toInt() and 0xFF) shl 16) or ((a[at + 1].toInt() and 0xFF) shl 8) or (a[at + 2].toInt() and 0xFF)

    private fun syncSafeRead(a: ByteArray, at: Int): Int =
        ((a[at].toInt() and 0x7F) shl 21) or ((a[at + 1].toInt() and 0x7F) shl 14) or
            ((a[at + 2].toInt() and 0x7F) shl 7) or (a[at + 3].toInt() and 0x7F)

    /** 把长度编码成 ID3 syncsafe（每字节低 7 位），超过 256MB 截断（ID3 上限）。 */
    private fun syncSafe(v: Int): ByteArray {
        val n = v.coerceAtMost(0x0FFFFFFF)
        return byteArrayOf(
            ((n ushr 21) and 0x7F).toByte(),
            ((n ushr 14) and 0x7F).toByte(),
            ((n ushr 7) and 0x7F).toByte(),
            (n and 0x7F).toByte(),
        )
    }

    private fun blockHeader(len: Int, type: Int, last: Boolean): ByteArray = byteArrayOf(
        ((if (last) 0x80 else 0) or type).toByte(),
        ((len ushr 16) and 0xFF).toByte(),
        ((len ushr 8) and 0xFF).toByte(),
        (len and 0xFF).toByte(),
    )

    private fun ascii(a: ByteArray, at: Int, len: Int): String =
        String(a, at, len, StandardCharsets.ISO_8859_1)

    private fun String.toBytes(): ByteArray = toByteArray(StandardCharsets.ISO_8859_1)

    private fun concat(vararg parts: ByteArray): ByteArray {
        var total = 0
        for (p in parts) total += p.size
        val out = ByteArray(total)
        var off = 0
        for (p in parts) {
            System.arraycopy(p, 0, out, off, p.size)
            off += p.size
        }
        return out
    }

    private fun mimeOf(cover: ByteArray): String = when {
        cover.size >= 8 && cover[0] == 0x89.toByte() && ascii(cover, 1, 3) == "PNG" -> "image/png"
        cover.size >= 3 && cover[0] == 0xFF.toByte() && cover[1] == 0xD8.toByte() -> "image/jpeg"
        cover.size >= 12 && ascii(cover, 0, 4) == "RIFF" && ascii(cover, 8, 4) == "WEBP" -> "image/webp"
        else -> "image/jpeg"
    }

    private fun isPng(cover: ByteArray): Boolean =
        cover.size >= 8 && cover[0] == 0x89.toByte() && ascii(cover, 1, 3) == "PNG"
}
