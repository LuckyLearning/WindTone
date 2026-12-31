package com.luckylearning.windtone.ui
import com.luckylearning.windtone.ui.theme.topBarGlassBgAdaptive
import com.luckylearning.windtone.ui.theme.glassBorderAdaptive

import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Badge
import com.luckylearning.windtone.data.LibraryFormatFilter
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.LocalUiFormFactor
import com.luckylearning.windtone.ui.theme.isDarkScheme
import com.luckylearning.windtone.data.applyLibraryFormatFilter
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.ScanScope
import com.luckylearning.windtone.data.SortOrder
import com.luckylearning.windtone.state.LibraryUiState
import com.luckylearning.windtone.state.LibraryView

/**
 * 曲库页的**顶栏与空态**（原来长在 `MainScreen.kt` 里，见 `LibraryLists.kt` 的说明）。
 */

/** 抽屉导航用的视图图标（v1.1.3 起底部五视图导航已改为侧边抽屉） */
internal val LibraryView.icon: ImageVector
    get() = when (this) {
        LibraryView.SONGS -> AppIcons.MusicNote
        LibraryView.ALBUM -> AppIcons.Album
        LibraryView.ARTIST -> AppIcons.Artist
        LibraryView.ALBUM_ARTIST -> AppIcons.AlbumArtist
        LibraryView.GENRE -> AppIcons.Genre
        LibraryView.YEAR -> AppIcons.Year
        LibraryView.FOLDER -> AppIcons.Folder
        LibraryView.PLAYLIST -> AppIcons.LibraryMusic
    }

/**
 * 各浏览视图**默认的**排序方式。
 *
 * 用在两处：首次进入某视图、以及用户点「↺ 恢复默认」时。
 * 默认值与视图的直觉对齐 —— 歌曲 / 文件夹按名称，专辑按专辑名，歌手按歌手名，
 * 歌单按用户自己拖出来的顺序。
 */
internal val LibraryView.defaultSort: SortOrder
    get() = when (this) {
        LibraryView.SONGS -> SortOrder.TITLE
        LibraryView.ALBUM -> SortOrder.ALBUM
        LibraryView.ARTIST -> SortOrder.ARTIST
        LibraryView.ALBUM_ARTIST -> SortOrder.TITLE
        LibraryView.GENRE -> SortOrder.TITLE
        LibraryView.YEAR -> SortOrder.TITLE
        LibraryView.FOLDER -> SortOrder.TITLE
        LibraryView.PLAYLIST -> SortOrder.PLAYLIST_ORDER
    }

/**
 * 该视图**能用**的排序项（v1.1.4 排序下沉：「功能按实际情况来」）。
 *
 * 每个视图只列在自己身上讲得通的项 —— 专辑列表给「按时长」没有意义，
 * 歌单列表给「按专辑」也没有意义。列全了只会让菜单变长、还容易选错。
 */
internal val LibraryView.sortOptions: List<SortOrder>
    get() = when (this) {
        LibraryView.SONGS -> listOf(
            SortOrder.DATE_ADDED,
            SortOrder.FILE_NAME,
            SortOrder.SIZE,
            SortOrder.ARTIST,
            SortOrder.TITLE,
        )
        LibraryView.ALBUM -> listOf(SortOrder.ALBUM, SortOrder.ARTIST, SortOrder.DATE_ADDED)
        LibraryView.ARTIST -> listOf(SortOrder.ARTIST, SortOrder.DATE_ADDED)
        LibraryView.ALBUM_ARTIST -> listOf(SortOrder.TITLE, SortOrder.DATE_ADDED)
        LibraryView.GENRE -> listOf(SortOrder.TITLE, SortOrder.DATE_ADDED)
        LibraryView.YEAR -> listOf(SortOrder.TITLE, SortOrder.DATE_ADDED)
        LibraryView.FOLDER -> listOf(SortOrder.TITLE, SortOrder.FOLDER_PATH, SortOrder.DATE_ADDED)
        LibraryView.PLAYLIST -> listOf(SortOrder.PLAYLIST_ORDER, SortOrder.TITLE, SortOrder.DATE_ADDED)
    }

