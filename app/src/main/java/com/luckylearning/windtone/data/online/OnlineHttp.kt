package com.luckylearning.windtone.data.online

import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 在线域**唯一**的 OkHttp 客户端来源。
 *
 * ## 为什么不再各建各的
 *
 * 过去 8 个调用点（搜索 / 榜单 / 歌单 / 评论 / 封面 / 歌词 / 脚本宿主 / 脚本下载）
 * 各自 `OkHttpClient.Builder().build()`。每个 `OkHttpClient` 实例自带一份
 * `ConnectionPool` 和一份 `Dispatcher` 线程池 —— 也就是**8 份连接池、8 套线程**。
 * 后果在车机弱网下最明显：同一台 CDN 的连接被反复重建，TLS 握手次数上去了，
 * 内存里也常驻着一堆空闲连接。
 *
 * 现在统一走 [base]：连接池与调度器只有一份，各家只在**超时**上不同 ——
 * 那是真需求（封面要 6 秒就放弃，脚本 init 可以等 30 秒），用
 * [client] 从 base 派生：`newBuilder()` 会**共享** connectionPool 与 dispatcher，
 * 只覆盖超时，所以派生多少份都不增加连接池。
 *
 * ## 播放链路不经过这里
 *
 * `ExoPlayer` 用自己的 HTTP 栈（见 `docs/archive/规划-在线音乐与音源接入.md` D4），
 * 本类只服务「发现 / 元数据 / 脚本」这些旁路请求。
 */
object OnlineHttp {

    /**
     * 连接池：8 个空闲连接保留 5 分钟。
     *
     * 5 个常用平台 + 若干 CDN，8 个空闲槽刚好覆盖一轮「搜索 → 取歌词 → 取封面」，
     * 又不至于长期占着几十条连接。
     */
    private val pool = ConnectionPool(maxIdleConnections = 8, keepAliveDuration = 5, timeUnit = TimeUnit.MINUTES)

    /**
     * 调度器：单机同时 64 个请求、同一 host 16 个。
     *
     * 与原 `OnlineCover` 里那份一致（封面并发上限由它自己的 Semaphore 再压到 6）。
     * 其它域的实际并发远低于此，共用不会互相挤占。
     */
    private val dispatcher = Dispatcher().apply {
        maxRequests = 64
        maxRequestsPerHost = 16
    }

    /** 基准客户端：12s 连接 / 15s 读 / 20s 整通。派生时只覆盖需要改的那几项。 */
    val base: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(pool)
            .dispatcher(dispatcher)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .build()
    }

    /**
     * 派生一个只改超时的客户端（共享 [base] 的连接池与调度器）。
     *
     * 参数用 `Long` + 秒，与调用点原来的写法一一对应，方便对照：
     * 搜索 12/15/20、榜单 12/18/25、封面 6/10/12、歌词 6/8/10、脚本 15/20/30。
     */
    fun client(
        connectSeconds: Long = 12,
        readSeconds: Long = 15,
        callSeconds: Long = 20,
    ): OkHttpClient = base.newBuilder()
        .connectTimeout(connectSeconds, TimeUnit.SECONDS)
        .readTimeout(readSeconds, TimeUnit.SECONDS)
        .callTimeout(callSeconds, TimeUnit.SECONDS)
        .build()
}
