package com.luckylearning.windtone.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.DislikeIdentity
import com.luckylearning.windtone.data.db.DislikedSongEntity
import com.luckylearning.windtone.ui.theme.Spacing
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 「不喜欢的歌曲」管理列表（只读 + 恢复）。
 *
 * 产品硬约束：这里**只允许取消不喜欢或取消不喜欢并播放**，不提供任何新增标记入口，
 * 也不提供批量操作。列表记录来自数据库分页查询（按标记时间倒序），不加载整个曲库。
 */
@Composable
internal fun DislikedSongsPane(
    rows: List<DislikedSongEntity>,
    loading: Boolean,
    hasMore: Boolean,
    loadingMore: Boolean,
    onUnmark: (DislikedSongEntity) -> Unit,
    onRestoreAndPlay: (DislikedSongEntity) -> Unit,
    onLoadMore: () -> Unit,
) {
    when {
        loading && rows.isEmpty() -> LxListSkeleton(rows = 8)
        rows.isEmpty() -> LxEmptyPane(
            title = stringResource(R.string.dislike_list_empty_title),
            hint = stringResource(R.string.dislike_list_empty_body),
        )
        else -> LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        ) {
            items(rows, key = { it.normalizedTitle + "\u0000" + it.normalizedArtist }) { row ->
                DislikedSongRow(
                    row = row,
                    onUnmark = { onUnmark(row) },
                    onRestoreAndPlay = { onRestoreAndPlay(row) },
                )
            }
            if (hasMore) {
                item(key = "load-more") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        TextButton(onClick = onLoadMore, enabled = !loadingMore) {
                            Text(
                                stringResource(
                                    if (loadingMore) R.string.lib_lists_loading_more
                                    else R.string.online_load_more,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DislikedSongRow(
    row: DislikedSongEntity,
    onUnmark: () -> Unit,
    onRestoreAndPlay: () -> Unit,
) {
    LxCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    row.displayTitle.ifBlank { row.normalizedTitle },
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    row.displayArtist.ifBlank { row.normalizedArtist },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (row.dislikedAt > 0L) {
                    Text(
                        stringResource(R.string.dislike_marked_at, formatDislikedAt(row.dislikedAt)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = onUnmark) { Text(stringResource(R.string.dislike_unmark)) }
            TextButton(onClick = onRestoreAndPlay) {
                Text(stringResource(R.string.dislike_restore_and_play))
            }
        }
    }
}

private fun formatDislikedAt(epochMs: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(epochMs))

/** 管理列表展示用：把数据库记录转换回统一身份（规范化字段已是唯一键）。 */
internal fun DislikedSongEntity.identity(): DislikeIdentity =
    DislikeIdentity(normalizedTitle, normalizedArtist)
