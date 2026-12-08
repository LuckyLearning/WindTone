package com.luckylearning.windtone.data.online

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.data.db.MusicDb
import com.luckylearning.windtone.data.db.SongEntity
import com.luckylearning.windtone.data.model.SongSource
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 融合后「最近播放」只有一份：本地曲与在线曲按最后播放时间混排，
 * 不再按 `songs.source` 切到两个入口里。
 */
@RunWith(RobolectricTestRunner::class)
class OnlineRecentTest {

    private lateinit var context: Context
    private lateinit var db: MusicDb

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MusicDb::class.java)
            .allowMainThreadQueries()
            .build()
        MusicDb.testOverride = db
    }

    @After
    fun tearDown() {
        MusicDb.testOverride = null
        db.close()
    }

    @Test
    fun `本地与在线曲按最近播放倒序合为一表`() = runBlocking {
        val ids = db.songDao().insertAll(
            listOf(
                SongEntity(uri = "content://local/1", source = "MEDIA_STORE", title = "本地歌"),
                SongEntity(uri = "lx:kw:1", source = SongSource.ONLINE.name, title = "在线一号"),
                SongEntity(uri = "lx:kw:2", source = SongSource.ONLINE.name, title = "在线二号"),
            ),
        )
        val state = db.songStateDao()
        state.ensure(ids[0], 0)
        state.bump(ids[0], 900)   // 本地最近
        state.ensure(ids[1], 0)
        state.bump(ids[1], 100)
        state.ensure(ids[2], 0)
        state.bump(ids[2], 200)

        val recent = OnlineRecent.songs(context)

        assertEquals(
            "本地与在线按时间倒序混排",
            listOf("本地歌", "在线二号", "在线一号"),
            recent.map { it.title },
        )
        assertEquals(
            "DAO 查询本身也不按来源过滤",
            listOf(ids[0], ids[2], ids[1]),
            state.recentIds(100),
        )
    }
}
