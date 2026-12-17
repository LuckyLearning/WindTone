package com.luckylearning.windtone.playback

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.luckylearning.windtone.data.aliyun.AliyunPlaybackWindow
import com.luckylearning.windtone.data.db.toSong
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.data.model.TrackFragment
import com.luckylearning.windtone.data.online.OnlineKeys
import com.luckylearning.windtone.data.online.OnlineUrlMemo
import com.luckylearning.windtone.data.online.ResolvedUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.luckylearning.windtone.R
import com.luckylearning.windtone.ui.AppStrings

/**
 * 车机 / 外部媒体浏览器（Android Auto、车机自带媒体面板）的**浏览树**。
 *
 * 背景：v1.1.8 之前服务是 `MediaSessionService`，只能把「当前播放项」推给系统，
 * 车机面板因此只有一个正在播放的卡片，**看不到任何可见歌单层级**
 * （这条一直写在《权限与更新》的「已知限制」里）。改用 `MediaLibraryService` 之后，
 * 需要由本文件回答三件事：
 *   ① 树的根是什么；② 某个节点的子节点是什么；③ 某个节点怎么变成可播放项。
 *
 * 设计取舍：
 *  - **纯查询、零缓存**：浏览是低频操作（用户掀开车机面板才触发），
 *    每次都直接读 Room。不引入跨域缓存，也就不会出现「车机看到的歌单和手机里不一致」。
 *  - **树形只做一层下钻**：根 → 歌单 → 歌曲。不做「专辑 / 歌手 / 文件夹」——
 *    车机面板的屏幕尺寸与操作方式决定了它只适合做「选一个歌单，从头放」，
 *    把五个视图原样搬上去只会让人在方向盘上翻不完。
 *  - **歌曲节点的 mediaId 就是音频 URI**，与播放页、队列、封面缓存用的是同一个 id
 *    （见 [Song.stableKey]），因此车机点一首歌与手机里点一首歌走的是同一条路。
 *  - **分类节点用 `wt:` 前缀**：音频 URI 一定是 `content://` / `file://` / 绝对路径，
 *    不会以 `wt:` 开头，于是「这是分类节点还是歌曲节点」只需看前缀，无需额外字段。
 */
object BrowseIds {

    /** 浏览树根（车机面板里的「听风」入口） */
    const val ROOT = "wt:browse"

    /** 「我的收藏」——与设置页 / 曲库里那张虚拟歌单同一个口径 */
    const val FAVORITES = "wt:vpl:fav"

    /** 「最近播放」——按 `song_state.lastPlayedAt` 倒序 */
    const val RECENT = "wt:vpl:recent"

    /** 「最常播放」——按 `song_state.playCount` 倒序 */
    const val MOST_PLAYED = "wt:vpl:most"

    /** 「最近添加」——按 `songs.dateAdded` 倒序 */
    const val RECENTLY_ADDED = "wt:vpl:added"

    private const val LIBRARY_PREFIX = "wt:"
    private const val PLAYLIST_PREFIX = "wt:pl:"

    /** 用户自建歌单的节点 id */
    fun playlist(id: Long): String = PLAYLIST_PREFIX + id

    /** 是否是本应用自定义的分类节点（false = 歌曲节点，mediaId 即音频 URI） */
    fun isLibraryId(mediaId: String?): Boolean =
        mediaId != null && mediaId.startsWith(LIBRARY_PREFIX)

    /** 用户歌单节点 → 歌单主键；不是歌单节点时返回 null */
    fun playlistIdOf(mediaId: String?): Long? = mediaId
        ?.takeIf { it.startsWith(PLAYLIST_PREFIX) }
        ?.removePrefix(PLAYLIST_PREFIX)
        ?.toLongOrNull()
}

/** 虚拟歌单（收藏 / 最近播放 / 最近添加 / 最常）在车机上最多列出多少首，与 App 内的口径一致 */
private const val VIRTUAL_LIMIT = 100

