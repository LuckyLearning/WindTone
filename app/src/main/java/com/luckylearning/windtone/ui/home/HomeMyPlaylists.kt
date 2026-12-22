package com.luckylearning.windtone.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.state.PlaylistInfo
import com.luckylearning.windtone.ui.PlaylistCoverArt
import com.luckylearning.windtone.ui.pressScale
import com.luckylearning.windtone.ui.theme.AppTypography
import com.luckylearning.windtone.ui.theme.Radius
import com.luckylearning.windtone.ui.theme.Spacing
import com.luckylearning.windtone.ui.theme.adaptiveDensity

/**
 * 我的歌单：最多展示 4 个真实列表（置顶优先，其余沿用曲库域排序）。
 *
 * 自建列表与平台收藏列表以 [PlaylistInfo.origin] 区分来源；点击直接进入现有
 * `PlaylistDetail`，首页不做增删改排序。
 */
@Composable
internal fun HomeMyPlaylists(
    playlists: List<PlaylistInfo>,
    onOpenPlaylist: (PlaylistInfo) -> Unit,
    onShowAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = adaptiveDensity()
    val scheme = MaterialTheme.colorScheme
    val cardWidth = density.coverLarge * 1.75f
    val shape = RoundedCornerShape(Radius.m)
    val localSource = stringResource(R.string.home_source_local)
    val onlineSource = stringResource(R.string.home_source_online)

    Column(modifier = modifier.fillMaxWidth()) {
        HomeSectionHeader(
            title = stringResource(R.string.home_section_my_playlists),
            allLabel = stringResource(R.string.home_action_all),
            onAll = onShowAll,
        )
        LazyRow(
            contentPadding = PaddingValues(
                start = density.horizontalPadding,
                end = density.horizontalPadding,
                bottom = Spacing.s,
            ),
            horizontalArrangement = Arrangement.spacedBy(Spacing.m),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = density.coverLarge + Spacing.xxxl + Spacing.l),
        ) {
            items(items = playlists, key = { it.id }) { playlist ->
                Column(
                    modifier = Modifier
                        .width(cardWidth)
                        .background(scheme.surfaceContainerLow, shape)
                        .border(1.dp, scheme.outlineVariant, shape)
                        .pressScale()
                        .clickable(role = Role.Button, onClick = { onOpenPlaylist(playlist) })
                        .padding(Spacing.s),
                ) {
                    PlaylistCoverArt(
                        songs = playlist.coverSongs,
                        size = cardWidth - Spacing.s * 2,
                        cornerRadius = Radius.s,
                    )
                    Spacer(Modifier.height(Spacing.s))
                    Text(
                        text = playlist.name,
                        style = AppTypography.bodyMedium,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val source = if (playlist.origin.isNullOrBlank()) localSource else onlineSource
                    Text(
                        text = "$source · ${playlist.songCount}",
                        style = AppTypography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