/* 排序项在某个视图下的显示名见 `UiText.kt` 的 `SortOrder.displayName(view)`（i18n：
   枚举不持有界面文案）。 */

@Composable
internal fun LibraryHeader(
    library: LibraryUiState,
    granted: Boolean,
    /** 打开左侧抽屉（v1.1.3 起取代底部五视图导航，见 `LibraryDrawer.kt`） */
    onOpenDrawer: () -> Unit,
    onQuery: (String) -> Unit,
    onSort: (SortOrder) -> Unit,
    /** 切换当前排序项的升 / 降序（v1.3.76） */
    onToggleSortDirection: () -> Unit = {},
    onFormatFilter: (LibraryFormatFilter) -> Unit,
    onRequestPermission: () -> Unit,
    onImportFolder: () -> Unit,
    onRescan: () -> Unit,
    onRefreshLyrics: () -> Unit,
    /** 为缺少歌词的本地扫描歌曲在线匹配并下载同名 `.lrc` */
    onDownloadLyrics: () -> Unit = {},
    onDeepScan: () -> Unit,
    /** 切换浏览视图（歌曲 / 专辑 / 歌手 / 流派 / 年份 / 文件夹） */
    onSelectView: (LibraryView) -> Unit,
    onSubmitSearch: (String) -> Unit,
    onClearSearchHistory: () -> Unit,
    onOpenScanScope: () -> Unit,
    onFullScan: () -> Unit,
    onOpenReport: () -> Unit,
) {
    var sortMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    // 搜索态 / 草稿跨配置变更保留：收起键盘触发重组或旋屏时，输入到一半的关键词不再丢
    var searchMode by rememberSaveable { mutableStateOf(false) }
    // v1.3.76：搜索框是「草稿态」，输入的字不即时过滤；点搜索 / 回车提交后，关键词
    // 作为结果筛选面板上的 chip 生效（library.query），输入框随即清空。这样搜索词不再
    // 一直占着输入框，结果页顶部能一眼看到「当前筛的是什么」并可点掉。
    var searchDraft by rememberSaveable { mutableStateOf("") }
    var filterSheet by remember { mutableStateOf(false) }

    fun commitSearch(text: String) {
        val q = text.trim()
        if (q.isEmpty()) return
        onQuery(q)
        onSubmitSearch(q)
        searchDraft = ""
        searchMode = false
    }

    // ------------------------------------------------------ 搜索框语音听写（2026-10-27）
    //
    // 车机上打字成本高，竞品（汽水 / QQ 车机版）都有「说一句就出结果」。小迪语音直控
    // 要官方合作，进不去（见 docs/reference/竞品调研-车机音乐应用.md），这里做的是**可用的平替**：
    // 点麦克风 → 系统语音识别 → 结果直接落进搜索框并起播。
    // 本机没有识别服务时退回「聚焦输入框 + 弹键盘」，让用户用输入法自带的语音键 ——
    // 车机上装的讯飞输入法本身就有语音，这条路走得通，总比按钮点了没反应强。
    val keyboard = LocalSoftwareKeyboardController.current
    val searchFocus = remember { FocusRequester() }
    val voicePrompt = stringResource(R.string.lib_search_hint)
    val voiceFallback = stringResource(R.string.lib_voice_unavailable)
    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val text = result.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
        if (!text.isNullOrBlank()) commitSearch(text)
    }

    // v2 玻璃顶栏：规范要求「顶栏统一半透明 + 彩色描边」。此前这里是透明裸 Column，
    // 顶栏与列表之间没有任何视觉分界，页面整屏是平的。
    // 底边只画一条发丝线、不上投影 —— 投影会在列表滚动时显脏。
    val headerDark = isDarkScheme()
    val headerLineColor = glassBorderAdaptive(headerDark)
    // 手机把「本地音乐」收到菜单和右侧工具同一行。这一行已经有四个操作按钮，
    // 外边距收到跟顶栏一样的 4dp，标题才不会在 360dp 上被挤出省略号。
    // 平板有侧栏，标题仍放在按钮行下面，外边距保持 10dp。
    val pinTitle = !LocalUiFormFactor.current.hasSideNav
    Column(
        Modifier
            .fillMaxWidth()
            // 顶栏用 topBarGlassBg（低不透明度）而不是 glassBg（94%）：
            // 顶栏底下只有页面底色，没有内容穿过，用高不透明度会把风之渐变光晕整块盖掉，
            // 顶栏变成一块白板。浮层（抽屉 / 弹层 / 迷你条）才需要 glassBg 压得住。
            .background(topBarGlassBgAdaptive(headerDark))
            .drawBehind {
                val y = size.height - 0.5.dp.toPx()
                drawLine(
                    color = headerLineColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            .padding(horizontal = if (pinTitle) 4.dp else 10.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 汉堡按钮：抽屉的唯一入口，放在标题之前（效果图 ①C 的 `.tb-row` 顺序
            // = 汉堡 → 库标题 → 首数胶囊 → 弹性空隙 → 搜索 / 排序 / 更多）。
            // 它出现在**所有**曲库状态下（首次进入、扫描中、搜索态都渲染本组件），
            // 所以「扫描中也能拉开抽屉切视图」是天然成立的。
            IconButton(onClick = onOpenDrawer) {
                Icon(
                    imageVector = AppIcons.Menu,
                    contentDescription = stringResource(R.string.cd_open_drawer),
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
            if (pinTitle) {
                Box(Modifier.weight(1f)) {
                    PhonePinnedTitle(stringResource(R.string.lib_title_local_music))
                }
            } else {
                Spacer(Modifier.weight(1f))
            }

            IconButton(onClick = {
                searchMode = !searchMode
                // 收起搜索框时清掉未提交的草稿；已生效的搜索词（query）不受影响，
                // 仍以 chip 形式留在结果筛选面板上。
                if (!searchMode) searchDraft = ""
            }) {
                Icon(
                    imageVector = if (searchMode) Icons.Filled.Close else Icons.Filled.Search,
                    contentDescription = stringResource(
                        if (searchMode) R.string.cd_close_search else R.string.cd_search
                    ),
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }

            IconButton(onClick = { filterSheet = true }) {
                BadgedBox(
                    badge = {
                        if (library.formatFilter.isActive) {
                            Badge()
                        }
                    },
                ) {
                    Icon(
                        imageVector = AppIcons.Tune,
                        contentDescription = stringResource(R.string.cd_format_filter),
                        tint = if (library.formatFilter.isActive) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onBackground,
                    )
                }
            }

            Box {
                IconButton(onClick = { sortMenu = true }) {
                    Icon(
                        imageVector = AppIcons.Sort,
                        contentDescription = stringResource(R.string.cd_sort),
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
                // 排序菜单只列**当前视图**讲得通的项，且选中的排序只作用于当前视图
                // （v1.1.4 排序下沉：歌曲选按标题、专辑选按专辑名，互不影响）。
                // 文案也跟着视图变，如文件夹视图下 TITLE 显示成「按文件夹名」。
                AppMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    // v1.3.76：排序项之后紧跟一个「升 / 降序」切换项，当前实际方向直接写在
                    // 文案里（`naturalAscending xor sortReversed`），点一下即翻转。
                    // 歌单内顺序是用户亲手拖出来的，反转无意义（见 MusicRepository.sort），
                    // 此时不显示该项，避免出现「点了没反应」的按钮。
                    if (library.sortOrder != SortOrder.PLAYLIST_ORDER) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = stringResource(R.string.sort_toggle_direction) +
                                        " · " + library.sortOrder.directionLabel(library.sortReversed),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            },
                            onClick = { onToggleSortDirection(); sortMenu = false },
                        )
                    }
                    library.view.sortOptions.forEach { order ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = order.displayName(library.view),
                                    fontWeight = if (order == library.sortOrder) FontWeight.Bold
                                    else FontWeight.Normal,
                                    color = if (order == library.sortOrder) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface,
                                )
                            },
                            onClick = { onSort(order); sortMenu = false },
                        )
                    }
                }
            }

            Box {
                IconButton(onClick = { moreMenu = true }) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = stringResource(R.string.cd_more),
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
                // UI v2 阶段四：菜单抽成两端共用的 LibraryToolsMenu，手机与车机看到同一批动作。
                LibraryToolsMenu(
                    expanded = moreMenu,
                    onDismiss = { moreMenu = false },
                    library = library,
                    granted = granted,
                    actions = LibraryToolsActions(
                        onOpenScanScope = onOpenScanScope,
                        onRescan = onRescan,
                        onFullScan = onFullScan,
                        onImportFolder = onImportFolder,
                        onRequestPermission = onRequestPermission,
                        onRefreshLyrics = onRefreshLyrics,
                        onDownloadLyrics = onDownloadLyrics,
                        onDeepScan = onDeepScan,
                        onOpenReport = onOpenReport,
                    ),
                )
            }
        }

        val shownCount = applyLibraryFormatFilter(library.songs, library.formatFilter).size
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 10.dp, top = 2.dp, bottom = 4.dp),
        ) {
            if (!pinTitle) {
                Text(
                    text = stringResource(R.string.lib_title_local_music),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                )
                Spacer(Modifier.width(8.dp))
            }
            Spacer(Modifier.weight(1f))
            if (!library.scanning) {
                Text(
                    text = pluralStringResource(R.plurals.lib_stat_total, shownCount, shownCount),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }

        // v1.3.84：7 个浏览视图从标题旁的下拉改为标题下常驻 chips（1 次点击直达；窄屏横向滚动）。
        LibraryViewChips(selected = library.view, onSelect = onSelectView)

        if (searchMode) {
            OutlinedTextField(
                value = searchDraft,
                onValueChange = { searchDraft = it },
                placeholder = { Text(stringResource(R.string.lib_search_hint)) },
                singleLine = true,
                shape = MaterialTheme.shapes.small,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { commitSearch(searchDraft) }),
                trailingIcon = {
                    IconButton(onClick = {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(
                                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                            )
                            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                            putExtra(RecognizerIntent.EXTRA_PROMPT, voicePrompt)
                        }
                        // 没有识别服务时 launch 会同步抛 ActivityNotFoundException
                        // （不带 queries 声明的机型也可能解析不到），
                        // 兜底是「弹键盘 + 一句提示」，不是静默无反应。
                        val started = try {
                            voiceLauncher.launch(intent)
                            true
                        } catch (_: ActivityNotFoundException) {
                            false
                        }
                        if (!started) {
                            searchFocus.requestFocus()
                            keyboard?.show()
                            postNotice(voiceFallback)
                        }
                    }) {
                        Icon(
                            imageVector = AppIcons.Mic,
                            contentDescription = stringResource(R.string.cd_voice_search),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .focusRequester(searchFocus),
            )
            // 打开搜索即聚焦并弹键盘：此前只显示空输入框，用户还得再点一下才能打字
            LaunchedEffect(Unit) {
                runCatching { searchFocus.requestFocus() }
            }
            if (searchDraft.isBlank() && library.searchHistory.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                ) {
                    Text(
                        stringResource(R.string.lib_search_history),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                    ) {
                        library.searchHistory.forEach { h ->
                            AssistChip(
                                onClick = { commitSearch(h) },
                                label = { Text(h, fontSize = 12.sp) },
                            )
                        }
                    }
                    TextButton(onClick = onClearSearchHistory) {
                        Text(stringResource(R.string.common_clear), fontSize = 12.sp)
                    }
                }
            }
        }

        // stringResource / pluralStringResource 都是 @Composable，不能放进 buildString 的
        // 非组合 lambda 里，先在此处求值再拼接。
        val shownSongs = applyLibraryFormatFilter(library.songs, library.formatFilter)
        val totalText = pluralStringResource(
            R.plurals.lib_stat_total,
            shownSongs.size,
            shownSongs.size,
        )
        val shownLyrics = shownSongs.count { s -> s.lrcUri != null }
        val lyricsText = if (shownLyrics > 0) {
            pluralStringResource(R.plurals.lib_stat_lyrics, shownLyrics, shownLyrics)
        } else ""
        val skippedText = if (library.skippedUnsupported > 0) {
            pluralStringResource(
                R.plurals.lib_stat_skipped,
                library.skippedUnsupported,
                library.skippedUnsupported,
            )
        } else ""
        val viewPrefix = if (
            library.view != LibraryView.SONGS && library.view != LibraryView.PLAYLIST
        ) {
            stringResource(library.view.labelRes()) + " · "
        } else ""
        // 扫描中即使曲库非空也要在顶栏给出就地反馈：路由仍显示列表，
        // 但这一行切换成 statusText + 进度圈，用户不必等 Snackbar 才知按钮生效。
        val stat = if (library.scanning) {
            library.statusText.ifBlank { stringResource(R.string.lib_scanning) }
        } else {
            buildString {
                append(viewPrefix)
                append(totalText)
                if (lyricsText.isNotEmpty()) append(" · ").append(lyricsText)
                if (skippedText.isNotEmpty()) append(" · ").append(skippedText)
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        ) {
            ScanScopeChip(
                scope = library.scanScope,
                folderCount = library.folderCount,
                onClick = onOpenScanScope,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stat,
                style = MaterialTheme.typography.labelSmall,
                color = if (library.scanning) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (library.scanning) {
                AppProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(2.dp))
            } else {
                // 当前排序直接写在顶栏：排序按钮原先只有图标，用户看不出支持哪些排序。
                // 点这段文字与点排序图标等价，打开同一个当前视图的排序菜单。
                Text(
                    text = stringResource(
                        R.string.lib_sort_current_with_direction,
                        library.sortOrder.displayName(library.view),
                        library.sortOrder.directionLabel(library.sortReversed),
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    modifier = Modifier.clickable { sortMenu = true },
                )
                Spacer(Modifier.width(4.dp))
            }
            IconButton(
                onClick = onRescan,
                enabled = !library.scanning,
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = AppIcons.Reset,
                    contentDescription = stringResource(R.string.cd_refresh_library),
                    tint = if (library.scanning) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(19.dp),
                )
            }
        }

        if (library.formatFilter.isActive || library.query.isNotBlank()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(top = 6.dp),
            ) {
                // v1.3.76：提交的搜索词作为筛选 chip 显示在结果面板上，点它清除。
                // 搜索框已经清空，用户不会以为「搜索框里还留着词」；筛的是什么一眼可见。
                if (library.query.isNotBlank()) {
                    AssistChip(
                        onClick = { onQuery("") },
                        label = {
                            Text(
                                stringResource(R.string.lib_search_chip, library.query),
                                fontSize = 12.sp,
                            )
                        },
                    )
                }
                if (library.formatFilter.losslessOnly) {
                    AssistChip(
                        onClick = {
                            onFormatFilter(library.formatFilter.copy(losslessOnly = false))
                        },
                        label = { Text(stringResource(R.string.lib_format_filter_lossless), fontSize = 12.sp) },
                    )
                }
                library.formatFilter.extensions.sorted().forEach { ext ->
                    AssistChip(
                        onClick = {
                            onFormatFilter(
                                library.formatFilter.copy(
                                    extensions = library.formatFilter.extensions - ext,
                                ),
                            )
                        },
                        label = { Text(ext.uppercase(), fontSize = 12.sp) },
                    )
                }
                TextButton(onClick = { onFormatFilter(LibraryFormatFilter.NONE) }) {
                    Text(stringResource(R.string.lib_format_filter_clear), fontSize = 12.sp)
                }
            }
        }
    }

    if (filterSheet) {
        LibraryFormatFilterSheet(
            filter = library.formatFilter,
            onChange = onFormatFilter,
            onDismiss = { filterSheet = false },
        )
    }
}

