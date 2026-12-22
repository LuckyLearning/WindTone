package com.luckylearning.windtone.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.ui.AppIcons
import com.luckylearning.windtone.ui.theme.AppTypography
import com.luckylearning.windtone.ui.theme.AppVisual
import com.luckylearning.windtone.ui.theme.IconSize
import com.luckylearning.windtone.ui.theme.Spacing
import com.luckylearning.windtone.ui.theme.adaptiveDensity
import com.luckylearning.windtone.ui.theme.isDarkScheme

/**
 * 首页顶栏：菜单 / 听风 / 搜索。
 *
 * 沿用顶栏玻璃底色与描边，不放音源状态、版本号或扫描诊断入口。
 * 尺寸只取当前设备的 [adaptiveDensity]，手机与车机共用同一实现。
 */
@Composable
internal fun HomeTopBar(
    onOpenDrawer: () -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = adaptiveDensity()
    val dark = isDarkScheme()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = density.rowMin)
            .background(AppVisual.topBarGlassBg(dark))
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )
            .padding(horizontal = Spacing.s),
    ) {
        IconButton(onClick = onOpenDrawer) {
            Icon(
                imageVector = AppIcons.Menu,
                contentDescription = stringResource(R.string.home_cd_open_drawer),
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(IconSize.base),
            )
        }
        Box(Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.app_name),
                style = AppTypography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
            )
        }
        IconButton(onClick = onSearch) {
            Icon(
                imageVector = AppIcons.Search,
                contentDescription = stringResource(R.string.home_cd_search),
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(IconSize.base),
            )
        }
    }
}
