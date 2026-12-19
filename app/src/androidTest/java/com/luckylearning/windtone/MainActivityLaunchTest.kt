package com.luckylearning.windtone

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 仪器化冒烟：主界面能真正启动。
 *
 * 纯 JVM 的 Robolectric 测试覆盖不到「Activity → Application → AppContainer →
 * Room / PlaybackEngine / 四个 ViewModel」这条真实装配链；这里在模拟器/真机上
 * 启动一次 [MainActivity]，只要不崩、不立刻结束就算通过。
 *
 * 断言刻意很轻：不钉具体文案或控件，避免把界面改版变成测试失败。
 * 运行方式：
 *  - 联网：`./gradlew connectedDebugAndroidTest`
 *  - 离线（AGP 的 UTP 插件未缓存时）：`./gradlew assembleDebug assembleDebugAndroidTest`，
 *    安装两个 APK 后执行
 *    `adb shell am instrument -w com.luckylearning.windtone.debug.test/androidx.test.runner.AndroidJUnitRunner`
 *
 * ## 为什么带 SHOW_WHEN_LOCKED 与 60 秒上限
 *
 * 整批仪器测试跑下来常超过息屏时间（默认 30 秒）：设备息屏后会自动上锁，此时
 * `ActivityScenario.launch` 会一直等 Activity 进入 RESUMED，而锁屏上的普通启动
 * 永远等不到 —— 表现是整套测试在最后一项无限挂住（MIUI 上实测复现）。
 *  - 测试 Intent 带 `FLAG_SHOW_WHEN_LOCKED`，锁屏（滑动锁）时也能直接显示在锁屏之上，
 *    不改 [MainActivity] 本身；
 *  - 再给 60 秒上限：仍进不了 RESUMED（例如设置了密码锁屏）就按环境原因跳过并给出
 *    可操作的提示，而不是把整批测试挂死。
 */
@RunWith(AndroidJUnit4::class)
class MainActivityLaunchTest {

    @Test
    fun launchesWithoutCrash() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            // Intent.FLAG_SHOW_WHEN_LOCKED（0x00080000）：compileSdk 35 的 Kotlin 存根里已隐藏该常量
            addFlags(0x00080000)
        }
        val outcome = CompletableFuture<Throwable?>()
        val resumed = AtomicBoolean(false)
        val launcher = Thread({
            try {
                ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                    scenario.onActivity { activity ->
                        assertFalse("MainActivity 启动后不应立刻结束", activity.isFinishing)
                        resumed.set(true)
                    }
                }
                outcome.complete(null)
            } catch (t: Throwable) {
                outcome.complete(t)
            }
        }, "main-activity-launch")
        launcher.isDaemon = true
        launcher.start()

        val error: Throwable? = try {
            outcome.get(LAUNCH_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (timeout: TimeoutException) {
            val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            assumeTrue(
                "等待 ${LAUNCH_TIMEOUT_SECONDS}s 仍未进入 RESUMED（设备锁屏中=" +
                    "${km?.isDeviceLocked == true}）：请点亮并解锁设备后重跑本测试类",
                false,
            )
            return
        }
        if (error != null) throw error
        assertTrue("MainActivity 应至少完成一次 onActivity 回调", resumed.get())
    }

    private companion object {
        const val LAUNCH_TIMEOUT_SECONDS = 60L
    }
}