// ================================================================ 视图 chips（v1.3.84）

/**
 * 本地曲库 7 个浏览视图的常驻横排标签。
 *
 * 取代旧版「标题旁 18dp 下拉 + AppMenu」（切换 2 次点击、入口隐藏）。
 * 每个 chip 的点击热区高 48dp（视觉胶囊 36dp），窄屏 / 大字体横向滚动；
 * 选中项变化时自动滚入可视区。仅 `LibraryHeader`（本地曲库页）使用，在线页不经过这里。
 */
@Composable
internal fun LibraryViewChips(
    selected: LibraryView,
    onSelect: (LibraryView) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(selected) {
        val idx = LibraryViews.indexOf(selected)
        if (idx >= 0) listState.animateScrollToItem(idx)
    }
    LazyRow(
        state = listState,
        modifier = modifier.fillMaxWidth().testTag("lib_view_chips"),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(LibraryViews, key = { it.name }) { view ->
            val on = view == selected
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("lib_view_chip_${view.name}")
                    .semantics {
                        role = Role.Tab
                        this.selected = on
                    }
                    .clickable { if (!on) onSelect(view) },
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (on) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = if (on) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.height(36.dp),
                ) {
                    Box(
                        Modifier.padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(view.labelRes()),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

// ================================================================ 首次进入：选择扫描范围

/**
 * 首次进入的空态。
 *
 * 应用**默认不扫描整个手机**，由用户明确选择：
 *  - 扫描全盘（读系统媒体库，可配合「所有文件访问权限」做深度扫描）
 *  - 指定目录（用系统文件选择器挑文件夹）
 */
@Composable
internal fun ScanSetupView(
    scanning: Boolean,
    statusText: String,
    onFullScan: () -> Unit,
    onPickFolder: () -> Unit,
    modifier: Modifier = Modifier,
    /** 车载模式：标题/说明升档，主/次按钮 76dp 高并限宽 420dp（不横跨整块车机屏） */
    carMode: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val buttonHeight = if (carMode) CAR_TOUCH_TARGET else 48.dp
    val buttonWidth = if (carMode) Modifier.widthIn(max = 420.dp) else Modifier
    val buttonTextStyle = if (carMode) MaterialTheme.typography.titleMedium else LocalTextStyle.current
    Column(
        modifier = modifier.padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = scheme.primaryContainer,
            modifier = Modifier.size(84.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = AppIcons.MusicNote,
                    contentDescription = null,
                    tint = scheme.onPrimaryContainer,
                    modifier = Modifier.size(38.dp),
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            stringResource(R.string.lib_setup_title),
            style = if (carMode) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.lib_setup_desc),
            style = if (carMode) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            lineHeight = if (carMode) 24.sp else 19.sp,
        )
        Spacer(Modifier.height(24.dp))

        Button(
            onClick = onFullScan,
            shape = MaterialTheme.shapes.large,
            modifier = buttonWidth.fillMaxWidth().height(buttonHeight),
        ) {
            Icon(AppIcons.Sort, contentDescription = null, modifier = Modifier.size(if (carMode) 22.dp else 18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.lib_scan_full), style = buttonTextStyle)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.lib_scan_full_desc),
            style = if (carMode) MaterialTheme.typography.bodySmall else MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            lineHeight = if (carMode) 20.sp else 16.sp,
        )

        Spacer(Modifier.height(16.dp))

        OutlinedButton(
            onClick = onPickFolder,
            shape = MaterialTheme.shapes.large,
            modifier = buttonWidth.fillMaxWidth().height(buttonHeight),
        ) {
            Icon(AppIcons.Folder, contentDescription = null, modifier = Modifier.size(if (carMode) 22.dp else 18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.lib_pick_folder), style = buttonTextStyle)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.lib_pick_folder_desc),
            style = if (carMode) MaterialTheme.typography.bodySmall else MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            lineHeight = if (carMode) 20.sp else 16.sp,
        )

        if (scanning) {
            // ifBlank 的 lambda 不是组合上下文，stringResource 必须先求值。
            val scanningLabel = stringResource(R.string.lib_scanning)
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppProgressIndicator(
                    modifier = Modifier.size(if (carMode) 20.dp else 15.dp),
                    strokeWidth = 2.dp,
                    color = scheme.primary,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    statusText.ifBlank { scanningLabel },
                    style = if (carMode) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ================================================================ 扫描中

@Composable
internal fun ScanningState(status: String) {
    Column(Modifier.fillMaxSize()) {
        // 同上：ifBlank 的 lambda 不是组合上下文。
        val scanningLabel = stringResource(R.string.lib_scanning_library)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            AppProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = status.ifBlank { scanningLabel },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LibrarySkeleton()
    }
}
