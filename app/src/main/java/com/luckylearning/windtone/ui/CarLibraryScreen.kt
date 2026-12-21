package com.luckylearning.windtone.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.SortOrder
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.state.LibraryUiState
import com.luckylearning.windtone.state.LibraryView
import com.luckylearning.windtone.state.PlaybackProgress
import com.luckylearning.windtone.ui.pressScale
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.isDarkScheme
import com.luckylearning.windtone.ui.theme.windShadow
import kotlinx.coroutines.flow.StateFlow

/**
 * 车机版首页的三块自绘组件（顶栏 / 视图 Tab / 底部大播放条）。
 *
 * 为什么要单独一套，而不是把手机版撑大：
 *  · 抽屉是「点一下 → 再点一下」两级导航，车机上第二级的目标位置还会变 —— 改成横向 Tab 一步到位；
 *  · 手机版顶栏有抽屉、排序、⋮ 三个入口挤在标题旁，行车中找不到；车机只留「搜索 + 设置」；
 *  · 底部播放条要 112dp、主键 88dp、带收藏与明确的时间，手机版迷你条（46dp 封面）在 1707dp 屏上太小。
 *
 * 视图切换仍然只改 `LibraryUiState.view`，列表渲染完全复用手机版那套（`SongsList` 等），
 * 车载只是把行高、字号、触控目标放大 —— 见 `LibraryLists.SongsList(carMode = true)`。
 *
 * 布局约束（不要再踩）：
 *  · 车机底部 Dock 是车机自己画的浮层，`WindowInsets` 不报，必须由 `MainScreen` 留出 56dp；
 *  · **v3（2026-10-20）改为左常驻导航 + 右内容区**：左导航（宽度见 `CarMetrics.railWidth`）贯穿全高，
 *    播放条只铺右侧内容区（不再横贯全宽）。与 v1.1.14 被否决的「两栏」不同：导航收窄成卡式、
 *    播放条不压导航、Dock 安全区照留，三处都处理过；
 *  · 内容区限宽 [CAR_CONTENT_MAX_WIDTH]（约束的是列表，不含车机左导航）。
 */
internal val CAR_TOUCH_TARGET: Dp = 76.dp
private val CAR_COVER_SIZE: Dp = 80.dp
private val CAR_MAIN_BUTTON: Dp = 88.dp

/** 固定圆角的 Shape 必须是常量：新建实例会让下游 clip / background 无法跳过重组 */
private val COVER_CLIP_SHAPE = RoundedCornerShape(16.dp)
private val COUNT_BADGE_SHAPE = RoundedCornerShape(50)

/**
 * 车机版视图名资源：比抽屉短名更明确（「歌曲」→「全部歌曲」）。
 * 映射只在这里一份；SONGS 用 [R.string.car_view_all_songs]，其余复用 [LibraryView.labelRes]。
 */
internal fun carViewLabelRes(view: LibraryView): Int = when (view) {
    LibraryView.SONGS -> R.string.car_view_all_songs
    else -> view.labelRes()
}

@Composable
internal fun carViewLabel(view: LibraryView): String = stringResource(carViewLabelRes(view))

/**
 * 车机首页顶栏：标题 + 曲数 + 搜索 + ⋮ 工具。
 *
 * UI v2 阶段四：`toolsActions` 非空时挂上与手机**同一个** [LibraryToolsMenu]。
 * 重构前车机头部只有 3 个参数、⋮ 的 9 个就地动作整块缺失（功能按端裁剪）；
 * 现在两端动作集合与文案完全一致，差异只剩按钮尺寸与密度。
 * 参数保持可选，是为了让其它调用点（如预览）不必构造全套回调。
 */
