package com.luckylearning.windtone.data

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.state.LibraryView
import com.luckylearning.windtone.ui.defaultSort
import com.luckylearning.windtone.ui.isAscending
import com.luckylearning.windtone.ui.labelRes
import com.luckylearning.windtone.ui.sortOptions
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 排序下沉到各视图（v1.1.4 需求 4）的存储层回归。
 *
 * ## 为什么要测
 *
 * 排序以前是**一个全局值**（`Prefs` 里只有一个 `sort` 键）。改成按视图各存一份之后，
 * 新键是 `sort_<视图名>`，旧键 `sort` 留着给老用户做兼容回落。
 *
 * 这套「新键 → 旧键 → 各视图默认值」的三级回落里，每一级错了都不会报错：
 *  - 键名拼错 → 永远读不到自己的选择，用户改完排序退出再进就变回去；
 *  - 少回落一级 → 老用户升级后排序全被打回默认；
 *  - 多回落一级（比如读一次旧键就清掉） → 另一个视图拿不到兼容值。
 *
 * ⚠️ 这里刻意用**字面量 `"sort"`** 而不是引用常量：兼容性依赖的正是磁盘上那个键名，
 * 常量改名时这条测试必须一起红 —— 那说明老用户的数据真的读不到了。
 */
@RunWith(RobolectricTestRunner::class)
class SortOrderPrefsTest {

