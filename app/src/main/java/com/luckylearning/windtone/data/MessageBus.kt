package com.luckylearning.windtone.data

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * 全局一次性提示（Snackbar）总线。
 *
 * 曲库、播放、维护、更新各域都会产生「已收藏」「播放失败」这类瞬时提示。
 * 以前它们统一写回 `LibraryUiState.message`，于是**播放域也被迫依赖曲库状态**
 * （`MusicViewModel.pushMessage` 是曲库/播放/更新三个域之间唯一的反向依赖）。
 *
 * 现在统一发到这里，由界面收集展示，跨域耦合随之消失：
 * 任何一层都可以 `post`，不需要知道界面长什么样。
 */
class MessageBus {

    /**
     * 一条可见提示。带 [actionLabel] 时界面会显示「撤销」按钮，点击执行 [action]。
     * 普通提示只有 [text]，行为与旧版纯字符串完全一致。
     */
    data class Notice(
        val text: String,
        val actionLabel: String? = null,
        val action: (() -> Unit)? = null,
    )

    private val _messages = MutableSharedFlow<Notice>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** 界面侧收集它来弹 Snackbar；无订阅者时事件被丢弃（瞬时提示本就不需要补发） */
    val messages: SharedFlow<Notice> = _messages.asSharedFlow()

    fun post(text: String) {
        if (text.isNotBlank()) _messages.tryEmit(Notice(text))
    }

    /** 带一个动作按钮的提示（撤销删除 / 撤销清空等）。 */
    fun postWithAction(text: String, actionLabel: String, action: () -> Unit) {
        if (text.isNotBlank()) _messages.tryEmit(Notice(text, actionLabel, action))
    }
}
