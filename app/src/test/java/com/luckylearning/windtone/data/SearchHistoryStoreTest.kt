package com.luckylearning.windtone.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.data.db.MusicDb
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 搜索历史：去重置顶、上限裁剪、单条删除、清空。
 *
 * 这份历史被本地曲库搜索与在线搜索共用，行为漂移会直接表现为
 * 「在线删了、本地还在」这类对不上的现象，所以数据层单独钉住。
 */
@RunWith(RobolectricTestRunner::class)
class SearchHistoryStoreTest {

    private lateinit var context: Context
    private lateinit var db: MusicDb

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MusicDb::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun recordPutsNewestFirstAndDedupes() = runBlocking {
        SearchHistoryStore.record(db, "晴天")
        SearchHistoryStore.record(db, "断桥残雪")
        val list = SearchHistoryStore.record(db, "晴天")

        assertEquals(listOf("晴天", "断桥残雪"), list)
    }

    @Test
    fun recordKeepsAtMostLimitAndDropsOldest() = runBlocking {
        repeat(SearchHistoryStore.LIMIT + 3) { i -> SearchHistoryStore.record(db, "q$i") }

        val list = SearchHistoryStore.recent(db)
        assertEquals(SearchHistoryStore.LIMIT, list.size)
        assertEquals("q${SearchHistoryStore.LIMIT + 2}", list.first())
        assertFalse(list.contains("q0"))
    }

    @Test
    fun deleteRemovesOnlyOneItem() = runBlocking {
        SearchHistoryStore.record(db, "晴天")
        SearchHistoryStore.record(db, "稻香")

        val list = SearchHistoryStore.delete(db, "晴天")

        assertEquals(listOf("稻香"), list)
    }

    @Test
    fun clearRemovesAll() = runBlocking {
        SearchHistoryStore.record(db, "晴天")
        SearchHistoryStore.clear(db)

        assertTrue(SearchHistoryStore.recent(db).isEmpty())
    }

    @Test
    fun blankQueryIsIgnored() = runBlocking {
        SearchHistoryStore.record(db, "   ")

        assertTrue(SearchHistoryStore.recent(db).isEmpty())
    }

    @Test
    fun restoreBringsBackDeletedSnapshotInOrder() = runBlocking {
        SearchHistoryStore.record(db, "晴天")
        SearchHistoryStore.record(db, "稻香")
        val snapshot = SearchHistoryStore.recent(db)

        SearchHistoryStore.clear(db)
        val restored = SearchHistoryStore.restore(db, snapshot)

        assertEquals(snapshot, restored)
    }
}
