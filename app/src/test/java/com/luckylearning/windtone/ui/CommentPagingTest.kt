package com.luckylearning.windtone.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 评论翻页边界（`resolveCommentMaxPage`）。
 *
 * 背景：真机反馈「只有部分评论，往下划不动」。根因是部分音源 `total` 缺失（0），
 * `ceil(total/limit)` → 1，第一屏 15 条之后就再没请求过下一页。
 */
class CommentPagingTest {

    @Test
    fun `total缺失但满页时继续翻页`() {
        assertEquals(
            2,
            resolveCommentMaxPage(page = 1, pageSize = 15, total = 0, apiMaxPage = 1, freshCount = 15, returnedCount = 15),
        )
    }

    @Test
    fun `total缺失且不满页时判定到底`() {
        assertEquals(
            3,
            resolveCommentMaxPage(page = 3, pageSize = 15, total = 0, apiMaxPage = 3, freshCount = 6, returnedCount = 6),
        )
    }

    @Test
    fun `空页即到底`() {
        assertEquals(
            4,
            resolveCommentMaxPage(page = 4, pageSize = 15, total = 500, apiMaxPage = 33, freshCount = 0, returnedCount = 0),
        )
    }

    @Test
    fun `整页重复也判到底避免死循环`() {
        assertEquals(
            2,
            resolveCommentMaxPage(page = 2, pageSize = 15, total = 500, apiMaxPage = 33, freshCount = 0, returnedCount = 15),
        )
    }

    @Test
    fun `有总数时按接口maxPage且不回退`() {
        assertEquals(
            33,
            resolveCommentMaxPage(page = 2, pageSize = 15, total = 490, apiMaxPage = 33, freshCount = 15, returnedCount = 15),
        )
        // 上游偶发 total 偏小（说只有 1 页，但本页还给了 15 条）→ 不能回退到 1
        assertEquals(
            5,
            resolveCommentMaxPage(page = 5, pageSize = 15, total = 5, apiMaxPage = 1, freshCount = 15, returnedCount = 15),
        )
    }
}
