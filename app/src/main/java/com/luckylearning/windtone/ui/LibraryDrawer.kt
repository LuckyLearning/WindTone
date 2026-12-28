package com.luckylearning.windtone.ui

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.luckylearning.windtone.ui.theme.Radius
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.state.LibraryView
import com.luckylearning.windtone.ui.pressScale
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.LocalMotionScale
import com.luckylearning.windtone.ui.theme.LocalSmoothFlags
import com.luckylearning.windtone.ui.theme.glassBgAdaptive
import com.luckylearning.windtone.ui.theme.glassBorderAdaptive
import com.luckylearning.windtone.ui.theme.isDarkScheme
import com.luckylearning.windtone.ui.theme.windShadow

/**
 * 侧边抽屉（v1.1.3 重构：替代原底部五视图导航）。
 *
 * 视觉规格逐条对应 `docs/ui/index.html` 的 ①C 屏与 `.drawer / .d-*` 样式：
 *  - 宽 **280dp**；右缘圆角 **28dp**（`--r-xl`，与底部弹层同一档），左缘贴边不圆角
 *    → `RoundedCornerShape(topEnd / bottomEnd)`；
 *  - 滑入用 spring 自然减速（不过冲），收起时滑出屏幕左侧；时长跟随系统动画缩放；
 *  - 遮罩 `--dim`（深色 .62 / 浅色 .34）**盖住下层内容并吃掉触摸**，点它收起；
 *  - 品牌块 = 44dp 圆形 halo（primaryContainer）+「听风」16sp/800 + 副标题；
 *  - 菜单由统一导航栈（`LxBackStack`）驱动：曲库 / 在线音乐 / 我的 / 设置；
 *    音源模式下拉框与按模式整组切换已随统一播放器移除。
 *  - 选中项：风之渐变实底胶囊 + 加粗 + 白字 + 靛蓝投影（v2，对应 `.d-item.on`）。
 *
 * ⚠️ 抽屉盖在迷你播放条之上、但不盖播放页 / 设置页这类全屏覆盖层 ——
 * 那些页面在效果图里各有自己的返回按钮，没有汉堡入口（见 MainScreen 里的挂载位置）。
 *
 * 交互取舍：效果图 ①C 的说明里「切换视图不关闭抽屉」与括号里的「点视图即切换并收起」
 * 互相矛盾；这里按括号内（也是抽屉导航的通行做法、且「更多」各项必须收起才看得到目的地）
 * 实现为**切换 + 收起**。
 *
 * 入口收敛（2026-10-17）：本抽屉是**设置在本应用里的唯一入口**（顶栏「⋮」菜单不再挂）；
 * 「检查更新」也只剩设置 → 更新里那一处（原先抽屉、顶栏菜单各挂一份）。
 */
