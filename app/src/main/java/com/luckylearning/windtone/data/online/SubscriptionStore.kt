package com.luckylearning.windtone.data.online

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.luckylearning.windtone.data.db.MusicDb
import com.luckylearning.windtone.data.db.SubscriptionEntity
import com.luckylearning.windtone.data.db.SubscriptionTrackEntity
import com.luckylearning.windtone.data.online.source.OnlineTrack
import com.luckylearning.windtone.data.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 仅用于整单下载 / 自动同步的轻量网络判断。 */
object NetworkPolicy {
    fun isWifiConnected(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }.getOrDefault(false)
}

/**
 * 平台歌单订阅：只保存元数据 + 轻量曲目快照，不向曲库/歌单写入任何曲目。
 * 与 [OnlineLists.saveSheet] 的“转存”相互独立。
 */
object SubscriptionStore {

    data class Preview(
        val key: String,
        val sheet: OnlineSonglists.Sheet,
        val incoming: List<OnlineTrack>,
        val added: List<OnlineTrack>,
        val removed: List<SubscriptionTrackEntity>,
        val error: String? = null,
        val partial: Boolean = false,
    )

    suspend fun list(context: Context): List<SubscriptionEntity> = withContext(Dispatchers.IO) {
        MusicDb.get(context).subscriptionDao().all()
    }

    suspend fun get(context: Context, key: String): SubscriptionEntity? = withContext(Dispatchers.IO) {
        MusicDb.get(context).subscriptionDao().byKey(key)
    }

    suspend fun isSubscribed(context: Context, key: String): Boolean = get(context, key) != null

    /** 订阅实体转成普通歌单模型，用于列表 / 详情展示。 */
    fun SubscriptionEntity.toSheet(): OnlineSonglists.Sheet = OnlineSonglists.Sheet(
        source = source,
        id = sheetId,
        name = name,
        cover = cover,
        author = author,
        playCount = playCount,
        total = total,
        desc = desc,
    )

    /**
     * 用本地订阅快照还原在线曲目（离线查看订阅歌单的兜底）。
     * 订阅 / 更新 / 打开详情时会把完整曲目写入 [OnlineTrackStore]，这里按稳定键取回 raw / 封面，
     * 可直接播放；旧订阅若缺少 raw 仍返回基础字段供展示。
     */
    suspend fun tracksAsOnline(context: Context, key: String): List<OnlineTrack> = withContext(Dispatchers.IO) {
        val rows = MusicDb.get(context).subscriptionDao().tracksOf(key)
        if (rows.isEmpty()) return@withContext emptyList()
        val store = OnlineTrackStore(context)
        rows.mapNotNull { row ->
            val parsed = OnlineKeys.parse(row.stableKey) ?: return@mapNotNull null
            val cached = runCatchingCancellable { store.get(row.stableKey) }.getOrNull()
            OnlineTrack(
                sourceId = parsed.sourceId,
                songId = parsed.songId,
                title = row.title,
                artist = row.artist,
                album = row.album,
                durationMs = row.durationMs,
                qualities = cached?.qualities.orEmpty(),
                raw = cached?.raw.orEmpty(),
                coverUrl = cached?.coverUrl,
                vip = cached?.vip ?: false,
            )
        }
    }

    /** 逐条检查全部订阅并返回预览（同时更新各条的新增 / 下架计数），不覆盖快照。 */
    suspend fun previewAll(
        context: Context,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
    ): List<Pair<SubscriptionEntity, Preview>> = withContext(Dispatchers.IO) {
        val all = MusicDb.get(context).subscriptionDao().all()
        all.mapIndexed { index, sub ->
            val preview = preview(context, sub.toSheet())
            onProgress?.invoke(index + 1, all.size)
            sub to preview
        }
    }

