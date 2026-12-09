package com.luckylearning.windtone.ui.library

import com.luckylearning.windtone.data.model.Song

/**
 * 歌曲信息编辑域对外的**动作面**（`song_overrides` 本地标签覆盖）。
 *
 * 从 [LibraryActions] 里按分节边界拆出来：这一摊只做「用户改的标题/艺人/专辑」
 * 落盘，不碰扫描/视图/搜索。抽成接口的目的与可见性取舍见 [LibraryActions]。
 *
 * 名字沿革：原先叫 `M3uActions`——M3U 功能整体移除后本域只剩歌曲信息编辑，
 * 2026-12-09 改名以去掉误导。它与任何播放列表格式无关。
 */
interface SongInfoActions {
    fun updateSongInfo(song: Song, title: String, artist: String, album: String)
}