@Composable
internal fun CarLibraryHeader(
    library: LibraryUiState,
    onQuery: (String) -> Unit,
    onSubmitSearch: (String) -> Unit,
    granted: Boolean = false,
    toolsActions: LibraryToolsActions? = null,
    /** 切换浏览视图（歌曲 / 专辑 / 歌手 / 流派 / 年份 / 文件夹）：点标题旁的 ▾ */
    onSelectView: (LibraryView) -> Unit = {},
    /** 排序（当前视图，偏好按视图保存）：车机此前完全没有入口，v1.3.57 补齐 */
    onSort: (SortOrder) -> Unit = {},
    /** 切换当前排序项的升 / 降序（v1.3.76） */
    onToggleSortDirection: () -> Unit = {},
    /** 清空搜索历史（与手机端同一份历史记录，v2 补齐车机入口） */
    onClearSearchHistory: () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    // 搜索态与输入词跨配置变更保留：车机旋转 / 分屏重排后不该把输入到一半的关键词清掉
    var searchMode by rememberSaveable { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf(library.query) }
    val focus = remember { FocusRequester() }

    val m = rememberCarMetrics()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = m.headerPadH, vertical = m.headerPadV),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
      ) {
        if (searchMode) {
            // v2：车机搜索保持「边输边过滤」（大屏 + 大键盘，等待提交反而慢），
            // 补齐与手机端相同的两项能力：键盘搜索键提交（记入历史）、历史词速选（大触控目标）。
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextField(
                        value = input,
                        onValueChange = {
                            input = it
                            onQuery(it)
                        },
                        singleLine = true,
                        placeholder = {
                            Text(
                                stringResource(R.string.car_search_hint),
                                style = MaterialTheme.typography.titleMedium,
                                color = scheme.onSurfaceVariant,
                            )
                        },
                        textStyle = MaterialTheme.typography.headlineSmall,
                        shape = MaterialTheme.shapes.large,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = scheme.surfaceContainerHigh,
                            unfocusedContainerColor = scheme.surfaceContainerHigh,
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = { if (input.isNotBlank()) onSubmitSearch(input.trim()) },
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(focus),
                    )
                    CarIconButton(onClick = { if (input.isNotBlank()) onSubmitSearch(input.trim()) }) {
                        Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.cd_search), tint = scheme.onBackground)
                    }
                    CarIconButton(onClick = {
                        input = ""
                        onQuery("")
                        searchMode = false
                    }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cd_close_search), tint = scheme.onBackground)
                    }
                }
                if (input.isBlank() && library.searchHistory.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    ) {
                        Text(
                            stringResource(R.string.lib_search_history),
                            style = MaterialTheme.typography.titleSmall,
                            color = scheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(10.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState()),
                        ) {
                            library.searchHistory.forEach { h ->
                                Surface(
                                    onClick = {
                                        input = h
                                        onQuery(h)
                                        onSubmitSearch(h)
                                    },
                                    shape = MaterialTheme.shapes.large,
                                    color = scheme.surfaceContainerHigh,
                                    contentColor = scheme.onSurface,
                                    modifier = Modifier.height(56.dp),
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 22.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(h, fontSize = 18.sp, maxLines = 1)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        TextButton(
                            onClick = onClearSearchHistory,
                            modifier = Modifier.height(56.dp),
                        ) {
                            Text(
                                stringResource(R.string.common_clear),
                                fontSize = 18.sp,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            LaunchedEffect(Unit) { focus.requestFocus() }
        } else {
            // v1.3.84 P3：去掉标题旁视图下拉（点标题 → 弹菜单），改为标题下方常驻 7 视图 Tab，
            // 一眼可见、一步切换；标题本身不再承担切换职责。
            Text(
                text = stringResource(R.string.lib_title_local_music),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = scheme.onBackground,
            )
            if (library.songs.isNotEmpty()) {
                Spacer(Modifier.width(14.dp))
                Surface(
                    color = scheme.secondaryContainer,
                    shape = COUNT_BADGE_SHAPE,
                ) {
                    Text(
                        text = pluralStringResource(
                            R.plurals.lib_song_count,
                            library.songs.size,
                            library.songs.size,
                        ),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp),
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Text(
                text = stringResource(
                    R.string.lib_sort_current_with_direction,
                    library.sortOrder.displayName(library.view),
                    library.sortOrder.directionLabel(library.sortReversed),
                ),
                style = MaterialTheme.typography.titleMedium,
                color = scheme.primary,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            // 车机此前只有搜索 + ⋮，排序与刷新都藏在手机端：v1.3.57 补齐大触控目标。
            Box {
                CarIconButton(onClick = { sortMenu = true }) {
                    Icon(
                        AppIcons.Sort,
                        contentDescription = stringResource(R.string.cd_sort),
                        tint = scheme.onBackground,
                    )
                }
                AppMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    // v1.3.76：升 / 降序切换项，与手机端同一份文案与行为。
                    // 歌单内顺序是用户亲手拖出来的，反转无意义，此时不显示（同手机端）。
                    if (library.sortOrder != SortOrder.PLAYLIST_ORDER) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(R.string.sort_toggle_direction) + " · " +
                                        library.sortOrder.directionLabel(library.sortReversed),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = scheme.primary,
                                )
                            },
                            onClick = {
                                sortMenu = false
                                onToggleSortDirection()
                            },
                        )
                    }
                    library.view.sortOptions.forEach { order ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    order.displayName(library.view),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = if (order == library.sortOrder) FontWeight.Bold
                                    else FontWeight.Normal,
                                    color = if (order == library.sortOrder) scheme.primary
                                    else scheme.onSurface,
                                )
                            },
                            onClick = {
                                sortMenu = false
                                onSort(order)
                            },
                        )
                    }
                }
            }
            if (toolsActions != null) {
                CarIconButton(onClick = toolsActions.onRescan) {
                    if (library.scanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(32.dp),
                            color = scheme.primary,
                        )
                    } else {
                        Icon(
                            AppIcons.Reset,
                            contentDescription = stringResource(R.string.cd_refresh_library),
                            tint = scheme.primary,
                        )
                    }
                }
            }
            CarIconButton(onClick = { searchMode = true }) {
                Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.cd_search), tint = scheme.onBackground)
            }
            // UI v2 阶段四：与手机共用的 ⋮ 工具菜单（扫描范围 / 重扫 / 导入 / 歌词重匹配 …）。
            // 车机此前因为「行车中找不到」被整块裁掉；放一个 56dp 大目标 + 同一份菜单，
            // 既不挤占标题，也不再让车机少 9 个功能。
            if (toolsActions != null) {
                Box {
                    CarIconButton(onClick = { moreMenu = true }) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.cd_more),
                            tint = scheme.onBackground,
                        )
                    }
                    LibraryToolsMenu(
                        expanded = moreMenu,
                        onDismiss = { moreMenu = false },
                        library = library,
                        granted = granted,
                        actions = toolsActions,
                    )
                }
            }
        }
      }
        if (!searchMode) {
            Spacer(Modifier.height(6.dp))
            CarViewTabs(selected = library.view, onSelect = onSelectView)
        }
    }
}

