package com.luckylearning.windtone.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 车机语音协议解析：钉住小迪原生协议与酷我协议的 action 映射、参数候选键与前缀清理。
 * 这些字符串写错的表现都是「车上喊了没反应」，真机排查成本高，所以在纯 JVM 单测里全覆盖。
 */
class BydVoiceProtocolTest {

    @Test
    fun `小迪原生点歌解析歌名与歌手`() {
        val cmd = BydVoiceProtocol.parse(
            BydVoiceProtocol.ACTION_BYD_SEARCH,
            mapOf(
                BydVoiceProtocol.EXTRA_BYD_KEYWORDS to "稻香",
                BydVoiceProtocol.EXTRA_BYD_ARTIST to "周杰伦",
            ),
        )
        assertEquals(
            VoiceCommand(VoiceCommandType.SearchPlay, "稻香", "周杰伦", BydVoiceProtocol.ACTION_BYD_SEARCH),
            cmd,
        )
    }

    @Test
    fun `小迪点歌关键词会剥掉播放前缀与引号`() {
        val cmd = BydVoiceProtocol.parse(
            BydVoiceProtocol.ACTION_BYD_SEARCH_PLUS,
            mapOf(
                BydVoiceProtocol.EXTRA_BYD_KEYWORDS to "播放一下 《稻香》",
                BydVoiceProtocol.EXTRA_BYD_ARTIST to " 周杰伦 ",
            ),
        )
        assertEquals(VoiceCommandType.SearchPlay, cmd?.type)
        assertEquals("稻香", cmd?.keyword)
        assertEquals("周杰伦", cmd?.artist)
    }

    @Test
    fun `小迪只给歌手时按歌手搜索`() {
        val cmd = BydVoiceProtocol.parse(
            BydVoiceProtocol.ACTION_BYD_SEARCH,
            mapOf(BydVoiceProtocol.EXTRA_BYD_ARTIST to "周杰伦"),
        )
        assertEquals(VoiceCommand(VoiceCommandType.SearchPlay, null, "周杰伦", BydVoiceProtocol.ACTION_BYD_SEARCH), cmd)
    }

    @Test
    fun `小迪搜索没有任何参数时退化为打开应用`() {
        val cmd = BydVoiceProtocol.parse(BydVoiceProtocol.ACTION_BYD_SEARCH, emptyMap())
        assertEquals(VoiceCommandType.OpenApp, cmd?.type)
    }

    @Test
    fun `酷我点歌按候选键解析 name 与 singer`() {
        val cmd = BydVoiceProtocol.parse(
            BydVoiceProtocol.ACTION_KUWO_SEARCH_MUSIC,
            mapOf("name" to "稻香", "singer" to "周杰伦"),
        )
        assertEquals(VoiceCommand(VoiceCommandType.SearchPlay, "稻香", "周杰伦", BydVoiceProtocol.ACTION_KUWO_SEARCH_MUSIC), cmd)
    }

    @Test
    fun `酷我点歌支持 songName 与 artistName 等别名`() {
        val cmd = BydVoiceProtocol.parse(
            BydVoiceProtocol.ACTION_KUWO_PLAY_MUSIC,
            mapOf("songName" to "播放 晴天", "artistName" to "周杰伦"),
        )
        assertEquals(VoiceCommandType.SearchPlay, cmd?.type)
        assertEquals("晴天", cmd?.keyword)
        assertEquals("周杰伦", cmd?.artist)
    }

    @Test
    fun `酷我点歌未知键时回退到第一个非系统字符串`() {
        val cmd = BydVoiceProtocol.parse(
            BydVoiceProtocol.ACTION_KUWO_PLAY_ALBUM,
            mapOf(
                "android.intent.extra.TEXT" to "这不是歌名",
                "foo" to "七里香",
                "singer_name" to "周杰伦",
            ),
        )
        assertEquals("七里香", cmd?.keyword)
        assertEquals("周杰伦", cmd?.artist)
    }

    @Test
    fun `酷我点歌优先候选键且忽略系统键与系统值`() {
        // 只有系统键 / URL 值时不应被当成歌名
        val onlySystem = BydVoiceProtocol.parse(
            BydVoiceProtocol.ACTION_KUWO_SEARCH_MUSIC,
            mapOf(
                "android.intent.extra.TEXT" to "夜曲",
                "callback" to "https://example.com/song",
                "from" to "cn.kuwo.kwmusicauto",
            ),
        )
        assertEquals(VoiceCommandType.OpenApp, onlySystem?.type)

        // 候选键优先于未知键
        val preferred = BydVoiceProtocol.parse(
            BydVoiceProtocol.ACTION_KUWO_PLAY_MUSIC,
            mapOf("foo" to "不相关", "keyword" to "稻香", "artist" to "周杰伦"),
        )
        assertEquals("稻香", preferred?.keyword)
        assertEquals("周杰伦", preferred?.artist)
    }

    @Test
    fun `酷我只给歌手时按歌手搜索`() {
        val cmd = BydVoiceProtocol.parse(
            BydVoiceProtocol.ACTION_KUWO_PLAY_MUSIC_BY_TYPE,
            mapOf("singers" to "周杰伦"),
        )
        assertEquals(VoiceCommand(VoiceCommandType.SearchPlay, null, "周杰伦", BydVoiceProtocol.ACTION_KUWO_PLAY_MUSIC_BY_TYPE), cmd)
    }

