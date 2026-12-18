package com.luckylearning.windtone.data.online

import com.luckylearning.windtone.data.online.script.readBodyCapped
import okhttp3.Response
import java.io.IOException

private const val MAX_TEXT_RESPONSE_BYTES = 8 * 1024 * 1024

/**
 * 读完响应体并关闭连接。
 *
 * 非 2xx 不能当成空正文：调用方会把 HTML 错误页解析成「没有结果」，
 * 和「这家源确实没有这首歌」分不开，重试日志里也只剩「返回空结果」。
 */
internal fun responseText(response: Response): String = response.use { resp ->
    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
    val charset = resp.body?.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
    String(readBodyCapped(resp, MAX_TEXT_RESPONSE_BYTES), charset)
}
