package com.luckylearning.windtone.ui.library

import com.luckylearning.windtone.data.UserFacingCopy
import android.net.Uri
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.state.PlaylistInfo
import com.luckylearning.windtone.state.VirtualPlaylist
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.luckylearning.windtone.R
import com.luckylearning.windtone.ui.AppStrings

/**
 * 歌曲信息编辑域的**实现**（`song_overrides` 本地标签覆盖）。
 *
 * 从 [LibraryCore] 里按分节边界拆出来的一摊：它只负责把用户改的标题 / 艺人 / 专辑
 * 落进 `song_overrides`，曲库列表本身的重排 / 字母索引 / 分组复用 [LibraryCore] 的
 * `internal` 辅助方法。原先还装着 M3U 导入导出，功能移除后于 2026-12-09 改名。
 */
internal class SongInfoStore(private val session: LibrarySession) : SongInfoActions {

    private val app = session.app
    private val repository = session.repository
    private val db = session.db
    private val index = session.index
    private val playback = session.playback
    private val _library = session._library

    private val scope get() = session.scope

    // ---------------------------------------------------------- 歌曲信息编辑（本地覆盖）

    override fun updateSongInfo(song: Song, title: String, artist: String, album: String) {
        scope.launch {
            val uri = song.stableKey
            val songId = song.dbId
            val t = title.trim()
            val a = artist.trim()
            val al = album.trim()
            // 三项都等于当前显示值 → 视为"恢复原始标签"，清空覆盖
            val restore = t == song.title && a == song.artistOrUnknown && al == song.albumOrUnknown
            val overrideTitle = if (restore) null else t.takeIf { it != song.title }
            val overrideArtist = if (restore) null else a.takeIf { it != song.artistOrUnknown }
            val overrideAlbum = if (restore) null else al.takeIf { it != song.albumOrUnknown }
            withContext(Dispatchers.IO) {
                val dao = db.songStateDao()
                val now = System.currentTimeMillis()
                dao.ensure(songId, now)
                if (restore) {
                    dao.clearOverride(songId)
                } else {
                    dao.setOverride(songId, overrideTitle, overrideArtist, overrideAlbum, now)
                }
            }
            // 内存状态同步，避免为一次编辑重查整张状态表
            index.bump(songId) {
                it.copy(
                    overrideTitle = overrideTitle,
                    overrideArtist = overrideArtist,
                    overrideAlbum = overrideAlbum,
                )
            }
            // 应用到当前列表
            val mapped = _library.value.songs.map {
                if (it.stableKey == uri) it.copy(
                    title = t.ifBlank { it.title },
                    artist = a.ifBlank { null },
                    album = al.ifBlank { null },
                ) else it
            }
            val sorted = repository.sort(mapped, _library.value.sortOrder)
            val visible = session.core.searchSongs(sorted, _library.value.query)
            _library.update {
                it.copy(songs = sorted, visible = visible, letterIndex = session.core.buildLetterIndex(visible))
            }
            playback.setLibrarySongs(sorted)
            session.core.refreshGroups()
            playback.renameCurrentSong(uri, t.ifBlank { song.title })
            pushMessage(AppStrings.s(R.string.song_info_updated).ifEmpty { "已更新歌曲信息（仅本应用内显示，不修改原文件）" })
        }
    }

    private fun pushMessage(text: String) = session.pushMessage(text)
}
