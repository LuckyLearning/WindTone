package com.luckylearning.windtone.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.model.Song

/**
 * 最近添加：直接复用曲库域已有的 `extraRecentlyAdded`（按 Song.dateAdded 倒序），
 * 与「最近播放」语义严格区分，不重复写 SQL，也不用文件修改时间冒充添加时间。
 */
@Composable
internal fun HomeRecentAdded(
    visibleSongs: List<Song>,
    allSongs: List<Song>,
    onPlay: (List<Song>, Int) -> Unit,
    onLongPress: (Song) -> Unit,
    onShowAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        HomeSectionHeader(
            title = stringResource(R.string.home_section_recent_added),
            allLabel = stringResource(R.string.home_action_all),
            onAll = onShowAll,
        )
        HomeHorizontalSongs(
            visibleSongs = visibleSongs,
            allSongs = allSongs,
            onPlay = onPlay,
            onLongPress = onLongPress,
        )
    }
}