/**
 * 车机头部下方 7 视图 Tab（v1.3.84 P3）：全部歌曲 / 专辑 / 艺术家 / 流派 / 年份 / 文件夹 / 歌单。
 * 44dp 高、横向 LazyRow 可滑；选中项粗体 + 2dp primary 下划线。
 */
@Composable
internal fun CarViewTabs(
    selected: LibraryView,
    onSelect: (LibraryView) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    LaunchedEffect(selected) {
        val idx = LibraryViews.indexOf(selected)
        if (idx >= 0) listState.animateScrollToItem(idx)
    }
    val tabsCd = stringResource(R.string.car_view_tabs_cd)
    LazyRow(
        state = listState,
        modifier = modifier
            .fillMaxWidth()
            .testTag("car_view_tabs")
            .semantics { contentDescription = tabsCd },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(LibraryViews, key = { it.name }) { view ->
            val on = view == selected
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .height(44.dp)
                    .testTag("car_view_tab_${view.name}")
                    .semantics {
                        role = Role.Tab
                        this.selected = on
                    }
                    .clickable { if (!on) onSelect(view) }
                    .padding(horizontal = 12.dp),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = carViewLabel(view),
                        fontSize = 14.sp,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                        color = if (on) scheme.onBackground else scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(3.dp))
                    Box(
                        Modifier
                            .width(if (on) 28.dp else 0.dp)
                            .height(2.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(if (on) scheme.primary else Color.Transparent),
                    )
                }
            }
        }
    }
}

