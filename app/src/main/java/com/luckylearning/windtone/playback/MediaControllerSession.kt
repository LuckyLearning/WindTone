package com.luckylearning.windtone.playback

import android.content.ComponentName
import android.content.Context
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 没有常驻 [MediaController] 的出口（3 个快捷设置磁贴 + 桌面小部件）共用的短连接。
 *
 * 这几处原本各自抄了一份逐行相同的 `connect()`：构造 SessionToken、等 future、超时取消。
 * 散落 4 份的代价不是多几百行，而是**修复只改到其中一份**：例如「超时 / 取消失败必须
 * releaseFuture」这条约定，漏掉任何一处都会留下一个永不释放的 Media3 连接。
 * 统一收在这里之后，超时、异常与取消三条路径都只维护一次。
 *
 * 调用方拿到 [Session] 后在 `finally` 里 `release()`，确保 future 一定会被释放。
 */
internal object MediaControllerSession {

    /** 一次已连接的会话；用完必须 [release] */
    class Session internal constructor(
        val controller: MediaController,
        private val future: ListenableFuture<MediaController>,
    ) {
        fun release() {
            runCatching { MediaController.releaseFuture(future) }
        }
    }

    /**
     * 在 [timeoutMs] 内连上播放服务。
     *
     * - 超时 / 连接失败 → 返回 `null`，future 已在内部释放；
     * - 协程被取消 → 释放 future 后原样抛出取消异常；
     * - 成功 → 返回 [Session]，由调用方负责 [Session.release]。
     */
    suspend fun connect(context: Context, timeoutMs: Long): Session? {
        val app = context.applicationContext ?: context
        val deferred = CompletableDeferred<MediaController>()
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        future.addListener(
            {
                try {
                    deferred.complete(future.get())
                } catch (t: Throwable) {
                    deferred.completeExceptionally(t)
                }
            },
            MoreExecutors.directExecutor(),
        )
        var handedOff = false
        return try {
            val controller = withTimeoutOrNull(timeoutMs) { deferred.await() }
            if (controller != null) {
                handedOff = true
                Session(controller, future)
            } else {
                null
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            null
        } finally {
            if (!handedOff) runCatching { MediaController.releaseFuture(future) }
        }
    }
}
