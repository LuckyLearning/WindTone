package com.luckylearning.windtone.ui
import com.luckylearning.windtone.state.PlaybackProgress

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.LocalSmoothFlags
import com.luckylearning.windtone.ui.theme.Radius
import com.luckylearning.windtone.ui.theme.MotionPrefs
import com.luckylearning.windtone.ui.theme.motionTweenFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.lyrics.LyricLine
import com.luckylearning.windtone.lyrics.Lyrics
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull

/**
 * 歌词面板：
 *  - 有时间轴 -> 自动居中滚动 + 当前行高亮 + 点击某行跳转
 *  - 双语 -> 主行下显示翻译副行
 *  - 纯文本 -> 普通滚动
 *  - 无歌词 -> 给出获取歌词的提示
 *
 * 性能：进度以 `State<PlaybackProgress>` 传入（延迟读取）。
 * 面板内部用 `derivedStateOf` 把「每 250ms 变一次的位置」折算成
 * 「只在换行时才变一次的行号」，因此歌词列表不再跟着进度条逐帧重组。
 */
@Composable
fun LyricsPane(
    lyrics: Lyrics,
    loading: Boolean,
    progressState: State<PlaybackProgress>,
    offsetMs: Int,
    scale: Float,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
    // 车载模式：字号整体再放大 [CAR_LYRIC_BOOST] 倍。
    // 车机屏幕离驾驶位更远（约 60~70cm），手机那套 15.5 / 17.5sp 在
    // 1707dp 宽屏上会显得又小又空，瞄一眼读不清。这里直接折叠进 scale，
    // 内部所有字号 / 行距计算一行都不用改。
    carMode: Boolean = false,
    /**
     * 长按某一行：回调该行的**时间戳**（纯文本歌词没有时间轴，不会触发）。
     *
     * 用来做「就唱到这句」的偏移校准（批次 10.4-②）——用户听到唱到哪一句时
     * 直接长按那一行，比在设置里按 ±100ms 试错直观得多。传 null 关闭该手势。
     */
    /** 长按歌词行：(行号, 该行 timeMs)；null = 不接管长按 */
    onLineLongPress: ((Int, Long) -> Unit)? = null,
    /**
     * 点歌词行是否跳转到那一句（v1.1.23，默认关）。
     *
     * 关掉后整行不可点：车机上歌词区需要上下拖动，而「可点」会把带位移的滑动
     * 判成点击，播放进度就莫名其妙跳走。
     */
    tapSeeks: Boolean = false,
    /** 无歌词态 / 歌词不对时的入口：打开「搜索歌词」 */
    onSearchLyrics: (() -> Unit)? = null,
) {
    val effectiveScale = if (carMode) scale * CAR_LYRIC_BOOST else scale
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when {
            loading -> LyricsLoading()

            lyrics.isEmpty -> NoLyricsHint(onSearchLyrics, carMode)

            !lyrics.synced -> PlainLyrics(lyrics, effectiveScale)

            else -> SyncedLyrics(
                lyrics = lyrics,
                progressState = progressState,
                offsetMs = offsetMs,
                scale = effectiveScale,
                onSeekTo = onSeekTo,
                onLineLongPress = onLineLongPress,
                tapSeeks = tapSeeks,
            )
        }
    }
}

/**
 * 车载模式歌词放大系数。手机正文 15.5sp × 1.5 ≈ 23sp、当前行 21sp × 1.5 ≈ 31.5sp，
 * 与效果图 ㊲「车机歌词明显大于手机」的意图一致，同时不至于大到一行放不下几个字。
 */
private const val CAR_LYRIC_BOOST = 1.5f

/** 非当前句基础字号（sp，再乘用户字号 scale）：15.5 × 1.5 ≈ 23sp（车机） */
private const val BASE_LYRIC_FONT_SP = 15.5f

/**
 * 当前句统一字号（sp，再乘用户字号 scale）。
 *
 * 固定为 15.5 的约 1.35 倍（车机 21 × 1.5 ≈ 31.5sp）：每句当前歌词的字号
 * 完全一致，彻底消除「按句长动态收缩」造成的行间大小不一。刻意比历史上的
 * 28sp 小一些，避免长句统一放到 28sp 后折成多行、行高变化过大。
 */
