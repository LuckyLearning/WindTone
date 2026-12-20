package com.luckylearning.windtone.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.online.source.OnlineTrack
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

/**
 * 在线列表详情的工具状态（搜索 / 多选 / 排序 / 分组）。
 *
 * 这些状态原本藏在 [OnlineTrackDetail] 内部，工具芯片嵌在头部卡片里。
 * 现在工具统一收进顶栏「更多」菜单，状态必须由 [OnlinePage] 持有，
 * 才能让顶栏菜单与列表读写同一份。同一时刻只显示一份详情，切换详情时 [reset]。
 */
internal class OnlineListToolState {
    var query by mutableStateOf("")
    var selecting by mutableStateOf(false)
    val selected = mutableStateListOf<String>()
    var sort by mutableStateOf(OnlineDetailSort.ORIGINAL)
    var group by mutableStateOf(OnlineDetailGroup.NONE)

    /** 列表是否够长到需要搜索（由 OnlineTrackDetail 写入，供顶栏菜单判断） */
    var searchable by mutableStateOf(false)
    /** 当前曲目是否在可见列表里（定位当前是否可用） */
    var canLocate by mutableStateOf(false)

    // 动作句柄：由当前详情在组合时写入，顶栏「更多」菜单调用；reset 不清这些接线
    var onToggleSelecting: () -> Unit = {}
    var onLocate: () -> Unit = {}
    var onDownloadAll: (() -> Unit)? = null

    fun reset() {
        query = ""
        selecting = false
        selected.clear()
        sort = OnlineDetailSort.ORIGINAL
        group = OnlineDetailGroup.NONE
    }
}

/** 在线歌单详情的只读排序方式；默认保持平台顺序。 */
internal enum class OnlineDetailSort { ORIGINAL, ARTIST, ALBUM }

/** 分组方式；分组会自动把同一组曲目聚到一起，但不会改写平台数据。 */
internal enum class OnlineDetailGroup { NONE, ARTIST, ALBUM }

internal sealed interface OnlineDetailEntry {
    val key: String

    data class Header(override val key: String, val label: String) : OnlineDetailEntry
    data class Track(override val key: String, val index: Int, val track: OnlineTrack) : OnlineDetailEntry
}

internal const val UNKNOWN_ARTIST_LABEL = "未知歌手"
internal const val UNKNOWN_ALBUM_LABEL = "未知专辑"

internal fun filterOnlineTracks(tracks: List<OnlineTrack>, query: String): List<OnlineTrack> {
    val q = query.trim()
    if (q.isEmpty()) return tracks
    return tracks.filter { track ->
        track.title.contains(q, ignoreCase = true) ||
            track.artist.contains(q, ignoreCase = true) ||
            track.album.orEmpty().contains(q, ignoreCase = true)
    }
}

internal fun sortOnlineTracks(tracks: List<OnlineTrack>, sort: OnlineDetailSort): List<OnlineTrack> = when (sort) {
    OnlineDetailSort.ORIGINAL -> tracks
    OnlineDetailSort.ARTIST -> tracks.sortedWith(
        compareBy<OnlineTrack> { it.artist.ifBlank { UNKNOWN_ARTIST_LABEL }.lowercase(Locale.ROOT) }
            .thenBy { it.album.orEmpty().lowercase(Locale.ROOT) }
            .thenBy { it.title.lowercase(Locale.ROOT) },
    )
    OnlineDetailSort.ALBUM -> tracks.sortedWith(
        compareBy<OnlineTrack> { (it.album?.takeIf(String::isNotBlank) ?: UNKNOWN_ALBUM_LABEL).lowercase(Locale.ROOT) }
            .thenBy { it.artist.lowercase(Locale.ROOT) }
            .thenBy { it.title.lowercase(Locale.ROOT) },
    )
}

internal fun groupLabel(track: OnlineTrack, group: OnlineDetailGroup): String = when (group) {
    OnlineDetailGroup.NONE -> ""
    OnlineDetailGroup.ARTIST -> track.artist.ifBlank { UNKNOWN_ARTIST_LABEL }
    OnlineDetailGroup.ALBUM -> track.album?.takeIf { it.isNotBlank() } ?: UNKNOWN_ALBUM_LABEL
}

