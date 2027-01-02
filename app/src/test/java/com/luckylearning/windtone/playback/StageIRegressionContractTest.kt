package com.luckylearning.windtone.playback

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * 阶段 I 全面审查的回归防线。
 *
 * I1 是运行时行为测试：自定义 [SceneLoadControl] 主动读 `Parameters.mediaPeriodId`，
 * 队列批量替换期间 timeline 与 periodId 可能短暂不同步，必须先校验下标再取窗口。
 * 其余三条是源码契约，防止后续把「songs 下标拿去索引 keys」「短曲曲尾误判」改回去。
 */
@RunWith(RobolectricTestRunner::class)
class StageIRegressionContractTest {

    private fun source(relative: String): File =
        listOf(File(relative), File("app/$relative")).firstOrNull { it.isFile }
            ?: error("找不到 $relative（当前目录 ${File(".").absolutePath}）")

    private fun src(path: String): String =
        source("src/main/java/com/luckylearning/windtone/$path").readText()

    private class OneMediaTimeline(
        private val uid: Any,
        private val mediaItem: MediaItem,
    ) : Timeline() {
        override fun getWindowCount(): Int = 1
        override fun getWindow(
            windowIndex: Int,
            window: Window,
            defaultPositionProjectionUs: Long,
        ): Window = window.apply {
            this.mediaItem = this@OneMediaTimeline.mediaItem
            firstPeriodIndex = 0
            lastPeriodIndex = 0
        }
        override fun getPeriodCount(): Int = 1
        override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period =
            period.apply {
                uid = this@OneMediaTimeline.uid
                windowIndex = 0
            }
        override fun getIndexOfPeriod(uid: Any): Int =
            if (uid == this@OneMediaTimeline.uid) 0 else C.INDEX_UNSET
        override fun getUidOfPeriod(periodIndex: Int): Any = uid
    }

    private fun parameters(timeline: Timeline, uid: Any): LoadControl.Parameters = LoadControl.Parameters(
        PlayerId.UNSET,
        timeline,
        MediaSource.MediaPeriodId(uid),
        0L,
        0L,
        1f,
        true,
        false,
        C.TIME_UNSET,
    )

    @Test
    fun sceneLoadControlSwitchesSceneAndSurvivesDesyncedPeriodUid() {
        val control = SceneLoadControl()
        // DefaultLoadControl 要求先 onPrepared 注册该 playerId 的加载状态
        control.onPrepared(PlayerId.UNSET)
        val localUid = Any()
        val localTimeline = OneMediaTimeline(localUid, MediaItem.fromUri("file:///music/a.mp3"))
        val remoteUid = Any()
        val remoteTimeline = OneMediaTimeline(remoteUid, MediaItem.fromUri("https://example.com/a.mp3"))

        // 合法路径：本地小缓冲 ↔ 远程大缓冲
        control.shouldContinueLoading(parameters(localTimeline, localUid))
        assertFalse("本地曲应切到小缓冲", control.isRemoteScene)
        // 失配路径：timeline 非空但 periodUid 已不在其中（批量替换队列时会出现）
        control.shouldContinueLoading(parameters(localTimeline, Any()))
        assertFalse("失配时保持当前场景且不崩", control.isRemoteScene)

        control.shouldContinueLoading(parameters(remoteTimeline, remoteUid))
        assertTrue("远程曲应切到大缓冲", control.isRemoteScene)
        control.shouldContinueLoading(parameters(remoteTimeline, Any()))
        assertTrue("失配时保持当前场景且不崩", control.isRemoteScene)
    }

    @Test
    fun shortTrackRestoreContract() {
        val s = src("playback/RestorePlan.kt")
        val body = s.substring(
            s.indexOf("internal fun restoredPositionMs("),
            s.indexOf("\n}", s.indexOf("internal fun restoredPositionMs(")),
        )
        assertTrue("曲尾归零必须限定在超过尾判窗口的长曲上", "durationMs <= RESTORE_NEAR_END_MS" in body)
    }

    @Test
    fun orderedQueueRestoreLocatesCurrentInSongsNotKeys() {
        val s = src("playback/PlaybackEngineQueue.kt")
        val body = s.substring(
            s.indexOf("internal suspend fun PlaybackEngine.restoreOrderedQueue("),
            s.indexOf("internal suspend fun PlaybackEngine.rebuildSongsFromKeys("),
        )
        assertFalse("不能用 songs 下标去 keys 取 currentKey（索引空间不同）", "keys.getOrNull(" in body)
        assertTrue("必须在映射后的 songs 中定位当前曲", "songs.indexOfFirst { it.dbId == state?.currentSongId }" in body)
    }

    @Test
    fun sceneLoadControlGuardsPeriodLookup() {
        val s = src("playback/SceneLoadControl.kt")
        assertFalse("禁止直接 getPeriodByUid（失配时越界崩溃）", ".getPeriodByUid(" in s)
        assertEquals("两处场景同步都须先校验 period 下标", 2, Regex("getIndexOfPeriod\\(").findAll(s).count())
    }
}
