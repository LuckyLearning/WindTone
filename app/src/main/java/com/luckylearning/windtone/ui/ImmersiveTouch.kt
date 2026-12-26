package com.luckylearning.windtone.ui

/**
 * 沉浸态「触摸即恢复完整界面」的判定（v1.3.100）。
 *
 * 车机沉浸态里 `nowRowAlways = false`，歌名行（含收藏 / 不喜欢）只靠沉浸态本身
 * 才被组合。旧实现挂在 Column 上的 `pointerInput` 对**每个**指针事件无条件
 * `immersiveOn = false`：手指在红心 / 不喜欢上按下的瞬间整行就被移出组合，
 * IconButton 的点击回调在抬手前已经销毁 —— 真机表现就是「这两个键点不了，
 * 一点就跳成完整页面」。
 *
 * 所以只有**没被任何子控件消费**的触摸（点空白处、滑歌词）才退出沉浸；
 * 按钮、进度条这些已消费事件的控件照常收到点击，界面保持沉浸，直到用户
 * 主动点空白处恢复完整界面。
 */
internal fun touchShouldExitImmersive(consumedByChild: Boolean): Boolean = !consumedByChild
