package com.luckylearning.windtone.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.ui.theme.glassContainerColor
import kotlin.math.roundToInt

/**
 * v1.3.84 播放页「歌词设置」独立弹层。
 *
 * 原先字号滑块 / 偏移 5 键 / 导出 LRC / 悬浮窗样式全部塞在「播放设置」弹层的歌词分组里
 * （70% 限高内滚动），调音与开关耦合、弹层过长。现在：
 *  - 播放设置弹层的歌词组只留「桌面悬浮歌词」开关 +「歌词设置」入口；
 *  - 本弹层承载字号 / 偏移 / 导出 / 悬浮窗样式 / 搜索歌词（无歌词时）；
 *  - 底部「更多歌词设置」跳设置页对应子页。
 */

/** 歌词偏移的短格式：`+120 ms` / `-100 ms` / `0 ms`。 */
internal fun lyricOffsetLabel(offsetMs: Int): String =
    if (offsetMs > 0) "+%d ms".format(offsetMs) else "%d ms".format(offsetMs)

@Composable
internal fun LyricSetupSheet(
    lyricScale: Float,
    onScale: (Float) -> Unit,
    lyricOffsetMs: Int,
    onOffset: (Int) -> Unit,
    onResetOffset: () -> Unit,
    lyricOverlay: Boolean,
    canDrawOverlay: Boolean,
    onToggleLyricOverlay: () -> Unit,
    overlayPresetLabel: String,
    onOpenOverlayStyle: () -> Unit,
    hasLyrics: Boolean,
    onSearchLyrics: () -> Unit,
    onExportLyrics: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    AppSheet(onDismissRequest = onDismiss, containerColor = glassContainerColor()) {
        LyricSetupBody(
            lyricScale = lyricScale,
            onScale = onScale,
            lyricOffsetMs = lyricOffsetMs,
            onOffset = onOffset,
            onResetOffset = onResetOffset,
            lyricOverlay = lyricOverlay,
            canDrawOverlay = canDrawOverlay,
            onToggleLyricOverlay = onToggleLyricOverlay,
            overlayPresetLabel = overlayPresetLabel,
            onOpenOverlayStyle = onOpenOverlayStyle,
            hasLyrics = hasLyrics,
            onSearchLyrics = onSearchLyrics,
            onExportLyrics = onExportLyrics,
            onOpenSettings = onOpenSettings,
        )
    }
}

/**
 * 弹层内容本体（与 ModalBottomSheet 外壳拆开，便于 Compose 单测直接在普通窗口里渲染）。
 */
@Composable
internal fun LyricSetupBody(
    lyricScale: Float,
    onScale: (Float) -> Unit,
    lyricOffsetMs: Int,
    onOffset: (Int) -> Unit,
    onResetOffset: () -> Unit,
    lyricOverlay: Boolean,
    canDrawOverlay: Boolean,
    onToggleLyricOverlay: () -> Unit,
    overlayPresetLabel: String,
    onOpenOverlayStyle: () -> Unit,
    hasLyrics: Boolean,
    onSearchLyrics: () -> Unit,
    onExportLyrics: () -> Unit,
    onOpenSettings: () -> Unit,
) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = sheetMaxHeight())
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Text(
                stringResource(R.string.po_lyric_setup),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            OptionRow(
                icon = AppIcons.Lyrics,
                title = stringResource(R.string.po_desktop_lyrics),
                subtitle = run {
                    val defaultPreset = stringResource(R.string.po_default_preset)
                    when {
                        lyricOverlay -> stringResource(
                            R.string.po_desktop_lyrics_on,
                            overlayPresetLabel.ifBlank { defaultPreset },
                        )
                        !canDrawOverlay -> stringResource(R.string.po_desktop_lyrics_need_perm)
                        else -> stringResource(R.string.po_desktop_lyrics_off)
                    }
                },
                selected = lyricOverlay,
                onClick = onToggleLyricOverlay,
            )
            OptionRow(
                icon = AppIcons.Palette,
                title = stringResource(R.string.po_overlay_style),
                subtitle = run {
                    val defaultPreset = stringResource(R.string.po_default_preset)
                    stringResource(
                        R.string.po_overlay_style_sub,
                        overlayPresetLabel.ifBlank { defaultPreset },
                    )
                },
                onClick = onOpenOverlayStyle,
            )
            LyricScaleControl(scale = lyricScale, onScale = onScale)
            LyricOffsetControl(
                offsetMs = lyricOffsetMs,
                onOffset = onOffset,
                onReset = onResetOffset,
            )
            OptionRow(
                icon = AppIcons.Lyrics,
                title = stringResource(R.string.po_export_lrc),
                subtitle = stringResource(R.string.po_export_lrc_sub),
                onClick = onExportLyrics,
            )
            if (!hasLyrics) {
                OptionRow(
                    icon = AppIcons.Search,
                    title = stringResource(R.string.lyrics_search),
                    subtitle = stringResource(R.string.lyrics_search_sub),
                    onClick = onSearchLyrics,
                )
            }

            Spacer(Modifier.height(12.dp))
            CompositionLocalProvider(LocalSettingsRowFlat provides true) {
                ActionRow(
                    title = stringResource(R.string.po_more_lyric_settings),
                    subtitle = stringResource(
                        R.string.po_lyric_setup_sub,
                        (lyricScale * 100).roundToInt(),
                        lyricOffsetLabel(lyricOffsetMs),
                        stringResource(if (lyricOverlay) R.string.dr_on else R.string.dr_off),
                    ),
                    chevron = true,
                    onClick = onOpenSettings,
                )
            }
            Spacer(Modifier.height(28.dp))
        }
}

/** 歌词字号滑块（0.7×–1.6×）；松手时提交一次，避免拖动中频繁写盘。 */
@Composable
internal fun LyricScaleControl(scale: Float, onScale: (Float) -> Unit) {
    var local by remember(scale) { mutableFloatStateOf(scale) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.po_lyric_size),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Text(
                "%.0f%%".format(local * 100),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = local,
            onValueChange = { local = it },
            onValueChangeFinished = { onScale(local) },
            valueRange = 0.7f..1.6f,
        )
    }
}
