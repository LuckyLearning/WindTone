package com.luckylearning.windtone.data.online

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.online.source.Quality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 首页在线发现磁盘缓存：打开首页先读缓存立即展示，网络刷新随后静默覆盖。
 *
 * 覆盖：编解码字段无损、文件往返、坏文件/旧版本软失败、合并规则（本次为空不覆盖旧内容）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeOnlineCacheTest {

    private val ctx: Context = ApplicationProvider.getApplicationContext()

    private fun sampleSnapshot(): HomeOnlineDiscovery.Snapshot {
        val sheet = OnlineSonglists.Sheet(
            source = "kw",
            id = "s1",
            name = "热门歌单",
            cover = "https://img/cover.jpg",
            author = "听风",
            playCount = "12.3万",
            total = 30,
            desc = "描述",
            updateTimeMs = 1_700_000_000_000L,
            tags = listOf("流行", "华语"),
        )
        val board = OnlineBoards.Board("tx", "62", "飙升榜")
        val tracks = listOf(
            OnlineTrack(
                sourceId = "tx",
                songId = "song-1",
                title = "真实曲目",
                artist = "真实歌手",
                album = "专辑",
                durationMs = 210_000L,
                qualities = listOf(Quality.Q320, Quality.Q128),
                raw = "{\"mid\":\"song-1\"}",
                coverUrl = "https://img/t.jpg",
                vip = true,
            ),
        )
        return HomeOnlineDiscovery.Snapshot(
            sheets = listOf(sheet),
            boards = listOf(HomeOnlineDiscovery.BoardPreview(board, tracks)),
        )
    }

    @Test
    fun encodeDecodeRoundTripKeepsEveryField() {
        val snapshot = sampleSnapshot()
        val decoded = HomeOnlineDiscovery.decode(HomeOnlineDiscovery.encode(snapshot))
        assertEquals(snapshot, decoded)
    }

    @Test
    fun saveThenCachedReturnsSnapshot() {
        HomeOnlineDiscovery.save(ctx, sampleSnapshot())
        try {
            assertEquals(sampleSnapshot(), HomeOnlineDiscovery.cached(ctx))
        } finally {
            File(ctx.filesDir, "home_online_discover.json").delete()
        }
    }

    @Test
    fun brokenOrEmptyCacheFailsSoftly() {
        assertNull(HomeOnlineDiscovery.decode("not json"))
        assertNull(HomeOnlineDiscovery.decode("{\"v\":999,\"sheets\":[],\"boards\":[]}"))
        val f = File(ctx.filesDir, "home_online_discover.json")
        f.writeText("{broken")
        assertNull(HomeOnlineDiscovery.cached(ctx))
        f.delete()
    }

    @Test
    fun mergeKeepsPreviousSectionWhenFreshSectionIsEmpty() {
        val previous = sampleSnapshot()
        val freshOnlySheets = HomeOnlineDiscovery.Snapshot(sheets = previous.sheets, boards = emptyList())
        assertEquals(previous, HomeOnlineDiscovery.merge(previous, freshOnlySheets))

        val freshOnlyBoards = HomeOnlineDiscovery.Snapshot(sheets = emptyList(), boards = previous.boards)
        assertEquals(previous, HomeOnlineDiscovery.merge(previous, freshOnlyBoards))
    }

    @Test
    fun mergePrefersFreshDataWhenPresent() {
        val previous = sampleSnapshot()
        val newSheet = previous.sheets.single().copy(id = "s2", name = "新歌单")
        val merged = HomeOnlineDiscovery.merge(
            previous,
            HomeOnlineDiscovery.Snapshot(sheets = listOf(newSheet), boards = emptyList()),
        )
        assertEquals(listOf(newSheet), merged.sheets)
        assertEquals(previous.boards, merged.boards)
    }

    @Test
    fun saveAndReadKeepsSavedAtTimestamp() {
        val snapshot = sampleSnapshot()
        val savedAt = 1_700_123_456_789L
        HomeOnlineDiscovery.save(ctx, snapshot, savedAtMs = savedAt)
        try {
            val cached = HomeOnlineDiscovery.cachedWithTime(ctx)
            assertNotNull(cached)
            assertEquals(snapshot, cached!!.snapshot)
            assertEquals(savedAt, cached.savedAtMs)
        } finally {
            File(ctx.filesDir, "home_online_discover.json").delete()
        }
    }
}
