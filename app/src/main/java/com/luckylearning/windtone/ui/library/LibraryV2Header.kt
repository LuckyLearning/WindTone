package com.luckylearning.windtone.ui.library
import com.luckylearning.windtone.ui.theme.LocalSmoothFlags

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.state.LibraryUiState
import com.luckylearning.windtone.state.LibraryView
import com.luckylearning.windtone.ui.AppIcons
import com.luckylearning.windtone.ui.LibraryToolsActions
import com.luckylearning.windtone.ui.LibraryToolsMenu
import com.luckylearning.windtone.ui.pressScale
import com.luckylearning.windtone.ui.theme.AccentPink
import com.luckylearning.windtone.ui.theme.Radius
import com.luckylearning.windtone.ui.theme.Spacing

/**
 * 曲库页 V2 固定头部（对应 Ardot 终稿 ④ 曲库页）：
 * 标题 + 工具、搜索、分类 chips、唯一的「最近添加」快捷卡与醒目的「随机播放」。
 * 固定区在列表之外，切视图 / 搜歌不必滚回顶部；「我喜欢的音乐」不在这里重复占据入口。
 */
@Composable
internal fun LibraryV2Header(
    library: LibraryUiState,
    granted: Boolean,
    tools: LibraryToolsActions,
    onQuery: (String) -> Unit,
    onSubmitSearch: (String) -> Unit,
    onSelectView: (LibraryView) -> Unit,
    onRandomPlay: () -> Unit,
    onOpenRecentlyAdded: () -> Unit,
    onOpenDrawer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var toolsExpanded by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val activeView = if (library.view == LibraryView.PLAYLIST) LibraryView.SONGS else library.view
    val views = listOf(
        LibraryView.SONGS to R.string.view_songs,
        LibraryView.ALBUM to R.string.view_albums,
        LibraryView.ARTIST to R.string.view_artists,
        LibraryView.FOLDER to R.string.view_folders,
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(scheme.surface),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(start = 8.dp, end = 10.dp),
        ) {
            Icon(
                imageVector = AppIcons.Menu,
                contentDescription = stringResource(R.string.nav2_open_tools),
                tint = scheme.onSurfaceVariant,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .pressScale()
                    .clickable(role = Role.Button, onClick = onOpenDrawer)
                    .padding(8.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.nav2_tab_library),
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = scheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            Box {
                IconButton(onClick = { toolsExpanded = true }) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                    )
                }
                LibraryToolsMenu(
                    expanded = toolsExpanded,
                    onDismiss = { toolsExpanded = false },
                    library = library,
                    granted = granted,
                    actions = tools,
                )
            }
        }

        // 统一胶囊搜索框：原 OutlinedTextField 被压到 44dp 会把占位文字裁掉上半截，
        // 这里改成与发现页 / 我的页同一套自绘胶囊。
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(44.dp)
                .clip(CircleShape)
                .background(scheme.surfaceContainerLow)
                .padding(horizontal = 14.dp),
        ) {
            Icon(
                imageVector = AppIcons.Search,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (library.query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.lib_search_hint),
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = library.query,
                    onValueChange = onQuery,
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 13.sp, color = scheme.onSurface),
                    cursorBrush = SolidColor(AccentPink),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 8.dp),
        ) {
            views.forEach { (view, labelRes) ->
                val on = view == activeView
                Text(
                    text = stringResource(labelRes),
                    fontSize = 11.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (on) Color.White else scheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (on) AccentPink else scheme.surfaceContainerLow)
                        .pressScale()
                        .clickable(role = Role.Button, onClick = { onSelectView(view) })
                        .padding(horizontal = 13.dp, vertical = 6.dp),
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
        ) {
            val cardBrush = remember {
                Brush.linearGradient(listOf(Color(0xFF3C4B64), Color(0xFF6E85AB)))
            }
            val fxOff = LocalSmoothFlags.current.fxOff
            Column(
                modifier = Modifier
                    .weight(1f)
                    .height(58.dp)
                    .clip(RoundedCornerShape(Radius.m))
                    .background(if (fxOff) SolidColor(Color(0xFF3C4B64)) else cardBrush)
                    .pressScale()
                    .clickable(role = Role.Button, onClick = onOpenRecentlyAdded)
                    .padding(start = 14.dp, top = 10.dp),
            ) {
                Text(
                    text = stringResource(R.string.nav2_recent_added_card),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    text = "${library.extraRecentlyAdded.size} " + stringResource(R.string.nav2_unit_songs),
                    fontSize = 10.sp,
                    color = Color.White.copy(alpha = 0.85f),
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .height(58.dp)
                    .clip(RoundedCornerShape(Radius.m))
                    .background(AccentPink.copy(alpha = 0.12f))
                    .border(1.dp, AccentPink.copy(alpha = 0.35f), RoundedCornerShape(Radius.m))
                    .pressScale()
                    .clickable(role = Role.Button, onClick = onRandomPlay)
                    .padding(horizontal = 14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = AppIcons.Shuffle,
                        contentDescription = null,
                        tint = AccentPink,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.nav2_random_play),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AccentPink,
                    )
                }
            }
        }

        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(scheme.outlineVariant.copy(alpha = 0.6f)),
        )
    }
}
