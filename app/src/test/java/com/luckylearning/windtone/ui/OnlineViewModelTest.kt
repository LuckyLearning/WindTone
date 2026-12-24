package com.luckylearning.windtone.ui

import android.app.Application
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.data.online.HomeOnlineDiscovery
import com.luckylearning.windtone.data.online.OnlineBoards
import com.luckylearning.windtone.data.online.OnlineDiscoverCache
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.diag.HomeLoadTrace
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * 首页在线发现加载编排（缓存优先 / 后台刷新 / 去重 / 分模块失败隔离 / 局部重试）。
 *
 * 用 Robolectric 提供主线程 Looper，通过 [HomeOnlineDiscovery.gateway] 注入可控的假接口，
 * 不访问真实网络。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OnlineViewModelTest {

    private val app: Application = ApplicationProvider.getApplicationContext()

    private val cacheFile: File
        get() = File(app.filesDir, "home_online_discover.json")

    @Before
    fun setUp() {
        cacheFile.delete()
        File(app.filesDir, "home_online_discover.json.tmp").delete()
        HomeOnlineDiscovery.resetGatewayForTest()
        OnlineDiscoverCache.clearForTest()
        HomeLoadTrace.resetForTest()
    }

    @After
    fun tearDown() {
        cacheFile.delete()
        HomeOnlineDiscovery.resetGatewayForTest()
        OnlineDiscoverCache.clearForTest()
    }

    private fun pumpUntil(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("条件在 ${timeoutMs}ms 内未满足", condition())
    }

    @Test
    fun cachedContentShowsBeforeSlowNetworkAndRefreshIsDeduplicated() {
        val cachedSheet = OnlineSonglists.Sheet(source = "kw", id = "c1", name = "缓存歌单")
        val boards = HomeOnlineDiscovery.fallbackBoards()
        val cachedTrack = OnlineTrack(sourceId = "kw", songId = "t0", title = "缓存曲目", artist = "歌手")
        HomeOnlineDiscovery.save(
            app,
            HomeOnlineDiscovery.Snapshot(
                sheets = listOf(cachedSheet),
                boards = listOf(HomeOnlineDiscovery.BoardPreview(boards[0], listOf(cachedTrack))),
            ),
            savedAtMs = 1_000L, // 很旧，触发后台刷新
        )

        val gate = CompletableDeferred<Unit>()
        // 各模块在 IO 线程并发执行，计数必须线程安全
        val sheetCalls = AtomicInteger(0)
        val boardCalls = AtomicInteger(0)
        HomeOnlineDiscovery.gateway = object : HomeOnlineDiscovery.Gateway {
            override suspend fun loadSheets(source: String): List<OnlineSonglists.Sheet> {
                sheetCalls.incrementAndGet()
                gate.await()
                return listOf(OnlineSonglists.Sheet(source = "kw", id = "n1", name = "新歌单"))
            }

            override suspend fun loadBoard(board: OnlineBoards.Board): List<OnlineTrack> {
                boardCalls.incrementAndGet()
                gate.await()
                return listOf(
                    OnlineTrack(
                        sourceId = board.source,
                        songId = "t-${board.id}",
                        title = "新曲目-${board.name}",
                        artist = "歌手",
                    ),
                )
            }
        }

        val vm = OnlineViewModel(app, SavedStateHandle())
        pumpUntil { vm.homeOnline.cacheReady }

        // 缓存先上屏，网络还没发
        assertEquals(listOf(cachedSheet), vm.homeOnline.sheets)
        assertEquals(1, vm.homeOnline.boards.size)
        assertEquals(0, sheetCalls.get())
        assertEquals(0, boardCalls.get())

        // 连续多次进入首页只发起一轮刷新
        vm.loadHomeOnline()
        vm.loadHomeOnline()
        vm.loadHomeOnline()
        pumpUntil { sheetCalls.get() == 1 && boardCalls.get() == 2 }

        // 刷新进行中仍展示旧缓存，不退回骨架；重复调用不重复请求
        assertEquals(listOf(cachedSheet), vm.homeOnline.sheets)
        assertEquals(1, vm.homeOnline.boards.size)
        assertTrue(vm.homeOnline.sheetsState.loading)
        vm.loadHomeOnline()
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(60)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, sheetCalls.get())
        assertEquals(2, boardCalls.get())

        // 网络返回后各模块平滑更新，并回写缓存
        gate.complete(Unit)
        pumpUntil {
            vm.homeOnline.sheets.any { it.id == "n1" } &&
                vm.homeOnline.boards.size == 2 &&
                vm.homeOnline.boards.all { it.tracks.firstOrNull()?.title?.startsWith("新曲目") == true } &&
                !vm.homeOnline.loading
        }
        assertFalse(vm.homeOnline.sheetsState.failed)
        // 磁盘写回由 IO 线程异步完成（Windows 上偶发文件占用会让单次写失败重试），给足等待窗口
        pumpUntil(timeoutMs = 15_000L) {
            HomeOnlineDiscovery.cachedWithTime(app)?.snapshot?.sheets?.any { it.id == "n1" } == true
        }
    }

    @Test
    fun oneBoardFailureDoesNotHideOtherModulesAndRetryIsScoped() {
        val failingBoardName = AtomicReference<String?>("飙升榜")
        val boardCalls = ConcurrentHashMap<String, AtomicInteger>()
        val sheetCalls = AtomicInteger(0)
        HomeOnlineDiscovery.gateway = object : HomeOnlineDiscovery.Gateway {
            override suspend fun loadSheets(source: String): List<OnlineSonglists.Sheet> {
                sheetCalls.incrementAndGet()
                return listOf(OnlineSonglists.Sheet(source = "kw", id = "s1", name = "真实歌单"))
            }

            override suspend fun loadBoard(board: OnlineBoards.Board): List<OnlineTrack> {
                boardCalls.getOrPut(board.name) { AtomicInteger(0) }.incrementAndGet()
                if (board.name == failingBoardName.get()) throw java.io.IOException("board down")
                return listOf(
                    OnlineTrack(
                        sourceId = board.source,
                        songId = "t-${board.id}",
                        title = "曲目-${board.name}",
                        artist = "歌手",
                    ),
                )
            }
        }

        val vm = OnlineViewModel(app, SavedStateHandle())
        pumpUntil { vm.homeOnline.cacheReady }
        vm.loadHomeOnline()

        val boards = HomeOnlineDiscovery.fallbackBoards()
        val failedBoard = boards.first { it.name == "飙升榜" }
        val okBoard = boards.first { it.name == "热歌榜" }
        pumpUntil {
            sheetCalls.get() >= 1 &&
                vm.homeOnline.sheets.isNotEmpty() &&
                vm.homeOnline.previewOf(okBoard) != null &&
                !vm.homeOnline.boardState(okBoard).loading &&
                !vm.homeOnline.boardState(failedBoard).loading
        }

        assertEquals(listOf("真实歌单"), vm.homeOnline.sheets.map { it.name })
        assertTrue(vm.homeOnline.boardState(failedBoard).failed)
        assertNull(vm.homeOnline.previewOf(failedBoard))
        assertNotNull(vm.homeOnline.previewOf(okBoard))
        assertEquals(1, boardCalls["飙升榜"]?.get())
        assertEquals(1, boardCalls["热歌榜"]?.get())
        assertEquals(1, sheetCalls.get())

        // 修复后只重试失败的榜单，不影响歌单与另一个榜单
        failingBoardName.set(null)
        vm.retryHomeBoard(failedBoard)
        pumpUntil {
            vm.homeOnline.previewOf(failedBoard) != null &&
                !vm.homeOnline.boardState(failedBoard).failed &&
                !vm.homeOnline.boardState(failedBoard).loading
        }
        assertNotNull(vm.homeOnline.previewOf(okBoard))
        assertEquals(2, boardCalls["飙升榜"]?.get())
        assertEquals(1, boardCalls["热歌榜"]?.get())
        assertEquals(1, sheetCalls.get())
    }

    @Test
    fun freshCompleteCacheSkipsNetworkOnRepeatedHomeEntry() {
        val boards = HomeOnlineDiscovery.fallbackBoards()
        val sheet = OnlineSonglists.Sheet(source = "kw", id = "s1", name = "新鲜歌单")
        val previews = boards.map { board ->
            HomeOnlineDiscovery.BoardPreview(
                board,
                listOf(OnlineTrack(board.source, "t-${board.id}", "曲目", "歌手")),
            )
        }
        HomeOnlineDiscovery.save(
            app,
            HomeOnlineDiscovery.Snapshot(sheets = listOf(sheet), boards = previews),
            savedAtMs = System.currentTimeMillis(),
        )
        val calls = AtomicInteger(0)
        HomeOnlineDiscovery.gateway = object : HomeOnlineDiscovery.Gateway {
            override suspend fun loadSheets(source: String): List<OnlineSonglists.Sheet> {
                calls.incrementAndGet()
                return listOf(sheet)
            }

            override suspend fun loadBoard(board: OnlineBoards.Board): List<OnlineTrack> {
                calls.incrementAndGet()
                return listOf(OnlineTrack(board.source, "t-${board.id}", "曲目", "歌手"))
            }
        }

        val vm = OnlineViewModel(app, SavedStateHandle())
        pumpUntil { vm.homeOnline.cacheReady }
        vm.loadHomeOnline()
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(80)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("缓存新鲜完整时进入首页不重复请求", 0, calls.get())
        assertEquals(listOf(sheet), vm.homeOnline.sheets)
        assertEquals(2, vm.homeOnline.boards.size)
    }
}
