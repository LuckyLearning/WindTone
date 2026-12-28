package com.luckylearning.windtone.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luckylearning.windtone.data.online.OnlineCover
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.LocalSmoothFlags
import com.luckylearning.windtone.ui.theme.Radius
import com.luckylearning.windtone.ui.theme.Spacing
import com.luckylearning.windtone.ui.theme.windShadow
import kotlinx.coroutines.delay

/**
 * 洛雪模式的统一视觉件。
 *
 * 目的不是「换一套皮肤」，而是把原来各页各写一份的间距 / 卡片 / 封面 / 加载态收成一处：
 * 搜索、歌单、榜单、我的列表、音源管理都用同一档圆角、同一档底色、同一套空态与骨架，
 * 页面之间只差内容，不差手感。
 *
 * 约定：
 * - 卡片圆角 16dp，列表容器左右 12dp，卡片间距 6~8dp；
 * - 封面统一走 [LxCover] / [LxTrackCover]，同步预读缓存，未命中才显示首字渐变占位；
 * - 加载优先用骨架（列表/网格），只有「整页一次性的等待」才用转圈。
 */

/** 统一卡片：14dp（Radius.m）圆角 + 靛蓝轻投影 + `surfaceContainerLow` 底色，可选点击。 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun LxCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(Radius.m)
    val interaction = when {
        onClick != null && onLongClick != null ->
            Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick).pressScale()
        onClick != null -> Modifier.clickable(onClick = onClick).pressScale()
        else -> Modifier
    }
    Column(
        modifier
            .fillMaxWidth()
            .windShadow(level = 1, shape = shape)
            .clip(shape)
            .background(color)
            .then(interaction)
            .padding(contentPadding),
        content = content,
    )
}

/**
 * 洛雪页统一筛选 chip：10dp（Radius.s）圆角 + 规范选中色。
 *
 * `secondary-container` 是第七章给筛选 chip 的选中色；圆角走五档令牌，
 * 不再由 Material 默认值在深浅主题之间漂移。
 */
@Composable
internal fun LxFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        label = label,
        shape = RoundedCornerShape(Radius.s),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            labelColor = MaterialTheme.colorScheme.onSurface,
            iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            selectedContainerColor = MaterialTheme.colorScheme.inverseSurface,
            selectedLabelColor = MaterialTheme.colorScheme.inverseOnSurface,
            selectedLeadingIconColor = MaterialTheme.colorScheme.inverseOnSurface,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = enabled,
            selected = selected,
            borderColor = Color.Transparent,
            selectedBorderColor = Color.Transparent,
            disabledBorderColor = Color.Transparent,
            disabledSelectedBorderColor = Color.Transparent,
            borderWidth = 0.dp,
            selectedBorderWidth = 0.dp,
        ),
        modifier = modifier,
    )
}

