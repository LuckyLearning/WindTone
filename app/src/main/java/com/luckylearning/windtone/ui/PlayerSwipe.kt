package com.luckylearning.windtone.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.data.PlayerPane
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.LocalSmoothFlags
import com.luckylearning.windtone.ui.theme.MotionPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * 一次边界滑动的去向（v1.2.55 起只剩「页滑到头了 → 切歌」这一种用法）。
 *
 * [NONE] 不会再由 [PlayerSwipe.resolvePage] 产出，保留它是为了让 `when` 分支完整、
 * 也让调用方的「无动作」语义有个显式值。
 */
internal enum class SwipeSwitch { NONE, NEXT, PREVIOUS }

/**
 * 一次横向滑动的判定结果（v1.2.55）。
 *
 * 播放页中部是三页横排（信息 / 图片 / 歌词），左右滑先翻页；
 * 只有**首尾两页再往外滑**才落到切歌上 —— 这样「页」和「曲」共用一根横轴，
 * 越界的那一下正好是「越过这一张，换下一首」的直觉。
 */
internal sealed interface PageSwipe {
    /** 没到阈值：留在原页 */
    data object Stay : PageSwipe

    /** 翻到相邻页 */
    data class To(val target: PlayerPane) : PageSwipe

    /** 已经在首 / 尾页还继续往外滑：切上一首 / 下一首 */
    data class Skip(val dir: SwipeSwitch) : PageSwipe
}

/**
 * 播放页中部手势的判据与参数（v1.2.55 重写）。
 *
 * ## 为什么不再有「上下滑切歌」
 *
 * 歌词页的 `LazyColumn` 本身就是纵向滚动。旧实现靠「滚到边界才认上下滑」绕开
 * 冲突，但那套机制在车机上会让人分不清「我是在滚歌词还是在切歌」，而且图片页 /
 * 信息页根本没有纵向内容可滚，上下滑纯粹是多余的第二套切歌手势。
 * 现在切歌只走横轴末端，纵向整根轴留给滚动 —— 手势与内容一一对应。
 *
 * ## 与歌词纵向滚动的关系
 *
 * `detectHorizontalDragGestures` 自带方向锁：纵向先超过 touch slop 时它直接放弃，
 * 事件留给子级 `LazyColumn`。所以横向翻页和纵向滚歌词可以叠在同一棵树上。
 */
internal object PlayerSwipe {

    /**
     * 翻页位移阈值：沿横向尺寸的 18%。
     *
     * 比切歌时代的 12% 更「钝」一点 —— 翻页是低成本动作，但误翻会打断正在读的
     * 那一句；宁可让用户多滑一点，也不要一碰就翻过去。
     */
    const val PageThresholdRatio: Float = 0.18f

    /** 快速轻扫速度阈值（px/s）：手指划不长时的兜底 */
    const val FlingVelocity: Float = 900f

    /**
     * 甩速判定要求的最小位移（px）。
     *
     * `VelocityTracker` 在「按下即抬」的抖动下也可能报出几千 px/s；只卡速度会让
     * 一次轻微碰触在歌词页直接变成「下一首」。位移达标才允许用速度兜底。
     * 与 AnyLyric 的 `SwipeNav.MIN_MOVE_PX` 对齐。
     */
    const val MinMovePx: Float = 24f

    /**
     * 位移阈值的**上限**（dp）。
     *
     * 纯按比例有个致命副作用：车机中部宽 1000~1700dp，18% 就是 180~307dp —— 那已经不叫
     * 「滑一下」了，用户划到一半就松手，判定为「没到阈值」，体感是「这页滑不动」。
     * 手机上 360dp × 18% ≈ 65dp，永远碰不到这个上限，行为不变。
     */
    const val PageThresholdMaxDp: Float = 96f

    /** 首尾页越界时的跟手阻力（不翻页，只给「到边了」的反馈） */
    const val EdgeResistance: Float = 0.32f

    /** 越界跟手位移上限：横向尺寸的 30% */
    const val EdgeMaxRatio: Float = 0.30f

    /** 翻到位 / 回弹的动画时长 */
    const val SettleMs: Int = AppVisual.Motion.BaseMs

    /** 切歌后新页滑入的时长：比回弹略长，让「换了一首」这件事有存在感 */
    const val SkipSettleMs: Int = AppVisual.Motion.BaseMs + 80

