package com.luckylearning.windtone.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream

/** 有界读取工具：不超限原样返回，超限返回 null（绝不把半截文本当完整内容交出）。 */
class CappedIoTest {

    @Test
    fun returnsTextWithinLimit() {
        val bytes = "歌单备份内容".toByteArray(Charsets.UTF_8)
        assertEquals("歌单备份内容", readUtf8Capped(ByteArrayInputStream(bytes), maxChars = 64))
    }

    @Test
    fun exactLimitIsAccepted() {
        assertEquals("abc", readUtf8Capped(ByteArrayInputStream("abc".toByteArray()), maxChars = 3))
    }

    @Test
    fun overflowReturnsNull() {
        assertNull(readUtf8Capped(ByteArrayInputStream("abcd".toByteArray()), maxChars = 3))
    }

    @Test
    fun readsLargeStreamInChunks() {
        val text = "0123456789".repeat(5_000)
        assertEquals(text, readUtf8Capped(ByteArrayInputStream(text.toByteArray()), maxChars = text.length))
        assertNull(readUtf8Capped(ByteArrayInputStream(text.toByteArray()), maxChars = text.length - 1))
    }
}
