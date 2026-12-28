package com.luckylearning.windtone.ui
import com.luckylearning.windtone.state.PlaybackProgress
import com.luckylearning.windtone.state.PlayMode
import com.luckylearning.windtone.state.playModeOf
import com.luckylearning.windtone.state.OverlayUiState
import com.luckylearning.windtone.state.PlayerUiState
import com.luckylearning.windtone.lyrics.LyricSource
import com.luckylearning.windtone.data.online.source.OnlineTrack

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import com.luckylearning.windtone.overlay.ForegroundAppDetector
import android.widget.Toast
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luckylearning.windtone.R
import androidx.core.view.WindowCompat
import com.luckylearning.windtone.data.AudioInspector
import com.luckylearning.windtone.data.CoverRepository
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.OverlayPreset
import com.luckylearning.windtone.data.PlayerPane
import com.luckylearning.windtone.data.SongFacts
import com.luckylearning.windtone.data.overlayPresetLabel
import com.luckylearning.windtone.state.overlayPresetParams
import com.luckylearning.windtone.ui.pressScale
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.LocalLowPerformance
import com.luckylearning.windtone.ui.theme.LocalSmoothFlags
import com.luckylearning.windtone.ui.theme.MotionPrefs
import com.luckylearning.windtone.ui.theme.motionMs
import com.luckylearning.windtone.ui.theme.adaptiveDensity
import com.luckylearning.windtone.ui.theme.adaptiveFormFactor
import com.luckylearning.windtone.ui.theme.windShadow
import com.luckylearning.windtone.ui.theme.windActionGradientBrush
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** 车载模式：歌词态无操作多久后收起顶栏 / 控制键 / 状态行（毫秒） */
private const val CAR_IMMERSIVE_DELAY_MS = 5_000L

/**
 * 信息页数据在「翻页落位 + 让出一帧」之后还要再等这么久才开始查（毫秒）。
 *
 * 不是为了省事，而是把这条链排到落位动画与它引发的那次重组之后：音频参数解析要
 * 解 3 秒 PCM 做 FFT（云盘曲目还会走网络），和落位动画抢核会直接掉帧。
 * 120ms 足够覆盖一次 16ms 帧 + 重组 + 布局，用户也感知不到（页面本来就有内容）。
 */
private const val INFO_FACTS_DELAY_MS = 120L

/**
 * 车机播放页的控制键尺寸（v1.1.23 收紧）。
 *
 * 原先是 112 / 96 / 76 —— 三个键占掉将近 120dp 高度，歌词区被压得很扁，
 * 用户的原话是「不要播放按钮的占高度」。现在整排压到 64~76dp：
 * 触控目标仍在 64dp 以上（行车中按得中），但纵向只占原来的一半。
 */

