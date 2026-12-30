package com.luckylearning.windtone.playback

/**
 * 进入场景前的**整包快照**（音效 + 睡眠剩余）。
 *
 * 退出场景时还原；坏格式按「无快照」处理（保住现状）。
 * 字段用单元分隔符，纯 JVM 可测，不引入 JSON。
 *
 * 编码：`v2` + 9 个字段（enabled / presetId / bands / bass / virtual /
 * loudness / reverbId / schemeId / sleepMs）。
 */
object SceneStash {

    private const val FIELD = '\u001f'
    private const val VERSION = "v2"
    private const val FIELD_COUNT = 10 // version + 9

    data class Snapshot(
        val enabled: Boolean,
        val presetId: String,
        val bandsCsv: String,
        val bass: Int,
        val virtual: Int,
        val loudness: Int,
        val reverbId: String,
        /** 进场景前手机/车载当前方案 id（空 = 没选方案） */
        val schemeId: String,
        /** 进场景时睡眠定时剩余毫秒；0 = 当时未开 */
        val sleepRemainingMs: Long,
    )

    fun encode(snap: Snapshot): String = listOf(
        VERSION,
        if (snap.enabled) "1" else "0",
        snap.presetId,
        snap.bandsCsv,
        snap.bass.toString(),
        snap.virtual.toString(),
        snap.loudness.toString(),
        snap.reverbId,
        snap.schemeId,
        snap.sleepRemainingMs.toString(),
    ).joinToString(FIELD.toString())

    fun decode(raw: String): Snapshot? {
        if (raw.isBlank()) return null
        val f = raw.split(FIELD)
        if (f.size != FIELD_COUNT || f[0] != VERSION) return null
        val enabled = when (f[1]) {
            "0" -> false
            "1" -> true
            else -> return null
        }
        val bass = f[4].toIntOrNull() ?: return null
        val virtual = f[5].toIntOrNull() ?: return null
        val loudness = f[6].toIntOrNull() ?: return null
        val sleep = f[9].toLongOrNull() ?: return null
        return Snapshot(
            enabled = enabled,
            presetId = f[2],
            bandsCsv = f[3],
            bass = bass,
            virtual = virtual,
            loudness = loudness,
            reverbId = f[7],
            schemeId = f[8],
            sleepRemainingMs = sleep.coerceAtLeast(0L),
        )
    }
}
