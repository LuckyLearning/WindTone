package com.luckylearning.windtone.playback

import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 在线媒体的稳定缓存键。
 *
 * 这里钉住的是「同一首歌换个签名 / 换个直链还能命中缓存」—— 这是弱网下重听不再卡的关键。
 * 阿里云盘按 fragment `#ay=<盘>/<文件>` 归一，在线音源按 `#lx:<源>:<id>` 归一；
 * 反过来也要钉住「普通在线地址不产生稳定键」，否则会把普通地址的缓存行为一起改坏。
 */
@RunWith(RobolectricTestRunner::class)
class OnlineMediaCacheKeyTest {

    @Test
    fun `阿里云盘换签名仍是同一个缓存键`() {
        val first = Uri.parse("https://preview.alipan.com/a?sign=AAA#ay=drive-1/file-1")
        val second = Uri.parse("https://preview.alipan.com/a?sign=BBB#ay=drive-1/file-1")
        assertEquals("aliyun:ay=drive-1/file-1", OnlineMediaCache.stableKey(first))
        assertEquals(OnlineMediaCache.stableKey(first), OnlineMediaCache.stableKey(second))
    }

    @Test
    fun `在线音源换直链仍是同一个缓存键`() {
        val pending = Uri.parse("lx-pending://track#lx:kw:228908")
        val resolved = Uri.parse("https://cdn.example.com/a.mp3?sign=CCC#lx:kw:228908")
        assertEquals("lx:kw:228908", OnlineMediaCache.stableKey(pending))
        assertEquals(OnlineMediaCache.stableKey(pending), OnlineMediaCache.stableKey(resolved))
    }

    @Test
    fun `没有身份 fragment 的地址没有稳定键`() {
        assertNull(OnlineMediaCache.stableKey(Uri.parse("https://cdn.example.com/a.mp3")))
        assertNull(OnlineMediaCache.stableKey(Uri.parse("https://cdn.example.com/a.mp3#other=1")))
        assertNull(OnlineMediaCache.stableKey(null))
    }
}
