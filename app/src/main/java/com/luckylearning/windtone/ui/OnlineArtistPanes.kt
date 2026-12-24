package com.luckylearning.windtone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.online.OnlineArtists
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.ui.theme.Radius
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 歌手页的界面状态。放在 [OnlinePage] 顶层，进出详情不会把名单和滚动依据清掉。
 */
internal class ArtistUiState {
    var source by mutableStateOf(OnlineArtists.SOURCES.first())
    var region by mutableStateOf(OnlineArtists.defaultRegion(OnlineArtists.SOURCES.first()))
    var gender by mutableStateOf(
        OnlineArtists.defaultGender(OnlineArtists.SOURCES.first(), OnlineArtists.defaultRegion(OnlineArtists.SOURCES.first())),
    )
    var artists by mutableStateOf<List<OnlineArtists.Artist>>(emptyList())
    var page by mutableIntStateOf(1)
    var hasMore by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var loadingMore by mutableStateOf(false)
    var morePaused by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var loadedKey by mutableStateOf<String?>(null)
    var reloadTick by mutableIntStateOf(0)
    var query by mutableStateOf("")
    var submittedQuery by mutableStateOf("")
    var open by mutableStateOf<OnlineArtists.Artist?>(null)

    /** 搜索是全平台的：一旦提交关键词，音源/地区/性别都不参与 key，避免筛选变化重复触发。 */
    fun filterKey(): String =
        if (submittedQuery.isNotBlank()) "search|$submittedQuery" else "browse|$source|$region|$gender"

    fun selectSource(id: String) {
        if (source == id) return
        source = id
        val regions = OnlineArtists.regions(id)
        if (region !in regions) region = OnlineArtists.defaultRegion(id)
        val genders = OnlineArtists.genders(id, region)
        if (gender !in genders) gender = OnlineArtists.defaultGender(id, region)
        submittedQuery = ""
        query = ""
    }

    fun selectRegion(next: OnlineArtists.Region) {
        if (region == next) return
        region = next
        val genders = OnlineArtists.genders(source, next)
        if (gender !in genders) gender = OnlineArtists.defaultGender(source, next)
    }
}

/**
 * 歌手浏览。名单的取数在这里，详情的歌曲和专辑也在这里，播放仍交给外面的同一条链路。
 */
