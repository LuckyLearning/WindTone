@file:OptIn(ExperimentalFoundationApi::class)

package com.luckylearning.windtone.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListPrefetchScope
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridLayoutInfo
import androidx.compose.foundation.lazy.grid.LazyGridPrefetchScope
import androidx.compose.foundation.lazy.grid.LazyGridPrefetchStrategy
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.layout.LazyLayoutPrefetchState.PrefetchHandle
import androidx.compose.foundation.lazy.layout.NestedPrefetchScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlin.math.abs

/**
 * 快速甩动时，默认策略只预取滚动方向上的 **下一条**。
 * 一首歌一行大约 70–90dp，一帧位移经常跨过 2–4 行；那几行就得在同一帧里组合，
 * 手指已经到了，内容还在补，体感就是一顿一顿。
 *
 * 这里按「这一帧的位移 / 行距」把预取窗口拉开，但有两道上限：
 * - [maxAhead]：最多提前几条，避免车机把整屏都提前组合掉；
 * - [maxUrgent]：只有下一帧一定会撞上的才标成紧急，其余交给帧间空闲时间。
 *   紧急预取会挤进下一帧，标太多会把车机的帧预算吃光。
 */
internal const val ScrollPrefetchMaxAhead = 4

internal const val ScrollPrefetchMaxUrgent = 2

internal const val GridPrefetchMaxLines = 3

/**
 * 这一帧的位移会跨过几条。位移为 0 时不预取。
 * 至少 1（和默认策略一样保底），至多 [maxAhead]。
 */
