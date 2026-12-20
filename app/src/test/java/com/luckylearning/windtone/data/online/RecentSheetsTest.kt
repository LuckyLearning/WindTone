package com.luckylearning.windtone.data.online

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RecentSheetsTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("online_recent_sheets", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun newestFirstDedupedAndCapped() {
        repeat(RecentSheets.LIMIT + 3) { index ->
            RecentSheets.remember(context, OnlineSonglists.Sheet("kw", index.toString(), "歌单 $index"))
        }
        RecentSheets.remember(context, OnlineSonglists.Sheet("kw", "1", "歌单 1"))
        val listed = RecentSheets.list(context)
        assertEquals(RecentSheets.LIMIT, listed.size)
        assertEquals("1", listed.first().id)
        assertEquals("歌单 1", listed.first().name)
        assertEquals(1, listed.count { it.id == "1" })
    }

    @Test
    fun reopeningWithoutCoverKeepsThePreviouslyRememberedCardInfo() {
        // 第一次从正常列表打开：封面 / 作者 / 首数齐全
        RecentSheets.remember(
            context,
            OnlineSonglists.Sheet(
                source = "kw",
                id = "42",
                name = "每日推荐",
                cover = "https://img1.kuwo.cn/star/userpl2015/a.jpg",
                author = "官方",
                playCount = "12.5万",
                total = 30,
            ),
        )
        // 第二次从「只有 id + 名字」的入口打开（如信息页所在列表跳转）：这些字段都是空的
        RecentSheets.remember(context, OnlineSonglists.Sheet("kw", "42", "每日推荐"))

        val got = RecentSheets.list(context).single()
        assertEquals("https://img1.kuwo.cn/star/userpl2015/a.jpg", got.cover)
        assertEquals("官方", got.author)
        assertEquals("12.5万", got.playCount)
        assertEquals(30, got.total)
    }
}
