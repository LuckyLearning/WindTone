package com.luckylearning.windtone.ui
import com.luckylearning.windtone.state.PlaybackProgress

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.CoverRepository
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.LocalLowPerformance
import com.luckylearning.windtone.ui.theme.LocalSmoothFlags
import com.luckylearning.windtone.ui.theme.MotionPrefs
import com.luckylearning.windtone.ui.theme.glassBgAdaptive
import com.luckylearning.windtone.ui.theme.glassBorderAdaptive
import com.luckylearning.windtone.ui.theme.loopMs
import com.luckylearning.windtone.ui.theme.motionSpec
import com.luckylearning.windtone.ui.theme.isDarkScheme
import com.luckylearning.windtone.ui.theme.windShadow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow

/**
 * 时长格式化。
 * 原实现走 `String.format` + `Formatter` 解析，列表里每行每帧都要调用一次，
 * 这里改成手写拼接，并顺手支持超过一小时的长度（1:02:03）。
 */
fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "--:--"
    val total = ms / 1000
    val m = total / 60
    val s = total % 60
    return buildString(8) {
        if (m >= 60) {
            append(m / 60)
            append(':')
            val mm = m % 60
            if (mm < 10) append('0')
            append(mm)
        } else {
            append(m)
        }
        append(':')
        if (s < 10) append('0')
        append(s)
    }
}

fun formatBytes(bytes: Long): String = when {
    bytes <= 0 -> "-"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${(bytes / 1024.0).toInt()} KB"
    else -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
}

/**
 * 专辑封面：有内嵌图就用图，没有就画一个唱片占位。
 *
 * 走 [CoverRepository.cover]，它带「解码后位图」的 LRU 缓存。
 * 此前每次滚回可见区域都要重新解码一遍封面，是长列表掉帧的主要来源之一。
 */
@Composable
fun CoverArt(
    song: Song?,
    size: Dp,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp,
    circular: Boolean = false,
    fillContainer: Boolean = false,
    /** 播放页中心封面即使开启「不加载封面」也保留（用户拍板：列表等关，播放页留） */
    keepInSmooth: Boolean = false,
) {
    val appContext = LocalContext.current.applicationContext
    val density = LocalDensity.current
    // 流畅模式「不加载封面」：不查缓存、不发解码 / 在线封面请求，只保留确定性渐变 + 首字。
    // 读 CompositionLocal 而不是快照：切换子开关后已挂载的封面立即恢复 / 关闭。
    val coverOff = LocalSmoothFlags.current.coverOff && !keepInSmooth
    // 大屏（车机）上封面尺寸不适合写死 dp，允许调用方传 fillContainer 让父级决定边长；
    // 仍按 400dp 起步，避免父级尺寸尚未测量时解出过小的位图。
    val decodeDp = if (fillContainer && size < 400.dp) 400.dp else size
    // 解码尺寸 = 显示尺寸：roundToPx() 已经是物理像素，**不能再乘倍率**。
    // 旧实现乘 2（= 4 倍面积），播放页封面 803px 会解成 1606px（5.2MB），
    // 列表 143px 解成 286px。余量只给大图，由 targetPxFor 统一处理。
    val targetPx = if (coverOff) 0 else CoverRepository.targetPxFor(with(density) { decodeDp.roundToPx() })

    // 初值直接同步取内存位图缓存：命中时首帧就画图，不再经历
    // 「先画占位 → LaunchedEffect 调度 → 再重组画图」这一轮闪烁与开销。
    // 旧实现无条件 `bitmap = null`，快速下滑时每一行都闪一下并多吃一轮重组。
    var bitmap by remember(song?.stableKey, targetPx, coverOff) {
        mutableStateOf(if (coverOff) null else song?.let { CoverRepository.peek(it, targetPx) })
    }

    LaunchedEffect(song?.stableKey, targetPx, coverOff) {
        if (coverOff) {
            bitmap = null
            return@LaunchedEffect
        }
        val s = song ?: return@LaunchedEffect
        // 首帧已命中缓存就不必再发请求（cover() 也会同步命中，但省一次协程调度与重组）。
        if (CoverRepository.peek(s, targetPx) != null) return@LaunchedEffect
        // 在线曲的封面是「先解析地址再下载」两步网络：刚起播那几秒常常拿不到，
        // 而 LaunchedEffect 只跑一次 —— 结果是封面页永远停在渐变占位，用户滑走再回来才有图。
        // 本地曲没封面就是真没有，不做重试（否则大库下滑会成倍放大 IO）。
        var attempt = 0
        while (true) {
            val bmp = runCatching { CoverRepository.cover(appContext, s, targetPx) }.getOrNull()
            if (bmp != null) {
                bitmap = bmp
                return@LaunchedEffect
            }
            if (!s.isOnline || attempt >= COVER_RETRIES) return@LaunchedEffect
            attempt++
            delay(1_200L * attempt)
        }
    }

    // shape 必须 remember：`RoundedCornerShape` 每次重组都是新实例，下游的
    // `clip`/`background` 就无法跳过重组。固定值的 CircleShape 是常量，不受影响。
    val shape = remember(cornerRadius, circular) {
        if (circular) CircleShape else RoundedCornerShape(cornerRadius)
    }
    val sized = if (fillContainer) modifier.fillMaxSize() else modifier.size(size)
    val coverKey = song?.stableKey ?: ""
    // 占位渐变按 key 是确定的，但 coverBrush() 每次调用都 new 一个 Brush 实例；
    // 不 remember 会让 background() 每次重组都拿到新对象 → 触发重绘。
    val coverBrush = remember(coverKey) { AppVisual.coverBrush(coverKey) }
    Box(
        modifier = sized
            .clip(shape)
            .background(coverBrush),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            // ⚠️ 必须 remember：`asImageBitmap()` 每次调用都返回一个**新的**包装对象
            // （底层 Bitmap 是同一个），而 `Image(bitmap = …)` 内部是
            // `remember(bitmap) { BitmapPainter(bitmap) }` —— 包装对象一变，
            // painter 每次重组重建，等于丢掉 Compose 对 ImageBitmap 的缓存、
            // 重新 prepareToDraw。列表里每一行封面都会因此重画。
            val imageBitmap = remember(bmp) { bmp.asImageBitmap() }
            Image(
                bitmap = imageBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            // 设计规范 v2：缺省封面不再画统一的灰音符，改成「首字 + 六档确定性渐变」。
            // 取档按 stableKey 哈希（见 AppVisual.coverPaletteIndex），同一首歌永远同一色，
            // 扫一眼就能靠颜色定位；六档都过白字对比，深色主题下不改色、只压亮度。
            Text(
                text = AppVisual.coverInitial(song?.title.orEmpty()),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.34f).coerceIn(11f, 96f).sp,
                maxLines = 1,
            )
        }
    }
}

