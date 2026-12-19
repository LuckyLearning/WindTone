package com.luckylearning.windtone.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.data.DataMaintenance
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 曲库数据层语义回归：级联删除、目录移除不丢歌、增量扫描的软删/恢复、统计汇总。
 *
 * 这些是 v4 重构里"最容易悄悄写错"的几条 —— 比如删一首歌忘了清歌单、移除目录把歌一起删了。
 */
@RunWith(RobolectricTestRunner::class)
class LibraryDbTest {

    private lateinit var context: Context
    private lateinit var db: MusicDb

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MusicDb::class.java).build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun newFolder(docId: String = "primary:Music"): Long =
        db.folderDao().insert(
            FolderEntity(treeUri = "content://tree/$docId", docId = docId, name = "Music", fullPath = "Music", sort = 0, addedAt = 1L),
        )

    private suspend fun newSong(uri: String, folderId: Long? = null, folderPath: String? = null): Long =
        db.songDao().insert(
            SongEntity(uri = uri, source = "FOLDER", title = uri.substringAfterLast('/'), folderId = folderId, folderPath = folderPath),
        )

    // ------------------------------------------------- 歌单成员判定

    /**
     * `countSong` 是「加入列表」去重的唯一判据。
     *
     * 后两条断言刻意把**为什么必须查**钉下来：`insertSong` 是 REPLACE，重复插入不会
     * 变成「两条」，而是把原行的 `position` 覆盖成新值 —— 歌单顺序被悄悄改掉。
     */
    @Test
    fun countSongSeesMemberAndReplaceWouldMovePosition() = runBlocking {
        val folder = newFolder()
        val a = newSong("u-a", folder)
        val b = newSong("u-b", folder)
        val pid = db.playlistDao().insert(PlaylistEntity(name = "L", createdAt = 1L))
        db.playlistDao().insertSong(PlaylistSongEntity(pid, a, position = 0, addedAt = 1L))
        db.playlistDao().insertSong(PlaylistSongEntity(pid, b, position = 1, addedAt = 2L))

        assertEquals(1, db.playlistDao().countSong(pid, a))
        assertEquals(0, db.playlistDao().countSong(pid, a + b + 100))

        // REPLACE 语义：再插一次 A 不会新增行，而是把 position 改成 9
        db.playlistDao().insertSong(PlaylistSongEntity(pid, a, position = 9, addedAt = 3L))
        val rows = db.playlistDao().songsOf(pid)
        assertEquals(2, rows.size)
        assertEquals(9, rows.first { it.songId == a }.position)
    }

    // ------------------------------------------------- 批量落库（扫描提速）

    @Test
    fun batchInsertReturnsRowIdsInOrderAndBatchUpdateKeepsIds() = runBlocking {
        val rows = listOf(
            SongEntity(uri = "u1", source = "FOLDER", title = "A"),
            SongEntity(uri = "u2", source = "FOLDER", title = "B"),
            SongEntity(uri = "u3", source = "FOLDER", title = "C"),
        )
        val ids = db.songDao().insertAll(rows)
        assertEquals(3, ids.size)
        assertTrue("批量插入应返回合法 rowid", ids.all { it > 0L })
        assertEquals(3, db.songDao().all().size)

        val updated = rows.zip(ids).map { (row, id) -> row.copy(id = id, title = row.title + "!") }
        db.songDao().updateAll(updated)

        val stored = db.songDao().all().sortedBy { it.id }
        assertEquals(listOf("A!", "B!", "C!"), stored.map { it.title })
        // 主键不变是收藏 / 歌单 / 播放统计不脱钩的根基
        assertEquals(ids.sorted(), stored.map { it.id })
    }

    /**
     * 真机事故回归：从平台收进的歌单在「我的列表」显示 N 首，点进去却是空的。
     *
     * 在线曲已 upsert 进 song 表、并用 dbId 写进 playlist_songs，但没装载进内存曲库
     * （那份只来自本地扫描）。这里用真实 Room 库还原该场景：songsOf 取回关联行 →
     * byIds 补查数据库 → resolveSongsByIds 合并，必须按 position 顺序还原全部曲目。
     */
    @Test
    fun savedOnlinePlaylistRestoresFromDbWhenNotInMemory() = runBlocking {
        // 100 首在线曲入库（模拟 OnlineLibrary.upsertAll：uri 是平台 stableKey、来源 ONLINE）
        val ids = (1..100).map { i ->
            db.songDao().insert(
                SongEntity(
                    uri = "lx:kw:$i",
                    source = "ONLINE",
                    title = "在线曲 $i",
                    lastSeenAt = 0L,
                    missingSince = 0L,
                ),
            )
        }
        val pid = db.playlistDao().insert(PlaylistEntity(name = "收进的歌单", createdAt = 1L, origin = "KW"))
        ids.forEachIndexed { i, id ->
            db.playlistDao().insertSong(PlaylistSongEntity(pid, id, position = i, addedAt = 1L))
        }

        // 详情页取数路径：关联行 → 内存为空 → 全部按 id 补查 → 合并
        val rows = db.playlistDao().songsOf(pid)
        val memory = emptyMap<Long, com.luckylearning.windtone.data.model.Song>()
        val missing = rows.map { it.songId }.filter { memory[it] == null }
        val fromDb = db.songDao().byIds(missing).associateBy { it.id }
        val restored = resolveSongsByIds(rows.map { it.songId }, memory, fromDb)

        assertEquals("100 首要全部还原，不能是空列表", 100, restored.size)
        assertEquals("顺序按 playlist_songs.position", ids, restored.map { it.dbId })
    }

    // ------------------------------------------------------------------ 级联

    @Test
    fun deletingSongCascadesToStatePlaylistAndQueue() = runBlocking {
        val songId = newSong("u1")
        db.songStateDao().ensure(songId, 10L)
        db.songStateDao().setFavorite(songId, true, 10L)

        val playlistId = db.playlistDao().insert(PlaylistEntity(name = "p", createdAt = 1L))
        db.playlistDao().insertSong(PlaylistSongEntity(playlistId, songId, 0, 1L))

        db.queueDao().replaceAll(listOf(QueueSongEntity(position = 0, songId = songId)))
        db.playerStateDao().put(PlayerStateEntity(id = 1, currentSongId = songId, positionMs = 5L))

        assertEquals(1, db.songStateDao().all().size)
        assertEquals(1, db.playlistDao().allSongs().size)
        assertEquals(1, db.queueDao().all().size)

        db.songDao().deleteById(songId)

        assertEquals("歌删了，状态行必须跟着没", 0, db.songStateDao().all().size)
        assertEquals("歌删了，歌单条目必须跟着没", 0, db.playlistDao().allSongs().size)
        assertEquals("歌删了，队列条目必须跟着没", 0, db.queueDao().all().size)
        assertEquals("歌单本身还在", 1, db.playlistDao().all().size)
        // player_state 是单行、不挂外键：currentSongId 需由调用方负责，这里只确认行还在
        assertNotNull(db.playerStateDao().get())
    }

    @Test
    fun removingFolderKeepsSongsButDetachesThem() = runBlocking {
        val folderId = newFolder()
        val keep = newSong("u1", folderId, "primary:Music")
        val other = newSong("u2")

        db.folderDao().deleteByDocIds(listOf("primary:Music"))

        assertEquals(0, db.folderDao().all().size)
        assertEquals("移除目录不等于删歌", 2, db.songDao().all().size)
        assertNull("被移除目录下的歌要解除关联但保留", db.songDao().byUri("u1")!!.folderId)
        assertNull(db.songDao().byUri("u2")!!.folderId)
        assertTrue(db.songDao().visible().map { it.id }.containsAll(listOf(keep, other)))
    }

    @Test
    fun deletingPlaylistRemovesItsEntriesOnly() = runBlocking {
        val songA = newSong("a")
        val songB = newSong("b")
        val p1 = db.playlistDao().insert(PlaylistEntity(name = "p1", createdAt = 1L))
        val p2 = db.playlistDao().insert(PlaylistEntity(name = "p2", createdAt = 2L))
        db.playlistDao().insertSong(PlaylistSongEntity(p1, songA, 0, 1L))
        db.playlistDao().insertSong(PlaylistSongEntity(p2, songA, 0, 1L))
        db.playlistDao().insertSong(PlaylistSongEntity(p2, songB, 1, 1L))

        db.playlistDao().deletePlaylist(p2)

        assertEquals(1, db.playlistDao().all().size)
        assertEquals(1, db.playlistDao().allSongs().size)
        assertEquals(p1, db.playlistDao().allSongs()[0].playlistId)
        assertEquals("歌不受影响", 2, db.songDao().all().size)
    }

    // ------------------------------------------------------------------ 增量扫描

    @Test
    fun incrementalScanMarksMissingAndRevisitsRevive() = runBlocking {
        val a = newSong("a")
        val b = newSong("b")

        // 本轮扫描（scanStart=50）只见到 a：两者的 lastSeenAt 都是 0（< 50）→ 都被标记
        // 先模拟 a 被重新见到
        db.songDao().update(db.songDao().byUri("a")!!.copy(lastSeenAt = 100L))
        val marked = db.songDao().markMissing(scanStart = 50L, now = 999L)

        assertEquals("只有本轮没出现的才标记", 1, marked)
        assertEquals(listOf("a"), db.songDao().visible().map { it.uri })
        assertEquals(1, db.songDao().countMissing())
        assertEquals(999L, db.songDao().byUri("b")!!.missingSince)

        // 文件回来了：清软删标记 → 重新可见，收藏/歌单都没动过
        db.songDao().update(db.songDao().byUri("b")!!.copy(missingSince = 0L, lastSeenAt = 200L))
        assertEquals(2, db.songDao().visible().size)

        // 再扫一轮（scanStart=150）a 没出现 → a 被标记，b 保持可见
        assertEquals(1, db.songDao().markMissing(scanStart = 150L, now = 1_000L))
        assertEquals(listOf("b"), db.songDao().visible().map { it.uri })

        // 真删：只清软删行
        assertEquals(1, db.songDao().deleteMissing())
        assertEquals(1, db.songDao().all().size)
        assertTrue(db.songDao().byUri("b")!!.missingSince == 0L)
        assertNull(db.songDao().byUri("a"))
    }

    @Test
    fun countsByFolderIgnoresMissingSongs() = runBlocking {
        val folderId = newFolder()
        newSong("a", folderId, "primary:Music")
        newSong("b", folderId, "primary:Music")
        val gone = newSong("c", folderId, "primary:Music")
        db.songDao().update(db.songDao().byUri("c")!!.copy(missingSince = 123L))

        val counts = db.songDao().countsByFolder()
        assertEquals(1, counts.size)
        assertEquals(folderId, counts[0].folderId)
        assertEquals("软删的歌不计入目录歌曲数", 2, counts[0].songCount)
        assertEquals(gone, db.songDao().byUri("c")!!.id)
    }

    @Test
    fun localVisibleExcludesOnlineRowsButKeepsOnlineForLookup() = runBlocking {
        val local = newSong("content://media/local.flac", newFolder(), "primary:Music")
        val file = db.songDao().insert(
            SongEntity(uri = "file:///music/deep.mp3", source = "FILE", title = "深度扫描"),
        )
        val online = db.songDao().insert(
            SongEntity(uri = "lx:kw:1001", source = "ONLINE", title = "在线曲"),
        )
        // 软删与被排除的本地行同样不可见
        db.songDao().insert(
            SongEntity(uri = "content://media/gone.mp3", source = "FOLDER", title = "丢失", missingSince = 9L),
        )
        db.songDao().insert(
            SongEntity(uri = "content://media/excluded.mp3", source = "FOLDER", title = "移出", excluded = true),
        )

        assertEquals(
            "本地音乐快照只含本地可见文件，不能混入 ONLINE 行",
            setOf(local, file),
            db.songDao().localVisible().map { it.id }.toSet(),
        )
        assertEquals("所有可见行仍保留在线曲，供按主键查找", 3, db.songDao().visible().size)
        assertEquals(online, db.songDao().byUri("lx:kw:1001")!!.id)
    }

    // ------------------------------------------------------------------ 每曲状态与统计

    @Test
    fun stateMergesOnceAndStatsResetKeepsFavorite() = runBlocking {
        val songId = newSong("a")

        // 连续 ensure 不会插出第二行（历史 bug：只有 UPDATE 没有 INSERT）
        db.songStateDao().ensure(songId, 1L)
        db.songStateDao().ensure(songId, 2L)
        assertEquals(1, db.songStateDao().all().size)

        db.songStateDao().bump(songId, 10L)
        db.songStateDao().addPlayedMs(songId, 500L, 10L)
        db.songStateDao().setFavorite(songId, true, 10L)
        db.songStateDao().setLyricOffset(songId, -1500, 10L)
        db.songStateDao().setOverride(songId, "新标题", "新歌手", null, 10L)

        var row = db.songStateDao().bySongId(songId)!!
        assertEquals(1, row.playCount)
        assertEquals(500L, row.playedMs)
        assertTrue(row.favorite)
        assertEquals(-1500, row.lyricOffsetMs)

        var s = db.songStateDao().summary()
        assertEquals(1, s.listenedSongs)
        assertEquals(1L, s.totalPlays)
        assertEquals(500L, s.totalListenedMs)
        assertEquals(1, s.favorites)

        // 清空统计：次数/时长归零，收藏与标签编辑必须留着
        db.songStateDao().resetStats()
        row = db.songStateDao().bySongId(songId)!!
        assertEquals(0, row.playCount)
        assertEquals(0L, row.playedMs)
        assertTrue("收藏不能被清空统计带走", row.favorite)
        assertEquals("新标题", row.overrideTitle)

        s = db.songStateDao().summary()
        assertEquals(0, s.listenedSongs)
        assertEquals(0L, s.totalPlays)
        assertEquals(1, s.favorites)

        // 清标签覆盖：三列一起回 null，其它不动
        db.songStateDao().clearOverride(songId)
        row = db.songStateDao().bySongId(songId)!!
        assertNull(row.overrideTitle)
        assertNull(row.overrideArtist)
        assertNull(row.overrideAlbum)

        assertEquals(listOf(songId), db.songStateDao().favoriteIds())
    }

    /**
     * 收藏红心集合必须覆盖「不在本地内存曲库里」的在线曲，并排除已移出曲库 / 文件丢失的行。
     * 回归：「我的收藏」里每首红心都是空心、迷你条点不亮。
     */
    @Test
    fun favoriteStableKeysCoversOnlineSongsAndSkipsExcludedOrMissing() = runBlocking {
        val local = newSong("file:///local/1.mp3")
        val online = db.songDao().insert(
            SongEntity(uri = "lx:kw:s1", source = "ONLINE", title = "在线曲"),
        )
        val excluded = newSong("file:///local/2.mp3")
        val missing = db.songDao().insert(
            SongEntity(uri = "file:///local/3.mp3", source = "FOLDER", title = "丢了", missingSince = 9L),
        )
        val plain = newSong("file:///local/4.mp3")

        val dao = db.songStateDao()
        listOf(local, online, excluded, missing).forEach { id ->
            dao.ensure(id, 1L)
            dao.setFavorite(id, true, 1L)
        }
        // 没收藏的曲目即使有状态行也不该出现
        dao.ensure(plain, 1L)
        db.songDao().setExcluded(listOf(excluded), true)

        assertEquals(
            setOf("file:///local/1.mp3", "lx:kw:s1"),
            dao.favoriteStableKeys().toSet(),
        )
    }

    // ------------------------------------------------------------------ 队列与播放态

    @Test
    fun queueReplaceAllKeepsOrderAndPositionRoundTrips() = runBlocking {
        val ids = (1..3).map { newSong("u$it") }
        db.queueDao().replaceAll(ids.mapIndexed { i, id -> QueueSongEntity(position = i, songId = id) })
        assertEquals(ids, db.queueDao().songIds())

        // 整体重写：以新列表为准
        db.queueDao().replaceAll(listOf(QueueSongEntity(position = 0, songId = ids[2])))
        assertEquals(listOf(ids[2]), db.queueDao().songIds())

        db.playerStateDao().put(PlayerStateEntity(id = 1, currentSongId = ids[2], positionMs = 12_345L, shuffle = true, repeatMode = 2, updatedAt = 1L))
        db.playerStateDao().updatePosition(20_000L, 2L)

        val saved = db.playerStateDao().get()!!
        assertEquals(ids[2], saved.currentSongId)
        assertEquals("断点续播位置要写进去", 20_000L, saved.positionMs)
        assertTrue(saved.shuffle)
        assertEquals(2, saved.repeatMode)
    }

    // ------------------------------------------------------------------ 搜索历史

    @Test
    fun searchHistoryBumpsAndTrims() = runBlocking {
        db.searchHistoryDao().add("周杰伦", 1L)
        db.searchHistoryDao().add("陈奕迅", 2L)
        db.searchHistoryDao().add("周杰伦", 3L)

        assertEquals(listOf("周杰伦", "陈奕迅"), db.searchHistoryDao().recent(10))

        (1..15).forEach { db.searchHistoryDao().add("query$it", 100L + it) }
        db.searchHistoryDao().trim(keep = 10)
        assertEquals(10, db.searchHistoryDao().recent(100).size)
        assertEquals("query15", db.searchHistoryDao().recent(10).first())

        db.searchHistoryDao().clear()
        assertEquals(0, db.searchHistoryDao().recent(10).size)
    }

    // ------------------------------------------------------------ 在线音源与扫描对账

    /**
     * 在线音源曲目不在任何扫描结果里，`lastSeenAt` 恒为 0。
     *
     * 若 `markMissing` 不按来源过滤，每一轮扫描都会把它们标成「文件不见了」，
     * 随后 `deleteMissing()` 会连歌带收藏一起级联删掉 —— 这是本功能最贵的一次事故。
     */
    @Test
    fun scanReconciliationNeverTouchesOnlineSongs() = runBlocking {
        val online = db.songDao().insert(
            SongEntity(uri = "lx:kw:228908", source = "ONLINE", title = "晴天", lastSeenAt = 0L),
        )
        // 用户收藏了这首在线歌（外键挂在 songs.id 上）
        db.songStateDao().ensure(online, now = 1L)
        db.songStateDao().setFavorite(online, true, now = 1L)

        // 一轮完整的扫描落库：只见到本地那首（lastSeenAt 是**上一轮**的时间，本轮没再见到）
        val scanStart = 1_000L
        db.songDao().insert(SongEntity(uri = "content://media/1.mp3", source = "FILE", title = "1", lastSeenAt = 0L))
        db.songDao().markMissing(scanStart, now = 2_000L)

        val onlineRow = db.songDao().byUri("lx:kw:228908")!!
        assertEquals("在线曲目不能被标成软删", 0L, onlineRow.missingSince)
        assertEquals("在线曲目应当出现在曲库里", listOf(online), db.songDao().onlineVisible().map { it.id })
        assertTrue("收藏必须还挂在原主键上", db.songStateDao().favoriteOf(online) == true)

        // 本地行照常软删（既有语义没有被削弱）：missingSince 记的是「本轮判定时间」
        assertEquals(2_000L, db.songDao().byUri("content://media/1.mp3")!!.missingSince)

        // 清理软删行：只清掉本地那首，在线行与它的收藏必须原地不动
        assertEquals("只该清掉本地那首", 1, db.songDao().deleteMissing())
        assertNull("本地软删行已被清理", db.songDao().byUri("content://media/1.mp3"))
        assertNotNull("在线曲目不能被 deleteMissing 顺手清掉", db.songDao().byUri("lx:kw:228908"))
        assertTrue("收藏也还在", db.songStateDao().favoriteOf(online) == true)
    }

    // ------------------------------------------------------------ 重置曲库保留用户数据 & SQLite 999 参数分块

    @Test
    fun resetLibraryPreservesUserDataAndOnlineSongsAndReconnectsOnRescan() = runBlocking {
        val folderId = newFolder("primary:Music")
        val localFav = db.songDao().insert(
            SongEntity(
                uri = "content://media/fav.flac",
                source = "FOLDER",
                title = "夜曲",
                folderId = folderId,
                folderPath = "primary:Music",
                excluded = true,
            ),
        )
        val localInPlaylist = db.songDao().insert(
            SongEntity(
                uri = "content://media/pl.flac",
                source = "MEDIA_STORE",
                title = "晴天",
            ),
        )
        val localUnreferenced = db.songDao().insert(
            SongEntity(
                uri = "content://media/plain.mp3",
                source = "FILE",
                title = "路人曲",
            ),
        )

        db.songStateDao().ensure(localFav, 10L)
        db.songStateDao().setFavorite(localFav, true, 10L)
        db.songStateDao().bump(localFav, 20L)
        db.songStateDao().bump(localFav, 30L)
        db.songStateDao().setOverride(localFav, "夜曲（重制）", null, null, 30L)

        val pid = db.playlistDao().insert(PlaylistEntity(name = "常听", createdAt = 1L))
        db.playlistDao().insertSong(PlaylistSongEntity(pid, localInPlaylist, position = 0, addedAt = 1L))

        db.queueDao().replaceAll(listOf(QueueSongEntity(position = 0, songId = localUnreferenced)))
        db.playerStateDao().put(PlayerStateEntity(id = 1, currentSongId = localFav, positionMs = 9_000L))

        val maintenance = DataMaintenance(context, db)
        // 纯本地场景下重置后可见歌曲数为 0
        maintenance.resetLibrary()
        assertEquals("重置曲库后本地可见歌曲应归零", 0, db.songDao().countVisible())
        assertNull("无任何用户数据引用的本地行应直接物理删除", db.songDao().byUri("content://media/plain.mp3"))
        assertEquals(0, db.folderDao().all().size)
        assertEquals(0, db.queueDao().all().size)
        assertNull(db.playerStateDao().get())

        // 再放入一首在线歌曲并再次重置，确认 ONLINE 行完全不受影响
        val onlineId = db.songDao().insert(
            SongEntity(uri = "lx:kw:777", source = "ONLINE", title = "在线歌", lastSeenAt = 0L),
        )
        db.songStateDao().ensure(onlineId, 40L)
        db.songStateDao().setFavorite(onlineId, true, 40L)
        maintenance.resetLibrary()

        assertEquals("ONLINE 曲目必须保留可见", listOf(onlineId), db.songDao().visible().map { it.id })
        assertEquals(0, db.songDao().visible().count { it.source != "ONLINE" })

        val favState = db.songStateDao().bySongId(localFav)!!
        assertTrue("收藏标记必须保留", favState.favorite)
        assertEquals("播放次数必须保留", 2, favState.playCount)
        assertEquals("自定义标题覆盖必须保留", "夜曲（重制）", favState.overrideTitle)
        assertEquals("歌单曲目关联必须保留", listOf(localInPlaylist), db.playlistDao().songsOf(pid).map { it.songId })

        val hiddenRow = db.songDao().byUri("content://media/fav.flac")!!
        assertTrue("被引用的本地歌转为软隐藏", hiddenRow.missingSince > 0L)
        assertEquals("排除标记在整库重置时清除", false, hiddenRow.excluded)
        assertNull("目录外键已解绑", hiddenRow.folderId)

        // 模拟重新扫描到同一 URI：按原主键更新 missingSince = 0，收藏与播放次数自动接回
        db.songDao().update(hiddenRow.copy(missingSince = 0L, lastSeenAt = 500L))
        assertTrue(db.songDao().visible().any { it.id == localFav && it.uri == "content://media/fav.flac" })
        val reconnectedState = db.songStateDao().bySongId(localFav)!!
        assertTrue(reconnectedState.favorite)
        assertEquals(2, reconnectedState.playCount)
    }

    @Test
    fun byIdsAndSetExcludedSucceedWith1500Ids() = runBlocking {
        val rows = (1..1_500).map { i ->
            SongEntity(uri = "content://media/bulk/$i", source = "MEDIA_STORE", title = "Song $i")
        }
        val ids = db.songDao().insertAll(rows)
        assertEquals(1_500, ids.size)

        val fetched = db.songDao().byIds(ids)
        assertEquals("超过 999 参数上限时 byIds 必须分块取回全部 1500 行", 1_500, fetched.size)

        db.songDao().setExcluded(ids, true)
        assertEquals(1_500, db.songDao().countExcluded())
        assertEquals(0, db.songDao().byIds(ids).size)

        db.songDao().setExcluded(ids, false)
        assertEquals(0, db.songDao().countExcluded())
        assertEquals(1_500, db.songDao().byIds(ids).size)

        // 空列表边界也不应触发无效 SQL
        assertTrue(db.songDao().byIds(emptyList()).isEmpty())
        db.songDao().setExcluded(emptyList(), true)
        assertEquals(0, db.songDao().countExcluded())
    }
}