    /**
     * 判定这次横滑该翻页还是切歌。
     *
     * @param dragPx 累计位移（向左为负）
     * @param widthPx 中部手势区宽度（px）
     * @param velocityX 松手瞬间横向速度（向左为负）
     * @param pane 拖动开始时所处的页
     *
     * 位移与速度冲突时**以位移为准**（与旧版切歌判据同一原则：甩出去又拉回来时
     * 用户的真实意图是不动）。
     *
     * @param maxThresholdPx 位移阈值的硬上限（px），传 `Float.POSITIVE_INFINITY` 即纯按比例。
     *   调用方按 [PageThresholdMaxDp] 换算后传进来 —— 宽屏上按比例算出来的阈值太长，
     *   见 [PageThresholdMaxDp]。
     */
    fun resolvePage(
        dragPx: Float,
        widthPx: Float,
        velocityX: Float = 0f,
        pane: PlayerPane,
        maxThresholdPx: Float = Float.POSITIVE_INFINITY,
    ): PageSwipe {
        if (widthPx <= 0f) return PageSwipe.Stay
        val threshold = minOf(widthPx * PageThresholdRatio, maxThresholdPx)
        val farEnough = abs(dragPx) >= threshold
        val fastEnough = abs(dragPx) >= MinMovePx && abs(velocityX) >= FlingVelocity
        if (!farEnough && !fastEnough) return PageSwipe.Stay
        val dir = if (farEnough) dragPx else velocityX
        return if (dir < 0f) {
            pane.next()?.let { PageSwipe.To(it) } ?: PageSwipe.Skip(SwipeSwitch.NEXT)
        } else {
            pane.previous()?.let { PageSwipe.To(it) } ?: PageSwipe.Skip(SwipeSwitch.PREVIOUS)
        }
    }

    /**
     * 跟手位移（px）。
     *
     * 页内 1:1 跟手（要的就是「拖到哪看到哪」）；首尾页越界时乘 [EdgeResistance]
     * 并夹在 [EdgeMaxRatio] 内 —— 拖不动多少，但手指能感到「这里到头了」。
     */
    fun followPx(dragPx: Float, widthPx: Float, pane: PlayerPane): Float {
        if (widthPx <= 0f) return 0f
        val atEdge = (dragPx < 0f && pane.next() == null) || (dragPx > 0f && pane.previous() == null)
        if (!atEdge) return dragPx.coerceIn(-widthPx, widthPx)
        val cap = widthPx * EdgeMaxRatio
        return (dragPx * EdgeResistance).coerceIn(-cap, cap)
    }

    /** 从 [from] 到 [to] 的位移，单位「页」；正值 = 目标在右侧 */
    fun pageDelta(from: PlayerPane, to: PlayerPane): Int = to.index - from.index

    /**
     * 某页相对视觉锚点的横向位置（px）。
     *
     * 三页横排的**唯一**相位公式：`(页序 - 锚点页序) * 页宽 + 位移`。
     * 抽成公开函数是为了让布局（`Modifier.offset{}`）与单测对质同一套算式 ——
     * 翻页提交时锚点前移、位移归零，两者对每一页必须算出相同的值，
     * 否则用户会看到一帧旧页回闪。
     */
    fun phasePx(
        page: PlayerPane,
        anchorIndex: Int,
        offsetPx: Float,
        widthPx: Float,
    ): Float = (page.index - anchorIndex) * widthPx + offsetPx

    /**
     * 把 [to] 页搬到中心的位移（px）。
     *
     * 三页的布局相位是 `(页序 - 当前页序) * 页宽 + 位移`：要让 [to] 落到 0，
     * 位移必须等于 `([from] - [to]) * 页宽` —— **和 [pageDelta] 反号**。
     * 左滑翻到下一页时它是负的（整排继续往左推）。
     *
     * ⚠️ 这里曾经直接用了 [pageDelta]，结果每次翻页都是「先往反方向弹回、
     * 再硬切到目标页」，v1.2.55 上体感就是「滑一下什么都没变」（2026-11-14 用户反馈）。
     */
    fun settlePx(from: PlayerPane, to: PlayerPane, widthPx: Float): Float =
        (from.index - to.index) * widthPx
}

