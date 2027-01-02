package com.luckylearning.windtone.voice

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.luckylearning.windtone.BuildConfig
import com.luckylearning.windtone.MainActivity
import com.luckylearning.windtone.MusicApp
import com.luckylearning.windtone.data.Prefs
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.diag.DiagLog
import com.luckylearning.windtone.playback.PlaybackService
import com.luckylearning.windtone.ui.loadFavorites
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 车机语音调试日志（内存环形缓冲，最多 40 条）。
 *
 * 车机上通常没法连 adb 看 logcat，调试面板（设置 → 播放 → 车机语音）读这里：
 * 每条记录「收到 / 参数 / 解析 / 执行 / 未找到 / 注册 / 状态」中的一环，
 * 对着小迪说一句后看哪一环断了即可定位问题。同时关键环节也会写入 [DiagLog]，
 * 随「诊断包」一起带走。
 */
object VoiceDebugLog {
    private const val MAX = 40
    private val fmt = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue() = SimpleDateFormat("HH:mm:ss", Locale.US)
    }
    private val lines = ArrayDeque<String>()

    /**
     * 语音调试日志总开关（默认关）。
     *
     * 关闭时不记录、不格式化时间、不写诊断日志，避免常驻调试开销；语音控制功能不受影响。
     * 由 [BydVoiceBridge.setDebugLoggingEnabled] 写入并在启动时从 Prefs 恢复。
     */
    @Volatile
    var enabled: Boolean = false
        private set

    /** 切换调试开关；关闭时顺带清空已收集的日志（避免旧日志占内存 / 混淆下次排查）。 */
    fun setEnabled(on: Boolean) {
        enabled = on
        if (!on) clear()
    }

    @Synchronized
    fun append(tag: String, msg: String) {
        if (!enabled) return
        val stamp = fmt.get()?.format(Date()).orEmpty()
        lines.addLast("$stamp [$tag] $msg")
        while (lines.size > MAX) lines.removeFirst()
    }

    @Synchronized
    fun snapshot(): List<String> = if (!enabled) emptyList() else lines.toList()

    @Synchronized
    fun clear() {
        lines.clear()
    }
}

/**
 * 车机语音（比亚迪小迪 / 酷我协议）的运行期桥接：
 *
 *  - 收广播 → 解析 → 转交 [PlaybackService] 执行（复用唯一 ExoPlayer，不新建播放器/服务）；
 *  - 向小迪注册本应用（`FUNCTION_UPDATE`）与同步当前播放状态（`NOTIFY_AUTOVOICE_CURRENT_STATE`）；
 *  - 调试面板用的模拟点歌 / 日志读取 / 手动重新注册。
 *
 * 所有对外方法都吞掉异常并写日志：语音是「锦上添花」的入口，不能因为它把播放服务弄崩。
 */
object BydVoiceBridge {

    /** 发给 PlaybackService 的内部 action（见 [PlaybackService.onStartCommand]） */
    const val ACTION_BYD_VOICE = "com.luckylearning.windtone.action.BYD_VOICE"

    const val EXTRA_TYPE = "windtone.voice.type"
    const val EXTRA_KEYWORD = "windtone.voice.keyword"
    const val EXTRA_ARTIST = "windtone.voice.artist"
    const val EXTRA_RAW_ACTION = "windtone.voice.action"

    /** 这次服务启动是由 startForegroundService 拉起的：服务需在 5 秒内进入前台占位 */
    const val EXTRA_FOREGROUND = "windtone.voice.fg"

    /** 会拉起/恢复播放的指令：后台必须走 startForegroundService + 前台占位 */
    private val PLAYBACK_COMMAND_TYPES = setOf(
        VoiceCommandType.SearchPlay,
        VoiceCommandType.Play,
        VoiceCommandType.TogglePlay,
        VoiceCommandType.PlayFavorite,
        VoiceCommandType.PlayRandom,
    )

    private const val PKG_AUTOVOICE = "com.byd.autovoice"
    private const val ACTION_FUNCTION_UPDATE = "com.byd.action.FUNCTION_UPDATE"
    private const val ACTION_NOTIFY_STATE = "com.byd.action.NOTIFY_AUTOVOICE_CURRENT_STATE"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var executorRef: BydVoiceExecutor<Song>? = null

    @Volatile
    private var lastReportKey: String? = null

    // ------------------------------------------------------------ 接收与分发

