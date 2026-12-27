package com.luckylearning.windtone.playback

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.data.SongIndex
import com.luckylearning.windtone.data.db.MusicDb
import com.luckylearning.windtone.data.db.SongEntity
import com.luckylearning.windtone.data.model.SongSource
import kotlinx.coroutines.runBlocking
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

/**
 * 车机重启后在线歌单变回本地音乐的修复契约（v1.3.104）。
 *
 * 根因：队列落盘只认内存 `SongIndex.idOf(mediaId)`，而索引只由本地曲库刷新与
 * UI `playQueue` 填充；车机浏览树 / 开机恢复路径的在线曲未进索引，于是
 * `queue_songs` 与 `player_state.currentSongId` 被写成空，重启后只能兜底播本地曲库第一首。
 */
@RunWith(RobolectricTestRunner::class)
class OnlineQueueRestoreTest {

    private lateinit var context: Context
    private lateinit var db: MusicDb

    private fun source(relative: String): String =
        listOf(File(relative), File("app/$relative")).firstOrNull { it.isFile }
            ?.readText()
            ?: error("找不到 $relative（当前目录 ${File(".").absolutePath}）")

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MusicDb::class.java)
            .allowMainThreadQueries()
            .build()
        MusicDb.testOverride = db
    }

    @After
    fun tearDown() {
        MusicDb.testOverride = null
        db.close()
    }

    @Test
    fun `按稳定键批量回查在线曲主键与来源并可补进内存索引`() = runBlocking {
        val ids = db.songDao().insertAll(
            listOf(
                SongEntity(uri = "content://local/1", source = "MEDIA_STORE", title = "本地歌"),
                SongEntity(uri = "lx:kw:100", source = SongSource.ONLINE.name, title = "在线歌"),
            ),
        )
        val found = PlaybackStore(db).findByMediaIds(
            listOf("lx:kw:100", "content://local/1", "lx:kw:missing"),
        )
        assertEquals(ids[1], found["lx:kw:100"]?.id)
        assertEquals(SongSource.ONLINE, found["lx:kw:100"]?.source)
        assertEquals(ids[0], found["content://local/1"]?.id)
        assertEquals(SongSource.MEDIA_STORE, found["content://local/1"]?.source)
        assertNull(found["lx:kw:missing"])

        val index = SongIndex()
        assertNull(index.idOf("lx:kw:100"))
        found.forEach { (mid, ref) -> index.remember(mid, ref.id, ref.source) }
        assertEquals(ids[1], index.idOf("lx:kw:100"))
        assertEquals(SongSource.ONLINE, index.sourceOf(ids[1]))
    }

    @Test
    fun `源码契约 _ 队列落盘与播放态都回表补索引，恢复时回填索引`() {
        val queue = source("src/main/java/com/luckylearning/windtone/playback/PlaybackEngineQueue.kt")
        assertTrue(
            "saveQueue / savePlayerState 必须通过 idResolverFor 解析 mediaId",
            queue.contains("val idOf = idResolverFor(mediaIds + listOfNotNull(currentMediaId))") &&
                queue.contains("val idOf = idResolverFor(listOfNotNull(stateSnapshot.currentMediaId))"),
        )
        assertTrue(
            "内存索引未命中时按 stableKey 回表并写回 SongIndex",
            queue.contains("store.findByMediaIds(missing)") &&
                queue.contains("index.remember(mid, ref.id, ref.source)"),
        )
        assertTrue(
            "落盘播放态与队列行都用回表后的解析器",
            queue.contains("val state = stateSnapshot.toEntity(idOf)") &&
                queue.contains("idOf(mid)?.let { QueueSongEntity(position = i, songId = it) }"),
        )
        val engine = source("src/main/java/com/luckylearning/windtone/playback/PlaybackEngine.kt")
        assertTrue(
            "断点续播恢复出的曲目（含在线曲）要补进 SongIndex",
            engine.contains("index.remember(plan.songs)"),
        )
    }

    @Test
    fun `源码契约 _ MediaController 读取全部在主线程，IO 块只做回表与落盘`() {
        val queue = source("src/main/java/com/luckylearning/windtone/playback/PlaybackEngineQueue.kt")
        val ioBodies = Regex("withContext\\(Dispatchers\\.IO\\)\\s*\\{").findAll(queue).map { m ->
            var depth = 0
            var end = m.range.last
            for (i in m.range.last until queue.length) {
                when (queue[i]) {
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) { end = i; break }
                    }
                }
            }
            queue.substring(m.range.last, end + 1)
        }.toList()
        assertTrue("应能定位到 saveQueue / savePlayerState 的 IO 块", ioBodies.size >= 2)
        val forbidden = listOf(
            "c.currentMediaItem", "c.currentPosition", "c.shuffleModeEnabled",
            "c.repeatMode", "c.mediaItemCount", "c.getMediaItemAt", "controller.",
        )
        ioBodies.forEachIndexed { idx, body ->
            forbidden.forEach { call ->
                assertFalse("第 $idx 个 IO 块不得调用 $call（MediaController 要求主线程）", body.contains(call))
            }
        }
        assertTrue(
            "播放态原始值必须在主线程先抓快照",
            queue.contains("val stateSnapshot = playerStateSnapshot(c)"),
        )
    }

    @Test
    fun `播放态快照组装实体时按解析器回填当前曲主键`() {
        val snapshot = PlayerStateSnapshot(
            currentMediaId = "lx:kw:100",
            positionMs = 12_345L,
            shuffle = true,
            repeatMode = 2,
        )
        val entity = snapshot.toEntity { if (it == "lx:kw:100") 42L else null }
        assertEquals(42L, entity.currentSongId)
        assertEquals(12_345L, entity.positionMs)
        assertTrue(entity.shuffle)
        assertEquals(2, entity.repeatMode)
        assertEquals(1, entity.id)
        assertNull(snapshot.copy(currentMediaId = null).toEntity { 42L }.currentSongId)
    }

    @Test
    fun `源码契约 _ 沉浸态隐藏收藏与不喜欢按钮但保留歌名行`() {
        val screen = source("src/main/java/com/luckylearning/windtone/ui/PlayerScreen.kt")
        assertTrue("沉浸态仍保留歌名行", screen.contains("if (layoutSpec.nowRowAlways || immersive) Row("))
        assertEquals(
            "手机与车机两个分支的按钮块都必须受 !immersive 约束",
            2,
            Regex("if \\(!immersive && song != null\\)").findAll(screen).count(),
        )
        assertFalse("不能再无条件在歌名行显示两颗按钮", screen.contains("                    if (song != null) {"))
    }
}