/** 车机 v3 左导航宽度：设计稿 188px × (1707dp/1000px) ≈ 320dp，占屏宽约 19% */

/**
 * 车机左常驻图标栏（v1.3.84 P3）：品牌圆标 + 7 个一级入口（在线 4 + 云盘 / 扫描 / 设置）。
 *
 * 由 208dp 文字行收窄为 96dp 图标栏（常规档 112dp）：内容区多出 112dp，且短屏 656dp
 * 下 7 项一屏可见；组标题不渲染文字，用 1dp 分隔线表达分组。选中项 primary 淡底 +
 * 左侧 3dp 指示条，焦点环为 2dp primary 边框。
 */
@Composable
internal fun CarNavRail(
    current: LibraryView,
    onSelect: (LibraryView) -> Unit,
    onOpenSettings: () -> Unit,
    /** 阿里云盘页是否打开（v1.1.84：车机没有抽屉，云盘入口必须常驻在左导航里） */
    aliyunActive: Boolean = false,
    onOpenAliyun: () -> Unit = {},
    /** 扫描范围（v1.3.0：与手机抽屉对齐 —— 车机此前没有这个入口，只能进设置里找） */
    onOpenScanScope: () -> Unit = {},
    /** 洛雪源页是否打开 */
    onlineActive: Boolean = false,
    onOpenOnline: () -> Unit = {},
    /** 洛雪当前分区。左导航与抽屉高亮同一项。 */
    lxSection: LxSection = LxSection.SEARCH,
    onSelectLx: (LxSection) -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val m = rememberCarMetrics()
    Row(
        modifier = Modifier
            .width(m.railWidth)
            .fillMaxHeight()
            .background(scheme.surface)
            .testTag("car_nav_rail"),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (m.compact) 8.dp else 12.dp, vertical = 8.dp),
        ) {
            Box(
                modifier = Modifier
                    .padding(bottom = 8.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(AppVisual.WindGradient),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    AppIcons.MusicNote,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp),
                )
            }
            // 与手机抽屉同一份 [SourceMenus]：7 项按两组排列，组间用细分隔线代替组标题
            val groups = SourceMenus.groups()
            groups.forEachIndexed { index, group ->
                if (index > 0) {
                    Box(
                        Modifier
                            .padding(vertical = 6.dp)
                            .width(32.dp)
                            .height(1.dp)
                            .background(scheme.outlineVariant),
                    )
                }
                group.items.forEach { item ->
                    val libraryView = (item as? SourceMenuItem.Library)?.view
                    CarNavItem(
                        label = if (libraryView != null) carViewLabel(libraryView) else carMenuLabel(item),
                        icon = carMenuIcon(item),
                        accent = if (libraryView != null) carViewAccent(libraryView) else scheme.onSurfaceVariant,
                        selected = sourceMenuSelected(
                            item, current, aliyunActive, onlineActive, lxSection,
                        ),
                        onClick = {
                            when (item) {
                                is SourceMenuItem.Library -> onSelect(item.view)
                                is SourceMenuItem.Lx -> {
                                    onOpenOnline()
                                    onSelectLx(item.section)
                                }
                                SourceMenuItem.Aliyun -> onOpenAliyun()
                                SourceMenuItem.ScanScope -> onOpenScanScope()
                                SourceMenuItem.Settings -> onOpenSettings()
                            }
                        },
                    )
                }
            }
        }
        // 右缘 1px 分隔线（设计稿 .cv3-nav 的右边框）
        Box(Modifier.width(1.dp).fillMaxHeight().background(scheme.outlineVariant))
    }
}

private fun sourceMenuSelected(
    item: SourceMenuItem,
    current: LibraryView,
    aliyunActive: Boolean,
    onlineActive: Boolean,
    lxSection: LxSection,
): Boolean {
    val base = SourceMenus.isSelected(item, current, aliyunActive, lxSection)
    return when (item) {
        is SourceMenuItem.Lx -> base && onlineActive
        is SourceMenuItem.Library -> base && !onlineActive
        else -> base
    }
}

