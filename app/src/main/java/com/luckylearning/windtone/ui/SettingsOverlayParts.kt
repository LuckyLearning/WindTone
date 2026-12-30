package com.luckylearning.windtone.ui

import androidx.compose.ui.res.stringResource
import com.luckylearning.windtone.R

import com.luckylearning.windtone.data.OverlayPreset
import com.luckylearning.windtone.data.OVERLAY_FACTORY_PARAMS
import com.luckylearning.windtone.data.SettingsDefaults
import com.luckylearning.windtone.data.currentOverlayPreset
import com.luckylearning.windtone.overlay.OverlayPositioner
import com.luckylearning.windtone.state.OverlayUiState
import com.luckylearning.windtone.state.overlayPresetParams

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun presetSummary(style: OverlayUiState): String {
    val params = style.overlayPresetParams()
    val matched = currentOverlayPreset(params)
    return when {
        matched != null -> matched.displayName
        params == OVERLAY_FACTORY_PARAMS -> stringResource(R.string.overlay_summary_factory_preset)
        else -> stringResource(R.string.overlay_summary_custom_preset)
    }
}

@Composable
internal fun positionSummary(style: OverlayUiState): String = if (style.lyricOverlayFullHeight) {    stringResource(
        R.string.overlay_summary_full,
        style.lyricOverlayFullWidthPercent,
        style.lyricOverlayFullHeightPercent,
    )
} else {
    stringResource(
        R.string.overlay_summary_strip,
        style.lyricOverlayWidthPercent,
        overlayLinesHint(style.lyricOverlayLines),
    )
}

@Composable
internal fun textSummary(style: OverlayUiState): String = stringResource(
    R.string.overlay_summary_text,
    style.lyricOverlayTextSp,
    OVERLAY_ALIGN_LABELS[style.lyricOverlayAlign.coerceIn(0, 1)],
)

/**
 * 分角色字号的可读值。
 *
 * 0 是「跟随正文」的哨兵值，直接显示成「0 磅」会让人以为字被关掉了，
 * 所以跟随态显示正文的磅数 —— 用户一眼能看出「跟随 = 现在多少磅」。
 */
@Composable
internal fun lineSizeLabel(sp: Int, bodySp: Int): String =
    if (sp <= 0) {
        stringResource(R.string.overlay_follow_body_pt, bodySp)
    } else {
        stringResource(R.string.overlay_size_pt, sp)
    }

/**
 * 分角色字号往下减一档。
 *
 * 跟随态（0）按减号时，起点**视作正文磅数**再减两磅 —— 否则 0 − 2 会被夹回 1，
 * 用户会看到字号从「跟随 20 磅」一步掉到「1 磅」。
 */
internal fun stepDown(sp: Int, bodySp: Int): Int {
    val base = if (sp <= 0) bodySp else sp
    return (base - FONT_STEP_SP).coerceAtLeast(SettingsDefaults.OVERLAY_FONT_MIN_SP)
}

/** 分角色字号往上加一档（跟随态同样以正文为起点），**不设上限** */
internal fun stepUp(sp: Int, bodySp: Int): Int {
    val base = if (sp <= 0) bodySp else sp
    return base + FONT_STEP_SP
}

@Composable
internal fun titleSummary(style: OverlayUiState): String {
    if (!style.lyricOverlayShowTitle) return stringResource(R.string.overlay_summary_title_off)
    val pos = stringResource(
        if (style.lyricOverlayTitlePos == 0) R.string.overlay_title_pos_top else R.string.overlay_title_pos_bottom,
    )
    val align = stringResource(
        when (style.lyricOverlayTitleAlign) {
            1 -> R.string.overlay_align_left
            2 -> R.string.overlay_align_right
            else -> R.string.overlay_align_center
        },
    )
    return stringResource(R.string.overlay_summary_title, pos, align, style.lyricOverlayTitleSp)
}

@Composable
internal fun backgroundSummary(style: OverlayUiState): String =
    if (style.lyricOverlayBgAlphaPercent == 0) {
        stringResource(R.string.overlay_summary_bg_none)
    } else {
        stringResource(R.string.overlay_summary_bg, style.lyricOverlayBgAlphaPercent)
    }

