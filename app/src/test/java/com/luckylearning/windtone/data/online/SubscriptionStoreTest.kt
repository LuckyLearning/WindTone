package com.luckylearning.windtone.data.online

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.data.db.MusicDb
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.online.source.Quality
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 订阅快照与在线曲目 raw 存档：离线快照必须能带回取直链所需的 raw。 */
@RunWith(RobolectricTestRunner::class)
class SubscriptionStoreTest {

    private lateinit var context: Context
    private lateinit var db: MusicDb

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MusicDb::class.java).build()
        MusicDb.testOverride = db
    }

    @After
    fun tearDown() {
        MusicDb.testOverride = null
        db.close()
    }

    private fun track(songId: String) = OnlineTrack(
        sourceId = "kw",
        songId = songId,
        title = "曲目 $songId",
        artist = "歌手",
        album = "专辑",
        durationMs = 200_000L,
        qualities = listOf(Quality.Q320),
        raw = """{"songmid":"$songId","rid":"rid-$songId"}""",
    )

    private val sheet = OnlineSonglists.Sheet(
        source = "kw",
        id = "sheet-1",
        name = "测试歌单",
        total = 2,
    )

    @Test
    fun `订阅时把曲目 raw 写入曲目存档，快照兜底可带回 raw`() = runBlocking {
        val tracks = listOf(track("1"), track("2"))
        assertTrue(SubscriptionStore.subscribe(context, sheet, tracks))

        val snapshot = SubscriptionStore.tracksAsOnline(context, sheet.key)
        assertEquals(listOf("lx:kw:1", "lx:kw:2"), snapshot.map { it.stableKey })
        assertEquals(tracks[0].raw, snapshot[0].raw)
        assertEquals(tracks[1].raw, snapshot[1].raw)
        assertEquals(listOf(Quality.Q320), snapshot[0].qualities)
    }

    @Test
    fun `应用更新预览后同样归档新曲目 raw`() = runBlocking {
        assertTrue(SubscriptionStore.subscribe(context, sheet, null))
        val tracks = listOf(track("10"), track("11"))
        val preview = SubscriptionStore.Preview(
            key = sheet.key,
            sheet = sheet,
            incoming = tracks,
            added = tracks,
            removed = emptyList(),
        )
        assertTrue(SubscriptionStore.applyPreview(context, preview))

        val snapshot = SubscriptionStore.tracksAsOnline(context, sheet.key)
        assertEquals(2, snapshot.size)
        assertEquals(tracks[1].raw, snapshot[1].raw)
    }
}