    /**
     * 广播接收器 / 中转 Activity 的统一入口。
     *
     * 解析后优先 `startService(PlaybackService)` 把指令交给服务（与开机后台起播同一条链路：
     * 播放器只在服务里创建）；服务启动失败（后台限制等）时退化为直接执行。
     */
    fun onVoiceIntentReceived(context: Context, action: String?, extras: Bundle?) {
        val app = context.applicationContext
        val map = extrasToMap(extras)
        VoiceDebugLog.append("收到", "action=${action ?: "(无)"}")
        if (map.isNotEmpty()) VoiceDebugLog.append("参数", BydVoiceProtocol.summarizeExtras(map))
        diag("收到 action=${action ?: "(无)"}")
        // 记录语音指令到达时的媒体音量：若之后听到的音量与设置不一致，
        // 可凭「语音指令前」与「起播后」两条记录判断是小迪改了系统音量还是本应用问题。
        logMediaVolume(app, "语音指令前")

        register(app)

        val command = BydVoiceProtocol.parse(action, map)
        if (command == null) {
            VoiceDebugLog.append("忽略", "未识别或缺少可执行参数")
            return
        }
        VoiceDebugLog.append("解析", describe(command))
        val needsPlayback = command.type in PLAYBACK_COMMAND_TYPES
        val serviceIntent = serviceIntent(app, command)
        val started = if (needsPlayback) {
            // 播放类指令必须走 startForegroundService：服务会立刻进入前台占位，
            // 否则后台 Media3 起播刷新通知时会被 Android 12+ 拦截（ForegroundServiceStartNotAllowedException）。
            // 若当前处于后台无豁免（如系统语音广播直接到接收器），下面会抛异常并转透明中转页。
            serviceIntent.putExtra(EXTRA_FOREGROUND, true)
            runCatching { ContextCompat.startForegroundService(app, serviceIntent) }.onFailure {
                VoiceDebugLog.append("转服务失败", it.message ?: it.javaClass.simpleName)
            }.isSuccess
        } else {
            runCatching { app.startService(serviceIntent) }.onFailure {
                VoiceDebugLog.append("转服务失败", it.message ?: it.javaClass.simpleName)
            }.isSuccess
        }
        if (!started) {
            // 后台接收器直接起前台服务会被系统拦截：改拉透明中转 Activity（类似 startActivity 类语音），
            // 让应用短暂处于前台，再由 Activity 合法地 startForegroundService。
            if (needsPlayback && context !is Activity) {
                val relay = Intent(app, BydVoiceRelayActivity::class.java)
                relay.action = action
                if (extras != null) relay.putExtras(extras)
                relay.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (runCatching { app.startActivity(relay) }.isSuccess) {
                    VoiceDebugLog.append("中转页", "后台无法起前台服务，交由透明页处理")
                    return
                }
            }
            // 直接执行兜底：引擎仍会通过 MediaController 拉起 PlaybackService
            executeCommand(app, command)
        }
    }

    /** 由 [PlaybackService.onStartCommand] 调用：在服务进程内执行已经解析好的指令。 */
    fun executeServiceIntent(context: Context, intent: Intent, onDone: (() -> Unit)? = null) {
        val command = commandFromIntent(intent)
        if (command == null) {
            VoiceDebugLog.append("忽略", "服务收到的语音指令缺少有效类型")
            onDone?.invoke()
            return
        }
        executeCommand(context.applicationContext, command, onDone)
    }

    private fun executeCommand(app: Context, command: VoiceCommand, onDone: (() -> Unit)? = null) {
        scope.launch {
            try {
                val musicApp = app as? MusicApp ?: return@launch
                // 不用 runCatching：它会连 CancellationException 一起吞掉，把取消误记成「执行失败」
                try {
                    executorFor(musicApp).execute(command)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    VoiceDebugLog.append("执行失败", t.message ?: t.javaClass.simpleName)
                    diag("执行失败 ${t.javaClass.simpleName}")
                }
            } finally {
                onDone?.invoke()
            }
        }
    }

    private fun executorFor(app: MusicApp): BydVoiceExecutor<Song> {
        executorRef?.let { return it }
        synchronized(this) {
            executorRef?.let { return it }
            val container = app.container
            val engine = container.playback
            val created = BydVoiceExecutor(
                actions = object : BydVoiceActions<Song> {
                    override fun playQueue(queue: List<Song>, startIndex: Int) {
                        engine.playQueue(queue, startIndex)
                        // 起播 1.5 秒后再记一次音量（覆盖小迪说「好了…」前后改系统音量的情况）
                        if (VoiceDebugLog.enabled) {
                            Handler(Looper.getMainLooper()).postDelayed(
                                { logMediaVolume(app, "语音起播 ${queue.size} 首后") },
                                1500L,
                            )
                        }
                    }
                    override fun playShuffled(songs: List<Song>) = engine.playShuffled(songs)
                    override fun play() {
                        if (hasQueue(app)) engine.play() else engine.startPlaybackInBackground()
                    }
                    override fun pause() = engine.pause()
                    override fun togglePlay() {
                        if (hasQueue(app)) engine.togglePlay() else engine.startPlaybackInBackground()
                    }
                    override fun next() = engine.next()
                    override fun previous() = engine.previous()
                    override fun openApp() = launchMainUi(app)
                },
                corpus = { container.playbackStore.loadVisibleSongs() },
                favorites = { loadFavorites(container.db) },
                titleOf = { it.title },
                artistOf = { it.artistOrUnknown },
                // 本地曲库没命中时的在线兜底（本地优先）；未导入音源脚本时它会安静返回空列表
                onlineSearch = { keyword, artist ->
                    VoiceOnlineSearch.search(app, keyword, artist) { msg ->
                        if (VoiceDebugLog.enabled) {
                            VoiceDebugLog.append("在线", msg)
                            diag(msg)
                        }
                    }
                },
                onLog = { msg ->
                    if (VoiceDebugLog.enabled) {
                        VoiceDebugLog.append("执行", msg)
                        diag(msg)
                    }
                },
                onNotFound = { name -> showToast(app, "没有找到「$name」，未开始播放") },
            )
            executorRef = created
            return created
        }
    }

