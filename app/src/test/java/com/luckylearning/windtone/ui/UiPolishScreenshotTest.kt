package com.luckylearning.windtone.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * UI 打磨批次的渲染快照（Robolectric，非效果图看板）：
 * 当前播放标识（正在播放 / 已暂停 / 普通行）与「搜索无结果 + 清除搜索」空态，
 * 白天 / 黑夜各一张，写到 `app/build/screenshots/ui-polish/`。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UiPolishScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun song(id: Long, title: String) = Song(
        id = id,
        uri = Uri.parse("content://media/local/$id.flac"),
        title = title,
        artist = "周杰伦",
        album = "叶惠美",
        durationMs = 269_000L,
    )

    @Test
    fun capturePolishStates() {
        val out = File("build/screenshots/ui-polish").apply { mkdirs() }
        var dark by mutableStateOf(false)
        compose.setContent {
            MusicPlayerTheme(darkTheme = dark) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().padding(vertical = 12.dp)) {
                        SongRow(song(1, "晴天"), isCurrent = true, isPlaying = true, onClick = {})
                        SongRow(song(2, "七里香"), isCurrent = true, isPlaying = false, onClick = {})
                        SongRow(song(3, "夜曲"), isCurrent = false, isPlaying = true, onClick = {})
                        Spacer(Modifier.height(8.dp))
                        Box(Modifier.height(380.dp)) {
                            EmptyHint(
                                title = stringResource(R.string.lib_lists_empty_search_title),
                                subtitle = stringResource(R.string.lib_lists_empty_search_body),
                                actionLabel = stringResource(R.string.lib_lists_action_clear_search),
                                onAction = {},
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        listOf(false, true).forEach { night ->
            dark = night
            compose.waitForIdle()
            val decor = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(
                decor.width.coerceAtLeast(1),
                decor.height.coerceAtLeast(1),
                Bitmap.Config.ARGB_8888,
            )
            decor.draw(Canvas(bitmap))
            val file = File(out, if (night) "ui-polish-dark.png" else "ui-polish-light.png")
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