/**
 * 三页横向翻页手势（v1.2.55）。
 *
 * 三个要点：
 *  1. **只挂中部**：底部进度条是横向拖动，整页挂必然抢手势。
 *  2. **翻页与切歌共用一次判定**（[PlayerSwipe.resolvePage]）：翻到相邻页就把页面
 *     滑到位再回报；首尾页再往外滑就先滑出、回报切歌、然后让新页从另一侧滑入。
 *  3. **`currentPane` / `onSettle` 用 `rememberUpdatedState` 兜一层**：
 *     `pointerInput(Unit)` 的 block 只在首次组合执行一次，闭包捕获的是**那一刻**的
 *     lambda 实例。调用方写的是 `{ PlayerPane.of(state.playerPane) }`，而 `state`
 *     是个普通值参数 —— 捕获住就永远是打开播放页时的那个页号，翻页后再滑仍按旧页
 *     判定（停在歌词页时表现为「怎么滑都是下一首」）。v1.2.55 首发即踩此坑。
 *
 * ## ⚠️ 提交与位移归零必须同帧（v1.2.56）
 *
 * `Modifier.offset{}` 的 lambda 在 **layout 阶段**读 [PlayerSwipe.phasePx] 的两个
 * snapshot 输入（视觉锚点 + [offset]）；而页号持久化走 StateFlow → collectAsState →
 * **下一帧重组**。所以 [onSettle] 里必须**同步写视觉锚点**，紧接着本协程的
 * `offset.snapTo(0f)` —— 两者落在同一批快照变更里，layout 一次读到两个新值。
 * 若把锚点写入推迟到状态回流之后，中间就会画出「位移已归零、锚点还是旧页」的
 * 一帧旧页回闪（真机表现：翻页时屏幕闪一下）。调用方 `PlayerScreen.selectPane`
 * 承担这个顺序，改动时不要拆开。
 *
 * ⚠️ 只能有一层 `pointerInput`（v1.2.10 双层导致手势未挂上）。
 */
