package com.luckylearning.windtone.data

import android.net.Uri
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.system.measureNanoTime

/**
 * `SongIndex.remember` 的 before/after 回归：
 *  - 旧算法在循环里逐行 `map + pair`，每加一行就复制整张来源表（O(N²)）；
 *  - 新算法先收集本批增量，最后合并一次（O(N)）。
 *
 * 这里同时跑两版：正确性断言保证「换算法不换行为」，耗时输出给出真实加速比。
 * 数据规模取 3000 首（整库播放/随机播放的典型量级）。
 */
@RunWith(RobolectricTestRunner::class)
class SongIndexBenchmarkTest {

    private fun sampleSongs(count: Int): List<Song> = List(count) { i ->
        Song(
            id = i.toLong(),
            uri = Uri.parse("content://media/external/audio/media/$i"),
            title = "title-$i",
            artist = "artist-${i % 50}",
            album = "album-${i % 100}",
            displayName = "song-$i.mp3",
            dbId = (i + 1).toLong(),
            source = when (i % 3) {
                0 -> SongSource.FILE
                1 -> SongSource.FOLDER
                else -> SongSource.MEDIA_STORE
            },
        )
    }

    /** 发版前的原始写法，只保留判定所需的来源表部分。 */
    private fun legacyRemember(
        seed: Map<Long, SongSource>,
        songs: List<Song>,
    ): Map<Long, SongSource> {
        var sources = seed
        for (s in songs) {
            if (s.dbId == 0L) continue
            sources = sources + (s.dbId to s.source)
        }
        return sources
    }

    private fun seedMap(count: Int): Map<Long, SongSource> =
        (1..count).associate { it.toLong() to SongSource.ONLINE }

    private fun median(values: List<Long>): Long = values.sorted()[values.size / 2]

    @Test
    fun legacyAndOptimizedProduceIdenticalIndex() {
        val songs = sampleSongs(500) + listOf(
            sampleSongs(1).single().copy(dbId = 1L, source = SongSource.REMOTE),
        )
        val seed = seedMap(50)
        val expected = legacyRemember(seed, songs)

        val index = SongIndex()
        seed.forEach { (id, source) -> index.remember("seed:$id", id, source) }
        index.remember(songs)

        songs.distinctBy { it.dbId }.forEach { song ->
            assertEquals("来源表必须逐项一致", expected[song.dbId], index.sourceOf(song.dbId))
        }
        assertEquals("同一 dbId 重复出现时仍应由后来者覆盖", SongSource.REMOTE, index.sourceOf(1L))
        songs.forEach { assertEquals("uri→主键映射必须一致", it.dbId, index.idOf(it.copy(dbId = 0L))) }
    }

    @Test
    fun rememberBenchmark3000Songs() {
        val songs = sampleSongs(3000)
        val seed = seedMap(200)
        val legacyTimes = mutableListOf<Long>()
        val optimizedTimes = mutableListOf<Long>()

        // 第一轮预热，排除类加载/JIT 对第一组数据的影响。
        repeat(4) { round ->
            val legacyStart = System.nanoTime()
            val expected = legacyRemember(seed, songs)
            val legacyTime = System.nanoTime() - legacyStart

            val index = SongIndex()
            seed.forEach { (id, source) -> index.remember("seed:$id", id, source) }
            val optimizedStart = System.nanoTime()
            index.remember(songs)
            val optimizedTime = System.nanoTime() - optimizedStart

            if (round > 0) {
                legacyTimes += legacyTime
                optimizedTimes += optimizedTime
            }
            // 每轮都校验结果，避免“快但错”的优化被耗时数字掩盖。
            assertEquals(expected[songs.last().dbId], index.sourceOf(songs.last().dbId))
        }

        val beforeMs = median(legacyTimes) / 1_000_000.0
        val afterMs = median(optimizedTimes) / 1_000_000.0
        val speedup = beforeMs / afterMs.coerceAtLeast(0.000001)
        println(
            "SongIndex.remember benchmark: songs=${songs.size}, " +
                "before=${"%.2f".format(beforeMs)}ms, " +
                "after=${"%.3f".format(afterMs)}ms, " +
                "speedup=${"%.1f".format(speedup)}x",
        )
        assertTrue("应至少快 10 倍，实测 $speedup 倍", speedup >= 10.0)
    }
}
