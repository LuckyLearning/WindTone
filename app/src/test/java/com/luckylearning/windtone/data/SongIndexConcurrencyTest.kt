package com.luckylearning.windtone.data

import android.net.Uri
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.lang.reflect.Modifier
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * `SongIndex` 的并发契约（阶段 H）。
 *
 * 背景：`PlaybackStats` 在主线程 `bump(playCount)`，而 `SelectionController.bulkSetFavorite`
 * 在 `withContext(Dispatchers.IO)` 的批量事务里循环 `bump(favorite)`；旧实现的 `bump` 是
 * 非原子的「读 @Volatile states → 算新值 → 写回」，两边并发时后写者会盖掉先写者（丢更新）。
 * 同理 `idOf(song)` 无锁读 `idByUri`，而 `idByUri` 会在 IO 线程被 `remember` 补写。
 */
@RunWith(RobolectricTestRunner::class)
class SongIndexConcurrencyTest {

    @Test
    fun stateMutatorsAreSynchronized() {
        val cls = SongIndex::class.java
        val bump = cls.getDeclaredMethod("bump", Long::class.javaPrimitiveType, Function1::class.java)
        assertTrue("bump 必须 @Synchronized（读旧表→写新表不可并发交错）", Modifier.isSynchronized(bump.modifiers))
        val transform = cls.getDeclaredMethod("transformStates", Function1::class.java)
        assertTrue("transformStates 必须 @Synchronized", Modifier.isSynchronized(transform.modifiers))
        val replace = cls.getDeclaredMethod("replaceStates", List::class.java)
        assertTrue("replaceStates 必须 @Synchronized", Modifier.isSynchronized(replace.modifiers))
        val drop = cls.getDeclaredMethod("dropStates", Collection::class.java)
        assertTrue("dropStates 必须 @Synchronized", Modifier.isSynchronized(drop.modifiers))
        val clear = cls.getDeclaredMethod("clearStates")
        assertTrue("clearStates 必须 @Synchronized", Modifier.isSynchronized(clear.modifiers))
    }

    @Test
    fun concurrentBumpsDoNotLoseUpdates() {
        val index = SongIndex()
        val threads = 4
        val perThread = 1_000
        val pool = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        val done = CountDownLatch(threads)
        repeat(threads) {
            pool.execute {
                start.await()
                try {
                    repeat(perThread) {
                        index.bump(7L) { it.copy(playCount = it.playCount + 1) }
                    }
                } finally {
                    done.countDown()
                }
            }
        }
        start.countDown()
        assertTrue("并发 bump 超时", done.await(15, TimeUnit.SECONDS))
        pool.shutdownNow()
        assertEquals(threads * perThread, index.stateOf(7L)?.playCount)
    }

    @Test
    fun concurrentRememberAndLookupStayConsistent() {
        val index = SongIndex()
        val threads = 4
        val perThread = 500
        val pool = Executors.newFixedThreadPool(threads)
        val done = CountDownLatch(threads)
        repeat(threads) { t ->
            pool.execute {
                try {
                    repeat(perThread) { i ->
                        val uri = "content://media/external/audio/media/key-$t-$i"
                        val id = (t * perThread + i + 1).toLong()
                        index.remember(uri, id, SongSource.ONLINE)
                        val song = Song(
                            id = 0L,
                            uri = Uri.parse(uri),
                            title = "key-$t-$i",
                            artist = null,
                            album = null,
                            dbId = 0L,
                            source = SongSource.ONLINE,
                        )
                        // 刚写入的键必须立刻可读（读侧走无锁的 idOf(song)）
                        assertEquals(id, index.idOf(song))
                    }
                } finally {
                    done.countDown()
                }
            }
        }
        assertTrue("并发索引读写超时", done.await(20, TimeUnit.SECONDS))
        pool.shutdownNow()
        assertEquals(
            (threads * perThread).toLong(),
            index.idOf("content://media/external/audio/media/key-3-499"),
        )
    }
}