@Composable
internal fun LibraryDrawer(
    open: Boolean,
    currentView: LibraryView,
    onSelectView: (LibraryView) -> Unit,
    onOpenScanScope: () -> Unit,
    onOpenSettings: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** 阿里云盘页是否打开（从设置 → 实验室进入，打开时抽屉内其余项不高亮） */
    aliyunActive: Boolean = false,
    onOpenOnline: () -> Unit = {},
    /** 洛雪当前分区，用来高亮左侧「搜索 / 歌单 / 排行榜 / 音源管理」 */
    lxSection: LxSection = LxSection.SEARCH,
    onSelectLx: (LxSection) -> Unit = { onOpenOnline() },
) {
    // 跟手：唯一的展开进度 0..1，拖动中逐帧 snap；松手 / 点按钮时 spring 平滑落位。
    // 三页共享同一个 opener，松手保留手指离开的位置，动画从那里继续，不回跳重放。
    val opener = LocalDrawerOpener.current
    val drawerWidthPx = with(LocalDensity.current) { 280.dp.toPx() }
    val expand = remember { Animatable(0f) }
    // dampingRatio=1 不过冲（抽屉弹过头很难看）；系统关闭动画时直接 snap，尊重减弱动效。
    val motionScale = LocalMotionScale.current
    val navInstant = LocalSmoothFlags.current.navInstant
    val settleSpec: AnimationSpec<Float> = if (navInstant || motionScale <= 0f) snap() else spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow / motionScale,
    )

    // 拖动中：逐帧跟手，不做动画（动画会滞后于手指，产生「拖不动」的黏滞感）。
    // 只在 dragging 时 snap。汉堡打开后再点遮罩 / 返回关闭时，progress 常常还是 0
    // （按钮打开不会写 progress），如果这时也 snapTo(0)，会把正在进行的收回动画直接跳掉。
    LaunchedEffect(opener.dragging, opener.progress) {
        if (opener.dragging) expand.snapTo(opener.progress)
    }
    // 松手 / 点按钮：从当前位置自然减速到目标。
    // dragging 是状态，松手那一帧一定会重组并跑到这里；以前它是普通字段，
    // 松手不改 progress 就没有重组，expand 停在手指离开的位置，抽屉半开卡死。
    // 转回纵向时 progress 被清零、dragging 归零，这里同样从半开位置 spring 收回，不另做 snap。
    LaunchedEffect(open, opener.dragging, navInstant) {
        if (!opener.dragging) expand.animateTo(if (open) 1f else 0f, settleSpec)
    }

    // 只在 0 边界变化时重组（抽屉挂载 / 卸载）；progress 本身交给
    // graphicsLayer / drawBehind 在绘制阶段读，拖动与开合不再逐帧重组整棵抽屉。
    val visible by remember { derivedStateOf { expand.value > 0f } }

    Box(modifier.fillMaxSize()) {
        if (visible) {
            // ---------------------------------------------------------------- 遮罩
            // 深色 .62 / 浅色 .34（效果图 --dim 两套主题各一个值）。
            // 用实际绘制亮度反推明暗，而非 isSystemInDarkTheme —— 主题可由封面取色派生。
            val darkScrim = MaterialTheme.colorScheme.background.luminance() < 0.5f
            val dim = if (darkScrim) 0.62f else 0.34f
            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        // 二次曲线：起步不瞬间压暗，接近全开才到设计稿的 --dim 值。
                        val p = expand.value
                        drawRect(Color.Black.copy(alpha = dim * p * p))
                    }
                    // indication = null：遮罩是"挡板"不是按钮，不要点出涟漪
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClose,
                    ),
            )

            // ---------------------------------------------------------------- 抽屉本体
            // 位移随 progress 逐帧变化：拖动跟手、松手平滑落位、点按钮开合同一套状态。
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .graphicsLayer {
                        translationX = -drawerWidthPx * (1f - expand.value)
                    }
            ) {
                DrawerPanel(
                    currentView = currentView,
                    onSelectView = onSelectView,
                    onOpenScanScope = onOpenScanScope,
                    onOpenSettings = onOpenSettings,
                    onClose = onClose,
                    aliyunActive = aliyunActive,
                    onOpenOnline = onOpenOnline,
                    lxSection = lxSection,
                    onSelectLx = onSelectLx,
                )
            }
        }
    }
}

@Composable
private fun DrawerPanel(
    currentView: LibraryView,
    onSelectView: (LibraryView) -> Unit,
    onOpenScanScope: () -> Unit,
    onOpenSettings: () -> Unit,
    onClose: () -> Unit,
    aliyunActive: Boolean,
    onOpenOnline: () -> Unit,
    lxSection: LxSection,
    onSelectLx: (LxSection) -> Unit,
) {
    // v2 玻璃抽屉：规范要求「侧边抽屉统一半透明 + 彩色描边 + 靛蓝投影」。
    // 此前用的是 surfaceContainerLow + 黑色 shadowElevation，与 v2 的带色投影不一致。
    // glassBg 已在 2026-10-22 按「抽屉透明度太高、底下内容全透出来」的反馈上调到
    // 深 90% / 浅 94%，这里直接消费，不再自己调不透明度。
    val panelDark = isDarkScheme()
    val panelShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp)
    Surface(
        color = glassBgAdaptive(panelDark),
        shape = panelShape,
        shadowElevation = 0.dp,
        border = BorderStroke(1.dp, glassBorderAdaptive(panelDark)),
        modifier = Modifier
            .width(280.dp)
            .fillMaxHeight()
            .windShadow(level = 3, shape = panelShape),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 16.dp),
        ) {
            DrawerBrand(stringResource(SourceMenus.subtitleRes()))

            val groups = SourceMenus.groups()
            groups.forEachIndexed { index, group ->
                if (index == groups.lastIndex) {
                    // .d-gap{flex:1} —— 把最后一组（更多）压到底部
                    Spacer(Modifier.weight(1f))
                }
                DrawerGroupLabel(stringResource(group.labelRes))
                group.items.forEach { item ->
                    DrawerItem(
                        label = drawerItemLabel(item),
                        icon = drawerItemIcon(item),
                        selected = SourceMenus.isSelected(
                            item, currentView, aliyunActive, lxSection,
                        ),
                        onClick = {
                            dispatchDrawerItem(
                                item = item,
                                onSelectView = onSelectView,
                                onOpenOnline = onOpenOnline,
                                onSelectLx = onSelectLx,
                                onOpenScanScope = onOpenScanScope,
                                onOpenSettings = onOpenSettings,
                            )
                            onClose()
                        },
                    )
                }
            }
        }
    }
}

