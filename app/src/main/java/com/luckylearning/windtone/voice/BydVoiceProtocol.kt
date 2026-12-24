package com.luckylearning.windtone.voice

import kotlin.math.max

/**
 * 车机语音（比亚迪小迪 / 酷我车机）广播协议解析。
 *
 * 背景：比亚迪 DiLink 的默认音乐应用发现机制只看白名单包名（见 build.gradle.kts 的
 * `-PbydIot=true` 构建），而语音指令则通过两套并行的广播协议下发：
 *
 *  1. 比亚迪小迪原生：`com.byd.action.AUTOVOICE_*`，点歌参数是
 *     `EXTRA_KEYWORDS_SEARCH` / `EXTRA_ARTIST_SEARCH`；
 *  2. 酷我车机协议：`cn.kuwo.kwmusicauto.action.*`，实测 DiLink 主要走这条，
 *     点歌参数键名在车机不同版本间不统一（`name` / `keyword` / `songName` …），
 *     所以按候选表依次取、并回退到「第一个非系统字符串 extra」。
 *
 * 本文件只做**纯解析**（action + extras → [VoiceCommand]），不碰 Android 广播与播放器，
 * 方便单元测试钉住键名、前缀与映射关系；真正执行在 [BydVoiceExecutor]。
 */
enum class VoiceCommandType {
    /** 点歌：在本地曲库里按歌名 / 歌手搜索并起播 */
    SearchPlay,

    /** 继续 / 开始播放 */
    Play,

    /** 暂停 */
    Pause,

    /** 播放 / 暂停切换 */
    TogglePlay,

    Next,
    Previous,

    /** 播放「我的收藏」 */
    PlayFavorite,

    /** 随机播放曲库 */
    PlayRandom,

    /** 只打开应用界面，不改变播放状态 */
    OpenApp,
}

/**
 * 一条解析后的语音指令。
 *
 * [keyword] 是歌名 / 关键词，[artist] 是歌手（车机会分开下发）；[action] 保留原始广播
 * action，只用于日志与调试面板，执行逻辑不依赖它。
 */
data class VoiceCommand(
    val type: VoiceCommandType,
    val keyword: String? = null,
    val artist: String? = null,
    val action: String? = null,
)

object BydVoiceProtocol {

    // ---------------------------------------------------------------- 酷我车机协议

    const val ACTION_KUWO_SEARCH_MUSIC = "cn.kuwo.kwmusicauto.action.SEARCH_MUSIC"
    const val ACTION_KUWO_PLAY_MUSIC = "cn.kuwo.kwmusicauto.action.PLAY_MUSIC"
    const val ACTION_KUWO_SEARCH_AND_PLAY_BY_SONGLISTID =
        "cn.kuwo.kwmusicauto.action.SEARCH_AND_PLAY_MUSIC_BY_SONGLISTID"
    const val ACTION_KUWO_PLAY_ALBUM = "cn.kuwo.kwmusicauto.action.PLAY_ALBUM"
    const val ACTION_KUWO_RANDOM_PLAY = "cn.kuwo.kwmusicauto.action.RANDOM_PLAY_MUSIC"
    const val ACTION_KUWO_START_APP = "cn.kuwo.kwmusicauto.action.STARTAPP"
    const val ACTION_KUWO_JUMP = "cn.kuwo.kwmusicauto.action.JUMP"
    const val ACTION_KUWO_PLAY_MUSIC_INDEX = "cn.kuwo.kwmusicauto.action.PLAY_MUSIC_INDEX"
    const val ACTION_KUWO_PLAY_MUSIC_BY_TYPE = "cn.kuwo.kwmusicauto.action.PLAY_MUSIC_BY_TYPE"
    const val ACTION_KUWO_PAGE_OPERATION = "cn.kuwo.kwmusicauto.action.PAGE_OPERATION"
    const val ACTION_KUWO_MEDIA_BUTTON = "cn.kuwo.kwmusicauto.action.MEDIA_BUTTON"
    const val ACTION_KUWO_OPEN_FAVORITE = "cn.kuwo.kwmusicauto.action.OPEN_FAVORITE_MUSIC"
    const val ACTION_KUWO_PLAY_ALL_MUSIC = "cn.kuwo.kwmusicauto.action.vip.PLAY_ALL_MUSIC"
    const val ACTION_KUWO_CAR_ACTIONS = "cn.kuwo.music.car.actions"