@Composable
private fun carMenuLabel(item: SourceMenuItem): String = when (item) {
    is SourceMenuItem.Library -> carViewLabel(item.view)
    is SourceMenuItem.Lx -> stringResource(item.section.labelRes)
    SourceMenuItem.Aliyun -> stringResource(R.string.drawer_aliyun)
    SourceMenuItem.ScanScope -> stringResource(R.string.drawer_scan_scope)
    SourceMenuItem.Settings -> stringResource(R.string.drawer_settings)
}

private fun carMenuIcon(item: SourceMenuItem) = when (item) {
    is SourceMenuItem.Library -> item.view.icon
    is SourceMenuItem.Lx -> when (item.section) {
        LxSection.SEARCH -> AppIcons.Search
        LxSection.SHEETS -> AppIcons.QueueMusic
        LxSection.BOARDS -> AppIcons.BarChart
        LxSection.MINE -> AppIcons.LibraryMusic
        LxSection.SOURCES -> AppIcons.Tune
        // 本地音乐不在左导航里出现，图标只是让 when 穷尽时的兜底
        LxSection.LOCAL -> AppIcons.MusicNote
        LxSection.ARTISTS -> AppIcons.Person
    }
    SourceMenuItem.Aliyun -> AppIcons.Cloud
    SourceMenuItem.ScanScope -> AppIcons.Folder
    SourceMenuItem.Settings -> AppIcons.Tune
}

/** 五个浏览视图的语义色（与设计稿 `.ac-*` 一致） */
private fun carViewAccent(view: LibraryView): Color = when (view) {
    LibraryView.SONGS -> AppVisual.Accent.Songs
    LibraryView.ALBUM -> AppVisual.Accent.Album
    LibraryView.ARTIST -> AppVisual.Accent.Artist
    LibraryView.ALBUM_ARTIST -> AppVisual.Accent.AlbumArtist
    LibraryView.GENRE -> AppVisual.Accent.Genre
    LibraryView.YEAR -> AppVisual.Accent.Year
    LibraryView.FOLDER -> AppVisual.Accent.Folder
    LibraryView.PLAYLIST -> AppVisual.Accent.Playlist
}

/** 图标栏单项：纵向图标 + 单行标签、选中淡底 + 左侧 3dp 指示条、焦点 2dp 边框。 */
@Composable
private fun CarNavItem(
    label: String,
    icon: ImageVector,
    accent: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val m = rememberCarMetrics()
    var focused by remember { mutableStateOf(false) }
    val navShape = remember { RoundedCornerShape(16.dp) }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = m.railButton)
            .clip(navShape)
            .then(if (selected) Modifier.background(scheme.primary.copy(alpha = 0.12f)) else Modifier)
            .then(if (focused) Modifier.border(2.dp, scheme.primary, navShape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .pressScale()
            .semantics { this.selected = selected }
            .clickable(onClick = onClick),
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(3.dp)
                    .height(28.dp)
                    .clip(RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp))
                    .background(scheme.primary),
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) scheme.primary else accent,
                modifier = Modifier.size(m.railIcon),
            )
            Text(
                text = label,
                fontSize = m.railLabelSp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) scheme.onBackground else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * 车机首页两枚常用大卡（v1.3.84 P3）：我的收藏 / 最近播放。
 *
 * v1.3.83 曾扩到四枚（+ 离线下载 / 上次队列），但 96dp 图标栏收窄后内容区更需要让位给列表；
 * 离线和队列的回收路径：离线下 → 在线 → 我的 → 离线下载 / 下载管理；队列 → 车机播放页左侧功能列「队列」。
 * 76dp 高、横向两等分，计数为 0 时副标题改为说明文字，不显示「0 首」。
 */
