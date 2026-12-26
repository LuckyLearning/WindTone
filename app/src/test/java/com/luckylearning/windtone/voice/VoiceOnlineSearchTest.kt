package com.luckylearning.windtone.voice

import com.luckylearning.windtone.data.online.source.OnlineTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 语音在线兜底的匹配 / 去重：复用本地搜索排序口径，同曲跨平台去重并优先能播（非 VIP）版本。
 */
class VoiceOnlineSearchTest {

    private fun track(
        source: String,
        id: String,
        title: String,
        artist: String,
        vip: Boolean = false,
    ) = OnlineTrack(
        sourceId = source,
        songId = id,
        title = title,
        artist = artist,
        vip = vip,
    )

    @Test
    fun `歌名与歌手都命中时原唱排在翻唱前`() {
        val hits = VoiceOnlineSearch.pickCandidates(
            listOf(
                track("kw", "1", "稻香", "翻唱歌手"),
                track("kw", "2", "稻香", "周杰伦"),
            ),
            keyword = "稻香",
            artist = "周杰伦",
        )
        assertEquals("周杰伦", hits.first().artist)
        assertEquals(2, hits.size)
    }

    @Test
    fun `同曲跨平台去重且优先非 VIP 版本`() {
        val hits = VoiceOnlineSearch.pickCandidates(
            listOf(
                track("kw", "1", "稻香", "周杰伦", vip = true),
                track("kg", "2", "稻香", "周杰伦", vip = false),
                track("tx", "3", "晴天", "周杰伦", vip = false),
            ),
            keyword = "周杰伦",
            artist = null,
        )
        assertEquals(listOf("稻香", "晴天"), hits.map { it.title })
        val rice = hits.first { it.title == "稻香" }
        assertEquals("同曲应保留非 VIP 的 kg 版本", "kg", rice.sourceId)
        assertTrue("不应重复保留 kw 的 VIP 版本", hits.none { it.sourceId == "kw" })
    }

    @Test
    fun `只给歌手时只保留该歌手的曲目`() {
        val hits = VoiceOnlineSearch.pickCandidates(
            listOf(
                track("kw", "1", "老男孩", "筷子兄弟"),
                track("kw", "2", "小苹果", "筷子兄弟"),
                track("kw", "3", "无关歌曲", "其他歌手"),
            ),
            keyword = null,
            artist = "筷子兄弟",
        )
        assertEquals(listOf("老男孩", "小苹果"), hits.map { it.title })
    }

    @Test
    fun `无候选或无匹配时返回空列表`() {
        assertTrue(VoiceOnlineSearch.pickCandidates(emptyList(), "稻香", "周杰伦").isEmpty())
        assertTrue(
            VoiceOnlineSearch.pickCandidates(
                listOf(track("kw", "1", "完全无关", "别人")),
                keyword = "不存在的歌",
                artist = "不存在的人",
            ).isEmpty(),
        )
    }
}
