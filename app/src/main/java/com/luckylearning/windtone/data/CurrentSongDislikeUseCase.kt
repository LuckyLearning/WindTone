package com.luckylearning.windtone.data

import com.luckylearning.windtone.data.db.DislikedSongEntity
import kotlinx.coroutines.flow.SharedFlow

/**
 * 点击瞬间读取到的「当前 MediaItem 快照」。
 *
 * [mediaId] 仅用于落库前的并发保护（确认点击后没有切歌），
 * 不参与不喜欢身份匹配；匹配只使用 [identity]（规范化歌名 + 歌手）。
 */
data class CurrentSongSnapshot(
    val mediaId: String,
    val identity: DislikeIdentity?,
    val displayTitle: String,
    val displayArtist: String,
)

/**
 * 不喜欢功能的唯一对外入口。
 *
 * 产品硬约束（方案 §2.1）：**只有完整播放页的当前歌曲可以新增不喜欢标记**。
 * 因此本用例不提供「按任意 Song / 任意身份标记不喜欢」的接口：
 * - 新增标记只能走 [markCurrent]，必须传点击瞬间从 PlaybackEngine 读取的快照，
 *   落库前再次核对当前 MediaItem 未变化；
 * - 管理列表与其它页面只能调用 [unmark] 恢复，或 [isDisliked] 查询；
 * - 查询与去重只使用规范化歌名 + 歌手，不回退到平台 ID、文件路径或媒体 ID。
 */
class CurrentSongDislikeUseCase internal constructor(
    private val repository: DislikeRepository,
) {
    @Volatile
    private var snapshotProvider: (() -> CurrentSongSnapshot?)? = null

    /** 由统一播放引擎绑定当前 MediaItem 快照读取器（应用级单例，仅绑定一次）。 */
    internal fun bindCurrentSnapshot(provider: () -> CurrentSongSnapshot?) {
        snapshotProvider = provider
    }

    val changes: SharedFlow<Unit> get() = repository.changes

    suspend fun isDisliked(identity: DislikeIdentity): Boolean = repository.isDisliked(identity)

    /** 仅读有界缓存，不触发 DAO（供播放引擎预取与未命中判定）。 */
    fun peekDisliked(identity: DislikeIdentity): Boolean? = repository.peek(identity)

    /**
     * 标记 / 取消当前歌曲。返回 false 表示点击瞬间已切歌或身份缺失，本次操作被拒绝。
     */
    suspend fun markCurrent(snapshot: CurrentSongSnapshot, disliked: Boolean): Boolean {
        val identity = snapshot.identity ?: return false
        val current = snapshotProvider?.invoke() ?: return false
        if (current.mediaId != snapshot.mediaId || current.identity != identity) return false
        repository.setDisliked(identity, snapshot.displayTitle, snapshot.displayArtist, disliked)
        return true
    }

    /** 管理列表「取消不喜欢」/「取消不喜欢并播放」专用：只能移除标记，不能新增。 */
    suspend fun unmark(identity: DislikeIdentity) {
        repository.setDisliked(identity, "", "", false)
    }

    suspend fun dislikedPage(limit: Int, offset: Int): List<DislikedSongEntity> =
        repository.dislikedPage(limit, offset)

    suspend fun count(): Int = repository.count()
}
