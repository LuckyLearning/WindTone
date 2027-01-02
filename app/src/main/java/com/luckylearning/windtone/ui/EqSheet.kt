@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package com.luckylearning.windtone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luckylearning.windtone.R
import com.luckylearning.windtone.playback.AudioFx
import com.luckylearning.windtone.playback.ReplayGainMode
import com.luckylearning.windtone.playback.ReverbPresets
import com.luckylearning.windtone.playback.StereoBalanceFx
import com.luckylearning.windtone.playback.TrackVolume
import com.luckylearning.windtone.playback.UserEqPresets
import com.luckylearning.windtone.playback.softEq.SoftEqPath
import com.luckylearning.windtone.ui.theme.glassContainerColor

/**
 * 「均衡器与音效」弹层 —— 按 Ardot《三页调音台重设计》落地（v1.3.89 基线）。
 *
 * 旧版是 6 段线性整页滚动：方案与预设各一排小芯片抢首屏，76dp 折线预览与 10 行滑块
 * 分离，A/B 对比埋在最底且只在启用态出现，「我的」2 行 6 个 TextButton 挤在预设区。
 * 现在收敛为**顶部固定区 + 三页短 Tab**：
 *  - [EqPage.QUICK]「快速听感」（默认页）：11 条内置方案升为 2 列大卡，常用预设退居
 *    第二层，「我的预设 / 管理」收成右上入口、独立管理弹层承载保存/重命名/导入导出；
 *  - [EqPage.CURVE]「频段曲线」：曲线预览与 10 行滑块合并为一张可拖竖条图，选中频段
 *    状态行、低音/高音快捷、重置频段与「按住对比原声」贴近曲线；
 *  - [EqPage.DETAILS]「细节过渡」：增强三项 + 混响分段 + 播放过渡 + 设备可用性信息卡
 *    统一为「标题 + 卡片」结构，不重复说明卡。
 *
 * ## 必须保持的口径（Ardot §03「不动的口径」）
 *  - 预设曲线全部内置，不接平台 ROM 预设；
 *  - 手动拖频段 / 任一增强滑块 = 离开方案与预设，进入「自定义」；
 *  - 顶部 ↺ 只在偏离出厂状态时出现，点它 = EQ 关闭 + 频段全平 + 增强归零 + 方案与设备快照回厂；
 *  - 播放过渡（淡入淡出 / 音量平衡 / 声道平衡）不受 `available` 影响；
 *  - A/B 旁路在 `DisposableEffect` 离开组合时必须恢复（[holdToBypass]）。
 *
 * 本文件负责弹层外壳、顶部固定区、三页 Tab 与统一信息卡；三页内容与预设管理弹层
 * 在 `EqSheetPages.kt`，方便单独做 Compose 单测。
 */
@Composable
fun EqSheet(onClose: () -> Unit) {
    val state by AudioFx.state.collectAsStateWithLifecycle()
    val trackVolume by TrackVolume.state.collectAsStateWithLifecycle()
    val stereoBalance by StereoBalanceFx.state.collectAsStateWithLifecycle()
    val softEq by SoftEqPath.state.collectAsStateWithLifecycle()
    EqSheetBody(state, trackVolume, stereoBalance, softEq, onClose = onClose)
}

/** 三页短 Tab 的顺序即设计稿顺序，索引用于默认页与「下一步调音」跳转。 */
internal enum class EqPage {
    QUICK, CURVE, DETAILS,
}