@Composable
internal fun ArtistSection(
    showDetail: Boolean,
    state: ArtistUiState,
    listState: LazyListState,
    sources: List<String>,
    sourceNames: Map<String, String>,
    onOpen: (OnlineArtists.Artist) -> Unit,
    favoriteKeys: Set<String>,
    onPlay: (List<OnlineTrack>, Int, String) -> Unit,
    onFavorite: (OnlineTrack) -> Unit,
    onPlayNext: (OnlineTrack) -> Unit,
    onAddToPlaylist: (OnlineTrack) -> Unit,
    onBatchFavorite: (List<OnlineTrack>) -> Unit,
    onBatchAdd: (List<OnlineTrack>) -> Unit,
    modifier: Modifier = Modifier,
    /** 下载：与歌单详情同一套管线，由 OnlinePage 提供，null 则不显示下载入口 */
    onBatchDownload: ((List<OnlineTrack>) -> Unit)? = null,
    onBatchRemoveOffline: ((List<OnlineTrack>) -> Unit)? = null,
    onDownloadAll: ((String, List<OnlineTrack>) -> Unit)? = null,
    offlineKeys: Set<String> = emptySet(),
    currentKey: String? = null,
    /** 顶栏「更多」菜单共享的工具状态 */
    toolState: OnlineListToolState? = null,
    /** 当前歌手所属平台可用的音源（首项由「自动（按顺序）」表达） */
    sourceOptions: List<Pair<String, String>> = emptyList(),
    selectedSourceOwner: String? = null,
    onChooseSource: ((String?) -> Unit)? = null,
    gateway: ArtistGateway = ArtistGateway(),
) {
    LaunchedEffect(state.source, state.region, state.gender, state.submittedQuery, state.reloadTick) {
        val searching = state.submittedQuery.isNotBlank()
        // 咪咕没有地区/性别目录：不搜索时只给「点搜索图标输入名字」提示，不空跑接口。
        if (!searching && !OnlineArtists.supportsBrowse(state.source)) {
            state.artists = emptyList()
            state.loading = false
            state.error = null
            state.loadedKey = state.filterKey()
            return@LaunchedEffect
        }
        val key = state.filterKey()
        if (key == state.loadedKey && state.error == null) return@LaunchedEffect
        state.artists = emptyList()
        state.loading = true
        state.error = null
        state.page = 1
        state.morePaused = false
        // 提交关键词 → 一次搜全部音源、不带任何筛选；否则按地区/性别翻当前音源热门名单。
        val page = withTimeoutOrNull(12_000L) {
            if (searching) {
                gateway.searchAll(state.submittedQuery)
            } else {
                gateway.artists(state.source, state.region, state.gender, 1)
            }
        }
        if (state.filterKey() != key) return@LaunchedEffect
        state.loading = false
        if (page == null) {
            state.artists = emptyList()
            state.hasMore = false
            state.error = "timeout"
        } else if (page.error != null) {
            state.artists = emptyList()
            state.hasMore = false
            state.error = page.error
        } else {
            state.artists = page.items
            state.hasMore = page.hasMore
            state.error = null
            state.loadedKey = key
        }
    }

    LxStackedDetail(
        showDetail = showDetail && state.open != null,
        modifier = modifier,
        list = {
            ArtistListPane(
                state = state,
                listState = listState,
                sources = sources,
                sourceNames = sourceNames,
                onOpen = onOpen,
                gateway = gateway,
            )
        },
        detail = {
            val artist = state.open
            if (artist != null) {
                ArtistDetailPane(
                    artist = artist,
                    favoriteKeys = favoriteKeys,
                    onPlay = onPlay,
                    onFavorite = onFavorite,
                    onPlayNext = onPlayNext,
                    onAddToPlaylist = onAddToPlaylist,
                    onBatchFavorite = onBatchFavorite,
                    onBatchAdd = onBatchAdd,
                    onBatchDownload = onBatchDownload,
                    onBatchRemoveOffline = onBatchRemoveOffline,
                    onDownloadAll = onDownloadAll,
                    offlineKeys = offlineKeys,
                    currentKey = currentKey,
                    toolState = toolState,
                    sourceOptions = sourceOptions,
                    selectedSourceOwner = selectedSourceOwner,
                    onChooseSource = onChooseSource,
                    gateway = gateway,
                )
            }
        },
    )
}

