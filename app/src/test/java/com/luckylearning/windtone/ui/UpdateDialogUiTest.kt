package com.luckylearning.windtone.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.UpdateInfo
import com.luckylearning.windtone.state.UpdateUiState
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import org.junit.Assert.assertTrue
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

    /**
     * v1.3.113 回归：v1.3.110 把 `LinearProgressIndicator` 换成自绘 `AppLinearProgress`，
     * 而后者底层是 Canvas/Spacer，高度等于约束的 minHeight；调用点只传 `fillMaxWidth()`
     * 时 minHeight = 0，进度条被压成 0 高、整条不可见 —— 用户反馈的「下载更新弹窗被改坏」
     * 最直观的一处。同时验证切换线路仍在下载弹窗内就地展开。
     */
    @Test
    fun `下载中弹窗进度条有可见高度且可展开线路列表`() {
        compose.setContent {
            MusicPlayerTheme {
                UpdateDialog(
                    update = UpdateUiState(
                        currentVersion = "1.3.112",
                        downloading = true,
                        progress = 42,
                        downloadedBytes = 4_200_000L,
                        totalBytes = 10_000_000L,
                    ),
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

        // Canvas 是 Spacer + drawBehind，语义节点在 Dialog 窗口里不带可显示边界，
        // 直接以语义尺寸断言，避免 assertIsDisplayed 对绘制型节点的误判。
        val bar = compose.onNodeWithTag("update-download-progress", useUnmergedTree = true)
        bar.assertExists()
        val barSize = bar.fetchSemanticsNode().size
        assertTrue(
            "下载进度条必须有可见宽高，实际 ${barSize.width}x${barSize.height} px",
            barSize.width > 0 && barSize.height > 0,
        )
        compose.onNodeWithText(ctx.getString(R.string.downloaded, 42)).assertIsDisplayed()

        compose.onNodeWithText(ctx.getString(R.string.switch_route))
            .assertIsDisplayed()
            .performClick()
        compose.waitForIdle()
        compose.onNodeWithText(ctx.getString(R.string.collapse_route_list)).assertIsDisplayed()
    }
}
