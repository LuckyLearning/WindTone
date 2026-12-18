package com.luckylearning.windtone.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.luckylearning.windtone.MusicApp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.CrashLog
import com.luckylearning.windtone.data.DataMaintenance
import com.luckylearning.windtone.data.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 设置 / 诊断域 ViewModel：数据自检、清理、重置，以及崩溃日志。
 *
 * 这些操作有个共同点——**改的是库里已经存下的数据，而不是本次会话的状态**，
 * 所以界面必须能主动触发一次「重新对账」。曲库列表本身的刷新由
 * [LibraryViewModel.reloadAll] 负责，界面在调用本类的危险操作后顺带调一次。
 */
class SettingsViewModel(private val app: Application) : AndroidViewModel(app) {

    private val container = (app as MusicApp).container
    private val maintenance = container.maintenance
    private val messages = container.messages
    private val index = container.songIndex
    private val playback = container.playback

    /** 自检报告；null 表示还没加载过 */
    private val _maintenanceReport = MutableStateFlow<DataMaintenance.Report?>(null)
    val maintenanceReport: StateFlow<DataMaintenance.Report?> = _maintenanceReport.asStateFlow()

    fun refreshMaintenanceReport() {
        viewModelScope.launch {
            _maintenanceReport.value = withContext(Dispatchers.IO) {
                runCatchingCancellable { maintenance.report() }.getOrNull()
            }
        }
    }

    /** 清理「文件已不在本机」的歌曲记录（连带清掉它们的收藏 / 统计 / 歌单关联） */
    fun cleanupMissingSongs(onDone: () -> Unit = {}) {
        viewModelScope.launch {
            val n = withContext(Dispatchers.IO) {
                runCatchingCancellable { maintenance.cleanupMissingSongs() }.getOrDefault(0)
            }
            onDone()
            refreshMaintenanceReport()
            messages.post(if (n > 0) AppStrings.s(R.string.svm_cleaned_n, n) else AppStrings.s(R.string.svm_cleaned_none))
        }
    }

    fun clearCoverCache() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatchingCancellable { maintenance.clearCoverCache() } }
            refreshMaintenanceReport()
            messages.post(AppStrings.s(R.string.svm_cover_cleared))
        }
    }

    /**
     * 清空全部用户数据：收藏 / 播放统计 / 歌词偏移 / 标签编辑 / 歌单 / 队列 / 搜索历史。
     * **保留曲库与导入目录**（重扫同一批文件即可恢复听歌能力）。危险操作，界面需二次确认。
     *
     * [onDone] 在 IO 重置完成后于主线程回调（例如 `lib::reloadAll`），避免旧数据与重查竞态。
     */
    fun resetAllUserData(onDone: () -> Unit = {}) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatchingCancellable { maintenance.resetUserData() } }
            // 内存副本同步清空，避免为一次重置重查整张状态表
            playback.resetListenAccumulator()
            index.clearStates()
            onDone()
            refreshMaintenanceReport()
            messages.post(AppStrings.s(R.string.svm_user_data_cleared))
        }
    }

    /**
     * 清空曲库与导入目录，**保留收藏 / 播放统计 / 歌单**。
     *
     * 与 [resetAllUserData] 恰好互补：那个是「留曲库、清数据」，这个是「清曲库、留数据」。
     * 收藏与统计按 `stableKey` 与歌关联，所以重扫同一批文件后红心、播放次数、
     * 歌单条目会自动接上——换了一批音乐时不必再手工点一遍。
     *
     * 「移出曲库」的排除标记随整表清空一并消失（否则重扫后会有歌莫名不出现）。
     *
     * [onDone] 应传 [LibraryViewModel.onLibraryCleared] 而不是 `reloadAll()`：
     * 后者会在扫描范围仍是「全盘」时立刻重扫，把刚清空的曲库又填满。
     */
    fun resetLibrary(onDone: () -> Unit = {}) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatchingCancellable { maintenance.resetLibrary() } }
            onDone()
            refreshMaintenanceReport()
            messages.post(AppStrings.s(R.string.svm_library_cleared))
        }
    }

    // ---------------------------------------------------------------- 崩溃日志

    fun crashLogCount(): Int = CrashLog.count(app)

    fun crashLogText(): String = CrashLog.allText(app)

    fun clearCrashLog() {
        CrashLog.clear(app)
        messages.post(AppStrings.s(R.string.svm_crash_cleared))
    }

    fun exportCrashLog(target: Uri) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) { CrashLog.allText(app) }
            runCatching {
                app.contentResolver.openOutputStream(target)?.use {
                    it.write(text.toByteArray(Charsets.UTF_8))
                }
                messages.post(AppStrings.s(R.string.svm_crash_exported))
            }.onFailure { messages.post(AppStrings.s(R.string.svm_export_failed, it.message ?: "")) }
        }
    }
}
