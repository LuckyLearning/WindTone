package com.luckylearning.windtone.playback

/**
 * 扫描落库时「空结果要不要把整库标成丢失」的判定。
 *
 * 车机刚开机时 MediaStore / 外置存储经常还没就绪，自动扫描会得到空列表。
 * 若此时按「本轮没见到」把全部本地歌标成 missingSince，随后断点续播按主键回表
 * 会把上次队列全部滤掉，表现为重启后队列和歌都没了。
 *
 * 手动扫描得到空结果仍按原口径软删：那是用户主动刷新后的真实空库。
 */
internal object ScanPersistPolicy {

    /**
     * @param autoScan 是否冷启动 / 热插拔触发的自动扫描
     * @param scannedCount 本轮扫描到的本地歌曲数
     * @param previousVisibleLocalCount 扫描前库里仍可见的本地歌曲数
     */
    fun shouldKeepLibraryOnEmptyScan(
        autoScan: Boolean,
        scannedCount: Int,
        previousVisibleLocalCount: Int,
    ): Boolean = autoScan && scannedCount == 0 && previousVisibleLocalCount > 0
}
