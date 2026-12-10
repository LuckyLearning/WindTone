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
}