/** 过滤 → 排序 → 分组聚合，返回列表里的最终顺序（播放/定位都以它为准）。 */
internal fun arrangeOnlineTracks(
    tracks: List<OnlineTrack>,
    query: String,
    sort: OnlineDetailSort,
    group: OnlineDetailGroup,
): List<OnlineTrack> {
    val sorted = sortOnlineTracks(filterOnlineTracks(tracks, query), sort)
    if (group == OnlineDetailGroup.NONE) return sorted
    return sorted.sortedBy { groupLabel(it, group).lowercase(Locale.ROOT) }
}

internal fun groupOnlineEntries(ordered: List<OnlineTrack>, group: OnlineDetailGroup): List<OnlineDetailEntry> {
    if (group == OnlineDetailGroup.NONE) {
        return ordered.mapIndexed { index, track ->
            OnlineDetailEntry.Track(track.stableKey, index, track)
        }
    }
    val out = ArrayList<OnlineDetailEntry>(ordered.size + 8)
    var lastLabel: String? = null
    ordered.forEachIndexed { index, track ->
        val label = groupLabel(track, group)
        if (label != lastLabel) {
            out += OnlineDetailEntry.Header("header:${group.name}:$index:$label", label)
            lastLabel = label
        }
        out += OnlineDetailEntry.Track(track.stableKey, index, track)
    }
    return out
}

/** 随机打乱一份只读投影；传入固定 Random 时便于测试。 */
internal fun shuffledOnlineTracks(tracks: List<OnlineTrack>, random: Random = Random.Default): List<OnlineTrack> =
    tracks.shuffled(random)

/** 从歌单曲目提取用于找相似歌单的歌手关键词（去重，最多 3 个，忽略“未知歌手”）。 */
internal fun similarArtistKeywords(tracks: List<OnlineTrack>): List<String> = tracks.asSequence()
    .map { it.artist.trim() }
    .filter { it.isNotEmpty() && it != UNKNOWN_ARTIST_LABEL }
    .flatMap { raw ->
        raw.split('、', ',', '/', ';', '&').asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }
    .distinct()
    .take(3)
    .toList()

private val PUNCTUATION = Regex("[\\s\\p{Punct}·・，。！？、（）()【】\\[\\]《》<>\"'“”‘’]")

internal fun normalizeTitleForMatch(raw: String): String =
    raw.lowercase(Locale.ROOT).replace(PUNCTUATION, "")

internal fun artistTokens(raw: String): Set<String> = raw.split('、', ',', '/', ';', '&', ' ')
    .map { it.lowercase(Locale.ROOT).replace(PUNCTUATION, "") }
    .filter { it.isNotEmpty() }
    .toSet()

/**
 * 跨平台 / 本地替换的匹配规则：歌名规范化后完全一致，且歌手有交集；
 * 若目标歌手未知，则只按歌名匹配。避免用模糊标题把一首歌换成另一首。
 */
internal fun sameTitleAndArtist(
    targetTitle: String,
    targetArtist: String,
    candidateTitle: String,
    candidateArtist: String,
): Boolean {
    val a = normalizeTitleForMatch(targetTitle)
    val b = normalizeTitleForMatch(candidateTitle)
    if (a.isEmpty() || a != b) return false
    if (isUnknownArtist(targetArtist)) return true
    if (isUnknownArtist(candidateArtist)) return false
    val ta = artistTokens(targetArtist)
    val ca = artistTokens(candidateArtist)
    return ta.any { it in ca } || ca.any { it in ta }
}

private fun isUnknownArtist(raw: String): Boolean {
    val trimmed = raw.trim()
    return trimmed.isEmpty() || trimmed == UNKNOWN_ARTIST_LABEL || artistTokens(raw).isEmpty()
}

internal fun replaceCandidatesFromOnline(
    target: OnlineTrack,
    results: List<OnlineTrack>,
): List<OnlineTrack> = results.asSequence()
    .filter { it.stableKey != target.stableKey }
    .filter { sameTitleAndArtist(target.title, target.artist, it.title, it.artist) }
    .distinctBy { it.stableKey }
    .toList()

internal fun replaceCandidatesFromLocal(
    target: OnlineTrack,
    localSongs: List<Song>,
): List<Song> = localSongs.asSequence()
    .filter { sameTitleAndArtist(target.title, target.artist, it.title, it.artist.orEmpty()) }
    .distinctBy { it.stableKey }
    .toList()

internal fun formatOnlineTime(ms: Long): String {
    if (ms <= 0L) return ""
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ms))
}
