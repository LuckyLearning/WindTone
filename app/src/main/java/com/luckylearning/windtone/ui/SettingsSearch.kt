package com.luckylearning.windtone.ui

import androidx.annotation.StringRes
import com.luckylearning.windtone.R

/**
 * 设置页内搜索（G8 / v1.2.33）。
 *
 * 轻量本地过滤：条目表覆盖六大分区卡 + 各分区主要设置项的标题/分区名/关键词；
 * 不做全文索引、不改子页结构。空查询由 UI 显示原分类卡；无命中显示空态。
 *
 * 关键词进 `ss_kw_*`：中文单份写在 values，同时保留英文同义词，中英文输入都能命中。
 */
data class SettingsSearchEntry(
    @StringRes val titleRes: Int,
    val page: SettingsPage,
    @StringRes val sectionRes: Int? = null,
    /** 额外关键词资源（中英别名、俗称），仅参与匹配、不展示；0 = 无 */
    @StringRes val keywordsRes: Int = 0,
)

object SettingsSearchCatalog {
    fun entries(): List<SettingsSearchEntry> = listOf(
        SettingsSearchEntry(R.string.appearance, SettingsPage.APPEARANCE, keywordsRes = R.string.ss_kw_appearance),
        SettingsSearchEntry(R.string.playback, SettingsPage.PLAYBACK, keywordsRes = R.string.ss_kw_playback),
        SettingsSearchEntry(R.string.lyrics, SettingsPage.LYRICS, keywordsRes = R.string.ss_kw_lyrics),
        SettingsSearchEntry(R.string.library_and_storage, SettingsPage.LIBRARY, keywordsRes = R.string.ss_kw_library),
        SettingsSearchEntry(R.string.about_updates, SettingsPage.ABOUT, keywordsRes = R.string.ss_kw_about),
        SettingsSearchEntry(R.string.set_lab_title, SettingsPage.LAB, keywordsRes = R.string.ss_kw_lab),

        SettingsSearchEntry(R.string.theme_mode, SettingsPage.APPEARANCE, sectionRes = R.string.theme, keywordsRes = R.string.ss_kw_theme_mode),
        SettingsSearchEntry(R.string.theme_follows_cover_colors, SettingsPage.APPEARANCE, sectionRes = R.string.theme, keywordsRes = R.string.ss_kw_theme_cover),
        SettingsSearchEntry(R.string.car_mode, SettingsPage.APPEARANCE, sectionRes = R.string.car, keywordsRes = R.string.ss_kw_car_mode),
        SettingsSearchEntry(R.string.bt_auto_car_enabled, SettingsPage.APPEARANCE, sectionRes = R.string.car, keywordsRes = R.string.ss_kw_bt_auto_car),

        SettingsSearchEntry(R.string.default_play_mode_title, SettingsPage.PLAYBACK, sectionRes = R.string.playback_behavior, keywordsRes = R.string.ss_kw_default_play_mode),
        SettingsSearchEntry(R.string.resume_last_playback_on_launch, SettingsPage.PLAYBACK, sectionRes = R.string.playback_behavior, keywordsRes = R.string.ss_kw_resume),
        SettingsSearchEntry(R.string.play_in_background_after_boot, SettingsPage.PLAYBACK, sectionRes = R.string.playback_behavior, keywordsRes = R.string.ss_kw_boot_bg),
        SettingsSearchEntry(R.string.queue_end_pause_title, SettingsPage.PLAYBACK, sectionRes = R.string.playback_behavior, keywordsRes = R.string.ss_kw_queue_end_pause),
        SettingsSearchEntry(R.string.mute_auto_pause_title, SettingsPage.PLAYBACK, sectionRes = R.string.playback_behavior, keywordsRes = R.string.ss_kw_mute_auto_pause),
        SettingsSearchEntry(R.string.open_player_on_launch_title, SettingsPage.PLAYBACK, sectionRes = R.string.playback_behavior, keywordsRes = R.string.ss_kw_open_player_on_launch),
        SettingsSearchEntry(R.string.default_lyrics_pane_title, SettingsPage.PLAYBACK, sectionRes = R.string.playback_behavior, keywordsRes = R.string.ss_kw_default_lyrics_pane),
        SettingsSearchEntry(R.string.equalizer_and_effects, SettingsPage.PLAYBACK, keywordsRes = R.string.ss_kw_eq),

        SettingsSearchEntry(R.string.tap_lyrics_to_seek, SettingsPage.LYRICS, sectionRes = R.string.player_lyrics, keywordsRes = R.string.ss_kw_tap_lyrics),
        SettingsSearchEntry(R.string.car_hide_vinyl_title, SettingsPage.LYRICS, sectionRes = R.string.player_lyrics, keywordsRes = R.string.ss_kw_car_hide_vinyl),
        SettingsSearchEntry(R.string.lyric_auto_hide_title, SettingsPage.LYRICS, sectionRes = R.string.player_lyrics, keywordsRes = R.string.ss_kw_lyric_auto_hide),
        SettingsSearchEntry(R.string.home_screen_floating_lyrics, SettingsPage.OVERLAY, sectionRes = R.string.floating_lyrics, keywordsRes = R.string.ss_kw_home_overlay),
        SettingsSearchEntry(R.string.floating_lyrics, SettingsPage.OVERLAY, keywordsRes = R.string.ss_kw_floating),

        SettingsSearchEntry(R.string.playback_stats, SettingsPage.LIBRARY, sectionRes = R.string.stats, keywordsRes = R.string.ss_kw_playback_stats),
        SettingsSearchEntry(R.string.library_stats, SettingsPage.LIBRARY, sectionRes = R.string.stats, keywordsRes = R.string.ss_kw_library_stats),
        SettingsSearchEntry(R.string.short_audio_filter, SettingsPage.LIBRARY, sectionRes = R.string.local_library, keywordsRes = R.string.ss_kw_short_audio),
        SettingsSearchEntry(R.string.clean_up_missing_songs, SettingsPage.LIBRARY, sectionRes = R.string.data_storage, keywordsRes = R.string.ss_kw_clean_missing),
        SettingsSearchEntry(R.string.restore_songs_removed_from_library, SettingsPage.LIBRARY, sectionRes = R.string.data_storage, keywordsRes = R.string.ss_kw_restore),
        SettingsSearchEntry(R.string.duplicate_cleanup, SettingsPage.LIBRARY, sectionRes = R.string.data_storage, keywordsRes = R.string.ss_kw_duplicate),
        SettingsSearchEntry(R.string.clear_cover_cache, SettingsPage.LIBRARY, sectionRes = R.string.data_storage, keywordsRes = R.string.ss_kw_cover_cache),

        SettingsSearchEntry(R.string.check_for_updates, SettingsPage.UPDATE, sectionRes = R.string.about, keywordsRes = R.string.ss_kw_check_updates),
        SettingsSearchEntry(R.string.diagnostics_troubleshooting, SettingsPage.DIAGNOSIS, sectionRes = R.string.about, keywordsRes = R.string.ss_kw_diagnostics),
        SettingsSearchEntry(R.string.check_for_updates_on_launch, SettingsPage.UPDATE, sectionRes = R.string.update, keywordsRes = R.string.ss_kw_update_on_launch),
        SettingsSearchEntry(R.string.download_route, SettingsPage.UPDATE, sectionRes = R.string.update, keywordsRes = R.string.ss_kw_download_route),

        SettingsSearchEntry(R.string.set_lab_online_title, SettingsPage.ONLINE_HUB, sectionRes = R.string.set_lab_title, keywordsRes = R.string.ss_kw_lab_online),
        SettingsSearchEntry(R.string.set_lab_menu_order_title, SettingsPage.MENU_ORDER, sectionRes = R.string.set_lab_title, keywordsRes = R.string.ss_kw_menu_order),
        SettingsSearchEntry(R.string.cache_limit, SettingsPage.ONLINE_HUB, sectionRes = R.string.playback_cache, keywordsRes = R.string.ss_kw_cache_limit),
        SettingsSearchEntry(R.string.online_cache_prefetch, SettingsPage.ONLINE_HUB, sectionRes = R.string.playback_cache, keywordsRes = R.string.ss_kw_online_cache_prefetch),
        SettingsSearchEntry(R.string.online_parallel_download, SettingsPage.ONLINE_HUB, sectionRes = R.string.playback_cache, keywordsRes = R.string.ss_kw_online_parallel_download),
        SettingsSearchEntry(R.string.online_save_to_directory, SettingsPage.ONLINE_HUB, sectionRes = R.string.playback_cache, keywordsRes = R.string.ss_kw_online_save_to_directory),
        SettingsSearchEntry(R.string.online_save_directory, SettingsPage.ONLINE_HUB, sectionRes = R.string.playback_cache, keywordsRes = R.string.ss_kw_online_save_directory),
        SettingsSearchEntry(R.string.lib_listening_report, SettingsPage.LIBRARY, sectionRes = R.string.playback_history, keywordsRes = R.string.ss_kw_listening_report),

        // 低频子项补齐（2026-12-20）：此前只覆盖各页主项，悬浮歌词、在线、安全维护里
        // 具体选项要翻页才找得到；以下与设置页实际行一一对应（标题资源即该行文案）。
        SettingsSearchEntry(R.string.material_you, SettingsPage.APPEARANCE, sectionRes = R.string.theme, keywordsRes = R.string.ss_kw_material_you),
        SettingsSearchEntry(R.string.focus_loss_mode, SettingsPage.PLAYBACK, sectionRes = R.string.playback_behavior, keywordsRes = R.string.ss_kw_focus_loss),
        SettingsSearchEntry(R.string.pause_hold_focus_title, SettingsPage.PLAYBACK, sectionRes = R.string.playback_behavior, keywordsRes = R.string.ss_kw_focus_loss),
        SettingsSearchEntry(R.string.scan_blocklist, SettingsPage.LIBRARY, sectionRes = R.string.local_library, keywordsRes = R.string.ss_kw_scan_blocklist),
        SettingsSearchEntry(R.string.full_screen_height, SettingsPage.OVERLAY, sectionRes = R.string.home_screen_floating_lyrics, keywordsRes = R.string.ss_kw_overlay_position),
        SettingsSearchEntry(R.string.floating_lyric_lines, SettingsPage.OVERLAY, sectionRes = R.string.home_screen_floating_lyrics, keywordsRes = R.string.ss_kw_overlay_lines),
        SettingsSearchEntry(R.string.adjust_horizontal_position_on_the, SettingsPage.OVERLAY, sectionRes = R.string.home_screen_floating_lyrics, keywordsRes = R.string.ss_kw_overlay_position),
        SettingsSearchEntry(R.string.floating_lyric_alignment, SettingsPage.OVERLAY, sectionRes = R.string.home_screen_floating_lyrics, keywordsRes = R.string.ss_kw_overlay_alignment),
        SettingsSearchEntry(R.string.floating_lyric_text_color, SettingsPage.OVERLAY, sectionRes = R.string.home_screen_floating_lyrics, keywordsRes = R.string.ss_kw_overlay_color),
        SettingsSearchEntry(R.string.background_color, SettingsPage.OVERLAY, sectionRes = R.string.home_screen_floating_lyrics, keywordsRes = R.string.ss_kw_overlay_color),
        SettingsSearchEntry(R.string.show_title_and_artist, SettingsPage.OVERLAY, sectionRes = R.string.home_screen_floating_lyrics, keywordsRes = R.string.ss_kw_overlay_title),
        SettingsSearchEntry(R.string.floating_lyrics_when_paused, SettingsPage.OVERLAY, sectionRes = R.string.home_screen_floating_lyrics, keywordsRes = R.string.ss_kw_overlay_paused),
        SettingsSearchEntry(R.string.hide_while_360_pano, SettingsPage.OVERLAY, sectionRes = R.string.home_screen_floating_lyrics, keywordsRes = R.string.ss_kw_overlay_hide),
        SettingsSearchEntry(R.string.apps_without_the_overlay, SettingsPage.OVERLAY, sectionRes = R.string.home_screen_floating_lyrics, keywordsRes = R.string.ss_kw_overlay_hide),
        SettingsSearchEntry(R.string.oh_show_handles, SettingsPage.OVERLAY, sectionRes = R.string.home_screen_floating_lyrics, keywordsRes = R.string.ss_kw_overlay_hide),
        SettingsSearchEntry(R.string.restore_all_defaults, SettingsPage.OVERLAY, sectionRes = R.string.home_screen_floating_lyrics, keywordsRes = R.string.ss_kw_overlay_defaults),
        SettingsSearchEntry(R.string.online_manage_sources, SettingsPage.ONLINE_HUB, sectionRes = R.string.sources, keywordsRes = R.string.ss_kw_online_sources),
        SettingsSearchEntry(R.string.download_manager_title, SettingsPage.ONLINE_HUB, sectionRes = R.string.download_manager_title, keywordsRes = R.string.ss_kw_download_manager),
        SettingsSearchEntry(R.string.online_auto_update_title, SettingsPage.ONLINE_HUB, sectionRes = R.string.download_manager_title, keywordsRes = R.string.ss_kw_auto_update),
        SettingsSearchEntry(R.string.online_auto_update_wifi_title, SettingsPage.ONLINE_HUB, sectionRes = R.string.download_manager_title, keywordsRes = R.string.ss_kw_auto_update),
        SettingsSearchEntry(R.string.online_download_wifi_title, SettingsPage.ONLINE_HUB, sectionRes = R.string.download_manager_title, keywordsRes = R.string.ss_kw_auto_update),
        SettingsSearchEntry(R.string.clear_cache, SettingsPage.ONLINE_HUB, sectionRes = R.string.playback_cache, keywordsRes = R.string.ss_kw_clear_cache),
        SettingsSearchEntry(R.string.battery_optimization, SettingsPage.ABOUT, sectionRes = R.string.background_run, keywordsRes = R.string.ss_kw_battery),
        SettingsSearchEntry(R.string.show_debug_tools, SettingsPage.DIAGNOSIS, sectionRes = R.string.debug, keywordsRes = R.string.ss_kw_debug_tools),
        SettingsSearchEntry(R.string.diag_pack_title, SettingsPage.DIAGNOSIS, sectionRes = R.string.debug, keywordsRes = R.string.ss_kw_debug_tools),
        SettingsSearchEntry(R.string.bt_car_lyric_title, SettingsPage.LAB, sectionRes = R.string.set_lab_title, keywordsRes = R.string.ss_kw_bt_car_lyric),
        // 不喜欢自动跳过 / 在线音源默认平台 / 歌词默认获取平台
        SettingsSearchEntry(R.string.dislike_skip_title, SettingsPage.PLAYBACK, sectionRes = R.string.playback_behavior, keywordsRes = R.string.ss_kw_dislike),
        SettingsSearchEntry(R.string.online_discover_source_title, SettingsPage.ONLINE_HUB, sectionRes = R.string.online_discover_source_title, keywordsRes = R.string.ss_kw_discover_source),
        SettingsSearchEntry(R.string.lyric_source_title, SettingsPage.LYRICS, sectionRes = R.string.lyric_fetch_section, keywordsRes = R.string.ss_kw_lyric_source),
    )
}

object SettingsSearch {
    fun filter(
        entries: List<SettingsSearchEntry>,
        query: String,
        resolve: (Int) -> String,
    ): List<SettingsSearchEntry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return entries.filter { entry ->
            val title = resolve(entry.titleRes)
            val section = entry.sectionRes?.let(resolve).orEmpty()
            val keywords = if (entry.keywordsRes != 0) resolve(entry.keywordsRes) else ""
            // v1.3.84 P2：组名与组别名同样可搜（含子页按 parent 归组）
            val group = entry.page.searchGroup()?.let {
                "${resolve(it.labelRes)} ${resolve(it.keywordsRes)}"
            }.orEmpty()
            val haystack = "$title $section $keywords $group".lowercase()
            haystack.contains(q)
        }
    }

    fun resolveTitle(context: android.content.Context, @StringRes resId: Int): String {
        return try {
            context.getString(resId)
        } catch (_: Exception) {
            ""
        }
    }
}
