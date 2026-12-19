package com.luckylearning.windtone.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.luckylearning.windtone.data.MessageBus
import com.luckylearning.windtone.data.DownloadsBus
import com.luckylearning.windtone.data.ReportFilter
import com.luckylearning.windtone.data.aliyun.AliyunTrackStore
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.state.LibraryUiState
import com.luckylearning.windtone.ui.library.DuplicateActions
import com.luckylearning.windtone.ui.library.FolderActions
import com.luckylearning.windtone.ui.library.LibraryActions
import com.luckylearning.windtone.ui.library.LibrarySession
import com.luckylearning.windtone.ui.library.SongInfoActions
import com.luckylearning.windtone.ui.library.PlaylistActions
import com.luckylearning.windtone.ui.library.ReportActions
import com.luckylearning.windtone.ui.library.SelectionActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 曲库域 ViewModel：界面与 [LibrarySession] 之间的那一层。
 *
 * 它自己不装任何行为——各摊行为分别住在 `ui.library` 包下的实现类里
 * （曲库 [com.luckylearning.windtone.ui.library.LibraryCore] / 文件夹
 * [com.luckylearning.windtone.ui.library.FolderController] / 歌曲信息编辑
 * [com.luckylearning.windtone.ui.library.SongInfoStore] / 歌单 / 批量多选 / 收听报告 / 重复清理），
 * 动作面用 Kotlin 的 `by` 整块委托出去（与 `PlayerViewModel` 对 `PlayerActions` 的惯用法一致），
 * 所以这里没有几十个转发方法，只有三条「默认值依赖实例状态」的方法（见下面那段说明）。
 *
 * 唯一的共享状态 [library] 与消息流 [messages] 由 [LibrarySession] 持有，
 * 这里只是把它们导出给界面；公开 API 与拆分前逐字一致。
 */
class LibraryViewModel private constructor(
    app: Application,
    private val session: LibrarySession,
) : AndroidViewModel(app),
    LibraryActions by session.core,
    FolderActions by session.folders,
    SongInfoActions by session.songInfo,
    PlaylistActions by session.playlists,
    SelectionActions by session.selection,
    ReportActions by session.reports,
    DuplicateActions by session.dedupe {

    val library: StateFlow<LibraryUiState> = session.library

    /** 全局一次性提示（扫描完成 / 收藏成功 / 播放失败都走这里），界面收集后弹 Snackbar */
    val messages: SharedFlow<MessageBus.Notice> = session.messages

    init {
        // 行为类统一挂到本 ViewModel 的 viewModelScope 上：先取消构造期临时作用域，
        // 再在 viewModelScope 上重新启动监听（随 ViewModel 一起取消）。
        session.attachScope(viewModelScope)
        session.core.startHotplugWatch()
        // 边播边存落盘后刷新「我的列表 → 边播边存」。合并 1.2s 内的多次保存，
        // 避免连播时每首文件都触发一次目录扫描。
        viewModelScope.launch {
            DownloadsBus.changes.drop(1).collectLatest {
                delay(1_200L)
                session.playlists.refreshPlaylists()
            }
        }
        // 磁贴与播放页共用 FavoriteToggle：这里订阅变更，让 favoriteUris / 虚拟歌单对齐。
        // 订阅前先把库里全部已收藏键装进状态：在线曲不在本地内存曲库（`_library.songs`
        // 只有扫描结果），冷启动未扫描 / 尚未 applyLibrary 时 `favoriteUris` 会是空集，
        // 表现为「我的收藏」里每首红心都是空心、迷你条也点不亮。
        viewModelScope.launch {
            val app = getApplication<Application>()
            val initial = withContext(Dispatchers.IO) {
                session.db.songStateDao().favoriteStableKeys().toSet() +
                    AliyunTrackStore(app).favoriteKeys()
            }
            if (initial.isNotEmpty()) {
                session._library.update { it.copy(favoriteUris = it.favoriteUris + initial) }
            }
            val favorites = (app as com.luckylearning.windtone.MusicApp).container.favorites
            favorites.changes.collect { change ->
                session._library.update {
                    val next = if (change.favorite) {
                        it.favoriteUris + change.stableKey
                    } else {
                        it.favoriteUris - change.stableKey
                    }
                    it.copy(favoriteUris = next)
                }
                session.playlists.refreshPlaylists()
            }
        }
        reloadAll()
    }

    // ---------------------------------------------------------------- 默认值依赖实例状态的三条方法
    //
    // 这三条不走接口委托：Kotlin 规定「重写不能声明默认值」，而接口上的默认值表达式
    // 又拿不到实例状态（`selectedSongs()` / 当前报告天数）。因此在这里直接声明默认值，
    // 再转发给对应域的实现；接口侧则刻意不包含它们（见三个 Actions 接口的注释）。

    fun loadReport(
        days: Int = session.reports.currentDays(),
        filter: ReportFilter = session.reports.currentFilter(),
    ) = session.reports.loadReport(days, filter)

    fun bulkRemoveFromLibrary(songs: List<Song> = session.selection.selectedSongs()) =
        session.selection.bulkRemoveFromLibrary(songs)

    fun bulkDeleteFiles(
        songs: List<Song> = session.selection.selectedSongs(),
        launchSystemConfirm: (android.content.IntentSender) -> Unit,
    ) = session.core.bulkDeleteFiles(songs, launchSystemConfirm)

    override fun onCleared() {
        session.close()
        super.onCleared()
    }

    constructor(app: Application) : this(app, LibrarySession(app))
}
