package com.luckylearning.windtone.ui

import com.luckylearning.windtone.data.ScanScope
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 主内容区路由的优先级回归（P2-4）。
 *
 * 纯枚举判断，不需要 Robolectric：把「谁优先」钉死，避免后续加页面时
 * 把扫描引导 / 详情页的顺序改乱。
 *
 * v1.3.39 起歌单详情**不在**这张路由里（改全屏覆盖层，因为「我的」页也要能打开它），
 * 因此这里不再有「歌单优先于分组」那条断言。
 */
class MainNavigationTest {

    @Test
    fun unsetScopeWithEmptyLibraryShowsScanSetupFirst() {
        assertEquals(
            MainRoute.SCAN_SETUP,
            mainRouteOf(
                scanScope = ScanScope.UNSET,
                songsEmpty = true,
                scanning = false,
                hasSelectedGroup = true,
            ),
        )
    }

    @Test
    fun scanningWithEmptyLibraryShowsScanning() {
        assertEquals(
            MainRoute.SCANNING,
            mainRouteOf(
                scanScope = ScanScope.FOLDERS,
                songsEmpty = true,
                scanning = true,
                hasSelectedGroup = false,
            ),
        )
    }

    @Test
    fun scanSetupWinsOverScanning() {
        assertEquals(
            MainRoute.SCAN_SETUP,
            mainRouteOf(
                scanScope = ScanScope.UNSET,
                songsEmpty = true,
                scanning = true,
                hasSelectedGroup = false,
            ),
        )
    }

    @Test
    fun groupDetailWinsOverLibrary() {
        assertEquals(
            MainRoute.GROUP_DETAIL,
            mainRouteOf(
                scanScope = ScanScope.FULL,
                songsEmpty = false,
                scanning = false,
                hasSelectedGroup = true,
            ),
        )
    }

    @Test
    fun scanningWithLoadedLibraryStillShowsLibrary() {
        assertEquals(
            MainRoute.LIBRARY,
            mainRouteOf(
                scanScope = ScanScope.FULL,
                songsEmpty = false,
                scanning = true,
                hasSelectedGroup = false,
            ),
        )
    }

    // ---- 在线页返回键：歌单详情打开时必须让位（v1.3.40 返回顺序 bug）----

    @Test
    fun onlineBackDisabledWhenPlaylistDetailOpen() {
        // 回归：详情是全屏覆盖层，底层在线页仍在 composition；其 BackHandler
        // 后注册、优先消费返回。不放行会让按返回先退导航栈、详情还盖着。
        assertEquals(
            false,
            onlineBackEnabled(
                drawerOpen = false,
                settingsOpen = false,
                playerExpanded = false,
                playlistDetailOpen = true,
            ),
        )
    }

    @Test
    fun onlineBackEnabledOnNormalOnlinePage() {
        assertEquals(
            true,
            onlineBackEnabled(
                drawerOpen = false,
                settingsOpen = false,
                playerExpanded = false,
                playlistDetailOpen = false,
            ),
        )
    }

    @Test
    fun onlineBackDisabledByDrawerSettingsOrPlayer() {
        assertEquals(
            false,
            onlineBackEnabled(drawerOpen = true, settingsOpen = false, playerExpanded = false, playlistDetailOpen = false),
        )
        assertEquals(
            false,
            onlineBackEnabled(drawerOpen = false, settingsOpen = true, playerExpanded = false, playlistDetailOpen = false),
        )
        assertEquals(
            false,
            onlineBackEnabled(drawerOpen = false, settingsOpen = false, playerExpanded = true, playlistDetailOpen = false),
        )
    }
}
