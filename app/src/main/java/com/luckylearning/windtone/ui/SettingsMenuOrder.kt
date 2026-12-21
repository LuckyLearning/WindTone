package com.luckylearning.windtone.ui

import android.content.Context

/** 设置主页分类卡的默认顺序与「新页面插回默认位置」的合并。 */
internal object SettingsMenuOrder {

    /**
     * 主页分类卡默认顺序。
     *
     * 2026-11-25：在线播放是常用入口，继续埋在「设置 → 实验室 → 在线播放」里太深，
     * 把它提升为一级卡。
     * 实验室只剩「调整菜单顺序」与车载蓝牙歌词这类真正的实验项。
     */
    val DEFAULT = listOf(
        "APPEARANCE",
        "PLAYBACK",
        "LYRICS",
        "LIBRARY",
        "ONLINE_HUB",
        "ABOUT",
        "LAB",
    )

    /**
     * 老存档里的分类 id → 现在的 id。
     *
     * 2026-10-30：「关于与诊断」拆成「关于与更新」（一级）+「诊断与排障」（二级），
     * 一级卡的 id 由 `DIAGNOSTICS` 变成 `ABOUT`。不迁移的话，老用户自定义过的顺序里
     * 那一项会被当成未知 id 丢掉，卡片被塞回默认位置 —— 表现为「我排的顺序自己变了」。
     */
    private val LEGACY_IDS = mapOf("DIAGNOSTICS" to "ABOUT")

    fun merge(saved: List<String>, defaultIds: List<String> = DEFAULT): List<String> {
        val known = defaultIds.toSet()
        val migrated = saved.map { LEGACY_IDS[it] ?: it }
        val out = migrated.filter { it in known }.distinct().toMutableList()
        for (id in defaultIds) {
            if (id in out) continue
            val later = defaultIds.drop(defaultIds.indexOf(id) + 1).firstOrNull { it in out }
            val at = if (later == null) out.size else out.indexOf(later)
            out.add(at, id)
        }
        return out
    }

    fun pages(saved: List<String>): List<SettingsPage> =
        merge(saved).mapNotNull { name -> SettingsPage.entries.firstOrNull { it.name == name } }

    /**
     * 把 `pages` 按 [SettingsGroup] 固定分组（v1.3.84 P2）。
     *
     * - 组顺序 = [SettingsGroup.entries]；空组不出现；
     * - 组内相对顺序 = `pages` 里的相对顺序（用户在调整顺序页改的就是它）；
     * - 不改存档格式、不做跨组重排：旧 `settings_menu` 原样可读。
     */
    fun grouped(pages: List<SettingsPage>): List<Pair<SettingsGroup, List<SettingsPage>>> =
        SettingsGroup.entries.mapNotNull { group ->
            val inGroup = pages.filter { it.groupOrNull() == group }
            if (inGroup.isEmpty()) null else group to inGroup
        }
}

internal class SettingsMenuStore(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("settings_menu", Context.MODE_PRIVATE)

    fun load(): List<String> = SettingsMenuOrder.merge(
        sp.getString(KEY, null)?.split(',')?.filter { it.isNotBlank() }.orEmpty(),
    )

    fun save(ids: List<String>) {
        sp.edit().putString(KEY, SettingsMenuOrder.merge(ids).joinToString(",")).apply()
    }

    private companion object {
        const val KEY = "order"
    }
}