    // ---------------------------------------------------------------- 比亚迪小迪原生协议

    const val ACTION_BYD_SEARCH = "com.byd.action.AUTOVOICE_SEARCH"
    const val ACTION_BYD_SEARCH_PLUS = "com.byd.action.AUTOVOICE_SEARCH_PLUS"
    const val ACTION_BYD_PLAY_RANDOM = "com.byd.action.AUTOVOICE_PLAY_RANDOM"
    const val ACTION_BYD_PLAY_FAVORITE = "com.byd.action.AUTOVOICE_PLAY_FAVORITE"
    const val ACTION_BYD_PLAY_LATELY = "com.byd.action.AUTOVOICE_PLAY_LATELY"
    const val ACTION_BYD_PLAY_DOWNLOAD = "com.byd.action.AUTOVOICE_PLAY_DOWNLOAD"
    const val ACTION_BYD_RECOMMEND = "com.byd.action.AUTOVOICE_RECOMMEND"
    const val ACTION_BYD_JUMP_TO = "com.byd.action.AUTOVOICE_JUMP_TO"

    /** 小迪点歌下发的歌名 / 歌手键名 */
    const val EXTRA_BYD_KEYWORDS = "EXTRA_KEYWORDS_SEARCH"
    const val EXTRA_BYD_ARTIST = "EXTRA_ARTIST_SEARCH"

    /** 酷我 `MEDIA_BUTTON` 广播里携带按键语义的键名 */
    const val EXTRA_KUWO_MEDIA_COMMAND = "EXTRA"

    /** 需要接收的全部广播 action；Manifest 的 receiver / relay 必须与之保持一致。 */
    val ALL_ACTIONS: List<String> = listOf(
        ACTION_KUWO_SEARCH_MUSIC,
        ACTION_KUWO_PLAY_MUSIC,
        ACTION_KUWO_SEARCH_AND_PLAY_BY_SONGLISTID,
        ACTION_KUWO_PLAY_ALBUM,
        ACTION_KUWO_RANDOM_PLAY,
        ACTION_KUWO_START_APP,
        ACTION_KUWO_JUMP,
        ACTION_KUWO_PLAY_MUSIC_INDEX,
        ACTION_KUWO_PLAY_MUSIC_BY_TYPE,
        ACTION_KUWO_PAGE_OPERATION,
        ACTION_KUWO_MEDIA_BUTTON,
        ACTION_KUWO_OPEN_FAVORITE,
        ACTION_KUWO_PLAY_ALL_MUSIC,
        ACTION_KUWO_CAR_ACTIONS,
        ACTION_BYD_SEARCH,
        ACTION_BYD_SEARCH_PLUS,
        ACTION_BYD_PLAY_RANDOM,
        ACTION_BYD_PLAY_FAVORITE,
        ACTION_BYD_PLAY_LATELY,
        ACTION_BYD_PLAY_DOWNLOAD,
        ACTION_BYD_RECOMMEND,
        ACTION_BYD_JUMP_TO,
    )

    private val SEARCH_ACTIONS = setOf(
        ACTION_KUWO_SEARCH_MUSIC,
        ACTION_KUWO_PLAY_MUSIC,
        ACTION_KUWO_SEARCH_AND_PLAY_BY_SONGLISTID,
        ACTION_KUWO_PLAY_ALBUM,
        ACTION_KUWO_PLAY_MUSIC_INDEX,
        ACTION_KUWO_PLAY_MUSIC_BY_TYPE,
    )

    private val OPEN_APP_ACTIONS = setOf(
        ACTION_KUWO_START_APP,
        ACTION_KUWO_JUMP,
        ACTION_KUWO_PAGE_OPERATION,
    )

    private val CONTINUE_PLAY_ACTIONS = setOf(
        ACTION_BYD_PLAY_LATELY,
        ACTION_BYD_PLAY_DOWNLOAD,
        ACTION_BYD_RECOMMEND,
        ACTION_BYD_JUMP_TO,
        ACTION_KUWO_PLAY_ALL_MUSIC,
        ACTION_KUWO_CAR_ACTIONS,
    )