// ================================================================ 歌曲行

/** 真实格式与平均码率（由 mimeType / 扩展名与文件大小÷时长推算，不虚报）。 */
private fun songFormatInfo(song: Song): String? {
    val raw = song.mimeType?.substringAfter('/')?.uppercase()
        ?: song.displayName.substringAfterLast('.', "").uppercase()
    val format = when (raw) {
        "FLAC", "X-FLAC" -> "FLAC"
        "MPEG", "MP3" -> "MP3"
        "MP4", "M4A", "AAC", "X-M4A" -> "M4A"
        "WAV", "X-WAV", "WAVE" -> "WAV"
        "OGG", "VORBIS" -> "OGG"
        "OPUS" -> "OPUS"
        "AMR", "AMR-WB" -> "AMR"
        else -> raw.take(4).takeIf { it.isNotBlank() }
    } ?: return null
    val kbps = if (song.durationMs > 0L && song.sizeBytes > 0L) {
        song.sizeBytes * 8L / song.durationMs
    } else 0L
    return if (kbps > 0L) "$format · $kbps kbps" else format
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun SongRow(
    song: Song,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onMore: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
    large: Boolean = false,
    /** 非 null 时进入多选视觉：左侧出现勾选框，选中行整体高亮 */
    selected: Boolean? = null,
    /**
     * 行尾附加控件（画在卡片**里面**、移除/更多按钮之后）。
     * 目前只给「长按拖动排序」的歌单用：行尾放拖动柄；该列表不放 ✕，移除走多选/菜单。
     */
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val haptic = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    val tint = if (isCurrent) scheme.primary else scheme.onSurface
    val coverSize = if (large) 64.dp else 48.dp
    val textGap = if (large) 18.dp else 12.dp
    val padV = if (large) 12.dp else 8.dp
    val checked = selected == true
    // 车机专用：方向盘按键 / 中控旋钮操作时没有触摸点，焦点必须画得出来
    var focused by remember { mutableStateOf(false) }

    Surface(
        border = if (large && focused) BorderStroke(3.dp, scheme.primary) else null,
        color = when {
            checked -> scheme.primaryContainer.copy(alpha = 0.75f)
            isCurrent -> scheme.primaryContainer.copy(alpha = 0.55f)
            else -> scheme.surfaceContainerLow
        },
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (large) 10.dp else 16.dp,
                vertical = if (large) 4.dp else 6.dp,
            )
            .pressScale()
            .clip(MaterialTheme.shapes.medium)
            .onFocusChanged { if (large) focused = it.isFocused }
            .focusable(large)
            .combinedClickable(
                onClick = onClick,
                // onLongClick 传 null 时**必须**让 combinedClickable 也拿到 null：
                // 否则它依旧会侦测并消费长按手势，上层「长按拖动排序」就永远收不到事件。
                onLongClick = onLongClick?.let { cb ->
                    {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        cb()
                    }
                },
            ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = padV, bottom = padV),
        ) {
            if (selected != null) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = { onClick() },
                    modifier = Modifier.size(if (large) 40.dp else 34.dp),
                )
                Spacer(Modifier.width(if (large) 10.dp else 6.dp))
            }
            CoverArt(song = song, size = coverSize, cornerRadius = if (large) 14.dp else 10.dp)
            Spacer(Modifier.width(textGap))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 当前播放项：歌名前挂三根轻跳的短竖条（暂停/关动画时冻结），
                    // 只靠文字变色+加粗在长列表里一眼找不出「哪首正在响」。
                    if (isCurrent) {
                        NowPlayingBars(isPlaying = isPlaying)
                        Spacer(Modifier.width(if (large) 8.dp else 6.dp))
                    }
                    Text(
                        text = song.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = if (large) MaterialTheme.typography.titleLarge
                        else MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                        color = tint,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Spacer(Modifier.height(if (large) 5.dp else 3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val formatInfo = remember(song.mimeType, song.displayName, song.sizeBytes, song.durationMs) {
                        songFormatInfo(song)
                    }
                    val sub = if (formatInfo == null) song.artistOrUnknown
                    else "${song.artistOrUnknown} · $formatInfo"
                    Text(
                        text = sub,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = if (large) MaterialTheme.typography.bodyLarge
                        else MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    // 只在**确有**外挂歌词文件时才挂徽标。
                    //
                    // 这里原先是 `if (hasSidecarLyric) "LRC" else "内嵌"`，而 `Song` 根本没有
                    // 「内嵌歌词」的探测字段（见 Song.kt，只有 `lrcUri`）——于是**任何**没有
                    // 外挂歌词的歌都会被标成「内嵌」，包括压根没有歌词的。v1.1.6 模拟器冒烟
                    // 实测：8 首测试曲里 5 首被误标，实际只有 1 首真带 USLT。
                    //
                    // 取舍：要「准确标注内嵌歌词」得在扫描期读一遍每个文件的标签并入库（schema
                    // 变更 + 全库额外 IO），收益只是列表里一个小徽标 → 不划算。所以改为**宁可
                    // 不显示，也不虚报**：有外挂歌词才提示 LRC。
                    if (song.hasSidecarLyric) {
                        Spacer(Modifier.width(6.dp))
                        LyricBadge("LRC")
                    }
                }
            }
            Spacer(Modifier.width(if (large) 14.dp else 8.dp))
            Text(
                text = formatDuration(song.durationMs),
                style = if (large) MaterialTheme.typography.bodyLarge
                else MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
            )
            when {
                onRemove != null -> IconButton(onClick = onRemove, modifier = Modifier.largeSize(large)) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.cd_remove_from_playlist),
                        tint = scheme.onSurfaceVariant,
                    )
                }
                // 长按才能操作发现性太差，这里给一个显式的「更多」入口
                onMore != null -> IconButton(onClick = onMore, modifier = Modifier.largeSize(large)) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = stringResource(R.string.cd_more_actions),
                        tint = scheme.onSurfaceVariant,
                    )
                }
            }
            trailingIcon?.invoke()
        }
    }
}