private const val ACTIVE_LYRIC_FONT_SP = 21f

/**
 * 当前句相对视口正中向上提的行数。
 *
 * 车机歌词底部有歌名 / 进度条 / 控制键，放正中在视觉上偏下（截图看约低 2 行）；
 * 向上提 2 行后当前句略高于中线，下方能多露出两句「接下来要唱」的歌词。
 * 行距 = 行高 30sp × scale + 行间 3dp，与 [SyncedLyrics] 的排版一致。
 */
internal const val ACTIVE_LINE_RAISE_LINES = 2f

/**
 * 当前句顶边在视口里的目标 y（px）：按视口居中后再上提 [ACTIVE_LINE_RAISE_LINES]
 * 个「行距」，且不越过视口顶部（小窗时至少贴着顶边）。纯函数，单测覆盖。
 */
internal fun lyricAnchorTopPx(
    viewportHeightPx: Float,
    itemHeightPx: Float,
    lineStepPx: Float,
): Float = ((viewportHeightPx - itemHeightPx) / 2f - lineStepPx * ACTIVE_LINE_RAISE_LINES)
    .coerceAtLeast(0f)

/** 歌词加载中的占位：三行渐隐灰条，比转圈更贴近最终形态 */
@Composable
private fun LyricsLoading() {
    val scheme = MaterialTheme.colorScheme
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxWidth(),
    ) {
        repeat(3) { i ->
            Box(
                Modifier
                    .fillMaxWidth(if (i == 1) 0.62f else 0.46f)
                    .height(14.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(scheme.surfaceContainerHighest.copy(alpha = 0.7f))
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun NoLyricsHint(onSearchLyrics: (() -> Unit)? = null, carMode: Boolean = false) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(28.dp),
    ) {
        Text(
            stringResource(R.string.lyrics_none),
            style = if (carMode) MaterialTheme.typography.titleLarge
            else MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(R.string.lyrics_fetch_order_hint),
            style = if (carMode) MaterialTheme.typography.bodyMedium
            else MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            lineHeight = if (carMode) 24.sp else 18.sp,
        )
        if (onSearchLyrics != null) {
            Spacer(Modifier.height(if (carMode) 20.dp else 8.dp))
            if (carMode) {
                // 车机：原先是小号 TextButton（~40dp 高），行驶中按不准。
                // 升为实心主按钮，高度对齐 CAR_TOUCH_TARGET（76dp 触控目标）。
                Button(
                    onClick = onSearchLyrics,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier
                        .heightIn(min = CAR_TOUCH_TARGET)
                        .widthIn(min = 240.dp),
                ) {
                    Text(
                        stringResource(R.string.lyrics_search),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            } else {
                TextButton(onClick = onSearchLyrics) {
                    Text(stringResource(R.string.lyrics_search))
                }
            }
        }
    }
}

@Composable
private fun PlainLyrics(lyrics: Lyrics, scale: Float) {
    val scroll = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.lyrics_plain_text_no_timeline),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 14.dp),
        )
        lyrics.lines.forEach { line ->
            Text(
                text = line.text.ifEmpty { " " },
                fontSize = (15 * scale).sp,
                lineHeight = (26 * scale).sp,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun SyncedLyrics(
    lyrics: Lyrics,
    progressState: State<PlaybackProgress>,
    offsetMs: Int,
    scale: Float,
    onSeekTo: (Long) -> Unit,
    onLineLongPress: ((Int, Long) -> Unit)?,
    tapSeeks: Boolean,
) {
    val listState = rememberSmoothLazyListState()
    val density = LocalDensity.current
    val lyricAnimOff = LocalSmoothFlags.current.lyricAnimOff
    var userPausedUntil by remember { mutableLongStateOf(0L) }
    var programmatic by remember { mutableStateOf(false) }

    // 关键优化：把每 250ms 刷新一次的位置，折算成「只在切换行时变」的索引。
    val indexState = remember(lyrics, offsetMs) {
        derivedStateOf { lyrics.indexAt(progressState.value.positionMs + offsetMs) }
    }
    val currentIndex by indexState

    LaunchedEffect(listState) {
        // 手指按下就是用户的滚动，哪怕此刻自动跟随的 animateScrollToItem 还占着滚动。
        // 只看 isScrollInProgress 会漏掉这一下：程序滚动已经把 scrolling 置真，
        // programmatic 要等动画协程的 finally 才变回 false，中间的拖动不会再发一次。
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                userPausedUntil = System.currentTimeMillis() + 4000L
            }
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { scrolling ->
                if (scrolling && !programmatic) {
                    // 用户手动滚动后暂停自动跟随 4 秒，避免「抢滚动」
                    userPausedUntil = System.currentTimeMillis() + 4000L
                }
            }
    }

    // 行距（主行 lineHeight 30sp×scale + 行间 3dp）。当前句在居中基础上再上提这里的 2 倍。
    val lineStepPx = with(density) { (30f * scale).sp.toPx() + 3.dp.toPx() }

    // 跟随：监听「当前行索引 + 视口高度」，任一变化都把当前行滚回锚点
    //（视口正中向上提 2 行——底部有播放控制条，放正中会显得偏下）。
    //
    // 为什么不能只监听 currentIndex（旧实现）：视口高度会变——车机进入沉浸态时
    // 顶栏 / 控制键收起，歌词区突然变高；初次布局时视口还是 0。这些时刻
    // 行索引没变，旧 effect 不执行，当前行就停在旧位置，看起来沉到屏幕底部。
    // snapshotFlow 在视口尺寸或索引任一变化时都会重新发射，顺带解决了
    // 「viewportH == 0 直接 return 后再也不校正」的初次布局问题。
    LaunchedEffect(listState, density, scale, indexState) {
        snapshotFlow {
            val h = listState.layoutInfo.viewportSize.height
            if (h <= 0) null else h to currentIndex
        }
            .filterNotNull()
            .distinctUntilChanged()
            .collect { (viewportH, index) ->
                if (index < 0) return@collect
                if (System.currentTimeMillis() < userPausedUntil) return@collect
                programmatic = true
                try {
                    // 换行后当前句的偏移要按它**实际测量高度**算中心：歌词长短不同会
                    // 折成 1 / 2 行，再加翻译行，继续用固定估算值会把当前句放偏。
                    // 先等一帧拿到新布局，可见时直接量，不在视口内才退回单行估算。
                    withFrameNanos { }
                    val measured = listState.layoutInfo.visibleItemsInfo
                        .firstOrNull { it.index == index }
                        ?.size
                        ?.takeIf { it > 0 }
                    val itemHeight = measured ?: with(density) {
                        ((30f * scale).sp.toPx() + 16.dp.toPx()).toInt()
                    }
                    val anchorTop = lyricAnchorTopPx(viewportH.toFloat(), itemHeight.toFloat(), lineStepPx)
                    val target = -anchorTop
                    if (lyricAnimOff) {
                        // 流畅模式（3b）：不走默认 300ms+ 的 spring 滚动，改为约 120ms 的短动画。
                        // 当前句可见时直接按实测坐标算位移，一次平滑落位；大跨度跳转按平均行高
                        // 分几步逼近（每步仍 120ms），最后仍偏得离谱才瞬时补正。
                        val desiredTop = anchorTop
                        var attempts = 0
                        while (attempts < 4) {
                            val visible = listState.layoutInfo.visibleItemsInfo
                            val info = visible.firstOrNull { it.index == index }
                            val delta = if (info != null) {
                                info.offset - desiredTop
                            } else {
                                val first = visible.firstOrNull() ?: break
                                val avg = visible.map { it.size }.average().toFloat().takeIf { it > 1f }
                                    ?: itemHeight.toFloat()
                                first.offset + (index - first.index) * avg - desiredTop
                            }
                            if (kotlin.math.abs(delta) <= 1f) break
                            listState.animateScrollBy(
                                delta,
                                tween(MotionPrefs.ms(AppVisual.Motion.LyricMs), easing = AppVisual.Motion.Ease),
                            )
                            attempts++
                        }
                        val finalInfo = listState.layoutInfo.visibleItemsInfo
                            .firstOrNull { it.index == index }
                        if (finalInfo == null ||
                            kotlin.math.abs(finalInfo.offset - desiredTop) > 2f
                        ) {
                            listState.scrollToItem(index, target.toInt())
                        }
                    } else {
                        listState.animateScrollToItem(index, target.toInt())
                        if (measured == null) {
                            // 大跨度跳转（点歌词 / 拖动进度）：滚到之后按实测高度补一次到位，
                            // 避免多行当前句落点偏一截。
                            withFrameNanos { }
                            val info = listState.layoutInfo.visibleItemsInfo
                                .firstOrNull { it.index == index } ?: return@collect
                            val desiredTop = lyricAnchorTopPx(
                                viewportH.toFloat(),
                                info.size.toFloat(),
                                lineStepPx,
                            )
                            val delta = info.offset - desiredTop
                            if (kotlin.math.abs(delta) > 1f) {
                                listState.animateScrollBy(delta)
                            }
                        }
                    }
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    // 协程取消（切歌 / 离开页面）必须继续向上传播，否则滚动协程被吞掉后
                    // LaunchedEffect 无法及时结束，下一次挂载还会沿用旧的 programmatic 状态。
                    throw ce
                } catch (_: Throwable) {
                    // 滚动被用户手势打断（MutatePriority 抢占）等：保持锚点即可，不打断自动跟随。
                } finally {
                    programmatic = false
                }
            }
    }

    // 两个回调必须在重组之间保持**同一个实例**：item 的 content lambda 每次
    // 执行都会新建 lambda（捕获了 line.timeMs），参数一变 LyricLineItem 就无法
    // 被跳过，于是换行时全部可见行（车机 10~15 行）各自重跑组合 + 文本布局。
    // 提到外面用 remember 固定住，item 里只做「传 / 不传 null」的选择。
    val lineClick: ((Long) -> Unit)? = remember(tapSeeks, onSeekTo) {
        if (!tapSeeks) null else { { t -> if (t >= 0) onSeekTo(t) } }
    }
    val lineLongPress: ((Int, Long) -> Unit)? = remember(onLineLongPress) { onLineLongPress }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 140.dp, horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // key 用下标而不是 timeMs：同一首里有多行 timeMs == -1（纯文本行），
        // 用作 key 会重复而导致崩溃。歌词列表在切歌前是静态的，下标即稳定身份。
        itemsIndexed(
            items = lyrics.lines,
            key = { index, _ -> index },
            contentType = { _, _ -> "lyricLine" },
        ) { index, line ->
            LyricLineItem(
                line = line,
                index = index,
                active = index == currentIndex,
                scale = scale,
                // 关闭时传 null：整行不再可点，滑动不会被当成点击
                onClick = if (line.timeMs >= 0) lineClick else null,
                // 没有时间轴的行（`timeMs < 0`）不参与校准：拿它算偏移只会算出一个
                // 无意义的巨大数字，等于把偏移一次搞坏。
                onLongClick = if (line.timeMs >= 0) lineLongPress else null,
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun LyricLineItem(
    line: LyricLine,
    index: Int,
    active: Boolean,
    scale: Float,
    /**
     * 点击这一行跳转。签名带时间而不是无参，是为了让调用方能把**同一个** lambda
     * 实例传下来（无参版本必须在 item 里新建一份来捕获 `line.timeMs`，
     * 参数一变本组件就无法被跳过）。
     */
    onClick: ((Long) -> Unit)?,
    /** 长按这一行（校准偏移用）；null = 不接管长按 */
    onLongClick: ((Int, Long) -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val lyricAnimOff = LocalSmoothFlags.current.lyricAnimOff
    // 透明度只在 graphicsLayer 里读 State：原来 `by` 读值让行内容在 120ms 的过渡里
    // 每帧重组（换行时相邻两行同时动）。流畅模式（2b）用 snap 直接跳到目标透明度，
    // 保留当前句放大字号，只去掉过渡动画。
    val alphaState = animateFloatAsState(
        // v1.3.84：非当前句的淡出从 0.42 提到 0.55 —— 浅色主题下 0.42 的墨字对浅底只有约 2.6:1，
        // 提到 0.55 后约 3.7:1（≥ 3:1 验收口径），深色下也仍与当前句区分明显。
        targetValue = if (active) 1f else 0.55f,
        animationSpec = if (lyricAnimOff) snap() else motionTweenFloat(AppVisual.Motion.LyricMs),
        label = "lyricAlpha",
    )

    // 两个手势都没有时**不挂 clickable**：`combinedClickable` 的 onClick 不可为空，
    // 传个空 lambda 会让这一行变成「可点但什么都不做」——在 Compose 里它仍然吃掉
    // 手势，父级的滚动就会变得迟钝。干脆整条 modifier 不加。
    val click = onClick
    val longPress = onLongClick
    val gestureModifier = if (click != null || longPress != null) {
        Modifier.combinedClickable(
            onClick = { click?.invoke(line.timeMs) },
            onLongClick = if (longPress != null) { { longPress(index, line.timeMs) } } else null,
        )
    } else {
        Modifier
    }
    val corner = remember { RoundedCornerShape(Radius.m) }
    // v1.3.84 统一主题：手机 / 车机都读当前 colorScheme（不再有 PhonePlayerColors 深色假设）。
    // 当前句用 onBackground + primary 淡底，下方再加一段 28×4dp primary 短标；
    // 上下句 / 翻译用 lyricSecondaryColor（深色 onSurfaceVariant；浅色向 onBackground 混 20%，
    // 对背景渐变与封面遮罩均 ≥ 3:1，见 PlayerContrastTest）。
    val secondary = lyricSecondaryColor(scheme.background, scheme.onBackground, scheme.onSurfaceVariant)
    val activeColor = scheme.onBackground
    val activeBackdrop = scheme.primary.copy(alpha = 0.10f)
    val lineColor = if (active) activeColor else secondary
    val translationColor = if (active) {
        activeColor.copy(alpha = 0.8f)
    } else {
        secondary
    }

    val text = line.text.ifEmpty { "♪" }
    val baseFont = BASE_LYRIC_FONT_SP * scale
    // 所有当前行共用同一套放大字号：不再按每句文本长度逐行收小（v1.3.86 的
    // 二分收小会让短句放到 28sp、长句只剩接近 15.5sp，同一首歌里「有的行很大、
    // 有的行没那么大」）。统一字号后每句放大程度一致；超长句放大后可能比常态
    // 多折一行，这是正常排版，自动居中会按实测行高重新定位。
    val activeFont = ACTIVE_LYRIC_FONT_SP * scale

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(corner)
            .background(
                when {
                    !active -> Color.Transparent
                    else -> activeBackdrop
                },
            )
            // 当前句短标（28×4dp 品牌色）画在底部 padding 里，不参与布局：
            // 之前短标 + 字号 28/15.5 的切换会让行高在换句瞬间跳变，
            // LazyColumn 重排 + 自动居中二次修正就是「上下抖一下」的来源。
            .drawBehind {
                if (!active) return@drawBehind
                val barW = 28.dp.toPx()
                val barH = 4.dp.toPx()
                drawRoundRect(
                    color = scheme.primary,
                    topLeft = Offset((size.width - barW) / 2f, size.height - 7.dp.toPx()),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                )
            }
            .then(gestureModifier)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // 字重 / 行高全行一致，当前行只换统一放大字号与颜色 / 透明度 / 底板 / 短标；
            // 当前行字号固定、不随文本长度变化（见上方 ACTIVE_LYRIC_FONT_SP 的注释）。
            Text(
                text = text,
                // ⚠️ `Modifier.alpha(float)` 不是快路径：alpha 一变就重建 modifier
                // 实例、更新 LayoutNode，于是这一行每帧重组并**重跑文本布局**
                // （320ms 动画 × 60fps ≈ 19 帧，换行时两行同时动）。
                // `graphicsLayer` 只改图层参数，不重组也不重排。
                modifier = Modifier.graphicsLayer { this.alpha = alphaState.value },
                color = lineColor,
                fontSize = (if (active) activeFont else baseFont).sp,
                fontWeight = FontWeight.Medium,
                lineHeight = (30f * scale).sp,
                textAlign = TextAlign.Center,
            )
            line.translation?.let { tr ->
                Spacer(Modifier.height(3.dp))
                Text(
                    text = tr,
                    // 同上：走图层快路径，别用 Modifier.alpha
                    modifier = Modifier.graphicsLayer { this.alpha = if (active) 0.85f else alphaState.value * 0.8f },
                    color = translationColor,
                    fontSize = (13 * scale).sp,
                    lineHeight = (18 * scale).sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** 简单的歌词来源提示条 */
@Composable
fun LyricSourceChip(label: String, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}
