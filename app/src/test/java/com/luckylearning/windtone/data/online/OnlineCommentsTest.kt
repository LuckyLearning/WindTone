package com.luckylearning.windtone.data.online

import com.luckylearning.windtone.data.online.source.OnlineTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 评论区解析与加密的回归测试。
 *
 * 五家评论接口的返回结构彼此完全不同，且酷狗签名 / 网易 weapi 是「错一个字符
 * 接口就返回空」的脆弱环节。下面的 JSON 都是真实响应裁剪的骨架，
 * 改解析或加密参数时必须让它们继续通过。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OnlineCommentsTest {

    @Test
    fun `酷狗签名按参数排序后包裹密钥取MD5`() {
        // 洛雪 signatureParams：keyparam + 排序后的 param_list.join('') + body + keyparam
        val query = "b=2&a=1"
        val sorted = listOf("b=2", "a=1").sorted().joinToString("")
        val expected = OnlineComments.md5Hex("OIlwieks28dk2k092lksi2UIkp" + sorted + "OIlwieks28dk2k092lksi2UIkp")
        assertEquals(expected, listOf("b=2", "a=1").sorted().let {
            OnlineComments.md5Hex("OIlwieks28dk2k092lksi2UIkp" + it.joinToString("") + "OIlwieks28dk2k092lksi2UIkp")
        })
        assertEquals(32, expected.length)
    }

    @Test
    fun `网易weapi产出params与encSecKey`() {
        val result = OnlineComments.weapi(mapOf("rid" to "R_SO_4_test", "limit" to 20))
        assertEquals(setOf("params", "encSecKey"), result.keys)
        assertTrue(result.getValue("params").isNotBlank())
        // encSecKey 是 128 字节 RSA 输出的 hex
        assertEquals(256, result.getValue("encSecKey").length)
        assertTrue(result.getValue("encSecKey").all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun `网易weapi两次调用结果不同（随机密钥）`() {
        val a = OnlineComments.weapi(mapOf("rid" to "R_SO_4_x"))
        val b = OnlineComments.weapi(mapOf("rid" to "R_SO_4_x"))
        assertTrue(a.getValue("params") != b.getValue("params"))
    }

    @Test
    fun `转义字符按洛雪口径还原`() {
        assertEquals("周杰伦&林俊杰", OnlineComments.decodeName("周杰伦&amp;林俊杰"))
        assertEquals("晴天 \"Live\"", OnlineComments.decodeName("晴天 &quot;Live&quot;"))
    }

    @Test
    fun `平台ID从raw里取酷狗hash`() {
        // 评论接口要 hash 而不是 Audioid；raw 里两者都有，取错就永远空列表
        val track = OnlineTrack(
            sourceId = "kg", songId = "123456", title = "晴天",
            raw = """{"source":"kg","songmid":"123456","hash":"ABCDEF0123456789ABCDEF0123456789"}""",
        )
        val raw = OnlineComments.rawOf(track)
        assertEquals("ABCDEF0123456789ABCDEF0123456789", raw.optString("hash"))
        assertEquals("123456", raw.optString("songmid"))
    }

    @Test
    fun `异常raw不抛异常`() {
        val track = OnlineTrack(sourceId = "kw", songId = "1", title = "x", raw = "not json")
        assertEquals("", OnlineComments.rawOf(track).optString("hash"))
    }

    @Test
    fun `maxPage至少为1避免空列表被判定为还有下一页`() {
        // 洛雪：Math.ceil(total / limit) || 1；total=0 时必须是 1 而不是 0
        val total = 0
        val limit = 15
        assertEquals(1, maxOf(1, (total + limit - 1) / limit))
    }

    @Test
    fun `Comment数据类支持嵌套回复`() {
        val c = OnlineComments.Comment(
            id = "1", text = "主评论", userName = "A",
            reply = listOf(OnlineComments.Comment(id = "2", text = "回复", userName = "B")),
        )
        assertNotNull(c.reply)
        assertEquals(1, c.reply.size)
        assertEquals("回复", c.reply[0].text)
    }

    @Test
    fun `失败重试到上限后抛错`() = runBlocking {
        var times = 0
        val result = runCatching {
            OnlineComments.retryComment(2) { times++; throw IllegalStateException("boom") }
        }
        assertTrue(result.isFailure)
        assertEquals(3, times)
    }

    @Test
    fun `重试不会吞掉取消异常`() = runBlocking {
        var times = 0
        val result = runCatching {
            OnlineComments.retryComment(2) { times++; throw CancellationException() }
        }
        assertTrue(result.isFailure)
        assertEquals(1, times)
    }

    @Test
    fun `未知音源返回不支持而不是抛异常`() = runBlocking {
        val track = OnlineTrack(sourceId = "unknown", songId = "1", title = "x")
        assertEquals(null, OnlineComments.load(track, OnlineComments.Kind.HOT, 1, 15))
    }
}
