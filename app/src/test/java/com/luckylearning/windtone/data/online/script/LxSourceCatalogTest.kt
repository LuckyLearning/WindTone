package com.luckylearning.windtone.data.online.script

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LxSourceCatalogTest {

    private val readmeSample = """
        # lx-music-source
        洛雪音乐源，内容源于网络

        ## 在线导入

        > [!TIP]
        > 下面每种音源包含两个链接，第一个是 GitHub 原始链接，第二个是加速链接（供访问 GitHub 受限的用户使用）。
        >
        > - https://lx-ms.pages.dev
        > - https://lx-ms.vercel.app

        <a id="changqing"></a>
        ### ChangQing

        ```
        https://raw.githubusercontent.com/pdone/lx-music-source/main/changqing/latest.js
        ```

        ```
        https://gh-proxy.org/raw.githubusercontent.com/pdone/lx-music-source/main/changqing/latest.js
        ```

        <a id="fish"></a>
        ### Fish

        ```
        https://raw.githubusercontent.com/pdone/lx-music-source/main/fish/latest.js
        ```

        ```
        https://gh-proxy.org/raw.githubusercontent.com/pdone/lx-music-source/main/fish/latest.js
        ```

        ### 其他加速站点

        - https://gh.llkk.cc/

        ## 音源可用性

        <img alt="x" src="https://raw.githubusercontent.com/pdone/lx-music-source/health-status/status.svg" />

        ## 数据来源
        - [Huibq/keep-alive](https://github.com/Huibq/keep-alive/)
    """.trimIndent()

    @Test
    fun defaultSourcePointsToRequestedRepo() {
        assertEquals("https://github.com/pdone/lx-music-source", LxSourceCatalog.REPO_URL)
        assertTrue(LxSourceCatalog.catalogUrls.any { it.contains("pdone/lx-music-source/main/README.md") })
    }

    @Test
    fun parseReadmeExtractsBothOnlineLinksForEachSource() {
        val entries = LxSourceCatalog.parseReadme(readmeSample)
        assertEquals(listOf("changqing", "fish"), entries.map { it.id })
        assertEquals("ChangQing", entries[0].displayName)
        assertEquals(2, entries[0].urls.size)
        assertTrue(entries[0].isOriginalUrl(entries[0].urls[0]))
        assertEquals(
            "https://gh-proxy.org/raw.githubusercontent.com/pdone/lx-music-source/main/changqing/latest.js",
            entries[0].mirrorUrl,
        )
        assertEquals(entries[0].mirrorUrl, entries[0].preferredUrl)
        assertEquals("https://github.com/pdone/lx-music-source/tree/main/changqing", entries[0].homeUrl)
        assertEquals(entries[0].urls[1], entries[0].scriptUrls.first())
        assertTrue(entries[0].scriptUrls.any { it.contains("/changqing/latest.js") })
    }

    @Test
    fun parseReadmeSkipsNonImportSectionsAndInvalidIds() {
        val md = """
            ## 在线导入
            ### Good
            ```
            https://raw.githubusercontent.com/pdone/lx-music-source/main/good/latest.js
            ```
            ### ../evil
            ```
            https://raw.githubusercontent.com/pdone/lx-music-source/main/../evil/latest.js
            ```
            ## 其他章节
            ### Noise
            ```
            https://raw.githubusercontent.com/pdone/lx-music-source/main/noise/latest.js
            ```
        """.trimIndent()
        val entries = LxSourceCatalog.parseReadme(md)
        assertEquals(listOf("good"), entries.map { it.id })
    }

    @Test
    fun fetchCatalogFallsBackUntilOneMirrorSucceeds() = runBlocking {
        val attempted = mutableListOf<String>()
        val result = LxSourceCatalog.fetchCatalog { url ->
            attempted += url
            if (attempted.size == 1) null else readmeSample
        }
        assertNotNull(result)
        assertEquals(listOf("changqing", "fish"), result!!.entries.map { it.id })
        assertEquals(LxSourceCatalog.catalogUrls[1], result.sourceUrl)
        assertEquals(2, attempted.size)
    }

    @Test
    fun fetchCatalogReturnsNullWhenAllMirrorsFail() = runBlocking {
        val result = LxSourceCatalog.fetchCatalog { null }
        assertNull(result)
    }

    @Test
    fun fetchScriptPrefersChosenUrlThenFallsBackAndSkipsHtml() = runBlocking {
        val entry = LxSourceCatalog.Entry(id = "fish", name = "Fish", urls = listOf(
            "https://raw.githubusercontent.com/pdone/lx-music-source/main/fish/latest.js",
            "https://gh-proxy.org/raw.githubusercontent.com/pdone/lx-music-source/main/fish/latest.js",
        ))
        val called = mutableListOf<String>()
        val script = LxSourceCatalog.fetchScript(entry, download = { url ->
            called += url
            when (called.size) {
                1 -> "<!DOCTYPE html><html>502 Bad Gateway</html>"
                2 -> "short"
                else -> "// @name fish_music\n" + "x".repeat(300)
            }
        }, preferredUrl = entry.originalUrl)
        assertNotNull(script)
        assertTrue(script!!.startsWith("// @name fish_music"))
        assertEquals(entry.originalUrl, called[0])
        assertEquals(entry.mirrorUrl, called[1])
        assertEquals(3, called.size)
    }
}
