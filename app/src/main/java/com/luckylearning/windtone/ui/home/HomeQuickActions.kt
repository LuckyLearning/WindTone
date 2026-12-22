package com.luckylearning.windtone.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.ui.AppIcons
import com.luckylearning.windtone.ui.pressScale
import com.luckylearning.windtone.ui.theme.AppTypography
import com.luckylearning.windtone.ui.theme.IconSize
import com.luckylearning.windtone.ui.theme.Radius
import com.luckylearning.windtone.ui.theme.Spacing
import com.luckylearning.windtone.ui.theme.adaptiveDensity

/**
 * 四个固定常用入口：本地音乐 / 我喜欢 / 最近播放 / 我的列表。
 *
 * 手机与车机共用两行两列规则，只通过 [adaptiveDensity] 调整热区、间距与字号；
 * 入口上的数字只有在有稳定准确数据时才显示，这里刻意不显示以避免视觉拥挤。
 */
@Composable
internal fun HomeQuickActions(
    onLocal: () -> Unit,
    onFavorites: () -> Unit,
    onRecent: () -> Unit,
    onMyLists: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val items = listOf(
        QuickAction(
            label = stringResource(R.string.lib_title_local_music),
            icon = AppIcons.MusicNote,
            onClick = onLocal,
        ),
        QuickAction(
            label = stringResource(R.string.home_quick_favorites),
            icon = AppIcons.Favorite,
            onClick = onFavorites,
        ),
        QuickAction(
            label = stringResource(R.string.home_section_recent),
            icon = AppIcons.History,
            onClick = onRecent,
        ),
        QuickAction(
            label = stringResource(R.string.home_quick_my_lists),
            icon = AppIcons.QueueMusic,
            onClick = onMyLists,
        ),
    )
    Column(
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
        modifier = modifier.fillMaxWidth(),
    ) {
        items.chunked(2).forEach { row ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                modifier = Modifier.fillMaxWidth(),
            ) {
                row.forEach { item ->
                    HomeQuickActionItem(
                        item = item,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

private data class QuickAction(
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

@Composable
private fun HomeQuickActionItem(
    item: QuickAction,
    modifier: Modifier = Modifier,
) {
    val density = adaptiveDensity()
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(Radius.m)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .heightIn(min = density.touchMin)
            .background(scheme.surfaceContainerLow, shape)
            .border(1.dp, scheme.outlineVariant, shape)
            .pressScale()
            .clickable(role = Role.Button, onClick = item.onClick)
            .padding(horizontal = Spacing.m, vertical = Spacing.s),
    ) {
        Icon(
            imageVector = item.icon,
            contentDescription = null,
            tint = scheme.primary,
            modifier = Modifier.size(IconSize.m),
        )
        Spacer(Modifier.width(Spacing.s))
        Text(
            text = item.label,
            style = AppTypography.labelLarge,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
