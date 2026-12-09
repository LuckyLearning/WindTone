package com.luckylearning.windtone.data

import com.luckylearning.windtone.R

/**
 * 音源场景标识：**只用于收听报告分桶与统计**，不是设置项，也不再决定导航。
 *
 * 统一播放器后（2026-12-08）抽屉与内容页由 `LxBackStack` 唯一决定，
 * 「音源模式下拉框」已删除。这里的三档仍要保留：报告要能区分本机 / 云盘 / 洛雪的收听时长。
 */
enum class SourceMode {
    /** 本机曲库（默认） */
    LOCAL,

    /** 阿里云盘 */
    CLOUD,

    /** 洛雪源（自定义源脚本 + 内置搜索） */
    LX,
    ;

}

/**
 * 收听报告的查看范围：全部合并 + 三种音源各自单看。
 *
 * 与 [SourceMode] 分开是因为报告多一个「全部」档，且它不写入任何偏好——
 * 只是当前这一屏的筛选，退出报告就回到默认。
 */
enum class ReportFilter {
    ALL, LOCAL, LX, CLOUD;

    fun labelRes(): Int = when (this) {
        ALL -> R.string.online_filter_all
        LOCAL -> R.string.source_mode_local
        LX -> R.string.source_mode_lx
        CLOUD -> R.string.source_mode_cloud
    }

    /** listen_log 的 source 列取值；ALL 表示不按来源过滤 */
    val sourceName: String? get() = when (this) {
        ALL -> null
        LOCAL -> SourceMode.LOCAL.name
        LX -> SourceMode.LX.name
        CLOUD -> SourceMode.CLOUD.name
    }
}
