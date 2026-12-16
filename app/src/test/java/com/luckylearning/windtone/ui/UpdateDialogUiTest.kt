package com.luckylearning.windtone.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.UpdateInfo
import com.luckylearning.windtone.state.UpdateUiState
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 更新详情默认折叠：不展示下载线路技术细节，展开后才显示完整更新内容。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1080dp-h1920dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UpdateDialogUiTest {

    @get:Rule
    val compose = createComposeRule()

    private val ctx: android.content.Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `更新详情默认折叠且隐藏下载线路`() {
        val info = UpdateInfo(
            version = "1.3.58",
            tagName = "v1.3.58",
            title = "听风 WindTone 1.3.58",
            notes = "更新内容\n• 甲更新\n• 乙更新\n• 丙更新\n• 丁更新",
            apkUrl = "",
            apkName = "",
            apkSizeBytes = 5_000_000L,
            publishedAt = "",
            releaseUrl = "",
        )
        compose.setContent {
            MusicPlayerTheme {
                UpdateDialog(
                    update = UpdateUiState(currentVersion = "1.3.57", info = info),
                    onDownload = {},
                    onInstall = {},
                    onGrantPermission = {},
                    onOpenReleasePage = {},
                    onIgnore = {},
                    onDismiss = {},
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("下载线路", substring = true).assertDoesNotExist()
        compose.onNodeWithText("丁更新", substring = true).assertDoesNotExist()
        compose.onNodeWithText(ctx.getString(R.string.update_notes_expand))
            .assertIsDisplayed()
            .performClick()
        compose.waitForIdle()

        compose.onNodeWithText("丁更新", substring = true).assertExists()
        compose.onNodeWithText(ctx.getString(R.string.update_notes_collapse)).assertIsDisplayed()
    }
}
