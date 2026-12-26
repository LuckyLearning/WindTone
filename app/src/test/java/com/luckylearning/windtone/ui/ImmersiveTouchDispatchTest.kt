package com.luckylearning.windtone.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 验证「父层 pointerInput 能看见子按钮已消费按下事件」这条 Compose 行为前提（v1.3.100）。
 *
 * 沉浸态修复依赖：手指落在 IconButton 上时，子控件在 Main 阶段已 consume 掉 down，
 * 父层 `awaitPointerEvent()`（Main 阶段、子先父后）看到 isConsumed=true，于是不退出
 * 沉浸、不把 nowRow 移出组合，点击才能正常送达。若哪天升级 Compose 后该前提变了，
 * 这里会先红。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImmersiveTouchDispatchTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `子按钮按下的事件对父层 pointerInput 是已消费的`() {
        var downSeenByParent: Boolean? = null
        var consumedWhenParentSawDown: Boolean? = null
        var clicked = 0
        compose.setContent {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.type == PointerEventType.Press) {
                                    downSeenByParent = true
                                    consumedWhenParentSawDown = event.changes.any { it.isConsumed }
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                IconButton(onClick = { clicked++ }) {
                    Icon(Icons.Filled.Favorite, contentDescription = "fav")
                }
            }
        }
        compose.onNodeWithContentDescription("fav").performClick()
        compose.waitForIdle()

        assertEquals("点击必须照常送达按钮", 1, clicked)
        assertTrue("父层 pointerInput 必须收到按下事件", downSeenByParent == true)
        assertNotNull(consumedWhenParentSawDown)
        assertTrue(
            "父层看到按下事件时应已 isConsumed=true（否则 touchShouldExitImmersive 会误退出沉浸）",
            consumedWhenParentSawDown == true,
        )
    }
}