internal fun prefetchLookahead(deltaPx: Float, stridePx: Float, maxAhead: Int): Int {
    if (maxAhead <= 0 || stridePx <= 0f || deltaPx == 0f) return 0
    return (abs(deltaPx) / stridePx).toInt().coerceIn(1, maxAhead)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun rememberSmoothLazyListState(
    initialFirstVisibleItemIndex: Int = 0,
    initialFirstVisibleItemScrollOffset: Int = 0,
    /** 嵌在别的列表里时，提前组合几条。横向 chip / 封面行露出约 8 个，默认 2 不够。 */
    nestedPrefetchItemCount: Int = 2,
): LazyListState {
    val strategy = remember(nestedPrefetchItemCount) {
        SmoothListPrefetchStrategy(nestedPrefetchItemCount)
    }
    return rememberLazyListState(
        initialFirstVisibleItemIndex,
        initialFirstVisibleItemScrollOffset,
        strategy,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun rememberSmoothLazyGridState(
    initialFirstVisibleItemIndex: Int = 0,
    initialFirstVisibleItemScrollOffset: Int = 0,
): LazyGridState {
    val strategy = remember { SmoothGridPrefetchStrategy() }
    return rememberLazyGridState(
        initialFirstVisibleItemIndex,
        initialFirstVisibleItemScrollOffset,
        strategy,
    )
}

@OptIn(ExperimentalFoundationApi::class)
private class SmoothListPrefetchStrategy(
    private val nestedPrefetchItemCount: Int,
) : LazyListPrefetchStrategy {

    private var forward = false
    private val pending = ArrayDeque<IndexedPrefetch>()

    override fun LazyListPrefetchScope.onScroll(delta: Float, layoutInfo: LazyListLayoutInfo) {
        val visible = layoutInfo.visibleItemsInfo
        if (visible.isEmpty() || delta == 0f) return
        val scrollingForward = delta < 0f
        if (scrollingForward != forward) {
            cancelAll()
            forward = scrollingForward
        }
        val anchor = if (scrollingForward) visible.last() else visible.first()
        val stride = averageStride(layoutInfo)
        val jump = prefetchLookahead(delta, stride, ScrollPrefetchMaxAhead)
        val start = if (scrollingForward) anchor.index + 1 else anchor.index - 1
        val wanted = ArrayList<Int>(jump)
        for (step in 0 until jump) {
            val index = if (scrollingForward) start + step else start - step
            if (index !in 0 until layoutInfo.totalItemsCount) break
            wanted += index
        }
        retain(wanted)
        val have = pending.mapTo(HashSet()) { it.index }
        for (index in wanted) {
            if (index !in have) pending.add(IndexedPrefetch(index, schedulePrefetch(index)))
        }
        val travel = abs(delta)
        var dist = distanceToEdge(layoutInfo, scrollingForward)
        var urgent = 0
        for (index in wanted) {
            if (dist < travel && urgent < ScrollPrefetchMaxUrgent) {
                pending.firstOrNull { it.index == index }?.handle?.markAsUrgent()
                urgent++
            }
            dist += stride
        }
    }

    override fun LazyListPrefetchScope.onVisibleItemsUpdated(layoutInfo: LazyListLayoutInfo) {
        if (pending.isEmpty() || layoutInfo.visibleItemsInfo.isEmpty()) return
        val visible = layoutInfo.visibleItemsInfo
        val edge = if (forward) visible.last().index else visible.first().index
        val it = pending.iterator()
        while (it.hasNext()) {
            val item = it.next()
            val behind = if (forward) item.index <= edge else item.index >= edge
            if (behind) {
                item.handle.cancel()
                it.remove()
            }
        }
    }

    override fun NestedPrefetchScope.onNestedPrefetch(firstVisibleItemIndex: Int) {
        repeat(nestedPrefetchItemCount) { i -> schedulePrefetch(firstVisibleItemIndex + i) }
    }

    private fun retain(wanted: List<Int>) {
        if (pending.isEmpty()) return
        val keep = wanted.toHashSet()
        val it = pending.iterator()
        while (it.hasNext()) {
            val item = it.next()
            if (item.index !in keep) {
                item.handle.cancel()
                it.remove()
            }
        }
    }

    private fun cancelAll() {
        pending.forEach { it.handle.cancel() }
        pending.clear()
    }
}

private class IndexedPrefetch(val index: Int, val handle: PrefetchHandle)

private fun averageStride(layoutInfo: LazyListLayoutInfo): Float {
    val visible = layoutInfo.visibleItemsInfo
    if (visible.isEmpty()) return 1f
    var sum = 0
    for (item in visible) sum += item.size
    return (sum.toFloat() / visible.size + layoutInfo.mainAxisItemSpacing).coerceAtLeast(1f)
}

private fun distanceToEdge(layoutInfo: LazyListLayoutInfo, forward: Boolean): Float {
    val visible = layoutInfo.visibleItemsInfo
    return if (forward) {
        val last = visible.last()
        (last.offset + last.size + layoutInfo.mainAxisItemSpacing - layoutInfo.viewportEndOffset).toFloat()
    } else {
        (layoutInfo.viewportStartOffset - visible.first().offset).toFloat()
    }
}

@OptIn(ExperimentalFoundationApi::class)
private class SmoothGridPrefetchStrategy : LazyGridPrefetchStrategy {

    private var forward = false
    private val pending = ArrayDeque<LinePrefetch>()

    override fun LazyGridPrefetchScope.onScroll(delta: Float, layoutInfo: LazyGridLayoutInfo) {
        val visible = layoutInfo.visibleItemsInfo
        if (visible.isEmpty() || delta == 0f) return
        val scrollingForward = delta < 0f
        if (scrollingForward != forward) {
            cancelAll()
            forward = scrollingForward
        }
        val anchor = if (scrollingForward) visible.last() else visible.first()
        val anchorLine = anchor.line(layoutInfo.orientation)
        val stride = averageLineStride(layoutInfo)
        val jump = prefetchLookahead(delta, stride, GridPrefetchMaxLines)
        val start = if (scrollingForward) anchorLine + 1 else anchorLine - 1
        val wanted = ArrayList<Int>(jump)
        for (step in 0 until jump) {
            val line = if (scrollingForward) start + step else start - step
            if (line < 0) break
            wanted += line
        }
        retain(wanted)
        val have = pending.mapTo(HashSet()) { it.line }
        for (line in wanted) {
            if (line !in have) {
                val handles = scheduleLinePrefetch(line)
                if (handles.isNotEmpty()) pending.add(LinePrefetch(line, handles))
            }
        }
        val travel = abs(delta)
        var dist = gridDistanceToEdge(layoutInfo, scrollingForward)
        var urgent = 0
        for (line in wanted) {
            if (dist < travel && urgent < ScrollPrefetchMaxUrgent) {
                pending.firstOrNull { it.line == line }?.handles?.forEach { it.markAsUrgent() }
                urgent++
            }
            dist += stride
        }
    }

    override fun LazyGridPrefetchScope.onVisibleItemsUpdated(layoutInfo: LazyGridLayoutInfo) {
        if (pending.isEmpty() || layoutInfo.visibleItemsInfo.isEmpty()) return
        val visible = layoutInfo.visibleItemsInfo
        val edge = if (forward) {
            visible.maxOf { it.line(layoutInfo.orientation) }
        } else {
            visible.minOf { it.line(layoutInfo.orientation) }
        }
        val it = pending.iterator()
        while (it.hasNext()) {
            val item = it.next()
            val behind = if (forward) item.line <= edge else item.line >= edge
            if (behind) {
                item.handles.forEach { handle -> handle.cancel() }
                it.remove()
            }
        }
    }

    override fun NestedPrefetchScope.onNestedPrefetch(firstVisibleItemIndex: Int) {
        repeat(2) { i -> schedulePrefetch(firstVisibleItemIndex + i) }
    }

    private fun retain(wanted: List<Int>) {
        if (pending.isEmpty()) return
        val keep = wanted.toHashSet()
        val it = pending.iterator()
        while (it.hasNext()) {
            val item = it.next()
            if (item.line !in keep) {
                item.handles.forEach { it.cancel() }
                it.remove()
            }
        }
    }

    private fun cancelAll() {
        pending.forEach { line -> line.handles.forEach { it.cancel() } }
        pending.clear()
    }
}

private class LinePrefetch(val line: Int, val handles: List<PrefetchHandle>)

private fun LazyGridItemInfo.line(orientation: Orientation): Int =
    if (orientation == Orientation.Vertical) row else column

private fun LazyGridItemInfo.mainSize(orientation: Orientation): Int =
    if (orientation == Orientation.Vertical) size.height else size.width

private fun LazyGridItemInfo.mainOffset(orientation: Orientation): Int =
    if (orientation == Orientation.Vertical) offset.y else offset.x

private fun averageLineStride(layoutInfo: LazyGridLayoutInfo): Float {
    val visible = layoutInfo.visibleItemsInfo
    if (visible.isEmpty()) return 1f
    val orientation = layoutInfo.orientation
    val byLine = HashMap<Int, Int>()
    for (item in visible) {
        val line = item.line(orientation)
        val size = item.mainSize(orientation)
        val prev = byLine[line]
        if (prev == null || size > prev) byLine[line] = size
    }
    var sum = 0
    for (size in byLine.values) sum += size
    return (sum.toFloat() / byLine.size + layoutInfo.mainAxisItemSpacing).coerceAtLeast(1f)
}

private fun gridDistanceToEdge(layoutInfo: LazyGridLayoutInfo, forward: Boolean): Float {
    val visible = layoutInfo.visibleItemsInfo
    val orientation = layoutInfo.orientation
    return if (forward) {
        val last = visible.maxBy { it.line(orientation) }
        (last.mainOffset(orientation) + last.mainSize(orientation) + layoutInfo.mainAxisItemSpacing -
            layoutInfo.viewportEndOffset).toFloat()
    } else {
        val first = visible.minBy { it.line(orientation) }
        (layoutInfo.viewportStartOffset - first.mainOffset(orientation)).toFloat()
    }
}
