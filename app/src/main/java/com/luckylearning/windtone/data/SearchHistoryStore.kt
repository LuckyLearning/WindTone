package com.luckylearning.windtone.data

import androidx.room.withTransaction
import com.luckylearning.windtone.data.db.MusicDb

/**
 * 搜索历史（本地曲库搜索与在线搜索**共用一份**）。
 *
 * 为什么不各存一份：用户心智里「搜过的词」只有一套，在线搜完切回本地还要再记一遍没有意义；
 * 共用同一张 `search_history` 表也避免新增表 / 数据库版本升级。
 *
 * 所有方法都返回最新列表，调用方拿到就能直接更新界面，不必再查一次。
 */
object SearchHistoryStore {

    /** 历史只留最近 10 条：再多就把搜索页顶满，且老词几乎不会再点 */
    const val LIMIT = 10

    suspend fun recent(db: MusicDb): List<String> = db.searchHistoryDao().recent(LIMIT)

    /** 记录一次搜索：已存在则置顶并累加 hits，超出上限裁掉最老的 */
    suspend fun record(db: MusicDb, query: String): List<String> {
        val q = query.trim()
        if (q.isEmpty()) return recent(db)
        return db.withTransaction {
            // 时间戳必须严格大于库内已有值：同一毫秒内连记两次（或系统时钟回拨）时，
            // 仅按 usedAt 排序会出现「刚搜的词没置顶」，再加 1ms 兜底。
            val now = maxOf(System.currentTimeMillis(), db.searchHistoryDao().maxUsedAt() + 1)
            db.searchHistoryDao().add(q, now)
            db.searchHistoryDao().trim(LIMIT)
            recent(db)
        }
    }

    /** 删除单条 */
    suspend fun delete(db: MusicDb, query: String): List<String> {
        db.searchHistoryDao().delete(query)
        return recent(db)
    }

    /** 清空全部 */
    suspend fun clear(db: MusicDb) {
        db.searchHistoryDao().clear()
    }

    /**
     * 撤销删除：把快照按顺序写回。
     *
     * 顺序按 [snapshot] 的倒序逐条 add —— DAO 的 `add` 用 ON CONFLICT 更新时间戳，
     * 所以最后写回的那条会成为最新，正好对应快照里最新的那一项。
     */
    suspend fun restore(db: MusicDb, snapshot: List<String>): List<String> =
        db.withTransaction {
            val base = System.currentTimeMillis()
            snapshot.asReversed().forEachIndexed { index, q ->
                val trimmed = q.trim()
                if (trimmed.isNotEmpty()) {
                    db.searchHistoryDao().add(trimmed, base + index)
                }
            }
            db.searchHistoryDao().trim(LIMIT)
            recent(db)
        }
}
