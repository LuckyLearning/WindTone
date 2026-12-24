package com.luckylearning.windtone.data

import java.text.Normalizer
import java.util.Locale

/**
 * 「不喜欢」的唯一业务身份：规范化后的歌名 + 歌手。
 *
 * 匹配口径（产品方案 §4.1）：
 * - 只使用歌曲标题元数据与歌曲歌手元数据，两个字段缺一不可；
 * - 不使用专辑、专辑艺术家、文件名、来源平台、平台 ID、媒体 ID、文件路径或时长；
 * - 规范化只处理格式差异：首尾空白、Unicode NFC、常见全角/半角空格、英文大小写、连续空白；
 * - 保留有语义的版本后缀（Live / Remix / 现场版），多歌手按完整字符串整体比较，不重排；
 * - 不做拼音、别名、编辑距离或语义模糊匹配。
 *
 * 该对象是不可变值对象，规范化只在当前 MediaItem 身份变化或用户执行标记时计算一次，
 * 随后沿 Repository / StateFlow 传递，不在播放进度或 Compose 重组中重复构造。
 */
data class DislikeIdentity(
    val normalizedTitle: String,
    val normalizedArtist: String,
) {
    companion object {
        private val WHITESPACE = Regex("\\s+")
        private val SPACE_LIKE = Regex("[\\u00A0\\u1680\\u180E\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000]")
        private val UNKNOWN_ARTISTS = setOf("<unknown>", "未知歌手")

        /** 歌名或歌手为空（含未知歌手占位）时返回 null：不允许构建半成品键。 */
        fun of(title: String?, artist: String?): DislikeIdentity? {
            val t = normalize(title)
            val a = normalize(artist)
            if (t.isEmpty() || a.isEmpty()) return null
            return DislikeIdentity(t, a)
        }

        /** 统一格式差异，不做任何语义删改。 */
        fun normalize(raw: String?): String {
            if (raw == null) return ""
            val nfc = Normalizer.normalize(raw, Normalizer.Form.NFC)
            val spaced = SPACE_LIKE.replace(nfc, " ")
            val folded = WHITESPACE.replace(spaced.trim().lowercase(Locale.ROOT), " ")
            return folded.takeIf { it !in UNKNOWN_ARTISTS }.orEmpty()
        }
    }
}
