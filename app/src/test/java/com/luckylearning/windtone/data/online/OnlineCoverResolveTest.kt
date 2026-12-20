package com.luckylearning.windtone.data.online

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * [OnlineCover.resolveImageUrl] 的地址解析规则（注入假 fetch，不发网络）。
 *
 * 2026-12-20 真机：酷我搜索结果整页占位 —— 酷我搜索接口不给封面字段，
 * `OnlineTrack.coverUrl` 为空、只有 songId；旧实现 `raw.isEmpty()` 直接返回 null，
 * 于是 artistpicserver 那一步永远走不到。这里钉死「空地址 + songId 仍要解析」。
 */
@RunWith(RobolectricTestRunner::class)
class OnlineCoverResolveTest {

    @Before
    fun setUp() = OnlineCover.clearForTest()

    @Test
    fun kwTrackWithOnlySongIdResolvesThroughArtistPicServer() = runBlocking {
        val asked = mutableListOf<String>()
        val url = OnlineCover.resolveImageUrl(null, "228908") { rid ->
            asked += rid
            "https://img1.kuwo.cn/star/albumcover/500/a.jpg"
        }
        assertEquals("https://img1.kuwo.cn/star/albumcover/500/a.jpg", url)
        assertEquals(listOf("228908"), asked)
    }

    @Test
    fun kwSongIdOnlyResolutionIsCachedPerSong() = runBlocking {
        var calls = 0
        val fetch: suspend (String) -> String? = {
            calls++
            "https://img1.kuwo.cn/star/albumcover/500/b.jpg"
        }
        // 空串与 null 都是「没有地址」，同一首歌只问一次 artistpicserver
        assertEquals(
            "https://img1.kuwo.cn/star/albumcover/500/b.jpg",
            OnlineCover.resolveImageUrl("", "1001", fetch),
        )
        assertEquals(
            "https://img1.kuwo.cn/star/albumcover/500/b.jpg",
            OnlineCover.resolveImageUrl(null, "1001", fetch),
        )
        assertEquals(1, calls)
    }

    @Test
    fun picWebResolverStillUsesTheRidInsideTheUrl() = runBlocking {
        val asked = mutableListOf<String>()
        val url = OnlineCover.resolveImageUrl(
            "http://artistpicserver.kuwo.cn/pic.web?corp=kuwo&type=rid_pic&pictype=500&size=500&rid=228908",
            "ignored-song-id",
        ) { rid ->
            asked += rid
            "https://img1.kuwo.cn/star/albumcover/500/c.jpg"
        }
        assertEquals("https://img1.kuwo.cn/star/albumcover/500/c.jpg", url)
        assertEquals(listOf("228908"), asked)
    }

    @Test
    fun blankUrlWithoutSongIdStaysNullWithoutCallingTheResolver() = runBlocking {
        var calls = 0
        val url = OnlineCover.resolveImageUrl("   ", null) {
            calls++
            "https://img1.kuwo.cn/x.jpg"
        }
        assertNull(url)
        assertEquals(0, calls)
    }

    @Test
    fun failedResolutionIsNotCached() = runBlocking {
        var calls = 0
        val fetch: suspend (String) -> String? = {
            calls++
            null
        }
        assertNull(OnlineCover.resolveImageUrl(null, "77", fetch))
        assertNull(OnlineCover.resolveImageUrl(null, "77", fetch))
        assertEquals(2, calls)
    }

    @Test
    fun directImageUrlIsReturnedNormalizedWithoutFetching() = runBlocking {
        var calls = 0
        val url = OnlineCover.resolveImageUrl("http://y.gtimg.cn/music/photo_new/T002R500x500M000abc.jpg", "x") {
            calls++
            "https://should-not-be-used"
        }
        assertEquals("https://y.gtimg.cn/music/photo_new/T002R500x500M000abc.jpg", url)
        assertEquals(0, calls)
    }
}
