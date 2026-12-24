package com.luckylearning.windtone.data

import androidx.room.withTransaction
import com.luckylearning.windtone.data.db.DislikedSongDao
import com.luckylearning.windtone.data.db.DislikedSongEntity
import com.luckylearning.windtone.data.db.MusicDb
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 「不喜欢」持久化仓库：复合身份精确查询 + 有界 LRU 缓存 + 同身份查询合并。
 *
 * 性能约束（方案 §5.5）：
 * - 查询只按 `(normalizedTitle, normalizedArtist)` 走 SQLite 复合主键索引的 EXISTS；
 * - 缓存只保存近期 true/false，容量固定 [MAX_CACHE_SIZE]，启动时绝不加载全表；
 * - 同身份并发查询合并（single-flight），避免多个 UI 观察者重复打数据库；
 * - 标记 / 取消 / 恢复成功立即更新缓存并递增代次，否决在途旧查询结果回填。
 *
 * 写操作由 [CurrentSongDislikeUseCase] 收口：普通歌曲行拿不到本仓库的任意标记接口。
 */
internal class DislikeRepository(
    private val db: MusicDb,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    maxCacheSize: Int = MAX_CACHE_SIZE,
    /** 诊断钩子：单测用它断言 DAO 查询次数与缓存命中（生产不传）。 */
    private val onDaoQuery: () -> Unit = {},
) {
    private val dao: DislikedSongDao get() = db.dislikedSongDao()

    private val lock = Any()
    private val cache = object : LinkedHashMap<DislikeIdentity, Boolean>(maxCacheSize, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<DislikeIdentity, Boolean>?): Boolean =
            size > maxCacheSize
    }
    private val inflight = mutableMapOf<DislikeIdentity, CompletableDeferred<Boolean>>()
    private val writeMutex = Mutex()
    @Volatile private var generation = 0L

    private val _changes = MutableSharedFlow<Unit>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    /** 标记 / 取消 / 恢复后的变更信号，供管理列表按需刷新。 */
    val changes: SharedFlow<Unit> = _changes.asSharedFlow()

    /** 仅读缓存（不触发 DAO）；null 表示未命中，供预取与「未命中才临时暂停」判定。 */
    fun peek(identity: DislikeIdentity): Boolean? = synchronized(lock) { cache[identity] }

    suspend fun isDisliked(identity: DislikeIdentity): Boolean {
        val gen = generation
        val (pending, owner) = synchronized(lock) {
            cache[identity]?.let { return it }
            val existing = inflight[identity]
            if (existing != null) {
                existing to false
            } else {
                CompletableDeferred<Boolean>().also { inflight[identity] = it } to true
            }
        }
        if (owner) {
            try {
                val result = withContext(io) {
                    onDaoQuery()
                    dao.isDisliked(identity.normalizedTitle, identity.normalizedArtist)
                }
                synchronized(lock) {
                    // 查询期间若发生写操作，放弃回填（缓存已由写操作置为新值）
                    if (gen == generation) cache[identity] = result
                }
                pending.complete(result)
            } catch (t: Throwable) {
                pending.completeExceptionally(t)
            } finally {
                synchronized(lock) {
                    if (inflight[identity] === pending) inflight.remove(identity)
                }
            }
        }
        return pending.await()
    }

    /** 标记或取消一个精确身份；事务安全，写完立即更新缓存并失效在途查询。 */
    suspend fun setDisliked(
        identity: DislikeIdentity,
        displayTitle: String,
        displayArtist: String,
        disliked: Boolean,
    ) = writeMutex.withLock {
        withContext(io) {
            db.withTransaction {
                if (disliked) {
                    dao.mark(
                        title = identity.normalizedTitle,
                        artist = identity.normalizedArtist,
                        displayTitle = displayTitle,
                        displayArtist = displayArtist,
                        dislikedAt = System.currentTimeMillis(),
                    )
                } else {
                    dao.unmark(identity.normalizedTitle, identity.normalizedArtist)
                }
            }
        }
        synchronized(lock) {
            generation++
            cache[identity] = disliked
        }
        _changes.tryEmit(Unit)
    }

    suspend fun dislikedPage(limit: Int, offset: Int): List<DislikedSongEntity> =
        withContext(io) { dao.page(limit.coerceAtLeast(1), offset.coerceAtLeast(0)) }

    suspend fun count(): Int = withContext(io) { dao.count() }

    /** 仅供测试 / 维护入口清空，不暴露给歌曲行。 */
    suspend fun clear() = writeMutex.withLock {
        withContext(io) { dao.clear() }
        synchronized(lock) {
            generation++
            cache.clear()
        }
        _changes.tryEmit(Unit)
    }

    /** 当前缓存条目数（诊断与单测用）。 */
    fun cacheSize(): Int = synchronized(lock) { cache.size }

    companion object {
        const val MAX_CACHE_SIZE = 192
    }
}