    private lateinit var context: Context
    private lateinit var prefs: Prefs

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        rawPreferences().edit().clear().commit()
        prefs = Prefs(context)
    }

    @After
    fun tearDown() {
        rawPreferences().edit().clear().commit()
    }

    /** 五个视图各存各的：改「歌曲」的排序不能连带改「专辑」的 */
    @Test
    fun eachViewKeepsItsOwnOrder() {
        prefs.setSortOrder(LibraryView.SONGS.name, SortOrder.DURATION)

        assertEquals(
            SortOrder.DURATION,
            prefs.sortOrder(LibraryView.SONGS.name, LibraryView.SONGS.defaultSort),
        )
        // 没写过新键的视图拿到的是**它自己的**默认值，不是「上一个视图的选择」
        assertEquals(
            LibraryView.ALBUM.defaultSort,
            prefs.sortOrder(LibraryView.ALBUM.name, LibraryView.ALBUM.defaultSort),
        )
        assertEquals(SortOrder.ALBUM, LibraryView.ALBUM.defaultSort)
    }

    /** 老数据的全局键只在「本视图还没写过新键」时生效，且**读多少次都不会被清掉** */
    @Test
    fun legacyGlobalKeyIsHonouredUntilAViewWritesItsOwn() {
        rawPreferences().edit().putString("sort", SortOrder.ARTIST.name).commit()

        // 全新 Prefs：模拟升级后第一次启动
        val upgraded = Prefs(context)
        assertEquals(
            SortOrder.ARTIST,
            upgraded.sortOrder(LibraryView.SONGS.name, LibraryView.SONGS.defaultSort),
        )

        upgraded.setSortOrder(LibraryView.SONGS.name, SortOrder.DURATION)
        assertEquals(
            SortOrder.DURATION,
            upgraded.sortOrder(LibraryView.SONGS.name, LibraryView.SONGS.defaultSort),
        )
        // 另一个视图仍读得到旧键 —— 回落是「新键没写过就读它」，不是「读一次就消费掉」
        assertEquals(
            SortOrder.ARTIST,
            upgraded.sortOrder(LibraryView.FOLDER.name, LibraryView.FOLDER.defaultSort),
        )
    }

    /** 「恢复默认」= 删掉本视图的覆盖，回落链条重新生效（订单：新键 → 旧键 → 默认值） */
    @Test
    fun resetDropsTheOverlayAndFallsBackAgain() {
        rawPreferences().edit().putString("sort", SortOrder.ARTIST.name).commit()
        prefs.setSortOrder(LibraryView.SONGS.name, SortOrder.DURATION)

        prefs.resetSortOrder(LibraryView.SONGS.name)

        assertEquals(
            SortOrder.ARTIST,
            prefs.sortOrder(LibraryView.SONGS.name, LibraryView.SONGS.defaultSort),
        )

        // 旧键也没有时，才轮到各视图的默认值
        rawPreferences().edit().remove("sort").commit()
        assertEquals(
            SortOrder.TITLE,
            prefs.sortOrder(LibraryView.SONGS.name, LibraryView.SONGS.defaultSort),
        )
    }

    /** 存进去的名字认不出来（手改 / 从新版本降级）时回落到默认值，不能崩 */
    @Test
    fun unknownStoredValueFallsBackToDefault() {
        rawPreferences().edit().putString("sort_SONGS", "NOT_A_SORT_ORDER").commit()
        assertEquals(
            SortOrder.TITLE,
            prefs.sortOrder(LibraryView.SONGS.name, LibraryView.SONGS.defaultSort),
        )
    }

    /**
     * 每个视图的排序菜单都必须包含它自己的默认项。
     *
     * 否则「恢复默认」会选出一个菜单里根本列不出来的值 —— 车机上的排序键是按
     * `sortOptions` 依次轮换的，落到菜单外就等于那个按钮再也转不回来。
     */
    @Test
    fun everyViewOffersItsOwnDefault() {
        LibraryView.entries.forEach { view ->
            assertTrue(
                "${view.name} 的排序菜单里没有它自己的默认项 ${view.defaultSort}",
                view.sortOptions.contains(view.defaultSort),
            )
        }
    }

    /** 歌单视图必须能选「按歌单内顺序」—— 那是它唯一说得通的默认（用户自己拖出来的顺序） */
    @Test
    fun playlistViewDefaultsToItsOwnOrder() {
        assertEquals(SortOrder.PLAYLIST_ORDER, LibraryView.PLAYLIST.defaultSort)
        assertTrue(LibraryView.PLAYLIST.sortOptions.contains(SortOrder.PLAYLIST_ORDER))
    }

    /**
     * 同一个枚举在不同视图里叫不同名字：「按标题」在文件夹视图里其实是「按文件夹名」。
     *
     * i18n 之后文案来自 `res/values-zh`，这里断言的是**资源映射**（枚举 → 资源 id），
     * 与语言无关，也不依赖 Android 资源环境。
     */
    @Test
    fun labelFollowsTheView() {
        assertEquals(R.string.sort_folder_name, SortOrder.TITLE.labelRes(LibraryView.FOLDER))
        assertEquals(R.string.sort_album_name, SortOrder.ALBUM.labelRes(LibraryView.ALBUM))
        assertEquals(R.string.sort_artist_name, SortOrder.ARTIST.labelRes(LibraryView.ARTIST))
        // 视图不改变语义时用枚举自带的标签
        assertEquals(R.string.sort_title, SortOrder.TITLE.labelRes(LibraryView.SONGS))
        assertFalse(
            "文件夹视图的「按标题」不该还是「按标题」",
            SortOrder.TITLE.labelRes(LibraryView.FOLDER) == R.string.sort_title,
        )
    }

    /** 各视图的排序项本来就该不一样 —— 「专辑」视图列「按文件名」没有意义 */
    @Test
    fun viewSortOptionsAreTrimmedToWhatMakesSense() {
        assertFalse(LibraryView.ALBUM.sortOptions.contains(SortOrder.FILE_NAME))
        assertFalse(LibraryView.SONGS.sortOptions.contains(SortOrder.PLAYLIST_ORDER))
        assertTrue(LibraryView.FOLDER.sortOptions.contains(SortOrder.FOLDER_PATH))
        // 全集有 8 项，但没有任何一个视图需要全列出
        LibraryView.entries.forEach { view ->
            assertTrue("${view.name} 的排序项多得不合理", view.sortOptions.size <= 6)
        }
    }

    /** 本地歌曲排序必须覆盖时间 / 文件名 / 大小 / 歌手，大小按降序 */
    @Test
    fun songsViewOffersRequestedSortsAndSizeSortsLargestFirst() {
        val options = LibraryView.SONGS.sortOptions
        assertTrue(options.contains(SortOrder.DATE_ADDED))
        assertTrue(options.contains(SortOrder.FILE_NAME))
        assertTrue(options.contains(SortOrder.SIZE))
        assertTrue(options.contains(SortOrder.ARTIST))
        assertEquals(R.string.sort_size, SortOrder.SIZE.labelRes(LibraryView.SONGS))

        fun song(name: String, size: Long) = Song(
            id = name.hashCode().toLong(),
            uri = Uri.parse("file:///music/$name"),
            title = name,
            artist = "a",
            album = "b",
            sizeBytes = size,
            displayName = name,
        )
        val repo = MusicRepository(context, prefs)
        val sorted = repo.sort(
            listOf(song("small.mp3", 1_000), song("big.flac", 9_000), song("mid.mp3", 5_000)),
            SortOrder.SIZE,
        )
        assertEquals(listOf("big.flac", "mid.mp3", "small.mp3"), sorted.map { it.displayName })
    }

    // ------------------------------------------------------------ v1.3.76 升 / 降序切换

    /** 天然方向：文本类升序，时长 / 添加时间 / 大小降序（切换以它为基准） */
    @Test
    fun naturalDirectionMatchesEachSortKind() {
        assertTrue(SortOrder.TITLE.naturalAscending)
        assertTrue(SortOrder.ARTIST.naturalAscending)
        assertTrue(SortOrder.FILE_NAME.naturalAscending)
        assertFalse(SortOrder.DATE_ADDED.naturalAscending)
        assertFalse(SortOrder.DURATION.naturalAscending)
        assertFalse(SortOrder.SIZE.naturalAscending)
    }

    /**
     * 实际方向 = 天然方向 xor 反转位。UI 文案与排序结果都从这里取，
     * 两条路径必须一致，否则会出现「写着升序、排出来是降序」。
     */
    @Test
    fun effectiveDirectionIsNaturalXorReversed() {
        assertTrue(SortOrder.TITLE.isAscending(false))
        assertFalse(SortOrder.TITLE.isAscending(true))
        assertFalse(SortOrder.DATE_ADDED.isAscending(false))
        assertTrue(SortOrder.DATE_ADDED.isAscending(true))
    }

    /** 反转位确实把按标题、按添加时间都掉个头 */
    @Test
    fun reversedFlipsBothTextAndTimeSorts() {
        fun song(name: String, added: Long) = Song(
            id = name.hashCode().toLong(),
            uri = Uri.parse("file:///music/$name"),
            title = name,
            artist = "a",
            album = "b",
            dateAdded = added,
            sizeBytes = 1_000L,
            displayName = name,
        )
        val songs = listOf(
            song("c.mp3", 300L),
            song("a.mp3", 100L),
            song("b.mp3", 200L),
        )
        val repo = MusicRepository(context, prefs)
        assertEquals(
            listOf("a.mp3", "b.mp3", "c.mp3"),
            repo.sort(songs, SortOrder.TITLE, reversed = false).map { it.displayName },
        )
        assertEquals(
            listOf("c.mp3", "b.mp3", "a.mp3"),
            repo.sort(songs, SortOrder.TITLE, reversed = true).map { it.displayName },
        )
        assertEquals(
            listOf("c.mp3", "b.mp3", "a.mp3"),
            repo.sort(songs, SortOrder.DATE_ADDED, reversed = false).map { it.displayName },
        )
        assertEquals(
            listOf("a.mp3", "b.mp3", "c.mp3"),
            repo.sort(songs, SortOrder.DATE_ADDED, reversed = true).map { it.displayName },
        )
    }

    /** 歌单内顺序是用户亲手拖出来的，反转位对它无效（UI 也因此不显示切换项） */
    @Test
    fun playlistOrderIgnoresReversed() {
        fun song(name: String) = Song(
            id = name.hashCode().toLong(),
            uri = Uri.parse("file:///music/$name"),
            title = name,
            artist = "a",
            album = "b",
            displayName = name,
        )
        val songs = listOf(song("z"), song("a"), song("m"))
        val repo = MusicRepository(context, prefs)
        assertEquals(
            listOf("z", "a", "m"),
            repo.sort(songs, SortOrder.PLAYLIST_ORDER, reversed = true).map { it.displayName },
        )
    }

    /** 反转位落盘后重新构造 Prefs 仍读得到（切换方向跨重启保留） */
    @Test
    fun sortReversedPersistsAcrossPrefsInstances() {
        assertFalse(Prefs(context).sortReversed)
        prefs.sortReversed = true
        assertTrue(Prefs(context).sortReversed)
        prefs.sortReversed = false
        assertFalse(Prefs(context).sortReversed)
    }

    private fun rawPreferences() =
        context.getSharedPreferences("music_player_prefs", Context.MODE_PRIVATE)
}
