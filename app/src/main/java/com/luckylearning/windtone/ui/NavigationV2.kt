package com.luckylearning.windtone.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.ui.theme.AppTypography
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.LocalLowPerformance
import com.luckylearning.windtone.ui.theme.LocalSmoothFlags
import com.luckylearning.windtone.ui.theme.LocalMotionScale
import com.luckylearning.windtone.ui.theme.motionOff
import com.luckylearning.windtone.ui.theme.motionSpec
import com.luckylearning.windtone.ui.theme.LocalUiFormFactor
import com.luckylearning.windtone.ui.theme.Radius
import com.luckylearning.windtone.ui.theme.Spacing
import com.luckylearning.windtone.ui.theme.UiFormFactor
import com.luckylearning.windtone.ui.theme.motionOff
import com.luckylearning.windtone.ui.theme.motionSpec

/**
 * 导航 V2：底部四 Tab + 左上角点击打开的贴左工具抽屉（手机与车机共用）。
 *
 * 职责边界（与 Ardot 终稿一致）：
 * - 发现：轮播、排行榜、歌单、在线发现、最近添加；
 * - 搜索：本地与在线统一搜索；
 * - 曲库：歌曲 / 专辑 / 歌手 / 文件夹 / 列表；
 * - 我的：喜欢、最近、下载、个人歌单；
 * - 工具抽屉：仅低频工具与系统设置，不重复以上任何日常功能。
 *
 * 交互约束：工具抽屉**只能点击左上角按钮打开**，不响应侧滑手势；
 * 点遮罩 / ✕ / 返回键关闭。横屏限制最大宽度。
 */
internal enum class MainTab(val labelRes: Int) {
    DISCOVER(R.string.nav2_tab_discover),
    SEARCH(R.string.online_tab_search),
    LIBRARY(R.string.nav2_tab_library),
    MINE(R.string.nav2_tab_mine),
}

/** 底部常驻四 Tab：手机与车机同一套结构，仅触控区与高度按形态调整。 */
@Composable
internal fun BottomTabBar(
    active: MainTab,
    onSelect: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val car = LocalUiFormFactor.current == UiFormFactor.CAR
    val scheme = MaterialTheme.colorScheme
    // 悬浮液态玻璃胶囊：去掉图标只留文字，四周留白悬浮在内容之上。
    val shape = RoundedCornerShape(percent = 50)
    val barHeight = if (car) 56.dp else 52.dp
    val clearance = if (car) 8.dp else 10.dp
    val lowPerf = LocalLowPerformance.current
    val smooth = LocalSmoothFlags.current
    val fxOff = smooth.fxOff
    val navInstant = smooth.navInstant
    val dark = scheme.background.luminance() < 0.5f
    val glassTop = if (fxOff) scheme.surface else if (dark) Color(0xFF2C2F37).copy(alpha = 0.84f) else Color.White.copy(alpha = 0.86f)
    val glassBottom = if (fxOff) scheme.surface else if (dark) Color(0xFF15171B).copy(alpha = 0.78f) else Color(0xFFEDF0F5).copy(alpha = 0.80f)
    val rimTop = if (dark) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.92f)
    val rimBottom = if (dark) Color.White.copy(alpha = 0.05f) else Color(0xFF9AA3B2).copy(alpha = 0.20f)
    val knobColor = if (dark) Color.White.copy(alpha = 0.15f) else scheme.primary.copy(alpha = 0.12f)
    val itemPadV = 6.dp
    // 滑块位置动画只在绘制阶段读取：避免 animateColorAsState 在组合期读值导致切 Tab 时
    // 整个 Tab 栏每帧重组（实测每帧多 6~14ms）。
    val knobPos = remember { Animatable(active.ordinal.toFloat()) }
    val knobSpec = motionSpec<Float>(AppVisual.Motion.FastMs, AppVisual.Motion.Ease)
    LaunchedEffect(active.ordinal, navInstant) {
        if (navInstant) {
            knobPos.snapTo(active.ordinal.toFloat())
        } else {
            knobPos.animateTo(
                targetValue = active.ordinal.toFloat(),
                animationSpec = knobSpec,
            )
        }
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = clearance),
    ) {
        Row(
            modifier = Modifier
                // 车机横屏下收窄居中，给左下角的「播放页」悬浮按钮让出位置。
                .then(if (car) Modifier.widthIn(max = 560.dp) else Modifier)
                .fillMaxWidth()
                .height(barHeight)
                .then(
                    if (fxOff) {
                        Modifier
                    } else {
                        Modifier.shadow(
                            // 流畅模式：底栏常驻，阴影压到 4dp 减少弱 GPU 的填充开销
                            elevation = if (lowPerf) 4.dp else if (dark) 18.dp else 14.dp,
                            shape = shape,
                            ambientColor = Color.Black.copy(alpha = if (dark) 0.55f else 0.18f),
                            spotColor = Color.Black.copy(alpha = if (dark) 0.65f else 0.22f),
                        )
                    }
                )
                .clip(shape)
                .background(if (fxOff) SolidColor(scheme.surface) else Brush.verticalGradient(listOf(glassTop, glassBottom)))
                .then(
                    if (fxOff) Modifier
                    else Modifier.border(1.dp, Brush.verticalGradient(listOf(rimTop, rimBottom)), shape)
                )
                .padding(horizontal = 6.dp)
                .drawBehind {
                    val n = MainTab.entries.size
                    val itemW = size.width / n
                    val pos = knobPos.value.coerceIn(0f, (n - 1).toFloat())
                    val top = itemPadV.toPx()
                    val h = (size.height - top * 2f).coerceAtLeast(0f)
                    drawRoundRect(
                        color = knobColor,
                        topLeft = Offset(pos * itemW, top),
                        size = Size(itemW, h),
                        cornerRadius = CornerRadius(h / 2f, h / 2f),
                    )
                },
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (tab in MainTab.entries) {
                val selected = tab == active
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(vertical = itemPadV)
                        .clip(RoundedCornerShape(percent = 50))
                        .pressScale()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSelect(tab) },
                        ),
                ) {
                    AnimatedTintText(
                        text = stringResource(tab.labelRes),
                        active = selected,
                        activeColor = scheme.primary,
                        inactiveColor = scheme.onSurfaceVariant,
                        fontSize = if (car) 15.sp else 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    )
                }
            }
        }
    }
}

