package com.luckylearning.windtone.ui
import com.luckylearning.windtone.ui.theme.glassBgAdaptive

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.online.OnlineComments
import com.luckylearning.windtone.data.online.OnlineCover
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.runCatchingCancellable
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.isDarkScheme
import com.luckylearning.windtone.ui.theme.windShadow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 歌曲评论区——照洛雪 `src/screens/Comment` 移植的只读评论页。
 *
 * ## 交互对齐洛雪
 *  - 「热门 / 最新」双 tab，tab 上带总数；左右滑由上层 HorizontalPager 负责（这里只做 tab 行）
 *  - 每页 15 条，滚到底加载更多；是否到底见 [resolveCommentMaxPage]（total 缺失时按实际条数判）
 *  - 长评论超 160 字符折叠，点「展开」看全文
 *  - 评论图片先画占位框、点击后才加载（洛雪 v1.2.0 为省流量做的决策）
 *  - 回复楼以缩进卡片内嵌
 *  - 只读：不点赞、不发表（与洛雪一致）
 *
 * ## 切歌
 * [trackKey] 变化时整组状态复位：页码、列表、错误、游标。否则会出现「A 歌的评论混进 B 歌」。
 */
@Composable
internal fun CommentSheet(
    track: OnlineTrack?,
    carMode: Boolean = false,
    onClose: () -> Unit,
) {
    val dark = isDarkScheme()
    // stringResource 只能在组合期调用：下面协程 / 回调里统一用这里解析好的 String
    val textUnsupported = stringResource(R.string.comment_unsupported)
    val textFailed = stringResource(R.string.comment_failed)
    val textMoreFailed = stringResource(R.string.comment_more_failed)
    var tab by remember { mutableStateOf(OnlineComments.Kind.HOT) }
    var comments by remember { mutableStateOf<List<OnlineComments.Comment>>(emptyList()) }
    var total by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(1) }
    var maxPage by remember { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // 代际号：切歌 / 切 tab 后，旧请求的回包一律丢弃，否则会混进新列表
    var generation by remember { mutableIntStateOf(0) }
    val listState = rememberSmoothLazyListState()
    val scope = rememberCoroutineScope()
    val trackKey = track?.stableKey

    // 评论页盖在播放页之上：返回先关本页，不穿透到播放页 / 曲库。
    // 本页在 PlayerScreen 组合树的末尾，注册晚于播放页的 BackHandler，后注册者优先。
    BackHandler(onBack = onClose)

    suspend fun loadFirst(current: OnlineTrack, gen: Int) {
        val result = runCatchingCancellable { OnlineComments.load(current, tab, 1, PAGE_SIZE) }
        if (gen != generation) return
        result.onSuccess { p ->
            if (p != null) {
                comments = p.comments.distinctBy { it.id }
                total = p.total
                maxPage = resolveCommentMaxPage(
                    page = 1,
                    pageSize = PAGE_SIZE,
                    total = p.total,
                    apiMaxPage = p.maxPage,
                    freshCount = comments.size,
                    returnedCount = p.comments.size,
                )
                error = null
            } else error = textUnsupported
        }.onFailure { error = it.message ?: textFailed }
        loading = false
    }

    // 切歌 / 切 tab：全部复位，重新取第 1 页
    LaunchedEffect(trackKey, tab) {
        val gen = ++generation
        OnlineComments.resetCursor(trackKey)
        comments = emptyList()
        total = 0
        page = 1
        maxPage = 1
        error = null
        loading = true
        val current = track ?: run { loading = false; return@LaunchedEffect }
        loadFirst(current, gen)
        // 回到顶部只能放在数据到位之后：首屏 loading 时评论列表还没进组合，
        // `scrollToItem` 会挂起等一次永远不会发生的首帧布局，协程就停在上面 ——
        // `loadFirst` 跑不到，loading 永远是 true（v1.3.29「评论一直转圈」的真因）。
        if (comments.isNotEmpty()) listState.scrollToItem(0)
    }

    fun loadMore() {
        val current = track ?: return
        if (loading || page >= maxPage) return
        val gen = generation
        scope.launch {
            loading = true
            val next = page + 1
            val result = runCatchingCancellable { OnlineComments.load(current, tab, next, PAGE_SIZE) }
            if (gen != generation) return@launch
            result.onSuccess { p ->
                if (p != null) {
                    // 按 id 去重（洛雪 filterList）：翻页接口偶发返回重复项。
                    // 只用**新增**条数判断是否到底 —— 上游 total 有时缺失/偏小，
                    // 单看 page>=maxPage 会在 15 条处停住（用户反馈「划不动」）。
                    val known = comments.mapTo(HashSet(comments.size)) { it.id }
                    val fresh = p.comments.filter { it.id !in known }
                    comments = comments + fresh
                    page = next
                    total = p.total
                    maxPage = resolveCommentMaxPage(
                        page = next,
                        pageSize = PAGE_SIZE,
                        total = p.total,
                        apiMaxPage = p.maxPage,
                        freshCount = fresh.size,
                        returnedCount = p.comments.size,
                    )
                    error = null
                }
            }.onFailure { error = it.message ?: textMoreFailed }
            loading = false
        }
    }

    // 滚到底自动加载下一页（洛雪 FlatList onEndReached）。
    // 必须用 derivedStateOf + snapshot 观察滚动位置：原来把 `listState.layoutInfo`
    // 直接读在 LaunchedEffect 里，而 effect 的 key 只有「条数 / loading / maxPage」，
    // 用户滚动不会触发重组，于是第一屏之后就再也不请求下一页（划到底停住）。
    val reachedEnd by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            last >= 0 && last >= info.totalItemsCount - 3
        }
    }
    LaunchedEffect(reachedEnd, loading, page, maxPage, trackKey, tab, comments.size) {
        if (!reachedEnd) return@LaunchedEffect
        loadMore()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(glassBgAdaptive(dark)),
    ) {
        Column(Modifier.fillMaxSize()) {
            // 顶栏：返回 + 标题 + 总数 + 切歌提示
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.comment_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    track?.let {
                        Text(
                            text = it.title,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // 双 tab（洛雪：热门 / 最新）。总数只显示在当前 tab 上：
            // total 是「当前 tab 的」，挂在另一个 tab 上会显示成对方的数。
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                CommentTab(
                    label = stringResource(
                        R.string.comment_tab_hot,
                        if (tab == OnlineComments.Kind.HOT && total > 0) "($total)" else "",
                    ),
                    selected = tab == OnlineComments.Kind.HOT,
                    carMode = carMode,
                    onClick = { if (tab != OnlineComments.Kind.HOT) tab = OnlineComments.Kind.HOT },
                    modifier = Modifier.weight(1f),
                )
                CommentTab(
                    label = stringResource(
                        R.string.comment_tab_new,
                        if (tab == OnlineComments.Kind.NEW && total > 0) "($total)" else "",
                    ),
                    selected = tab == OnlineComments.Kind.NEW,
                    carMode = carMode,
                    onClick = { if (tab != OnlineComments.Kind.NEW) tab = OnlineComments.Kind.NEW },
                    modifier = Modifier.weight(1f),
                )
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    track == null -> CommentPlaceholder(stringResource(R.string.comment_no_song))
                    loading && comments.isEmpty() -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    error != null && comments.isEmpty() -> {
                        val message = error ?: textFailed
                        CommentPlaceholder(message) {
                            TextButton(onClick = {
                                val t = track ?: return@TextButton
                                val gen = generation
                                scope.launch {
                                    error = null
                                    loading = true
                                    loadFirst(t, gen)
                                }
                            }) { Text(stringResource(R.string.retry)) }
                        }
                    }
                    comments.isEmpty() -> CommentPlaceholder(stringResource(R.string.comment_empty))
                    else -> LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(comments, key = { it.id }, contentType = { "comment" }) { comment ->
                            CommentItem(comment = comment, carMode = carMode)
                        }
                        item {
                            Box(Modifier.fillMaxWidth().padding(10.dp), Alignment.Center) {
                                when {
                                    loading -> CircularProgressIndicator(Modifier.size(20.dp))
                                    page >= maxPage -> Text(
                                        stringResource(R.string.comment_end),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    error != null -> TextButton(onClick = { error = null; loadMore() }) {
                                        Text(stringResource(R.string.retry))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentTab(
    label: String,
    selected: Boolean,
    carMode: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .height(if (carMode) 52.dp else 40.dp)
            .clip(shape)
            .pressScale()
            .clickable(onClick = onClick)
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerLow,
                shape,
            )
            .padding(horizontal = 8.dp),
        Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CommentPlaceholder(text: String, action: (@Composable () -> Unit)? = null) {
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        action?.invoke()
    }
}

/** 单条评论：头像 / 用户名 / 时间 / IP 属地 / 点赞数 / 正文 / 图片 / 回复楼 */
@Composable
private fun CommentItem(comment: OnlineComments.Comment, carMode: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    val needFold = comment.text.length > TEXT_LIMIT
    val shown = if (needFold && !expanded) comment.text.take(TEXT_LIMIT) + "…" else comment.text
    val avatarSize = if (carMode) 44.dp else 36.dp

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .windShadow(level = 1, shape = RoundedCornerShape(12.dp))
            .padding(if (carMode) 14.dp else 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CommentAvatar(comment.avatar, avatarSize)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(comment.userName, style = MaterialTheme.typography.labelLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                val meta = listOfNotNull(comment.timeStr, comment.location).joinToString(" · ")
                if (meta.isNotBlank()) Text(
                    meta, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            comment.likedCount?.let { n ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = AppIcons.ThumbUp,
                        contentDescription = null,
                        Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(n.toString(), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            shown,
            style = MaterialTheme.typography.bodyMedium,
            lineHeight = MaterialTheme.typography.bodyMedium.lineHeight,
        )
        if (needFold) {
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.height(30.dp)) {
                Text(if (expanded) stringResource(R.string.comment_fold) else stringResource(R.string.comment_expand))
            }
        }
        if (comment.images.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                comment.images.take(3).forEach { url -> CommentImage(url = url, carMode = carMode) }
            }
        }
        comment.reply.forEach { reply ->
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(8.dp),
            ) {
                Text(
                    reply.userName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(3.dp))
                Text(reply.text, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun CommentAvatar(url: String?, size: androidx.compose.ui.unit.Dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
        Alignment.Center,
    ) {
        if (url.isNullOrBlank()) {
            Text(
                stringResource(R.string.comment_avatar_fallback),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            CommentRemoteImage(url = url, side = size, contentScale = ContentScale.Crop)
        }
    }
}

/**
 * 评论图片：洛雪 v1.2.0 起「不直接加载，点图片区域后才加载真图」——
 * 评论区图片体积大，车机流量与内存都吃紧。这里保持一致。
 */
@Composable
private fun CommentImage(url: String, carMode: Boolean) {
    var show by remember { mutableStateOf(false) }
    val side = if (carMode) 96.dp else 72.dp
    Box(
        Modifier
            .size(side)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .pressScale()
            .clickable { show = true },
        Alignment.Center,
    ) {
        if (show) {
            CommentRemoteImage(url = url, side = side, contentScale = ContentScale.Crop)
        } else {
            Text(
                stringResource(R.string.comment_show_image),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 远程小图：项目没有 coil，复用 [OnlineCover.thumbUrl] 的下载 → 按显示物理像素采样 → LRU 链路。
 * 解码尺寸必须等于显示物理像素（项目红线），这里按 LocalDensity 把 dp 换成 px。
 */
@Composable
private fun CommentRemoteImage(
    url: String,
    side: androidx.compose.ui.unit.Dp,
    contentScale: ContentScale,
) {
    val density = LocalDensity.current
    val targetPx = remember(density, side) {
        with(density) { side.toPx().roundToInt().coerceAtLeast(1) }
    }
    var bitmap by remember(url, targetPx) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(url, targetPx) {
        bitmap = OnlineCover.thumbUrl(url, targetPx)
    }
    bitmap?.let { bmp ->
        Image(
            bitmap = remember(bmp) { bmp.asImageBitmap() },
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = contentScale,
        )
    }
}

private const val TEXT_LIMIT = 160
private const val PAGE_SIZE = 15