/** 车机档位：把图标按钮撑到 56dp 触控目标（配合 64dp 行高） */
private fun Modifier.largeSize(large: Boolean): Modifier =
    if (large) size(56.dp) else this

/**
 * 当前播放曲目的小标识：三根错峰伸缩的短竖条（12dp 高，整体约 11dp 宽）。
 *
 * - 正在播放：三根柱按 620 / 780 / 900ms 周期轻跳，一眼可辨；
 * - 已暂停：冻结成静态高低柱，仍标明「这是当前曲」但不跳动；
 * - 系统关闭动画：`loopMs` 冻结在起点，不产生高频循环。
 *
 * 动画值只在 `graphicsLayer` 的绘制阶段读取（延迟读），不触发逐帧重组；
 * 尺寸刻意压得比文字小，不抢歌名。
 */
@Composable
internal fun NowPlayingBars(isPlaying: Boolean, modifier: Modifier = Modifier) {
    // 暂停态退到 onSurfaceVariant（随主题明暗取色），不在 token 里写死中性灰
    val tint = if (isPlaying) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.onSurfaceVariant
    val label = stringResource(
        if (isPlaying) R.string.cd_now_playing_indicator else R.string.tile_paused,
    )
    val periods = remember { intArrayOf(620, 780, 900) }
    val starts = remember { floatArrayOf(0.35f, 0.6f, 0.45f) }
    val paused = remember { floatArrayOf(0.34f, 0.62f, 0.46f) }
    // 流畅模式（低性能设备 / 车机）不启动这个常驻循环动画：列表里「正在播放」行
    // 的跳动竖条每帧都在改缩放，弱 GPU / CPU 上不值得；给静态高度即可。
    val scales: List<State<Float>>? = if (LocalLowPerformance.current) {
        null
    } else {
        val transition = rememberInfiniteTransition(label = "nowPlayingBars")
        periods.indices.map { i ->
            transition.animateFloat(
                initialValue = starts[i],
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(loopMs(periods[i]), easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "nowPlayingBar$i",
            )
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .height(12.dp)
            .semantics { contentDescription = label },
    ) {
        for (i in periods.indices) {
            Box(
                Modifier
                    .padding(horizontal = 1.dp)
                    .width(2.5.dp)
                    .height(12.dp)
                    .graphicsLayer {
                        val anim = scales?.get(i)?.value ?: 0.72f
                        scaleY = if (isPlaying) anim else paused[i]
                        transformOrigin = TransformOrigin(0.5f, 1f)
                    }
                    .background(tint, RoundedCornerShape(1.5.dp)),
            )
        }
    }
}

/** 歌曲行上的小徽标：目前只有「这首歌有独立歌词文件」一种含义。 */
@Composable
private fun LyricBadge(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
        shape = MaterialTheme.shapes.extraSmall,
    ) {
        Text(
            text = text,
            fontSize = 9.sp,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
        )
    }
}

// ================================================================ 迷你播放条

/**
 * 底部迷你播放条。
 *
 * 改动：从「贴底直角区块」改成浮动圆角卡片，并补上了三处易用性缺口——
 * 进度条可点击/拖拽跳转、封面左右滑切歌、双击暂停。
 */
@Composable
fun MiniPlayer(
    song: Song?,
    isPlaying: Boolean,
    progressFlow: StateFlow<PlaybackProgress>,
    onExpand: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    /** UI v2 阶段四：手机迷你条也支持收藏（此前仅车机大播放条有）；传 null 则不显示该键。 */
    isFavorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
) {
    if (song == null) return
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val coverSize = if (large) 64.dp else 46.dp
    val btnSize = if (large) 64.dp else 46.dp
    val iconSize = if (large) 32.dp else 24.dp

    // 按**实际绘制亮度**判断，而不是问系统：主题可被「浅色 / 深色」强制覆盖，
    // 也可由封面取色派生 —— 这两种情况下系统明暗与画出来的明暗都不一定一致。
    val dark = isDarkScheme()
    Surface(
        color = glassBgAdaptive(dark),
        shape = MaterialTheme.shapes.large,
        shadowElevation = 0.dp,
        border = BorderStroke(1.dp, glassBorderAdaptive(dark)),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = if (large) 10.dp else 16.dp, vertical = 8.dp)
            // v2：靛蓝投影 —— 不用 Surface 的固定黑色 shadowElevation，改 Modifier.shadow 上色
            .windShadow(level = 2, shape = MaterialTheme.shapes.large)
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onExpand),
    ) {
        Column {
            MiniProgressBar(
                progressFlow = progressFlow,
                onSeek = onSeek,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(
                    start = 10.dp,
                    end = 4.dp,
                    bottom = if (large) 8.dp else 6.dp,
                ),
            ) {
                // 封面区域：左右滑切歌 + 双击暂停
                Box(
                    modifier = Modifier
                        .size(coverSize)
                        .clip(RoundedCornerShape(12.dp))
                        .swipeAndDoubleTap(
                            onSwipeNext = onNext,
                            onSwipePrevious = onPrevious,
                            onDoubleTap = onToggle,
                        ),
                ) {
                    CoverArt(song = song, size = coverSize, cornerRadius = 12.dp)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        song.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = if (large) MaterialTheme.typography.titleMedium
                        else MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        song.artistOrUnknown,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = if (large) MaterialTheme.typography.bodySmall
                        else MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                if (onToggleFavorite != null) {
                    IconButton(onClick = onToggleFavorite, modifier = Modifier.size(btnSize)) {
                        AnimatedIcon(
                            icon = if (isFavorite) AppIcons.Favorite else AppIcons.FavoriteBorder,
                            contentDescription = stringResource(
                                if (isFavorite) R.string.cd_unfavorite else R.string.cd_favorite
                            ),
                            tint = if (isFavorite) scheme.primary else scheme.onSurfaceVariant,
                            modifier = Modifier.size(iconSize),
                        )
                    }
                }
                IconButton(onClick = onToggle, modifier = Modifier.size(btnSize)) {
                    AnimatedIcon(
                        icon = if (isPlaying) AppIcons.Pause else Icons.Filled.PlayArrow,
                        contentDescription = stringResource(
                            if (isPlaying) R.string.cd_pause else R.string.cd_play
                        ),
                        tint = scheme.onSurface,
                        modifier = Modifier.size(iconSize),
                    )
                }
                IconButton(onClick = onNext, modifier = Modifier.size(btnSize)) {
                    Icon(
                        imageVector = AppIcons.SkipNext,
                        contentDescription = stringResource(R.string.cd_next),
                        tint = scheme.onSurface,
                        modifier = Modifier.size(iconSize),
                    )
                }
            }
        }
    }
}

