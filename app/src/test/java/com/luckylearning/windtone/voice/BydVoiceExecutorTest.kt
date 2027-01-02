package com.luckylearning.windtone.voice

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 语音指令执行器：验证指令分派、点歌排序起播、收藏 / 随机、2 秒去重与未找到提示。
 */
class BydVoiceExecutorTest {

    private data class Track(val title: String, val artist: String)

    private class FakeActions : BydVoiceActions<Track> {
        val queued = mutableListOf<Pair<List<Track>, Int>>()
        var shuffled: List<Track>? = null
        var plays = 0
        var pauses = 0
        var toggles = 0
        var nexts = 0
        var previouses = 0
        var opens = 0

        override fun playQueue(queue: List<Track>, startIndex: Int) {
            queued += queue to startIndex
        }

        override fun playShuffled(songs: List<Track>) {
            shuffled = songs
        }

        override fun play() {
            plays++
        }

        override fun pause() {
            pauses++
        }

        override fun togglePlay() {
            toggles++
        }

        override fun next() {
            nexts++
        }

        override fun previous() {
            previouses++
        }

        override fun openApp() {
            opens++
        }
    }

    private val library = listOf(
        Track("稻香", "周杰伦"),
        Track("稻香", "翻唱歌手"),
        Track("晴天", "周杰伦"),
    )
    private val favorites = listOf(Track("七里香", "周杰伦"))

    private fun build(
        actions: FakeActions = FakeActions(),
        corpus: suspend () -> List<Track> = { library },
        favorites: suspend () -> List<Track> = { this.favorites },
        onlineSearch: (suspend (keyword: String?, artist: String?) -> List<Track>)? = null,
        now: () -> Long = { 1_000L },
        logs: MutableList<String> = mutableListOf(),
        notFound: MutableList<String> = mutableListOf(),
    ): BydVoiceExecutor<Track> = BydVoiceExecutor(
        actions = actions,
        corpus = corpus,
        favorites = favorites,
        titleOf = Track::title,
        artistOf = Track::artist,
        onlineSearch = onlineSearch,
        now = now,
        onLog = { logs += it },
        onNotFound = { notFound += it },
    )

    @Test
    fun `点歌按歌手约束排序并从第一首起播`() = runBlocking {
        val actions = FakeActions()
        build(actions).execute(VoiceCommand(VoiceCommandType.SearchPlay, "稻香", "周杰伦"))

        assertEquals(1, actions.queued.size)
        val (queue, index) = actions.queued.single()
        assertEquals(0, index)
        assertEquals(2, queue.size)
        assertEquals(Track("稻香", "周杰伦"), queue.first())
    }

    @Test
    fun `点歌无命中时回调未找到且不起播`() = runBlocking {
        val actions = FakeActions()
        val notFound = mutableListOf<String>()
        build(actions, notFound = notFound).execute(VoiceCommand(VoiceCommandType.SearchPlay, "不存在", "无人"))

        assertTrue(actions.queued.isEmpty())
        assertEquals(listOf("不存在"), notFound)
    }

    @Test
    fun `本地命中时不会触发在线搜索`() = runBlocking {
        val actions = FakeActions()
        var onlineCalls = 0
        build(
            actions,
            onlineSearch = { _, _ ->
                onlineCalls++
                listOf(Track("在线翻唱", "某人"))
            },
        ).execute(VoiceCommand(VoiceCommandType.SearchPlay, "稻香", "周杰伦"))

        assertEquals("本地有结果时不应请求在线", 0, onlineCalls)
        assertEquals("稻香", actions.queued.single().first.first().title)
    }

    @Test
    fun `本地未命中时走在线搜索并起播`() = runBlocking {
        val actions = FakeActions()
        val logs = mutableListOf<String>()
        val notFound = mutableListOf<String>()
        var seenKeyword: String? = null
        var seenArtist: String? = null
        val onlineHits = listOf(Track("天地龙鳞", "王力宏"), Track("天地龙鳞 (Live)", "王力宏"))
        build(
            actions,
            onlineSearch = { kw, ar ->
                seenKeyword = kw
                seenArtist = ar
                onlineHits
            },
            logs = logs,
            notFound = notFound,
        ).execute(VoiceCommand(VoiceCommandType.SearchPlay, "天地龙鳞", "王力宏"))

        assertEquals("天地龙鳞", seenKeyword)
        assertEquals("王力宏", seenArtist)
        assertEquals(onlineHits, actions.queued.single().first)
        assertEquals(0, actions.queued.single().second)
        assertTrue(notFound.isEmpty())
        assertTrue(logs.any { it.contains("在线匹配 2 首") })
    }

    @Test
    fun `只给歌手时也把歌手传给在线搜索`() = runBlocking {
        val actions = FakeActions()
        var seenKeyword: String? = "unset"
        var seenArtist: String? = null
        build(
            actions,
            onlineSearch = { kw, ar ->
                seenKeyword = kw
                seenArtist = ar
                listOf(Track("老男孩", "筷子兄弟"))
            },
        ).execute(VoiceCommand(VoiceCommandType.SearchPlay, keyword = null, artist = "筷子兄弟"))

        assertNull(seenKeyword)
        assertEquals("筷子兄弟", seenArtist)
        assertEquals(listOf("老男孩"), actions.queued.single().first.map { it.title })
    }

    @Test
    fun `在线也没命中时回调未找到且不起播`() = runBlocking {
        val actions = FakeActions()
        val notFound = mutableListOf<String>()
        val logs = mutableListOf<String>()
        build(
            actions,
            onlineSearch = { _, _ -> emptyList() },
            logs = logs,
            notFound = notFound,
        ).execute(VoiceCommand(VoiceCommandType.SearchPlay, "不存在", "无人"))

        assertTrue(actions.queued.isEmpty())
        assertEquals(listOf("不存在"), notFound)
        assertTrue(logs.any { it.contains("本地未命中") })
        assertTrue(logs.any { it.contains("未找到") })
    }

