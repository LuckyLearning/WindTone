package com.luckylearning.windtone.data.online

import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.online.source.Quality
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 在线曲目磁盘 JSON 编解码回归。
 *
 * 这份格式同时被「曲目存档」与「发现缓存」两处存档读写；旧版本写下的存档也还在
 * 用户手机上，所以「缺字段」「脏数据」「坏记录」都必须能稳定读出而不是抛异常整份丢掉。
 */
@RunWith(RobolectricTestRunner::class)
class OnlineTrackJsonTest {

    private val sample = OnlineTrack(
        sourceId = "kw",
        songId = "228908",
        title = "晴天",
        artist = "周杰伦",
        album = "叶惠美",
        durationMs = 269_000L,
        qualities = listOf(Quality.Q320, Quality.FLAC),
        raw = """{"songmid":"228908"}""",
        coverUrl = "https://img.example.com/a.jpg",
        vip = true,
    )

    @Test
    fun `编码后再解码字段逐项一致`() {
        val restored = OnlineTrackJson.decode(OnlineTrackJson.encode(sample))
        assertEquals(sample, restored)
        assertEquals(listOf(Quality.Q320, Quality.FLAC), restored!!.qualities)
        assertEquals("https://img.example.com/a.jpg", restored.coverUrl)
    }

    @Test
    fun `旧版缺字段记录可读出且空值语义正确`() {
        // 早期存档可能没有 img / al / q / vip：不应抛异常，也不应造出脏值
        val legacy = JSONObject().put("s", "wy").put("i", "1").put("t", "歌名").put("a", "歌手")
        val decoded = OnlineTrackJson.decode(legacy)
        assertNotNull(decoded)
        assertEquals("wy", decoded!!.sourceId)
        assertNull("缺 al 视为无专辑", decoded.album)
        assertNull("缺 img 视为无封面", decoded.coverUrl)
        assertTrue("缺 q 视为空音质集合", decoded.qualities.isEmpty())
        assertFalse("缺 vip 默认 false", decoded.vip)
        // 再编码时 null 字段不写键，避免把空串当成有效值写回
        val reencoded = OnlineTrackJson.encode(decoded)
        assertFalse(reencoded.has("img"))
    }

    @Test
    fun `缺来源或曲目ID的坏记录返回null而不抛异常`() {
        assertNull(OnlineTrackJson.decode(JSONObject().put("t", "没有 id")))
        assertNull(OnlineTrackJson.decode(JSONObject().put("s", "").put("i", "1")))
        assertNull(OnlineTrackJson.decode(JSONObject().put("s", "kw").put("i", "  ")))
    }

    @Test
    fun `非http封面与未知音质被丢弃`() {
        val dirty = OnlineTrackJson.encode(sample)
            .put("img", "file:///sdcard/cover.jpg")
            .put("q", JSONArray().put("320k").put("unknown").put("flac"))
        val decoded = OnlineTrackJson.decode(dirty)!!
        assertNull("非 http 封面不可信，交给上层按源现取", decoded.coverUrl)
        assertEquals(listOf(Quality.Q320, Quality.FLAC), decoded.qualities)
    }

    @Test
    fun `列表解码跳过坏条目与非对象元素`() {
        val arr = JSONArray()
            .put(OnlineTrackJson.encode(sample))
            .put(JSONObject().put("t", "缺 id"))
            .put("不是对象")
            .put(JSONObject.NULL)
            .put(OnlineTrackJson.encode(sample.copy(songId = "2", title = "第二首")))
        val list = OnlineTrackJson.decodeList(arr)
        assertEquals(listOf("228908", "2"), list.map { it.songId })
        assertEquals("列表编码可被列表解码读回", 2, OnlineTrackJson.decodeList(OnlineTrackJson.encodeList(list)).size)
        assertTrue("null 数组按空列表处理", OnlineTrackJson.decodeList(null).isEmpty())
    }
}