@Composable
private fun ArtistListPane(
    state: ArtistUiState,
    listState: LazyListState,
    sources: List<String>,
    sourceNames: Map<String, String>,
    onOpen: (OnlineArtists.Artist) -> Unit,
    gateway: ArtistGateway,
) {
    val regions = OnlineArtists.regions(state.source)
    val genders = OnlineArtists.genders(state.source, state.region)
    var loadingMore by remember { mutableStateOf(false) }
    // 搜索框默认收起成图标，点开才显示悬浮输入层；草稿与已提交分开，取消不留痕。
    var searchDialog by remember { mutableStateOf(false) }
    var searchDraft by remember { mutableStateOf("") }

    fun submitSearch() {
        val q = searchDraft.trim()
        state.submittedQuery = q
        state.loadedKey = null
        searchDialog = false
    }

    fun clearSearch() {
        state.submittedQuery = ""
        state.query = ""
        searchDraft = ""
        state.loadedKey = null
    }

    LaunchedEffect(listState, state.loadedKey) {
        snapshotFlow {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            val total = listState.layoutInfo.totalItemsCount
            last to total
        }.collect { (last, total) ->
            if (!state.hasMore || state.morePaused || state.loading || loadingMore) return@collect
            if (total > 0 && last >= total - 4) {
                loadingMore = true
                val key = state.filterKey()
                val next = state.page + 1
                // 全平台搜索一次性给全（hasMore=false），到这里只可能是 browse 翻页。
                val page = try {
                    withTimeoutOrNull(12_000L) {
                        gateway.artists(state.source, state.region, state.gender, next)
                    }
                } finally {
                    loadingMore = false
                }
                if (state.filterKey() != key) return@collect
                if (page == null || page.error != null) {
                    state.morePaused = true
                    return@collect
                }
                val seen = state.artists.map { it.key }.toSet()
                val fresh = page.items.filter { it.key !in seen }
                if (fresh.isEmpty()) {
                    state.hasMore = false
                } else {
                    state.artists = state.artists + fresh
                    state.page = next
                    state.hasMore = page.hasMore
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().testTag("artist-browse")) {
        // 搜索态一次查全部音源、不带任何筛选：音源 chip 也一起隐藏。
        if (state.submittedQuery.isBlank()) {
            LazyRow(
                state = rememberSmoothLazyListState(nestedPrefetchItemCount = 8),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().testTag("artist-sources"),
            ) {
                items(sources, key = { it }) { id ->
                    LxFilterChip(
                        selected = state.source == id,
                        onClick = { state.selectSource(id) },
                        label = {
                            Text(
                                sourceNames[id]?.removeSuffix("音乐") ?: id,
                                maxLines = 1,
                            )
                        },
                    )
                }
            }
        }
        if (regions.isNotEmpty() && state.submittedQuery.isBlank()) {
            LazyRow(
                state = rememberSmoothLazyListState(nestedPrefetchItemCount = 8),
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().testTag("artist-regions"),
            ) {
                items(regions, key = { it.name }) { region ->
                    LxFilterChip(
                        selected = state.region == region,
                        onClick = { state.selectRegion(region) },
                        label = { Text(stringResource(region.labelRes()), maxLines = 1) },
                    )
                }
            }
        }
        if (genders.isNotEmpty() && state.submittedQuery.isBlank()) {
            LazyRow(
                state = rememberSmoothLazyListState(nestedPrefetchItemCount = 8),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().testTag("artist-genders"),
            ) {
                items(genders, key = { it.name }) { gender ->
                    LxFilterChip(
                        selected = state.gender == gender,
                        onClick = { if (state.gender != gender) state.gender = gender },
                        label = { Text(stringResource(gender.labelRes()), maxLines = 1) },
                    )
                }
            }
        }
        // 搜索默认只露一个图标，点开才弹悬浮输入框（不占列表高度）。
        // 有关键词时显示当前词 + 清除按钮；点图标可改词。
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.submittedQuery.isBlank()) {
                Text(
                    stringResource(R.string.online_artist_hot),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                )
            } else {
                LxFilterChip(
                    selected = true,
                    onClick = { searchDialog = true },
                    label = { Text(state.submittedQuery, maxLines = 1) },
                    modifier = Modifier.weight(1f, fill = false),
                )
                TextButton(onClick = { clearSearch() }) {
                    Text(stringResource(R.string.cancel))
                }
            }
            IconButton(
                onClick = {
                    searchDraft = state.submittedQuery
                    searchDialog = true
                },
                modifier = Modifier.testTag("artist-search"),
            ) {
                Icon(
                    Icons.Filled.Search,
                    contentDescription = stringResource(R.string.online_artist_search_hint),
                )
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.loading && state.artists.isEmpty() -> LxListSkeleton(rows = 8)
                state.artists.isEmpty() && !OnlineArtists.supportsBrowse(state.source) &&
                    state.submittedQuery.isBlank() -> LxEmptyPane(
                    title = stringResource(R.string.online_artist_need_query),
                )
                state.artists.isEmpty() -> LxEmptyPane(
                    title = stringResource(
                        if (state.error != null) R.string.online_artist_load_failed
                        else if (state.submittedQuery.isNotBlank()) R.string.online_artist_search_empty
                        else R.string.online_artist_empty,
                    ),
                    action = if (state.error != null) {
                        {
                            Button(onClick = { state.reloadTick++ }) {
                                Text(stringResource(R.string.online_retry))
                            }
                        }
                    } else {
                        null
                    },
                )
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().testTag("artist-list"),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    items(state.artists, key = { it.key }, contentType = { "artist" }) { artist ->
                        ArtistRow(
                            artist,
                            sourceLabel = if (state.submittedQuery.isNotBlank()) {
                                sourceNames[artist.source]
                            } else {
                                null
                            },
                            onClick = { onOpen(artist) },
                        )
                    }
                    if (state.morePaused) {
                        item(key = "more-paused") {
                            TextButton(
                                onClick = { state.morePaused = false },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.online_retry))
                            }
                        }
                    }
                }
            }
        }
    }
    } // Box

    // 悬浮搜索输入层：不是模态 Dialog（那个在 Robolectric 下永远等不到 idle），
    // 而是在内容之上盖一层半透明 scrim + 顶部卡片，点遮罩即收起，默认只露搜索图标。
    BackHandler(enabled = searchDialog) { searchDialog = false }
    if (searchDialog) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { searchDialog = false },
                )
                .testTag("artist-search-overlay"),
            contentAlignment = Alignment.TopCenter,
        ) {
            LxCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
                contentPadding = PaddingValues(12.dp),
            ) {
                Text(
                    stringResource(R.string.online_artist_search_hint),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = searchDraft,
                    onValueChange = { searchDraft = it },
                    placeholder = { Text(stringResource(R.string.online_artist_search_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submitSearch() }),
                    modifier = Modifier.fillMaxWidth().testTag("artist-search-input"),
                )
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = { searchDialog = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                    TextButton(onClick = { submitSearch() }) {
                        Text(stringResource(R.string.online_search))
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistRow(
    artist: OnlineArtists.Artist,
    sourceLabel: String? = null,
    onClick: () -> Unit,
) {
    LxCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LxCover(
                url = artist.avatar.ifBlank { null },
                cacheKey = "artist:${artist.key}",
                name = artist.name,
                targetPx = 96,
                shape = CircleShape,
                initialSize = 18.sp,
                modifier = Modifier.size(44.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    artist.name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!sourceLabel.isNullOrBlank()) {
                    Text(
                        sourceLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (artist.songCount > 0) {
                    Text(
                        stringResource(R.string.online_sheet_song_count, artist.songCount),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtistDetailPane(
    artist: OnlineArtists.Artist,
    favoriteKeys: Set<String>,
    onPlay: (List<OnlineTrack>, Int, String) -> Unit,
    onFavorite: (OnlineTrack) -> Unit,
    onPlayNext: (OnlineTrack) -> Unit,
    onAddToPlaylist: (OnlineTrack) -> Unit,
    onBatchFavorite: (List<OnlineTrack>) -> Unit,
    onBatchAdd: (List<OnlineTrack>) -> Unit,
    onBatchDownload: ((List<OnlineTrack>) -> Unit)? = null,
    onBatchRemoveOffline: ((List<OnlineTrack>) -> Unit)? = null,
    /** 整单下载：把当前列表标题与曲目交给 OnlinePage；null 则不显示 */
    onDownloadAll: ((String, List<OnlineTrack>) -> Unit)? = null,
    offlineKeys: Set<String> = emptySet(),
    currentKey: String? = null,
    toolState: OnlineListToolState? = null,
    sourceOptions: List<Pair<String, String>> = emptyList(),
    selectedSourceOwner: String? = null,
    onChooseSource: ((String?) -> Unit)? = null,
    gateway: ArtistGateway,
) {
    val showAlbums = OnlineArtists.supportsAlbums(artist.source)
    var tab by remember(artist.key) { mutableStateOf(ArtistTab.SONGS) }
    var tracks by remember(artist.key) { mutableStateOf<List<OnlineTrack>>(emptyList()) }
    var trackPage by remember(artist.key) { mutableIntStateOf(1) }
    var trackHasMore by remember(artist.key) { mutableStateOf(false) }
    var trackLoading by remember(artist.key) { mutableStateOf(true) }
    var trackError by remember(artist.key) { mutableStateOf<String?>(null) }
    var trackMorePaused by remember(artist.key) { mutableStateOf(false) }
    var trackLoadingMore by remember(artist.key) { mutableStateOf(false) }
    var trackMoreTick by remember(artist.key) { mutableIntStateOf(0) }
    var trackGen by remember(artist.key) { mutableIntStateOf(0) }
    var albums by remember(artist.key) { mutableStateOf<List<OnlineArtists.Album>>(emptyList()) }
    var albumLoading by remember(artist.key) { mutableStateOf(false) }
    var albumError by remember(artist.key) { mutableStateOf<String?>(null) }
    var albumLoaded by remember(artist.key) { mutableStateOf(false) }
    var albumGen by remember(artist.key) { mutableIntStateOf(0) }
    var openAlbum by remember(artist.key) { mutableStateOf<OnlineArtists.Album?>(null) }
    var albumTracks by remember(artist.key) { mutableStateOf<List<OnlineTrack>>(emptyList()) }
    var albumTrackLoading by remember(artist.key) { mutableStateOf(false) }
    var albumTrackError by remember(artist.key) { mutableStateOf<String?>(null) }
    var albumTrackHasMore by remember(artist.key) { mutableStateOf(false) }
    var albumTrackPage by remember(artist.key) { mutableIntStateOf(1) }
    var albumMorePaused by remember(artist.key) { mutableStateOf(false) }
    var albumLoadingMore by remember(artist.key) { mutableStateOf(false) }
    var albumMoreTick by remember(artist.key) { mutableIntStateOf(0) }
    var albumSongGen by remember(artist.key) { mutableIntStateOf(0) }
    val songListState = rememberSmoothLazyListState()
    val albumSongState = rememberSmoothLazyListState()
    var songScrollGen by remember(artist.key) { mutableIntStateOf(0) }
    var songScrolledGen by remember(artist.key) { mutableIntStateOf(0) }

    LaunchedEffect(artist.key, trackGen) {
        trackLoading = true
        trackError = null
        // 首次进入详情页时网络常在切换窗口（Wi-Fi 重连 / DNS 重解析），单次请求
        // 偶发超时或连接失败；重试几乎必成。失败后自动再试一次，用户无感；
        // 两次都失败才落到错误态，保留手动「重试」。每次尝试都重新判定 artist，
        // 期间用户切走歌手时 artist.key 变化会取消本协程，不会把旧结果写进新列表。
        var page = withTimeoutOrNull(12_000L) { gateway.songs(artist.source, artist.id, 1) }
        if (page == null || page.error != null) {
            delay(300L)
            page = withTimeoutOrNull(12_000L) { gateway.songs(artist.source, artist.id, 1) }
        }
        trackLoading = false
        if (page == null || page.error != null) {
            tracks = emptyList()
            trackHasMore = false
            trackError = page?.error ?: "timeout"
        } else {
            tracks = page.tracks
            trackPage = 1
            trackHasMore = page.hasMore
            trackError = null
            songScrollGen++
        }
    }

    LaunchedEffect(tab, artist.key, albumGen) {
        if (tab != ArtistTab.ALBUMS || albumLoaded || !showAlbums) return@LaunchedEffect
        albumLoading = true
        albumError = null
        val page = withTimeoutOrNull(12_000L) { gateway.albums(artist.source, artist.id, 1) }
        albumLoading = false
        albumLoaded = page != null && page.error == null
        if (page == null || page.error != null) {
            albums = emptyList()
            albumError = page?.error ?: "timeout"
            albumLoaded = false
        } else {
            albums = page.items
            albumError = null
        }
    }

    LaunchedEffect(trackMoreTick) {
        if (trackMoreTick == 0) return@LaunchedEffect
        val next = trackPage + 1
        val page = withTimeoutOrNull(12_000L) { gateway.songs(artist.source, artist.id, next) }
        trackLoadingMore = false
        if (page == null || page.error != null) {
            trackMorePaused = true
            return@LaunchedEffect
        }
        val seen = tracks.map { it.stableKey }.toSet()
        val fresh = page.tracks.filter { it.stableKey !in seen }
        if (fresh.isEmpty()) {
            trackHasMore = false
        } else {
            tracks = tracks + fresh
            trackPage = next
            trackHasMore = page.hasMore
        }
    }

    LaunchedEffect(openAlbum?.id, albumSongGen) {
        val album = openAlbum ?: return@LaunchedEffect
        albumTrackLoading = true
        albumTrackError = null
        albumTracks = emptyList()
        // 与歌手歌曲同一口径：首次取数偶发失败自动重试一次，两次都失败才落错误态。
        var page = withTimeoutOrNull(12_000L) { gateway.albumSongs(album.source, album.id, 1) }
        if (page == null || page.error != null) {
            delay(300L)
            page = withTimeoutOrNull(12_000L) { gateway.albumSongs(album.source, album.id, 1) }
        }
        albumTrackLoading = false
        if (page == null || page.error != null) {
            albumTracks = emptyList()
            albumTrackHasMore = false
            albumTrackError = page?.error ?: "timeout"
        } else {
            albumTracks = page.tracks
            albumTrackPage = 1
            albumTrackHasMore = page.hasMore
            albumTrackError = null
        }
    }

    LaunchedEffect(albumMoreTick) {
        val album = openAlbum ?: return@LaunchedEffect
        if (albumMoreTick == 0) return@LaunchedEffect
        val next = albumTrackPage + 1
        val page = withTimeoutOrNull(12_000L) { gateway.albumSongs(album.source, album.id, next) }
        albumLoadingMore = false
        if (page == null || page.error != null) {
            albumMorePaused = true
            return@LaunchedEffect
        }
        val seen = albumTracks.map { it.stableKey }.toSet()
        val fresh = page.tracks.filter { it.stableKey !in seen }
        if (fresh.isEmpty()) {
            albumTrackHasMore = false
        } else {
            albumTracks = albumTracks + fresh
            albumTrackPage = next
            albumTrackHasMore = page.hasMore
        }
    }

    BackHandler(enabled = openAlbum != null) { openAlbum = null }

    Column(Modifier.fillMaxSize().testTag("artist-detail")) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LxCover(
                url = artist.avatar.ifBlank { null },
                cacheKey = "artist-head:${artist.key}",
                name = artist.name,
                targetPx = 160,
                shape = CircleShape,
                modifier = Modifier.size(56.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                artist.name,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (showAlbums && openAlbum == null) {
            Row(Modifier.padding(horizontal = 8.dp)) {
                TextButton(onClick = { tab = ArtistTab.SONGS }) {
                    Text(
                        stringResource(R.string.online_artist_songs),
                        color = if (tab == ArtistTab.SONGS) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { tab = ArtistTab.ALBUMS }) {
                    Text(
                        stringResource(R.string.online_artist_albums),
                        color = if (tab == ArtistTab.ALBUMS) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        when {
            openAlbum != null -> {
                val album = openAlbum!!
                OnlineTrackDetail(
                    tracks = albumTracks,
                    loading = albumTrackLoading,
                    error = if (albumTrackError != null) stringResource(R.string.online_artist_load_failed) else null,
                    loadingMore = albumLoadingMore,
                    hasMore = albumTrackHasMore,
                    morePaused = albumMorePaused,
                    listState = albumSongState,
                    scrollGen = 0,
                    scrolledGen = 0,
                    onScrolled = {},
                    onRetry = { albumSongGen++ },
                    onNearEnd = {
                        if (!albumTrackHasMore || albumMorePaused || albumTrackLoading || albumLoadingMore) return@OnlineTrackDetail
                        albumLoadingMore = true
                        albumMoreTick++
                    },
                    onResumeAuto = { albumMorePaused = false },
                    favoriteKeys = favoriteKeys,
                    onPlay = { visible, index -> onPlay(visible, index, album.name) },
                    onFavorite = onFavorite,
                    onPlayNext = onPlayNext,
                    onAddToPlaylist = onAddToPlaylist,
                    onBatchFavorite = onBatchFavorite,
                    onBatchAdd = onBatchAdd,
                    offlineKeys = offlineKeys,
                    currentKey = currentKey,
                    onBatchDownload = onBatchDownload,
                    onBatchRemoveOffline = onBatchRemoveOffline,
                    onDownloadAll = onDownloadAll?.let { cb -> { cb(album.name, albumTracks) } },
                    toolState = toolState,
                    header = {
                        Surface(
                            shape = RoundedCornerShape(Radius.l),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                Text(
                                    album.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.fillMaxWidth(),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    TextButton(
                                        onClick = { playVisible() },
                                        enabled = canPlay,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    ) {
                                        Text(stringResource(R.string.play_all), maxLines = 1, softWrap = false)
                                    }
                                    TextButton(
                                        onClick = { playShuffled() },
                                        enabled = canPlay,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    ) {
                                        Text(stringResource(R.string.online_detail_shuffle), maxLines = 1, softWrap = false)
                                    }
                                }
                                // 列表工具已收进顶栏「更多」菜单，卡片内不再留工具行。
                                if (onChooseSource != null || sourceOptions.isNotEmpty()) {
                                    Spacer(Modifier.height(8.dp))
                                    InlineSourcePicker(
                                        options = sourceOptions,
                                        selected = selectedSourceOwner,
                                        onChoose = { ownerId -> onChooseSource?.invoke(ownerId) },
                                    )
                                }
                            }
                        }
                    },
                    modifier = Modifier.weight(1f).testTag("artist-album-songs"),
                )
            }
            tab == ArtistTab.ALBUMS -> {
                when {
                    albumLoading && albums.isEmpty() -> LxListSkeleton(rows = 6, modifier = Modifier.weight(1f))
                    albums.isEmpty() -> LxEmptyPane(
                        title = stringResource(
                            if (albumError != null) R.string.online_artist_load_failed
                            else R.string.online_artist_albums_empty,
                        ),
                        modifier = Modifier.weight(1f),
                        action = if (albumError != null) {
                            {
                                Button(onClick = { albumGen++ }) {
                                    Text(stringResource(R.string.online_retry))
                                }
                            }
                        } else {
                            null
                        },
                    )
                    else -> LazyColumn(
                        state = rememberSmoothLazyListState(),
                        modifier = Modifier.weight(1f).testTag("artist-albums"),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        items(albums, key = { it.id }) { album ->
                            AlbumRow(album) { openAlbum = album }
                        }
                    }
                }
            }
            else -> OnlineTrackDetail(
                tracks = tracks,
                loading = trackLoading,
                error = if (trackError != null) stringResource(R.string.online_artist_load_failed) else null,
                loadingMore = trackLoadingMore,
                hasMore = trackHasMore,
                morePaused = trackMorePaused,
                listState = songListState,
                scrollGen = songScrollGen,
                scrolledGen = songScrolledGen,
                onScrolled = { songScrolledGen = it },
                onRetry = { trackGen++ },
                onNearEnd = {
                    if (!trackHasMore || trackMorePaused || trackLoading || trackLoadingMore) return@OnlineTrackDetail
                    trackLoadingMore = true
                    trackMoreTick++
                },
                onResumeAuto = { trackMorePaused = false },
                favoriteKeys = favoriteKeys,
                onPlay = { visible, index -> onPlay(visible, index, artist.name) },
                onFavorite = onFavorite,
                onPlayNext = onPlayNext,
                onAddToPlaylist = onAddToPlaylist,
                onBatchFavorite = onBatchFavorite,
                onBatchAdd = onBatchAdd,
                offlineKeys = offlineKeys,
                currentKey = currentKey,
                onBatchDownload = onBatchDownload,
                onBatchRemoveOffline = onBatchRemoveOffline,
                onDownloadAll = onDownloadAll?.let { cb -> { cb(artist.name, tracks) } },
                toolState = toolState,
                header = {
                    Surface(
                        shape = RoundedCornerShape(Radius.l),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Text(
                                stringResource(R.string.online_artist_songs),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                TextButton(
                                    onClick = { playVisible() },
                                    enabled = canPlay,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    Text(stringResource(R.string.play_all), maxLines = 1, softWrap = false)
                                }
                                TextButton(
                                    onClick = { playShuffled() },
                                    enabled = canPlay,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    Text(stringResource(R.string.online_detail_shuffle), maxLines = 1, softWrap = false)
                                }
                            }
                            // 列表工具已收进顶栏「更多」菜单，卡片内不再留工具行。
                            if (onChooseSource != null || sourceOptions.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                InlineSourcePicker(
                                    options = sourceOptions,
                                    selected = selectedSourceOwner,
                                    onChoose = { ownerId -> onChooseSource?.invoke(ownerId) },
                                )
                            }
                        }
                    }
                },
                modifier = Modifier.weight(1f).testTag("artist-songs"),
            )
        }
    }
}

private enum class ArtistTab { SONGS, ALBUMS }

@Composable
private fun AlbumRow(album: OnlineArtists.Album, onClick: () -> Unit) {
    LxCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LxCover(
                url = album.cover.ifBlank { null },
                cacheKey = "album:${album.source}:${album.id}",
                name = album.name,
                targetPx = 96,
                modifier = Modifier.size(48.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(album.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = listOf(album.date, album.artist).filter { it.isNotBlank() }.joinToString(" · ")
                if (sub.isNotBlank()) {
                    Text(
                        sub,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** 测试可替换取数。生产路径就是 [OnlineArtists]。 */
internal class ArtistGateway(
    val artists: suspend (String, OnlineArtists.Region, OnlineArtists.Gender, Int) -> OnlineArtists.ArtistPage =
        { source, region, gender, page -> OnlineArtists.artists(source, region, gender, page) },
    val search: suspend (String, String, Int) -> OnlineArtists.ArtistPage =
        { source, keyword, page -> OnlineArtists.search(source, keyword, page) },
    /** 全平台聚合搜索：并发查所有音源、合并去重，歌手页搜索框走这条。 */
    val searchAll: suspend (String) -> OnlineArtists.ArtistPage =
        { keyword -> OnlineArtists.searchAll(keyword) },
    val songs: suspend (String, String, Int) -> OnlineArtists.TrackPage =
        { source, id, page -> OnlineArtists.songs(source, id, page) },
    val albums: suspend (String, String, Int) -> OnlineArtists.AlbumPage =
        { source, id, page -> OnlineArtists.albums(source, id, page) },
    val albumSongs: suspend (String, String, Int) -> OnlineArtists.TrackPage =
        { source, id, page -> OnlineArtists.albumSongs(source, id, page) },
)