/** 迷你条上的细进度条：可点击跳转、可拖拽拖动 */
@Composable
private fun MiniProgressBar(
    progressFlow: StateFlow<PlaybackProgress>,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 进度只在 Canvas 的绘制阶段读取（不在组合期解包）：500ms 一跳的进度经
    // rememberSmoothProgress 插值为连续推进，既不重组进度条，也不一跳一跳地颤。
    val progressState = progressFlow.collectAsStateWithLifecycle()
    val smoothFraction = rememberSmoothProgress(progressState)
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val scheme = MaterialTheme.colorScheme
    val dragging = dragFraction != null
    val dragVis = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(dragging) {
        dragVis.animateTo(
            targetValue = if (dragging) 1f else 0f,
            animationSpec = MotionPrefs.spec<Float>(AppVisual.Motion.FastMs, AppVisual.Motion.Ease),
        )
    }

    // pointerInput 的 block 只执行一次，闭包会捕获「当时的」lambda 实例。
    // 用 rememberUpdatedState 包一层，确保拖动结束读到的总是最新的时长。
    val commitLatest = rememberUpdatedState<(Float) -> Unit> { f ->
        dragFraction = null
        onSeek((f * progressState.value.durationMs).toLong())
    }
    val fractionLatest = rememberUpdatedState<(Float) -> Unit> { f -> dragFraction = f }

    Canvas(
        modifier = modifier
            .height(16.dp)
            .seekable(
                onFraction = { fractionLatest.value(it) },
                onCommit = { commitLatest.value(it) },
            ),
    ) {
        val progress = progressState.value
        val drag = dragFraction
        val played: Float
        val buffered: Float
        if (drag != null) {
            played = drag
            buffered = 1f
        } else if (progress.durationMs > 0L) {
            played = smoothFraction.value
            buffered = (progress.bufferedMs.toFloat() / progress.durationMs).coerceIn(played, 1f)
        } else {
            played = 0f
            buffered = 0f
        }
        val vis = dragVis.value
        val trackH = 2.5.dp.toPx() * (1f + 0.6f * vis)
        // 贴在浮条上沿，读起来是一条细进度，点按区域仍是整条 16dp。
        val cy = trackH / 2f
        val radius = trackH / 2f

        drawRoundRect(
            color = scheme.surfaceVariant,
            topLeft = Offset(0f, cy - radius),
            size = Size(size.width, trackH),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius),
        )
        if (buffered > 0f) {
            drawRoundRect(
                color = scheme.primary.copy(alpha = 0.3f),
                topLeft = Offset(0f, cy - radius),
                size = Size(size.width * buffered, trackH),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius),
            )
        }
        if (played > 0f) {
            drawRoundRect(
                color = scheme.primary,
                topLeft = Offset(0f, cy - radius),
                size = Size(size.width * played, trackH),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius),
            )
            if (vis > 0.01f) {
                drawCircle(
                    color = scheme.primary,
                    radius = 6.dp.toPx() * vis,
                    center = Offset(size.width * played, cy),
                )
            }
        }
    }
}

