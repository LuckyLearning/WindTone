package com.luckylearning.windtone.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.RemoteViews
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.luckylearning.windtone.MainActivity
import com.luckylearning.windtone.R
import com.luckylearning.windtone.ui.AppShortcut
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 桌面小部件：显示当前曲目 + 播放控制。
 * 播放状态变化由 [push]（服务端调用）刷新；按钮通过 MediaController 下发指令。
 */
class MusicWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) manager.updateAppWidget(id, buildViews(context, WidgetState.current))
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val appContext = context.applicationContext
        when (intent.action) {
            ACTION_TOGGLE -> {
                val pendingResult = goAsync()
                sendPlayerCommand(appContext, pendingResult) { c ->
                    if (c.isPlaying) c.pause() else c.play()
                }
            }
            ACTION_NEXT -> {
                val pendingResult = goAsync()
                sendPlayerCommand(appContext, pendingResult) { it.seekToNextMediaItem() }
            }
            ACTION_PREVIOUS -> {
                val pendingResult = goAsync()
                sendPlayerCommand(appContext, pendingResult) { it.seekToPreviousMediaItem() }
            }
        }
    }

    companion object {
        const val ACTION_TOGGLE = "com.luckylearning.windtone.widget.TOGGLE"
        const val ACTION_NEXT = "com.luckylearning.windtone.widget.NEXT"
        const val ACTION_PREVIOUS = "com.luckylearning.windtone.widget.PREVIOUS"

        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        /** 服务端推送状态（主线程调用） */
        fun push(context: Context, title: String, artist: String, playing: Boolean, cover: Bitmap?) {
            WidgetState.current = WidgetState.Snapshot(title, artist, playing, cover)
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, MusicWidgetProvider::class.java))
            val views = buildViews(context, WidgetState.current)
            for (id in ids) manager.updateAppWidget(id, views)
        }

        /**
         * 丢掉常驻的封面位图。
         *
         * [WidgetState] 是 `object` 单例，那张 Bitmap 既不在任何 LRU 里、也不参与
         * `CoverRepository.trim()` —— 只有切歌时才会被替换，后台闲置时一直占着
         * （位图像素在 native）。内存紧张时由 `MusicApp.onTrimMemory` 调这里。
         * 不 `recycle()`：push 时已经把它交给 RemoteViews，系统侧有自己的副本。
         */
        fun dropCachedCover() {
            val cur = WidgetState.current
            if (cur.cover == null) return
            WidgetState.current = cur.copy(cover = null)
        }

        private fun buildViews(context: Context, snap: WidgetState.Snapshot): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_music)
            views.setTextViewText(
                R.id.widget_title,
                snap.title.ifEmpty { context.getString(R.string.player_not_playing) },
            )
            views.setTextViewText(R.id.widget_artist, snap.artist)
            if (snap.cover != null) {
                views.setImageViewBitmap(R.id.widget_cover, snap.cover)
            } else {
                views.setImageViewResource(R.id.widget_cover, R.drawable.ic_widget_music)
            }
            views.setImageViewResource(
                R.id.widget_toggle,
                if (snap.playing) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
            )
            // 无障碍：布局里只能写死「播放或暂停」，真正播起来必须跟着快照改成「暂停」。
            // 否则读屏永远念「播放或暂停」，视障用户没法判断下一次点击是播还是停 ——
            // 图标换了而描述没换，等于只对看得见的人有效。
            views.setContentDescription(
                R.id.widget_toggle,
                context.getString(if (snap.playing) R.string.cd_pause else R.string.cd_play),
            )

            // 整块信息区的兜底：普通地打开应用首页
            val openApp = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

            // 三块可点区域各去不同去处（批次 9.5-①③）：
            //   封面 → 播放页；歌名 → 曲库歌曲列表；歌手 → 歌单列表。
            // 以前整块信息区都只进首页，"点哪里都一样"等于三个按钮里有两个是废的。
            //
            // requestCode 必须各不相同：PendingIntent 的身份是
            // (requestCode, Intent) 的组合，但 `FLAG_UPDATE_CURRENT` 在
            // requestCode 相同时会用后一个覆盖前一个，最终三个区域全变成同一个跳转。
            views.setOnClickPendingIntent(R.id.widget_cover, entry(context, 21, AppShortcut.OPEN_PLAYER))
            views.setOnClickPendingIntent(R.id.widget_title, entry(context, 22, AppShortcut.OPEN_LIBRARY))
            views.setOnClickPendingIntent(R.id.widget_artist, entry(context, 23, AppShortcut.OPEN_PLAYLISTS))
            // 信息区的空白部分保留「打开应用」的兜底，避免标题很短时右侧一片死区
            views.setOnClickPendingIntent(R.id.widget_info, openApp)

            fun btn(action: String, requestCode: Int, viewId: Int) {
                val pi = PendingIntent.getBroadcast(
                    context, requestCode,
                    Intent(context, MusicWidgetProvider::class.java).setAction(action),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                views.setOnClickPendingIntent(viewId, pi)
            }
            btn(ACTION_PREVIOUS, 11, R.id.widget_prev)
            btn(ACTION_TOGGLE, 12, R.id.widget_toggle)
            btn(ACTION_NEXT, 13, R.id.widget_next)
            return views
        }

        /**
         * 小组件的深链 Intent。
         *
         * 复用启动器快捷方式那条通道（`AppShortcut.ACTION` + `EXTRA`），
         * 这样"待处理动作"只有一处消费逻辑 —— 否则小组件与快捷方式各有一套
         * 解析，迟早会出现一个能跳一个不能跳。
         */
        private fun entry(context: Context, requestCode: Int, action: String): PendingIntent =
            PendingIntent.getActivity(
                context, requestCode,
                Intent(context, MainActivity::class.java)
                    .setAction(AppShortcut.ACTION)
                    .putExtra(AppShortcut.EXTRA, action)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        private fun sendPlayerCommand(
            context: Context,
            pendingResult: PendingResult?,
            action: (MediaController) -> Unit,
        ) {
            widgetScope.launch {
                try {
                    val conn = connect(context, 5_000L) ?: return@launch
                    try {
                        action(conn.first)
                    } catch (t: Throwable) {
                        if (t is CancellationException) throw t
                    } finally {
                        runCatching { MediaController.releaseFuture(conn.second) }
                    }
                } finally {
                    runCatching { pendingResult?.finish() }
                }
            }
        }

        private suspend fun connect(
            context: Context,
            timeoutMs: Long,
        ): Pair<MediaController, ListenableFuture<MediaController>>? {
            val deferred = CompletableDeferred<MediaController>()
            val token = SessionToken(
                context,
                ComponentName(context, com.luckylearning.windtone.playback.PlaybackService::class.java),
            )
            val future = MediaController.Builder(context, token).buildAsync()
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
                    controller to future
                } else {
                    null
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                null
            } finally {
                if (!handedOff) {
                    runCatching { MediaController.releaseFuture(future) }
                }
            }
        }
    }
}

/** 最近一次推送的小部件状态（内存缓存，重挂载时复用） */
private object WidgetState {
    data class Snapshot(
        val title: String = "",
        val artist: String = "",
        val playing: Boolean = false,
        val cover: Bitmap? = null,
    )

    @Volatile
    var current: Snapshot = Snapshot()
}
