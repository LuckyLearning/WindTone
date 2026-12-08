package com.luckylearning.windtone.ui.library

import com.luckylearning.windtone.data.model.Song

/**
 * 歌曲信息编辑域对外的**动作面**（`song_overrides` 本地标签覆盖）。
 *
 * 从 [LibraryActions] 里按分节边界拆出来：这一摊只做「用户改的标题/艺人/专辑」
 * 落盘，不碰扫描/视图/搜索。抽成接口的目的与可见性取舍见 [LibraryActions]。
 *
 * M3U 的导入 / 导出已于 2026-12-08 整体移除（用户反馈用不上）：曲库扫目录、
 * 在线歌单收进「我的」已经覆盖了它的两种用途。
 */
interface M3uActions {
    fun updateSongInfo(song: Song, title: String, artist: String, album: String)
}
