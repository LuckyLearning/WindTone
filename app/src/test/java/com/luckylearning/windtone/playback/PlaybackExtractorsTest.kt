package com.luckylearning.windtone.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.annotation.OptIn as AndroidOptIn
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.extractor.text.SubtitleParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.EOFException

/**
 * 坏 edit list 会把 m4a 的显示时间改成中途倒退。
 *
 * 夹具 `rewind-edit-list.m4a` 是 2 秒静音 AAC，edit list 写成两段：
 * 第一段从媒体时间 20000 起只取 50ms，第二段又指回媒体时间 1000。
 * Media3 套用这段列表后，采样时间戳会往回跳。播放器见到回退时间戳会清空并
 * seek 回较早的位置，再往前播又撞上同一次回退 —— 进度在两个时间之间来回闪，
 * 页面跟着刷新，声音停在这个点上。忽略 edit list 后时间戳恢复单调，播放能走完。
 *
 * 正常的单段 gapless edit list（编码延迟）不会倒退，夹具 `gapless-edit-list.m4a`
 * 用来钉住「不是所有 edit list 都有病」。
 */
@AndroidOptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class PlaybackExtractorsTest {

    @Test
    fun `回退的 edit list 会让采样时间戳倒退`() {
        val times = readTimestamps("playback/rewind-edit-list.m4a", flags = 0)
        assertTrue(
            "夹具应该复现时间戳回退，实际 ${times.toList()}",
            rewinds(times),
        )
    }

    @Test
    fun `忽略 edit list 后同一文件的时间戳单调且能走完`() {
        val rewound = readTimestamps("playback/rewind-edit-list.m4a", flags = 0)
        val fixed = readTimestamps(
            "playback/rewind-edit-list.m4a",
            flags = Mp4Extractor.FLAG_WORKAROUND_IGNORE_EDIT_LISTS,
        )
        assertTrue(fixed.size > rewound.size)
        assertFalse(rewinds(fixed))
        assertEquals(fixed.sorted(), fixed.toList())
    }

    @Test
    fun `正常的 gapless edit list 本身不会倒退`() {
        val times = readTimestamps("playback/gapless-edit-list.m4a", flags = 0)
        assertTrue(times.size > 10)
        assertFalse(rewinds(times))
    }

    @Test
    fun `播放器用的解封装工厂带上忽略 edit list`() {
        val factory = PlaybackExtractors.newFactory()
        val mp4 = factory.createExtractors().filterIsInstance<Mp4Extractor>().single()
        val fmp4 = factory.createExtractors().filterIsInstance<FragmentedMp4Extractor>().single()
        assertTrue(flagsOf(mp4) and Mp4Extractor.FLAG_WORKAROUND_IGNORE_EDIT_LISTS != 0)
        assertTrue(flagsOf(fmp4) and FragmentedMp4Extractor.FLAG_WORKAROUND_IGNORE_EDIT_LISTS != 0)
    }

    private fun rewinds(times: LongArray): Boolean {
        for (i in 1 until times.size) {
            if (times[i] < times[i - 1]) return true
        }
        return false
    }

    private fun flagsOf(extractor: Extractor): Int {
        val field = extractor.javaClass.getDeclaredField("flags")
        field.isAccessible = true
        return field.getInt(extractor)
    }

    private fun readTimestamps(resource: String, flags: Int): LongArray {
        val bytes = javaClass.classLoader!!.getResourceAsStream(resource)!!.use { it.readBytes() }
        val times = ArrayList<Long>()
        val extractor = Mp4Extractor(SubtitleParser.Factory.UNSUPPORTED, flags)
        extractor.init(collectingOutput(times))
        var input = openAt(bytes, 0L)
        val holder = PositionHolder()
        while (true) {
            when (extractor.read(input, holder)) {
                Extractor.RESULT_SEEK -> input = openAt(bytes, holder.position)
                Extractor.RESULT_END_OF_INPUT -> break
                else -> Unit
            }
        }
        return times.toLongArray()
    }

    private fun openAt(bytes: ByteArray, position: Long): ExtractorInput {
        val source = ByteArrayDataSource(bytes)
        source.open(
            DataSpec.Builder()
                .setUri(Uri.EMPTY)
                .setPosition(position)
                .setLength(bytes.size - position)
                .build(),
        )
        return DefaultExtractorInput(source, position, bytes.size.toLong())
    }

    private fun collectingOutput(times: MutableList<Long>): ExtractorOutput =
        object : ExtractorOutput {
            override fun track(id: Int, type: Int): TrackOutput = object : TrackOutput {
                override fun format(format: Format) = Unit

                override fun sampleData(
                    input: androidx.media3.common.DataReader,
                    length: Int,
                    allowEndOfInput: Boolean,
                    sampleDataPart: Int,
                ): Int {
                    val buf = ByteArray(length)
                    var read = 0
                    while (read < length) {
                        val n = input.read(buf, read, length - read)
                        if (n == C.RESULT_END_OF_INPUT) {
                            if (allowEndOfInput && read == 0) return C.RESULT_END_OF_INPUT
                            throw EOFException()
                        }
                        read += n
                    }
                    return read
                }

                override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
                    data.skipBytes(length)
                }

                override fun sampleMetadata(
                    timeUs: Long,
                    flags: Int,
                    size: Int,
                    offset: Int,
                    cryptoData: TrackOutput.CryptoData?,
                ) {
                    if (type == C.TRACK_TYPE_AUDIO) times += timeUs
                }
            }

            override fun endTracks() = Unit
            override fun seekMap(seekMap: androidx.media3.extractor.SeekMap) = Unit
        }
}