@Composable
internal fun behaviorSummary(style: OverlayUiState): String = stringResource(
    R.string.overlay_summary_behavior,
    OVERLAY_PAUSE_LABELS[style.lyricOverlayPauseMode.coerceIn(0, 1)],
    style.lyricOverlayFadeMs,
)

/**
 * 全屏歌词的**页内示意图**（v1.1.22）。
 *
 * 为什么需要它：全屏这一档在 App 前台一律不画浮层 —— 整屏歌词会盖住设置页，
 * 宽度滑块、靠左/居中/靠右按钮全被字压住（真机上就是这么被用户拍回来的），
 * 而且整屏吃触摸时连「完成调整」都点不到。但把浮层一关，用户改宽度就彻底
 * 看不到反馈了。所以用一块 16:9 的缩略屏把「面板占多宽、站在哪」画出来：
 * 纯 Compose 绘制，不碰 WindowManager，也不需要悬浮窗权限。
 *
 * 图里三条横向短线代表歌词行（当前行一条更亮），底部那条浅色带是车机 Dock
 * —— 面板高度恒为「屏高 − 56dp」，示意里也把这段让位画出来，免得用户以为
 * 满高贴着最底。
 */
@Composable
internal fun OverlayFullPreviewMock(
    widthPercent: Int,
    offsetPercent: Int,
    heightPercent: Int,
    yPercent: Int,
) {
    val screenColor = MaterialTheme.colorScheme.surface
    val frameColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    val panelColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
    val panelEdge = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
    val lineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
    val currentLineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.95f)
    val dockColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.22f)

    Column(modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)) {
        // 缩略图不铺满整行：铺满时它自己就成了「一块大面板」，
        // 反而看不出「面板在屏幕里占多少」。限宽 + 居中，让它明显是「一台屏幕的缩影」。
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Canvas(
                modifier = Modifier
                    // 定高 + 16:9 反推宽度（170dp 高 ≈ 302dp 宽）：既是一眼能看懂的缩略图，
                    // 又不会在车机的大屏上变成一块占掉整屏的「大面板」——
                    // 早先写成 fillMaxWidth(0.62f) 时算出来近 500dp 宽，整块滚出视口。
                    .height(170.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(screenColor)
                    .border(1.dp, frameColor, RoundedCornerShape(8.dp)),
            ) {
                val panelW = size.width * widthPercent.coerceIn(1, 100) / 100f
                val travel = (size.width - panelW).coerceAtLeast(0f)
                val x = travel * offsetPercent.coerceIn(0, 100) / 100f
                // 与 OverlayPositioner.fullFrame 同口径：底部要让出车机 Dock。
                // 示意图按屏高的 6% 画（56dp 在车机常见屏高下大致就是这个比例）。
                val dockH = size.height * 0.06f
                val usableH = size.height - dockH
                // v1.1.48：高度与纵向位置也画出来 —— 全屏浮层在 App 内不绘制
                // （否则会盖住这些滑块），没有这张图就是「调完当场什么都看不到」
                val panelH = usableH * heightPercent.coerceIn(30, 100) / 100f
                val travelY = (usableH - panelH).coerceAtLeast(0f)
                val y = travelY * yPercent.coerceIn(0, 100) / 100f

                drawRect(color = panelColor, topLeft = Offset(x, y), size = Size(panelW, panelH))
                // 左右两条边线：面板贴边时也能一眼看出边界在哪
                drawRect(color = panelEdge, topLeft = Offset(x, y), size = Size(1.5f, panelH))
                drawRect(
                    color = panelEdge,
                    topLeft = Offset((x + panelW - 1.5f).coerceAtLeast(x), y),
                    size = Size(1.5f, panelH),
                )

                // 歌词示意：上 2 条压暗、中间一条亮（当前行）、下 2 条压暗
                val lineH = (panelH * 0.035f).coerceAtLeast(3f)
                listOf(0.32f, 0.44f, 0.58f, 0.70f, 0.82f).forEach { fy ->
                    val isCurrent = fy == 0.58f
                    val lineW = if (isCurrent) panelW * 0.58f else panelW * 0.40f
                    drawRect(
                        color = if (isCurrent) currentLineColor else lineColor,
                        topLeft = Offset(x + (panelW - lineW) / 2f, panelH * fy),
                        size = Size(lineW, if (isCurrent) lineH * 1.5f else lineH),
                    )
                }

                // 底部 Dock 让位带（这一段不画歌词）
                drawRect(
                    color = dockColor,
                    topLeft = Offset(0f, panelH),
                    size = Size(size.width, dockH),
                )
            }
        }
        Text(
            text = stringResource(R.string.diagram_width_and_the_grey, widthPercent, OverlayPositioner.offsetLabel(offsetPercent)),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/**
 * 背景色板（v1.1.48）＋「预设之外」的入口（v1.1.49）。
 *
 * 先用预设色而不是直接甩一个 HSV 取色器：车机上用手指调色相滑块基本调不准，
 * 而背景色实际只需要「够深、能压住画面」这几档，一点就中。
 * 但「只有这 8 个色」确实不够用（用户 2026-10-22 提的就是这句），
 * 所以在色板下面补一行 [ActionRow] 打开任意取色弹层 —— 快选与自由取色各司其职。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OverlayBgPalette(selected: Int, onPick: (Int) -> Unit) {
    val presets = listOf(
        0xFF101014.toInt(), // 深黑（默认）
        0xFF1D2330.toInt(), // 深蓝灰
        0xFF14261C.toInt(), // 深绿
        0xFF2A1620.toInt(), // 酒红
        0xFF241B33.toInt(), // 深紫
        0xFF2B2118.toInt(), // 深棕
        0xFF3A3A3A.toInt(), // 中灰
        0xFFE8E8E8.toInt(), // 浅灰（配深色文字）
    )
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(
            text = stringResource(R.string.choose_background_color),
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(Modifier.height(8.dp))
        // 用 FlowRow 而不是 Row：手机竖屏放 8 个 36dp 圆点会溢出，
        // 换行比裁掉最后几个颜色体面得多
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            presets.forEach { color ->
                val isSelected = (selected and 0x00FFFFFF) == (color and 0x00FFFFFF)
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(color or 0xFF000000.toInt()))
                        .border(
                            width = if (isSelected) 3.dp else 1.dp,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                            shape = CircleShape,
                        )
                        .clickable { onPick(color) },
                )
            }
        }
    }
}

/**
 * 位置百分比的人话。
 *
 * 两个轴共用同一份设置语义（0..100 是「可移动余量」的百分比），但说法必须按轴分开 ——
 * 同一个数字在横向是「靠左」、在纵向是「靠上」，混着写只会让人看不懂。
 */
internal fun positionLabel(percent: Int, horizontal: Boolean = true): String {
    val v = percent.coerceIn(0, 100)
    val start = if (horizontal) AppStrings.s(R.string.far_left) else AppStrings.s(R.string.top)
    val end = if (horizontal) AppStrings.s(R.string.far_right) else AppStrings.s(R.string.bottom)
    return when {
        v <= 2 -> start
        v >= 98 -> end
        kotlin.math.abs(v - 50) <= 2 -> AppStrings.s(R.string.center)
        v < 50 -> AppStrings.s(
            R.string.offset,
            AppStrings.s(if (horizontal) R.string.dir_left else R.string.dir_top),
            v,
        )
        else -> AppStrings.s(
            R.string.offset,
            AppStrings.s(if (horizontal) R.string.dir_right else R.string.dir_bottom),
            v,
        )
    }
}

/**
 * 预设网格卡（v1.1.78，FR-06）。
 *
 * 卡片信息三层：预设名（选中转 primary + ✓）/ 一句话定位 / 关键参数摘要。
 * 选中态由参数反推匹配决定，**不是**「最后点的是哪张」——用户手动调参后
 * 高亮会自然让位给「自定义」，界面永远与实际参数一致（R5 的直接受益）。
 */
@Composable
internal fun OverlayPresetCard(
    preset: OverlayPreset,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) {
                    scheme.primary.copy(alpha = 0.10f)
                } else {
                    scheme.surfaceVariant.copy(alpha = 0.45f)
                },
            )
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) scheme.primary else scheme.outlineVariant,
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AnimatedTintText(
                text = preset.displayName,
                active = selected,
                activeColor = scheme.primary,
                inactiveColor = scheme.onSurface,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            androidx.compose.animation.AnimatedVisibility(
                visible = selected,
                enter = checkEnter(),
                exit = checkExit(),
            ) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = stringResource(R.string.current_preset),
                    tint = scheme.primary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Text(
            preset.tagline,
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
        Text(
            preset.summary(),
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
