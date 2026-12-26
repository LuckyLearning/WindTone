package com.luckylearning.windtone.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 沉浸态歌名行收藏 / 不喜欢「点不了」修复（v1.3.100）的判定与接线契约。
 *
 * 根因是触屏按下即退出沉浸 → 车机 `nowRowAlways=false` 让整行被移出组合 →
 * IconButton 在抬手前销毁，点击回调丢失。判定层只测纯函数，接线层用源码扫描
 * 锁定「按消费状态决定是否退出」以及「收藏 / 不喜欢不再调用 keepAwake」。
 */
class ImmersiveTouchTest {

    private fun source(): String =
        listOf(
            File("src/main/java/com/luckylearning/windtone/ui/PlayerScreen.kt"),
            File("app/src/main/java/com/luckylearning/windtone/ui/PlayerScreen.kt"),
        ).firstOrNull { it.isFile }?.readText()
            ?: error("找不到 PlayerScreen.kt（当前目录 ${File(".").absolutePath}）")

    @Test
    fun `子控件已消费的触摸不退出沉浸`() {
        assertFalse(touchShouldExitImmersive(consumedByChild = true))
    }

    @Test
    fun `点空白处这类未消费触摸仍然退出沉浸`() {
        assertTrue(touchShouldExitImmersive(consumedByChild = false))
    }

    @Test
    fun `源码契约 _ 沉浸态退出必须看 isConsumed`() {
        val text = source()
        assertTrue(
            "沉浸态退出必须经过 touchShouldExitImmersive 且读 isConsumed",
            text.contains("touchShouldExitImmersive(event.changes.none { it.isConsumed })"),
        )
        assertTrue(
            "只在按下（Press）这一帧判定退出，move / up 的抖动不能把按钮按下误判成点空白",
            text.contains("event.type == PointerEventType.Press"),
        )
        assertFalse(
            "pointerInput 里不能再无条件 immersiveOn = false（会把按钮点击一起吃掉）",
            text.contains("awaitPointerEvent()\n                            immersiveOn = false"),
        )
    }

    @Test
    fun `源码契约 _ 收藏与不喜欢点击不再退出沉浸`() {
        val text = source()
        assertFalse(
            "歌名行收藏不能调 keepAwake（会退出沉浸、收掉本行）",
            text.contains("onToggleFavorite(song); keepAwake()"),
        )
        assertFalse(
            "歌名行不喜欢不能调 keepAwake（会退出沉浸、收掉本行）",
            text.contains("onToggleDisliked(); keepAwake()"),
        )
        assertTrue(text.contains("onToggleFavorite(song); resetIdleTimer()"))
        assertTrue(text.contains("onToggleDisliked(); resetIdleTimer()"))
    }
}