/** 分组标题：左侧 3dp 主色竖条 + 标题 + 可选计数。 */
@Composable
internal fun LxSectionTitle(
    text: String,
    modifier: Modifier = Modifier,
    count: Int? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = 4.dp, top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 3.dp, height = 14.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (count != null) {
            Spacer(Modifier.width(6.dp))
            LxCountPill(count)
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

/** 计数胶囊：曲目数 / 分组条数。 */
@Composable
internal fun LxCountPill(count: Int) {
    Text(
        count.toString(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/**
 * 歌单 / 榜单封面。
 *
 * - **先查缓存**：命中就直接画，避免「占位一帧 → 换图」的闪；
 * - 未命中才起协程；[staggerMs] 让首屏卡片错峰几十毫秒，避免同一帧排队几十个请求；
 * - 失败保持首字渐变，不显示错误图标（列表里不该比没图更吵）。
 * - 已经有位图时不要从透明度 0 再淡入。滚出再滚回时组合是新的，
 *   从 0 淡入的那 200ms 看起来就是封面又变回了占位图。
 */
@Composable
internal fun LxCover(
    url: String?,
    cacheKey: String,
    name: String,
    targetPx: Int,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Radius.m),
    initialSize: TextUnit = 28.sp,
    staggerMs: Long = 0L,
) {
    // 流畅模式「不加载封面」：不查缓存、不发网络请求，只保留确定性渐变 + 首字。
    val coverOff = LocalSmoothFlags.current.coverOff
    var bitmap by remember(cacheKey, url, coverOff) {
        mutableStateOf(if (coverOff) null else OnlineCover.peekThumb(url, targetPx))
    }
    LaunchedEffect(cacheKey, url, targetPx, coverOff) {
        if (coverOff) {
            bitmap = null
            return@LaunchedEffect
        }
        if (bitmap?.isRecycled == false || url.isNullOrBlank()) return@LaunchedEffect
        if (staggerMs > 0L) delay(staggerMs)
        OnlineCover.thumbUrl(url, targetPx)?.let { bitmap = it }
    }
    LxCoverFrame(
        bitmap = bitmap,
        cacheKey = cacheKey,
        name = name,
        modifier = modifier,
        shape = shape,
        initialSize = initialSize,
    )
}

/** 在线曲目封面：与 [LxCover] 同一套行为，只是数据入口是 [OnlineTrack]。 */
@Composable
internal fun LxTrackCover(
    track: OnlineTrack,
    targetPx: Int,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Radius.s),
    initialSize: TextUnit = 16.sp,
    staggerMs: Long = 0L,
) {
    val context = LocalContext.current
    // 同 [LxCover]：不加载封面时不查缓存、不发请求，仅画渐变 + 首字。
    val coverOff = LocalSmoothFlags.current.coverOff
    var bitmap by remember(track.stableKey, coverOff) {
        mutableStateOf(if (coverOff) null else OnlineCover.peekTrack(track.stableKey, targetPx))
    }
    LaunchedEffect(track.stableKey, targetPx, coverOff) {
        if (coverOff) {
            bitmap = null
            return@LaunchedEffect
        }
        if (bitmap != null) return@LaunchedEffect
        if (staggerMs > 0L) delay(staggerMs)
        OnlineCover.thumb(context, track, targetPx)?.let { bitmap = it }
    }
    LxCoverFrame(
        bitmap = bitmap,
        cacheKey = track.stableKey,
        name = track.title,
        modifier = modifier,
        shape = shape,
        initialSize = initialSize,
    )
}

@Composable
private fun LxCoverFrame(
    bitmap: Bitmap?,
    cacheKey: String,
    name: String,
    modifier: Modifier,
    shape: Shape,
    initialSize: TextUnit,
) {
    Box(
        modifier.clip(shape).background(AppVisual.coverBrush(cacheKey)),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null && !bmp.isRecycled) {
            // 不要从 0 淡入。滚出屏幕再回来时这项会重新进入组合，
            // 透明度从 0 开始的那一段就是用户看到的「封面又变回占位图」。
            Image(
                bitmap = remember(bmp) { bmp.asImageBitmap() },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                AppVisual.coverInitial(name),
                color = Color.White,
                fontSize = initialSize,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

/** 列表骨架：几行等高的占位卡，替代整页转圈，避免加载完成时列表整体跳动。 */
@Composable
internal fun LxListSkeleton(
    modifier: Modifier = Modifier,
    rows: Int = 8,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        repeat(rows) { index ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.m))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(Radius.s))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    SkeletonBar(widthFraction = if (index % 3 == 0) 0.62f else 0.48f)
                    Spacer(Modifier.height(7.dp))
                    SkeletonBar(widthFraction = 0.3f, height = 9.dp)
                }
            }
        }
    }
}

/** 歌单网格骨架：两列方形封面 + 两行文字条。 */
@Composable
internal fun LxGridSkeleton(
    modifier: Modifier = Modifier,
    rows: Int = 3,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        repeat(rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
                repeat(2) {
                    Column(Modifier.weight(1f)) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(150.dp)
                                .clip(RoundedCornerShape(Radius.m))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        )
                        Spacer(Modifier.height(Spacing.s))
                        SkeletonBar(widthFraction = 0.72f)
                        Spacer(Modifier.height(Spacing.xs + 2.dp))
                        SkeletonBar(widthFraction = 0.42f, height = 9.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun SkeletonBar(widthFraction: Float, height: androidx.compose.ui.unit.Dp = 12.dp) {
    Box(
        Modifier
            .fillMaxWidth(widthFraction)
            .height(height)
            .clip(RoundedCornerShape(Radius.pill))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    )
}

/** 统一空态：渐变圆 + 标题 + 说明 + 可选操作。 */
@Composable
internal fun LxEmptyPane(
    title: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        androidx.compose.material3.Icon(
            AppIcons.MusicNote,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(36.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            title,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        if (!hint.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (action != null) {
            Spacer(Modifier.height(10.dp))
            action()
        }
    }
}
