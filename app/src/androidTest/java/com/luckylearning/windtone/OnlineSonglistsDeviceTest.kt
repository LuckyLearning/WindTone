package com.luckylearning.windtone

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.luckylearning.windtone.data.online.OnlineSonglists
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 真机 / 模拟器上的歌单功能实测：走真实网络，验证五家平台的
 * 分类 / 列表 / 详情 / 分页 / 搜索是否还正常。
 *
 * 与 [OnlineSonglistsTest]（ JVM fixture 解析）互补 —— 服务端接口会过期、
 * 字段会改，只有真机解析真实响应才能发现「单测全绿但用户点开是空白」。
 * 这里只断言结构性的「拿得到数据」，不断言具体歌单 / 曲目（内容随时间变）。
 *
 * 失败即代表某家平台的歌单链路坏了，需要按 logcat 里的 WindTone 标签定位。
 */
@RunWith(AndroidJUnit4::class)
class OnlineSonglistsDeviceTest {

    private val platforms = listOf("kw", "tx", "kg", "mg", "wy")

    /** 每家分类至少有一组、且组内标签 id 非空 */
    @Test
    fun tags_allPlatforms() = runBlocking {
        for (source in platforms) {
            val groups = OnlineSonglists.tags(source)
            assertTrue(
                "[$source] 分类不应为空（tagCache 或接口失效）",
                groups.isNotEmpty(),
            )
            val anyTag = groups.any { g -> g.tags.any { it.id.isNotBlank() } }
            assertTrue("[$source] 分类标签 id 不应全空", anyTag)
            android.util.Log.i("WindToneDeviceTest", "tags $source: ${groups.size} 组")
        }
    }

    /** 默认「全部/推荐」档（或咪咕必须选分类）能拿到第一页歌单 */
    @Test
    fun list_firstPage_allPlatforms() = runBlocking {
        for (source in platforms) {
            val tagId = if (OnlineSonglists.supportsAll(source)) "" else
                OnlineSonglists.tags(source).firstOrNull()?.tags?.firstOrNull()?.id.orEmpty()
            assertTrue("[$source] 无法取得探测用分类 id", tagId.isNotBlank() || OnlineSonglists.supportsAll(source))
            val page = OnlineSonglists.list(source, tagId, 1, OnlineSonglists.defaultSort(source))
            assertTrue("[$source] 第一页歌单不应为空: ${page.error}", page.items.isNotEmpty())
            assertTrue("[$source] 歌单 id 不应全空", page.items.any { it.id.isNotBlank() })
            assertTrue("[$source] 歌单名不应全空", page.items.any { it.name.isNotBlank() })
            android.util.Log.i(
                "WindToneDeviceTest",
                "list $source: ${page.items.size} 张, hasMore=${page.hasMore}, err=${page.error}",
            )
        }
    }

    /** 列表第二页能换出不同的歌单（验证滑动加载的分页参数真的生效） */
    @Test
    fun list_secondPageDiffers_allPlatforms() = runBlocking {
        for (source in platforms) {
            val tagId = if (OnlineSonglists.supportsAll(source)) "" else
                OnlineSonglists.tags(source).firstOrNull()?.tags?.firstOrNull()?.id.orEmpty()
            val p1 = OnlineSonglists.list(source, tagId, 1, OnlineSonglists.defaultSort(source))
            if (!p1.hasMore) {
                android.util.Log.i("WindToneDeviceTest", "list $source: 第一页 hasMore=false，跳过第二页对比")
                continue
            }
            val p2 = OnlineSonglists.list(source, tagId, 2, OnlineSonglists.defaultSort(source))
            assertTrue("[$source] 第二页不应为空: ${p2.error}", p2.items.isNotEmpty())
            val overlap = p1.items.map { it.id }.toSet() intersect p2.items.map { it.id }.toSet()
            assertTrue(
                "[$source] 两页不应完全相同（分页参数失效会导致无限重复）: overlap=$overlap",
                overlap.size < minOf(p1.items.size, p2.items.size),
            )
            android.util.Log.i(
                "WindToneDeviceTest",
                "list page2 $source: ${p2.items.size} 张, overlap=${overlap.size}",
            )
        }
    }

    /** 歌单详情能拿到曲目，且曲目的 raw/songId 可拿去换直链 */
    @Test
    fun detail_tracks_allPlatforms() = runBlocking {
        for (source in platforms) {
            val tagId = if (OnlineSonglists.supportsAll(source)) "" else
                OnlineSonglists.tags(source).firstOrNull()?.tags?.firstOrNull()?.id.orEmpty()
            val sheet = OnlineSonglists.list(source, tagId, 1, OnlineSonglists.defaultSort(source))
                .items.firstOrNull() ?: continue
            val detail = OnlineSonglists.detail(source, sheet.id, 1)
            assertTrue("[$source] 详情不应失败: ${detail.error}", detail.error == null)
            assertTrue("[$source] 详情应有曲目", detail.tracks.isNotEmpty())
            val valid = detail.tracks.any { it.songId.isNotBlank() && it.raw.contains("source") }
            assertTrue("[$source] 曲目应带 songId 与 raw（换直链的前提）", valid)
            android.util.Log.i(
                "WindToneDeviceTest",
                "detail $source: ${detail.tracks.size} 首, hasMore=${detail.hasMore}",
            )
        }
    }

    /**
     * 网易云 v6 匿名详情只回前 10 首 tracks，但 trackIds 给全量。
     * 补齐逻辑必须让实际曲目数接近 trackCount，否则用户点开只看到 10 首。
     */
    @Test
    fun wyDetail_completesAllTracksBeyondFirstTen() = runBlocking {
        val source = "wy"
        val sheets = OnlineSonglists.list(
            source, "", 1, OnlineSonglists.defaultSort(source),
        ).items
        assertTrue("网易云列表应有歌单", sheets.isNotEmpty())
        // 找一首曲目数 > 20 的歌单，确保能测出「只回 10 首」的问题
        val sheet = sheets.firstOrNull { it.total > 20 }
            ?: sheets.firstOrNull { it.total > 10 }
            ?: sheets.first()
        OnlineSonglists.invalidateDetail(source, sheet.id)
        val detail = OnlineSonglists.detail(source, sheet.id, 1)
        assertTrue("详情不应失败: ${detail.error}", detail.error == null)
        val expected = maxOf(detail.sheet?.total ?: 0, sheet.total)
        // v6 tracks 只给 10 首；补齐后第 1 页至少要有 20 首（DETAIL_PAGE=100）
        assertTrue(
            "网易云详情应补齐曲目：实际=${detail.tracks.size} 标注总数=$expected " +
                "（若远小于总数说明 trackIds 补齐失效）",
            detail.tracks.size >= minOf(20, expected),
        )
        android.util.Log.i(
            "WindToneDeviceTest",
            "wy detail completed: ${detail.tracks.size}/$expected 首",
        )
        Unit
    }

    /** 歌单搜索能返回结果 */
    @Test
    fun search_allPlatforms() = runBlocking {
        for (source in platforms) {
            val page = OnlineSonglists.search(source, "流行", 1)
            assertTrue("[$source] 歌单搜索不应失败: ${page.error}", page.error == null)
            assertTrue("[$source] 歌单搜索应有结果", page.items.isNotEmpty())
            android.util.Log.i(
                "WindToneDeviceTest",
                "search $source: ${page.items.size} 张",
            )
        }
    }
}