private fun dispatchDrawerItem(
    item: SourceMenuItem,
    onSelectView: (LibraryView) -> Unit,
    onOpenOnline: () -> Unit,
    onSelectLx: (LxSection) -> Unit,
    onOpenScanScope: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    when (item) {
        SourceMenuItem.Home -> onSelectLx(LxSection.HOME)
        is SourceMenuItem.Library -> onSelectView(item.view)
        is SourceMenuItem.Lx -> {
            onOpenOnline()
            onSelectLx(item.section)
        }
        SourceMenuItem.ScanScope -> onOpenScanScope()
        SourceMenuItem.Settings -> onOpenSettings()
    }
}

@Composable
private fun drawerItemLabel(item: SourceMenuItem): String = when (item) {
    SourceMenuItem.Home -> stringResource(R.string.home_entry)
    is SourceMenuItem.Library -> item.view.displayName()
    is SourceMenuItem.Lx -> stringResource(item.section.labelRes)
    SourceMenuItem.ScanScope -> stringResource(R.string.drawer_scan_scope)
    SourceMenuItem.Settings -> stringResource(R.string.drawer_settings)
}

private fun drawerItemIcon(item: SourceMenuItem) = when (item) {
    SourceMenuItem.Home -> AppIcons.MusicNote
    is SourceMenuItem.Library -> item.view.icon
    is SourceMenuItem.Lx -> when (item.section) {
        LxSection.HOME -> AppIcons.MusicNote
        LxSection.SEARCH -> AppIcons.Search
        LxSection.SHEETS -> AppIcons.QueueMusic
        LxSection.BOARDS -> AppIcons.BarChart
        // 与本地「我的列表」同一枚图标：同样的东西，不因为来源不同换样子
        LxSection.MINE -> AppIcons.LibraryMusic
        LxSection.SOURCES -> AppIcons.Tune
        // 本地音乐不在抽屉里出现，图标只是让 when 穷尽时的兜底
        LxSection.LOCAL -> AppIcons.MusicNote
        LxSection.ARTISTS -> AppIcons.Person
    }
    SourceMenuItem.ScanScope -> AppIcons.Folder
    SourceMenuItem.Settings -> AppIcons.Tune
}

/** 品牌块：44dp 圆形 halo + 中英双行标题（效果图 `.d-brand / .d-halo / .d-t / .d-s`） */
@Composable
private fun DrawerBrand(subtitle: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(Radius.m))
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = AppIcons.MusicNote,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(
                stringResource(R.string.app_name),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.testTag("drawer_brand"),
            )
            Text(
                subtitle,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
    }
}

/** 组标题：小字灰色，强调色留给选中项。 */
@Composable
private fun DrawerGroupLabel(text: String) {
    Text(
        text,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 4.dp),
    )
}

/** 抽屉项：胶囊底、22dp 图标、14sp 文字（效果图 `.d-item`，选中态 `.d-item.on`） */
@Composable
private fun DrawerItem(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = CircleShape
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .then(
                if (selected) Modifier.background(MaterialTheme.colorScheme.primary) else Modifier,
            )
            .pressScale()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) Color.White else MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(14.dp))
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onBackground,
        )
    }
}