// ================================================================ 手势扩展

/** 横向滑动切歌 + 双击播放/暂停（迷你条封面区域用） */
@Composable
internal fun Modifier.swipeAndDoubleTap(
    onSwipeNext: () -> Unit,
    onSwipePrevious: () -> Unit,
    onDoubleTap: () -> Unit,
    threshold: Float = 70f,
): Modifier {
    val currentOnSwipeNext by rememberUpdatedState(onSwipeNext)
    val currentOnSwipePrevious by rememberUpdatedState(onSwipePrevious)
    val currentOnDoubleTap by rememberUpdatedState(onDoubleTap)
    val currentThreshold by rememberUpdatedState(threshold)
    return this
        .pointerInput(Unit) {
            var accum = 0f
            detectHorizontalDragGestures(
                onDragStart = { accum = 0f },
                onHorizontalDrag = { _, amount -> accum += amount },
                onDragEnd = {
                    val t = currentThreshold
                    if (accum < -t) currentOnSwipeNext() else if (accum > t) currentOnSwipePrevious()
                },
            )
        }
        .pointerInput(Unit) {
            detectTapGestures(onDoubleTap = { currentOnDoubleTap() })
        }
}

/** 进度条：可拖拽、可点击跳转；拖动中实时回调比例，结束时提交 */
@Composable
internal fun Modifier.seekable(
    onFraction: (Float) -> Unit,
    onCommit: (Float) -> Unit,
): Modifier {
    val currentOnFraction by rememberUpdatedState(onFraction)
    val currentOnCommit by rememberUpdatedState(onCommit)
    return this
        .pointerInput(Unit) {
            var last = 0f
            var active = false
            detectHorizontalDragGestures(
                onDragStart = { offset ->
                    if (size.width <= 0) {
                        active = false
                        return@detectHorizontalDragGestures
                    }
                    active = true
                    last = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                    currentOnFraction(last)
                },
                onHorizontalDrag = { change, _ ->
                    if (!active || size.width <= 0) return@detectHorizontalDragGestures
                    last = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                    currentOnFraction(last)
                },
                onDragEnd = {
                    if (active) {
                        active = false
                        currentOnCommit(last)
                    }
                },
                onDragCancel = {
                    if (active) {
                        active = false
                        currentOnCommit(last)
                    }
                },
            )
        }
        .pointerInput(Unit) {
            detectTapGestures(onTap = { offset ->
                if (size.width <= 0) return@detectTapGestures
                val f = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                currentOnFraction(f)
                currentOnCommit(f)
            })
        }
}

