package com.luckylearning.windtone

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.luckylearning.windtone.data.online.source.OnlineSourceRegistry
import com.luckylearning.windtone.data.online.script.LxScript
import com.luckylearning.windtone.data.online.script.LxScriptStore
import com.luckylearning.windtone.data.online.script.LxSourceManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 真机上加载用户常用的三份 LX 音源脚本（野花 / 野草 / 非常刀），
 * 验证它们能在真实 QuickJS + preload 环境跑通、注册出声明的音源。
 *
 * 脚本只提供 musicUrl（换播放直链），与歌单功能无关 —— 这条测试证明的是
 * 「导入这几个源后 App 能真正用它们」，歌单的验证在 [OnlineSonglistsDeviceTest]。
 */
@RunWith(AndroidJUnit4::class)
class LxScriptLoadDeviceTest {

    private fun loadAsset(name: String): String =
        InstrumentationRegistry.getInstrumentation().context.assets
            .open("lx/$name").use { it.readBytes().toString(Charsets.UTF_8) }

    @Test
    fun loadThreeRealScripts() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = LxScriptStore(context)
        val names = listOf("flower", "grass", "feichangdao")
        val scripts = names.map { name ->
            val code = loadAsset("$name.js")
            val (metaName, version) = LxScript.parseMeta(code)
            LxScript(
                id = "custom:test-$name",
                name = metaName.ifBlank { name },
                code = code,
                version = version,
                enabled = true,
            )
        }
        store.save(scripts)
        val report = LxSourceManager.reload(context)
        android.util.Log.i(
            "WindToneDeviceTest",
            "脚本加载: scripts=${report.scripts}, sources=${report.sources}, errors=${report.errors}",
        )
        report.errors.forEach { android.util.Log.w("WindToneDeviceTest", "加载错误: $it") }

        // 非常刀声明 wy/tx/kw/kg/mg/qs 六个源；三份脚本合起来至少该注册出主流平台
        val registered = report.sources.toSet()
        assertTrue(
            "非常刀应注册 wy（实际: $registered，错误: ${report.errors}）",
            registered.contains("wy"),
        )
        assertTrue(
            "非常刀应注册 tx（实际: $registered）",
            registered.contains("tx"),
        )
        assertTrue(
            "至少要有 4 个平台音源可用（实际: ${registered.size}）",
            registered.size >= 4,
        )
        // 注册表里确实有对应 source 实例
        for (id in listOf("wy", "tx", "kw", "kg")) {
            assertTrue(
                "注册表应含 $id（sourcesFor 为空说明注册被过滤）",
                OnlineSourceRegistry.sourcesFor(id).isNotEmpty(),
            )
        }
        Unit
    }
}
