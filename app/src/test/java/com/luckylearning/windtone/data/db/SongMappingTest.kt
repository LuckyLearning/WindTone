package com.luckylearning.windtone.data.db

import android.net.Uri
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 歌单曲目还原口径：[resolveSongsByIds] 必须内存优先、**内存缺失时按 id 补查数据库行**。
 *
 * 这条直接对应真机事故：从平台收进的歌单在「我的列表」显示 100 首，点进去却是空列表 ——
 * 在线曲已经 upsert 进 song 表，但没装载进内存曲库（那份是本地扫描结果），
 * 若只按内存 Map 取就会全丢。这里钉死「入库但不在内存」的曲目照样还原。
 */
@RunWith(RobolectricTestRunner::class)
class SongMappingTest {

    private fun dbRow(id: Long, title: String) = SongEntity(
        id = id,
        uri = "lx:kw:$id",
        source = SongSource.ONLINE.name,
        title = title,
        artist = "歌手",
        lastSeenAt = 0L, // 在线曲永不参与扫描对账
    )

    private fun memorySong(id: Long, title: String) = Song(
        id = id,
        dbId = id,
        uri = Uri.parse("content://media/$id"),
        title = title,
        artist = null,
        album = null,
        source = SongSource.FOLDER,
    )

    @Test
    fun onlineSongInDbButNotInMemoryIsStillRestored() {
        val inMemory = mapOf(1L to memorySong(1, "本地曲"))
        val fromDb = mapOf(2L to dbRow(2, "在线曲"))
        val ids = listOf(1L, 2L)

        val result = resolveSongsByIds(ids, inMemory, fromDb)

        assertEquals("内存曲 + 补查的在线曲都要在", 2, result.size)
        assertEquals("顺序按关联行 id 顺序", listOf(1L, 2L), result.map { it.dbId })
        assertEquals("内存曲标题原样", "本地曲", result[0].title)
        assertEquals("在线曲从数据库行还原", "在线曲", result[1].title)
    }

    @Test
    fun memoryWinsOverDbForSameId() {
        // 同一首歌内存里有用户改过的标题，补查行不能覆盖它
        val inMemory = mapOf(1L to memorySong(1, "我改过的标题"))
        val fromDb = mapOf(1L to dbRow(1, "数据库旧标题"))

        val result = resolveSongsByIds(listOf(1L), inMemory, fromDb)

        assertEquals(1, result.size)
        assertEquals("内存版本优先", "我改过的标题", result[0].title)
    }

    @Test
    fun excludedOrMissingRowsAreNotShown() {
        val good = dbRow(1, "正常")
        val excluded = dbRow(2, "已移出").copy(excluded = true)
        val missing = dbRow(3, "文件丢失").copy(missingSince = 9_999L)
        val fromDb = mapOf(1L to good, 2L to excluded, 3L to missing)

        val result = resolveSongsByIds(listOf(1L, 2L, 3L), emptyMap(), fromDb)

        assertEquals("软删 / 已移出的行不展示", listOf(1L), result.map { it.dbId })
        assertEquals("正常", result[0].title)
    }

    @Test
    fun stateOverrideIsAppliedToBackfilledRow() {
        val state = SongStateEntity(songId = 1L, overrideTitle = "用户改名", favorite = true)
        val fromDb = mapOf(1L to dbRow(1, "原标题"))

        val result = resolveSongsByIds(listOf(1L), emptyMap(), fromDb) { state }

        assertEquals(1, result.size)
        assertEquals("补查行也要套用用户标签覆盖", "用户改名", result[0].title)
    }
}