/**
 * 导航 V2 子页顶栏：根页左侧是工具抽屉入口，下钻页显示返回；标题左对齐 20sp 加粗，
 * 右侧放页面动作。与发现 / 曲库 / 我的三页的头部同一套比例，替代旧的在线页顶栏。
 */
@Composable
internal fun Nav2SubTopBar(
    title: String,
    canPop: Boolean,
    onBack: () -> Unit,
    onOpenDrawer: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .background(scheme.background)
            .padding(start = 6.dp, end = 6.dp),
    ) {
        IconButton(onClick = if (canPop) onBack else onOpenDrawer, modifier = Modifier.size(40.dp)) {
            AnimatedIcon(
                icon = if (canPop) Icons.AutoMirrored.Filled.ArrowBack else AppIcons.Menu,
                contentDescription = stringResource(
                    if (canPop) R.string.back else R.string.nav2_open_tools,
                ),
                tint = scheme.onBackground,
                modifier = Modifier.size(24.dp),
                instant = LocalSmoothFlags.current.navInstant || motionOff(),
            )
        }
        Spacer(Modifier.width(4.dp))
        androidx.compose.animation.AnimatedContent(
            targetState = title,
            transitionSpec = { NavigationMotion.titleFade() },
            label = "nav2-title",
            modifier = Modifier.weight(1f),
        ) { text ->
            Text(
                text = text,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = scheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        actions()
    }
}

/**
 * 导航 V2 迷你播放条（Ardot 终稿）：
 * 外容器 70dp（左右 12dp、上 4dp、下 10dp），内层 56dp 白色圆角胶囊 + 投影；
 * 左侧黑胶封面 40dp，中间「歌名 - 歌手」+「听风 · 正在播放 / 已暂停」，
 * 右侧仅保留暂停/播放与播放队列两个按钮（切歌仍可左右滑封面）。
 */
@Composable
internal fun NavMiniPlayer(
    song: Song?,
    isPlaying: Boolean,
    onExpand: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onShowQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 最后一首歌留作退场内容：没有播放内容时整条淡出下移，而不是一帧凭空消失。
    var lastSong by remember { mutableStateOf(song) }
    if (song != null) lastSong = song
    val displaySong = song ?: lastSong
    val instant = LocalSmoothFlags.current.navInstant || motionOff()
    androidx.compose.animation.AnimatedVisibility(
        visible = song != null,
        enter = appearEnter(slideDp = 8, instant = instant),
        exit = appearExit(slideDp = 8, instant = instant),
        modifier = modifier,
    ) {
        val current = displaySong ?: return@AnimatedVisibility
        val scheme = MaterialTheme.colorScheme
        val lowPerf = LocalLowPerformance.current
        val fxOff = LocalSmoothFlags.current.fxOff
        val shape = RoundedCornerShape(28.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .then(
                        if (fxOff) Modifier
                        else Modifier.shadow(elevation = if (lowPerf) 3.dp else 8.dp, shape = shape, clip = false)
                    )
                    .clip(shape)
                    .background(scheme.surface)
                    .clickable(onClick = onExpand)
                    .padding(start = 8.dp, end = 12.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1E1E22))
                        .swipeAndDoubleTap(
                            onSwipeNext = onNext,
                            onSwipePrevious = onPrevious,
                            onDoubleTap = onToggle,
                        ),
                ) {
                    CoverArt(
                        song = current,
                        size = 40.dp,
                        cornerRadius = 20.dp,
                        circular = true,
                    )
                    // 黑胶中心孔：让真实封面也保留「唱片」观感
                    Box(
                        Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFFA2D48)),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    val title = current.title
                    val artist = current.artistOrUnknown
                    val label = if (artist.isNotBlank() && artist != "未知歌手") "$title - $artist" else title
                    androidx.compose.animation.AnimatedContent(
                        targetState = label,
                        transitionSpec = { NavigationMotion.titleFade(instant = instant) },
                        label = "mini-title",
                    ) { text ->
                        Text(
                            text = text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = scheme.onSurface,
                        )
                    }
                    val status = stringResource(R.string.app_name) + " · " + stringResource(
                        if (isPlaying) R.string.tile_playing else R.string.tile_paused,
                    )
                    androidx.compose.animation.AnimatedContent(
                        targetState = status,
                        transitionSpec = { NavigationMotion.titleFade(instant = instant) },
                        label = "mini-status",
                    ) { text ->
                        Text(
                            text = text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 11.sp,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = onToggle, modifier = Modifier.size(40.dp)) {
                    AnimatedIcon(
                        icon = if (isPlaying) AppIcons.Pause else Icons.Filled.PlayArrow,
                        contentDescription = stringResource(
                            if (isPlaying) R.string.cd_pause else R.string.cd_play,
                        ),
                        tint = scheme.onSurface,
                        modifier = Modifier.size(24.dp),
                        instant = instant,
                    )
                }
                IconButton(onClick = onShowQueue, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = AppIcons.QueueMusic,
                        contentDescription = stringResource(R.string.cd_queue),
                        tint = scheme.onSurface,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }
}

/** 工具抽屉的六个动作——都与底部 Tab / 我的页零重复。 */
internal data class ToolDrawerActions(
    val onOpenCalendar: () -> Unit,
    val onOpenReport: () -> Unit,
    val onOpenLibraryStats: () -> Unit,
    val onOpenDuplicates: () -> Unit,
    val onOpenScanScope: () -> Unit,
    val onOpenSettings: () -> Unit,
)

private enum class ToolItem(
    val labelRes: Int,
    val icon: ImageVector,
    val action: ToolDrawerActions.() -> Unit,
) {
    CALENDAR(R.string.cal_title, AppIcons.History, { onOpenCalendar() }),
    REPORT(R.string.nav2_listening_report, AppIcons.BarChart, { onOpenReport() }),
    LIBRARY_STATS(R.string.library_stats, AppIcons.LibraryMusic, { onOpenLibraryStats() }),
    DUPLICATES(R.string.duplicate_cleanup, AppIcons.QueueMusic, { onOpenDuplicates() }),
    SCAN_SCOPE(R.string.drawer_scan_scope, AppIcons.Folder, { onOpenScanScope() }),
    SETTINGS(R.string.drawer_settings, AppIcons.Tune, { onOpenSettings() }),
}

/**
 * 左上角工具抽屉：贴左边缘、状态栏下全高、仅右侧圆角 24dp，设置固定底部。
 * 仅点击打开，不支持侧滑手势；返回键 / 点外部 / ✕ 关闭。
 */
@Composable
internal fun ToolDrawer(
    open: Boolean,
    actions: ToolDrawerActions,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val motionScale = LocalMotionScale.current
    val navInstant = LocalSmoothFlags.current.navInstant
    val settleSpec: AnimationSpec<Float> = if (navInstant || motionScale <= 0f) snap() else spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow / motionScale,
    )
    val progress = remember { Animatable(0f) }
    // 只在开关切换时重建内容；动画过程全部在绘制 / layer 阶段读取 progress，
    // 避免每帧重组整个抽屉（以前在组合期读 progress.value，开合期间主线程每帧都要重组）。
    var rendered by remember { mutableStateOf(open) }
    LaunchedEffect(open, navInstant) {
        if (open) rendered = true
        progress.animateTo(if (open) 1f else 0f, settleSpec)
        if (!open) rendered = false
    }
    if (!rendered) return

    BoxWithConstraints(modifier.fillMaxSize()) {
        val panelWidth = minOf(300.dp, maxWidth * 0.85f)
        val panelWidthPx = with(density) { panelWidth.toPx() }
        val shape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)
        val scheme = MaterialTheme.colorScheme

        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = progress.value.coerceIn(0f, 1f)
                    alpha = 0.42f * p * p
                }
                .background(Color.Black)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClose,
                ),
        )
        Surface(
            color = scheme.surface,
            shape = shape,
            shadowElevation = 0.dp,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .graphicsLayer {
                    val p = progress.value.coerceIn(0f, 1f)
                    translationX = -panelWidthPx * (1f - p)
                }
                .width(panelWidth)
                .fillMaxHeight(),
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(76.dp)
                        .padding(start = 18.dp, end = 12.dp, top = 10.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.nav2_drawer_title),
                            style = AppTypography.titleLarge,
                            color = scheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.nav2_drawer_subtitle),
                            fontSize = 11.sp,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.nav2_close),
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onClose,
                            )
                            .padding(8.dp),
                    )
                }

                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp),
                ) {
                    ToolGroup(
                        title = stringResource(R.string.nav2_drawer_group_history),
                        items = listOf(ToolItem.CALENDAR, ToolItem.REPORT),
                        actions = actions,
                        onClose = onClose,
                    )
                    ToolGroup(
                        title = stringResource(R.string.nav2_drawer_group_maintenance),
                        items = listOf(
                            ToolItem.LIBRARY_STATS,
                            ToolItem.DUPLICATES,
                            ToolItem.SCAN_SCOPE,
                        ),
                        actions = actions,
                        onClose = onClose,
                    )
                }

                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(scheme.outlineVariant.copy(alpha = 0.6f)),
                )
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = Spacing.l),
                ) {
                    Text(
                        text = stringResource(R.string.nav2_drawer_group_system),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 10.dp, bottom = 4.dp),
                    )
                    ToolRow(ToolItem.SETTINGS, actions, onClose)
                }
            }
        }
    }
}

@Composable
private fun ToolGroup(
    title: String,
    items: List<ToolItem>,
    actions: ToolDrawerActions,
    onClose: () -> Unit,
) {
    Text(
        text = title,
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 10.dp, top = 12.dp, bottom = 4.dp),
    )
    for (item in items) {
        ToolRow(item, actions, onClose)
    }
}

@Composable
private fun ToolRow(
    item: ToolItem,
    actions: ToolDrawerActions,
    onClose: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(Radius.m))
            .pressScale()
            .clickable {
                onClose()
                item.action(actions)
            }
            .padding(horizontal = 10.dp),
    ) {
        Icon(
            imageVector = item.icon,
            contentDescription = null,
            tint = scheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = stringResource(item.labelRes),
            style = AppTypography.bodyLarge,
            color = scheme.onSurface,
        )
    }
}
