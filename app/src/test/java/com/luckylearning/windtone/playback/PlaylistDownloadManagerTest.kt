package com.luckylearning.windtone.playback

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.data.online.OnlineSonglists
import com.luckylearning.windtone.data.online.source.OnlineTrack
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 整单下载任务状态与进度纯逻辑回归。 */
@RunWith(RobolectricTestRunner::class)
class PlaylistDownloadManagerTest {

    private lateinit var context: Context
    private val sheet = OnlineSonglists.Sheet(source = "kw", id = "dl-test", name = "下载测试", total = 1)
    private val tracks = listOf(
        OnlineTrack(sourceId = "kw", songId = "1", title = "测试曲", raw = """{"songmid":"1"}"""),
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        PlaylistDownloadManager.dismiss(sheet.key)
    }

    @Test
    fun `总进度按完成失败与当前曲进度折算`() {
        val task = PlaylistDownloadManager.Task(
            sheetKey = sheet.key,
            title = sheet.name,
            total = 4,
            completed = 1,
            failed = 1,
            currentProgress = 0.5f,
        )
        assertEquals(0.625f, task.overallProgress, 0.0001f)
        assertEquals(0f, task.copy(total = 0).overallProgress, 0.0001f)
    }

    @Test
    fun `未选择下载目录时任务直接失败并给出提示`() {
        PlaylistDownloadManager.start(
            context = context,
            sheet = sheet,
            tracks = tracks,
            treeUri = "",
            wifiOnly = false,
        )
        val task = PlaylistDownloadManager.taskOf(sheet.key)
        assertNotNull(task)
        assertEquals(PlaylistDownloadManager.State.FAILED, task!!.state)
        assertTrue(task.error.orEmpty().contains("下载目录"))
        // 任务带上逐首曲目与初始等待态：下载中页可以立即画出歌曲卡片列表
        assertEquals(tracks, task.tracks)
        assertEquals(
            PlaylistDownloadManager.ItemState.PENDING,
            task.items[tracks.first().stableKey]?.state,
        )
        PlaylistDownloadManager.dismiss(sheet.key)
        assertNull(PlaylistDownloadManager.taskOf(sheet.key))
    }

    @Test
    fun `没有写入权限的目录同样快速失败`() {
        PlaylistDownloadManager.start(
            context = context,
            sheet = sheet,
            tracks = tracks,
            treeUri = "content://com.android.externalstorage.documents/tree/primary%3AMusic",
            wifiOnly = false,
        )
        val task = PlaylistDownloadManager.taskOf(sheet.key)
        assertNotNull(task)
        assertEquals(PlaylistDownloadManager.State.FAILED, task!!.state)
        assertTrue(task.error.orEmpty().contains("权限"))
    }
}
