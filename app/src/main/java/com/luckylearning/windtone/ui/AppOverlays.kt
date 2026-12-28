package com.luckylearning.windtone.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.PopupProperties
import androidx.compose.foundation.BorderStroke
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.Radius
import com.luckylearning.windtone.ui.theme.LocalSmoothFlags
import com.luckylearning.windtone.ui.theme.glassBorderAdaptive
import com.luckylearning.windtone.ui.theme.glassContainerColor
import com.luckylearning.windtone.ui.theme.isDarkScheme

/**
 * 全 App 唯一的「下拉菜单 / 对话框」入口。
 *
 * 重构前 20 处 `DropdownMenu`、61 处 `AlertDialog` 全部裸用 M3 默认值：
 * 方角、无描边、无投影，和已经收敛到 [AppSheet] 的玻璃弹层不是一套语言，
 * 看起来像两套年代不同的界面。这里沿用 AppSheet 的范式：签名保持兼容，
 * 调用点只换名字，就自动拿到统一的圆角、玻璃底、描边、文字节奏和触控目标。
 *
 * 功能与回调完全不变；不注册额外 BackHandler，不碰 `DialogMaxHeight` 的既有语义。
 */
@Composable
internal fun AppMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    scrollState: ScrollState = rememberScrollState(),
    shape: Shape = androidx.compose.foundation.shape.RoundedCornerShape(Radius.m),
    containerColor: Color = glassContainerColor(),
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = 12.dp,
    border: BorderStroke? = BorderStroke(1.dp, glassBorderAdaptive(isDarkScheme())),
    properties: PopupProperties = PopupProperties(focusable = true),
    content: @Composable ColumnScope.() -> Unit,
) {
    val fxOff = LocalSmoothFlags.current.fxOff
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        offset = offset,
        scrollState = scrollState,
        shape = shape,
        containerColor = if (fxOff) MaterialTheme.colorScheme.surface else containerColor,
        tonalElevation = if (fxOff) 0.dp else tonalElevation,
        shadowElevation = if (fxOff) 0.dp else shadowElevation,
        border = if (fxOff) null else border,
        properties = properties,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides contentColor,
            LocalTextStyle provides MaterialTheme.typography.bodyMedium,
            LocalMinimumInteractiveComponentSize provides 48.dp,
        ) {
            content()
        }
    }
}

/** 与 M3 [AlertDialog] 参数兼容的现代样式入口。 */
@Composable
internal fun AppDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    shape: Shape = androidx.compose.foundation.shape.RoundedCornerShape(Radius.l),
    containerColor: Color = glassContainerColor(),
    iconContentColor: Color = MaterialTheme.colorScheme.primary,
    titleContentColor: Color = MaterialTheme.colorScheme.onSurface,
    textContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    tonalElevation: Dp = 0.dp,
    properties: DialogProperties = DialogProperties(),
) {
    val fxOff = LocalSmoothFlags.current.fxOff
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier,
        dismissButton = dismissButton,
        icon = icon,
        title = title,
        text = text,
        shape = shape,
        containerColor = if (fxOff) MaterialTheme.colorScheme.surface else containerColor,
        iconContentColor = iconContentColor,
        titleContentColor = titleContentColor,
        textContentColor = textContentColor,
        tonalElevation = if (fxOff) 0.dp else tonalElevation,
        properties = properties,
    )
}
