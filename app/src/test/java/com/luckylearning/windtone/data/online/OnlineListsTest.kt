package com.luckylearning.windtone.data.online

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.data.db.MusicDb
import com.luckylearning.windtone.data.db.PlaylistEntity
import com.luckylearning.windtone.data.db.PlaylistSongEntity
import com.luckylearning.windtone.data.db.SongEntity
import com.luckylearning.windtone.data.online.source.OnlineTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 在线「我的列表」：收进即幂等、同名合并、以及与本地列表的隔离。
 *
 * 这组行为的起因是一次真机反馈：歌单详情点「收进我的列表」后按钮没有任何变化，
 * 用户以为没生效又点了一次 → 列表里出现两条同名的 59 首。
 * 所以这里锁三件事：
 *  1. 同一歌单重复保存只有一条列表；
 *  2. 历史上已经产生的同名重复会被 [OnlineLists.mergeDuplicates] 合并；
 *  3. 本地自建列表不会被算进在线列表（不然本地模式会凭空少一份列表）。
 */
@RunWith(RobolectricTestRunner::class)
class OnlineListsTest {

    private lateinit var context: Context
    private lateinit var db: MusicDb

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        clearSavedSheets()
        db = Room.inMemoryDatabaseBuilder(context, MusicDb::class.java)
            .allowMainThreadQueries()
            .build()
        MusicDb.testOverride = db
    }

    @After
    fun tearDown() {
        MusicDb.testOverride = null
        db.close()
        clearSavedSheets()
    }

    private fun clearSavedSheets() {
        context.getSharedPreferences("online_saved_sheets", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun sheet(name: String = "准点下班", id: String = "s1") =
        OnlineSonglists.Sheet(source = "kw", id = id, name = name)

    private fun track(songId: String) = OnlineTrack(
        sourceId = "kw",
        songId = songId,
        title = "歌 $songId",
        artist = "测试歌手",
    )

    // ---------------------------------------------------------------- 幂等

    @Test
    fun `同一个歌单点两次只有一条列表`() = runBlocking {
        val s = sheet()
        val tracks = listOf(track("1"), track("2"), track("3"))

        val first = OnlineLists.saveSheet(context, s, tracks)
        val second = OnlineLists.saveSheet(context, s, tracks)

        assertTrue("第一次应新建", first is OnlineLists.SaveResult.Created)
        assertTrue("第二次应更新同一条", second is OnlineLists.SaveResult.Updated)
        assertEquals(
            "两次保存必须落在同一个列表 id 上",
            (first as OnlineLists.SaveResult.Created).playlistId,
            (second as OnlineLists.SaveResult.Updated).playlistId,
        )

        val lists = OnlineLists.summaries(context)
        assertEquals("只该有一条列表", 1, lists.size)
        assertEquals("曲目不该因为重复保存翻倍", 3, lists[0].count)
    }

    @Test
    fun `歌单更新后再次收进只补新增曲目`() = runBlocking {
        val s = sheet()
        OnlineLists.saveSheet(context, s, listOf(track("1"), track("2")))
        OnlineLists.saveSheet(context, s, listOf(track("1"), track("2"), track("3")))

        val lists = OnlineLists.summaries(context)
        assertEquals(1, lists.size)
        assertEquals("原有曲目不重复，新曲目补进来", 3, lists[0].count)
    }

    // ---------------------------------------------------------------- 历史重复

    @Test
    fun `同名在线列表会被合并成一条`() = runBlocking {
        val s = sheet()
        // 模拟旧版本「点两次」留下的两条同名列表
        val songs = OnlineLibrary(context).upsertAll(listOf(track("1"), track("2")))
        val dao = db.playlistDao()
        val now = System.currentTimeMillis()
        val a = dao.insert(PlaylistEntity(name = "准点下班", createdAt = now - 1000))
        val b = dao.insert(PlaylistEntity(name = "准点下班", createdAt = now))
        dao.insertSong(PlaylistSongEntity(a, songs[0].dbId!!, 0, now))
        dao.insertSong(PlaylistSongEntity(b, songs[0].dbId!!, 0, now))
        dao.insertSong(PlaylistSongEntity(b, songs[1].dbId!!, 1, now))

        val merged = OnlineLists.mergeDuplicates(context)

        assertEquals("应合并掉 1 条", 1, merged)
        val lists = OnlineLists.summaries(context)
        assertEquals(1, lists.size)
        assertEquals("两首重合去重后仍是 2 首", 2, lists[0].count)
        assertEquals("保留最早创建的那条", a, lists[0].id)
        // 这两条没有映射、origin 也是空的，不能再凭「同名 + 含在线曲」认成已收进
        assertTrue(!OnlineLists.isSaved(context, s))
    }

    @Test
    fun `合并是幂等的`() = runBlocking {
        val songs = OnlineLibrary(context).upsertAll(listOf(track("1")))
        val dao = db.playlistDao()
        val now = System.currentTimeMillis()
        val a = dao.insert(PlaylistEntity(name = "同名", createdAt = now - 1))
        val b = dao.insert(PlaylistEntity(name = "同名", createdAt = now))
        dao.insertSong(PlaylistSongEntity(a, songs[0].dbId!!, 0, now))
        dao.insertSong(PlaylistSongEntity(b, songs[0].dbId!!, 0, now))

        assertEquals(1, OnlineLists.mergeDuplicates(context))
        assertEquals("没有重复时再跑一次不该有任何变化", 0, OnlineLists.mergeDuplicates(context))
    }

    // ---------------------------------------------------------------- 与本地列表隔离

    @Test
    fun `本地自建列表不算在线列表`() = runBlocking {
        val localId = db.songDao().insert(
            SongEntity(uri = "content://media/external/audio/media/9", source = "MEDIA_STORE", title = "本地歌"),
        )
        val dao = db.playlistDao()
        val pid = dao.insert(PlaylistEntity(name = "我的本地列表", createdAt = 1L))
        dao.insertSong(PlaylistSongEntity(pid, localId, 0, 1L))

        val lists = OnlineLists.summaries(context)
        assertEquals("没有在线曲目的列表不该出现在洛雪「我的列表」里", 0, lists.size)
    }

    @Test
    fun `同名但本地自建的列表不参与合并`() = runBlocking {
        val localId = db.songDao().insert(
            SongEntity(uri = "content://media/external/audio/media/7", source = "MEDIA_STORE", title = "本地歌"),
        )
        val dao = db.playlistDao()
        val now = System.currentTimeMillis()
        val local = dao.insert(PlaylistEntity(name = "同名", createdAt = now - 1))
        dao.insertSong(PlaylistSongEntity(local, localId, 0, now))

        val songs = OnlineLibrary(context).upsertAll(listOf(track("1")))
        val online = dao.insert(PlaylistEntity(name = "同名", createdAt = now))
        dao.insertSong(PlaylistSongEntity(online, songs[0].dbId!!, 0, now))

        assertEquals("一本地一在线，不该被合并", 0, OnlineLists.mergeDuplicates(context))
        assertEquals("两条都还在", 2, dao.all().size)
    }

    // ---------------------------------------------------------------- 认领

    @Test
    fun `映射丢失时只按这张歌单的来源认领`() = runBlocking {
        val s = sheet()
        val songs = OnlineLibrary(context).upsertAll(listOf(track("1")))
        val dao = db.playlistDao()
        // 旧版 origin 写成了歌单数字 id
        val existing = dao.insert(PlaylistEntity(name = "准点下班", createdAt = 1L, origin = "s1"))
        dao.insertSong(PlaylistSongEntity(existing, songs[0].dbId!!, 0, 1L))

        val result = OnlineLists.saveSheet(context, s, listOf(track("1"), track("2")))

        assertTrue("应认领老列表而不是新建", result is OnlineLists.SaveResult.Updated)
        assertEquals(existing, (result as OnlineLists.SaveResult.Updated).playlistId)
        assertEquals(1, dao.all().size)
        assertEquals(2, OnlineLists.songs(context, existing).size)
    }

    @Test
    fun `同名但来源对不上不算已收进也不并进去`() = runBlocking {
        val kw = sheet(name = "流行", id = "kw-1")
        val wy = kw.copy(source = "wy", id = "wy-9")
        val songs = OnlineLibrary(context).upsertAll(listOf(track("1")))
        val dao = db.playlistDao()
        val existing = dao.insert(
            PlaylistEntity(name = "流行", createdAt = 1L, origin = OnlineLists.playlistOrigin(wy)),
        )
        dao.insertSong(PlaylistSongEntity(existing, songs[0].dbId!!, 0, 1L))

        assertTrue("另一家的同名歌单不能算已收进", !OnlineLists.isSaved(context, kw))
        val result = OnlineLists.saveSheet(context, kw, listOf(track("1"), track("2")))
        assertTrue(result is OnlineLists.SaveResult.Created)
        assertEquals(2, dao.all().size)
    }

    @Test
    fun `更新只删上次同步里平台已移除的歌，用户后加的留下`() = runBlocking {
        val s = sheet()
        val created = OnlineLists.saveSheet(context, s, listOf(track("1"), track("2"), track("3")))
        val pid = (created as OnlineLists.SaveResult.Created).playlistId
        val localId = db.songDao().insert(
            SongEntity(uri = "content://media/external/audio/media/3", source = "MEDIA_STORE", title = "我加的"),
        )
        db.playlistDao().insertSong(PlaylistSongEntity(pid, localId, 9, 1L))

        val updated = OnlineLists.saveSheet(context, s, listOf(track("1"), track("3")))
        assertTrue(updated is OnlineLists.SaveResult.Updated)
        val titles = OnlineLists.songs(context, pid).map { it.title }
        assertEquals(listOf("歌 1", "歌 3", "我加的"), titles)
    }

    @Test
    fun `没有同步快照的旧列表更新时不删歌`() = runBlocking {
        val s = sheet()
        val songs = OnlineLibrary(context).upsertAll(listOf(track("1"), track("2")))
        val dao = db.playlistDao()
        val pid = dao.insert(PlaylistEntity(name = "准点下班", createdAt = 1L, origin = "s1"))
        dao.insertSong(PlaylistSongEntity(pid, songs[0].dbId!!, 0, 1L))
        dao.insertSong(PlaylistSongEntity(pid, songs[1].dbId!!, 1, 1L))

        OnlineLists.saveSheet(context, s, listOf(track("1")))

        assertEquals("分不清哪些是用户加的，第一次只补不删", 2, OnlineLists.songs(context, pid).size)
    }

    @Test
    fun `取消收进删掉映射指向的列表`() = runBlocking {
        val s = sheet()
        val created = OnlineLists.saveSheet(context, s, listOf(track("1")))
        val pid = (created as OnlineLists.SaveResult.Created).playlistId
        assertTrue(OnlineLists.isSaved(context, s))

        assertTrue(OnlineLists.unsave(context, s))
        assertTrue(!OnlineLists.isSaved(context, s))
        assertEquals(0, db.playlistDao().all().size)
        assertEquals(0, OnlineLists.songs(context, pid).size)
    }

    @Test
    fun `不同来源的同名在线列表不会被合并`() = runBlocking {
        val songs = OnlineLibrary(context).upsertAll(listOf(track("1"), track("2")))
        val dao = db.playlistDao()
        val now = System.currentTimeMillis()
        dao.insert(PlaylistEntity(name = "流行", createdAt = now - 1, origin = "KW:1"))
        val b = dao.insert(PlaylistEntity(name = "流行", createdAt = now, origin = "WY:2"))
        dao.insertSong(PlaylistSongEntity(b, songs[0].dbId!!, 0, now))
        val a = dao.all().first { it.origin == "KW:1" }.id
        dao.insertSong(PlaylistSongEntity(a, songs[1].dbId!!, 0, now))

        assertEquals(0, OnlineLists.mergeDuplicates(context))
        assertEquals(2, dao.all().size)
    }

    @Test
    fun `v1_3_44 收进写入的 origin 是歌单 id`() {
        val s = sheet(id = "3741714190", name = "夏日")
        // main 上 sheetSource("sheet:kw:3741714190") 取第 3 段再大写
        val written = s.key.split(':').getOrNull(2).orEmpty().uppercase()
        assertEquals("sheet:kw:3741714190", s.key)
        assertEquals("3741714190", written)
        assertTrue(OnlineLists.originClaims(written, s))
        assertTrue("空 origin 是自建列表，不是当时的收进结果", !OnlineLists.originClaims("", s))
    }

    @Test
    fun `映射丢失时取消收进删掉认领到的那张，同名的另一张留下`() = runBlocking {
        val s = sheet()
        val kwSongs = OnlineLibrary(context).upsertAll(listOf(track("1")))
        val wySong = OnlineLibrary(context).upsertAll(
            listOf(OnlineTrack(sourceId = "wy", songId = "9", title = "网易", artist = "别人")),
        )
        val dao = db.playlistDao()
        val historical = s.key.split(':').getOrNull(2).orEmpty().uppercase()
        val claimed = dao.insert(PlaylistEntity(name = "准点下班", createdAt = 1L, origin = historical))
        dao.insertSong(PlaylistSongEntity(claimed, kwSongs[0].dbId!!, 0, 1L))
        // 用户自建的同名列表：origin 空，只是里面有在线曲
        val own = dao.insert(PlaylistEntity(name = "准点下班", createdAt = 2L, origin = ""))
        dao.insertSong(PlaylistSongEntity(own, kwSongs[0].dbId!!, 0, 2L))
        // 另一家平台的同名列表
        val other = dao.insert(PlaylistEntity(name = "准点下班", createdAt = 3L, origin = "WY:9"))
        dao.insertSong(PlaylistSongEntity(other, wySong[0].dbId!!, 0, 3L))
        clearSavedSheets()

        assertTrue(OnlineLists.isSaved(context, s))
        assertTrue(OnlineLists.unsave(context, s))
        assertTrue(!OnlineLists.isSaved(context, s))
        val left = dao.all().map { it.id }.toSet()
        assertTrue(claimed !in left)
        assertEquals(setOf(own, other), left)
    }

    @Test
    fun `映射丢失的重复收进一次取消会都摘掉`() = runBlocking {
        val s = sheet()
        val songs = OnlineLibrary(context).upsertAll(listOf(track("1")))
        val dao = db.playlistDao()
        val historical = s.key.split(':').getOrNull(2).orEmpty().uppercase()
        val a = dao.insert(PlaylistEntity(name = "准点下班", createdAt = 1L, origin = historical))
        val b = dao.insert(PlaylistEntity(name = "准点下班", createdAt = 2L, origin = historical))
        dao.insertSong(PlaylistSongEntity(a, songs[0].dbId!!, 0, 1L))
        dao.insertSong(PlaylistSongEntity(b, songs[0].dbId!!, 0, 2L))
        clearSavedSheets()

        assertTrue(OnlineLists.unsave(context, s))
        assertTrue(!OnlineLists.isSaved(context, s))
        assertEquals(0, dao.all().size)
    }

    @Test
    fun `旧 origin 只有歌单 id 时不会把另一家同号歌单认进来`() = runBlocking {
        val kw = sheet(name = "同号", id = "123")
        val wy = kw.copy(source = "wy", id = "123")
        val kwSongs = OnlineLibrary(context).upsertAll(listOf(track("1")))
        val wySongs = OnlineLibrary(context).upsertAll(
            listOf(OnlineTrack(sourceId = "wy", songId = "2", title = "网易", artist = "别人")),
        )
        val dao = db.playlistDao()
        val kwList = dao.insert(PlaylistEntity(name = "同号", createdAt = 1L, origin = "123"))
        dao.insertSong(PlaylistSongEntity(kwList, kwSongs[0].dbId!!, 0, 1L))
        val wyList = dao.insert(PlaylistEntity(name = "同号", createdAt = 2L, origin = "WY:123"))
        dao.insertSong(PlaylistSongEntity(wyList, wySongs[0].dbId!!, 0, 2L))
        clearSavedSheets()

        assertTrue(OnlineLists.isSaved(context, kw))
        assertTrue(OnlineLists.isSaved(context, wy))
        assertTrue(OnlineLists.unsave(context, wy))
        assertTrue(OnlineLists.isSaved(context, kw))
        assertTrue(!OnlineLists.isSaved(context, wy))
        assertEquals(listOf(kwList), dao.all().map { it.id })
    }

    @Test
    fun `并发追加不会共用同一个 position`() = runBlocking {
        val dao = db.playlistDao()
        val pid = dao.insert(PlaylistEntity(name = "并发", createdAt = 1L))
        val ids = (1..8).map { n ->
            db.songDao().insert(
                SongEntity(uri = "content://concurrent/$n", source = "MEDIA_STORE", title = "歌$n"),
            )
        }
        coroutineScope {
            ids.map { id ->
                async(Dispatchers.IO) {
                    dao.appendIfAbsent(pid, listOf(PlaylistSongEntity(pid, id, 0, 1L)))
                }
            }.awaitAll()
        }
        val rows = dao.songsOf(pid)
        assertEquals(ids.toSet(), rows.map { it.songId }.toSet())
        assertEquals("每首的 position 必须唯一", rows.size, rows.map { it.position }.toSet().size)
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6, 7), rows.map { it.position }.sorted())
    }
}