    suspend fun subscribe(
        context: Context,
        sheet: OnlineSonglists.Sheet,
        tracks: List<OnlineTrack>? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val dao = MusicDb.get(context).subscriptionDao()
            val old = dao.byKey(sheet.key)
            val now = System.currentTimeMillis()
            val rows = tracks?.mapIndexed { i, t ->
                SubscriptionTrackEntity(
                    subscriptionKey = sheet.key,
                    stableKey = t.stableKey,
                    title = t.title,
                    artist = t.artist,
                    album = t.album,
                    durationMs = t.durationMs,
                    position = i,
                )
            }
            val total = maxOf(sheet.total, tracks?.size ?: 0)
            dao.upsert(
                SubscriptionEntity(
                    key = sheet.key,
                    source = sheet.source,
                    sheetId = sheet.id,
                    name = sheet.name.ifBlank { old?.name.orEmpty() }.ifBlank { "在线歌单" }.take(80),
                    cover = sheet.cover.ifBlank { old?.cover.orEmpty() },
                    author = sheet.author.ifBlank { old?.author.orEmpty() },
                    playCount = sheet.playCount.ifBlank { old?.playCount.orEmpty() },
                    total = total,
                    desc = sheet.desc.ifBlank { old?.desc.orEmpty() },
                    addedAt = old?.addedAt ?: now,
                    lastSyncAt = if (rows != null) now else old?.lastSyncAt ?: 0L,
                    lastCheckedAt = old?.lastCheckedAt ?: 0L,
                    pinnedAt = old?.pinnedAt ?: 0L,
                    lastAdded = old?.lastAdded ?: 0,
                    lastRemoved = old?.lastRemoved ?: 0,
                    syncedOnce = rows != null || old?.syncedOnce == true,
                ),
            )
            if (rows != null) {
                dao.replaceTracks(sheet.key, rows)
                // 快照只存展示字段；取直链依赖完整 raw，订阅时一并归档，离线兜底也能直接播放。
                if (tracks.isNotEmpty()) {
                    runCatchingCancellable { OnlineTrackStore(context.applicationContext).putAll(tracks) }
                }
            }
            true
        }.getOrDefault(false)
    }

    suspend fun unsubscribe(context: Context, key: String): Boolean = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            MusicDb.get(context).subscriptionDao().delete(key)
            true
        }.getOrDefault(false)
    }

    suspend fun setPinned(context: Context, key: String, pinned: Boolean) {
        withContext(Dispatchers.IO) {
            MusicDb.get(context).subscriptionDao().setPinned(key, if (pinned) System.currentTimeMillis() else 0L)
        }
    }

    /** 拉取远端完整曲目并与快照比较，不修改快照；同时记录最近检查时间与增删数。 */
    suspend fun preview(context: Context, sheet: OnlineSonglists.Sheet): Preview = withContext(Dispatchers.IO) {
        val db = MusicDb.get(context)
        val sdao = db.subscriptionDao()
        val existing = sdao.byKey(sheet.key)
        val oldRows = sdao.tracksOf(sheet.key)
        val detail = OnlineSonglists.collect(sheet.source, sheet.id)
        if (detail.error != null && detail.tracks.isEmpty()) {
            return@withContext Preview(sheet.key, sheet, emptyList(), emptyList(), emptyList(), detail.error, detail.partial)
        }
        val merged = sheet.copy(
            name = detail.sheet?.name?.ifBlank { sheet.name } ?: sheet.name,
            cover = detail.sheet?.cover?.ifBlank { sheet.cover } ?: sheet.cover,
            author = detail.sheet?.author?.ifBlank { sheet.author } ?: sheet.author,
            playCount = detail.sheet?.playCount?.ifBlank { sheet.playCount } ?: sheet.playCount,
            total = maxOf(sheet.total, detail.sheet?.total ?: 0, detail.tracks.size),
            desc = detail.sheet?.desc?.ifBlank { sheet.desc } ?: sheet.desc,
        )
        val incomingKeys = merged.let { detail.tracks.mapTo(HashSet()) { t -> t.stableKey } }
        val oldKeys = oldRows.mapTo(HashSet()) { it.stableKey }
        val added = if (existing?.syncedOnce == true) {
            detail.tracks.filter { it.stableKey !in oldKeys }
        } else {
            emptyList()
        }
        val removed = if (existing?.syncedOnce == true) oldRows.filter { it.stableKey !in incomingKeys } else emptyList()
        runCatchingCancellable {
            sdao.updateMeta(
                merged.key, merged.name, merged.cover, merged.author, merged.playCount, merged.total, merged.desc,
            )
            sdao.markChecked(merged.key, System.currentTimeMillis(), added.size, removed.size)
        }
        Preview(merged.key, merged, detail.tracks, added, removed, null, detail.partial)
    }

    /**
     * 应用一次预览：把快照替换为远端最新列表，清除增删角标。
     * 若该歌单此前已「转存为本地列表」，一并按其增量更新：只删上次同步写入且平台已下架的曲目，
     * 用户后来自行加入的歌保持不变（由 [OnlineLists.saveSheet] 与 SheetSyncStore 保证）。
     */
    suspend fun applyPreview(context: Context, preview: Preview): Boolean = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val dao = MusicDb.get(context).subscriptionDao()
            val now = System.currentTimeMillis()
            val sheet = preview.sheet
            dao.updateMeta(sheet.key, sheet.name, sheet.cover, sheet.author, sheet.playCount, sheet.total, sheet.desc)
            dao.replaceTracks(
                sheet.key,
                preview.incoming.mapIndexed { i, t ->
                    SubscriptionTrackEntity(
                        subscriptionKey = sheet.key,
                        stableKey = t.stableKey,
                        title = t.title,
                        artist = t.artist,
                        album = t.album,
                        durationMs = t.durationMs,
                        position = i,
                    )
                },
            )
            dao.markApplied(sheet.key, now)
            if (preview.incoming.isNotEmpty()) {
                runCatchingCancellable { OnlineTrackStore(context.applicationContext).putAll(preview.incoming) }
            }
            if (preview.incoming.isNotEmpty() && OnlineLists.isSaved(context, sheet)) {
                OnlineLists.saveSheet(context, sheet, preview.incoming)
            }
            true
        }.getOrDefault(false)
    }

    /**
     * 刷新全部订阅（预览式检查）：只更新元数据、时间与增删数量，不覆盖快照。
     * 返回新增曲目总数。
     */
    suspend fun refreshAll(
        context: Context,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
    ): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val db = MusicDb.get(context)
        val dao = db.subscriptionDao()
        val all = dao.all()
        var addedTotal = 0
        var failed = 0
        all.forEachIndexed { index, sub ->
            val sheet = OnlineSonglists.Sheet(
                source = sub.source,
                id = sub.sheetId,
                name = sub.name,
                cover = sub.cover,
                author = sub.author,
                playCount = sub.playCount,
                total = sub.total,
                desc = sub.desc,
            )
            val preview = preview(context, sheet)
            if (preview.error != null && preview.incoming.isEmpty()) {
                failed++
            } else {
                addedTotal += preview.added.size
                if (!sub.syncedOnce) {
                    // 首次补建快照：直接记录当前远端列表，避免下一次把全部曲目算成“新增”
                    applyPreview(context, preview)
                }
            }
            onProgress?.invoke(index + 1, all.size)
        }
        addedTotal to failed
    }

    /**
     * 自动更新检查：仅在开启开关且 Wi-Fi 条件下，刷新超过 [maxAgeMs] 未检查的订阅。
     * 只做预览式检查，不自动覆盖快照，也不自动转存。
     */
    suspend fun refreshStaleIfAllowed(context: Context, enabled: Boolean, wifiOnly: Boolean, maxAgeMs: Long = 24 * 3600_000L) {
        if (!enabled) return
        if (wifiOnly && !NetworkPolicy.isWifiConnected(context)) return
        val now = System.currentTimeMillis()
        val stale = list(context).filter { now - it.lastCheckedAt > maxAgeMs }
        if (stale.isEmpty()) return
        withContext(Dispatchers.IO) {
            val db = MusicDb.get(context)
            val dao = db.subscriptionDao()
            for (sub in stale) {
                val sheet = OnlineSonglists.Sheet(
                    source = sub.source, id = sub.sheetId, name = sub.name, cover = sub.cover,
                    author = sub.author, playCount = sub.playCount, total = sub.total, desc = sub.desc,
                )
                val preview = preview(context, sheet)
                if (preview.error == null && !sub.syncedOnce) {
                    applyPreview(context, preview)
                }
                // 逐条提交后重新查询，防止并发取消
                if (dao.byKey(sub.key) == null) break
            }
        }
    }
}