@Composable
internal fun CarQuickCards(
    favoriteCount: Int,
    recentCount: Int,
    onFavorites: () -> Unit,
    onRecent: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = rememberCarMetrics().headerPadH, vertical = 4.dp),
    ) {
        // 常规字号下正好 76dp；系统大字体时允许向下撑高，不裁切两行文字
        val cardModifier = Modifier.weight(1f)
        CarQuickCard(
            icon = AppIcons.Favorite,
            title = stringResource(R.string.car_quick_favorites),
            count = favoriteCount,
            hint = stringResource(R.string.car_quick_favorites_hint),
            onClick = onFavorites,
            modifier = cardModifier,
        )
        CarQuickCard(
            icon = AppIcons.History,
            title = stringResource(R.string.car_quick_recent),
            count = recentCount,
            hint = stringResource(R.string.car_quick_recent_hint),
            onClick = onRecent,
            modifier = cardModifier,
        )
    }
}

@Composable
private fun CarQuickCard(
    icon: ImageVector,
    title: String,
    count: Int,
    hint: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = remember { RoundedCornerShape(16.dp) }
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        shape = shape,
        color = scheme.surfaceContainerHigh,
        modifier = modifier
            .heightIn(min = 76.dp)
            .clip(shape)
            .then(if (focused) Modifier.border(2.dp, scheme.primary, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(scheme.primary.copy(alpha = 0.14f)),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (count > 0) {
                        pluralStringResource(R.plurals.lib_song_count, count, count)
                    } else {
                        hint
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 车机底部大播放条：封面 80dp + 歌名 / 歌手 + 收藏 / 上一首 / 播放暂停 / 下一首 + 进度与时间。
 *
 * 刻意**不放**「歌词 / 进播放页」快捷键（用户 2026-10-17 明确要求删掉）：
 * 进播放页本来就是看歌词，播放条只留最基础的控制，少一个入口就少一处行车中的误触；
 * 点封面或歌名仍然可以进播放页。
 */
@Composable
internal fun CarPlayerBar(
    song: Song?,
    isPlaying: Boolean,
    progressFlow: StateFlow<PlaybackProgress>,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onExpand: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
) {
    if (song == null) return
    val scheme = MaterialTheme.colorScheme
    // 这里刻意**不**读 progressFlow：读了就等于整个车机底条（封面、歌名、
    // 四个按钮）跟着进度每 500ms 重组一遍。收集下沉到 CarProgressBar 内部，
    // 失效范围就只剩那一条 Canvas 和两个时间文字。

    // v2 玻璃常驻条：规范把「车机常驻条」列在玻璃拟态清单里（半透明 + 描边 + 靛蓝投影）。
    // 此前是纯 surfaceContainerLow 实底，与手机迷你播放条（已玻璃化）不是一套观感。
    val barDark = isDarkScheme()
    val openPlayerLabel = stringResource(R.string.los_cd_open_player)
    Surface(
        color = AppVisual.glassBg(barDark),
        border = androidx.compose.foundation.BorderStroke(1.dp, AppVisual.glassBorder(barDark)),
        modifier = Modifier.windShadow(level = 2),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(rememberCarMetrics().barHeight)
                .padding(horizontal = 20.dp),
        ) {
            Box(Modifier.clip(COVER_CLIP_SHAPE).clickable(onClickLabel = openPlayerLabel, onClick = onExpand)) {
                CoverArt(song = song, size = CAR_COVER_SIZE, cornerRadius = 16.dp)
            }
            Spacer(Modifier.width(16.dp))
            Column(
                modifier = Modifier
                    .width(260.dp)
                    .clickable(onClickLabel = openPlayerLabel, onClick = onExpand),
            ) {
                Text(
                    text = song.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                )
                Text(
                    text = song.artistOrUnknown,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyLarge,
                    color = scheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.weight(1f))
            CarIconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (isFavorite) AppIcons.Favorite else AppIcons.FavoriteBorder,
                    contentDescription = stringResource(if (isFavorite) R.string.cd_unfavorite else R.string.cd_favorite),
                    tint = if (isFavorite) scheme.primary else scheme.onSurfaceVariant,
                    modifier = Modifier.size(34.dp),
                )
            }
            CarIconButton(onClick = onPrevious) {
                Icon(AppIcons.SkipPrevious, contentDescription = stringResource(R.string.cd_previous), tint = scheme.onSurface)
            }
            PlayButton(isPlaying = isPlaying, onClick = onToggle)
            CarIconButton(onClick = onNext) {
                Icon(AppIcons.SkipNext, contentDescription = stringResource(R.string.cd_next), tint = scheme.onSurface)
            }
            Spacer(Modifier.width(24.dp))
            Box(Modifier.weight(1.6f)) {
                CarProgressBar(progressFlow = progressFlow, onSeek = onSeek)
            }
        }
    }
}

/** 车机主播放键：88dp 实底圆键，行车中不瞄也能按中 */
@Composable
private fun PlayButton(isPlaying: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .padding(horizontal = 10.dp)
            .size(CAR_MAIN_BUTTON)
            .clip(CircleShape)
            .background(scheme.primary)
            .then(if (focused) Modifier.border(3.dp, scheme.onSurface, CircleShape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick),
    ) {
        Icon(
            imageVector = if (isPlaying) AppIcons.Pause else Icons.Filled.PlayArrow,
            contentDescription = stringResource(if (isPlaying) R.string.cd_pause else R.string.cd_play),
            tint = scheme.onPrimary,
            modifier = Modifier.size(44.dp),
        )
    }
}

/**
 * 车机图标键：76dp 触控目标 + 可见焦点环。
 *
 * 焦点环是车机专属需求 —— 方向盘按键 / 中控旋钮操作时没有触摸点，不画出来就不知道焦点在哪。
 */
@Composable
private fun CarIconButton(
    onClick: () -> Unit,
    size: Dp = CAR_TOUCH_TARGET,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .then(if (focused) Modifier.border(3.dp, scheme.primary, CircleShape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            // 行车中按键靠「按到了」的物理确认，不靠眼睛看 ripple
            .pressScale(pressedScale = 0.94f)
            .clickable(onClick = onClick),
    ) {
        content()
    }
}

/**
 * 车机进度条：轨道 12dp、滑块 34dp，自带「已播 / 总时长」。
 *
 * 收的是 Flow 而不是快照值：进度在这里才被读取，重组范围就只有本组件
 * （一条 Canvas + 两个文字），不会带上整个底条。
 */
@Composable
private fun CarProgressBar(
    progressFlow: StateFlow<PlaybackProgress>,
    onSeek: (Long) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val progress by progressFlow.collectAsStateWithLifecycle()
    val currentOnSeek by rememberUpdatedState(onSeek)
    val currentDurationMs by rememberUpdatedState(progress.durationMs)

    val drag = dragFraction
    val played = when {
        drag != null -> drag
        progress.durationMs > 0L -> (progress.positionMs.toFloat() / progress.durationMs).coerceIn(0f, 1f)
        else -> 0f
    }
    val shownMs = if (drag != null) (drag * progress.durationMs).toLong() else progress.positionMs

    Column(Modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .seekable(
                    onFraction = { dragFraction = it },
                    onCommit = { f ->
                        dragFraction = null
                        currentOnSeek((f * currentDurationMs).toLong())
                    },
                ),
        ) {
            val trackH = 12.dp.toPx()
            val cy = size.height / 2f
            val radius = CornerRadius(trackH / 2f, trackH / 2f)
            drawRoundRect(
                color = scheme.surfaceVariant,
                topLeft = Offset(0f, cy - trackH / 2f),
                size = Size(size.width, trackH),
                cornerRadius = radius,
            )
            if (played > 0f) {
                drawRoundRect(
                    color = scheme.primary,
                    topLeft = Offset(0f, cy - trackH / 2f),
                    size = Size(size.width * played, trackH),
                    cornerRadius = radius,
                )
            }
            drawCircle(
                color = scheme.primary,
                radius = 17.dp.toPx(),
                center = Offset(size.width * played, cy),
            )
        }
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = formatDuration(shownMs),
                fontSize = 16.sp,
                color = scheme.onSurfaceVariant,
            )
            Text(
                text = formatDuration(progress.durationMs),
                fontSize = 16.sp,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

/** 从 Compose 的 Context 里捞 Activity（设置里切车载模式要立刻改屏幕方向） */
internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
