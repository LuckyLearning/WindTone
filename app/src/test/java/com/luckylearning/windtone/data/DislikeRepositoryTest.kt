package com.luckylearning.windtone.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.data.db.MusicDb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** 不喜欢数据层回归：复合唯一身份、精确查询、索引计划、有界 LRU、single-flight 与分页。 */
@RunWith(RobolectricTestRunner::class)
class DislikeRepositoryTest {

    private lateinit var db: MusicDb
    private val executor = Executors.newFixedThreadPool(4)
    private val testIo = executor.asCoroutineDispatcher()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, MusicDb::class.java).build()
    }

    @After
    fun tearDown() {
        db.close()
        executor.shutdownNow()
    }

    private fun identity(title: String, artist: String): DislikeIdentity =
        DislikeIdentity.of(title, artist)!!

    @Test
    fun `复合身份去重且精确查询不串同名歌手`() = runBlocking {
        val repo = DislikeRepository(db)
        val a = identity("晴天", "周杰伦")
        val b = identity("晴天", "其他歌手")
        repo.setDisliked(a, "晴天", "周杰伦", true)
        repo.setDisliked(a, "晴天 ", "周杰伦", true) // 同组合再次标记，只更新时间与展示名
        repo.setDisliked(b, "晴天", "其他歌手", true)

        assertEquals(2, repo.count())
        assertTrue(repo.isDisliked(a))
        assertTrue(repo.isDisliked(b))
        assertFalse(repo.isDisliked(identity("晴天", "第三人")))
        assertFalse(repo.isDisliked(identity("稻香", "周杰伦")))
        assertEquals(1, db.dislikedSongDao().page(10, 0).count { it.normalizedArtist == "周杰伦" })
    }

    @Test
    fun `精确查询走复合主键唯一索引`() {
        val cursor = db.openHelper.writableDatabase.query(
            "EXPLAIN QUERY PLAN SELECT EXISTS(SELECT 1 FROM disliked_songs " +
                "WHERE normalizedTitle = ? AND normalizedArtist = ?)",
            arrayOf("晴天", "周杰伦"),
        )
        val plans = mutableListOf<String>()
        cursor.use {
            val idx = it.getColumnIndex("detail")
            while (it.moveToNext()) plans += it.getString(idx)
        }
        assertTrue("实际查询计划：$plans", plans.any { it.contains("USING COVERING INDEX") || it.contains("USING INDEX") })
    }

    @Test
    fun `标记与取消立即更新缓存且不重复查库`() = runBlocking {
        val queries = AtomicInteger()
        val repo = DislikeRepository(db, testIo, onDaoQuery = { queries.incrementAndGet() })
        val id = identity("陪你看星星", "陈子晴")

        assertFalse(repo.isDisliked(id))
        assertEquals(1, queries.get())
        assertFalse(repo.isDisliked(id))
        assertEquals(1, queries.get()) // 命中负缓存

        repo.setDisliked(id, "陪你看星星", "陈子晴", true)
        assertTrue(repo.isDisliked(id))
        assertEquals(1, queries.get()) // 写操作同步回填缓存

        repo.setDisliked(id, "陪你看星星", "陈子晴", false)
        assertFalse(repo.isDisliked(id))
        assertEquals(1, queries.get())
    }

    @Test
    fun `LRU 容量有上限且只保留近期结果`() = runBlocking {
        val repo = DislikeRepository(db, testIo, maxCacheSize = 4)
        repeat(10) { i -> repo.setDisliked(identity("歌$i", "歌手$i"), "歌$i", "歌手$i", true) }
        assertTrue(repo.cacheSize() <= 4)
        // 近期写入的仍在缓存
        assertTrue(repo.isDisliked(identity("歌9", "歌手9")))
    }

    @Test
    fun `同身份并发查询合并为单次DAO请求`() = runBlocking {
        val queries = AtomicInteger()
        val repo = DislikeRepository(db, testIo, onDaoQuery = {
            queries.incrementAndGet()
            Thread.sleep(80) // 扩大并发窗口，确保后续请求能合并进 single-flight
        })
        val id = identity("并发歌", "并发歌手")
        coroutineScope {
            (0 until 20).map { async { repo.isDisliked(id) } }.awaitAll()
        }
        assertEquals(1, queries.get())
    }

    @Test
    fun `管理列表按标记时间倒序分页`() = runBlocking {
        val repo = DislikeRepository(db)
        listOf("A", "B", "C").forEachIndexed { index, s ->
            db.dislikedSongDao().mark("t$s", "artist", "T$s", "artist", 100L + index)
        }
        assertEquals(listOf("tC", "tB"), repo.dislikedPage(2, 0).map { it.normalizedTitle })
        assertEquals(listOf("tA"), repo.dislikedPage(2, 2).map { it.normalizedTitle })
    }

    /**
     * 查询在途期间发生写操作：写操作立即置缓存，晚到的查询结果不得把缓存改回旧值。
     *
     * 这里让 DAO 查询在写提交之后才继续执行（读到的是写后快照），断言缓存被写操作接管、
     * 后续查询直接命中缓存不再打库（DAO 仅 1 次）。代次校验分支同时被覆盖。
     */
    @Test
    fun `写操作后晚到的在途查询结果不得覆盖缓存`() = runBlocking {
        val queries = AtomicInteger()
        val readStarted = CountDownLatch(1)
        val allowReadFinish = CountDownLatch(1)
        val repo = DislikeRepository(db, testIo, onDaoQuery = {
            queries.incrementAndGet()
            readStarted.countDown()
            allowReadFinish.await(5, TimeUnit.SECONDS)
        })
        val id = identity("竞态歌", "竞态歌手")
        val slowRead = async(Dispatchers.Default) { repo.isDisliked(id) }
        assertTrue(readStarted.await(5, TimeUnit.SECONDS))
        repo.setDisliked(id, "竞态歌", "竞态歌手", true)
        allowReadFinish.countDown()
        slowRead.await()
        assertTrue(repo.isDisliked(id))
        assertEquals(1, queries.get())
    }
}
