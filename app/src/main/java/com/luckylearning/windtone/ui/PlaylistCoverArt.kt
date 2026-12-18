package com.luckylearning.windtone.ui

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.state.PlaylistCoverMode
import com.luckylearning.windtone.state.playlistCoverMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 歌单自定义封面解码缓存（LruCache 自身 get/put 均 synchronized，线程安全） */
private val playlistCoverCache = LruCache<String, ImageBitmap>(32)

/**
 * 歌单封面统一入口：有本地图片路径时异步采样解码显示图片；`track:` 或默认拼图走
 * [PlaylistCoverArt]（调用方传入的 songs 已按自定义曲目封面解析过）。
 */
@Composable
fun PlaylistCover(
    coverUri: String,
    songs: List<Song>,
    size: Dp = 52.dp,
    cornerRadius: Dp = 12.dp,
    modifier: Modifier = Modifier,
) {
    val customPath = coverUri.trim().takeIf { it.isNotBlank() && !it.startsWith("track:") }
    val targetPx = with(LocalDensity.current) { size.roundToPx().coerceAtLeast(64) }
    val cacheKey = customPath?.let { "$it@$targetPx" }
    var bitmap by remember(customPath, targetPx) {
        mutableStateOf<ImageBitmap?>(cacheKey?.let { playlistCoverCache.get(it) })
    }
    LaunchedEffect(customPath, targetPx) {
        if (customPath == null || cacheKey == null) {
            bitmap = null
            return@LaunchedEffect
        }
        val cached = playlistCoverCache.get(cacheKey)
        if (cached != null) {
            bitmap = cached
            return@LaunchedEffect
        }
        val decoded = withContext(Dispatchers.IO) {
            decodeSampledCoverBitmap(customPath, targetPx)
        }
        if (decoded != null) {
            playlistCoverCache.put(cacheKey, decoded)
        }
        bitmap = decoded
    }
    val shownBitmap = bitmap
    if (shownBitmap != null) {
        Image(
            bitmap = shownBitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(cornerRadius)),
        )
    } else {
        PlaylistCoverArt(
            songs = songs,
            size = size,
            cornerRadius = cornerRadius,
            modifier = modifier,
        )
    }
}

private fun decodeSampledCoverBitmap(path: String, targetPx: Int): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val opts = BitmapFactory.Options().apply {
        inSampleSize = computeCoverInSampleSize(bounds.outWidth, bounds.outHeight, targetPx)
    }
    BitmapFactory.decodeFile(path, opts)?.asImageBitmap()
}.getOrNull()

internal fun computeCoverInSampleSize(
    srcWidth: Int,
    srcHeight: Int,
    targetPx: Int,
    maxEdgePx: Int = 2048,
): Int {
    if (srcWidth <= 0 || srcHeight <= 0) return 1
    val req = targetPx.coerceAtLeast(1)
    var sample = 1
    if (srcHeight > req || srcWidth > req) {
        val halfH = srcHeight / 2
        val halfW = srcWidth / 2
        while ((halfH / sample) >= req && (halfW / sample) >= req) {
            sample *= 2
        }
    }
    while ((srcWidth / sample) > maxEdgePx || (srcHeight / sample) > maxEdgePx) {
        sample *= 2
    }
    return sample
}

/**
 * 歌单列表封面：0 首占位图标，1 首整图，2~4 首 2×2 拼图（缺格留空）。
 *
 * 格内走现有 [CoverArt] → CoverRepository，不另开解码路径。
 */
@Composable
fun PlaylistCoverArt(
    songs: List<Song>,
    size: Dp = 52.dp,
    cornerRadius: Dp = 12.dp,
    gap: Dp = 1.dp,
    modifier: Modifier = Modifier,
) {
    val mode = playlistCoverMode(songs.size)
    val shape = RoundedCornerShape(cornerRadius)
    when (mode) {
        PlaylistCoverMode.ICON -> {
            Box(
                modifier = modifier
                    .size(size)
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    AppIcons.QueueMusic,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
        PlaylistCoverMode.SINGLE -> {
            CoverArt(
                song = songs.first(),
                size = size,
                cornerRadius = cornerRadius,
                modifier = modifier,
            )
        }
        PlaylistCoverMode.GRID -> {
            val cell = (size - gap) / 2
            val emptyColor = MaterialTheme.colorScheme.surfaceContainerHighest
            Column(
                modifier = modifier
                    .size(size)
                    .clip(shape)
                    .background(emptyColor),
            ) {
                Row {
                    GridCell(songs.getOrNull(0), cell)
                    Spacer(Modifier.width(gap))
                    GridCell(songs.getOrNull(1), cell, emptyColor)
                }
                Spacer(Modifier.height(gap))
                Row {
                    GridCell(songs.getOrNull(2), cell, emptyColor)
                    Spacer(Modifier.width(gap))
                    GridCell(songs.getOrNull(3), cell, emptyColor)
                }
            }
        }
    }
}

@Composable
private fun GridCell(
    song: Song?,
    size: Dp,
    emptyColor: Color? = null,
) {
    if (song != null) {
        CoverArt(song = song, size = size, cornerRadius = 0.dp)
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .background(emptyColor ?: MaterialTheme.colorScheme.surfaceContainerHighest),
        )
    }
}