/** 三页共用的动作集合：默认直连 [AudioFx] 等单例，单测可注入记录回调。 */
internal data class EqSheetActions(
    val onEnabled: (Boolean) -> Unit = AudioFx::setEnabled,
    val onReset: () -> Unit = AudioFx::reset,
    val onScheme: (String) -> Unit = AudioFx::setScheme,
    val onPreset: (String) -> Unit = AudioFx::setPreset,
    val onUserPreset: (String) -> Unit = AudioFx::applyUserPreset,
    val onSaveUserPreset: (String) -> Boolean = { AudioFx.saveUserPreset(it) != null },
    val onBand: (Int, Int) -> Unit = { band, levelMb -> AudioFx.setBandLevel(band, levelMb) },
    val onBass: (Int) -> Unit = AudioFx::setBassStrength,
    val onVirtual: (Int) -> Unit = AudioFx::setVirtualStrength,
    val onLoudness: (Int) -> Unit = AudioFx::setLoudnessGain,
    val onReverb: (String) -> Unit = AudioFx::setReverbPreset,
    val onTreble: (Int) -> Unit = AudioFx::setTrebleGainMb,
    val onBypassed: (Boolean) -> Unit = AudioFx::setBypassed,
    val onFadeEnabled: (Boolean) -> Unit = TrackVolume::setFadeEnabled,
    val onFadeDuration: (Int) -> Unit = TrackVolume::setFadeDurationMs,
    val onLoudnessBalance: (Boolean) -> Unit = TrackVolume::setLoudnessBalance,
    val onReplayGainMode: (ReplayGainMode) -> Unit = TrackVolume::setReplayGainMode,
    val onStereoBalance: (Int) -> Unit = StereoBalanceFx::setBalance,
    val onSoftConfirm: (Boolean) -> Unit = SoftEqPath::setUserConfirmSoft,
)

/** 车机 / 宽屏平板使用 76dp 触控目标（与 [CAR_TOUCH_TARGET] 同口径）。 */
@Composable
internal fun eqCarTouch(): Boolean {
    val config = LocalConfiguration.current
    return config.screenWidthDp >= 600
}

@Composable
internal fun eqCustomized(state: AudioFx.EqState): Boolean {
    val reverbPreset = ReverbPresets.byId(state.reverbId)
    return state.available && (
        state.enabled ||
            state.presetId.isNotEmpty() ||
            state.bassStrength > 0 ||
            state.virtualStrength > 0 ||
            state.loudnessGain > 0 ||
            ReverbPresets.isCustomized(reverbPreset) ||
            state.bandLevels.any { it != 0 }
        )
}

@Composable
internal fun EqSheetBody(
    state: AudioFx.EqState,
    trackVolume: TrackVolume.State,
    balance: StereoBalanceFx.State,
    softEq: SoftEqPath.State,
    onClose: () -> Unit = {},
    actions: EqSheetActions = EqSheetActions(),
) {
    AppSheet(
        onDismissRequest = onClose,
        containerColor = glassContainerColor(),
        maxFraction = 0.85f,
        fixedHeight = true,
    ) {
        EqSheetContent(state, trackVolume, balance, softEq, actions, scrollable = true)
    }
}

