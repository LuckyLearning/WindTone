package com.luckylearning.windtone.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.data.ScanScope
import com.luckylearning.windtone.state.QueueEntry
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 第五轮 UI 渲染快照（Robolectric，非设计稿看板）：
 *  - 队列弹层：空队列引导 / 有队列且当前曲正在播放（手机，白天 + 黑夜）；
 *  - 车机首次进入的扫描引导（1024×600 mdpi，大按钮）。
 * 写到 `app/build/screenshots/ui-round5/`，供人工核对观感。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QueueAndCarScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun entry(index: Int, title: String, current: Boolean = false) =
        QueueEntry(index = index, mediaId = "m$index", title = title, artist = "周杰伦", isCurrent = current)

    private fun capture(dir: File, name: String) {
        val decor = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(
            decor.width.coerceAtLeast(1),
            decor.height.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        decor.draw(Canvas(bitmap))
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun captureQueueEmpty() {
        val out = File("build/screenshots/ui-round5").apply { mkdirs() }
        var dark by mutableStateOf(false)
        compose.setContent {
            MusicPlayerTheme(darkTheme = dark) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize()) {
                        QueueSheetBody(queue = emptyList())
                    }
                }
            }
        }
        compose.waitForIdle()
        listOf(false, true).forEach { night ->
            dark = night
            compose.waitForIdle()
            capture(out, if (night) "queue-empty-dark" else "queue-empty-light")
        }
    }

    @Test
    fun captureQueuePlaying() {
        val out = File("build/screenshots/ui-round5").apply { mkdirs() }
        var dark by mutableStateOf(true)
        compose.setContent {
            MusicPlayerTheme(darkTheme = dark) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize()) {
                        QueueSheetBody(
                            queue = listOf(
                                entry(0, "晴天", current = true),
                                entry(1, "七里香"),
                                entry(2, "夜曲"),
                            ),
                            origin = "本地音乐",
                            isPlaying = true,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        listOf(true, false).forEach { night ->
            dark = night
            compose.waitForIdle()
            capture(out, if (night) "queue-playing-dark" else "queue-playing-light")
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "zh-rCN-w1024dp-h600dp-mdpi")
    fun captureCarScanSetup() {
        val out = File("build/screenshots/ui-round5").apply { mkdirs() }
        compose.setContent {
            MusicPlayerTheme(darkTheme = true) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    ScanSetupView(
                        scanning = false,
                        statusText = "",
                        onFullScan = {},
                        onPickFolder = {},
                        modifier = Modifier.fillMaxSize(),
                        carMode = true,
                    )
                }
            }
        }
        compose.waitForIdle()
        capture(out, "car-scan-setup")
    }

    @Test
    @Config(sdk = [34], qualifiers = "zh-rCN-w1024dp-h600dp-mdpi")
    fun captureCarEmptyHint() {
        val out = File("build/screenshots/ui-round5").apply { mkdirs() }
        compose.setContent {
            MusicPlayerTheme(darkTheme = true) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize()) {
                        LibraryEmptyHint(
                            scanScope = ScanScope.FOLDERS,
                            granted = true,
                            onImportFolder = {},
                            onFullScan = {},
                            onOpenScanScope = {},
                            modifier = Modifier.fillMaxSize(),
                            carMode = true,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        capture(out, "car-empty-hint")
    }
}
