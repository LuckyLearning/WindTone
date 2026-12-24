package com.luckylearning.windtone.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * 应用数据库（v10）。
 *
 * 十二张表分三类（详见 docs/reference/数据库设计-MusicDb.md）：
 *  - **曲库**：[SongEntity]、[FolderEntity] —— 扫描得来的数据，可由重扫重建；
 *  - **用户数据**：[SongStateEntity]、[DislikedSongEntity]、[PlaylistEntity]、
 *    [PlaylistSongEntity]、[SubscriptionEntity]、[SubscriptionTrackEntity]、
 *    [QueueSongEntity]、[PlayerStateEntity]、[SearchHistoryEntity]、[ListenLogEntity]
 *    —— 不可再生；其中 [DislikedSongEntity] 与 [ListenLogEntity] 无外键，
 *    按规范化歌名 + 歌手独立存在，不随单曲文件删除而清除；
 *  - 派生缓存（封面）不入库，放 `cacheDir/covers`。
 *
 * ⚠️ **本版不保留任何历史迁移路径**（产品口径：不做跨版本兼容，安装即全新）。
 * 因此 `fallbackToDestructiveMigration()` 是唯一的版本兜底：结构对不上就整库重建，
 * 曲库由重扫恢复，歌单 / 收藏 / 统计会丢。
 *
 * 改 schema 时：version +1 → 同步更新 docs/reference/数据库设计-MusicDb.md → 重新导出 schema 快照。
 * 若日后需要保住用户数据，再补 `addMigrations(...)` 即可（Room 会优先走迁移而非兜底）。
 */
@Database(
    entities = [
        SongEntity::class,
        FolderEntity::class,
        SongStateEntity::class,
        DislikedSongEntity::class,
        PlaylistEntity::class,
        PlaylistSongEntity::class,
        SubscriptionEntity::class,
        SubscriptionTrackEntity::class,
        QueueSongEntity::class,
        PlayerStateEntity::class,
        SearchHistoryEntity::class,
        ListenLogEntity::class,
    ],
    version = 10,
    exportSchema = true,
)
abstract class MusicDb : RoomDatabase() {

    abstract fun songDao(): SongDao
    abstract fun folderDao(): FolderDao
    abstract fun songStateDao(): SongStateDao
    abstract fun dislikedSongDao(): DislikedSongDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun subscriptionDao(): SubscriptionDao
    abstract fun queueDao(): QueueDao
    abstract fun playerStateDao(): PlayerStateDao
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun listenLogDao(): ListenLogDao

    companion object {
        const val DB_NAME = "music_player.db"

        @Volatile
        private var instance: MusicDb? = null

        /**
         * 测试专用：注入内存库。
         *
         * 生产路径永远不写它（保持 null）。之所以需要：在线列表的「收进即幂等 / 同名合并」
         * 是数据层行为，用内存库验证才能在几条用例里跑完，不必反复建真实数据库文件。
         */
        @Volatile
        internal var testOverride: MusicDb? = null

        fun get(context: Context): MusicDb = testOverride ?: instance ?: synchronized(this) {
            testOverride ?: instance ?: Room.databaseBuilder(
                context.applicationContext,
                MusicDb::class.java,
                DB_NAME,
            )
                .fallbackToDestructiveMigration()
                .build()
                .also { instance = it }
        }
    }
}
