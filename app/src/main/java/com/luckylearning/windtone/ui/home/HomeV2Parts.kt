package com.luckylearning.windtone.ui.home
import com.luckylearning.windtone.ui.theme.windGradientBrush
import com.luckylearning.windtone.ui.theme.topBarGlassBgAdaptive

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.ui.AnimatedTintText
import com.luckylearning.windtone.ui.AppIcons
import com.luckylearning.windtone.ui.pressScale
import com.luckylearning.windtone.ui.theme.AppTypography
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.Radius
import com.luckylearning.windtone.ui.theme.Spacing
import com.luckylearning.windtone.ui.theme.adaptiveDensity
import com.luckylearning.windtone.ui.theme.isDarkScheme
import com.luckylearning.windtone.ui.theme.motionMs

/**
 * 发现页 V2 部件（对应 Ardot 终稿 ① 发现页）：
 * 顶栏 = 左上汉堡 + 搜索胶囊 + 继续播放；下方轮播 Banner、四宫格入口、分类 chips。
 * 全部内容来自真实数据与真实跳转，不做假个性化推荐。
 */

@Composable
internal fun HomeV2TopBar(
    onOpenDrawer: () -> Unit,
    onSearch: () -> Unit,
    onContinuePlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = adaptiveDensity()
    val dark = isDarkScheme()
    val scheme = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = density.rowMin)
            .background(topBarGlassBgAdaptive(dark))
            .padding(horizontal = Spacing.s, vertical = Spacing.s),
    ) {
        Icon(
            imageVector = AppIcons.Menu,
            contentDescription = stringResource(R.string.nav2_open_tools),
            tint = scheme.onBackground,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .pressScale()
                .clickable(role = Role.Button, onClick = onOpenDrawer)
                .padding(8.dp),
        )
        Spacer(Modifier.width(6.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .height(36.dp)
                .clip(CircleShape)
                .background(scheme.surfaceContainerLow)
                .border(1.dp, scheme.outlineVariant, CircleShape)
                .pressScale()
                .clickable(role = Role.Button, onClick = onSearch)
                .padding(horizontal = 12.dp),
        ) {
            Icon(
                imageVector = AppIcons.Search,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.nav2_cd_search_music),
                fontSize = 11.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(6.dp))
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(scheme.surfaceContainerLow)
                .border(1.dp, scheme.outlineVariant, CircleShape)
                .pressScale()
                .clickable(role = Role.Button, onClick = onContinuePlay),
        ) {
            Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = stringResource(R.string.nav2_continue_play),
                tint = scheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
internal fun HomeV2Banner(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(Radius.l)
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
            .fillMaxWidth()
            .height(100.dp)
            .clip(shape)
            .background(windGradientBrush())
            .pressScale()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 18.dp, end = 18.dp, top = 14.dp),
    ) {
        Text(
            text = stringResource(R.string.home_action_all),
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White.copy(alpha = 0.85f),
        )
        Text(
            text = stringResource(R.string.nav2_discover_banner_title),
            fontSize = 19.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
        Text(
            text = stringResource(R.string.nav2_discover_banner_sub),
            fontSize = 10.sp,
            color = Color.White.copy(alpha = 0.85f),
        )
    }
}

private data class GridEntry(
    val label: String,
    val sub: String,
    val color: Color,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

@Composable
internal fun HomeV2QuickGrid(
    onBoards: () -> Unit,
    onSheets: () -> Unit,
    onRecentAdded: () -> Unit,
    onAliyun: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val entries = listOf(
        GridEntry(
            label = stringResource(R.string.online_tab_boards),
            sub = stringResource(R.string.home_section_online),
            color = Color(0xFFD93A4B),
            icon = AppIcons.BarChart,
            onClick = onBoards,
        ),
        GridEntry(
            label = stringResource(R.string.online_tab_sheets),
            sub = stringResource(R.string.nav2_discover_playlists),
            color = Color(0xFF3FA89B),
            icon = AppIcons.QueueMusic,
            onClick = onSheets,
        ),
        GridEntry(
            label = stringResource(R.string.nav2_discover_recent_added),
            sub = stringResource(R.string.nav2_recent_added_card_sub),
            color = Color(0xFF5B6B82),
            icon = AppIcons.History,
            onClick = onRecentAdded,
        ),
        GridEntry(
            label = stringResource(R.string.drawer_aliyun),
            sub = stringResource(R.string.local_library),
            color = Color(0xFFE0A33D),
            icon = AppIcons.Cloud,
            onClick = onAliyun,
        ),
    )
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.s), modifier = modifier.fillMaxWidth()) {
        entries.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), modifier = Modifier.fillMaxWidth()) {
                row.forEach { entry ->
                    HomeV2GridCard(entry = entry, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun HomeV2GridCard(
    entry: GridEntry,
    modifier: Modifier = Modifier,
) {
    val density = adaptiveDensity()
    val shape = RoundedCornerShape(Radius.m)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .heightIn(min = density.touchMin)
            .clip(shape)
            .background(entry.color)
            .pressScale()
            .clickable(role = Role.Button, onClick = entry.onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.label,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
            )
            Text(
                text = entry.sub,
                fontSize = 9.sp,
                color = Color.White.copy(alpha = 0.82f),
                maxLines = 1,
            )
        }
        Icon(
            imageVector = entry.icon,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.75f),
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
internal fun HomeV2CategoryChips(
    active: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val labels = remember {
        listOf(
            R.string.nav2_home_tab_recommend,
            R.string.online_tab_boards,
            R.string.online_tab_sheets,
            R.string.nav2_recent_play,
        )
    }
    val scheme = MaterialTheme.colorScheme
    Row(
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        labels.forEachIndexed { index, res ->
            val on = index == active
            // 只把 State 交给 graphicsLayer 读：切换首页标签时下划线动画不触发组合期重组
            val indicatorProgress = animateFloatAsState(
                targetValue = if (on) 1f else 0f,
                animationSpec = tween(
                    motionMs(AppVisual.Motion.FastMs),
                    easing = AppVisual.Motion.Ease,
                ),
                label = "home-chip-indicator",
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .pressScale()
                    .clickable(role = Role.Button, onClick = { onSelect(index) })
                    .padding(top = 6.dp, bottom = 4.dp),
            ) {
                // 字号与字重固定：13↔15sp 会让整排 chip 宽度变化、切标签时整行重排；
                // 选中态靠颜色插值 + 下划线说明，苹果式克制且零跳动。
                AnimatedTintText(
                    text = stringResource(res),
                    active = on,
                    activeColor = scheme.onBackground,
                    inactiveColor = scheme.onSurfaceVariant,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(3.dp))
                Box(
                    Modifier
                        .width(18.dp)
                        .height(3.dp)
                        .graphicsLayer {
                            val p = indicatorProgress.value
                            alpha = p
                            scaleX = p
                        }
                        .clip(RoundedCornerShape(Radius.pill))
                        .background(scheme.primary),
                )
            }
        }
    }
}

/** 统一标题行：区块标题 + 右侧「全部」 */
@Composable
internal fun HomeV2SectionHeader(
    title: String,
    onAll: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth(),
    ) {
        Text(
            text = title,
            style = AppTypography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
        if (onAll != null) {
            Text(
                text = stringResource(R.string.nav2_cd_all),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .pressScale()
                    .clickable(role = Role.Button, onClick = onAll)
                    .padding(vertical = 4.dp),
            )
        }
    }
}