    @Test
    fun `酷我媒体键映射播放暂停与切歌`() {
        fun media(extra: String): VoiceCommandType? = BydVoiceProtocol.parse(
            BydVoiceProtocol.ACTION_KUWO_MEDIA_BUTTON,
            mapOf("EXTRA" to extra),
        )?.type

        assertEquals(VoiceCommandType.Next, media("MEDIA_NEXT"))
        assertEquals(VoiceCommandType.Previous, media("MEDIA_PRE"))
        assertEquals(VoiceCommandType.Previous, media("MEDIA_PREVIOUS"))
        assertEquals(VoiceCommandType.Play, media("MEDIA_PLAY"))
        assertEquals(VoiceCommandType.Pause, media("MEDIA_PAUSE"))
        assertEquals(VoiceCommandType.TogglePlay, media("MEDIA_PLAY_PAUSE"))
        assertEquals(VoiceCommandType.TogglePlay, media(" media_play_pause "))
        assertNull(media("UNKNOWN"))
        assertNull(BydVoiceProtocol.parse(BydVoiceProtocol.ACTION_KUWO_MEDIA_BUTTON, emptyMap()))
    }

    @Test
    fun `打开应用类指令`() {
        for (action in listOf(
            BydVoiceProtocol.ACTION_KUWO_START_APP,
            BydVoiceProtocol.ACTION_KUWO_JUMP,
            BydVoiceProtocol.ACTION_KUWO_PAGE_OPERATION,
        )) {
            assertEquals(VoiceCommandType.OpenApp, BydVoiceProtocol.parse(action, emptyMap())?.type)
        }
    }

    @Test
    fun `收藏与随机播放指令`() {
        assertEquals(
            VoiceCommandType.PlayFavorite,
            BydVoiceProtocol.parse(BydVoiceProtocol.ACTION_BYD_PLAY_FAVORITE, emptyMap())?.type,
        )
        assertEquals(
            VoiceCommandType.PlayFavorite,
            BydVoiceProtocol.parse(BydVoiceProtocol.ACTION_KUWO_OPEN_FAVORITE, emptyMap())?.type,
        )
        assertEquals(
            VoiceCommandType.PlayRandom,
            BydVoiceProtocol.parse(BydVoiceProtocol.ACTION_BYD_PLAY_RANDOM, emptyMap())?.type,
        )
        assertEquals(
            VoiceCommandType.PlayRandom,
            BydVoiceProtocol.parse(BydVoiceProtocol.ACTION_KUWO_RANDOM_PLAY, emptyMap())?.type,
        )
    }

    @Test
    fun `继续播放类指令映射到 Play`() {
        for (action in listOf(
            BydVoiceProtocol.ACTION_BYD_PLAY_LATELY,
            BydVoiceProtocol.ACTION_BYD_PLAY_DOWNLOAD,
            BydVoiceProtocol.ACTION_BYD_RECOMMEND,
            BydVoiceProtocol.ACTION_BYD_JUMP_TO,
            BydVoiceProtocol.ACTION_KUWO_PLAY_ALL_MUSIC,
            BydVoiceProtocol.ACTION_KUWO_CAR_ACTIONS,
        )) {
            assertEquals(action, VoiceCommandType.Play, BydVoiceProtocol.parse(action, emptyMap())?.type)
        }
    }

    @Test
    fun `未支持的 action 与空 action 均忽略`() {
        assertNull(BydVoiceProtocol.parse(null, emptyMap()))
        assertNull(BydVoiceProtocol.parse("com.example.UNKNOWN", mapOf("name" to "稻香")))
        assertFalse(BydVoiceProtocol.isSupported("android.intent.action.MAIN"))
    }

    @Test
    fun `ALL_ACTIONS 无重复且全部被识别`() {
        val all = BydVoiceProtocol.ALL_ACTIONS
        assertEquals(all.size, all.toSet().size)
        assertEquals(22, all.size)
        for (action in all) {
            assertTrue(action, BydVoiceProtocol.isSupported(action))
            val extras = if (action == BydVoiceProtocol.ACTION_KUWO_MEDIA_BUTTON) {
                mapOf("EXTRA" to "MEDIA_PLAY_PAUSE")
            } else {
                emptyMap()
            }
            assertTrue(action, BydVoiceProtocol.parse(action, extras) != null)
        }
    }

    @Test
    fun `口语前缀与引号清理`() {
        assertEquals("稻香", BydVoiceProtocol.cleanKeyword("播放稻香"))
        assertEquals("稻香", BydVoiceProtocol.cleanKeyword("我想听《稻香》"))
        assertEquals("稻香", BydVoiceProtocol.cleanKeyword("play 稻香"))
        assertEquals("周杰伦的稻香", BydVoiceProtocol.cleanKeyword("请播放周杰伦的稻香"))
        // 英文前缀大小写不敏感：PLAY 被剥离；PLAYLIST 不是 "play " 前缀，保持原样
        assertEquals("测试", BydVoiceProtocol.cleanKeyword("PLAY 测试"))
        assertEquals("PLAYLIST 歌单", BydVoiceProtocol.cleanKeyword("PLAYLIST 歌单"))
        assertNull(BydVoiceProtocol.cleanKeyword("   "))
        assertNull(BydVoiceProtocol.cleanKeyword("播放"))
    }
}
