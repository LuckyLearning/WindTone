package com.luckylearning.windtone.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 360 全景属性读取的纯逻辑测试。
 *
 * 真机属性 `sys.byd.pano` 是否可读只能在车上验，这里钉住的是**读的策略**：
 *  · 值为 "1" 才算打开，其它一律算未打开（不能让缺属性把悬浮窗永久藏掉）；
 *  · 反射能读到（哪怕返回空串）就不去 fork getprop；
 *  · 反射失败时 getprop 有冷却，冷却期内复用上次结果。
 */
class PanoStateReaderTest {

    @Test
    fun `属性值只有 1 才算 360 打开`() {
        assertTrue(PanoPropertyReader.isPanoValueOpen("1"))
        assertTrue(PanoPropertyReader.isPanoValueOpen(" 1 "))
        assertFalse(PanoPropertyReader.isPanoValueOpen("0"))
        assertFalse(PanoPropertyReader.isPanoValueOpen(""))
        assertFalse(PanoPropertyReader.isPanoValueOpen("true"))
        assertFalse(PanoPropertyReader.isPanoValueOpen(null))
    }

    @Test
    fun `反射可读时不调用 getprop`() {
        var getpropCalls = 0
        val reader = PanoPropertyReader(
            reflectionRead = { "1" },
            getpropRead = { getpropCalls++; "0" },
            clock = { 1_000L },
        )
        assertTrue(reader.isOpen())
        assertEquals(0, getpropCalls)
    }

    @Test
    fun `反射返回空串视为没有该属性，也不调用 getprop`() {
        var getpropCalls = 0
        val reader = PanoPropertyReader(
            reflectionRead = { "" },
            getpropRead = { getpropCalls++; "1" },
            clock = { 1_000L },
        )
        assertFalse(reader.isOpen())
        assertEquals(0, getpropCalls)
    }

    @Test
    fun `反射失败时退回 getprop 并按冷却复用结果`() {
        var now = 10_000L
        var getpropValue = "1"
        var getpropCalls = 0
        val reader = PanoPropertyReader(
            reflectionRead = { throw IllegalStateException("hidden api") },
            getpropRead = { getpropCalls++; getpropValue },
            clock = { now },
            getpropCooldownMs = 5_000L,
        )
        assertTrue(reader.isOpen())
        assertEquals(1, getpropCalls)

        // 冷却期内：即使属性已变，也不重复 fork，返回上次缓存值
        now += 1_000L
        getpropValue = "0"
        assertTrue("冷却期内应复用上次结果", reader.isOpen())
        assertEquals(1, getpropCalls)

        // 冷却结束：重新读，拿到新值
        now += 4_000L
        assertFalse(reader.isOpen())
        assertEquals(2, getpropCalls)
    }

    @Test
    fun `两条路都读不到时按未打开处理`() {
        val reader = PanoPropertyReader(
            reflectionRead = { null },
            getpropRead = { null },
            clock = { 1_000L },
        )
        assertFalse(reader.isOpen())
        assertEquals(null, reader.read())
    }

    @Test
    fun `显隐规则的 pano 分支只在开关打开且 360 打开时为真`() {
        assertTrue(overlayHiddenByPano(enabled = true, panoOpen = true))
        assertFalse(overlayHiddenByPano(enabled = true, panoOpen = false))
        assertFalse(overlayHiddenByPano(enabled = false, panoOpen = true))
        assertFalse(overlayHiddenByPano(enabled = false, panoOpen = false))
    }
}
