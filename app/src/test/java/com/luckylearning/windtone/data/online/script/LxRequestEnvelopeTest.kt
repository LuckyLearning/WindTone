package com.luckylearning.windtone.data.online.script

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.security.KeyPairGenerator
import javax.crypto.Cipher

/**
 * 钉死「宿主 → 脚本」的请求报文。
 *
 * 洛雪 preload 的 `handleRequest = ({ requestKey, data }) => ...` 直接读 `data.source`
 * 和 `data.info`。曾把 `data` 这一层省掉，脚本收到的 `info` 是 undefined，
 * 结果就是**搜索能出结果、一首也播不了**，脚本侧还只抛一句无关的字段错。
 *
 * 这个测试唯一的职责就是让那种写法编不过测试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LxRequestEnvelopeTest {

    private fun info() = JSONObject().apply {
        put("type", "320k")
        put("musicInfo", JSONObject().put("source", "kw").put("songmid", "228908"))
    }

    @Test
    fun requestPayloadNestsEverythingUnderData() {
        val payload = LxRequestEnvelope.build("rk1", "kw", "musicUrl", info())
        assertEquals("rk1", payload.getString("requestKey"))

        // 必须有两层
        assertTrue("缺少 data 这一层", payload.has("data"))
        val data = payload.getJSONObject("data")
        assertEquals("kw", data.getString("source"))
        assertEquals("musicUrl", data.getString("action"))
        assertEquals("320k", data.getJSONObject("info").getString("type"))
        assertEquals("228908", data.getJSONObject("info").getJSONObject("musicInfo").getString("songmid"))

        // 反例：顶层不能再平铺 source / action / info（那正是出过错的写法）
        assertFalse(payload.has("source"))
        assertFalse(payload.has("action"))
        assertFalse(payload.has("info"))
    }

    @Test
    fun payloadSurvivesJsonRoundTrip() {
        // 报文以字符串跨 QuickJS 边界，再 JSON.parse 回来 —— 序列化不能丢嵌套
        val text = LxRequestEnvelope.build("rk2", "tx", "musicUrl", info()).toString()
        val parsed = JSONObject(text)
        assertEquals(
            "kw",
            parsed.getJSONObject("data").getJSONObject("info").getJSONObject("musicInfo").getString("source"),
        )
    }

    @Test
    fun actionInfoWrapsMusicInfoAndKeepsQualityOutside() {
        // 洛雪 getMusicUrl 的 info 是 { type, musicInfo }：type 在**外层**。
        // 平铺进 musicInfo 会让 fish 报 "kw song id missing"。
        val track = com.luckylearning.windtone.data.online.source.OnlineTrack(
            sourceId = "kw",
            songId = "228908",
            title = "晴天",
            artist = "周杰伦",
            raw = """{"source":"kw","songmid":"228908"}""",
        )
        val info = LxActionInfo.build(track, com.luckylearning.windtone.data.online.source.Quality.Q320)
        assertEquals("320k", info.getString("type"))
        assertTrue(info.has("musicInfo"))
        assertEquals("228908", info.getJSONObject("musicInfo").getString("songmid"))
        assertFalse(info.getJSONObject("musicInfo").has("type"))
    }

    @Test
    fun scriptHttpRequestPreservesJsonStringObjectFormAndPlainBody() {
        // 1) JSON.stringify(...) passed as String must NOT be double-quoted
        val jsonStrReq = buildScriptHttpRequest(
            "https://api.example.com/v1/url",
            JSONObject()
                .put("method", "post")
                .put("body", """{"songId":"123"}"""),
        )!!
        assertEquals("""{"songId":"123"}""", bodyUtf8(jsonStrReq))
        assertEquals("application/json", jsonStrReq.header("Accept"))

        // 2) Object body serialized as JSON
        val objReq = buildScriptHttpRequest(
            "https://api.example.com/v1/url",
            JSONObject()
                .put("method", "POST")
                .put("body", JSONObject().put("k", "v")),
        )!!
        assertEquals("""{"k":"v"}""", bodyUtf8(objReq))

        // 3) Lowercase content-type header + form must still encode form instead of 0-byte body
        val formReq = buildScriptHttpRequest(
            "https://api.example.com/v1/form",
            JSONObject()
                .put("method", "post")
                .put(
                    "headers",
                    JSONObject()
                        .put("content-type", "application/x-www-form-urlencoded")
                        .put("accept", "text/plain"),
                )
                .put("form", JSONObject().put("a", "1 2")),
        )!!
        assertEquals("a=1%202", bodyUtf8(formReq))
        assertEquals(listOf("text/plain"), formReq.headers("accept"))

        // 4) Non-JSON raw string body with text/plain Content-Type is not dropped
        val plainReq = buildScriptHttpRequest(
            "https://api.example.com/v1/raw",
            JSONObject()
                .put("method", "POST")
                .put("headers", JSONObject().put("Content-Type", "text/plain"))
                .put("body", "hello=world"),
        )!!
        assertEquals("hello=world", bodyUtf8(plainReq))

        // 5) Malformed scheme rejected
        assertNull(buildScriptHttpRequest("httpx://api.example.com", null))
        assertNull(buildScriptHttpRequest("file:///etc/hosts", null))
    }

    @Test
    fun cryptoBridgeHandlesZeroIvCbcAndExplicitRsaPadding() {
        val key = "0123456789abcdef".toByteArray(Charsets.UTF_8)
        val plain = "hello-windtone".toByteArray(Charsets.UTF_8)
        // Empty IV in CBC mode must use deterministic 16 zero-byte IV rather than random IV
        val c1 = aesEncrypt(plain, key, ByteArray(0), "AES/CBC/PKCS7Padding")
        val c2 = aesEncrypt(plain, key, ByteArray(16), "AES/CBC/PKCS7Padding")
        assertEquals(c1, c2)

        // RSA with explicit OAEP padding at arg index 2
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pubB64 = Base64.encodeToString(kp.public.encoded, Base64.NO_WRAP)
        val encryptedB64 = rsaEncrypt(plain, pubB64, "RSA/ECB/OAEPWithSHA1AndMGF1Padding")
        val cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA1AndMGF1Padding")
        cipher.init(Cipher.DECRYPT_MODE, kp.private)
        val decrypted = cipher.doFinal(Base64.decode(encryptedB64, Base64.DEFAULT))
        assertArrayEquals(plain, decrypted)
    }

    @Test
    fun publicOnlyDnsRejectsNonPublicAddresses() {
        PublicOnlyDns.allowLoopbackForTest = false
        assertFalse(PublicOnlyDns.isAllowed(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))))
        assertFalse(PublicOnlyDns.isAllowed(InetAddress.getByAddress(byteArrayOf(10, 0, 0, 1))))
        assertFalse(PublicOnlyDns.isAllowed(InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 1))))
        assertFalse(PublicOnlyDns.isAllowed(InetAddress.getByAddress(byteArrayOf(172.toByte(), 16, 0, 1))))
        assertFalse(PublicOnlyDns.isAllowed(InetAddress.getByAddress(byteArrayOf(169.toByte(), 254.toByte(), 169.toByte(), 254.toByte()))))
        assertFalse(PublicOnlyDns.isAllowed(InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0))))
        assertFalse(PublicOnlyDns.isAllowed(InetAddress.getByAddress(byteArrayOf(224.toByte(), 0, 0, 1))))
        val ipv6Ula = ByteArray(16).also { it[0] = 0xFD.toByte(); it[15] = 1 }
        assertFalse(PublicOnlyDns.isAllowed(InetAddress.getByAddress(ipv6Ula)))
        assertTrue(PublicOnlyDns.isAllowed(InetAddress.getByAddress(byteArrayOf(8, 8, 8, 8))))
    }

    @Test
    fun scriptStoreAtomicWritePersistsAcrossInstances() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        LxScriptStore(context).clear()
        try {
            val s = LxScript(id = "custom:1", name = "测试源", code = "// code", enabled = true)
            LxScriptStore(context).upsert(s)
            LxScriptStore(context).setEnabled("custom:1", false)
            val loaded = LxScriptStore(context).all()
            assertEquals(1, loaded.size)
            assertEquals("测试源", loaded[0].name)
            assertFalse(loaded[0].enabled)
            LxScriptStore(context).remove("custom:1")
            assertTrue(LxScriptStore(context).all().isEmpty())
        } finally {
            LxScriptStore(context).clear()
        }
    }

    private fun bodyUtf8(request: okhttp3.Request): String {
        val body = request.body
        assertNotNull(body)
        val buf = Buffer()
        body!!.writeTo(buf)
        return buf.readUtf8()
    }
}
