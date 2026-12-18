package com.luckylearning.windtone.ui

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.db.SubscriptionEntity
import com.luckylearning.windtone.data.online.BuiltInSearch
import com.luckylearning.windtone.ui.theme.MusicPlayerTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SubscriptionMineUiTest {

    @get:Rule
    val compose = createComposeRule()

    private val ctx: Context = ApplicationProvider.getApplicationContext()

    private fun format(ms: Long): String =
        SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ms))

    private fun render(sub: SubscriptionEntity) {
        compose.setContent {
            MusicPlayerTheme {
                SubscriptionSection(
                    subscriptions = listOf(sub),
                    onOpen = {},
                    onTogglePin = { _, _ -> },
                    onCheck = {},
                    onUnsubscribe = {},
                    onCheckAll = {},
                )
            }
        }
        compose.waitForIdle()
    }

    private fun sample(
        name: String = "2026年全网热播最好听的流行歌单",
        author: String = "1776907882990weixin",
        checkedAt: Long = 1_700_000_000_000L,
        syncedAt: Long = 1_700_000_060_000L,
    ) = SubscriptionEntity(
        key = "sheet:kw:1",
        source = "kw",
        sheetId = "1",
        name = name,
        author = author,
        total = 120,
        addedAt = 100L,
        lastSyncAt = syncedAt,
        lastCheckedAt = checkedAt,
        lastAdded = 2,
        lastRemoved = 1,
        syncedOnce = true,
    )

    @Test
    fun 搜索默认收起且可从标题栏图标展开并过滤() {
        render(sample(name = "Alpha 歌单"))

        compose.onAllNodesWithText(ctx.getString(R.string.sub_search_hint)).assertCountEquals(0)
        compose.onNodeWithContentDescription(ctx.getString(R.string.sub_search_hint)).performClick()
        compose.waitForIdle()

        compose.onNodeWithText(ctx.getString(R.string.sub_search_hint)).assertExists()
        compose.onNode(hasSetTextAction()).performTextInput("Alpha")
        compose.waitForIdle()

        compose.onNodeWithText("Alpha 歌单").assertExists()
    }

    @Test
    fun 订阅卡片分行显示完整平台作者与检查同步时间() {
        render(sample())
        val sourceLabel = BuiltInSearch.SOURCE_NAMES["kw"] ?: "KW"

        compose.onNodeWithText("$sourceLabel · 120 首").assertExists()
        compose.onNodeWithText("1776907882990weixin").assertExists()
        compose.onNodeWithText(
            ctx.getString(R.string.sub_last_checked, format(1_700_000_000_000L)),
        ).assertExists()
        compose.onNodeWithText(
            ctx.getString(R.string.sub_last_sync, format(1_700_000_060_000L)),
        ).assertExists()
        compose.onNodeWithText(ctx.getString(R.string.sub_updates_badge, 2, 1)).assertExists()
    }
}
