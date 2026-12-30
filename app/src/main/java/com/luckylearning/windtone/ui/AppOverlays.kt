package com.luckylearning.windtone.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.PopupProperties
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.MotionPrefs
import com.luckylearning.windtone.ui.theme.Radius
import com.luckylearning.windtone.ui.theme.LocalSmoothFlags
import com.luckylearning.windtone.ui.theme.glassBorderAdaptive
import com.luckylearning.windtone.ui.theme.glassContainerColor
import com.luckylearning.windtone.ui.theme.isDarkScheme
import com.luckylearning.windtone.ui.theme.motionOff
import kotlinx.coroutines.delay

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

/**
 * 与 Material3 AlertDialog 参数兼容、但动效走全站统一语言的对话框入口。
 *
 * M3 的 AlertDialog 把 enter/exit 写死在组件内部（固定 300/150ms + FastOutSlowInEasing），
 * 既和 [AppSheet] 不是一套节奏，系统「关闭动画」时也照样弹跳。这里自绘容器后，
 * 60+ 处对话框统一拿到：遮罩淡入淡出 + 面板淡入微缩落位，时长与曲线全部走
 * [MotionPrefs] / [AppVisual.Motion]，返回键与点遮罩都有对称的退场。
 */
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
    val instant = LocalSmoothFlags.current.navInstant || motionOff()
    var shown by remember { mutableStateOf(false) }
    val dismissLatest = rememberUpdatedState(onDismissRequest)
    LaunchedEffect(Unit) { shown = true }
    LaunchedEffect(shown, instant) {
        if (!shown) {
            delay(MotionPrefs.ms(AppVisual.Motion.TapMs + 40).toLong())
            dismissLatest.value()
        }
    }
    val dismiss: () -> Unit = { if (instant) dismissLatest.value() else shown = false }

    Dialog(
        onDismissRequest = { if (properties.dismissOnBackPress) dismiss() },
        properties = DialogProperties(
            dismissOnBackPress = properties.dismissOnBackPress,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val maxDialogWidth = minOf(360.dp, maxWidth * 0.92f)
            val maxDialogHeight = maxHeight * 0.86f
            Box(Modifier.fillMaxSize()) {
                AnimatedVisibility(
                    visible = shown,
                    enter = fadeIn(MotionPrefs.spec(AppVisual.Motion.FastMs, AppVisual.Motion.Ease)),
                    exit = fadeOut(MotionPrefs.spec(AppVisual.Motion.FastMs, AppVisual.Motion.Ease)),
                ) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.32f))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { if (properties.dismissOnClickOutside) dismiss() },
                            ),
                    )
                }
                AnimatedVisibility(
                    visible = shown,
                    enter = dialogEnter(instant),
                    exit = dialogExit(instant),
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    Surface(
                        modifier = modifier
                            .widthIn(max = maxDialogWidth)
                            .heightIn(max = maxDialogHeight)
                            .padding(horizontal = 8.dp),
                        shape = shape,
                        color = if (fxOff) MaterialTheme.colorScheme.surface else containerColor,
                        tonalElevation = if (fxOff) 0.dp else tonalElevation,
                        shadowElevation = if (fxOff) 0.dp else 12.dp,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (icon != null) {
                                Box(
                                    Modifier.padding(top = 24.dp, bottom = 4.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CompositionLocalProvider(LocalContentColor provides iconContentColor) {
                                        icon()
                                    }
                                }
                            }
                            if (title != null) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            start = 24.dp,
                                            end = 24.dp,
                                            top = if (icon != null) 8.dp else 24.dp,
                                            bottom = 8.dp,
                                        ),
                                ) {
                                    CompositionLocalProvider(
                                        LocalContentColor provides titleContentColor,
                                        LocalTextStyle provides MaterialTheme.typography.titleLarge,
                                    ) {
                                        title()
                                    }
                                }
                            }
                            if (text != null) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            start = 24.dp,
                                            end = 24.dp,
                                            top = if (title == null) 20.dp else 8.dp,
                                            bottom = 4.dp,
                                        ),
                                ) {
                                    CompositionLocalProvider(
                                        LocalContentColor provides textContentColor,
                                        LocalTextStyle provides MaterialTheme.typography.bodyMedium,
                                    ) {
                                        text()
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (dismissButton != null) {
                                    dismissButton()
                                    androidx.compose.foundation.layout.Spacer(Modifier.widthIn(min = 8.dp))
                                }
                                confirmButton()
                            }
                        }
                    }
                }
            }
        }
    }
}
