package com.luckylearning.windtone.ui

import com.luckylearning.windtone.data.db.SubscriptionEntity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SubscriptionMineTest {

    private fun sub(
        key: String,
        source: String = "kw",
        name: String,
        author: String = "",
        addedAt: Long = 0L,
        checkedAt: Long = 0L,
        pinnedAt: Long = 0L,
    ) = SubscriptionEntity(
        key = key,
        source = source,
        sheetId = key.substringAfterLast(':'),
        name = name,
        author = author,
        addedAt = addedAt,
        lastCheckedAt = checkedAt,
        pinnedAt = pinnedAt,
    )

    private val list = listOf(
        sub("sheet:kw:1", name = "Beta", author = "作者甲", addedAt = 100L, checkedAt = 300L),
        sub("sheet:tx:2", source = "tx", name = "Alpha", author = "作者乙", addedAt = 300L, checkedAt = 100L, pinnedAt = 50L),
        sub("sheet:wy:3", source = "wy", name = "Gamma", author = "作者丙", addedAt = 200L, checkedAt = 500L),
    )

    @Test
    fun `按平台筛选`() {
        assertEquals(
            listOf("sheet:tx:2"),
            filterAndSortSubscriptions(list, "tx", "", SubscriptionSortOption.ADDED).map { it.key },
        )
    }

    @Test
    fun `按名称作者或简介搜索`() {
        assertEquals(
            listOf("sheet:wy:3"),
            filterAndSortSubscriptions(list, "", "作者丙", SubscriptionSortOption.ADDED).map { it.key },
        )
        assertEquals(
            listOf("sheet:kw:1"),
            filterAndSortSubscriptions(list, "", "beta", SubscriptionSortOption.ADDED).map { it.key },
        )
    }

    @Test
    fun `置顶优先并支持按时间名称排序`() {
        assertEquals(
            listOf("sheet:tx:2", "sheet:wy:3", "sheet:kw:1"),
            filterAndSortSubscriptions(list, "", "", SubscriptionSortOption.PINNED).map { it.key },
        )
        assertEquals(
            listOf("sheet:tx:2", "sheet:wy:3", "sheet:kw:1"),
            filterAndSortSubscriptions(list, "", "", SubscriptionSortOption.ADDED).map { it.key },
        )
        assertEquals(
            listOf("sheet:wy:3", "sheet:kw:1", "sheet:tx:2"),
            filterAndSortSubscriptions(list, "", "", SubscriptionSortOption.CHECKED).map { it.key },
        )
        assertEquals(
            listOf("sheet:tx:2", "sheet:kw:1", "sheet:wy:3"),
            filterAndSortSubscriptions(list, "", "", SubscriptionSortOption.NAME).map { it.key },
        )
    }
}