/** 弹层内容体（不含 ModalBottomSheet 容器），供 Compose 单测直接渲染。 */
@Composable
internal fun EqSheetContent(
    state: AudioFx.EqState,
    trackVolume: TrackVolume.State,
    balance: StereoBalanceFx.State,
    softEq: SoftEqPath.State,
    actions: EqSheetActions = EqSheetActions(),
    /** 真机弹层为固定高度，顶部固定区不动、下方内容整段滚动；单测默认不包裹滚动容器。 */
    scrollable: Boolean = false,
) {
    var page by remember { mutableStateOf(EqPage.QUICK) }
    val customized = eqCustomized(state)
    val car = eqCarTouch()
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (scrollable) Modifier.fillMaxHeight() else Modifier)
            .padding(horizontal = 20.dp),
    ) {
        // ---------------- 顶部固定区（不随内容滚动） ----------------
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(AppIcons.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.po_eq_effects),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            // 顶部 ↺ 只在偏离出厂态时出现，恢复全部出厂值（与设置页同一口径）
            if (customized) {
                ResetButton(onClick = actions.onReset)
                Spacer(Modifier.width(4.dp))
            }
            Switch(checked = state.enabled, onCheckedChange = actions.onEnabled, enabled = state.available)
        }

        Spacer(Modifier.height(10.dp))
        EqPageTabs(current = page, onSelect = { page = it }, car = car)
        Spacer(Modifier.height(10.dp))

        Column(
            Modifier
                .fillMaxWidth()
                .then(if (scrollable) Modifier.weight(1f).verticalScroll(rememberScrollState()) else Modifier)
                .semantics { testTag = "eq-scroll-content" },
        ) {
            // ---------------- 统一「标题 + 说明 + 动作」信息卡 ----------------
            // 绕道系统输出时必须说清楚作用范围（v1.1.23）
            if (state.available && state.globalEffects) {
                EqInfoCard(
                    title = stringResource(R.string.po_eq_effects),
                    body = stringResource(R.string.eq_global_effects_warning),
                )
            }
            // soft-EQ 候选确认：只在门控报 candidate / soft-active 时出现
            if (SoftEqCopy.shouldShowConfirmEntry(softEq.phase)) {
                EqInfoCard(
                    title = stringResource(R.string.soft_eq_section_title),
                    body = stringResource(SoftEqCopy.statusRes(softEq.phase)),
                    actionLabel = stringResource(R.string.soft_eq_confirm_title),
                    actionHint = stringResource(R.string.soft_eq_confirm_hint),
                    actionChecked = softEq.userConfirmSoft,
                    onActionChecked = actions.onSoftConfirm,
                )
            }

            if (!state.available) {
                // 按不可用原因分开说，不能把正在放歌的车机说成「尚未启动」
                EqInfoCard(
                    title = stringResource(R.string.eq_unavailable_title),
                    body = stringResource(eqUnavailableRes(state)),
                    detail = state.unavailableDetail.takeIf { it.isNotBlank() }
                        ?.let { stringResource(R.string.eq_unavailable_detail, it) },
                )
                EqInfoCard(
                    title = stringResource(R.string.eq_still_available_title),
                    body = stringResource(R.string.eq_available_info),
                )
                // 播放过渡走播放器音量，与效果器可用性无关，任何页都要能直接用
                EqPlaybackTransitionCard(trackVolume, balance, actions, car = car)
            } else {
                when (page) {
                    EqPage.QUICK -> EqQuickPage(state, actions, car = car, onGoCurve = { page = EqPage.CURVE })
                    EqPage.CURVE -> EqCurvePage(state, actions, car = car)
                    EqPage.DETAILS -> EqDetailsPage(state, trackVolume, balance, actions, car = car)
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

/** 三页短 Tab：手机 40dp、车机 76dp，选中态品牌红（与 Ardot R1/R2/R3 一致）。 */
@Composable
private fun EqPageTabs(current: EqPage, onSelect: (EqPage) -> Unit, car: Boolean) {
    val tabs = listOf(
        EqPage.QUICK to R.string.eq_tab_quick,
        EqPage.CURVE to R.string.eq_tab_bands,
        EqPage.DETAILS to R.string.eq_tab_details,
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (car) CAR_TOUCH_TARGET else 40.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
            .padding(4.dp),
    ) {
        tabs.forEach { (target, labelRes) ->
            val selected = current == target
            val label = stringResource(labelRes)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(if (car) CAR_TOUCH_TARGET - 8.dp else 32.dp)
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        RoundedCornerShape(9.dp),
                    )
                    .clickable(onClick = { onSelect(target) })
                    .semantics(mergeDescendants = true) { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                AnimatedTintText(
                    text = label,
                    active = selected,
                    activeColor = Color.White,
                    inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = if (car) 14.sp else 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/**
 * 统一的「标题 + 说明 + 可选动作」信息卡：不可用提示、全局音效范围提示、
 * soft-EQ 候选确认、设备可用性说明全部用这一套，去掉旧版风格各异的提示块。
 */
@Composable
internal fun EqInfoCard(
    title: String,
    body: String,
    detail: String? = null,
    actionLabel: String? = null,
    actionHint: String? = null,
    actionChecked: Boolean = false,
    onActionChecked: ((Boolean) -> Unit)? = null,
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(top = 4.dp),
            )
            detail?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (actionLabel != null && onActionChecked != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 6.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            actionLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        actionHint?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                    Switch(checked = actionChecked, onCheckedChange = onActionChecked)
                }
            }
        }
    }
}

/** 音效不可用时该用哪句文案（v1.1.22，单测锁住两种原因）。 */
internal fun eqUnavailableRes(state: AudioFx.EqState): Int =
    when (state.unavailable) {
        AudioFx.Unavailable.DEVICE_REJECTED -> R.string.eq_unavailable_device
        else -> R.string.eq_unavailable_pending
    }

/** 复用的容量提示：用户预设最多 24 条（[UserEqPresets.MAX_PRESETS]）。 */
internal fun eqUserPresetLimit(): Int = UserEqPresets.MAX_PRESETS