// ================================================================ 空态

/**
 * 空态：Canvas 手绘唱片插画 + 明确的行动按钮。
 * 原来只有一段灰色文字，用户看到后不知道下一步该做什么。
 */
@Composable
fun EmptyHint(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    /** 车载模式：标题/正文升档、主/次按钮 ≥ 76dp 高 × 240dp 宽（行驶中好按） */
    carMode: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    // 车载大按钮：与 LyricsPane 无歌词主按钮、CAR_TOUCH_TARGET 同一口径
    val carButtonModifier = if (carMode) Modifier.heightIn(min = CAR_TOUCH_TARGET).widthIn(min = 240.dp) else Modifier
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        EmptyVinyl(size = 128.dp)
        Spacer(Modifier.height(18.dp))
        Text(
            title,
            style = if (carMode) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            subtitle,
            style = if (carMode) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            lineHeight = if (carMode) 24.sp else 19.sp,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = onAction,
                shape = MaterialTheme.shapes.large,
                modifier = carButtonModifier,
            ) {
                if (carMode) Text(actionLabel, style = MaterialTheme.typography.titleMedium)
                else Text(actionLabel)
            }
        }
        if (secondaryActionLabel != null && onSecondaryAction != null) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onSecondaryAction,
                shape = MaterialTheme.shapes.large,
                modifier = carButtonModifier,
            ) {
                if (carMode) Text(secondaryActionLabel, style = MaterialTheme.typography.titleMedium)
                else Text(secondaryActionLabel)
            }
        }
    }
}

