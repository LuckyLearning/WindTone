package com.luckylearning.windtone.playback

import android.net.Uri
import com.luckylearning.windtone.data.db.PlayerStateEntity
import com.luckylearning.windtone.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 断点续播决策的穷举回归。
 *
 * 这些分支以前埋在一个 `suspend` 方法里，只能靠真机复现；抽成 [planRestore] 后
 * 可以在 JVM 里把「曲库空 / 无播放态 / 歌已删 / 队列部分失效 / 正常恢复」全部跑一遍。
 */
@RunWith(RobolectricTestRunner::class)
class RestorePlanTest {

    private fun song(id: Long) = Song(
        id = id,
        uri = Uri.parse("content://test/$id"),
        title = "song$id",
        artist = null,
        album = null,
        durationMs = 180_000L,
        dbId = id,
    )

    private val library = listOf(song(1), song(2), song(3))

    @Test
    fun emptyLibraryWaitsForNextCall() {
        assertEquals(RestorePlan.WaitForLibrary, planRestore(emptyList(), emptyList(), null))
    }

    @Test
    fun noPlayerStateMeansNothingToRestore() {
        assertEquals(RestorePlan.NothingToRestore, planRestore(library, emptyList(), null))
    }

    @Test
    fun currentSongGoneFromLibraryIsStale() {
        val state = PlayerStateEntity(currentSongId = 99L)
        assertEquals(RestorePlan.StaleState, planRestore(library, emptyList(), state))
    }

    @Test
    fun persistedQueueRestoresInOrderAndLocatesCurrent() {
        val state = PlayerStateEntity(currentSongId = 1L, positionMs = 1_234L)

        val plan = planRestore(library, listOf(3L, 1L, 2L), state) as RestorePlan.Restore

        assertEquals(listOf(3L, 1L, 2L), plan.songs.map { it.dbId })
        assertEquals("当前曲应定位到队列里的第 2 项", 1, plan.index)
        assertEquals(1_234L, plan.positionMs)
        assertTrue(plan.fromQueue)
    }

    @Test
    fun unusableQueueWaitsInsteadOfFallingBackToWholeLibrary() {
        val state = PlayerStateEntity(currentSongId = 2L)

        // 开机存储未就绪时队列主键暂时映射不到歌。若退化成整库当队列，
        // 会把「上次那张歌单」换成整个曲库，而且 queueRestored 一旦置真就不再重试。
        assertEquals(RestorePlan.WaitForLibrary, planRestore(library, listOf(99L), state))
    }

    @Test
    fun emptyQueueStillFallsBackToSingleSongFromWholeLibrary() {
        val state = PlayerStateEntity(currentSongId = 2L)

        val plan = planRestore(library, emptyList(), state) as RestorePlan.Restore

        assertEquals("没有持久化队列时才退化为整库当队列", library.map { it.dbId }, plan.songs.map { it.dbId })
        assertEquals(1, plan.index)
        assertFalse(plan.fromQueue)
    }

    @Test
    fun negativePositionIsClampedToZero() {
        val state = PlayerStateEntity(currentSongId = 1L, positionMs = -50L)

        val plan = planRestore(library, emptyList(), state) as RestorePlan.Restore

        assertEquals(0L, plan.positionMs)
    }

    @Test
    fun positionAtTrackEndRestartsCurrentTrackInsteadOfStoppingImmediately() {
        // 2026-12-30 实机复现：上次进度停在曲尾（甚至比时长多几毫秒），
        // 恢复后几十毫秒就播完 → 界面摆好队列却没有声音。
        val state = PlayerStateEntity(currentSongId = 2L, positionMs = 180_050L)

        val plan = planRestore(library, listOf(1L, 2L), state) as RestorePlan.Restore

        assertEquals(1, plan.index)
        assertEquals("曲尾进度应重置为从头播", 0L, plan.positionMs)
    }

    @Test
    fun positionNearTrackEndResetsToZero() {
        // 距结尾不足 RESTORE_NEAR_END_MS：同样视作已播完
        val state = PlayerStateEntity(currentSongId = 1L, positionMs = 179_000L)

        val plan = planRestore(library, emptyList(), state) as RestorePlan.Restore

        assertEquals(0L, plan.positionMs)
    }

    @Test
    fun positionBeyondTruncatedTailKeepsSavedProgress() {
        // 离曲尾还远：原样恢复，不能因为夹取过猛把用户进度丢掉
        val state = PlayerStateEntity(currentSongId = 1L, positionMs = 90_000L)

        val plan = planRestore(library, emptyList(), state) as RestorePlan.Restore

        assertEquals(90_000L, plan.positionMs)
    }

    @Test
    fun unknownDurationKeepsSavedPosition() {
        assertEquals(120_000L, restoredPositionMs(120_000L, 0L))
    }

    @Test
    fun shortTrackDoesNotResetMidProgressToZero() {
        // 时长 <= 尾判窗口时 `durationMs - RESTORE_NEAR_END_MS` 为负数，
        // 旧实现会把任意进度误判成「已到曲尾」而从头播。
        assertEquals(300L, restoredPositionMs(300L, 1_000L))
        assertEquals(1_499L, restoredPositionMs(1_499L, 1_500L))
        assertEquals(0L, restoredPositionMs(0L, 1_000L))
    }

    @Test
    fun longTrackStillResetsAtTail() {
        assertEquals(0L, restoredPositionMs(178_600L, 180_000L))
        assertEquals(0L, restoredPositionMs(178_500L, 180_000L))
        assertEquals(178_499L, restoredPositionMs(178_499L, 180_000L))
    }
}
