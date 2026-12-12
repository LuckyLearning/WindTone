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
}
