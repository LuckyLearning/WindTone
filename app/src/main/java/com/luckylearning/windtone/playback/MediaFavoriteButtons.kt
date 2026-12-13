package com.luckylearning.windtone.playback

import android.content.Context
import android.os.Bundle
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.SessionCommand
import com.google.common.collect.ImmutableList
import com.luckylearning.windtone.R

/**
 * 系统媒体卡片上的「收藏」按钮。
 *
 * 卡片由系统绘制，应用只能声明按钮。Media3 1.4.1 的声明方式是
 * [androidx.media3.session.MediaSession.setCustomLayout]：自定义项会变成
 * 平台 `PlaybackState` 的 custom action，同时被 [DefaultMediaNotificationProvider]
 * 接在标准传输键后面。
 *
 * ## 顺序（能控制到的部分）
 *
 * `DefaultMediaNotificationProvider.getMediaButtons`（1.4.1）的顺序是固定的：
 * 上一首、播放/暂停、下一首，然后才按 custom layout 的原顺序追加。
 * 本类只放**一颗**收藏，因此它是第 4 个动作。
 *
 * Android 13+ 系统媒体控件按槽位取按钮（见平台文档 Media controls）：
 *
 * 1. 播放 / 暂停
 * 2. 上一首（有 `ACTION_SKIP_TO_PREVIOUS` 时；否则才可能被自定义动作占用）
 * 3. 下一首（有 `ACTION_SKIP_TO_NEXT` 时）
 * 4. 还没摆下的自定义动作 —— 收藏落在这里
 * 5. 再下一颗自定义动作（本应用不用）
 *
 * 系统再把槽位画成「上一首在左、播放在中、下一首在其右、第 4 槽更靠右」。
 * 紧凑形态**只画前三个槽**。收藏不写 [DefaultMediaNotificationProvider.COMMAND_KEY_COMPACT_VIEW_INDEX]，
 * 所以收起的通知仍是上一首 / 播放 / 下一首，不会被这颗心挤掉。
 *
 * 槽位预留 extras 的作用：上一首或下一首暂时不可用时，禁止系统把收藏挪进那两个槽。
 * 键名与 `androidx.media.utils.MediaConstants` 的
 * `SESSION_EXTRAS_KEY_SLOT_RESERVATION_SKIP_TO_*` 一致，经 session extras
 * 写进 PlaybackState extras（Media3 1.4.1 会转发）。
 *
 * 荣耀下拉卡片是否真把第 4 槽画出来，由系统界面决定，应用指定不了坐标。
 *
 * ## 状态
 *
 * 落盘只走 [com.luckylearning.windtone.data.FavoriteToggle]。
 * 已收藏 / 未收藏用实心 / 空心区分。认不出身份时磁贴是 `STATE_UNAVAILABLE`；
 * Media3 1.4.1 会把 `isEnabled = false` 的自定义动作从 PlaybackState 里丢掉，
 * 卡片上留不住一颗置灰的心，所以按钮仍声明为可点，文案用「无法收藏」，
 * 点击不落盘并提示，避免静默写成已收藏。
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object MediaFavoriteButtons {

    const val ACTION = "com.luckylearning.windtone.action.TOGGLE_FAVORITE"

    /**
     * 平台槽位预留键。不要改字面量：SystemUI 按这个字符串认，
     * 对不上就等于没预留，收藏会在没有上一首 / 下一首时滑进那两个槽。
     */
    const val SLOT_RESERVATION_SKIP_TO_PREV =
        "android.media.playback.ALWAYS_RESERVE_SPACE_FOR.ACTION_SKIP_TO_PREVIOUS"
    const val SLOT_RESERVATION_SKIP_TO_NEXT =
        "android.media.playback.ALWAYS_RESERVE_SPACE_FOR.ACTION_SKIP_TO_NEXT"

    /** 标准传输键在前，收藏在最后。与 Media3 1.4.1 `getMediaButtons` 的追加规则一致。 */
    fun notificationActionOrder(includeFavorite: Boolean): List<String> {
        val transport = listOf(ROLE_PREVIOUS, ROLE_PLAY_PAUSE, ROLE_NEXT)
        return if (includeFavorite) transport + ROLE_FAVORITE else transport
    }

    const val ROLE_PREVIOUS = "previous"
    const val ROLE_PLAY_PAUSE = "play_pause"
    const val ROLE_NEXT = "next"
    const val ROLE_FAVORITE = "favorite"

    enum class Control {
        /** 没有当前曲，不放这颗按钮。 */
        ABSENT,
        /** 有当前曲，但 [com.luckylearning.windtone.data.FavoriteToggle] 认不出身份。 */
        UNAVAILABLE,
        ON,
        OFF,
    }

    /** 点击之后该怎么处理。`toggled == null` 表示入口拒绝落盘，不是异常。 */
    sealed class Tap {
        data class Toggled(val favorite: Boolean) : Tap()
        data object Unrecognized : Tap()
        data object NoTrack : Tap()
    }

    fun controlFor(hasCurrentItem: Boolean, favorite: Boolean?): Control = when {
        !hasCurrentItem -> Control.ABSENT
        favorite == null -> Control.UNAVAILABLE
        favorite -> Control.ON
        else -> Control.OFF
    }

    fun interpret(mediaId: String?, toggled: Boolean?): Tap = when {
        mediaId.isNullOrBlank() -> Tap.NoTrack
        toggled == null -> Tap.Unrecognized
        else -> Tap.Toggled(toggled)
    }

    fun sessionCommand(): SessionCommand = SessionCommand(ACTION, Bundle.EMPTY)

    fun slotReservationExtras(): Bundle = Bundle().apply {
        putBoolean(SLOT_RESERVATION_SKIP_TO_PREV, true)
        putBoolean(SLOT_RESERVATION_SKIP_TO_NEXT, true)
    }

    fun layoutFor(context: Context, control: Control): ImmutableList<CommandButton> {
        val button = button(context, control) ?: return ImmutableList.of()
        return ImmutableList.of(button)
    }

    fun button(context: Context, control: Control): CommandButton? {
        val spec = spec(control) ?: return null
        return CommandButton.Builder(spec.icon)
            .setCustomIconResId(spec.iconRes)
            .setSessionCommand(sessionCommand())
            .setDisplayName(context.getString(spec.labelRes))
            // 1.4.1 的 PlaybackState 只收录 isEnabled 的自定义动作。
            // 置 false 会让按钮从卡片上消失，认不出身份时就没法提示「无法收藏」。
            .setEnabled(true)
            .build()
    }

    /** 紧凑通知的三个坑位留给标准键：收藏按钮不声明 compact index。 */
    fun reservesCompactTransportSlots(button: CommandButton): Boolean =
        !button.extras.containsKey(DefaultMediaNotificationProvider.COMMAND_KEY_COMPACT_VIEW_INDEX)

    private data class Spec(val icon: Int, @DrawableRes val iconRes: Int, @StringRes val labelRes: Int)

    private fun spec(control: Control): Spec? = when (control) {
        Control.ABSENT -> null
        Control.ON -> Spec(
            CommandButton.ICON_HEART_FILLED,
            R.drawable.media3_icon_heart_filled,
            R.string.cd_unfavorite,
        )
        Control.OFF -> Spec(
            CommandButton.ICON_HEART_UNFILLED,
            R.drawable.media3_icon_heart_unfilled,
            R.string.cd_favorite,
        )
        Control.UNAVAILABLE -> Spec(
            CommandButton.ICON_HEART_UNFILLED,
            R.drawable.media3_icon_heart_unfilled,
            R.string.tile_favorite_unavailable,
        )
    }
}
