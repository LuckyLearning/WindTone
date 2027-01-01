package com.luckylearning.windtone.playback

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 续播 / 下载歌词 / 开机链路依赖的权限必须在清单里声明。 */
class ManifestPermissionContractTest {

    private fun manifest(): String =
        listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml"))
            .first { it.isFile }
            .readText()

    @Test
    fun requiredPermissionsAreDeclared() {
        val xml = manifest()
        listOf(
            "android.permission.READ_MEDIA_AUDIO",
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK",
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.RECEIVE_BOOT_COMPLETED",
            "android.permission.SYSTEM_ALERT_WINDOW",
            "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
        ).forEach { perm ->
            assertTrue("清单缺少 $perm", xml.contains(perm))
        }
        assertTrue(xml.contains("android.intent.action.MEDIA_BUTTON"))
        assertTrue(xml.contains("android:foregroundServiceType=\"mediaPlayback\""))
    }
}
