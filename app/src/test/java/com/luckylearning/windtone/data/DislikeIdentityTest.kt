package com.luckylearning.windtone.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 不喜欢身份规范化的唯一口径回归（方案 §4.1）。 */
class DislikeIdentityTest {

    @Test
    fun `空白大小写全角空格与Unicode组合统一`() {
        val a = DislikeIdentity.of("  陪你 看星星  ", "陈子晴\u3000\u00A0A")
        val b = DislikeIdentity.of("陪你　看星星", "陈子晴 a")
        assertEquals(a, b)
        assertEquals("陪你 看星星", a?.normalizedTitle)
        assertEquals("陈子晴 a", a?.normalizedArtist)
    }

    @Test
    fun `Unicode NFC归一化`() {
        // é = e + combining acute (NFD) 与 é (NFC) 视为同一首
        assertEquals(
            DislikeIdentity.of("Café", "Artist"),
            DislikeIdentity.of("Cafe\u0301", "Artist"),
        )
    }

    @Test
    fun `空歌名或空歌手不构建身份`() {
        assertNull(DislikeIdentity.of("", "陈子晴"))
        assertNull(DislikeIdentity.of(null, "陈子晴"))
        assertNull(DislikeIdentity.of("歌名", null))
        assertNull(DislikeIdentity.of("歌名", "   "))
        assertNull(DislikeIdentity.of("歌名", "<unknown>"))
        assertNull(DislikeIdentity.of("歌名", "<Unknown>"))
    }

    @Test
    fun `版本后缀与多歌手顺序原样保留`() {
        assertNotEquals(
            DislikeIdentity.of("晴天", "周杰伦"),
            DislikeIdentity.of("晴天 (Live)", "周杰伦"),
        )
        assertNotEquals(
            DislikeIdentity.of("歌", "A / B"),
            DislikeIdentity.of("歌", "B / A"),
        )
    }

    @Test
    fun `不使用专辑或来源字段`() {
        // 身份对象天然只有两个字段：即便传入相同歌名歌手，任何来源差异都不影响
        assertEquals(
            DislikeIdentity.of("Same", "Singer"),
            DislikeIdentity.of("SAME", "singer"),
        )
    }
}
