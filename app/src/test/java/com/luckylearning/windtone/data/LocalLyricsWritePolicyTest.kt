package com.luckylearning.windtone.data

import android.net.Uri
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.SongSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LocalLyricsWritePolicyTest {

    private fun song(source: SongSource, path: String? = "/storage/emulated/0/Music/a.mp3") = Song(
        id = 1L,
        uri = Uri.parse("content://media/1"),
        title = "晴天",
        artist = "周杰伦",
        album = null,
        displayName = "晴天.mp3",
        path = path,
        source = source,
    )

    @Test
    fun mediaStoreOnAndroid12WithoutAllFilesNeedsGrant() {
        assertEquals(
            LocalLyricsWritePolicy.SidecarWrite.NEED_ALL_FILES,
            LocalLyricsWritePolicy.decide(
                song(SongSource.MEDIA_STORE, path = null),
                sdkInt = 31,
                allFilesAccess = false,
                writeStorageGranted = true,
                safWriteGranted = false,
            ),
        )
        assertTrue(LocalLyricsWritePolicy.needsAllFilesPrompt(listOf(song(SongSource.MEDIA_STORE)), 31, false))
        assertFalse(LocalLyricsWritePolicy.needsAllFilesPrompt(listOf(song(SongSource.MEDIA_STORE)), 31, true))
    }

    @Test
    fun mediaStoreWithAllFilesCanWrite() {
        assertEquals(
            LocalLyricsWritePolicy.SidecarWrite.ALLOWED,
            LocalLyricsWritePolicy.decide(
                song(SongSource.MEDIA_STORE),
                sdkInt = 31,
                allFilesAccess = true,
                writeStorageGranted = true,
                safWriteGranted = false,
            ),
        )
    }

    @Test
    fun legacyAndroidNeedsWriteStorage() {
        assertEquals(
            LocalLyricsWritePolicy.SidecarWrite.NEED_WRITE_STORAGE,
            LocalLyricsWritePolicy.decide(
                song(SongSource.FILE),
                sdkInt = 28,
                allFilesAccess = false,
                writeStorageGranted = false,
                safWriteGranted = false,
            ),
        )
        assertTrue(LocalLyricsWritePolicy.needsWriteStoragePrompt(28, false))
        assertFalse(LocalLyricsWritePolicy.needsWriteStoragePrompt(31, false))
    }

    @Test
    fun safFolderNeedsWriteGrant() {
        assertEquals(
            LocalLyricsWritePolicy.SidecarWrite.NEED_SAF_WRITE,
            LocalLyricsWritePolicy.decide(
                song(SongSource.FOLDER, path = null),
                sdkInt = 31,
                allFilesAccess = false,
                writeStorageGranted = true,
                safWriteGranted = false,
            ),
        )
    }
}