    /** 点歌关键词候选键（顺序即优先级）：小迪常见 `name`/`singer`，酷我不同版本键名不一。 */
    private val QUERY_KEYS = listOf(
        "keyword", "query", "songname", "songName", "song", "name",
        "value", "content", "key", "search", "title", "word", "searchKey",
    )

    /** 歌手候选键 */
    private val SINGER_KEYS = listOf(
        "singer", "singerName", "singername", "singer_name", "singers",
        "artist", "artistName", "artist_name", "artists",
        "albumArtist", "album_artist",
    )

    /** 口语指令前缀（长的在前，避免「播放一下」只被剥掉「播放」）。 */
    private val PLAY_PREFIXES = listOf(
        "给我播放", "帮我播放", "播放一下", "播放歌曲", "请播放", "我要听", "我想听",
        "来一首", "放一首", "播放", "来首", "放首", "想听", "听听", "来听",
    )
    private val EN_PLAY_PREFIXES = listOf("play:", "play ", "song ", "search ")

    fun isSupported(action: String?): Boolean = action != null && action in ALL_ACTIONS

    /**
     * 把广播 action + extras 解析成统一指令。
     *
     * 返回 `null` 表示「这条广播与本应用无关 / 缺少可执行的语义」，调用方直接忽略。
     */
    fun parse(action: String?, extras: Map<String, Any?>? = null): VoiceCommand? {
        if (action == null) return null
        when (action) {
            // ---------------- 小迪原生：点歌
            ACTION_BYD_SEARCH, ACTION_BYD_SEARCH_PLUS -> {
                val keyword = cleanKeyword(stringOf(extras, EXTRA_BYD_KEYWORDS))
                val artist = trimSinger(stringOf(extras, EXTRA_BYD_ARTIST))
                return when {
                    !keyword.isNullOrEmpty() -> VoiceCommand(VoiceCommandType.SearchPlay, keyword, artist, action)
                    artist != null -> VoiceCommand(VoiceCommandType.SearchPlay, keyword = null, artist = artist, action = action)
                    // 小迪打开音乐页时也可能发 SEARCH 但无参数：按「打开应用」处理
                    else -> VoiceCommand(VoiceCommandType.OpenApp, action = action)
                }
            }

            // ---------------- 小迪原生：收藏 / 随机 / 继续
            ACTION_BYD_PLAY_FAVORITE, ACTION_KUWO_OPEN_FAVORITE ->
                return VoiceCommand(VoiceCommandType.PlayFavorite, action = action)

            ACTION_BYD_PLAY_RANDOM, ACTION_KUWO_RANDOM_PLAY ->
                return VoiceCommand(VoiceCommandType.PlayRandom, action = action)

            in CONTINUE_PLAY_ACTIONS -> return VoiceCommand(VoiceCommandType.Play, action = action)

            // ---------------- 酷我：点歌
            in SEARCH_ACTIONS -> {
                val keyword = extractQuery(extras)
                val artist = extractSinger(extras)
                return when {
                    !keyword.isNullOrEmpty() -> VoiceCommand(VoiceCommandType.SearchPlay, keyword, artist, action)
                    artist != null -> VoiceCommand(VoiceCommandType.SearchPlay, keyword = null, artist = artist, action = action)
                    else -> VoiceCommand(VoiceCommandType.OpenApp, action = action)
                }
            }

            // ---------------- 酷我：打开应用
            in OPEN_APP_ACTIONS -> return VoiceCommand(VoiceCommandType.OpenApp, action = action)

            // ---------------- 酷我：媒体键（播放 / 暂停 / 切歌）
            ACTION_KUWO_MEDIA_BUTTON -> {
                val cmd = stringOf(extras, EXTRA_KUWO_MEDIA_COMMAND)?.trim()?.uppercase() ?: return null
                val type = when (cmd) {
                    "MEDIA_NEXT", "MEDIA_NEXT_TRACK" -> VoiceCommandType.Next
                    "MEDIA_PRE", "MEDIA_PREV", "MEDIA_PREVIOUS" -> VoiceCommandType.Previous
                    "MEDIA_PLAY" -> VoiceCommandType.Play
                    "MEDIA_PAUSE" -> VoiceCommandType.Pause
                    "MEDIA_PLAY_PAUSE", "MEDIA_TOGGLE" -> VoiceCommandType.TogglePlay
                    else -> return null
                }
                return VoiceCommand(type, action = action)
            }
        }
        return null
    }

