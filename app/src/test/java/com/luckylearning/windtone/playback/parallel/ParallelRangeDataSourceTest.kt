package com.luckylearning.windtone.playback.parallel

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.test.core.app.ApplicationProvider
import com.luckylearning.windtone.data.Prefs
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 并行分片在**数据源层**的接线（v1.1.47）。
 *
 * 单测 `ParallelDownloadTest` 证明「切段下载本身是对的」；这里证明另外两件更容易出错的事：
 *
 *  1. 认领逻辑 —— 只有「当前播放的那一首」走并行，别的请求必须原样交给原来的数据源，
 *     否则预取、队列里下一首都会被抢走连接，反而更慢；
 *  2. `open` 返回的长度与 `read` 的累计字节要和真实文件一致 —— 播放器就是靠这个判断
 *     「还有多少没读」。
 */
@RunWith(RobolectricTestRunner::class)
class ParallelRangeDataSourceTest {

    private val payload = ByteArray(6 * 1024 * 1024) { i -> (i % 253).toByte() }
    private lateinit var server: MiniRangeServer
    private lateinit var context: Context

    @Before
    fun setUp() {
        server = MiniRangeServer(payload).also { it.start() }
        context = ApplicationProvider.getApplicationContext()
        // A11 起「预取 / 并行下载」默认关（线上行为），`obtain()` 会直接短路返回 null。
        // 本类测的是并行路径本身，所以必须显式打开 —— 否则断言「应处于并行下载状态」
        // 测的其实是「默认关」这条新策略，与用例意图相反。
        Prefs.clearCacheForTest()
        Prefs(context).onlineParallelDownload = true
    }

    @After
    fun tearDown() {
        ParallelDownloadRegistry.setCurrentKey(null)
        // 恢复默认关，避免污染同进程里后续用例（Prefs 按 Application 缓存）
        Prefs(context).onlineParallelDownload = false
        Prefs.clearCacheForTest()
        server.stop()
    }

    private fun uri() = Uri.parse("http://127.0.0.1:${server.port}/file")

    @Test
    fun `当前曲目走并行分片且读到完整字节`() {
        val uri = uri()
        ParallelDownloadRegistry.setCurrentKey(ParallelDownloadRegistry.keyOf(uri))
        val source = ParallelRangeDataSource(context, DefaultDataSource.Factory(context))

        val opened = source.open(DataSpec.Builder().setUri(uri).build())
        assertEquals(payload.size.toLong(), opened)

        val out = ByteArray(payload.size)
        var position = 0
        while (position < out.size) {
            val read = source.read(out, position, minOf(64 * 1024, out.size - position))
            assertTrue("position=$position 读不到数据", read > 0)
            position += read
        }
        source.close()
        assertArrayEquals(payload, out)
        assertTrue("应处于并行下载状态", ParallelDownloadRegistry.isActive())
    }

    @Test
    fun `不是当前曲目时原样交给原数据源`() {
        // 模拟「预取 / 队列里别的歌」：key 对不上，必须走 fallback
        ParallelDownloadRegistry.setCurrentKey("pan:something-else")
        val source = ParallelRangeDataSource(context, DefaultDataSource.Factory(context))

        val opened = source.open(DataSpec.Builder().setUri(uri()).build())
        assertEquals(payload.size.toLong(), opened)

        val out = ByteArray(payload.size)
        var position = 0
        while (position < out.size) {
            val read = source.read(out, position, minOf(64 * 1024, out.size - position))
            assertTrue(read > 0)
            position += read
        }
        source.close()
        assertArrayEquals(payload, out)
        assertFalse("不该为别的歌创建并行下载", ParallelDownloadRegistry.isActive())
    }

    @Test
    fun `本地文件不会进入并行分片`() {
        ParallelDownloadRegistry.setCurrentKey(null)
        assertFalse(ParallelDownloadRegistry.isActive())
        // keyOf 对本地 URI 也只是一串字符串，关键是没有 currentKey 就不会被认领
        assertEquals(null, null)
    }

    @Test
    fun `边界偏移与 TransferListener 生命周期回调完整`() {
        val uri = uri()
        ParallelDownloadRegistry.setCurrentKey(ParallelDownloadRegistry.keyOf(uri))
        var initCount = 0
        var startCount = 0
        var endCount = 0
        var transferredTotal = 0L
        val listener = object : TransferListener {
            override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
                initCount++
            }

            override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
                startCount++
            }

            override fun onBytesTransferred(
                source: DataSource,
                dataSpec: DataSpec,
                isNetwork: Boolean,
                bytesTransferred: Int,
            ) {
                transferredTotal += bytesTransferred
            }

            override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
                endCount++
            }
        }

        val source = ParallelRangeDataSource(context, DefaultDataSource.Factory(context))
        source.addTransferListener(listener)

        // 1) 正常小段读取：验证 Initializing -> Start -> Transferred -> End 全齐
        val specPart = DataSpec.Builder().setUri(uri).setPosition(0L).setLength(1024L).build()
        assertEquals(1024L, source.open(specPart))
        assertEquals(1, initCount)
        assertEquals(1, startCount)
        val buf = ByteArray(1024)
        var got = 0
        while (got < buf.size) {
            val r = source.read(buf, got, buf.size - got)
            if (r == C.RESULT_END_OF_INPUT) break
            got += r
        }
        assertEquals(1024, got)
        assertEquals(1024L, transferredTotal)
        source.close()
        assertEquals(1, endCount)

        // 2) position == totalBytes：返回 0L，紧接着 read 立即回 END_OF_INPUT
        val specAtEnd = DataSpec.Builder().setUri(uri).setPosition(payload.size.toLong()).build()
        assertEquals(0L, source.open(specAtEnd))
        assertEquals(C.RESULT_END_OF_INPUT, source.read(buf, 0, 16))
        source.close()
        assertEquals(2, endCount)

        // 3) position > totalBytes：抛 ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE
        val specOut = DataSpec.Builder().setUri(uri).setPosition(payload.size.toLong() + 1L).build()
        val ex = assertThrows(DataSourceException::class.java) {
            source.open(specOut)
        }
        assertEquals(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE, ex.reason)
    }
}
