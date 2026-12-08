package com.luckylearning.windtone.ui

/**
 * 评论翻页的「下一页边界」判定（纯函数，便于单测）。
 *
 * 背景（2026-12-08 真机反馈「只有部分评论、往下划不动」）：
 * 各家评论接口的 `total` 不总是可靠 —— 酷我热门返回 `hot_comments_counts`、
 * 咪咕缺字段时是 0，照 `ceil(total/limit)` 算出来的 `maxPage` 会等于当前页，
 * 于是第一屏 15 条之后就再也不会请求下一页。
 *
 * 规则（按优先级）：
 *  1. 空页 / 整页都是重复项 → 到底（[page] 就是最后一页）；
 *  2. 接口给了总数 → 用接口的 maxPage，但不允许回退到比 [page] 小；
 *  3. 没有总数：满页就先给下一页机会，不满一页说明已经到底。
 *
 * @param page 刚刚拉到的页码
 * @param freshCount 本页里真正**新增**（未在已有列表出现过）的条数
 * @param returnedCount 本页接口返回的条数（去重前）
 */
internal fun resolveCommentMaxPage(
    page: Int,
    pageSize: Int,
    total: Int,
    apiMaxPage: Int,
    freshCount: Int,
    returnedCount: Int,
): Int = when {
    returnedCount <= 0 || freshCount <= 0 -> page
    total > 0 -> maxOf(page, apiMaxPage)
    returnedCount < pageSize -> page
    else -> page + 1
}
