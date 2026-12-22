package com.luckylearning.windtone.diag

import android.os.SystemClock
import android.util.Log
import com.luckylearning.windtone.BuildConfig
import java.util.Collections

/**
 * 首页加载性能分阶段埋点。
 *
 * 只用于 Debug 包排查「首页为什么慢」：所有条目统一用 [SystemClock.elapsedRealtime] 计时，
 * Release 包在入口直接返回，不持续输出日志、不保留事件列表。
 *
 * 记录三类事件：
 *  - `stage=<阶段> t=<相对进程启动毫秒>`：生命周期节点（Application / Activity / 首帧组合 / 本地数据就绪…）
 *  - `<模块> start=<ms>` / `<模块> end=<ms>`：一次请求的开始 / 结束
 *  - `<模块> ... cost=<ms>`：请求耗时
 */
object HomeLoadTrace {

    private const val TAG = "WindToneHomePerf"
    private const val MAX_EVENTS = 80

    @Volatile
    private var anchorAt = 0L

    /** 阶段只记第一次，避免重组 / 重复进入首页刷屏 */
    private val onceSeen: MutableSet<String> = Collections.synchronizedSet(HashSet())

    private val events: MutableList<String> = Collections.synchronizedList(ArrayList())

    /** 进程起点锚定（Application.onCreate 最前面调用一次）。 */
    fun anchor() {
        if (anchorAt == 0L) {
            anchorAt = SystemClock.elapsedRealtime()
            record("perf", "anchor at=${anchorAt}ms")
        }
    }

    private fun rel(now: Long): Long = if (anchorAt == 0L) 0L else (now - anchorAt).coerceAtLeast(0L)

    private fun record(module: String, message: String) {
        if (!BuildConfig.DEBUG) return
        val line = "[$module] $message"
        synchronized(events) {
            events.add(line)
            if (events.size > MAX_EVENTS) events.removeAt(0)
        }
        runCatching { Log.d(TAG, line) }
    }

    /** 记录一个阶段点（相对进程启动的时间）；Release 包空操作。 */
    fun mark(stage: String, note: String = "") {
        if (!BuildConfig.DEBUG) return
        val t = rel(SystemClock.elapsedRealtime())
        val suffix = if (note.isBlank()) "" else " $note"
        record(stage, "t=${t}ms$suffix")
    }

    /** 同一阶段整进程只记第一次。 */
    fun once(stage: String, note: String = "") {
        if (!BuildConfig.DEBUG) return
        if (onceSeen.add(stage)) mark(stage, note)
    }

    /** 请求开始：返回绝对起点，供 [requestEnd] 计算耗时（Release 也返回，便于成对调用）。 */
    fun requestStart(module: String): Long {
        val start = SystemClock.elapsedRealtime()
        if (BuildConfig.DEBUG) record(module, "start=${rel(start)}ms")
        return start
    }

    /** 请求结束：输出开始 / 结束 / 总耗时与成功标记。 */
    fun requestEnd(module: String, start: Long, success: Boolean) {
        if (!BuildConfig.DEBUG) return
        val end = SystemClock.elapsedRealtime()
        val cost = (end - start).coerceAtLeast(0L)
        record(
            module,
            "start=${rel(start)}ms end=${rel(end)}ms cost=${cost}ms ok=$success",
        )
    }

    /** 供单测读取事件列表（只保留最近 [MAX_EVENTS] 条）。 */
    internal fun eventsSnapshot(): List<String> = synchronized(events) { events.toList() }

    internal fun resetForTest() {
        anchorAt = 0L
        onceSeen.clear()
        events.clear()
    }
}
