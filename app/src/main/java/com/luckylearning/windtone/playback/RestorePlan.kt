package com.luckylearning.windtone.playback

import com.luckylearning.windtone.data.db.PlayerStateEntity
import com.luckylearning.windtone.data.model.Song

/**
 * 断点续播的**决策结果**（纯数据，不含副作用）。
 *
 * 从 `PlaybackEngine.restoreQueue` 抽出：恢复逻辑里最容易错的是「什么条件下该恢复、
 * 恢复哪一段、当前曲下标怎么定」，而真正碰 `MediaController` 的动作只有最后几步。
 * 把决策独立出来后，这段分支可以在 JVM 单测里穷举（曲库空 / 无播放态 / 歌已删 /
 * 队列部分失效 / 正常恢复），不必拉起播放器。
 */
internal sealed interface RestorePlan {

    /** 曲库还没就绪（冷启动竞速中），这一次先不恢复，等下一次调用 */
    data object WaitForLibrary : RestorePlan

    /** 没有任何播放态可恢复（首次安装 / 状态被清空） */
    data object NothingToRestore : RestorePlan

    /** 上次的当前曲已不在曲库（被删 / 被移出），不必再重试 */
    data object StaleState : RestorePlan

    /**
     * 可以恢复。
     *
     * @param songs      要摆进播放器的队列
     * @param index      当前曲在 [songs] 中的下标（已夹取到合法范围）
     * @param positionMs 恢复到的播放位置
     * @param state      上次的播放态（循环 / 随机），可能为 null
     * @param fromQueue  是否来自持久化队列（false = 退化成「整库当队列」的单曲恢复）
     */
    data class Restore(
        val songs: List<Song>,
        val index: Int,
        val positionMs: Long,
        val state: PlayerStateEntity?,
        val fromQueue: Boolean,
    ) : RestorePlan
}

/**
 * 纯决策：给定曲库快照、上次队列主键与播放态，算出该怎么恢复。
 *
 * 优先级：
 *  1. 持久化队列能映射出歌 → 按原顺序恢复（当前曲用 `currentSongId` 定位）；
 *  2. 队列主键还在但这一次映射不到歌 → 等待下一次（开机存储未就绪）；
 *  3. 没有队列但记得当前曲 → 整库当队列，定位到那首；
 *  4. 当前曲也已不在曲库 → [RestorePlan.StaleState]，不再重试。
 */
internal fun planRestore(
    librarySongs: List<Song>,
    queueIds: List<Long>,
    state: PlayerStateEntity?,
): RestorePlan {
    if (librarySongs.isEmpty()) return RestorePlan.WaitForLibrary
    val position = (state?.positionMs ?: 0L).coerceAtLeast(0L)

    // 1) 优先整队列恢复：队列里可能有已删除的歌，映射不到的直接跳过
    if (queueIds.isNotEmpty()) {
        val byId = librarySongs.associateBy { it.dbId }
        val restored = queueIds.mapNotNull { byId[it] }
        if (restored.isNotEmpty()) {
            val index = restored.indexOfFirst { it.dbId == state?.currentSongId }
                .takeIf { it >= 0 } ?: 0
            val pos = restoredPositionMs(position, restored[index].durationMs)
            return RestorePlan.Restore(restored, index, pos, state, fromQueue = true)
        }
        // 队列主键还在，但这一次一首都映射不到：多半是开机存储未就绪 / 软删尚未恢复。
        // 不能当成「歌已删」永久放弃，否则扫描恢复后也不会再续播。
        return RestorePlan.WaitForLibrary
    }

    // 2) 退化为单曲恢复（只记得当前曲）：整库当队列
    val currentId = state?.currentSongId ?: return RestorePlan.NothingToRestore
    val idx = librarySongs.indexOfFirst { it.dbId == currentId }
    if (idx < 0) return RestorePlan.StaleState
    val pos = restoredPositionMs(position, librarySongs[idx].durationMs)
    return RestorePlan.Restore(librarySongs, idx, pos, state, fromQueue = false)
}

/**
 * 恢复的进度落点：上次进度已经在曲尾（上一轮播完 / 退出前最后一刻）时从头播。
 *
 * 否则重启后会把最后一首的最后几十毫秒播完就停 —— 用户看到的是「点了播放、
 * 队列摆好了却没声音」，也就是「重启后不能继续队列播放」（2026-12-30 实机复现：
 * 进度 175060ms / 时长 175047ms，恢复后 0.2 秒即 STOPPED）。
 *
 * 时长未知（在线曲还没拿到 metadata）时不做判断，原样恢复。
 */
internal const val RESTORE_NEAR_END_MS = 1_500L

internal fun restoredPositionMs(savedMs: Long, durationMs: Long): Long {
    val pos = savedMs.coerceAtLeast(0L)
    // 只有时长超过尾判窗口的曲目才谈得上「停在曲尾」：对更短的片段，
    // `durationMs - RESTORE_NEAR_END_MS` 是负数，任何进度都会被误判成已播完。
    if (durationMs <= RESTORE_NEAR_END_MS) return pos
    return if (pos >= durationMs - RESTORE_NEAR_END_MS) 0L else pos
}
