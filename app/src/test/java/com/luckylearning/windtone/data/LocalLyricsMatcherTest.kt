package com.luckylearning.windtone.data

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** 本地扫描歌曲在线匹配歌词后的 `.lrc` 落盘规则。 */
@RunWith(RobolectricTestRunner::class)
class LocalLyricsMatcherTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val ctx: Context = ApplicationProvider.getApplicationContext()

    private fun song(path: String?, name: String = "晴天.mp3"): Song {
        val file = path?.let { File(it) }
        return Song(
            id = 1L,
            uri = if (file != null) Uri.fromFile(file) else Uri.parse("content://media/external/audio/media/1"),
            title = "晴天",
            artist = "周杰伦",
            album = "叶惠美",
            displayName = name,
            path = path,
            source = if (file != null) SongSource.FILE else SongSource.MEDIA_STORE,
        )
    }

    @Test
    fun `歌词旁车与音频同名`() {
        assertEquals("晴天.lrc", LocalLyricsMatcher.sidecarName("晴天.mp3"))
        assertEquals("a.b.lrc", LocalLyricsMatcher.sidecarName("a.b.flac"))
        assertEquals("晴天.lrc", LocalLyricsMatcher.sidecarName("晴天"))
    }

    @Test
    fun `SAF 父文档 ID 取音频所在目录`() {
        assertEquals(
            "primary:Music/周杰伦",
            LocalLyricsMatcher.parentDocIdOf("primary:Music/周杰伦/晴天.mp3"),
        )
        assertNull(LocalLyricsMatcher.parentDocIdOf("primary:Music"))
        assertNull(LocalLyricsMatcher.parentDocIdOf("opaque-doc-id"))
    }

    @Test
    fun `本地歌曲命中歌词后写出同目录同名 lrc`() = runBlocking {
        val audio = temp.newFile("晴天.mp3")
        val song = song(audio.absolutePath)
        LyricsOverrideStore.put(ctx, song.stableKey, "[00:01.00]故事的小黄花\n")

        val result = LocalLyricsMatcher.matchAndSave(ctx, song)

        assertTrue(result is LocalLyricsMatcher.Result.FileSaved)
        val lrc = File(temp.root, "晴天.lrc")
        assertTrue(lrc.isFile)
        assertEquals(Uri.fromFile(lrc), (result as LocalLyricsMatcher.Result.FileSaved).lrcUri)
        val text = lrc.readText(Charsets.UTF_8)
        assertTrue(text.contains("[00:01.00]故事的小黄花"))
    }

    @Test
    fun `写不了同目录文件时退回应用内歌词`() = runBlocking {
        val missing = File(temp.root, "not-a-dir/sub/晴天.mp3").absolutePath
        val song = song(missing)
        LyricsOverrideStore.put(ctx, song.stableKey, "[00:01.00]故事的小黄花\n")

        val result = LocalLyricsMatcher.matchAndSave(ctx, song)

        assertEquals(LocalLyricsMatcher.Result.InAppSaved, result)
    }
}
