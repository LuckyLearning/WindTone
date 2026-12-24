package com.luckylearning.windtone.data.online

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 设置页切换「在线歌单与排行榜音源」时的进程内通知。
 *
 * 设置页直接写 `Prefs.onlineDiscoverSource` 落盘；在线域 ViewModel 需要立即按新平台
 * 重载首页热门歌单 / 榜单，并同步歌单页与榜单页的默认平台，因此通过这一个轻量流广播。
 * 仅保存本次会话最后一次切换值（初始 null，表示尚未发生切换）。
 */
object OnlineDiscoverConfig {

    private val _changes = MutableStateFlow<String?>(null)
    val changes: StateFlow<String?> = _changes.asStateFlow()

    fun publish(source: String) {
        _changes.value = source
    }
}