/**
 * 在 ExoPlayer 的应用线程上拍下「mediaId → 当前播放 URI」。
 *
 * [LibraryBrowser.resolve] 在 [kotlinx.coroutines.Dispatchers.IO] 上跑。
 * v1.3.64 在那条线程里直接读 `mediaItemCount` / `getMediaItemAt`，
 * Media3 1.4.1 的 `getCurrentTimeline()` 会验应用线程并抛
 * `IllegalStateException: Player is accessed on the wrong thread`。
 * 歌单从第二首起整次 `onSetMediaItems` 失败：界面已经按歌单元数据写上队列和时长，
 * 播放器没接到任何一项，进度停在 0（`--:--`），按钮停在播放三角；
 * 按下那一首的取链请求已经发出，所以网速在跑。
 *
 * 调用方必须在应用线程拍这张表，再把表传进 [LibraryBrowser.resolve]。
 */
internal fun playableUrisByMediaId(count: Int, itemAt: (Int) -> MediaItem): Map<String, String> {
    if (count <= 0) return emptyMap()
    return buildMap {
        for (index in 0 until count) {
            val item = itemAt(index)
            val uri = item.localConfiguration?.uri?.toString() ?: continue
            if (item.mediaId.isNotEmpty()) put(item.mediaId, uri)
        }
    }
}

/** 浏览树根节点：只可下钻，不可直接播放 */
internal fun browseRootItem(): MediaItem = MediaItem.Builder()
    .setMediaId(BrowseIds.ROOT)
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(AppStrings.s(R.string.vp_app_root).ifEmpty { "听风" })
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
            .build(),
    )
    .build()

/**
 * 歌单 / 分类节点：可下钻，也可**整单播放**。
 *
 * `isPlayable = true` 是关键——车机面板上的长按菜单里「播放」才有反应，
 * 具体的展开动作在 [PlaybackService] 的 `onSetMediaItems` 里完成。
 */
internal fun browseFolderItem(mediaId: String, title: String, songCount: Int): MediaItem =
    MediaItem.Builder()
        .setMediaId(mediaId)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setSubtitle(AppStrings.s(R.string.vp_song_count, songCount).ifEmpty { "$songCount 首" })
                .setIsBrowsable(true)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                .build(),
        )
        .build()

/**
 * 歌曲节点：直接可播。
 *
 * 复用 [PlaybackConnection.toMediaItem]（同一套 uri / mediaId / 标题），
 * 只补两件浏览场景才需要的东西：`mediaType` 与时长（车机列表要显示 03:42）。
 *
 * `@OptIn` 说明：`MediaMetadata.Builder.setDurationMs` 标着 Media3 的 `@UnstableApi`，
 * 而构建脚本里的 `-opt-in=...UnstableApi` 只对**编译器**生效、lint 不认
 * （`UnsafeOptInUsageError`）。处理方式与 `PlaybackService` / `PlayerHandle` 一致：
 * 用 `@androidx.annotation.OptIn` 显式标一次，而不是把 lint 关掉。
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun browseSongItem(song: Song): MediaItem {
    val base = PlaybackConnection.toMediaItem(song)
    val metadata = base.mediaMetadata.buildUpon()
        .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        .setDurationMs(song.durationMs.takeIf { it > 0 })
        .setIsBrowsable(false)
        .setIsPlayable(true)
        .build()
    return base.buildUpon().setMediaMetadata(metadata).build()
}

/**
 * 从 Room 读出浏览树。
 *
 * 只做查询，不做权限判断：能连上本服务的浏览器要么是系统车机面板，要么是本应用自己。
 */
