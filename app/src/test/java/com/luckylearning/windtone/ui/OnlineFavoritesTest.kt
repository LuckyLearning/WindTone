package com.luckylearning.windtone.ui

import com.luckylearning.windtone.data.db.SongEntity
import com.luckylearning.windtone.data.db.SongStateEntity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 洛雪模式「我的列表 → 我的收藏」的读取口径（纯函数，不依赖 Room）。
 *
 * 红心写的是本地 `song_state.favorite`，与 App 内收藏夹同一份数据；锁住两点：
 * ① 收藏能读到且顺序跟收藏接口一致；② 移出曲库 / 文件丢失的歌不再出现（否则点进去播不了）。
 *
 * 需要 Robolectric 只为 `android.net.Uri.parse`（[SongEntity.toSong] 依赖它），
 * 全程不建数据库，所以不会像 Room 用例那样有连接生命周期问题。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OnlineFavoritesTest {

    private fun row(id: Long, title: String, excluded: Boolean = false, missingSince: Long = 0L) =
        SongEntity(
            id = id,
            uri = "file:///music/$id.mp3",
            source = "FOLDER",
            title = title,
            excluded = excluded,
            missingSince = missingSince,
        )

    @Test
    fun `只返回仍在曲库的收藏并按收藏顺序排列`() {
        val rows = mapOf(
            1L to row(1, "正常"),
            2L to row(2, "已移出", excluded = true),
            3L to row(3, "已丢失", missingSince = 123L),
        )
        val states = listOf(1L, 2L, 3L).associateWith { SongStateEntity(songId = it, favorite = true) }

        val songs = favoriteSongsOf(listOf(3L, 1L, 2L), rows, states)
        assertEquals(1, songs.size)
        assertEquals("正常", songs[0].title)
    }

    @Test
    fun `顺序以传入的收藏 id 为准`() {
        val rows = mapOf(1L to row(1, "A"), 2L to row(2, "B"))
        val states = listOf(1L, 2L).associateWith { SongStateEntity(songId = it, favorite = true) }

        assertEquals(listOf("B", "A"), favoriteSongsOf(listOf(2L, 1L), rows, states).map { it.title })
    }

    @Test
    fun `在线曲与本地曲共用同一份收藏`() {
        val rows = mapOf(
            1L to row(1, "本地"),
            2L to SongEntity(id = 2, uri = "lx:wy:186016", source = "ONLINE", title = "在线"),
        )
        val states = listOf(1L, 2L).associateWith { SongStateEntity(songId = it, favorite = true) }

        // 不按来源过滤：用户视角只有一个「我的收藏」
        assertEquals(2, favoriteSongsOf(listOf(1L, 2L), rows, states).size)
    }

    @Test
    fun `收藏行已被删除时跳过而不是崩溃`() {
        val rows = mapOf(1L to row(1, "在库"))
        val states = mapOf(1L to SongStateEntity(songId = 1, favorite = true))
        assertEquals(1, favoriteSongsOf(listOf(1L, 99L), rows, states).size)
    }

    @Test
    fun `没有收藏时返回空列表`() {
        assertEquals(0, favoriteSongsOf(emptyList(), emptyMap(), emptyMap()).size)
    }
}
