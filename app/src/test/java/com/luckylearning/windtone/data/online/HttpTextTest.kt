package com.luckylearning.windtone.data.online

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class HttpTextTest {

    @Test
    fun successReturnsBody() {
        val text = responseText(response(200, "ok"))
        assertEquals("ok", text)
    }

    @Test
    fun httpErrorIsNotAnEmptyBody() {
        val error = assertThrows(IOException::class.java) {
            responseText(response(403, "<html>forbidden</html>"))
        }
        assertEquals("HTTP 403", error.message)
    }

    private fun response(code: Int, body: String): Response = Response.Builder()
        .request(Request.Builder().url("https://example.test/search").build())
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("test")
        .body(body.toResponseBody("text/plain".toMediaType()))
        .build()
}
