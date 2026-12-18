package com.luckylearning.windtone.overlay

import android.app.ForegroundServiceStartNotAllowedException
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.CarBootReceiver
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.data.SettingsDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 前台服务通知与 Android 12–15 后台 FGS 防护契约单测。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OverlayNotificationTest {

    @Test
    fun buildCreatesChannelAndNotification() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val notification = OverlayNotification.build(context)
        assertNotNull("通知必须能构建出来", notification)

        val nm = context.getSystemService(NotificationManager::class.java)
        assertNotNull("悬浮歌词通知通道必须已创建", nm.getNotificationChannel("lyric_overlay"))
    }

    @Test
    fun api35BootMediaFgsGateRequiresExemptionOnlyOnVanillaIceCreamPlus() {
        assertTrue(
            "Android 12/14 开机广播不受 API 35 限制",
            CarBootReceiver.canStartMediaFgsOnBoot(
                sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
                canDrawOverlays = false,
                ignoringBatteryOptimizations = false,
            ),
        )
        assertFalse(
            "Android 15 无悬浮窗且无电池豁免时必须拦截直接拉起媒体 FGS",
            CarBootReceiver.canStartMediaFgsOnBoot(
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
                canDrawOverlays = false,
                ignoringBatteryOptimizations = false,
            ),
        )
        assertTrue(
            "Android 15 有悬浮窗权限时放行",
            CarBootReceiver.canStartMediaFgsOnBoot(
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
                canDrawOverlays = true,
                ignoringBatteryOptimizations = false,
            ),
        )
        assertTrue(
            "Android 15 有忽略电池优化豁免时放行",
            CarBootReceiver.canStartMediaFgsOnBoot(
                sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
                canDrawOverlays = false,
                ignoringBatteryOptimizations = true,
            ),
        )
    }

    @Test
    fun backgroundFgsRestrictionDetectedWithoutTreatingPermissionErrorAsIdle() {
        val restricted = ForegroundServiceStartNotAllowedException("bg blocked")
        assertTrue(LyricOverlayService.isBackgroundFgsRestriction(restricted))
        assertFalse(LyricOverlayService.isBackgroundFgsRestriction(SecurityException("no saw")))
    }

    @Test
    fun resetPositionWhenServiceStoppedUpdatesPrefsWithoutStartingForegroundService() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        LyricOverlayService.serviceAlive = false
        val prefs = Prefs(app)
        prefs.lyricOverlayX = 320
        prefs.lyricOverlayY = 480
        prefs.lyricOverlayXPercent = 88
        prefs.lyricOverlayYPercent = 77

        LyricOverlayService.resetPosition(app)

        assertEquals(Int.MIN_VALUE, prefs.lyricOverlayX)
        assertEquals(Int.MIN_VALUE, prefs.lyricOverlayY)
        assertEquals(SettingsDefaults.OVERLAY_X_PERCENT, prefs.lyricOverlayXPercent)
        assertEquals(SettingsDefaults.OVERLAY_Y_PERCENT, prefs.lyricOverlayYPercent)
        assertNull(
            "服务未运行时重置位置绝不应偷偷拉起前台服务",
            shadowOf(app).nextStartedService,
        )
    }
}