internal class LibraryBrowser(
    private val store: LibraryBrowseStore,
    /**
     * 云盘曲目（mediaId 是稳定键 `aliyun:ay=盘/文件`）的取直链回调。
     * 由 [com.luckylearning.windtone.playback.PlaybackService] 注入；
     * null（纯测试构造）时云盘曲目一律回占位地址，由播放引擎的窗口补链。
     */
    private val cloudUrlResolver: (suspend (driveId: String, fileId: String) -> String?)? = null,
    /**
     * 在线音源曲目（mediaId 是稳定键 `lx:<源>:<id>`）的取直链回调。
     * 由 [com.luckylearning.windtone.playback.PlaybackService] 注入；
     * null（纯测试构造）时一律回占位地址，由播放引擎的窗口补链。
     *
     * 与 [cloudUrlResolver] 分开而不是合并成一个 `(String) -> String?`：
     * 云盘取链需要「盘 + 文件」两个 id，在线需要「源内原始信息」（走 OnlineTrackStore），
     * 合并只能靠字符串再解析一次，反而容易错。
     */
    private val onlineUrlResolver: (suspend (stableKey: String) -> ResolvedUrl?)? = null,
    /** 已离线保存的在线曲目：稳定键 → 本地 SAF 文档 URI */
    private val offlineLocalResolver: ((stableKey: String) -> String?)? = null,
    /**
     * 仅供同线程测试使用。生产路径不要传这个回调。
     *
     * v1.3.64 把「读 ExoPlayer 当前 URI」放进了本回调，而 [resolve] 跑在 IO 线程，
     * 歌单第二首就会因 wrong-thread 把整单 `setMediaItems` 打失败。
     * 生产在应用线程用 [playableUrisByMediaId] 拍快照，经 [resolve] 的 `currentUris` 传入。
     * 传入快照（包括空表）时本回调不会被调用。
     *
     * 快照 / 本回调都只服务 re-resolve（isStart=false）：锁屏歌词 / 封面 /
     * 内嵌图这类 metadata-only 的 `replaceMediaItem` 跨 Binder 后丢了 LocalConfiguration。
     * 若此刻把正在播的 https 换成 content://（播放中落盘）或 `*-pending://`（备忘录被清），
     * Media3 因 URI 变化重建 MediaSource、播放头归零。备忘录缺失时复用快照里的真实 URI；
     * 补链时当前项仍是 pending，不会命中 [reusableCurrentUri] 的 scheme 白名单。
     */
    private val currentUriOf: ((mediaId: String) -> String?)? = null,
) {

    /**
     * 某个节点的子节点。
     *
     * ⚠️ **`page` 是「页码」不是「条目偏移量」**——Media3 的 Javadoc 原文是
     * *"The page number to get the paginated result starting from 0"*，
     * 起点要自己乘 `pageSize`。按偏移量理解会让第二页之后全部错位（车机上千首的歌单才看得出来）。
     *
     * @param page     页码，从 0 开始
     * @param pageSize 每页条数；`Int.MAX_VALUE` 表示「不分页，一次给全」（应用内自己调用时用）
     */
    suspend fun childrenOf(parentId: String, page: Int, pageSize: Int): List<MediaItem> =
        withContext(Dispatchers.IO) {
            val nodes = when {
                parentId == BrowseIds.ROOT -> rootNodes()
                parentId == BrowseIds.FAVORITES ->
                    songNodes(store.favoriteIdsByRecent())
                parentId == BrowseIds.RECENT ->
                    songNodes(store.recentIds(VIRTUAL_LIMIT))
                parentId == BrowseIds.RECENTLY_ADDED ->
                    songNodes(store.recentlyAddedIds(VIRTUAL_LIMIT))
                parentId == BrowseIds.MOST_PLAYED ->
                    songNodes(store.mostPlayedIds(VIRTUAL_LIMIT))
                else -> BrowseIds.playlistIdOf(parentId)
                    ?.let { songNodes(playlistSongIds(it)) }
                    .orEmpty()
            }
            when {
                pageSize <= 0 -> emptyList()
                pageSize == Int.MAX_VALUE -> nodes
                else -> {
                    // 用 Long 乘法：page 由外部传入，直接乘会溢出成负数
                    val start = (page.coerceAtLeast(0).toLong() * pageSize)
                        .coerceAtMost(nodes.size.toLong())
                        .toInt()
                    nodes.drop(start).take(pageSize)
                }
            }
        }

    /** 单个节点的信息（车机问「这个 id 是什么」时用） */
    suspend fun itemOf(mediaId: String): MediaItem? = withContext(Dispatchers.IO) {
        when {
            mediaId == BrowseIds.ROOT -> browseRootItem()
            mediaId == BrowseIds.FAVORITES -> browseFolderItem(
                mediaId, AppStrings.s(R.string.vp_favorites).ifEmpty { "我的收藏" }, store.favoriteIdsByRecent().size,
            )
            mediaId == BrowseIds.RECENT -> browseFolderItem(
                mediaId, AppStrings.s(R.string.vp_recent).ifEmpty { "最近播放" }, store.recentIds(VIRTUAL_LIMIT).size,
            )
            mediaId == BrowseIds.RECENTLY_ADDED -> browseFolderItem(
                mediaId, AppStrings.s(R.string.vp_recently_added).ifEmpty { "最近添加" }, store.recentlyAddedIds(VIRTUAL_LIMIT).size,
            )
            mediaId == BrowseIds.MOST_PLAYED -> browseFolderItem(
                mediaId, AppStrings.s(R.string.vp_most_played).ifEmpty { "最常播放" }, store.mostPlayedIds(VIRTUAL_LIMIT).size,
            )
            else -> BrowseIds.playlistIdOf(mediaId)?.let { id ->
                store.playlist(id)?.let {
                    browseFolderItem(mediaId, it.name, store.playlistSongCount(id))
                }
            }
        }
    }

    /**
     * 把「点了一个分类节点」展开成可播放的歌曲列表。
     *
     * 返回空列表表示这个 id 认不出来（车机拿着上一次的树点了进来，
     * 而歌单已经被删了 —— 这是正常时序，调用方按「结果为空」处理即可）。
     */
    suspend fun playableItemsUnder(mediaId: String): List<MediaItem> =
        childrenOf(mediaId, 0, Int.MAX_VALUE).filter { it.mediaMetadata.isPlayable != false }

    /**
     * 把浏览器交回来的一组播放项变成真正能播的项。
     *
     * 三种输入：
     *  - **分类节点**（`wt:` 前缀）→ 展开成它下面的歌曲；
     *  - **云盘曲目**（稳定键 `aliyun:ay=…`）→ 重建云盘占位地址（见下）；
     *  - **歌曲节点** → 跨 Binder 时 `LocalConfiguration` 被丢掉，
     *    这里把 `mediaId` 重新写回 uri（歌曲节点的 mediaId 就是音频 URI）。
     *
     * 认不出 uri 形态的项**原样返回**，交给 Media3 去报错——
     * 这里不猜、也不伪造一个播放地址。
     */
    suspend fun resolve(
        items: List<MediaItem>,
        startIndex: Int? = null,
        currentUris: Map<String, String>? = null,
    ): List<MediaItem> = items
        .mapIndexed { index, item -> resolveOne(item, index == startIndex, currentUris) }
        .flatMap { it }

    /**
     * 单个播放项的解析。
     *
     * **云盘曲目为什么不能把 mediaId 写回 uri**（v1.1.71 的播放全挂就是这里）：
     * 本地歌的 mediaId 本来就是 `file://` / `content://` URI，写回去天经地义；
     * 云盘歌 1.1.69 起 mediaId 改成了稳定键 `aliyun:ay=盘/文件`——它的 scheme
     * `aliyun` 恰好长得像个协议名，被 [looksLikeUri] 误判后直接塞给播放器，
     * 一律 `MalformedURLException: unknown protocol: aliyun`。
     *
     * 正确做法：按键重建**云盘占位地址**（`aliyun-pending://track#ay=…`，
     * 与 [com.luckylearning.windtone.data.aliyun.AliyunDrive.pendingSong] 同一形态），
     * 直链交给播放引擎的滑动窗口补。唯一例外是本次要起播的那一项
     * （[isStart]）：给它现取一条真直链，让「按下播放」不用先吃一次
     * 占位错误再等窗口补链。
     */
    private suspend fun resolveOne(
        item: MediaItem,
        isStart: Boolean,
        currentUris: Map<String, String>? = null,
    ): List<MediaItem> {
        val mediaId = item.mediaId
        return when {
            BrowseIds.isLibraryId(mediaId) -> playableItemsUnder(mediaId)
            TrackFragment.cacheKeyOfMediaId(mediaId) -> {
                // mediaId 形如 `aliyun:ay=盘/文件`，parse 要的是 `ay=…` 片段，
                // 去掉的是 `aliyun:` 前缀（与其它调用点一致），不是 `ay=` 本身。
                val id = TrackFragment.parse(mediaId.removePrefix("aliyun:"))
                    ?: return listOf(item)
                val (driveId, fileId) = id
                val fragment = TrackFragment.of(driveId, fileId)
                // 优先用引擎刚取到的直链（窗口补链 / 401 重试后 replaceMediaItem 会
                // 再过一次 resolve，不查备忘录的话地址会被剥掉、补链白做）
                val memo = CloudUrlMemo.peek(mediaId)
                // re-resolve 保 URI：metadata-only 替换不该换掉正在播的地址（详见
                // [reusableCurrentUri]）。复用时整条 URI 原样用，不再过 fragment()
                // 重编码——那会把 `#ay=d1/f1` 变成 `#ay%3Dd1%2Ff1`，Media3 视作换源。
                val reused = reusableCurrentUri(mediaId, isStart, memo != null, currentUris)
                val uri = if (reused != null) {
                    reused
                } else {
                    val url = memo
                        ?: if (isStart) cloudUrlResolver?.invoke(driveId, fileId)?.also {
                            CloudUrlMemo.remember(
                                mediaId,
                                Uri.parse(it).buildUpon().fragment(fragment).build().toString(),
                            )
                        } else null
                    if (url != null) Uri.parse(url).buildUpon().fragment(fragment).build()
                    else AliyunPlaybackWindow.pendingUri(fragment)
                }
                listOf(item.buildUpon().setUri(uri).build())
            }
            // 在线音源曲目必须**先于** looksLikeUri 判断：稳定键 `lx:kw:228908` 里的
            // `lx` 恰好是一串「字母」，会被当成协议名直接塞给播放器，报
            // MalformedURLException: unknown protocol: lx —— 与 v1.1.71 云盘那次同因。
            OnlineKeys.isOnlineKey(mediaId) -> {
                // 离线已下载：只在起播 / 切歌（isStart）时优先本地文件，断网也能播。
                // 播放途中的 re-resolve 不走这里——正在播 https 时若突然换成 content://，
                // Media3 会当成换源重建、播放头归零（「卡一下从头」）。本地文件留到下次起播。
                val local = if (isStart) offlineLocalResolver?.invoke(mediaId) else null
                if (!local.isNullOrBlank()) {
                    val localUri = Uri.parse(local).buildUpon().fragment(mediaId).build()
                    return listOf(item.buildUpon().setUri(localUri).build())
                }
                val memo = OnlineUrlMemo.peek(mediaId)
                // re-resolve 保 URI（详见 [reusableCurrentUri]）：本地文件一律复用，
                // 远程直链仅备忘录缺失时复用；备忘录在就用它（401 刷新 / 补链的新链）。
                // 复用时整条 URI 原样用，不再过 fragment() 重编码——那会把
                // `#lx:kw:123` 变成 `#lx%3Akw%3A123`，Media3 视作换源、播放头归零。
                val reused = reusableCurrentUri(mediaId, isStart, memo != null, currentUris)
                val uri = if (reused != null) {
                    reused
                } else {
                    // 非复用的直链必须挂 #lx:源:id，否则 Song.stableKey 会退化成整条 URL，
                    // 补链后的 replace / 缓存键 / 车机 mediaId 三处一起对不上。
                    val url = memo?.url
                        ?: if (isStart) onlineUrlResolver?.invoke(mediaId)?.url else null
                    if (url != null) Uri.parse(url).buildUpon().fragment(mediaId).build()
                    else OnlineKeys.pendingUri(mediaId)
                }
                listOf(item.buildUpon().setUri(uri).build())
            }
            looksLikeUri(mediaId) -> listOf(item.buildUpon().setUri(mediaId).build())
            else -> listOf(item)
        }
    }

    // ---------------------------------------------------------------- 内部

    /**
     * re-resolve（[isStart]=false，即 replace / add）时可复用的「当前播放地址」。
     *
     * 锁屏歌词 / 封面 / 内嵌图的 metadata-only `replaceMediaItem` 跨 Binder 丢了
     * LocalConfiguration，服务端只能重算 URI。若重算结果与当前不同（落盘切到
     * content://、备忘录被清回退 pending），Media3 会重建 MediaSource、播放头归零
     * ——「卡一下然后从头开始」。据此按当前地址的 scheme 分流：
     *
     *  - **本地文件**（content / file）：一律复用当前。它不会再被刷新，且能覆盖
     *    「起播走本地、备忘录残留旧 https」时歌词替换又切回在线地址的边界；
     *  - **远程直链**（http / https）：仅当备忘录缺失时复用当前，避免备忘录被清
     *    （切源 / LRU / 401 forget）后回退 pending 导致归零；备忘录还在就交回它 ——
     *    401 刷新 / 补链必须先写备忘录再 replace，交回备忘录才能拿到新链；
     *  - **pending / 身份形态 / 起播项**：不复用，交回原逻辑（补链照常、起播现取）。
     *
     * @param memoPresent 当前是否已有可用的直链备忘录
     */
    private fun reusableCurrentUri(
        mediaId: String,
        isStart: Boolean,
        memoPresent: Boolean,
        currentUris: Map<String, String>?,
    ): Uri? {
        if (isStart) return null
        // v1.3.64 在这里直接 currentUriOf()。resolve 跑在 Dispatchers.IO，
        // 回调里的 ExoPlayer.getCurrentTimeline() 会验应用线程并抛错，
        // 歌单从第二首起整单 setMediaItems 失败。传入快照时绝不再调用回调。
        val raw = (if (currentUris != null) currentUris[mediaId] else currentUriOf?.invoke(mediaId))
            ?: return null
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (PendingUrls.isPending(scheme)) return null
        return when (scheme) {
            // 整条 URI 原样返回：调用方直接 setUri，绝不再过 fragment() 重编码。
            "content", "file" -> uri
            "http", "https" -> if (memoPresent) null else uri
            else -> null
        }
    }

    /**
     * 是不是一个可以当 uri 用的字符串。
     *
     * 只用于「要不要把 mediaId 写回 uri」这一个判断，故意写得保守：
     * 有 scheme（`content:` / `file:` / `http:`）或以 `/` 开头的绝对路径才算。
     */
    private fun looksLikeUri(value: String): Boolean =
        value.startsWith("/") || value.substringBefore(':', "").let {
            it.isNotEmpty() && it.all { c -> c.isLetter() || c.isDigit() || c in "+-." }
        }

    /**
     * 根节点的子节点：四个虚拟歌单在前，用户歌单按创建时间倒序在后。
     *
     * 虚拟歌单要多跑几条 COUNT 性质的查询来显示「N 首」。
     * 这是冷路径（掀开车机面板才发生一次），换来的是界面上不出现「我的收藏（？）」。
     */
    private suspend fun rootNodes(): List<MediaItem> {
        val linkCounts = store.playlistLinkCounts()
        val virtual = listOf(
            browseFolderItem(
                BrowseIds.FAVORITES, AppStrings.s(R.string.vp_favorites).ifEmpty { "我的收藏" }, store.favoriteIdsByRecent().size,
            ),
            browseFolderItem(
                BrowseIds.RECENT, AppStrings.s(R.string.vp_recent).ifEmpty { "最近播放" }, store.recentIds(VIRTUAL_LIMIT).size,
            ),
            browseFolderItem(
                BrowseIds.RECENTLY_ADDED, AppStrings.s(R.string.vp_recently_added).ifEmpty { "最近添加" }, store.recentlyAddedIds(VIRTUAL_LIMIT).size,
            ),
            browseFolderItem(
                BrowseIds.MOST_PLAYED, AppStrings.s(R.string.vp_most_played).ifEmpty { "最常播放" }, store.mostPlayedIds(VIRTUAL_LIMIT).size,
            ),
        )
        val user = store.allPlaylists().map { p ->
            browseFolderItem(BrowseIds.playlist(p.id), p.name, linkCounts[p.id] ?: 0)
        }
        return virtual + user
    }

    private suspend fun playlistSongIds(playlistId: Long): List<Long> =
        store.playlistSongIds(playlistId)

    /**
     * 主键 → 歌曲节点，**顺序沿用传入的 id 顺序**
     * （歌单顺序 / 最近播放倒序都是 id 列表本身携带的信息，不能被 Map 打乱）。
     */
    private suspend fun songNodes(ids: List<Long>): List<MediaItem> {
        if (ids.isEmpty()) return emptyList()
        val rows = store.songRowsByIds(ids).associateBy { it.id }
        val states = store.songStatesByIds(ids).associateBy { it.songId }
        return ids.mapNotNull { id -> rows[id]?.toSong(states[id]) }.map { browseSongItem(it) }
    }
}