/** 用 Canvas 画的简约唱片插画（避免引入任何图片资源） */
@Composable
private fun EmptyVinyl(size: Dp) {
    val scheme = MaterialTheme.colorScheme
    // 空态唱片轻微呼吸：让「这里什么都没有」也有生命力；关动画时 loopMs 冻结在起点。
    // 流畅模式（低性能设备 / 车机）不启动常驻循环动画：空态也每帧唤醒合成太浪费。
    val breathState: State<Float> = if (LocalLowPerformance.current) {
        remember { mutableFloatStateOf(1f) }
    } else {
        val transition = rememberInfiniteTransition(label = "emptyVinyl")
        transition.animateFloat(
            initialValue = 1f,
            targetValue = 1.04f,
            animationSpec = infiniteRepeatable(
                animation = tween(loopMs(2600), easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "emptyBreath",
        )
    }
    val fxOff = LocalSmoothFlags.current.fxOff
    Box(
        modifier = Modifier
            .size(size)
            // 在 layer 阶段读动画值：呼吸动画不触发这个空态块逐帧重组
            .graphicsLayer {
                val b = breathState.value
                scaleX = b
                scaleY = b
            }
            .clip(CircleShape)
            .background(
                if (fxOff) {
                    SolidColor(scheme.surfaceContainerHigh)
                } else {
                    Brush.linearGradient(
                        listOf(
                            scheme.primaryContainer,
                            scheme.secondaryContainer,
                        )
                    )
                }
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val c = center
            val r = this.size.minDimension / 2f
            val ring = scheme.onPrimaryContainer.copy(alpha = 0.10f)
            for (i in 1..4) {
                drawCircle(
                    color = ring,
                    radius = r * (0.42f + i * 0.12f),
                    center = c,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()),
                )
            }
            drawCircle(
                // v2：唱片 hub 用风之渐变（对应设计稿 .vinyl .hub{background:var(--grad-brand)}）
                brush = if (fxOff) SolidColor(scheme.primary) else AppVisual.WindGradient,
                radius = r * 0.20f,
                center = c,
            )
            drawCircle(
                color = scheme.onPrimaryContainer.copy(alpha = 0.35f),
                radius = r * 0.055f,
                center = c,
            )
        }
        Icon(
            imageVector = AppIcons.MusicNote,
            contentDescription = null,
            tint = scheme.onPrimaryContainer.copy(alpha = 0.75f),
            modifier = Modifier
                .size(size * 0.22f)
                .align(Alignment.BottomEnd)
                .padding(end = size * 0.14f, bottom = size * 0.14f),
        )
    }
}

// ================================================================ 骨架屏

/** 扫描中的骨架屏：8 行占位 + 微光扫过，替代原来单调的转圈 */
@Composable
fun LibrarySkeleton(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val base = scheme.surfaceContainerHighest
    val highlight = scheme.surfaceContainerLow
    // 微光在绘制阶段读进度并现画渐变：以前在组合期读值，骨架屏显示期间整个列表每帧重组。
    // 流畅模式不启动循环动画，直接画静态占位块（骨架屏只在扫描时短暂出现，静态也够用）。
    val shimmer: Modifier = if (LocalLowPerformance.current) {
        Modifier.drawBehind { drawRect(base) }
    } else {
        val transition = rememberInfiniteTransition(label = "shimmer")
        val shimmerProgress = transition.animateFloat(
            initialValue = -1f,
            targetValue = 2f,
            animationSpec = infiniteRepeatable(
                // shimmer 是循环动画，周期需长于普通转场；时长仍受系统减弱动效缩放。
                animation = tween(loopMs(AppVisual.Motion.SlowMs * 4), easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "shimmerOffset",
        )
        Modifier.drawBehind {
            val progress = shimmerProgress.value
            drawRect(
                Brush.linearGradient(
                    colors = listOf(base, highlight, base),
                    start = Offset(progress * 600f - 300f, 0f),
                    end = Offset(progress * 600f, 300f),
                )
            )
        }
    }
    Column(modifier.fillMaxWidth().padding(top = 4.dp)) {
        repeat(8) { index ->
            val dim = 1f - (index % 4) * 0.12f
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(scheme.surfaceContainerLow)
                    .padding(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
            ) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .alpha(dim)
                        .then(shimmer)
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Box(
                        Modifier
                            .fillMaxWidth(0.62f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .alpha(dim)
                            .then(shimmer)
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(
                        Modifier
                            .fillMaxWidth(0.35f)
                            .height(11.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .alpha(dim * 0.8f)
                            .then(shimmer)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier
                        .width(30.dp)
                        .height(11.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .alpha(dim * 0.8f)
                        .then(shimmer)
                )
            }
        }
    }
}

/**
 * 底部弹层内容的最大高度：屏高的 70%（2026-10-22 用户要求）。
 *
 * 弹层比这高就要内部滚动（`verticalScroll` / `LazyColumn`），不能再让
 * `ModalBottomSheet` 自己顶到逼近全屏——平板横屏上「播放设置」就是被顶到
 * 底部控制键底下、尾项看不见才立的规矩。
 *
 * @param fraction 占可用屏高的比例；列表型弹层（自带标题行）给小一点
 */
@Composable
fun sheetMaxHeight(fraction: Float = 0.70f): Dp {
    val conf = LocalConfiguration.current
    return (conf.screenHeightDp * fraction).dp
}

/** 分组 / 歌单列表右侧的数量胶囊 */
@Composable
fun CountPill(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = CircleShape,
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
        )
    }
}

/**
 * 打开系统的「显示悬浮窗」授权页，逐级降级。
 *
 * ⚠️ 各 ROM 对 `ACTION_MANAGE_OVERLAY_PERMISSION` 支持并不一致：
 * 带 `package:` 数据在原生系统上会直接定位到本应用，但部分 HyperOS / MIUI 版本
 * 不认这个 data，会打开一个空的应用列表——用户视角就是「点了什么都没发生」。
 * 所以这里按「带包名的授权页 → 不带包名的授权页 → 本应用详情页」三级降级，
 * 三条都不通时返回 false，由调用方把**手动路径**写出来，绝不静默。
 *
 * 放在 Common.kt 而不是设置页里，是因为播放设置弹层（⑱ 屏）也要用它——
 * 悬浮歌词的开关入口在播放页和设置页各有一个。
 */
internal fun Context.startOverlayPermissionPage(): Boolean {
    val pkgUri = Uri.parse("package:$packageName")
    val candidates = listOf(
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri),
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri),
    )
    for (intent in candidates) {
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        } catch (_: Throwable) {
            // 换下一个候选
        }
    }
    return false
}

/**
 * 行尾 / 弹层标题栏右侧的「恢复默认」小按钮（v1.1.4，效果图 `.rst`）。
 *
 * 放在 Common.kt 而不是设置页里，理由与 [startOverlayPermissionPage] 相同：
 * 设置页的行组件与均衡器弹层（㉛）都要用它，复制两份迟早会走样。
 *
 * 图纸规格：18dp 图标、`onSurfaceVariant` 色（按下时转 `primary`），
 * 命中区 **28dp** —— 比 `IconButton` 的 48dp 小一号，48dp 比行高还大，
 * 塞进开关行会把行撑高、把开关挤得离文字更远。
 *
 * ⚠️ 调用方负责决定**要不要画**：本项目只在「当前值偏离出厂默认」时画它
 * （见设置页的 `resetAction`）—— 一行都没动过却挂着按钮，用户会以为
 * 「还得点一下才算生效」。这里不做判据，判据属于各个设置项自己。
 */
@Composable
internal fun ResetButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            AppIcons.Reset,
            contentDescription = stringResource(R.string.cd_restore_default),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

// ================================================================ 弹层通用行组件
//
// 这两个行组件原先住在 Sheets.kt，却被 Sheets 之外的屏幕共用
//（EqSheet / LibraryStatsScreen 用 SectionLabel，两个弹层用 OptionRow），
// 跟着面板拆走会让它们变成跨文件 internal 依赖，故落到共享原语文件里。

@Composable
internal fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 18.dp, bottom = 4.dp),
    )
}

@Composable
internal fun OptionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String? = null,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 11.dp, horizontal = 4.dp),
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
            )
            subtitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Icon(
                Icons.Filled.Check,
                contentDescription = stringResource(R.string.cd_current_scope),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** 在线封面重试次数：1.2s / 2.4s 两次，覆盖「刚起播还没解析出地址」的窗口 */
private const val COVER_RETRIES = 2
