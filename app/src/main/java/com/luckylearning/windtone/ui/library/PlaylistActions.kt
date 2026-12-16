package com.luckylearning.windtone.ui.library

import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.state.PlaylistInfo

/**
 * 歌单域对外的**动作面**（含三个虚拟歌单的打开、以及歌单内的增删改与排序）。
 *
 * 抽成接口的目的见 [LibraryActions]；[createPlaylist] 的默认值留在接口上
 * （Kotlin 重写不能声明默认值）。
 */
interface PlaylistActions {
    /**
     * 让歌单列表重算一次。
     *
     * 「我的」页现在读的是这份内存快照（`library.playlists`），所以凡是在**别处**
     * 改了歌单表的地方（从平台收进、合并历史重复）都要主动喊一声 —— 否则用户切回去
     * 看到的还是旧列表。
     */
    fun reloadPlaylists()
    fun openPlaylist(playlist: PlaylistInfo)
    fun closePlaylist()
    fun createPlaylist(name: String, initialSongs: List<Song> = emptyList(), onCreated: (Long) -> Unit = {})
    fun renamePlaylist(id: Long, name: String)
    fun deletePlaylist(id: Long)
    fun addToPlaylist(playlistId: Long, song: Song)
    fun removeFromPlaylist(playlistId: Long, song: Song)

    /**
     * 批量移除（详情页多选态用）。
     *
     * 与逐首 [removeFromPlaylist] 分开：那个每首都要重刷一次歌单列表，
     * 勾 100 首就是 100 次全库重算；这里一次事务、一次刷新。
     */
    fun removeSongsFromPlaylist(playlistId: Long, songs: List<Song>)

    /**
     * 把一批歌从歌单 A 移到歌单 B（详情页多选态「移到另一个列表」）。
     *
     * 语义是**移动**不是复制：A 里删掉、B 尾部追加。目标列表已存在的歌跳过，
     * 避免「移动」反而在 B 里制造重复。
     */
    fun moveSongsToPlaylist(fromPlaylistId: Long, toPlaylistId: Long, songs: List<Song>)
    fun reorderPlaylist(playlistId: Long, orderedSongIds: List<Long>)
    fun dedupePlaylist(playlistId: Long)
    fun createPlaylistFromQueue(name: String, queueKeys: List<String>)

    /** 更新自建歌单的简介 / 标签 / 分组（名称仍走 renamePlaylist） */
    fun updatePlaylistMetadata(id: Long, description: String, tags: String, folder: String)
    /** 批量修改多个歌单的分组（folder 为空串 = 取消分组） */
    fun movePlaylistsToFolder(ids: List<Long>, folder: String)
    /** 置顶 / 取消置顶 */
    fun setPlaylistPinned(id: Long, pinned: Boolean)
    /** 设置自定义封面：`track:<stableKey>` 或本地图片路径；空串恢复默认拼图 */
    fun setPlaylistCover(id: Long, coverUri: String)
    /** 复制一份歌单（含全部曲目与元数据） */
    fun copyPlaylist(id: Long, newName: String, onCreated: (Long) -> Unit = {})
    /** 把 source 的曲目并入 target（已存在的跳过），保留目标元数据 */
    fun mergePlaylistInto(sourceId: Long, targetId: Long)
    /** 导出全部本地歌单为 JSON 文本 */
    fun exportPlaylistsJson(onReady: (String?) -> Unit)
    /** 从 JSON 备份导入歌单，返回 (歌单数, 曲目数) */
    fun importPlaylistsJson(json: String, onDone: (Int, Int) -> Unit = { _, _ -> })
}
