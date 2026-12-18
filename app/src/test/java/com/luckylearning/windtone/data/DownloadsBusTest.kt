package com.luckylearning.windtone.data

import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * 下载落盘通知：单首保存立即发；整单下载在批次内只记脏，批次结束后合并发一次。
 */
class DownloadsBusTest {

    @Before
    fun reset() {
        DownloadsBus.resetForTest()
    }

    @Test
    fun notifyOutsideBatchEmitsImmediately() = runBlocking {
        val seen = mutableListOf<Long>()
        val collector = launch {
            DownloadsBus.changes.drop(1).collect { seen += it }
        }
        yield()

        DownloadsBus.notifyChanged()
        yield()

        assertEquals(listOf(1L), seen)
        collector.cancel()
    }

    @Test
    fun batchCoalescesManyNotificationsIntoOne() = runBlocking {
        val seen = mutableListOf<Long>()
        val collector = launch {
            DownloadsBus.changes.drop(1).collect { seen += it }
        }
        yield()

        val batch = DownloadsBus.beginBatch()
        repeat(20) { DownloadsBus.notifyChanged() }
        yield()
        assertEquals(emptyList<Long>(), seen)

        DownloadsBus.endBatch(batch)
        yield()

        assertEquals(listOf(1L), seen)
        collector.cancel()
    }

    @Test
    fun nestedBatchesPublishOnlyAfterLastEnds() = runBlocking {
        val seen = mutableListOf<Long>()
        val collector = launch {
            DownloadsBus.changes.drop(1).collect { seen += it }
        }
        yield()

        val outer = DownloadsBus.beginBatch()
        val inner = DownloadsBus.beginBatch()
        DownloadsBus.notifyChanged()
        DownloadsBus.endBatch(outer)
        yield()
        assertEquals(emptyList<Long>(), seen)

        DownloadsBus.endBatch(inner)
        yield()

        assertEquals(listOf(1L), seen)
        collector.cancel()
    }

    @Test
    fun cleanBatchDoesNotPublish() = runBlocking {
        val seen = mutableListOf<Long>()
        val collector = launch {
            DownloadsBus.changes.drop(1).collect { seen += it }
        }
        yield()

        val batch = DownloadsBus.beginBatch()
        DownloadsBus.endBatch(batch)
        yield()

        assertEquals(emptyList<Long>(), seen)
        collector.cancel()
    }

    @Test
    fun staleEndDoesNotPublishLaterChanges() = runBlocking {
        val seen = mutableListOf<Long>()
        val collector = launch {
            DownloadsBus.changes.drop(1).collect { seen += it }
        }
        yield()

        val first = DownloadsBus.beginBatch()
        DownloadsBus.endBatch(first)
        DownloadsBus.notifyChanged()
        val second = DownloadsBus.beginBatch()
        DownloadsBus.endBatch(first) // 旧 token 重复结束：不能误发当前批次
        yield()
        assertEquals(listOf(1L), seen)

        DownloadsBus.endBatch(second)
        yield()
        assertEquals(listOf(1L), seen)
        collector.cancel()
    }

    @Test
    fun staleEndDoesNotPublishPendingChangesOfCurrentBatch() = runBlocking {
        val seen = mutableListOf<Long>()
        val collector = launch {
            DownloadsBus.changes.drop(1).collect { seen += it }
        }
        yield()

        val stale = DownloadsBus.beginBatch()
        DownloadsBus.endBatch(stale)
        val current = DownloadsBus.beginBatch()
        DownloadsBus.notifyChanged()
        DownloadsBus.endBatch(stale) // 旧 token 不能提前发当前批次的待发变更
        yield()
        assertEquals(emptyList<Long>(), seen)

        DownloadsBus.endBatch(current)
        yield()
        assertEquals(listOf(1L), seen)
        collector.cancel()
    }
}
