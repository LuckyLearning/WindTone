package com.luckylearning.windtone.ui

import androidx.compose.animation.ContentTransform
import com.luckylearning.windtone.ui.theme.AppVisual

/**
 * 设置页下钻 / 返回的转场入口。
 *
 * 曲线、时长、旧页退让比例全部收敛到 [NavigationMotion]（全站唯一真源）：
 * 设置三级下钻、在线分区切换、工具子页共用同一套「新页整屏推入 + 旧页退 1/4 淡出」，
 * 不再各写一份 tween 与 TrailingRatio。保留本对象只为兼容既有调用点与 [SettingsPage.depth]。
 */
internal object SettingsMotion {

    const val SlideMs: Int = AppVisual.Motion.BaseMs
    const val FadeMs: Int = AppVisual.Motion.FastMs

    /** [forward] = 是否在往更深一层走（下钻）；返回时方向相反。 */
    fun slide(forward: Boolean, instant: Boolean = false): ContentTransform =
        NavigationMotion.drill(forward = forward, instant = instant)

    /** 标题只做淡入淡出，不跟着横向滑（避免从返回键上方穿过去）。 */
    fun titleFade(instant: Boolean = false): ContentTransform =
        NavigationMotion.titleFade(instant = instant)
}

/**
 * 该页在设置层级中的深度：主页 = 0，每上一层 +1。
 *
 * 用来判断滑动方向，也是「设置页最多三层」这条结构约束的可执行版本。
 * 沿 [SettingsPage.parent] 一路上溯；父页写错成自己（或成环）时靠项数上限兜住，
 * 不会在这里死循环。
 */
internal fun SettingsPage.depth(): Int {
    var depth = 0
    var cursor = this
    while (cursor != SettingsPage.ROOT) {
        val next = cursor.parent()
        // 父页指回自己 = 配置写错；跳出而不是一直转，行为退化成「浅层」。
        if (next == cursor || depth > SettingsPage.entries.size) break
        cursor = next
        depth++
    }
    return depth
}
