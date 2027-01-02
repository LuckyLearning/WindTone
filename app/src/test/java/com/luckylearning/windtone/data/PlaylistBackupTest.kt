package com.luckylearning.windtone.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.data.db.MusicDb
import com.luckylearning.windtone.data.db.PlaylistEntity
import com.luckylearning.windtone.data.db.SongEntity
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class PlaylistBackupTest {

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

    @Test
    fun deleteAndExportRejectPathTraversalOutsidePlaylistCovers() = runBlocking {
        val outsideDir = File(context.filesDir, "important").apply { mkdirs() }
        val secretFile = File(outsideDir, "keep.txt").apply { writeText("do-not-touch") }
        val coversDir = File(context.filesDir, "playlist_covers").apply { mkdirs() }
        val traversalPath = File(coversDir, "../important/keep.txt").path

        assertNull(PlaylistBackup.resolveSafeCoverFile(traversalPath, context))
        PlaylistBackup.deleteCoverFile(traversalPath, context)
        assertTrue("路径穿越不能删掉 playlist_covers 之外的文件", secretFile.exists())

        db.playlistDao().insert(
            PlaylistEntity(
                name = "测试歌单",
                createdAt = 1L,
                coverUri = traversalPath,
            ),
        )
        val exported = JSONObject(PlaylistBackup.exportJson(context))
        val first = exported.getJSONArray("playlists").getJSONObject(0)
        assertFalse("路径穿越封面不能在导出时被读取外泄", first.has("coverBase64"))

        // 合法封面文件可以被正常删除
        val validPath = PlaylistBackup.importCoverImage(context, byteArrayOf(1, 2, 3, 4).inputStream())!!
        assertTrue(File(validPath).exists())
        PlaylistBackup.deleteCoverFile(validPath, context)
        assertFalse(File(validPath).exists())
        secretFile.delete()
        Unit
    }

    @Test
    fun importSkipsOversizedBase64BeforeDecodeAndImportsSongsInTransaction() = runBlocking {
        db.songDao().insert(SongEntity(uri = "content://media/1", source = "MEDIA_STORE", title = "晴天", artist = "周杰伦"))
        val oversizedB64 = "A".repeat(PlaylistBackup.MAX_COVER_B64_CHARS + 32)
        val raw = JSONObject()
            .put("format", "windtone-playlists")
            .put("version", 1)
            .put(
                "playlists",
                JSONArray().put(
                    JSONObject()
                        .put("name", "导入列表")
                        .put("coverBase64", oversizedB64)
                        .put(
                            "songs",
                            JSONArray().put(JSONObject().put("uri", "content://media/1").put("title", "晴天")),
                        ),
                ),
            )
            .toString()

        val res = PlaylistBackup.importJson(context, raw)
        assertEquals(1, res.playlists)
        assertEquals(1, res.songs)
        val imported = db.playlistDao().all().single()
        assertEquals("", imported.coverUri)
    }

    @Test
    fun coverCopyRejectsOversizedInputAndLeavesNoOrphanFile() {
        val coversDir = File(context.filesDir, "playlist_covers").apply { mkdirs() }
        coversDir.listFiles()?.forEach { it.delete() }

        // 超限：必须失败，且不能在私有目录留下写了一半的文件
        val tooBig = PlaylistBackup.importCoverImage(context, ByteArray(64) { 1 }.inputStream(), maxBytes = 16)
        assertNull("超过上限的封面必须拒绝", tooBig)
        assertEquals("失败后不得留下孤儿文件", 0, coversDir.listFiles()?.size ?: 0)

        // 流中途抛异常：同样要清理半截文件
        val failing = object : java.io.InputStream() {
            private var served = 0
            override fun read(): Int {
                if (served >= 8) throw java.io.IOException("boom")
                served++
                return 1
            }
        }
        assertNull(PlaylistBackup.importCoverImage(context, failing, maxBytes = 64))
        assertEquals("写入异常后不得留下孤儿文件", 0, coversDir.listFiles()?.size ?: 0)
    }
}
