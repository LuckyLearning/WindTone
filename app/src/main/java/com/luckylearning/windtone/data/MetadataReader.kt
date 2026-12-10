package com.luckylearning.windtone.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log

/**
 * 基于系统 MediaMetadataRetriever 的标签读取（标题 / 歌手 / 专辑 / 时长 / 内嵌封面）。
 * MediaMetadataRetriever 支持 mp3 / flac / wav / m4a / aac / ogg / opus 等主流容器。
 */
object MetadataReader {

    data class Info(
        val title: String?,
        val artist: String?,
        val album: String?,
        val durationMs: Long,
        val genre: String? = null,
        val year: Int? = null,
        val albumArtist: String? = null,
        val discNumber: Int? = null,
        val trackNumber: Int? = null,
    )

    /**
     * 读标签：先走系统 MMR，缺关键字段时用字节级解析兜底。
     *
     * MMR 对 SAF `content://` 文档 uri 支持很弱（FLAC 尤其），真机表现就是「边播边存
     * 下来的歌标签写进去了，扫描后还是未知歌手」。这里在标题/歌手/专辑任一为空时，
     * 再读文件头用项目自己的 [EmbeddedAudioInfo] 解析同一套容器格式，形成读写闭环。
     */
    fun read(context: Context, uri: Uri): Info? {
        val fromMmr = readMmr(context, uri)
        val needFallback = fromMmr == null ||
            fromMmr.title.isNullOrBlank() ||
            fromMmr.artist.isNullOrBlank() ||
            fromMmr.album.isNullOrBlank()
        if (!needFallback) return fromMmr
        val name = uri.lastPathSegment.orEmpty()
        val bytes = runCatching {
            EmbeddedAudioInfo.read(context, uri, AudioFormats.extensionOf(name), null, false)
        }.getOrNull() ?: return fromMmr
        return Info(
            title = fromMmr?.title?.takeIf { it.isNotBlank() } ?: bytes.title,
            artist = fromMmr?.artist?.takeIf { it.isNotBlank() } ?: bytes.artist,
            album = fromMmr?.album?.takeIf { it.isNotBlank() } ?: bytes.album,
            durationMs = fromMmr?.durationMs?.takeIf { it > 0 } ?: 0L,
            genre = fromMmr?.genre,
            year = fromMmr?.year,
            albumArtist = fromMmr?.albumArtist,
            discNumber = fromMmr?.discNumber,
            trackNumber = fromMmr?.trackNumber,
        )
    }

    private fun readMmr(context: Context, uri: Uri): Info? {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            val genreRaw = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
            val yearRaw = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)
            val albumArtistRaw = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
            val discRaw = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER)
            } else null
            val trackRaw = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
            Info(
                title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE),
                artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L,
                genre = normalizeGenre(genreRaw),
                year = parseYearLabel(yearRaw),
                albumArtist = normalizeAlbumArtist(albumArtistRaw),
                discNumber = parseDiscNumber(discRaw),
                trackNumber = parseDiscNumber(trackRaw), // 复用「首段数字」解析曲序
            )
        } catch (t: Throwable) {
            Log.w(TAG, "读取元数据失败: $uri", t)
            null
        } finally {
            runCatching { mmr.release() }
        }
    }

    fun embeddedPicture(context: Context, uri: Uri): ByteArray? {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            mmr.embeddedPicture
        } catch (t: Throwable) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }

    private const val TAG = "MetadataReader"
}

/** 支持播放的音频扩展名（ExoPlayer 原生解码） */
object AudioFormats {

    val SUPPORTED = setOf(
        "mp3", "mp2", "mpga", "flac", "wav", "wave",
        "m4a", "m4b", "aac", "ogg", "oga", "opus", "amr",
    )

    /** 已知但当前内核不支持的格式，扫描时跳过并统计 */
    val UNSUPPORTED = setOf("wma", "ape", "dsf", "dff", "tak", "tta", "m4p")

    private val SUPPORTED_MIME = setOf(
        "audio/mpeg", "audio/mp3", "audio/x-mp3", "audio/mpeg3",
        "audio/flac", "audio/x-flac",
        "audio/wav", "audio/wave", "audio/x-wav",
        "audio/mp4", "audio/m4a", "audio/x-m4a", "audio/aac", "audio/aacp",
        "audio/ogg", "audio/x-ogg", "audio/vorbis", "audio/opus",
        "audio/amr", "audio/3gpp",
    )

    fun extensionOf(name: String): String = name.substringAfterLast('.', "").lowercase()

    fun isSupported(name: String): Boolean = extensionOf(name) in SUPPORTED

    /** 部分老设备的 DISPLAY_NAME 为空，此时退化为按 MIME 判断 */
    fun isSupportedMime(mime: String?): Boolean =
        mime != null && mime.substringBefore(';').trim().lowercase() in SUPPORTED_MIME

    fun isKnownUnsupported(name: String): Boolean = extensionOf(name) in UNSUPPORTED
}
