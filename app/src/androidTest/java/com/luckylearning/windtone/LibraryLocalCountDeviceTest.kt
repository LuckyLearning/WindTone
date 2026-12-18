package com.luckylearning.windtone

import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.luckylearning.windtone.data.ScanScope
import com.luckylearning.windtone.data.db.FolderEntity
import com.luckylearning.windtone.data.db.SongEntity
import com.luckylearning.windtone.state.LibraryView
import com.luckylearning.windtone.ui.library.LibrarySession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 模拟器端回归：下载歌单后本地音乐计数不能把在线歌单里的 ONLINE 行算进来。
 *
 * 真机截图的失真场景：本地目录实际只有 169 首，但浏览过一张数百首的在线歌单后，
 * 本地音乐顶栏显示 739 首，文件夹视图里的 `local` 仍只有 169 首。这里用真实 Room
 * 还原 169 本地 + 570 在线，验证：
 *  - 本地内存曲库与文件夹分组都是 169；
 *  - `ONLINE` 行仍留在 songs 表；
 *  - 在线收藏仍能通过主键回表进入「我的收藏」。
 */
@RunWith(AndroidJUnit4::class)
class LibraryLocalCountDeviceTest {

    private companion object {
        const val TAG = "LibraryLocalCountDeviceTest"
    }

    @Test
    fun localLibraryCountMatchesFilesAndOnlineFavoritesStayReadable() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<MusicApp>()
        val db = app.container.db
        val prefs = app.container.prefs
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val session = LibrarySession(app)
        try {
            withContext(Dispatchers.IO) { db.clearAllTables() }
            // 停在已主动选择范围的状态但不扫描，只验证缓存装载与在线行隔离
            prefs.scanScope = ScanScope.UNSET
            prefs.scanScopeChosen = true
            prefs.libraryView = LibraryView.FOLDER.name
            withContext(Dispatchers.IO) {
                val folderId = db.folderDao().insert(
                    FolderEntity(
                        treeUri = "content://tree/primary%3Alocal",
                        docId = "primary:local",
                        name = "local",
                        fullPath = "local",
                        sort = 0,
                        addedAt = 1L,
                    ),
                )
                db.songDao().insertAll(
                    (1..169).map { i ->
                        SongEntity(
                            uri = "content://media/local/$i.flac",
                            source = "FOLDER",
                            title = "本地 $i",
                            folderId = folderId,
                            folderPath = "local",
                        )
                    },
                )
                // 模拟浏览 / 下载歌单时 OnlineLibrary.upsert 落下的 570 首在线行
                val onlineIds = db.songDao().insertAll(
                    (1..570).map { i ->
                        SongEntity(
                            uri = "lx:kw:$i",
                            source = "ONLINE",
                            title = "在线 $i",
                            lastSeenAt = 0L,
                        )
                    },
                )
                db.songStateDao().ensure(onlineIds.first(), 1L)
                db.songStateDao().setFavorite(onlineIds.first(), true, 1L)
            }

            session.attachScope(scope)
            session.core.reloadAll()

            val loaded = withTimeout(20_000L) {
                session.library.first { it.libraryLoaded && it.songs.size == 169 }
            }
            Log.i(
                TAG,
                "loaded songs=${loaded.songs.size} online=${loaded.songs.count { it.isOnline }} " +
                    "view=${loaded.view} groups=${loaded.groups.size} playlistsLoaded=${loaded.playlistsLoaded}",
            )
            val lib = withTimeout(10_000L) {
                session.library.first { it.groups.isNotEmpty() }
            }
            Log.i(TAG, "groups=${lib.groups.map { "${it.key}:${it.title}:${it.count}" }}")
            assertEquals("本地音乐总数必须等于实际本地文件数", 169, lib.songs.size)
            assertFalse("本地内存曲库不能包含 ONLINE 行", lib.songs.any { it.isOnline })
            val folder = lib.groups.single { it.key == "local" }
            assertEquals("local", folder.title)
            assertEquals("文件夹分组计数必须与本地总数一致", 169, folder.count)

            val withFavorites = withTimeout(20_000L) {
                session.library.first { it.playlistsLoaded && it.extraFavorites.any { song -> song.isOnline } }
            }
            Log.i(TAG, "favorites=${withFavorites.extraFavorites.map { "${it.stableKey}:${it.isOnline}" }}")
            val favorite = withFavorites.extraFavorites.single()
            assertEquals("lx:kw:1", favorite.stableKey)
            assertTrue("在线收藏应能按主键回表读出", favorite.isOnline)

            val visibleRows = withContext(Dispatchers.IO) { db.songDao().visible().size }
            assertEquals("ONLINE 行必须继续保留在数据库里", 739, visibleRows)
        } finally {
            session.close()
            scope.cancel()
            withContext(Dispatchers.IO) { runCatching { db.clearAllTables() } }
        }
    }
}
