package com.luckylearning.windtone.ui

/**
 * 歌单长按拖动：手指一次移动跨过好几行时，被拖的那一首要跟着走完每一格。
 *
 * 下标如果在循环外就固定住，每一格都会拿同一个位置和邻居对调，
 * 跨两行刚好换回去，松手后顺序和拖之前一样，而且下一帧开始拖的是旁边那首。
 *
 * @return 拖完之后被拖项的新下标，以及还没换行的剩余位移（像素）
 */
internal fun <T> stepPlaylistDrag(
    order: MutableList<T>,
    fromIndex: Int,
    dragOffsetPx: Float,
    rowHeightPx: Float,
): Pair<Int, Float> {
    var from = fromIndex
    var offset = dragOffsetPx
    if (from < 0 || rowHeightPx <= 0f || from >= order.size) return from to offset
    while (offset > rowHeightPx / 2f && from < order.size - 1) {
        order.add(from + 1, order.removeAt(from))
        from += 1
        offset -= rowHeightPx
    }
    while (offset < -rowHeightPx / 2f && from > 0) {
        order.add(from - 1, order.removeAt(from))
        from -= 1
        offset += rowHeightPx
    }
    return from to offset
}