@Composable
internal fun Modifier.playerSwipePages(
    offset: Animatable<Float, AnimationVector1D>,
    scope: CoroutineScope,
    currentPane: () -> PlayerPane,
    onSettle: (PageSwipe) -> Unit,
    /** 越过首尾页切歌后归位的目标页；默认图片页，开启「默认进入歌词页」时传歌词页 */
    skipPane: () -> PlayerPane = { PlayerPane.ART },
    /** 手势开始（用于流畅模式下立即补齐其余两页的组合，松手切页不闪空） */
    onDragStarted: (() -> Unit)? = null,
): Modifier {
    // 每次重组都把最新的 lambda 实例塞进这个 State；pointerInput 里读 .value，
    // 于是既不用把页号写进 key（那会在翻页瞬间重建 pointerInput、丢掉手势状态），
    // 也不会读到第一次组合时的旧值。
    val paneLatest = rememberUpdatedState(currentPane)
    val settleLatest = rememberUpdatedState(onSettle)
    val skipPaneLatest = rememberUpdatedState(skipPane)
    val dragStartLatest = rememberUpdatedState(onDragStarted)
    val instantLatest = rememberUpdatedState(LocalSmoothFlags.current.swipeInstant)

    return pointerInput(Unit) {
        val tracker = VelocityTracker()
        var accum = 0f
        var paneAtStart = PlayerPane.ART
        val settle = tween<Float>(MotionPrefs.ms(PlayerSwipe.SettleMs), easing = AppVisual.Motion.Ease)

        // 上一段落位动画的「提交」回调。提交写在 animateTo 之后是有风险的：
        // 260ms 内再次按下时 onDragStart 会 offset.stop()，animateTo 抛
        // CancellationException，协程就地终止 —— 页号永远停在旧页，下一次拖动
        // 仍按旧页判定，连滑几下翻不过去。所以把待提交的动作存一份，
        // 打断时由 onDragStart 同步补交（committed 保证只提交一次）。
        var pendingCommit: (() -> Unit)? = null
        var pendingPane: PlayerPane? = null

        // 跟手位移只保留最新一帧。以前每个 move 都 launch 一个 snapTo，
        // 高刷新率下每秒上百个协程在抢 Animatable 的锁，手指已经走了，
        // 页面还在消化队列里的旧位置。
        val follow = Channel<Float>(Channel.CONFLATED)
        var tracking = false
        coroutineScope {
        launch {
            for (target in follow) {
                if (!tracking) continue
                offset.snapTo(target)
            }
        }
        detectHorizontalDragGestures(
            onDragStart = {
                dragStartLatest.value?.invoke()
                tracking = false
                val unfinished = pendingCommit
                if (unfinished != null) {
                    unfinished()
                    pendingCommit = null
                    // UI 状态（StateFlow → 重组）此刻还没追上，用手势层自己算出的
                    // 结算页当起点，否则本次拖动又会按旧页判定。
                    paneAtStart = pendingPane ?: paneLatest.value()
                    pendingPane = null
                    scope.launch(start = CoroutineStart.UNDISPATCHED) { offset.snapTo(0f) }
                } else {
                    paneAtStart = paneLatest.value()
                }
                accum = 0f
                tracker.resetTracking()
                // 上一段归位动画可能还没跑完：让它停下，否则 snapTo 会和
                // animateTo 抢同一个 Animatable。
                scope.launch(start = CoroutineStart.UNDISPATCHED) { offset.stop() }
                tracking = true
            },
            onHorizontalDrag = { change, dragAmount ->
                accum += dragAmount
                tracker.addPosition(change.uptimeMillis, change.position)
                change.consume()
                if (tracking && !instantLatest.value) {
                    follow.trySend(
                        PlayerSwipe.followPx(accum, size.width.toFloat(), paneAtStart),
                    )
                }
            },
            onDragEnd = {
                // 先停掉跟手通道，再开始落位动画。否则通道里还留着最后一帧，
                // 会在 animateTo 之后再 snap 回去，翻页看起来往回弹一下。
                tracking = false
                val vx = tracker.calculateVelocity().x
                val width = size.width.toFloat()
                // 阈值上限按 dp 换算：宽屏（车机）上不能让用户划 300dp 才算翻页
                val maxThresholdPx = PlayerSwipe.PageThresholdMaxDp.dp.toPx()
                val result = PlayerSwipe.resolvePage(accum, width, vx, paneAtStart, maxThresholdPx)

                if (result is PageSwipe.Stay) {
                    if (instantLatest.value) {
                        scope.launch(start = CoroutineStart.UNDISPATCHED) { offset.snapTo(0f) }
                    } else {
                        scope.launch { offset.animateTo(0f, settle) }
                    }
                } else if (instantLatest.value) {
                    // 流畅模式（5b）：松手直接切页，不跟手、不滑出 / 滑入。
                    // 同步提交后立刻把位移归零；两者同一帧，视觉上就是直接换页。
                    settleLatest.value(result)
                    pendingCommit = null
                    pendingPane = null
                    scope.launch(start = CoroutineStart.UNDISPATCHED) { offset.snapTo(0f) }
                } else {
                    // 同步登记提交动作；动画协程正常跑完会自己调一次，被打断则由
                    // onDragStart 补交。committed 防「两边都调到」导致 Skip 切两首歌。
                    var committed = false
                    val commit = {
                        if (!committed) {
                            committed = true
                            settleLatest.value(result)
                        }
                    }
                    pendingCommit = commit
                    pendingPane = when (result) {
                        is PageSwipe.To -> result.target
                        is PageSwipe.Skip -> skipPaneLatest.value()
                        PageSwipe.Stay -> paneAtStart
                    }

                    scope.launch {
                        when (result) {
                            PageSwipe.Stay -> Unit // 上面已处理

                            is PageSwipe.To -> {
                                // 先滑到目标页的位置，再换页 —— commit() 里同步写视觉
                                // 锚点，紧接着 snapTo(0f) 归零；两者必须在同一帧，
                                // 视觉上才是一整张翻过去，而不是闪回旧页再切新页。
                                offset.animateTo(
                                    PlayerSwipe.settlePx(paneAtStart, result.target, width),
                                    settle,
                                )
                                commit()
                                pendingCommit = null
                                pendingPane = null
                                offset.snapTo(0f)
                            }

                            is PageSwipe.Skip -> {
                                // 越过这张 → 当前页滑出屏幕，切歌，新页（图片页）从反侧滑入。
                                val outPx = if (result.dir == SwipeSwitch.NEXT) -width else width
                                offset.animateTo(outPx, settle)
                                commit()
                                pendingCommit = null
                                pendingPane = null
                                offset.snapTo(-outPx)
                                offset.animateTo(
                                    0f,
                                    tween(MotionPrefs.ms(PlayerSwipe.SkipSettleMs), easing = AppVisual.Motion.Ease),
                                )
                            }
                        }
                    }
                }
            },
            onDragCancel = {
                tracking = false
                if (instantLatest.value) {
                    scope.launch(start = CoroutineStart.UNDISPATCHED) { offset.snapTo(0f) }
                } else {
                    scope.launch { offset.animateTo(0f, settle) }
                }
            },
        )
        }
    }
}
