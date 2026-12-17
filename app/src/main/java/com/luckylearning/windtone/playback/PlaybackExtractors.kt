package com.luckylearning.windtone.playback

import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.mp4.Mp4Extractor

/**
 * 播放器解封装参数。
 *
 * 部分平台（QQ 音乐等）给出的 m4a 带有 ExoPlayer 无法正确套用的 edit list：
 * 它会把音频采样的显示时间改成往回跳。渲染器遇到回退的时间戳会清空并 seek 回
 * 较早的位置，再往前播又撞上同一次回退，进度就在两个时间之间来回闪，页面跟着
 * 重组，声音再也走不过这个点。官方的处理是整段忽略 edit list
 * （[Mp4Extractor.FLAG_WORKAROUND_IGNORE_EDIT_LISTS]）。
 *
 * 代价是 AAC 靠 edit list 裁掉的那几十毫秒编码延迟会留在片头。比中途停播轻得多，
 * 而且只影响 MP4/FMP4，FLAC / MP3 / 本地 file 的解封装路径不变。
 */
@UnstableApi
object PlaybackExtractors {

    fun newFactory(): DefaultExtractorsFactory =
        DefaultExtractorsFactory()
            .setMp4ExtractorFlags(Mp4Extractor.FLAG_WORKAROUND_IGNORE_EDIT_LISTS)
            .setFragmentedMp4ExtractorFlags(FragmentedMp4Extractor.FLAG_WORKAROUND_IGNORE_EDIT_LISTS)
}