    /** 清理口语关键词：trim、剥掉「播放 / 我想听」等前缀、去掉成对包裹的引号。 */
    fun cleanKeyword(raw: String?): String? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        val stripped = stripPlayPrefix(s)
        val unquoted = stripQuotes(stripped)
        return unquoted.trim().takeIf { it.isNotEmpty() }
    }

    /** 剥掉口语前缀（「播放周杰伦的稻香」→「周杰伦的稻香」）。 */
    fun stripPlayPrefix(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return s
        for (prefix in PLAY_PREFIXES) {
            if (s.startsWith(prefix) && s.length >= prefix.length) {
                return s.substring(prefix.length).trim()
            }
        }
        val lower = s.lowercase()
        for (prefix in EN_PLAY_PREFIXES) {
            if (lower.startsWith(prefix) && s.length >= prefix.length) {
                return s.substring(prefix.length).trim()
            }
        }
        return s
    }

    /** 从 extras 里按候选键提取点歌关键词；都取不到时退到第一个非系统的字符串 extra。 */
    fun extractQuery(extras: Map<String, Any?>?): String? {
        if (extras.isNullOrEmpty()) return null
        for (key in QUERY_KEYS) {
            if (!extras.containsKey(key)) continue
            val raw = extras[key]?.toString()?.trim().orEmpty()
            if (raw.isNotEmpty()) {
                val cleaned = cleanKeyword(raw)
                if (!cleaned.isNullOrEmpty()) return cleaned
            }
        }
        for ((key, value) in extras) {
            if (isSystemExtra(key)) continue
            if (value !is String) continue
            val s = value.trim()
            if (s.isEmpty() || isSystemValue(s)) continue
            // 跳过纯歌手字段：query 缺省时由 extractSinger 兜底，别把歌手当歌名
            if (key in SINGER_KEYS) continue
            val cleaned = cleanKeyword(s)
            if (!cleaned.isNullOrEmpty()) return cleaned
        }
        return null
    }

    /** 从 extras 里按候选键提取歌手。 */
    fun extractSinger(extras: Map<String, Any?>?): String? {
        if (extras.isNullOrEmpty()) return null
        for (key in SINGER_KEYS) {
            val s = stringOf(extras, key)?.trim().orEmpty()
            if (s.isNotEmpty()) return s
        }
        return null
    }

    fun trimSinger(raw: String?): String? = raw?.trim()?.takeIf { it.isNotEmpty() }

    private fun stringOf(extras: Map<String, Any?>?, key: String): String? {
        val v = extras?.get(key) ?: return null
        return v.toString().trim().takeIf { it.isNotEmpty() }
    }

    private fun isSystemExtra(key: String): Boolean =
        key == "android.intent.extra.TEXT" || key.startsWith("android.")

    private fun isSystemValue(value: String): Boolean =
        value.startsWith("cn.kuwo") || value.startsWith("com.kuwo") || value.startsWith("http")

    private fun stripQuotes(raw: String): String {
        var s = raw.trim()
        val pairs = listOf('"' to '"', '\'' to '\'', '“' to '”', '‘' to '’', '「' to '」', '《' to '》')
        for ((left, right) in pairs) {
            if (s.length >= 2 && s.first() == left && s.last() == right) {
                s = s.substring(1, s.length - 1).trim()
            }
        }
        return s
    }

    /** 供调试面板展示用：截断过长的 extra 值，避免日志被大对象刷屏。 */
    fun summarizeExtras(extras: Map<String, Any?>?): String {
        if (extras.isNullOrEmpty()) return ""
        return extras.entries.joinToString(" | ") { (k, v) ->
            val text = v?.toString().orEmpty()
            val shown = if (text.length > max(0, 80)) text.take(80) + "…" else text
            "$k=$shown"
        }
    }
}
