package com.luckylearning.windtone.data.online

/**
 * 读取 `app/src/test/resources/fixtures/` 下的抓包样本。
 *
 * ## 为什么要有它
 *
 * 在线音源的解析全部依赖**逆向来的接口形状**。平台改一个字段，解析器会安静地产出
 * 空列表 —— 单测照样绿，线上用户看到的是「歌单空白 / 分类没了」。2026-12 那两版
 * （v1.3.33/34）连续在修同类问题，就是因为测试里的 JSON 是**手写**的：手写样本
 * 只会写成解析器期望的形状，永远不会写出平台真实返回的怪形状。
 *
 * 现在把样本放成文件（`fixtures/online/<源>-<接口>-<场景>.json`）：
 *  - 解析器改字段前，先对着真实响应核对；
 *  - 平台改接口后，替换同名文件即可复现问题，不必改测试代码；
 *  - 新增一家音源时，抓包 → 存文件 → 写断言，三步闭环。
 *
 * 取真实样本的办法见 `fixtures/online/README.md`。
 */
object Fixtures {

    /** 读 `fixtures/<path>`；缺文件时直接失败（不要静默跳过，否则等于没有这个测试） */
    fun text(path: String): String {
        val stream = Fixtures::class.java.classLoader
            ?.getResourceAsStream("fixtures/$path")
            ?: error("缺少 fixture：fixtures/$path")
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
}
