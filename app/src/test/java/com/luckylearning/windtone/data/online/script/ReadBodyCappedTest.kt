package com.luckylearning.windtone.data.online.script

import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.BufferedSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ReadBodyCappedTest {

    @Test
    fun readsBodyAndClosesTheResponse() {
        val response = response("abc")
        assertEquals("abc", readBodyCapped(response, 100).toString(Charsets.UTF_8))
        assertTrue((response.body as TrackingBody).closed)
    }

    @Test
    fun oversizedBodyStillClosesTheResponse() {
        val response = response("0123456789")
        assertThrows(IOException::class.java) { readBodyCapped(response, 4) }
        assertTrue((response.body as TrackingBody).closed)
    }

    private fun response(body: String): Response {
        val tracking = TrackingBody(body.toResponseBody("text/plain".toMediaType()))
        return Response.Builder()
            .request(Request.Builder().url("https://example.test/lyric").build())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(tracking)
            .build()
    }

    private class TrackingBody(private val delegate: ResponseBody) : ResponseBody() {
        var closed = false
        override fun contentType(): MediaType? = delegate.contentType()
        override fun contentLength(): Long = delegate.contentLength()
        override fun source(): BufferedSource = delegate.source()
        override fun close() {
            closed = true
            delegate.close()
        }
    }
}
