package com.luckylearning.windtone.overlay

import android.annotation.SuppressLint
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * 360 全景影像是否打开：读比亚迪车机的系统属性 `sys.byd.pano`。
 *
 * ## 为什么需要它
 *
 * 之前「打开 360 时隐藏悬浮歌词」走的是「前台应用是否命中隐藏名单」，而识别前台
 * 依赖无障碍服务或 UsageStats 权限：前者在 DiLink 上会被系统杀、设置入口还可能被裁，
 * 后者要用户手动授权且延迟 1.5 秒。车机在 360 打开时会写 `sys.byd.pano = 1`，
 * 读系统属性**不需要任何特殊权限**，也没有常驻服务，感知延迟只取决于轮询间隔。
 *
 * ## 读取有两条路
 *
 * 1. 反射 `android.os.SystemProperties.get`：绝大多数 ROM 可用，零进程开销；
 * 2. 反射失败时退回执行 `getprop`（[GETPROP_COOLDOWN_MS] 冷却，避免每次轮询 fork 子进程）。
 *
 * 值为 `"1"` 才视为打开；属性缺失 / 读不到一律按「未打开」处理 —— 宁可不动，
 * 也不能因属性名在别的车型上失效就把悬浮窗永久藏掉。
 */
// 反射读取系统属性是零权限方案的核心；失败会安全降级到 getprop。
// lint 的 PrivateApi 警告在此处是有意接受：系统收紧时最多失去零开销路径，不影响功能。
@SuppressLint("PrivateApi")
internal class PanoPropertyReader(
    private val reflectionRead: () -> String? = { readViaSystemProperties() },
    private val getpropRead: () -> String? = { readViaGetprop() },
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
    private val getpropCooldownMs: Long = GETPROP_COOLDOWN_MS,
) {
    /** 上次真正执行 getprop 的时间；[Long.MIN_VALUE] = 还没执行过 */
    private var lastGetpropAt = Long.MIN_VALUE

    /** 上次 getprop 的结果（冷却期内直接复用，避免重复 fork） */
    private var lastGetpropValue: String? = null

    /**
     * 读一次原始属性值；`null` = 两条路都读不到。
     *
     * 注意区分「反射成功但值为空」与「反射失败」：前者说明该机型没有这个属性，
     * 直接按未打开处理，不应再浪费一次 getprop。
     */
    @Synchronized
    fun read(): String? {
        val reflected = runCatching { reflectionRead() }.getOrNull()
        if (reflected != null) return reflected.trim()
        val now = clock()
        if (lastGetpropAt != Long.MIN_VALUE && now - lastGetpropAt < getpropCooldownMs) {
            return lastGetpropValue
        }
        lastGetpropAt = now
        lastGetpropValue = runCatching { getpropRead() }.getOrNull()?.trim()
        return lastGetpropValue
    }

    /** 360 是否打开；读不到按未打开处理 */
    fun isOpen(): Boolean = isPanoValueOpen(read())

    companion object {
        /** 比亚迪车机：360 全景打开时为 "1" */
        const val PROPERTY = "sys.byd.pano"

        /** getprop 兜底的冷却时间（参考同车机生态应用的实测值） */
        const val GETPROP_COOLDOWN_MS = 5_000L

        /** 属性值判定（独立出来便于单测不同形态的返回值） */
        fun isPanoValueOpen(raw: String?): Boolean = raw?.trim() == "1"

        private val systemPropertiesGet: java.lang.reflect.Method? by lazy {
            runCatching {
                Class.forName("android.os.SystemProperties")
                    .getMethod("get", String::class.java)
            }.getOrNull()
        }

        @SuppressLint("PrivateApi")
        private fun readViaSystemProperties(): String? {
            val method = systemPropertiesGet ?: return null
            return runCatching { method.invoke(null, PROPERTY) as? String }.getOrNull()
        }

        private fun readViaGetprop(): String? = runCatching {
            val process = ProcessBuilder("/system/bin/getprop", PROPERTY)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            process.waitFor()
            output.trim()
        }.getOrNull()
    }
}

/**
 * 360 全景状态的可观察快照（[PanoPropertyReader] 的轮询结果写这里）。
 *
 * 与 [ForegroundAppState] 同构：读方（[OverlayStateBinder]）订阅状态流，
 * 写入方（`LyricOverlayService` 里的轮询协程）只在值变化时触发重算。
 */
internal object PanoState {

    private val _open = MutableStateFlow(false)

    /** 360 全景当前是否打开；属性读不到时恒为 false */
    val open: StateFlow<Boolean> = _open.asStateFlow()

    fun report(open: Boolean) {
        _open.value = open
    }

    /** 关掉开关 / 服务销毁时清回未打开，避免留下一个过期值 */
    fun reset() {
        _open.value = false
    }
}

/**
 * 「360 全景时隐藏」规则的纯函数部分：开关打开且检测到 360 才收。
 *
 * 开关默认开；属性读不到时 [PanoState.open] 恒为 false，规则自然不介入。
 */
internal fun overlayHiddenByPano(enabled: Boolean, panoOpen: Boolean): Boolean =
    enabled && panoOpen

/** pano 属性读取与轮询的单例入口（服务层只认这个对象） */
internal object PanoStateReader {

    /**
     * 轮询间隔：反射读一次约微秒级，800ms 对「打开 360 就收起」已经足够跟手，
     * 同时比原来的 1.5s UsageStats 轮询快一倍。
     */
    const val POLL_INTERVAL_MS = 800L

    private val reader = PanoPropertyReader()

    /** 读一次当前是否打开（诊断页也直接调它，不依赖轮询是否启动） */
    fun isOpen(): Boolean = runCatching { reader.isOpen() }.getOrDefault(false)

    /** 读一次原始值（诊断页展示用；null = 读不到） */
    fun readRaw(): String? = runCatching { reader.read() }.getOrNull()

    /**
     * 轮询循环：每 [intervalMs] 在 IO 线程读一次属性，把结果回调给调用方。
     *
     * 协程取消即停；由 `LyricOverlayService` 在「360 隐藏」开关打开时启动。
     */
    suspend fun pollLoop(
        intervalMs: Long = POLL_INTERVAL_MS,
        onState: (Boolean) -> Unit,
    ) {
        while (currentCoroutineContext().isActive) {
            val startedAt = System.nanoTime()
            val open = withContext(Dispatchers.IO) { isOpen() }
            OverlayMetrics.onPanoTick(System.nanoTime() - startedAt)
            onState(open)
            delay(intervalMs)
        }
    }
}