    @Test
    fun `在线搜索抛异常时按未找到处理不崩溃`() = runBlocking {
        val actions = FakeActions()
        val notFound = mutableListOf<String>()
        val logs = mutableListOf<String>()
        build(
            actions,
            onlineSearch = { _, _ -> throw IllegalStateException("网络断开") },
            logs = logs,
            notFound = notFound,
        ).execute(VoiceCommand(VoiceCommandType.SearchPlay, "夜曲", "周杰伦"))

        assertTrue(actions.queued.isEmpty())
        assertEquals(listOf("夜曲"), notFound)
        assertTrue(logs.any { it.contains("在线搜索异常") })
    }

    @Test
    fun `两秒内重复点歌只执行一次`() = runBlocking {
        val actions = FakeActions()
        var clock = 10_000L
        val executor = build(actions, now = { clock })
        val cmd = VoiceCommand(VoiceCommandType.SearchPlay, "稻香", "周杰伦")

        executor.execute(cmd)
        clock = 11_500L
        executor.execute(cmd)
        assertEquals("1.5s 内重复指令应被忽略", 1, actions.queued.size)

        // 超过 2 秒窗口后允许再次点歌
        clock = 12_100L
        executor.execute(cmd)
        assertEquals(2, actions.queued.size)
    }

    @Test
    fun `两秒内不同歌曲的点歌互不影响`() = runBlocking {
        val actions = FakeActions()
        val executor = build(actions, now = { 5_000L })

        executor.execute(VoiceCommand(VoiceCommandType.SearchPlay, "稻香", "周杰伦"))
        executor.execute(VoiceCommand(VoiceCommandType.SearchPlay, "晴天", "周杰伦"))
        assertEquals(2, actions.queued.size)
        assertEquals("晴天", actions.queued[1].first.first().title)
    }

    @Test
    fun `播放暂停切歌与打开应用分派到对应动作`() = runBlocking {
        val actions = FakeActions()
        val executor = build(actions)
        executor.execute(VoiceCommand(VoiceCommandType.Play))
        executor.execute(VoiceCommand(VoiceCommandType.Pause))
        executor.execute(VoiceCommand(VoiceCommandType.TogglePlay))
        executor.execute(VoiceCommand(VoiceCommandType.Next))
        executor.execute(VoiceCommand(VoiceCommandType.Previous))
        executor.execute(VoiceCommand(VoiceCommandType.OpenApp))

        assertEquals(1, actions.plays)
        assertEquals(1, actions.pauses)
        assertEquals(1, actions.toggles)
        assertEquals(1, actions.nexts)
        assertEquals(1, actions.previouses)
        assertEquals(1, actions.opens)
    }

    @Test
    fun `播放收藏用收藏列表起播且空收藏时提示`() = runBlocking {
        val actions = FakeActions()
        build(actions).execute(VoiceCommand(VoiceCommandType.PlayFavorite))
        assertEquals(favorites, actions.queued.single().first)

        val emptyActions = FakeActions()
        val notFound = mutableListOf<String>()
        build(emptyActions, favorites = { emptyList() }, notFound = notFound)
            .execute(VoiceCommand(VoiceCommandType.PlayFavorite))
        assertTrue(emptyActions.queued.isEmpty())
        assertEquals(listOf("我的收藏"), notFound)
    }

    @Test
    fun `随机播放用曲库全部歌曲且空曲库时提示`() = runBlocking {
        val actions = FakeActions()
        build(actions).execute(VoiceCommand(VoiceCommandType.PlayRandom))
        assertEquals(library, actions.shuffled)

        val emptyActions = FakeActions()
        val notFound = mutableListOf<String>()
        build(emptyActions, corpus = { emptyList() }, notFound = notFound)
            .execute(VoiceCommand(VoiceCommandType.PlayRandom))
        assertNull(emptyActions.shuffled)
        assertEquals(listOf("随机播放"), notFound)
    }

    @Test
    fun `点歌会记录执行日志`() = runBlocking {
        val logs = mutableListOf<String>()
        build(logs = logs).execute(VoiceCommand(VoiceCommandType.SearchPlay, "稻香", "周杰伦"))
        assertTrue(logs.isNotEmpty())
        assertTrue(logs.any { it.contains("起播") })
    }

    @Test
    fun `在线搜索被取消时取消异常必须原样抛出，不能当成未找到`() = runBlocking {
        val actions = FakeActions()
        val notFound = mutableListOf<String>()
        val executor = build(
            actions,
            onlineSearch = { _, _ -> throw kotlinx.coroutines.CancellationException("cancelled") },
            notFound = notFound,
        )
        var thrown: Throwable? = null
        try {
            executor.execute(VoiceCommand(VoiceCommandType.SearchPlay, "无人知晓", ""))
        } catch (t: Throwable) {
            thrown = t
        }
        assertTrue("取消异常应原样抛出（实际：$thrown）", thrown is kotlinx.coroutines.CancellationException)
        assertTrue("取消不是未找到：不应触发 notFound 提示", notFound.isEmpty())
        assertTrue(actions.queued.isEmpty())
    }

    @Test
    fun `缺少关键词与歌手时不执行也不报错`() = runBlocking {
        val actions = FakeActions()
        val notFound = mutableListOf<String>()
        build(actions, notFound = notFound).execute(VoiceCommand(VoiceCommandType.SearchPlay, null, null))
        assertTrue(actions.queued.isEmpty())
        assertTrue(notFound.isEmpty())
    }
}
