package com.luckylearning.windtone.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 「下载目录内容变了」的轻量通知。
 *
 * 边播边存是播放层（无界面依赖），我的列表与曲库属于界面层；两者不直接互相持有，
 * 用一个进程内版本号通知刷新即可。
 *
 * 整单下载会逐首落盘：若每首都发一次通知，曲库域 1.2s 防抖后仍会扫很多次，
 * 并把「正在刷新列表…」刷成一串。这里提供 [beginBatch] / [endBatch]：
 * 批次内的变化只记脏，全部批次结束后合并成一次通知；边播边存的单首保存仍发通知，
 * 若与整单下载并行则并入该批次结束时的一次通知。
 * 只影响「边播边存」列表计数、曲库自动重扫等下游刷新。
 */
object DownloadsBus {

    private val lock = Any()
    private val _changes = MutableStateFlow(0L)
    val changes: StateFlow<Long> = _changes.asStateFlow()

    /** 未结束的批次 token；多个整单下载并行时，最后一个结束才发通知。 */
    private val activeBatches = mutableSetOf<Long>()
    private var nextBatchId = 0L
    private var dirtyDuringBatch = false

    /** 开始一次批量落盘，返回结束时要传回的 token。 */
    fun beginBatch(): Long = synchronized(lock) {
        val id = ++nextBatchId
        activeBatches += id
        id
    }

    /** 结束一次批量落盘；只有所有批次都结束且有变化时才发一次通知。 */
    fun endBatch(batchId: Long) {
        synchronized(lock) {
            if (!activeBatches.remove(batchId)) return
            if (activeBatches.isEmpty() && dirtyDuringBatch) {
                dirtyDuringBatch = false
                publishLocked()
            }
        }
    }

    fun notifyChanged() {
        synchronized(lock) {
            if (activeBatches.isEmpty()) publishLocked() else dirtyDuringBatch = true
        }
    }

    /** 用递增版本号而非时间戳：同一毫秒内的多次变化也能被 StateFlow 识别。 */
    private fun publishLocked() {
        _changes.value = _changes.value + 1
    }

    internal fun resetForTest() {
        synchronized(lock) {
            activeBatches.clear()
            dirtyDuringBatch = false
            _changes.value = 0L
        }
    }
}