    private fun hasQueue(app: MusicApp): Boolean {
        val engine = app.container.playback
        val count = engine.controller?.mediaItemCount ?: 0
        return count > 0 || engine.player.value.current != null
    }

    private fun serviceIntent(context: Context, command: VoiceCommand): Intent =
        Intent(context, PlaybackService::class.java).apply {
            action = ACTION_BYD_VOICE
            putExtra(EXTRA_TYPE, command.type.name)
            command.keyword?.let { putExtra(EXTRA_KEYWORD, it) }
            command.artist?.let { putExtra(EXTRA_ARTIST, it) }
            command.action?.let { putExtra(EXTRA_RAW_ACTION, it) }
        }

    private fun commandFromIntent(intent: Intent): VoiceCommand? {
        val type = runCatching { VoiceCommandType.valueOf(intent.getStringExtra(EXTRA_TYPE).orEmpty()) }
            .getOrNull() ?: return null
        return VoiceCommand(
            type = type,
            keyword = intent.getStringExtra(EXTRA_KEYWORD),
            artist = intent.getStringExtra(EXTRA_ARTIST),
            action = intent.getStringExtra(EXTRA_RAW_ACTION),
        )
    }

    // ------------------------------------------------------------ 向小迪注册 / 状态上报

    /**
     * 向小迪（`com.byd.autovoice`）声明「我是可控制音乐应用」。
     *
     * 仅车机版（`BuildConfig.BYD_IOT`）发送；`EXTRA_SERVICE_NAME` 指向本应用唯一的播放服务，
     * 便于车机把媒体控制命令送回来。
     */
    fun register(context: Context) {
        if (!BuildConfig.BYD_IOT) return
        runCatching {
            val app = context.applicationContext
            val intent = Intent(ACTION_FUNCTION_UPDATE).setPackage(PKG_AUTOVOICE).apply {
                putExtra("EXTRA_PACKAGE_NAME", app.packageName)
                putExtra("EXTRA_APPLICATION_TYPE", "MUSIC")
                putExtra("ISCONTROL", "true")
                putExtra("EXTRA_SERVICE_NAME", "${app.packageName}/${PlaybackService::class.java.name}")
            }
            app.sendBroadcast(intent)
            VoiceDebugLog.append("注册", "已向小迪注册：${app.packageName}")
        }.onFailure {
            VoiceDebugLog.append("注册失败", it.message ?: it.javaClass.simpleName)
        }
    }

    /**
     * 把当前曲目 / 播放态同步给车机界面。
     *
     * 字段名与参考实现一致（`EXTRA_PALY_STATE` 是车机侧约定的拼写，不能「修正」）。
     * 仅车机版发送；相同 (播放态, 歌名, 歌手) 不重复发，避免状态回调风暴。
     */
    fun reportState(context: Context, playing: Boolean, title: String?, artist: String?) {
        if (!BuildConfig.BYD_IOT) return
        val t = title?.trim().orEmpty()
        if (t.isEmpty()) return
        val a = artist?.trim().orEmpty()
        val key = "${if (playing) 1 else 0}|$t|$a"
        if (key == lastReportKey) return
        lastReportKey = key
        runCatching {
            val app = context.applicationContext
            val intent = Intent(ACTION_NOTIFY_STATE).setPackage(PKG_AUTOVOICE).apply {
                putExtra("EXTRA_PACKAGE_NAME", app.packageName)
                putExtra("EXTRA_PALY_STATE", if (playing) 1 else 0)
                putExtra("EXTRA_PROGRAM_NAME", t)
                putExtra("EXTRA_PROGRAM_TAGS", a)
                putExtra("EXTRA_APPLICATION_TYPE", 1)
            }
            app.sendBroadcast(intent)
            VoiceDebugLog.append("状态", "playing=$playing 歌名=$t 歌手=$a")
        }
    }