@Composable
fun PlayerScreen(
    state: PlayerUiState,
    /** 悬浮窗那 50 项（v1.3.35 拆出）；播放页只在「更多 → 悬浮窗」两处读它 */
    overlay: OverlayUiState = OverlayUiState(),
    progressFlow: StateFlow<PlaybackProgress>,
    onClose: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    /** N2：相对快进 / 快退（毫秒，可负）；播放页 ±10 / ±15 按钮 */
    onSeekBy: (Long) -> Unit = {},
    onCyclePlayMode: () -> Unit,
    onLyricOffset: (Int) -> Unit,
    onResetLyricOffset: () -> Unit,
    /**
     * 长按歌词行校准偏移（批次 10.4-②）。
     *
     * 用户听到「现在正唱这一句」时直接长按那一行，由「该行时间戳 − 当前播放位置」
     * 反算出需要的偏移**绝对值**，一次到位；比让他自己按十几次 ±100ms 靠谱得多。
     * 增量的 [onLyricOffset] 留着做微调（弹层里那对按钮）。
     */
    onLyricOffsetAbsolute: (Int) -> Unit = {},
    /**
     * 播放页中部停在第几页（v1.2.55：信息 / 图片 / 歌词）。
     *
     * 由引擎持有并落盘：以前是布尔（歌词 / 封面）而且用 `remember`，每次进播放页
     * 都重置回默认页 —— 用户会以为翻页没记住。现在三页都记住，下次进来还在原页。
     */
    onPlayerPane: (PlayerPane) -> Unit = {},
    /**
     * 读取「歌曲信息」页的**轻量**派生数据（歌单归属 / 播放统计 / 标签）。
     *
     * 只在信息页真正可见时调用一次：这几张表没必要为了「可能翻过去」而提前查。
     */
    loadSongFacts: suspend (Song) -> SongFacts = { SongFacts() },
    /**
     * 读取「歌曲信息」页的**重量**派生数据：音频技术参数（开 MediaExtractor，
     * 无损容器还要解码 3 秒 PCM 判假无损）。
     *
     * 单独一路、在轻量数据落地后才调 —— 它和首帧渲染 / 翻页动画抢资源最狠。
     */
    loadSongAudioInfo: suspend (Song) -> AudioInspector.Info? = { null },
    /**
     * 评论区需要从曲库 Song 取回在线曲的源内原始信息（hash / songmid 等）。
     * 本地曲由 ViewModel 直接返回 null，评论页显示「不支持评论」。
     */
    onResolveOnlineTrack: suspend (Song) -> OnlineTrack? = { null },
    /**
     * true = 作为宽屏右栏的**面板**（平板双栏）；false = 手机上的全屏覆盖层。
     * 面板态没有「收起播放页」这回事——它本来就不是盖上去的，箭头点了没反应。
     */
    pane: Boolean = false,
    onLyricScale: (Float) -> Unit,
    onShowQueue: () -> Unit,
    onSleep: (Int) -> Unit,
    onSleepEndOfSong: () -> Unit,
    onSleepEndOfAlbum: () -> Unit,
    onSleepEndOfQueue: () -> Unit,
    onSleepAfterSongs: (Int) -> Unit,
    onCancelSleep: () -> Unit,
    onExportLyrics: (android.net.Uri) -> Unit,
    /** 搜索歌词选中：stableKey + 正文，由引擎立即替换并持久化；返回是否应用到当前曲 */
    onApplySearchedLyrics: (String, String) -> Boolean = { _, _ -> false },
    /** 恢复自动获取的歌词 */
    onClearSearchedLyrics: (String) -> Unit = {},
    onShowAudioInfo: () -> Unit = {},
    /** 加入指定列表：把当前曲交给主界面的 AddToPlaylistSheet */
    onAddToPlaylist: (Song) -> Unit = {},
    /** 信息页「所在列表」点了某一枚标签：收起播放页并跳到那份列表（本地歌单 / 在线订阅 / 我的收藏） */
    onOpenSongList: (SongListTarget) -> Unit = {},
    /** 下载当前在线曲到下载目录（v1.3.76） */
    onDownloadSong: () -> Unit = {},
    /** 播放设置里切换在线起始音质 */
    onOnlineQuality: (String) -> Unit = {},
    /** 播放设置里换个源重播当前在线曲 */
    onSwitchSource: () -> Unit = {},
    /**
     * 悬浮歌词的快捷入口（播放设置弹层 → 歌词分组）。
     *
     * 原先只有「设置 → 歌词 → 桌面悬浮歌词」一个入口，藏在三级菜单里——
     * 功能再好，用户找不到就等于没有。这里给一个顺手就能碰到的地方。
     */
    canDrawOverlay: Boolean = false,
    onLyricOverlay: (Boolean) -> Unit = {},
    /**
     * 套用悬浮歌词样式预设（v1.1.78，速选面板 → FR-03）。
     * 直通 PlayerActions.applyOverlayPreset（`by` 委托），这里只透传。
     */
    onApplyOverlayPreset: (OverlayPreset) -> Unit = {},
    /** 速选面板「更多设置…」：打开设置页（MainScreen 负责具体导航） */
    onOpenSettings: () -> Unit = {},
    // 车载沉浸态下常驻歌名行右侧的红心需要自己知道收藏状态并触发切换，
    // 手机版歌名在顶栏、不带红心，这两个参数在手机模式下不会被用到。
    isFavorite: Boolean = false,
    onToggleFavorite: (Song) -> Unit = {},
    /** 「不喜欢」唯一入口：只作用于完整播放页当前歌曲 */
    isDisliked: Boolean = false,
    dislikeChecking: Boolean = false,
    onToggleDisliked: () -> Unit = {},
    /**
     * 播放页是否可以消费返回键。
     *
     * 设置 / 报告等覆盖层可以在播放页之上打开（悬浮窗速选 →「更多设置」），
     * 这时返回必须先关覆盖层，不能让播放页的沉浸态 handler 把它吃掉。
     */
    backEnabled: Boolean = true,
) {
    // 中部三页（v1.2.55）：信息 / 图片 / 歌词。状态在引擎里（落盘，跨会话保留），
    // 这里只是个只读视图 + 回调。showLyrics 仍被沉浸态、屏幕常亮、顶栏图标判断复用 ——
    // 只有歌词页需要「一屏全是字」的那套行为，信息页与图片页保持完整界面。
    //
    // ⚠️ 视觉锚点必须是**本地 snapshot 状态**，不能直接用 state.playerPane：
    // 三页相位在 `Modifier.offset{}` 的 lambda 里算，那是 layout 阶段；而
    // StateFlow → collectAsStateWithLifecycle → 重组要等下一帧。翻页动画结束时
    // `offset.snapTo(0f)` 当帧就生效，页号却还停在旧页 —— 中间会画出「位移已归零、
    // 锚点还是旧页」的一帧旧页回闪（v1.2.56 真机反馈「左右滑屏幕闪一下」）。
    // 本地 IntState 在 layout 阶段读，和位移写在同一个快照事务里，同帧一起重排。
    val visualPaneState = remember { mutableIntStateOf(state.playerPane) }
    val currentPane = PlayerPane.of(visualPaneState.intValue)
    val showLyrics = currentPane == PlayerPane.LYRICS

    // 所有改页入口统一走这里：**先写视觉锚点（同帧），再落盘**。
    // 顺序不能反，也不能把写锚点推迟到 StateFlow 回流之后 —— 那正是闪烁的来源。
    // state.playerPane 的写入口目前全部收敛在本函数（引擎里不主动改页号），
    // 因此不需要再用 LaunchedEffect 把回流值同步回来；若以后新增外部入口，
    // 必须同时写 visualPaneState，否则相位锚点会与持久化状态脱节。
    fun selectPane(target: PlayerPane) {
        visualPaneState.intValue = target.index
        onPlayerPane(target)
    }

    // 外部入口（openPlayer 归位到封面页、切歌归位）改页号时，把视觉锚点拉回来。
    // 只在值真的不同时写：翻页走 selectPane 已经先写了锚点，StateFlow 回流时
    // 两个值相等，这里不会触发任何写入，也就不会和翻页动画抢帧。
    LaunchedEffect(state.playerPane) {
        if (visualPaneState.intValue != state.playerPane) {
            visualPaneState.intValue = state.playerPane
        }
    }

    var showOptions by remember { mutableStateOf(false) }
    // 悬浮窗样式速选面板（v1.1.78）：从播放设置弹层的「悬浮窗样式」行打开
    var showOverlayStyle by remember { mutableStateOf(false) }
    // v1.3.84 歌词设置独立弹层：播放选项的「歌词设置」行 / 底部「歌词设置」胶囊打开
    var showLyricSetup by remember { mutableStateOf(false) }
    var showEq by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var showLyricsSearch by remember { mutableStateOf(false) }
    // 歌曲评论（只读）：洛雪同款独立页，盖在播放页之上；车机版同样有入口
    var showComments by remember { mutableStateOf(false) }
    var commentTrack by remember { mutableStateOf<OnlineTrack?>(null) }
    val commentScope = rememberCoroutineScope()
    // 长按歌词行校准偏移：存「该行时间戳 to 按下时的播放位置」。
    // 刻意在按下瞬间把位置**快照**下来，而不是让弹窗每 250ms 读一次进度——
    // 否则用户盯着弹窗读数字的那几秒里，"当前要设成多少"一直在跳。
    var offsetCalibrate by remember { mutableStateOf<Pair<Long, Long>?>(null) }

    // 播放模式（顺序 / 列表循环 / 单曲循环 / 随机）—— 4 个档位共用下面控制区的一个按钮
    val playMode = playModeOf(state.repeatMode, state.shuffle)
    // 模式名要在 LaunchedEffect 里用，而后者不是组合上下文，先在此处解析。
    val playModeLabel = playMode.displayName()
    var modeHint by remember { mutableStateOf("") }
    var modeHintVisible by remember { mutableStateOf(false) }
    var lastPlayMode by remember { mutableStateOf(playMode) }
    // 切换后浮出模式名 ~1.4s，避免只靠图标让人猜当前是哪一档
    LaunchedEffect(playMode) {
        if (playMode == lastPlayMode) return@LaunchedEffect
        lastPlayMode = playMode
        modeHint = playModeLabel
        modeHintVisible = true
        delay(1400)
        modeHintVisible = false
    }

    val lyricsExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri -> if (uri != null) onExportLyrics(uri) }

    // ------------------------------------------------------ 沉浸态（手机 + 车机）
    //
    // 歌词态 5 秒无触摸 → 收起顶栏 / 控制键行 / 底部状态行；保留歌名行（含红心）
    // + 歌词 + 进度条 + 时间，把纵向空间全让给歌词（见 docs/ui ⑫D 屏）。
    // 2026-10-20 用户确认：沉浸态不是车机专属，手机版歌词态同样生效。
    //
    // 计时模型：把「最后一次用户操作时刻」记在 [lastActionAt]，
    // 再让协程睡满 5 秒后把 [immersive] 置真。三处状态的分工：
    //  · [lastActionAt]：所有交互（点按钮 / 触摸屏幕 / 按返回）统一刷新的时间戳，
    //    它一变就重启下面那个 delay；
    //  · [showLyrics]：封面态本身就以封面为主要视觉，不收起，切回歌词态时重新计时；
    //  · [immersiveOn]：由协程置真、由交互置假，保证「任意触摸立即恢复」。
    var lastActionAt by remember { mutableLongStateOf(0L) }
    var immersiveOn by remember { mutableStateOf(false) }
    val immersive = showLyrics && immersiveOn

    // v1.1.98：车机版所有「块头」尺寸统一取自 CarMetrics。
    // UI v2 阶段七：提到布局查表之前，让尺寸也能进 PlayerLayoutSpec 一次算好。
    val carM = rememberCarMetrics()
    // UI v2 阶段五：播放页所有「是不是车机版式」的决策收成一张表，
    // 结果来自主题根部注入的统一判据（含设备识别），不再只看手拨的 carMode。
    // 定义在最前面，保证下面 LaunchedEffect / 手势 / 控制行都能读到。
    val layoutSpec = PlayerLayoutSpec.from(adaptiveFormFactor(), adaptiveDensity(), carM)
    // 流畅模式细分标志：播放页只读取一次，随主题根部的 CompositionLocal 重组。
    val smooth = LocalSmoothFlags.current

    /** 任意交互：立刻退出沉浸态，并让 5 秒从头计起 */
    val keepAwake: () -> Unit = {
        immersiveOn = false
        lastActionAt = System.currentTimeMillis()
    }

    /**
     * 只重置空闲计时、不退出沉浸态（v1.3.100）：
     * 歌名行的收藏 / 不喜欢点击时只刷新空闲计时。v1.3.104 起沉浸态不再显示这两颗按钮，
     * 完整界面里点它们仍走这里，避免把用户当前界面状态重置掉。
     */
    val resetIdleTimer: () -> Unit = {
        lastActionAt = System.currentTimeMillis()
    }

    // ------------------------------------------------------ 中部手势（v1.2.55 三页翻页）
    //
    // 中部是三张横排的页：歌曲信息 / 图片 + 单行歌词 / 歌词。左右滑翻页；
    // 首尾两页再往外滑才切歌（切完回图片页）。纵向整根轴留给歌词滚动，
    // 不再有「上下滑切歌」——理由见 PlayerSwipe 的文件头注释。
    //
    // 偏移量只服务横向跟手；顶栏与底部控制行不跟着晃。
    //
    // ⚠️ 作用域必须在组合期取一次：手势回调不是挂起函数，而 snapTo / animateTo 是，
    //    在 modifier 内部每次重组新建 scope 会让进行中的回弹动画被取消。
    val swipeScope = rememberCoroutineScope()
    val swipeOffset = remember { Animatable(0f) }

    // 打开播放页时先只组合当前页，等展开动画结束再装上另外两页：
    // 首次进播放页若三页同时组合（信息页整列 + 唱片 + 歌词 LazyColumn），
    // 动画起手几帧主线程要一次性做完三页组合/测量，实测是「点播放条进播放页卡一下」
    // 的主要来源。滑动/翻页手势一开始就立刻补齐（paneDragActive），横滑不会闪空页。
    var otherPanesReady by remember { mutableStateOf(false) }
    val paneDragActive by remember { derivedStateOf { swipeOffset.value != 0f } }
    val renderAllPanes = otherPanesReady || paneDragActive
    LaunchedEffect(Unit) {
        if (smooth.navInstant) {
            // 即时展开：不等待 260ms 转场，下一帧就把其余页装上，避免横滑切页时目标页还没组合。
            withFrameNanos { }
            otherPanesReady = true
            return@LaunchedEffect
        }
        // 展开动画时长与 NavigationMotion.enterSheetUp 一致；多留一帧余量
        delay(MotionPrefs.ms(AppVisual.Motion.BaseMs + 40) + 32L)
        otherPanesReady = true
    }

    // 进入车载模式且停在播放页时，先给满 5 秒再考虑收起
    LaunchedEffect(layoutSpec.isCar) {
        if (layoutSpec.isCar) keepAwake()
    }

    // 手机版同样有沉浸态：进入 / 切回歌词态时把计时起点重新种下。
    // 否则 lastActionAt 恒为 0，手机端没人碰过屏幕就永远不会开始倒数。
    LaunchedEffect(showLyrics) {
        if (showLyrics) lastActionAt = System.currentTimeMillis()
    }

    // 空闲 5 秒 → 收起。
    //
    // ⚠️ 2026-10-31：key **不能**带 [lastActionAt]。写在 key 里的状态是在组合期
    // 求值的，等于把它的「读取」登记进 PlayerScreen 自己的 recompose scope ——
    // 而下面那个 pointerInput 每次指针 move 事件（60~120Hz）都会写它，结果就是
    // 在车机上滚一下歌词、拖一下进度条，每一帧都把整个播放页重组一遍
    // （侧栏按钮、歌词 LazyColumn、黑胶 Canvas、进度条控制行全跟着重走组合+测量）。
    //
    // 改成 snapshotFlow 在协程里读（不触发重组）+ collectLatest（新值到来取消
    // 上一段，正好等价于原来 LaunchedEffect 重启的语义）。
    LaunchedEffect(showLyrics) {
        if (!showLyrics) return@LaunchedEffect
        snapshotFlow { lastActionAt }.collectLatest { at ->
            if (at <= 0L) return@collectLatest
            delay(CAR_IMMERSIVE_DELAY_MS)
            immersiveOn = true
        }
    }

    // 沉浸态下按返回：先恢复完整界面，而不是直接收起播放页（手机 / 车机一致）。
    // enabled 只在沉浸态为真，其余情况不拦截，交给上层原有的返回逻辑。
    // 覆盖层（设置等）盖在上面时 backEnabled=false，让覆盖层先消费。
    BackHandler(enabled = immersive && backEnabled) { keepAwake() }

    // ---------------------------------------------------------- 音量手势
    val appContext = LocalContext.current.applicationContext
    val audioManager = remember(appContext) {
        appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    val maxVolume = remember(audioManager) {
        audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    }
    var volumePercent by remember { mutableStateOf<Int?>(null) }
    var volumeTick by remember { mutableIntStateOf(0) }
    var volumeAccum by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(volumeTick) {
        if (volumeTick > 0) {
            delay(1200)
            volumePercent = null
        }
    }

    @Suppress("UNUSED_VARIABLE")
    val onVolumeDelta: (Float) -> Unit = { delta ->
        volumeAccum += delta
        val steps = volumeAccum.toInt()
        if (steps != 0) {
            volumeAccum -= steps
            val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            val next = (current + steps).coerceIn(0, maxVolume)
            if (next != current) {
                runCatching { audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0) }
            }
            volumePercent = next * 100 / maxVolume
            volumeTick++
        }
    }

    val song = state.current

    // 评论页开着时切歌：重新取新曲的源内信息，避免停留上一首的评论
    LaunchedEffect(song?.stableKey) {
        if (!showComments) return@LaunchedEffect
        val current = song ?: return@LaunchedEffect
        commentTrack = onResolveOnlineTrack(current)
    }
    // 顶层只「收集」不「读取」：State 对象可以安全地传给子组件，
    // Compose 的失效是跟着 .value 的读取点走的，所以播放页本身不会随进度重组，
    // 只有真正读它的进度条 / 时间文字 / 歌词面板会重组。
    val progressState = progressFlow.collectAsStateWithLifecycle()

    // ------------------------------------------------------ 歌曲信息页数据（v1.2.55 / v1.2.57 分段）
    //
    // 只在信息页真正可见时拉一次：为了「可能翻过去」提前查是纯浪费。
    // `remember` 的 key 用 stableKey —— 换歌时旧数据自动作废，不会把上一首的
    // 播放次数挂在新歌名下。
    //
    // ⚠️ v1.2.57：数据分两段，且**不许在第一时间开始**。
    //   · 第一段（歌单 / 统计 / 标签）只查库与 Prefs，几十毫秒，先让页面有内容；
    //   · 第二段（音频参数 + 假无损频谱）要开 MediaExtractor、解 3 秒 PCM 做 FFT，
    //     云盘曲目还会触发网络 Range。它是翻到信息页那一下卡顿的主因，所以：
    //     ① 等横向位移归零（翻页动画落位）—— 点击跳页时本来就是 0，不额外等；
    //     ② 再让一帧，把首帧画完（进播放页就停在信息页时，effect 早于首帧渲染）；
    //     ③ 再延迟 [INFO_FACTS_DELAY_MS]，把落位后的那次重组也排开；
    //     ④ 最后才在后台低优先级线程上解析（见 `PlayerViewModel.loadSongAudioInfo`）。
    var songFacts by remember(song?.stableKey) { mutableStateOf<SongFacts?>(null) }
    LaunchedEffect(song?.stableKey, currentPane) {
        val s = song ?: return@LaunchedEffect
        if (currentPane != PlayerPane.INFO) return@LaunchedEffect

        // 翻回已经加载过的歌：轻量数据还在，只补可能没拿到的音频参数。
        // 缓存命中时这步几乎立即返回，不必再等落位 / 延迟。
        val cached = songFacts
        if (cached != null) {
            if (cached.audio == null) songFacts = cached.copy(audio = loadSongAudioInfo(s))
            return@LaunchedEffect
        }

        snapshotFlow { swipeOffset.value }.first { it == 0f }
        withFrameNanos { }
        delay(INFO_FACTS_DELAY_MS)

        val light = loadSongFacts(s)
        songFacts = light
        songFacts = light.copy(audio = loadSongAudioInfo(s))
    }

    // G6：看歌词时屏幕常亮。Compose foundation 的 Modifier.keepScreenOn 在本 BOM 下解析不到，
    // 改挂 View.keepScreenOn；切回封面 / 离开组合时还原。
    val keepScreenView = LocalView.current
    DisposableEffect(showLyrics) {
        val previous = keepScreenView.keepScreenOn
        keepScreenView.keepScreenOn = showLyrics
        onDispose { keepScreenView.keepScreenOn = previous }
    }
    // v1.3.84：手机播放页不再强制深色，与主界面共用外层主题；只按背景亮度调系统栏图标色。
    // 弹层（播放设置 / 歌词设置 / 均衡器 / 歌词搜索）仍挂在这层外面，同样跟随外层主题。
    PlayerSystemBars(isCar = layoutSpec.isCar)
    val scheme = MaterialTheme.colorScheme
    val darkPlayer = isDarkPlayerTheme(scheme.background)
    // 渐变每次重组都新建（1 个 List + 2 次 lerp + 1 个 Brush），按配色缓存住；
    // 流畅模式关闭渐变后改为纯色画刷，省掉整屏渐变逐像素插值。
    val fxOff = smooth.fxOff
    val bgBrush = remember(scheme, darkPlayer, fxOff) {
        if (fxOff) SolidColor(scheme.background)
        else Brush.verticalGradient(colors = playerBgStops(scheme.background, scheme.primary, darkPlayer))
    }
    Box(Modifier.fillMaxSize()) {
        // 手机：封面模糊铺满，再压一层与主题同向的遮罩，保证歌词可读。
        // 车机：保持原来的不透明主题渐变，不改布局。
        // 半透明背景会把底下的歌曲列表透出来（v3.0.1），所以车机这条必须不透明。
        if (layoutSpec.isCar) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(bgBrush)
            )
        } else {
            PlayerCoverBackdrop(song)
        }

        Column(
            modifier = Modifier
                // 车机：只撑满高度（宽度交给 widthIn 约束，再由 align 居中）；
                // 手机：撑满整个屏幕，行为与改动前完全一致。
                .then(
                    if (layoutSpec.fillHeightOnly) Modifier.fillMaxHeight() else Modifier.fillMaxSize()
                )
                .statusBarsPadding()
                // ⚠️ 不加 navigationBarsPadding：宿主 MainScreen 已经让出过一次
                // bottomSafe（系统导航栏与车机 Dock 取大值），这里再让一次就是
                // **双重让位** —— 沉浸态的进度条 / 时间会悬在 Dock 上方一大截
                // （2026-10-18 用户反馈「进度条及歌曲名应移到最下面」，模拟器实测撞上）。
                // 顶部没有对应预留，statusBarsPadding 保留。
                // 触摸空白处（未被任何子控件消费）立刻退出沉浸态并重新计时；
                // 落在按钮 / 进度条 / 歌词行等子控件上的触摸只重置计时、不退出，
                // 否则会在抬手前重排收掉歌名行，把收藏 / 不喜欢的点击一起丢掉（v1.3.100）。
                // 只观察不消费，所有既有手势（滑动切歌、拖动进度、点击按钮）保持原样。
                .pointerInput(Unit) {
                    // 2026-10-20：手机也进沉浸态，所以「任意触摸即恢复并重新计时」两端都要挂。
                    // 只观察不消费，既有手势（滑动切歌 / 拖进度）不受影响。
                    awaitPointerEventScope {
                        // 节流：指针 move 事件是 60~120Hz，每次都写 [lastActionAt]
                        // 会让上面那条 collectLatest 每秒取消重启一百多次协程。
                        // 250ms 一档对「5 秒后收起」的判定精度绰绰有余。
                        // 用局部变量记上次写入时刻，避免在协程里读状态。
                        var lastWrite = 0L
                        while (true) {
                            val event = awaitPointerEvent()
                            val now = System.currentTimeMillis()
                            if (now - lastWrite > 250L) {
                                lastWrite = now
                                lastActionAt = now
                            }
                            // v1.3.100：只在「手势按下」这一刻判定是否退出沉浸，且必须满足
                            // 没被任何子控件消费：
                            //  · 按在按钮 / 进度条等已消费 down 的控件上 → 不退出，点击照常送达；
                            //  · 按在空白处（未消费）→ 退出沉浸，与旧行为一致；
                            //  · 后续 move / up 一律不参与判定 —— 真机点按几乎都有几像素抖动，
                            //    clickable 在未超出 slop 前不消费 move，按事件逐个判定会误退出，
                            //    又回到「现在重排、抬手前把红心行收掉」的老问题。
                            // 判定见 ImmersiveTouch.kt。
                            if (
                                event.type == PointerEventType.Press &&
                                touchShouldExitImmersive(event.changes.none { it.isConsumed })
                            ) {
                                immersiveOn = false
                            }
                        }
                    }
                }
                // 车机是 1707dp 宽的横屏，若让手机版竖屏内容直接铺满，控件会被拉到
                // 屏幕两端：返回键在最左、设置键在最右，视线来回扫一两千像素；
                // 歌词一行也可能长到 40 字，读完要扭头。这里限宽居中，版式与手机一致。
                //
                // 但**沉浸态不限宽**——沉浸态已经把顶栏 / 控制键 / 状态行全收起了，
                // 只剩歌词 + 歌名行 + 进度条，此时的诉求是「歌词尽量大、尽量宽」，
                // 再套 760dp 反而把最该利用的宽屏空间浪费掉（效果图 ㊲ 正是全宽歌词）。
                // v1.1.23：车机不再限宽（原先 760dp）。用户要的是「进来就是全屏宽度」——
                // 歌词本来就在宽屏上更好读，限宽反而把两侧留成大片空白。
                .align(Alignment.Center)
                .padding(horizontal = layoutSpec.horizontalPadding)
                // 沉浸态贴底（用户 2026-10-18 反馈「进度条及歌曲名应移到最下面，
                // 现在和 Dock 之间还有很大间隙」）：底部不留白，直接贴到 MainScreen
                // 让出的 Dock 安全区上沿；完整态保留 12dp 呼吸感。
                .padding(top = 8.dp, bottom = if (immersive) 0.dp else 12.dp),
        ) {
            // ------------------------------------------------------ 顶栏
            // 车载沉浸态收起：整条不参与测量，歌词区顺势向上占满。
            // 注意：歌名 / 歌手不在这里 —— 按效果图 ⑫D，沉浸态只保留
            // 「歌词 + 歌名行（含红心）+ 进度条 + 时间」，歌名行是常驻的。
            if (!immersive) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 面板态（平板右栏）不显示收起箭头：播放页不是盖上去的，
                    // 点了也没有"收起来"这回事，留着只会让人以为按钮坏了。
                    if (!pane) {
                        IconButton(onClick = { keepAwake(); onClose() }) {
                            Icon(
                                Icons.Filled.KeyboardArrowDown,
                                contentDescription = stringResource(R.string.cd_collapse_player),
                                tint = scheme.onSurface,
                            )
                        }
                    }
                    if (!layoutSpec.nowRowAlways) {
                        // 车机（v1.1.44 参考车机版布局）：歌名 / 歌手居中放在顶栏正中，
                        // 下方左歌词右唱片；底部只留进度与控制键，不再重复一行歌名。
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = song?.title ?: stringResource(R.string.player_not_playing),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = song?.artistOrUnknown ?: "",
                                style = MaterialTheme.typography.bodyLarge,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                        // 收藏 / 播放设置移到左侧竖排（v1.1.53）：
                        // 顶栏只留「收起箭头 + 居中歌名 / 歌手」。
                        // 右侧补一个与左箭头等宽的占位，歌名才是**屏幕正中**而不是
                        // 「箭头右侧那段的正中」（偏右约 24dp，肉眼一眼就看得出）。
                        if (!pane) Spacer(Modifier.width(48.dp))
                    } else {
                        // 手机顶栏中间留空 —— 歌名 / 歌手在下方常驻歌名行里（效果图 ⑫ 的 p-nowrow）。
                        // 这里原有一枚「歌词 ⇄ 图片」二态键，v1.2.57 删除：三页横滑与底部
                        // 页码点已经覆盖同一件事，多一个入口只让顶栏更挤（2026-11-15 用户确认）。
                        Spacer(Modifier.weight(1f))
                    }
                    // 车机：播放设置已移进左侧竖排功能列（v1.1.53），顶栏不再出现
                    if (!layoutSpec.sideActions) {
                        IconButton(onClick = { keepAwake(); showOptions = true }) {
                            Icon(
                                imageVector = AppIcons.Tune,
                                contentDescription = stringResource(R.string.cd_player_options),
                                tint = scheme.onSurface,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
            }

            // --------------------------------------------- 中部：三页（v1.2.55）
            //
            // 页序 = 歌曲信息 → 图片 + 单行歌词 → 歌词。左右滑翻页，首尾页再往外滑切歌。
            // **只挂中部、不挂整页**：底部进度条是横向拖动，整页挂必然抢手势。
            //
            // 车机左侧功能列（收藏 / 队列 / 设置）固定在翻页容器**外面**：
            // v1.1.53 的初衷是「视线不要横穿整块屏」，让它跟着页面一起滑就白改了。
            Row(Modifier.weight(1f).fillMaxWidth()) {
                if (layoutSpec.sideActions && !immersive) {
                    CarSideActions(
                        isFavorite = isFavorite,
                        canFavorite = song != null,
                        onFavorite = {
                            song?.let { onToggleFavorite(it) }
                            keepAwake()
                        },
                        onQueue = { keepAwake(); onShowQueue() },
                        onOptions = { keepAwake(); showOptions = true },
                    )
                }

                BoxWithConstraints(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        // 三页都 fillMaxSize 并平移出屏，不裁的话屏幕外的页会画到外面
                        .clipToBounds()
                        .playerSwipePages(
                            offset = swipeOffset,
                            scope = swipeScope,
                            // 读本地视觉锚点，不读 state.playerPane：翻页提交后这一帧
                            // 就能拿到新页号，不会让下一次拖动仍按旧页判定。
                            currentPane = { PlayerPane.of(visualPaneState.intValue) },
                            // 切歌归位：默认回图片页；开启「播放页默认进入歌词页」后回歌词页
                            skipPane = { PlayerPane.entry(state.defaultLyricsPane) },
                            onDragStarted = { if (!otherPanesReady) otherPanesReady = true },
                            onSettle = { result ->
                                keepAwake()
                                when (result) {
                                    is PageSwipe.To -> selectPane(result.target)
                                    is PageSwipe.Skip -> {
                                        when (result.dir) {
                                            SwipeSwitch.NEXT -> onNext()
                                            SwipeSwitch.PREVIOUS -> onPrevious()
                                            SwipeSwitch.NONE -> Unit
                                        }
                                        // 切歌后回默认页（用户 2026-11-14 拍板：默认图片页）：
                                        // 换了一首歌，先给新的封面 + 新的那一句；
                                        // 开启「播放页默认进入歌词页」时仍回歌词页。
                                        if (state.defaultLyricsPane) {
                                            selectPane(PlayerPane.LYRICS)
                                        } else {
                                            selectPane(PlayerPane.ART)
                                        }
                                    }
                                    PageSwipe.Stay -> Unit
                                }
                            },
                        )
                ) {
                    val pageWidth = constraints.maxWidth.toFloat()
                    // 长按哪一行就在哪一刻对表：位置在这里取一次快照
                    val onLineLongPress: (Int, Long) -> Unit = { _, lineMs ->
                        keepAwake()
                        offsetCalibrate = lineMs to progressState.value.positionMs
                    }

                    PlayerPane.entries.forEach { page ->
                        // 展开动画结束前只组合当前页，避免首次打开同时组合三页
                        if (page != currentPane && !renderAllPanes) return@forEach
                        Box(
                            Modifier
                                .fillMaxSize()
                                // ⚠️ 必须用 offset（影响布局位置）而不是 graphicsLayer：
                                // graphicsLayer 只改绘制，屏幕外的页仍然占着原来的命中区域，
                                // 会把手势从当前页抢走。offset 在布局阶段读位移，
                                // 拖动时只重新放置、不重组三页内容。
                                .offset {
                                    IntOffset(
                                        PlayerSwipe.phasePx(
                                            page = page,
                                            anchorIndex = visualPaneState.intValue,
                                            offsetPx = swipeOffset.value,
                                            widthPx = pageWidth,
                                        ).roundToInt(),
                                        0,
                                    )
                                }
                        ) {
                            when (page) {
                                PlayerPane.INFO -> SongInfoPane(
                                    song = song,
                                    facts = songFacts,
                                    isFavorite = isFavorite,
                                    carMode = layoutSpec.isCar,
                                    onOpenList = onOpenSongList,
                                    modifier = Modifier.fillMaxSize(),
                                )

                                PlayerPane.ART -> CoverLyricPane(
                                    song = song,
                                    isPlaying = state.isPlaying,
                                    onToggle = onToggle,
                                    lyrics = state.lyrics,
                                    progressState = progressState,
                                    offsetMs = state.lyricOffsetMs,
                                    carMode = layoutSpec.isCar,
                                    // 只有停在图片页时才驱动呼吸动画：页面滑走后还在
                                    // 每帧缩放封面层是纯浪费（144Hz 车机上尤其明显）
                                    animate = currentPane == PlayerPane.ART,
                                    modifier = Modifier.fillMaxSize(),
                                )

                                PlayerPane.LYRICS -> if (layoutSpec.vinylAlongsideLyrics && !state.carHideVinyl) {
                                    // 车机（v1.1.44）：左歌词、右唱片，两者同时在场。
                                    // 宽屏上信息密度最高：歌词占主视区（瞄一眼就能读），
                                    // 唱片在右侧做视觉锚点。用户打开「隐藏右侧旋转封面」
                                    // （state.carHideVinyl）时走下面的单列分支，歌词占满整行。
                                    Row(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        PlayerLyrics(
                                            state = state,
                                            progressState = progressState,
                                            onSeekTo = onSeekTo,
                                            onLineLongPress = onLineLongPress,
                                            onSearchLyrics = { showLyricsSearch = true },
                                            modifier = Modifier
                                                .weight(1.08f)
                                                .fillMaxHeight()
                                                .padding(end = 24.dp)
                                                // 给底部页码点让位，否则最后一行歌词会被压住
                                                .padding(bottom = 20.dp),
                                        )
                                        CarVinylPane(
                                            song = song,
                                            isPlaying = state.isPlaying,
                                            onToggle = onToggle,
                                            // 只有停在歌词页时才转唱片；在别的页时停掉旋转动画
                                            animate = currentPane == PlayerPane.LYRICS,
                                            modifier = Modifier
                                                .weight(0.92f)
                                                .fillMaxHeight()
                                                // 右侧留一点边，唱片不要贴到屏幕右缘
                                                .padding(end = 16.dp),
                                        )
                                    }
                                } else {
                                    PlayerLyrics(
                                        state = state,
                                        progressState = progressState,
                                        onSeekTo = onSeekTo,
                                        onLineLongPress = onLineLongPress,
                                        onSearchLyrics = { showLyricsSearch = true },
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(bottom = 20.dp),
                                    )
                                }
                            }
                        }
                    }

                    // 页码点：跟着内容走，不占顶栏 / 底栏（那两处两端版式不同）。
                    // 沉浸态一起收起 —— 那一档的诉求是「一屏全是字」，任何可点的东西都是干扰。
                    if (!immersive) {
                        PlayerPaneDots(
                            current = currentPane,
                            onSelect = { target -> keepAwake(); selectPane(target) },
                            large = layoutSpec.isCar,
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }

                    // 播放模式切换提示：浮在页面之上，不参与布局，所以不会顶动其他元素。
                    // 用 AnimatedVisibility 自带的淡入淡出：以前在组合期读 animateFloatAsState，
                    // 每次切播放模式都会把整个播放页逐帧重组 180ms。
                    androidx.compose.animation.AnimatedVisibility(
                        visible = modeHintVisible,
                        enter = if (smooth.navInstant) EnterTransition.None
                        else fadeIn(tween(motionMs(AppVisual.Motion.FastMs))),
                        exit = if (smooth.navInstant) ExitTransition.None
                        else fadeOut(tween(motionMs(AppVisual.Motion.FastMs))),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 34.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = scheme.surfaceContainerHighest.copy(alpha = 0.92f),
                        ) {
                            Text(
                                text = modeHint,
                                style = MaterialTheme.typography.labelLarge,
                                color = scheme.onSurface,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }

            // ------------------------------------------- 歌名行（手机 / 车机通用）
            // 效果图 ⑫ 的 p-nowrow：歌名 + 歌手（完整界面另带红心 / 不喜欢），贴在进度条正上方。
            // 手机版与车机版都有这一行 —— 车机沉浸态下顶栏 / 控制键 / 状态行全部收起，
            // 这一行是唯一保留的歌曲标识；
            // v1.3.104 起：沉浸态（隐藏下去）只留歌名 / 歌手，收藏与不喜欢两颗按钮一并隐藏，
            // 手机与车机一致；要操作它们点空白处恢复完整界面即可。
            if (layoutSpec.nowRowAlways || immersive) Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (layoutSpec.isCar) {
                    // 车机（效果图 ⑫D）：红心**紧跟歌名/歌手**，不贴屏幕最右缘 ——
                    // 驾驶时视线不用扫到边上（1.0.6 起的既定要求）。
                    // v1.1.23 曾为「控制键并进这一行靠右」把标题列撑满整行、红心随之贴右；
                    // 控制键已回到独立的三段式控制行（2026-10-18 用户反馈「应该居中」），
                    // 这里一并改回紧跟式：标题按内容收缩（超长省略），红心紧随其后。
                    // `copy(fontSize=)` 每次重组都是新实例，会让 Text 无法跳过；按字号缓存住。
                    // MaterialTheme.typography 是 @Composable getter，必须先取出来再进 remember。
                    val typography = MaterialTheme.typography
                    val carTitleStyle = remember(carM.titleSp, typography) {
                        typography.headlineSmall.copy(fontSize = carM.titleSp)
                    }
                    val carArtistStyle = remember(carM.artistSp, typography) {
                        typography.bodyLarge.copy(fontSize = carM.artistSp)
                    }
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(
                            text = song?.title ?: stringResource(R.string.player_not_playing),
                            // 车机：歌名 / 歌手各放大一档（22sp / 16sp），60~70cm 视距下读得清
                            style = if (layoutSpec.isCar) {
                                carTitleStyle
                            } else {
                                MaterialTheme.typography.titleMedium
                            },
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = song?.artistOrUnknown ?: "",
                            style = if (layoutSpec.isCar) {
                                carArtistStyle
                            } else {
                                MaterialTheme.typography.labelMedium
                            },
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!immersive && song != null) {
                        IconButton(onClick = { onToggleFavorite(song); resetIdleTimer() }) {
                            Icon(
                                imageVector = if (isFavorite) AppIcons.Favorite
                                else AppIcons.FavoriteBorder,
                                contentDescription = if (isFavorite) stringResource(R.string.cd_unfavorite) else stringResource(R.string.cd_favorite),
                                tint = if (isFavorite) scheme.primary else scheme.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            onClick = { onToggleDisliked(); resetIdleTimer() },
                            enabled = !dislikeChecking,
                        ) {
                            Icon(
                                imageVector = AppIcons.ThumbDown,
                                contentDescription = stringResource(
                                    if (isDisliked) R.string.dislike_unmark else R.string.dislike_mark
                                ),
                                tint = if (isDisliked) scheme.primary else scheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    // 手机：标题占满 + 红心贴右（完整界面；沉浸态只留歌名 / 歌手）。
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = song?.title ?: stringResource(R.string.player_not_playing),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = song?.artistOrUnknown ?: "",
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!immersive && song != null) {
                        IconButton(onClick = { onToggleFavorite(song); resetIdleTimer() }) {
                            Icon(
                                imageVector = if (isFavorite) AppIcons.Favorite
                                else AppIcons.FavoriteBorder,
                                contentDescription = if (isFavorite) stringResource(R.string.cd_unfavorite) else stringResource(R.string.cd_favorite),
                                tint = if (isFavorite) scheme.primary else scheme.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            onClick = { onToggleDisliked(); resetIdleTimer() },
                            enabled = !dislikeChecking,
                        ) {
                            Icon(
                                imageVector = AppIcons.ThumbDown,
                                contentDescription = stringResource(
                                    if (isDisliked) R.string.dislike_unmark else R.string.dislike_mark
                                ),
                                tint = if (isDisliked) scheme.primary else scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(2.dp))

            // ------------------------------------------------------ 进度条
            PlaybackSlider(
                progressState = progressState,
                fallbackDurationMs = state.durationMs,
                onSeekTo = onSeekTo,
            )

            val durationFallback = state.durationMs
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                TimeLabel(progressState, durationFallback, showPosition = true)
                Spacer(Modifier.weight(1f))
                TimeLabel(progressState, durationFallback, showPosition = false)
            }

            // 与下方控制行的间隔只在完整态需要；沉浸态控制行不渲染，
            // 这 4dp 会变成时间行与 Dock 之间的悬空感（同上条反馈），一并去掉。
            if (!immersive) Spacer(Modifier.height(4.dp))

            // ------------------------------------------------------ 控制区
            // 车载沉浸态整块收起（与顶栏同一开关，见文件头的沉浸态说明）。
            // v1.1.23 曾把车机控制键并进歌名行靠右排（省一整行高度），
            // 用户 2026-10-18 反馈「播放按钮及上一曲下一曲等按钮应该居中，不应该居右」
            // → 恢复独立三段式控制行：播放模式左槽 / ⏮ ⏯ ⏭ 居中 / 队列右槽，
            // 与手机同一套结构，只是尺寸放大（车机尺寸分支保留至今）。
                        // Car scene chips (large targets)
            if (layoutSpec.sceneChips && !immersive) {
                SceneChipsRow(
                    // UI v2 阶段八：场景芯片全端可用，手机用小尺寸（36dp），车机用大触控目标。
                    large = layoutSpec.isCar,
                    showHint = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                )
            }

            if (!immersive) {
                // 三段式布局：左右两个等宽槽位夹住中间的「上一首 / 播放 / 下一首」，
                // 保证主控按钮绝对居中；播放模式固定在左槽，不再把整排按钮挤偏。
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        // 播放模式（顺序 / 列表循环 / 单曲循环 / 随机）合并在这一个按钮上轮换
                        IconButton(
                            onClick = { onCyclePlayMode(); keepAwake() },
                            modifier = layoutSpec.secondaryButton?.let { Modifier.size(it) } ?: Modifier,
                        ) {
                            Icon(
                                imageVector = playMode.icon,
                                contentDescription = stringResource(
                                    R.string.cd_play_mode,
                                    playMode.displayName(),
                                ),
                                modifier = layoutSpec.modeIcon?.let { Modifier.size(it) } ?: Modifier,
                                tint = if (playMode == PlayMode.SEQUENTIAL) scheme.onSurfaceVariant
                                else scheme.primary,
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(layoutSpec.controlSpacing),
                    ) {
                        IconButton(
                            onClick = { onPrevious(); keepAwake() },
                            modifier = (layoutSpec.sideButton?.let { Modifier.size(it) } ?: Modifier)
                                .pressScale(pressedScale = 0.94f),
                        ) {
                            Icon(
                                imageVector = AppIcons.SkipPrevious,
                                contentDescription = stringResource(R.string.cd_previous),
                                tint = scheme.onSurface,
                                modifier = Modifier.size(layoutSpec.sideIcon),
                            )
                        }
                        // 手机播放键是白色圆；车机仍用品牌色实心圆，尺寸不变。
                        IconButton(
                            onClick = { onToggle(); keepAwake() },
                            modifier = Modifier
                                .size(layoutSpec.mainButton)
                                .windShadow(level = 3, shape = CircleShape)
                                .clip(CircleShape)
                                .background(
                                    if (layoutSpec.isCar) windActionGradientBrush()
                                    else SolidColor(scheme.primary),
                                )
                                // 规范 v2「播放键按压回弹」：主键是全页最常按的一颗，
                                // 只靠 ripple 在渐变底上几乎看不出来。
                                .pressScale(pressedScale = 0.94f),
                        ) {
                            Icon(
                                imageVector = if (state.isPlaying) AppIcons.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (state.isPlaying) stringResource(R.string.cd_pause) else stringResource(R.string.cd_play),
                                tint = if (layoutSpec.isCar) AppVisual.Player.VinylHighlight else scheme.onPrimary,
                                modifier = Modifier.size(layoutSpec.mainIcon),
                            )
                        }
                        IconButton(
                            onClick = { onNext(); keepAwake() },
                            modifier = (layoutSpec.sideButton?.let { Modifier.size(it) } ?: Modifier)
                                .pressScale(pressedScale = 0.94f),
                        ) {
                            Icon(
                                imageVector = AppIcons.SkipNext,
                                contentDescription = stringResource(R.string.cd_next),
                                tint = scheme.onSurface,
                                modifier = Modifier.size(layoutSpec.sideIcon),
                            )
                        }
                    }
                    // 右侧对称槽：与左槽等宽，把中间三键顶回屏幕正中。
                    // 槽内放播放队列入口（效果图 ⑫ 的 p-ctl 右槽），与左边的播放模式对称。
                    // ⚠️ 车机不放：队列键已移进左侧竖排功能列（v1.1.53），
                    // 但**槽位必须留着**——空了也要占着 1f，否则三键会被左槽顶偏。
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        if (layoutSpec.queueInControls) {
                            IconButton(onClick = { keepAwake(); onShowQueue() }) {
                                Icon(
                                    imageVector = AppIcons.QueueMusic,
                                    contentDescription = stringResource(R.string.cd_queue),
                                    tint = scheme.onSurface,
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                // 状态信息（内置歌词 / 偏移 / 队列数）只在手机显示：
                // 车机这一行要占 30dp 高度，而它能提供的信息在播放页并不是驾驶时要看的
                // （v1.1.23，用户要求「不要播放按钮的占高度」，这一行同理让位给歌词）。
                if (layoutSpec.statusRow && !immersive) Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val src = state.lyrics.source
                    LyricSourceChip(label = src.label)
                    if (state.lyricOffsetMs != 0) {
                        Spacer(Modifier.width(6.dp))
                        LyricSourceChip(label = stringResource(R.string.player_lyric_offset_chip, state.lyricOffsetMs))
                    }
                    if (state.sleepRemainingMs > 0) {
                        Spacer(Modifier.width(6.dp))
                        LyricSourceChip(
                            label = stringResource(
                                R.string.player_sleep_remaining,
                                state.sleepRemainingMs / 60000,
                                (state.sleepRemainingMs % 60000) / 1000,
                            )
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    song?.let {
                        Text(
                            text = com.luckylearning.windtone.data.MusicRepository.sourceLabel(it.source),
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(
                        text = pluralStringResource(
                            R.plurals.player_queue_size,
                            state.queueSize,
                            state.queueSize,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }

        // 音量提示浮层
        volumePercent?.let { pct ->
            Surface(
                shape = MaterialTheme.shapes.large,
                color = scheme.inverseSurface.copy(alpha = 0.92f),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(bottom = 40.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                ) {
                    Icon(
                        imageVector = AppIcons.VolumeUp,
                        contentDescription = null,
                        tint = scheme.inverseOnSurface,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "$pct%",
                        color = scheme.inverseOnSurface,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }

    if (showOptions) {
        PlayerOptionsSheet(
            lyricScale = state.lyricScale,
            lyricOffsetMs = state.lyricOffsetMs,
            sleepRemainingMs = state.sleepRemainingMs,
            onLyricScale = onLyricScale,
            onLyricOffset = onLyricOffset,
            onResetOffset = onResetLyricOffset,
            onOpenEq = { showOptions = false; showEq = true },
            onOpenSleep = { showOptions = false; showSleep = true },
            onExportLyrics = {
                showOptions = false
                lyricsExportLauncher.launch("${song?.baseName ?: appContext.getString(R.string.player_lyrics_filename_default)}.lrc")
            },
            onSearchLyrics = { showOptions = false; showLyricsSearch = true },
            onAddToPlaylist = {
                // 必须自己关弹层：AddToPlaylistSheet 挂在 MainScreen 顶层的覆盖层里，
                // 不关就会叠在播放设置底下，看起来像「点了没反应」。
                showOptions = false
                song?.let(onAddToPlaylist)
            },
            onDownloadSong = {
                showOptions = false
                onDownloadSong()
            },
            currentSong = song,
            onOnlineQuality = onOnlineQuality,
            onSwitchSource = {
                showOptions = false
                onSwitchSource()
            },
            showDownload = song?.isOnline == true,
            onOpenComments = {
                showOptions = false
                val current = song
                commentScope.launch {
                    commentTrack = if (current != null) onResolveOnlineTrack(current) else null
                    showComments = true
                }
            },
            onAudioInfo = { showOptions = false; onShowAudioInfo() },
            lyricOverlay = overlay.lyricOverlay,
            canDrawOverlay = canDrawOverlay,
            onToggleLyricOverlay = {
                when {
                    // 已开 → 直接关
                    overlay.lyricOverlay -> onLyricOverlay(false)
                    // 未授权 → 先跳系统授权页；授权返回后由 MainActivity 的 onResume
                    // 重新对账并自动打开开关（与设置页那套完全一致，这里不预置 true，
                    // 免得界面显示「已开启」而桌面上什么都没有）
                    canDrawOverlay -> onLyricOverlay(true)
                    else -> appContext.startOverlayPermissionPage()
                }
            },
            // v1.1.78 歌词菜单：开关副标题报当前预设名 + 「悬浮窗样式」速选入口
            overlayPresetLabel = overlayPresetLabel(overlay.overlayPresetParams()),
            onOpenOverlayStyle = { showOptions = false; showOverlayStyle = true },
            hasLyrics = !state.lyrics.isEmpty,
            onOpenLyricSetup = { showOptions = false; showLyricSetup = true },
            onDismiss = { showOptions = false },
        )
    }
    if (showOverlayStyle) {
        OverlayStyleSheet(
            carMode = layoutSpec.isCar,
            currentParams = overlay.overlayPresetParams(),
            onApply = onApplyOverlayPreset,
            onOpenSettings = onOpenSettings,
            onDismiss = { showOverlayStyle = false },
        )
    }
    if (showLyricSetup) {
        LyricSetupSheet(
            lyricScale = state.lyricScale,
            onScale = onLyricScale,
            lyricOffsetMs = state.lyricOffsetMs,
            onOffset = onLyricOffset,
            onResetOffset = onResetLyricOffset,
            lyricOverlay = overlay.lyricOverlay,
            canDrawOverlay = canDrawOverlay,
            onToggleLyricOverlay = {
                when {
                    overlay.lyricOverlay -> onLyricOverlay(false)
                    canDrawOverlay -> onLyricOverlay(true)
                    else -> appContext.startOverlayPermissionPage()
                }
            },
            overlayPresetLabel = overlayPresetLabel(overlay.overlayPresetParams()),
            onOpenOverlayStyle = { showLyricSetup = false; showOverlayStyle = true },
            hasLyrics = !state.lyrics.isEmpty,
            onSearchLyrics = { showLyricSetup = false; showLyricsSearch = true },
            onExportLyrics = {
                showLyricSetup = false
                lyricsExportLauncher.launch("${song?.baseName ?: appContext.getString(R.string.player_lyrics_filename_default)}.lrc")
            },
            onOpenSettings = { showLyricSetup = false; onOpenSettings() },
            onDismiss = { showLyricSetup = false },
        )
    }
    if (showEq) EqSheet(onClose = { showEq = false })
    if (showSleep) SleepSheet(
        onClose = { showSleep = false },
        onSet = { onSleep(it); showSleep = false },
        onEndOfSong = { onSleepEndOfSong(); showSleep = false },
        onEndOfAlbum = { onSleepEndOfAlbum(); showSleep = false },
        onEndOfQueue = { onSleepEndOfQueue(); showSleep = false },
        onAfterSongs = { onSleepAfterSongs(it); showSleep = false },
        onCancel = { onCancelSleep(); showSleep = false },
    )
    if (showLyricsSearch) {
        LyricsSearchSheet(
            song = song,
            manual = state.lyrics.source == LyricSource.MANUAL,
            // 选中即应用，但弹层不关：用户可以继续点别的候选当场切换
            onApply = { text -> song?.let { onApplySearchedLyrics(it.stableKey, text) } == true },
            onRestore = song?.let { s -> { onClearSearchedLyrics(s.stableKey); showLyricsSearch = false } },
            onDismiss = { showLyricsSearch = false },
        )
    }
    // 评论页放在组合树末尾：它的 BackHandler 注册晚于播放页，返回先关评论。
    if (showComments) {
        CommentSheet(
            track = commentTrack,
            carMode = layoutSpec.isCar,
            onClose = { showComments = false },
        )
    }

    // ---------------------------------------------- 长按歌词行 → 校准偏移（10.4-②）
    //
    // 偏移的定义是 `indexAt(position + offset)`：要让这一行"刚好唱到"，
    // 就需要 `position + offset ≈ lineMs`，即 `offset = lineMs − position`。
    // 两个都是绝对值，一次相减就够，不必让用户按 ±100ms 的按钮试十几次。
    offsetCalibrate?.let { (lineMs, positionMs) ->
        val suggested = (lineMs - positionMs).coerceIn(-20_000L, 20_000L).toInt()
        AppDialog(
            onDismissRequest = { offsetCalibrate = null },
            title = { Text(stringResource(R.string.player_calibrate_title)) },
            text = {
                Column {
                    Text(
                        stringResource(
                            R.string.player_calibrate_body_align,
                            formatDuration(positionMs),
                            formatDuration(lineMs),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (state.lyricOffsetMs != 0) {
                            stringResource(
                                R.string.player_calibrate_will_set_with_current,
                                suggested,
                                state.lyricOffsetMs,
                            )
                        } else {
                            stringResource(R.string.player_calibrate_will_set, suggested)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.player_calibrate_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onLyricOffsetAbsolute(suggested)
                        offsetCalibrate = null
                    },
                ) { Text(stringResource(R.string.player_calibrate_confirm)) }
            },
            dismissButton = {
                Row {
                    if (state.lyricOffsetMs != 0) {
                        TextButton(
                            onClick = {
                                onResetLyricOffset()
                                offsetCalibrate = null
                            },
                        ) { Text(stringResource(R.string.player_reset_offset_zero)) }
                    }
                    TextButton(onClick = { offsetCalibrate = null }) { Text(stringResource(R.string.cancel)) }
                }
            },
        )
    }
}

/**
 * v1.3.84：手机播放页跟随外层主题（不再包一层 [PhonePlayerColors]），
 * 只按当前背景亮度同步系统栏图标色（浅底深图标 / 深底浅图标），退出时按外层背景还原。
 * 车机不处理：沿用宿主系统栏逻辑。
 */
@Composable
private fun PlayerSystemBars(isCar: Boolean) {
    if (isCar) return
    val view = LocalView.current
    val context = LocalContext.current
    val outerBackground = MaterialTheme.colorScheme.background
    val dark = isDarkPlayerTheme(outerBackground)
    if (!view.isInEditMode) {
        SideEffect {
            val window = (context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
        DisposableEffect(outerBackground) {
            onDispose {
                val window = (context as? Activity)?.window ?: return@onDispose
                val controller = WindowCompat.getInsetsController(window, view)
                val lightIcons = outerBackground.luminance() > 0.5f
                controller.isAppearanceLightStatusBars = lightIcons
                controller.isAppearanceLightNavigationBars = lightIcons
            }
        }
    }
}

/** 播放页背景：小图放大再模糊，跟着当前封面走；没有封面时用深色渐变。 */
@Composable
private fun PlayerCoverBackdrop(song: Song?) {
    val appContext = LocalContext.current.applicationContext
    val smooth = LocalSmoothFlags.current
    // 流畅模式「不加载封面」：播放页背景大图也一并关闭，不读位图、不模糊、不叠遮罩渐变。
    // 「关闭阴影与玻璃」生效时直接纯色背景；只关闭封面时退回主题渐变占位。
    val coverOff = smooth.coverOff
    val fxOff = smooth.fxOff
    val scheme = MaterialTheme.colorScheme
    if (fxOff) {
        Box(Modifier.fillMaxSize().background(scheme.background))
        return
    }
    // 低性能模式下不做全屏 40dp 高斯模糊。RenderEffect 在弱 GPU 上要每帧对整屏做一次
    // 模糊，是最贵的绘制；保留低配模式时用 160px 小图放大（本身已柔化）再叠深色遮罩。
    val lowPerf = LocalLowPerformance.current
    val backdropPx = if (lowPerf) 160 else 64
    var bitmap by remember(song?.stableKey, backdropPx, coverOff) {
        mutableStateOf(if (coverOff) null else song?.let { CoverRepository.peek(it, backdropPx) })
    }
    LaunchedEffect(song?.stableKey, backdropPx, coverOff) {
        if (coverOff) {
            bitmap = null
            return@LaunchedEffect
        }
        val current = song ?: return@LaunchedEffect
        val cached = CoverRepository.peek(current, backdropPx)
        if (cached != null) {
            bitmap = cached
            return@LaunchedEffect
        }
        bitmap = runCatching { CoverRepository.cover(appContext, current, backdropPx) }.getOrNull()
    }
    // 统一主题（v1.3.84）：遮罩与占位底都按当前主题明暗分支取色，浅色主题下不再压黑。
    val dark = isDarkPlayerTheme(scheme.background)
    val scrimColor = playerScrimColor(dark, scheme.background)
    val scrimAlphas = playerScrimAlphas(dark)
    // clipToBounds：blur(40dp) 的 RenderEffect 会把模糊边缘画到节点外，播放页下滑收起时
    // 在页顶露出一条浅色光带；裁在背景自己的边界内，光带随页面一起走。
    Box(Modifier.fillMaxSize().clipToBounds().background(scrimColor)) {
        val bmp = if (coverOff) null else bitmap
        if (bmp != null) {
            val image = remember(bmp) { bmp.asImageBitmap() }
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = if (lowPerf) 1.10f else 1.18f
                        scaleY = if (lowPerf) 1.10f else 1.18f
                    }
                    .then(if (lowPerf) Modifier else Modifier.blur(40.dp)),
            )
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(playerBgStops(scheme.background, scheme.primary, dark)),
                    ),
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(scrimAlphas.map { scrimColor.copy(alpha = it) }),
                ),
        )
    }
}

// ================================================================ 车机播放页（v1.1.44）

/**
 * 歌词面板的薄包装。
 *
 * 车机（左歌词）与手机（整屏歌词）用的是同一个 [LyricsPane]，只有 modifier 不同；
 * 抽出来是为了让"长按对表"的回调只写一次 —— 两处各写一遍很容易只改一边。
 */
@Composable
private fun PlayerLyrics(
    state: PlayerUiState,
    progressState: State<PlaybackProgress>,
    onSeekTo: (Long) -> Unit,
    onLineLongPress: (Int, Long) -> Unit,
    onSearchLyrics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LyricsPane(
        lyrics = state.lyrics,
        loading = state.lyricsLoading,
        progressState = progressState,
        offsetMs = state.lyricOffsetMs,
        scale = state.lyricScale,
        onSeekTo = onSeekTo,
        modifier = modifier,
        // UI v2 阶段五：子组件也读主题根部的统一判据，不再靠上层透传布尔。
        carMode = adaptiveFormFactor().isCar,
        tapSeeks = state.lyricTapSeeks,
        onLineLongPress = onLineLongPress,
        onSearchLyrics = onSearchLyrics,
    )
}

/** 车机左侧功能列的键尺寸（v1.1.53）。64dp 触控目标 = 行车中不用瞄。 */

/**
 * 车机播放页左侧的功能列：收藏 / 播放队列 / 播放设置（v1.1.53）。
 *
 * 为什么要竖排一列：车机屏 1707dp 宽，这三颗原本散在「顶栏右上」和「底部行最右」，
 * 视线要从歌词横穿到屏幕边缘才能找到；收成最左一列后，驾驶位一只手沿着一列摸下去
 * 就能按到，且不再和底部的播放控制键抢位置。
 *
 * 三颗全程显示、不随状态增删（无当前曲时收藏键置灰）—— 入口时有时无比置灰更难理解。
 * 沉浸态由调用方整列不渲染（与顶栏 / 控制行同一开关）。
 *
 * 间距用 [Arrangement.SpaceEvenly] 而不是固定 gap：矮横屏（如 600px 高的车机档位）
 * 中部区可能装不下「3 键 + 固定间距」，固定间距会把最下面那颗顶进进度条里；
 * SpaceEvenly 在高度富余时拉开、紧张时收紧，永不越界。
 */
@Composable
private fun CarSideActions(
    isFavorite: Boolean,
    canFavorite: Boolean,
    onFavorite: () -> Unit,
    onQueue: () -> Unit,
    onOptions: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val m = rememberCarMetrics()
    Column(
        modifier = Modifier
            // v1.1.98：内侧留白跟着尺码走；SpaceEvenly 在 656dp 高的车机上会把
            // 几颗键拉到屏幕上下两端，视线来回横跳，改成「定距 + 垂直居中」
            .padding(end = if (m.compact) 12.dp else 20.dp)
            .fillMaxHeight(),
        verticalArrangement = Arrangement.spacedBy(m.sideGap, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CarSideAction(
            icon = if (isFavorite) AppIcons.Favorite else AppIcons.FavoriteBorder,
            description = if (isFavorite) stringResource(R.string.cd_unfavorite) else stringResource(R.string.cd_favorite),
            highlighted = isFavorite,
            enabled = canFavorite,
            onClick = onFavorite,
        )
        CarSideAction(
            icon = AppIcons.QueueMusic,
            description = stringResource(R.string.cd_queue),
            onClick = onQueue,
        )
        CarSideAction(
            icon = AppIcons.Tune,
            description = stringResource(R.string.cd_player_options),
            tint = scheme.onSurfaceVariant,
            onClick = onOptions,
        )
    }
}

/**
 * 左侧功能列里的一颗键：圆角底片 + 图标。
 *
 * 底片不是装饰 —— 车机背景是占位图 / 深色渐变混合，纯图标在浅色区域会「消失」；
 * 一层 6% 的 onSurface 底片保证任何背景下都有可见边界，选中态换 20% 主色。
 */
@Composable
private fun CarSideAction(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    highlighted: Boolean = false,
    enabled: Boolean = true,
    tint: Color? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val m = rememberCarMetrics()
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(m.sideTile)
            .clip(RoundedCornerShape(m.sideCorner))
            .background(
                if (highlighted) scheme.primary.copy(alpha = 0.20f)
                else scheme.onSurface.copy(alpha = 0.06f)
            ),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = when {
                !enabled -> scheme.onSurfaceVariant.copy(alpha = 0.38f)
                highlighted -> scheme.primary
                else -> tint ?: scheme.onSurface
            },
            modifier = Modifier.size(if (m.compact) 24.dp else 30.dp),
        )
    }
}

/**
 * 车机右侧的旋转黑胶（v1.1.44）。
 *
 * 为什么自己画而不是直接放方形封面：车机版音乐应用的一致视觉就是「转动的唱片」，
 * 它同时承担三件事 —— 这是哪首歌（中心贴封面）、在不在播（转 / 停）、
 * 以及把右侧那片宽屏填满（方形封面在大横屏上会显得很空）。
 *
 * 旋转用 [Animatable] 而不是 `rememberInfiniteTransition`：后者在暂停时会把角度
 * 跳回起点，观感像"唱片被拨回原位"。这里暂停即停在当前角度，继续播接着转。
 * 一圈 24 秒，接近真实 33 转唱片的观感，也不会让人眼晕。
 *
 * 2026-10-28：这里**没有**左右滑切歌 —— 横向切歌由 `PlayerScreen` 中部那层统一手势负责
 * （跟手 + 双判据，与手机封面 / 歌词态完全一致）。本组件只挂了双击播放/暂停，
 * `detectTapGestures` 只消费按下与抬起、不消费移动，横向拖动会正常上浮给父级。
 * 可见性由 `private` 放到 `internal` 是为了让 `CarPaneSwipeTest` 能直接验这一条。
 */
@Composable
internal fun CarVinylPane(
    song: Song?,
    isPlaying: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    /** 页面当前可见时才旋转：唱片滑出屏幕后停掉这 60/120fps 的常驻动画 */
    animate: Boolean = true,
) {
    val angle = remember { Animatable(0f) }
    // 流畅模式下停掉常驻旋转：唱片每帧都要重新合成整块图层，低端车机 GPU 吃不消；
    // 静态唱片同样保留黑胶观感。
    val lowPerf = LocalLowPerformance.current
    val fxOff = LocalSmoothFlags.current.fxOff
    LaunchedEffect(isPlaying, animate, lowPerf) {
        if (!isPlaying || !animate || lowPerf) return@LaunchedEffect
        while (true) {
            angle.animateTo(
                targetValue = angle.value + 360f,
                animationSpec = tween(durationMillis = MotionPrefs.loopMs(24_000), easing = LinearEasing),
            )
            // 360° 与 0° 视觉等价，重置一下避免浮点无限累加后丢精度
            angle.snapTo(0f)
        }
    }

    val currentOnToggle by rememberUpdatedState(onToggle)
    BoxWithConstraints(
        modifier = modifier.pointerInput(Unit) {
            // 双击唱片 = 播放 / 暂停，和手机封面一致（行车中不敢去点小按钮时的兜底）
            detectTapGestures(onDoubleTap = { currentOnToggle() })
        },
        contentAlignment = Alignment.Center,
    ) {
        // 留一点边距，避免唱片顶到歌词或控制行；边长取可用空间的短边
        val side = minOf(maxWidth, maxHeight) * 0.86f
        Box(
            modifier = Modifier
                .size(side)
                .graphicsLayer { rotationZ = angle.value },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val radius = size.minDimension / 2f
                drawCircle(AppVisual.Player.VinylDisc, radius = radius)
                if (!fxOff) {
                    // 细密同心纹：黑胶的"沟槽"。透明度压得很低，只是让深色盘面有层次
                    val rings = 18
                    val ringStroke = Stroke(width = 1.dp.toPx())
                    for (i in 1..rings) {
                        val r = radius * (0.58f + 0.42f * i / rings)
                        drawCircle(
                            color = AppVisual.Player.VinylHighlight.copy(alpha = 0.05f),
                            radius = r,
                            style = ringStroke,
                        )
                    }
                    // 外沿高光：让盘面从背景里"浮"出来
                    drawCircle(
                        color = AppVisual.Player.VinylHighlight.copy(alpha = 0.10f),
                        radius = radius - 1.dp.toPx(),
                        style = ringStroke,
                    )
                }
            }
            // 中心贴纸（封面）
            CoverArt(
                song = song,
                size = side * 0.54f,
                modifier = Modifier.size(side * 0.54f),
                circular = true,
                keepInSmooth = true,
            )
            // 轴孔
            Box(
                modifier = Modifier
                    .size(side * 0.035f)
                    .clip(CircleShape)
                    .background(AppVisual.Player.VinylSpindle),
            )
        }
    }
}