    /** 服务销毁时清掉状态去重缓存，下次服务重建后同曲同态仍会重新上报。 */
    fun onServiceDestroyed() {
        lastReportKey = null
    }

    // ------------------------------------------------------------ 调试面板

    /**
     * 发一条与真实车机同构的点歌广播（`com.byd.action.AUTOVOICE_SEARCH`）。
     *
     * 输入支持「歌名-歌手」或「歌名 歌手」两种写法；只发给自己这个包，
     * 完整走「接收器 → 解析 → 服务 → 播放器」链路，用来在车上自检。
     */
    fun sendTestSearch(context: Context, raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        var name = text
        var artist = ""
        val dash = text.indexOf('-')
        if (dash > 0 && dash < text.length - 1) {
            name = text.substring(0, dash).trim()
            artist = text.substring(dash + 1).trim()
        } else {
            val parts = text.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (parts.size >= 2) {
                name = parts.first()
                artist = parts.drop(1).joinToString(" ")
            }
        }
        runCatching {
            val app = context.applicationContext
            val intent = Intent(BydVoiceProtocol.ACTION_BYD_SEARCH).setPackage(app.packageName).apply {
                putExtra(BydVoiceProtocol.EXTRA_BYD_KEYWORDS, name)
                if (artist.isNotEmpty()) putExtra(BydVoiceProtocol.EXTRA_BYD_ARTIST, artist)
            }
            app.sendBroadcast(intent)
            VoiceDebugLog.append("自检", "已发出测试广播：$name${if (artist.isEmpty()) "" else " / $artist"}")
        }.onFailure {
            VoiceDebugLog.append("自检失败", it.message ?: it.javaClass.simpleName)
        }
    }

    fun recentLogs(): List<String> = VoiceDebugLog.snapshot()

    fun clearLogs() = VoiceDebugLog.clear()

    fun isCarBuild(): Boolean = BuildConfig.BYD_IOT

    /** 语音调试日志是否开启（设置页开关状态） */
    fun isDebugLoggingEnabled(): Boolean = VoiceDebugLog.enabled

    /**
     * 开关车机语音调试日志：落盘到 [Prefs.carVoiceDebug] 并立即生效。
     *
     * 关闭时清空已收集日志并停止后续记录；语音点歌 / 控制链路始终正常，不受此开关影响。
     */
    fun setDebugLoggingEnabled(context: Context, enabled: Boolean) {
        runCatching {
            val app = context.applicationContext
            Prefs(app).carVoiceDebug = enabled
            VoiceDebugLog.setEnabled(enabled)
            if (enabled) {
                VoiceDebugLog.append("调试", "已开启语音调试日志")
                DiagLog.log("VOICE", "语音调试已开启")
            }
        }
    }

    /** 只在调试开关开启时写诊断包里的 VOICE 流水，避免常驻诊断开销 */
    private fun diag(msg: String) {
        if (VoiceDebugLog.enabled) DiagLog.log("VOICE", msg)
    }

    // ------------------------------------------------------------ 工具

    private fun launchMainUi(context: Context) {
        runCatching {
            context.startActivity(
                Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                },
            )
            VoiceDebugLog.append("打开", "已拉起主界面")
        }.onFailure {
            VoiceDebugLog.append("打开失败", it.message ?: it.javaClass.simpleName)
        }
    }

    private fun showToast(context: Context, text: String) {
        runCatching {
            Handler(Looper.getMainLooper()).post {
                runCatching { Toast.makeText(context.applicationContext, text, Toast.LENGTH_LONG).show() }
            }
        }
    }

    /** 读当前媒体音量并写进语音调试日志 / 诊断日志（只读，不修改系统音量） */
    private fun logMediaVolume(context: Context, stage: String) {
        if (!VoiceDebugLog.enabled) return
        runCatching {
            val am = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                ?: return
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val msg = "$stage：媒体音量 $cur/$max"
            VoiceDebugLog.append("音量", msg)
            diag("音量 $msg")
        }
    }

    @Suppress("DEPRECATION")
    private fun extrasToMap(extras: Bundle?): Map<String, Any?> {
        if (extras == null) return emptyMap()
        val out = LinkedHashMap<String, Any?>()
        for (key in extras.keySet()) {
            // Bundle.get 在 API 33 标记 deprecated，但这里是「不知道类型、原样取任意 extra」，
            // typed getter 做不到；语音广播的 extras 也不含可反序列化对象。
            out[key] = runCatching { extras.get(key) }.getOrNull()
        }
        return out
    }

    private fun describe(command: VoiceCommand): String = buildString {
        append("type=").append(command.type.name)
        command.keyword?.takeIf { it.isNotEmpty() }?.let { append(" 关键词=").append(it) }
        command.artist?.takeIf { it.isNotEmpty() }?.let { append(" 歌手=").append(it) }
        command.action?.let { append(" action=").append(it) }
    }
}
