package com.luckylearning.windtone.ui

import androidx.compose.ui.res.stringResource
import com.luckylearning.windtone.R

import com.luckylearning.windtone.data.OverlayPreset
import com.luckylearning.windtone.data.OverlayPresetTracker
import com.luckylearning.windtone.data.OVERLAY_FACTORY_PARAMS
import com.luckylearning.windtone.data.SettingsDefaults
import com.luckylearning.windtone.data.currentOverlayPreset
import com.luckylearning.windtone.overlay.LyricOverlayBus
import com.luckylearning.windtone.state.OverlayUiState
import com.luckylearning.windtone.state.overlayPresetParams
import com.luckylearning.windtone.ui.theme.windShadow

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * 桌面悬浮歌词的**独立设置子页**（v1.1.52 从「歌词」子页拆出）。
 *
 * 为什么单独成页：悬浮歌词的开关、授权引导、四组外观调节、隐藏名单与
 * 运行状态自检加起来早已独占两屏，和播放页歌词挤在一个子页里只会互相
 * 把对方顶出视口。它本来就是一个完整的功能模块 —— 开关、样式、行为、
 * 排障各自成体系，给它一张自己的分类卡与一个自己的子页才说得通。
 *
 * 「歌词」子页从此只放播放页歌词（字号 / 双语 / 点歌词跳转）。
 */

@Composable
internal fun SettingsOverlayPage(
    style: OverlayUiState,
    /** 预设池按车载 / 手机分档（车载面板更矮，可用预设不同） */
    carMode: Boolean,
    canDrawOverlay: Boolean,
    overlayHealth: LyricOverlayBus.Health,
    onLyricOverlay: (Boolean) -> Unit,
    onLyricOverlayLines: (Int) -> Unit,
    onLyricOverlayFullHeight: (Boolean) -> Unit,
    onLyricOverlayFullWidthPercent: (Int) -> Unit,
    onLyricOverlayFullOffsetPercent: (Int) -> Unit,
    onLyricOverlayShowTitle: (Boolean) -> Unit,
    /** v1.2.54：标题字号改成绝对磅值（sp），不再是正文的百分比 */
    onLyricOverlayTitleSp: (Int) -> Unit,
    onLyricOverlayTextSp: (Int) -> Unit,
    onLyricOverlayAlign: (Int) -> Unit,
    onLyricOverlayPauseMode: (Int) -> Unit,
    onLyricOverlayWidthPercent: (Int) -> Unit,
    onLyricOverlayBoxHeightPercent: (Int) -> Unit,
    onLyricOverlayFullHeightPercent: (Int) -> Unit,
    onLyricOverlayXPercent: (Int) -> Unit,
    onLyricOverlayYPercent: (Int) -> Unit,
    onLyricOverlayFullYPercent: (Int) -> Unit,
    onLyricOverlayBgColor: (Int) -> Unit,
    onLyricOverlayBgAlphaPercent: (Int) -> Unit,
    // v1.1.52 样式补全 10 项
    onLyricOverlayCornerRadiusDp: (Int) -> Unit,
    onLyricOverlayBorderWidthDp: (Int) -> Unit,
    onLyricOverlayBorderColor: (Int) -> Unit,
    onLyricOverlayLineSpacingDp: (Int) -> Unit,
    onLyricOverlayCurrentColor: (Int) -> Unit,
    onLyricOverlayDimPercent: (Int) -> Unit,
    onLyricOverlayStrokeWidthDp: (Int) -> Unit,
    /** 描边总开关（v1.2.53）：关掉 = 纯文字，连可读性阴影都不画（带默认值保测试兼容） */
    onLyricOverlayStrokeEnabled: (Boolean) -> Unit = {},
    onLyricOverlayStrokeColor: (Int) -> Unit,
    onLyricOverlayFadeMs: (Int) -> Unit,
    onLyricOverlayTitleMode: (Int) -> Unit,
    /** v1.2.54 标题块：位置（0 上 / 1 下）、对齐（0 中 / 1 左 / 2 右）、颜色、描边 */
    onLyricOverlayTitlePos: (Int) -> Unit = {},
    onLyricOverlayTitleAlign: (Int) -> Unit = {},
    onLyricOverlayTitleColor: (Int) -> Unit = {},
    onLyricOverlayTitleStrokeEnabled: (Boolean) -> Unit = {},
    onLyricOverlayTitleStrokeWidthDp: (Int) -> Unit = {},
    onLyricOverlayTitleStrokeColor: (Int) -> Unit = {},
    /** v1.2.54 分角色：当前行 / 其他行的字号（sp，0 = 跟随正文）与其他行颜色 */
    onLyricOverlayCurrentSp: (Int) -> Unit = {},
    onLyricOverlayContextSp: (Int) -> Unit = {},
    onLyricOverlayContextColor: (Int) -> Unit = {},
    /** 逐字歌词：开关（全局）+ 已唱颜色 / 未唱不透明度（随日夜两套） */
    onWordByWord: (Boolean) -> Unit = {},
    onWordSungColor: (Int) -> Unit = {},
    onWordUnsungAlpha: (Float) -> Unit = {},
    onLyricOverlayTextColor: (Int) -> Unit,
    /** 「不显示悬浮窗的应用」名单（v1.1.29）；整体写回，弹窗内逐个勾选 */
    onLyricOverlayHiddenApps: (Set<String>) -> Unit,
    /** 360 全景时隐藏（读 sys.byd.pano，零权限；默认开） */
    onLyricOverlayHideWhenPano: (Boolean) -> Unit = {},
    /** 套用样式预设（v1.1.78；批量写盘，走 OverlayActions.applyOverlayPreset） */
    onApplyOverlayPreset: (OverlayPreset) -> Unit = {},
    /** 悬浮歌词输出到哪块屏幕（v1.2.52；`Display.getDisplayId()`，0 = 主屏） */
    onOverlayDisplayId: (Int) -> Unit = {},
    /** 把白天那套外观复制到夜间（v1.2.52） */
    onCopyOverlayStyleToDark: () -> Unit = {},
    /** 夜间那套恢复跟随白天（v1.2.52） */
    onClearOverlayDarkStyle: () -> Unit = {},
    /** 悬浮窗左侧三颗侧钮的显示开关（v1.2.0，仅车载模式生效） */
    onOverlayHandles: (Boolean) -> Unit = {},
    /** 单颗侧钮开关：0 收起 / 1 播放暂停 / 2 打开播放页 */
    onOverlayHandle: (Int, Boolean) -> Unit = { _, _ -> },
    /** 侧钮上下顺序 CSV（B1），如 collapse,play_pause,player */
    onOverlayHandleOrder: (String) -> Unit = {},
    onOverlayEditing: (Boolean) -> Unit,
    onOverlayPreview: () -> Unit,
) {
    val context = LocalContext.current
    // 悬浮歌词剩下的外观选项（行数 / 对齐 / 暂停行为）共用一个选项弹层
    var overlayChoice by remember { mutableStateOf<OverlayChoice?>(null) }
    // 「不显示悬浮窗的应用」弹窗（v1.1.29）
    var showHiddenApps by remember { mutableStateOf(false) }
    var colorPickerShown by remember { mutableStateOf(false) }
    // 背景色的「任意颜色」弹层（v1.1.49）：预设色板之外的颜色走这里
    var bgColorPickerShown by remember { mutableStateOf(false) }
    // v1.1.52 样式补全：当前行颜色 / 描边颜色 / 边框颜色各自的任意取色弹层
    var currentColorPickerShown by remember { mutableStateOf(false) }
    var strokeColorPickerShown by remember { mutableStateOf(false) }
    var borderColorPickerShown by remember { mutableStateOf(false) }
    // v1.2.54：其他行颜色 / 标题颜色 / 标题描边颜色
    var contextColorPickerShown by remember { mutableStateOf(false) }
    var titleColorPickerShown by remember { mutableStateOf(false) }
    var titleStrokeColorPickerShown by remember { mutableStateOf(false) }
    // 逐字：已唱字颜色（0 = 跟随当前行色）
    var wordSungColorPickerShown by remember { mutableStateOf(false) }
    // 「全部恢复默认」的二次确认
    var showResetAll by remember { mutableStateOf(false) }
    // v1.2.54：细参从「一个大折叠」改成按语义分组的折叠 —— 每组各开各关，
    // 找一项不用先展开三十行再往下翻。默认只展开「歌词文字」，
    // 其余保持收起（升级前那一版默认也是收起的，观感一致）。
    //
    // 第二版（同版）：整页从「一堆平铺的行 + 五组折叠」收成「主开关 + 六张折叠卡」，
    // 预设 / 输出屏幕 / 明暗两套收进「外观与预设」，全屏形态与位置调整收进「位置与尺寸」。
    var groupStyle by rememberSaveable { mutableStateOf(false) }
    var groupPosition by rememberSaveable { mutableStateOf(false) }
    // 文字类四卡（参照 anylyric 按「改谁」分卡）：正文 / 副行 / 标题 / 窗框。
    // 每卡只放那一个对象自己的可调项，顺序统一为 字号→加粗→颜色→透明度→对齐
    // （WindTone 没有独立的加粗开关，正文恒亮不加透明度 —— 有意的不对称）。
    var groupText by rememberSaveable { mutableStateOf(true) }
    var groupSecondary by rememberSaveable { mutableStateOf(false) }
    var groupTitle by rememberSaveable { mutableStateOf(false) }
    var groupBackground by rememberSaveable { mutableStateOf(false) }
    var groupBehavior by rememberSaveable { mutableStateOf(false) }
    var groupHandles by rememberSaveable { mutableStateOf(false) }
    var overlayHintVisible by remember { mutableStateOf(false) }
    // 三条跳转路都走不通（ROM 连系统授权页都不给开）→ 指引卡里改显示手动路径
    var overlayJumpFailed by remember { mutableStateOf(false) }
    LaunchedEffect(canDrawOverlay) {
        if (canDrawOverlay) {
            overlayHintVisible = false
            overlayJumpFailed = false
        }
    }

    SectionTitle(stringResource(R.string.home_screen_floating_lyrics))
    SwitchRow(
        title = stringResource(R.string.home_screen_floating_lyrics),
        subtitle = if (canDrawOverlay) {
            stringResource(R.string.shows_the_current_lyric_line)
        } else {
            stringResource(R.string.requires_the_display_over_other)
        },
        checked = style.lyricOverlay,
        onCheckedChange = { want ->
            if (!want) {
                onLyricOverlay(false)
            } else if (canDrawOverlay) {
                onLyricOverlay(true)
            } else {
                // 未授权：先跳系统授权页。授权成功返回后由
                // MainActivity 的 onResume 重新对账并自动打开开关，
                // 这里不预先置 true，免得界面显示开启却什么都看不到。
                //
                // ⚠️ 各 ROM 对 ACTION_MANAGE_OVERLAY_PERMISSION 的支持并不一致：
                // 带 package: 数据在原生系统上会直接定位到本应用，但部分
                // HyperOS / MIUI 版本不认这个 data，会打开一个空的应用列表 ——
                // 用户视角就是「点了开关什么都没发生」。所以逐级降级，
                // 并且三条路都走不通时把手动路径写出来，绝不静默。
                overlayHintVisible = true
                overlayJumpFailed = !context.startOverlayPermissionPage()
            }
        },
        // 关掉悬浮歌词是「回到默认」，但这里的 ↺ 只负责把开关拨回默认值，
        // 不等同于「位置与尺寸」组里的「调整悬浮歌词位置」—— 位置是另一件事，不在这里复位。
        onReset = resetAction(style.lyricOverlay != SettingsDefaults.LYRIC_OVERLAY) {
            onLyricOverlay(SettingsDefaults.LYRIC_OVERLAY)
        },
    )
    // 运行状态：开关打开且已授权时显示。这一行是排障的关键 ——
    // 悬浮窗启动失败（挂窗被 ROM 拒绝 / 前台服务被系统拦）在
    // 旧版本里是完全静默的，用户只看到「开关开了但什么都没发生」。
    if (style.lyricOverlay && canDrawOverlay) {
        val failed = overlayHealth.status == LyricOverlayBus.Status.FAILED
        Text(
            text = when (overlayHealth.status) {
                LyricOverlayBus.Status.RUNNING ->
                    stringResource(R.string.running_go_to_the_home, overlayHealth.detail)
                LyricOverlayBus.Status.FAILED ->
                    stringResource(R.string.start_failed_check_settings_apps, overlayHealth.detail)
                LyricOverlayBus.Status.IDLE -> stringResource(R.string.overlay_not_running)
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (failed) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
        )
    }
    if (overlayHintVisible && !canDrawOverlay) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .windShadow(level = 1, shape = RoundedCornerShape(10.dp)),
        ) {
            Text(
                text = if (overlayJumpFailed) {
                    stringResource(R.string.could_not_open_the_system)
                } else {
                    stringResource(R.string.permission_path_settings_apps_permissions)
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(10.dp),
            )
        }
    }
    // 关掉开关时，下面这些**全部不显示**（v1.1.21 用户要求）：形态、宽度、
    // 位置、行数、字号、对齐、底板、暂停表现、文字颜色，全部只对「浮层已经
    // 在屏幕上」这件事有意义。留着它们只会让人以为「改了会生效」，
    // 而实际什么都看不到 —— 展示出来的每一行都必须是当下真正起作用的。
    if (style.lyricOverlay) {
        // ---------------- 外观与预设（v1.2.54 第二版：整页只剩折叠卡） ----------------
        //
        // 上一版把「输出屏幕 / 白天夜间两套 / 预设网格」留在组外常显：它们加起来
        // 七八行、五种高度，与下面几张折叠卡混在一起，整页还是「一长串平铺」。
        // 这一版把三者收进同一张卡 —— 它们回答的是同一个问题：「我改成什么样」。
        //
        // 顺序仍是「先确认改的是哪一套，再挑样子」：预设网格在最上面（最常点），
        // 输出屏幕（多屏才有）其次，明暗两套的状态说明垫底（读一次就够）。
        OverlayGroup(
            title = stringResource(R.string.overlay_group_style),
            subtitle = presetSummary(style),
            expanded = groupStyle,
            onToggle = { groupStyle = !groupStyle },
        ) {
        GroupLabel(stringResource(R.string.style_presets))
        val presetParams = style.overlayPresetParams()
        val matchedPreset = currentOverlayPreset(presetParams)
        // 车机三套（carOnly）仅车载模式展示（D3）；手机模式恒 4 套
        val presetPool = if (carMode) OverlayPreset.ALL else OverlayPreset.PHONE
        presetPool.chunked(2).forEach { rowPresets ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                rowPresets.forEach { preset ->
                    OverlayPresetCard(
                        preset = preset,
                        selected = matchedPreset?.id == preset.id,
                        modifier = Modifier.weight(1f),
                        onClick = { onApplyOverlayPreset(preset) },
                    )
                }
                if (rowPresets.size == 1) Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
        }
        // FR-04：参数已偏离任何预设（且不是出厂默认）+ 本会话套用过 → 一键恢复原值。
        // 恢复 = 把该预设快照原样重写（R2）；重启后记忆消失，此时网格上仍可重新套用。
        if (matchedPreset == null && presetParams != OVERLAY_FACTORY_PARAMS) {
            OverlayPresetTracker.lastAppliedId?.let { OverlayPreset.byId(it) }?.let { last ->
                ActionRow(
                    title = stringResource(R.string.parameters_changed_restore_the_original, last.displayName),
                    subtitle = stringResource(R.string.last_applied_tap_to_write, last.displayName, last.summary()),
                    onClick = { onApplyOverlayPreset(last) },
                )
            }
        }
        // 输出屏幕：只有一块屏时函数内部直接返回，不留一行「内置屏幕」的空选项
        OverlayDisplaySection(onSelect = onOverlayDisplayId)
        // 明暗两套：状态说明 + 复制到夜间 / 夜间恢复跟随（后者仅在夜间有自有值时出现）
        OverlayStyleScopeSection(
            onCopyToDark = onCopyOverlayStyleToDark,
            onClearDark = onClearOverlayDarkStyle,
        )
        } // 外观与预设

        // ---------------- 六张折叠卡（v1.2.54 第二版重排） ----------------
        //
        // 顺序 = 用户的排查顺序：先「改成什么样」（外观与预设），再「摆哪儿 / 多大」，
        // 再「字长什么样」，再「标题」，再「底色」，最后「行为」。每组收起时
        // 副标题报一次关键值 —— 不展开也能确认「现在是不是我要的那档」。
        //
        // 「显示隐藏联动」体现在三层：
        //  ① 组内父项：全屏形态决定尺寸那套控件、不透明度 0 藏背景色与圆角边框、
        //     描边关掉藏粗细 / 颜色、标题关掉藏整块、只有一行歌词时藏「其他行」与行距；
        //  ② 组间：侧钮整组只在车载模式出现（手机上开了也看不见）；
        //  ③ 整页：主开关关掉时，六张卡一张都不出现。
        OverlayGroup(
            title = stringResource(R.string.position_and_size),
            subtitle = positionSummary(style),
            expanded = groupPosition,
            onToggle = { groupPosition = !groupPosition },
        ) {
        // 形态开关放在这一组的第一行：它决定下面出现哪一套尺寸控件。
        // v1.2.54 第二版才从组外搬进来 —— 它此前孤零零地站在预设网格之上，
        // 既不属于预设，也不属于任何一组，是整页最突兀的一行。
        //
        // **不进预设体系**：整屏形态是「结构切换」而不是「皮肤」，与预设混在一起
        // 会造成「选了预设却变了结构」的困惑（设计文档 §7.2）。
        SwitchRow(
            title = stringResource(R.string.full_screen_height),
            subtitle = if (style.lyricOverlayFullHeight) {
                stringResource(R.string.fills_the_screen_leaving_56dp)
            } else {
                stringResource(R.string.turns_the_single_subtitle_into)
            },
            checked = style.lyricOverlayFullHeight,
            onCheckedChange = onLyricOverlayFullHeight,
            onReset = resetAction(style.lyricOverlayFullHeight != SettingsDefaults.OVERLAY_FULL_HEIGHT) {
                onLyricOverlayFullHeight(SettingsDefaults.OVERLAY_FULL_HEIGHT)
            },
        )
        // 形态开关在最上面：它决定下面出现哪一套尺寸控件。
        if (style.lyricOverlayFullHeight) {
            // 全屏形态：宽度、高度、水平 / 垂直位置都是百分比滑块。
            // 两套值刻意分开存（全屏 vs 单条），切换形态互不覆盖。
            SliderRow(
                title = stringResource(R.string.panel_width, style.lyricOverlayFullWidthPercent),
                subtitle = if (style.lyricOverlayFullWidthPercent >= 100) {
                    stringResource(R.string.full_width_so_there_is)
                } else {
                    stringResource(R.string.of_the_screen_width_leaving, style.lyricOverlayFullWidthPercent, 100 - style.lyricOverlayFullWidthPercent)
                },
                value = style.lyricOverlayFullWidthPercent.toFloat(),
                range = SettingsDefaults.OVERLAY_FULL_WIDTH_RANGE.first.toFloat()..
                    SettingsDefaults.OVERLAY_FULL_WIDTH_RANGE.last.toFloat(),
                onValueChange = {
                    onLyricOverlayFullWidthPercent(it.toInt().coerceIn(30, 100))
                },
                onReset = resetAction(
                    style.lyricOverlayFullWidthPercent != SettingsDefaults.OVERLAY_FULL_WIDTH_PERCENT,
                ) { onLyricOverlayFullWidthPercent(SettingsDefaults.OVERLAY_FULL_WIDTH_PERCENT) },
            )
            SliderRow(
                title = stringResource(R.string.panel_height, style.lyricOverlayFullHeightPercent),
                subtitle = if (style.lyricOverlayFullHeightPercent >= 100) {
                    stringResource(R.string.screen_height_minus_the_head)
                } else {
                    stringResource(R.string.of_the_screen_height_dock, style.lyricOverlayFullHeightPercent)
                },
                value = style.lyricOverlayFullHeightPercent.toFloat(),
                range = SettingsDefaults.OVERLAY_FULL_HEIGHT_RANGE.first.toFloat()..
                    SettingsDefaults.OVERLAY_FULL_HEIGHT_RANGE.last.toFloat(),
                onValueChange = { onLyricOverlayFullHeightPercent(it.toInt().coerceIn(30, 100)) },
                onReset = resetAction(
                    style.lyricOverlayFullHeightPercent != SettingsDefaults.OVERLAY_FULL_HEIGHT_PERCENT,
                ) { onLyricOverlayFullHeightPercent(SettingsDefaults.OVERLAY_FULL_HEIGHT_PERCENT) },
            )
            SliderRow(
                title = stringResource(R.string.horizontal_position, positionLabel(style.lyricOverlayFullOffsetPercent)),
                subtitle = if (style.lyricOverlayFullWidthPercent >= 100) {
                    stringResource(R.string.at_100_width_there_is)
                } else {
                    stringResource(R.string.moves_the_panel_between_the)
                },
                value = style.lyricOverlayFullOffsetPercent.toFloat(),
                range = 0f..100f,
                onValueChange = { onLyricOverlayFullOffsetPercent(it.toInt().coerceIn(0, 100)) },
                onReset = resetAction(
                    style.lyricOverlayFullOffsetPercent != SettingsDefaults.OVERLAY_FULL_OFFSET_PERCENT,
                ) {
                    onLyricOverlayFullOffsetPercent(SettingsDefaults.OVERLAY_FULL_OFFSET_PERCENT)
                },
            )
            SliderRow(
                title = stringResource(R.string.vertical_position, positionLabel(style.lyricOverlayFullYPercent, horizontal = false)),
                subtitle = if (style.lyricOverlayFullHeightPercent >= 100) {
                    stringResource(R.string.at_100_height_there_is)
                } else {
                    stringResource(R.string.moves_the_panel_between_the_2)
                },
                value = style.lyricOverlayFullYPercent.toFloat(),
                range = 0f..100f,
                onValueChange = { onLyricOverlayFullYPercent(it.toInt().coerceIn(0, 100)) },
                onReset = resetAction(
                    style.lyricOverlayFullYPercent != SettingsDefaults.OVERLAY_FULL_Y_PERCENT,
                ) { onLyricOverlayFullYPercent(SettingsDefaults.OVERLAY_FULL_Y_PERCENT) },
            )
            // 页内示意图（v1.1.22）：全屏浮层在 App 内不绘制，改完当场看不到，
            // 所以给一张跟屏幕同比例的缩略图，宽度 / 高度 / 位置怎么变它就怎么变。
            OverlayFullPreviewMock(
                widthPercent = style.lyricOverlayFullWidthPercent,
                offsetPercent = style.lyricOverlayFullOffsetPercent,
                heightPercent = style.lyricOverlayFullHeightPercent,
                yPercent = style.lyricOverlayFullYPercent,
            )
        } else {
            // 单条字幕：行数（自动 = 按高度反推）、宽度、高度、两个方向的位置
            ActionRow(
                title = stringResource(R.string.floating_lyric_lines),
                subtitle = if (style.lyricOverlayLines == 0 && style.lyricOverlayBoxHeightPercent == 0) {
                    stringResource(R.string.auto_but_the_height_is)
                } else {
                    overlayLinesHint(style.lyricOverlayLines)
                },
                onClick = { overlayChoice = OverlayChoice.LINES },
                chevron = true,
                onReset = resetAction(style.lyricOverlayLines != SettingsDefaults.OVERLAY_LINES) {
                    onLyricOverlayLines(SettingsDefaults.OVERLAY_LINES)
                },
            )
            SliderRow(
                title = stringResource(R.string.floating_lyric_width, style.lyricOverlayWidthPercent),
                subtitle = if (style.lyricOverlayWidthPercent >= 100) {
                    stringResource(R.string.full_width_so_it_cannot)
                } else {
                    stringResource(R.string.percentage_of_the_screen_width)
                },
                value = style.lyricOverlayWidthPercent.toFloat(),
                range = 1f..100f,
                // 拖动时逐帧写回：宽度与屏幕是直接的比例关系，松手才变会让人
                // 以为「拖了半天没反应」。引擎侧每次都会重摆窗口，正好当实时预览用。
                onValueChange = { onLyricOverlayWidthPercent(it.toInt().coerceIn(1, 100)) },
                onReset = resetAction(
                    style.lyricOverlayWidthPercent != SettingsDefaults.OVERLAY_WIDTH_PERCENT,
                ) { onLyricOverlayWidthPercent(SettingsDefaults.OVERLAY_WIDTH_PERCENT) },
            )
            SliderRow(
                title = if (style.lyricOverlayBoxHeightPercent == 0) {
                    stringResource(R.string.height_auto)
                } else {
                    stringResource(R.string.height, style.lyricOverlayBoxHeightPercent)
                },
                subtitle = if (style.lyricOverlayBoxHeightPercent == 0) {
                    stringResource(R.string.auto_sizes_to_the_number)
                } else {
                    stringResource(R.string.of_screen_height_once_fixed, style.lyricOverlayBoxHeightPercent)
                },
                value = style.lyricOverlayBoxHeightPercent.toFloat(),
                range = 0f..100f,
                onValueChange = {
                    val v = it.toInt()
                    // 0 是「自动」档；1..9 没有意义（压成一条缝），直接跳到 10
                    onLyricOverlayBoxHeightPercent(if (v == 0) 0 else v.coerceAtLeast(10))
                },
                onReset = resetAction(
                    style.lyricOverlayBoxHeightPercent != SettingsDefaults.OVERLAY_BOX_HEIGHT_PERCENT,
                ) { onLyricOverlayBoxHeightPercent(SettingsDefaults.OVERLAY_BOX_HEIGHT_PERCENT) },
            )
            SliderRow(
                title = stringResource(R.string.horizontal_position_2, positionLabel(style.lyricOverlayXPercent)),
                subtitle = stringResource(R.string.moves_between_the_left_and),
                value = style.lyricOverlayXPercent.toFloat(),
                range = 0f..100f,
                onValueChange = { onLyricOverlayXPercent(it.toInt().coerceIn(0, 100)) },
                onReset = resetAction(
                    style.lyricOverlayXPercent != SettingsDefaults.OVERLAY_X_PERCENT,
                ) { onLyricOverlayXPercent(SettingsDefaults.OVERLAY_X_PERCENT) },
            )
            SliderRow(
                title = stringResource(R.string.vertical_position_2, positionLabel(style.lyricOverlayYPercent, horizontal = false)),
                subtitle = stringResource(R.string.moves_between_the_top_and),
                value = style.lyricOverlayYPercent.toFloat(),
                range = 0f..100f,
                onValueChange = { onLyricOverlayYPercent(it.toInt().coerceIn(0, 100)) },
                onReset = resetAction(
                    style.lyricOverlayYPercent != SettingsDefaults.OVERLAY_Y_PERCENT,
                ) { onLyricOverlayYPercent(SettingsDefaults.OVERLAY_Y_PERCENT) },
            )
        } // else：单条字幕那一套尺寸

        // 位置调整（拖拽微调）：v1.2.54 第二版才搬进本组。
        //
        // 它此前孤零零地挂在页面最底部 —— 想微调位置得先滚到页尾，而「位置」
        // 这一组就在屏幕上方。两种形态给的是**两条不同的操作路径**，按钮文案也据此分开：
        //  - 单条字幕：进入后横竖都能拖，窗口小而自由；
        //  - 全屏歌词：只能左右拖（高度由屏幕决定），拖完双击即可锁定。
        // 不合成一个按钮，是因为「拖到什么程度算对」在两种形态下完全不同 ——
        // 一个提示「上下左右」，另一个只提示「左右」，合并会让人以为全屏也能上下挪。
        if (canDrawOverlay) {
            ActionRow(
                title = when {
                    !style.overlayEditing -> if (style.lyricOverlayFullHeight) {
                        stringResource(R.string.adjust_horizontal_position_on_the)
                    } else {
                        stringResource(R.string.adjust_floating_lyric_position)
                    }
                    else -> stringResource(R.string.finish_adjusting)
                },
                subtitle = when {
                    style.overlayEditing && style.lyricOverlayFullHeight ->
                        stringResource(R.string.adjusting_drag_the_lyrics_on)
                    style.overlayEditing ->
                        stringResource(R.string.drag_the_lyrics_anywhere_on)
                    // 满宽时全屏窗口盖住整块屏：直接进编辑态会「吃触摸但拖不动」，
                    // 所以这里先说清楚点下去会发生什么（实现里会自动留出 8% 余量）。
                    style.lyricOverlayFullHeight && style.lyricOverlayFullWidthPercent >= 100 ->
                        stringResource(R.string.currently_full_width_with_no)
                    style.lyricOverlayFullHeight ->
                        stringResource(R.string.temporarily_unlocks_dragging_within_the)
                    else ->
                        stringResource(R.string.temporarily_unlocks_dragging_the_position)
                },
                onClick = {
                    val entering = !style.overlayEditing
                    if (entering && style.lyricOverlayFullHeight) {
                        // 满宽进编辑态等于「能吃触摸但拖不动」：桌面被盖住、用户还以为拖成功了。
                        // 这里先收 8% 留白，把「点了就能拖」变成确定性结果。
                        val narrowed = style.lyricOverlayFullWidthPercent >= 100
                        if (narrowed) onLyricOverlayFullWidthPercent(OVERLAY_FULL_EDIT_LEAVE_PERCENT)
                        // 全屏编辑态在 App 内是隐藏的（否则会盖住本页、连「完成调整」都点不到），
                        // 所以必须说清楚「去哪儿拖」——否则用户会觉得按了没反应。
                        postNotice(
                            if (narrowed) {
                                AppStrings.s(R.string.adjusting_width_narrowed_to_92)
                            } else {
                                AppStrings.s(R.string.adjusting_drag_the_lyrics_on_2)
                            },
                        )
                    }
                    onOverlayEditing(entering)
                },
            )
        }
        } // 位置与尺寸

        // ---------------- 正文（四卡重组：正文 / 副行 / 标题 / 窗框，参照 anylyric 按「改谁」分卡）----------------
        // 每卡只放那一个对象自己的可调项；顺序统一 字号→加粗→颜色→透明度→对齐，
        // WindTone 无独立加粗开关、正文恒亮（有意的不对称，与 anylyric 一致）。
        OverlayGroup(
            title = stringResource(R.string.overlay_group_body),
            subtitle = textSummary(style),
            expanded = groupText,
            onToggle = { groupText = !groupText },
        ) {
        // 副行项已搬到下面的「副行」卡，本卡只剩正文与当前行；
        // 但「只有一行歌词」仍需这个判据来决定当前行字号步进的起点提示。
        val multiLine = style.lyricOverlayFullHeight || style.lyricOverlayLines != 1
        // v1.2.54：字号一律用**磅值 + −/＋ 步进**，取消滑杆与上下限
        // （用户原话：「字号大小不按区间，用磅，没有区间限制，参考 anylyric」）。
        // 滑杆天生要 range，所以只要留着滑杆就一定有区间。
        StepperRow(
            title = stringResource(R.string.body_size_sp),
            subtitle = stringResource(R.string.continuously_adjustable_from_12_to),
            valueLabel = stringResource(R.string.overlay_size_pt, style.lyricOverlayTextSp),
            onDecrease = {
                onLyricOverlayTextSp(
                    (style.lyricOverlayTextSp - FONT_STEP_SP)
                        .coerceAtLeast(SettingsDefaults.OVERLAY_FONT_MIN_SP),
                )
            },
            onIncrease = { onLyricOverlayTextSp(style.lyricOverlayTextSp + FONT_STEP_SP) },
            onReset = resetAction(style.lyricOverlayTextSp != SettingsDefaults.OVERLAY_TEXT_SP) {
                onLyricOverlayTextSp(SettingsDefaults.OVERLAY_TEXT_SP)
            },
        )
        ActionRow(
            title = stringResource(R.string.floating_lyric_alignment),
            subtitle = if (style.lyricOverlayAlign == 1) {
                stringResource(R.string.lyrics_align_left_inside_the)
            } else {
                stringResource(R.string.lyrics_centered_horizontally_in_the)
            },
            onClick = { overlayChoice = OverlayChoice.ALIGN },
            trailing = OVERLAY_ALIGN_LABELS[style.lyricOverlayAlign],
            chevron = true,
            onReset = resetAction(style.lyricOverlayAlign != SettingsDefaults.OVERLAY_ALIGN) {
                onLyricOverlayAlign(SettingsDefaults.OVERLAY_ALIGN)
            },
        )
        ActionRow(
            title = stringResource(R.string.floating_lyric_text_color),
            subtitle = stringResource(R.string.title_context_lines_and_body),
            onClick = { colorPickerShown = true },
            swatch = style.lyricOverlayTextColor,
            chevron = true,
            onReset = resetAction(
                style.lyricOverlayTextColor != SettingsDefaults.OVERLAY_TEXT_COLOR,
            ) { onLyricOverlayTextColor(SettingsDefaults.OVERLAY_TEXT_COLOR) },
        )
        // ---- v1.2.54：当前行 / 其他行分开调，行距随后，最后是全局描边 ----
        //
        // 为什么拆成两组：真实需求就是「当前行要显眼、其他行要退后」。
        // 原先只有「当前行颜色 + 压暗百分比」两项，字号与色相都被绑在正文上，
        // 想把当前行放大、其他行换成灰色都做不到。
        GroupLabel(stringResource(R.string.overlay_current_line))
        ActionRow(
            title = stringResource(R.string.current_line_color),
            subtitle = if (style.lyricOverlayCurrentColor == 0) {
                stringResource(R.string.follows_the_text_color_above)
            } else {
                stringResource(R.string.highlights_the_current_line_in)
            },
            onClick = { currentColorPickerShown = true },
            swatch = if (style.lyricOverlayCurrentColor == 0) {
                style.lyricOverlayTextColor
            } else {
                style.lyricOverlayCurrentColor
            },
            chevron = true,
            onReset = resetAction(
                style.lyricOverlayCurrentColor != SettingsDefaults.OVERLAY_CURRENT_COLOR,
            ) { onLyricOverlayCurrentColor(SettingsDefaults.OVERLAY_CURRENT_COLOR) },
        )
        // 字号：0 = 跟随正文（默认），非 0 为绝对磅值。加号从「跟随」出发时
        // 以正文为起点加减一档，用户不会因为 0 这个哨兵值看不出该往哪边点。
        StepperRow(
            title = stringResource(R.string.overlay_current_size),
            subtitle = stringResource(R.string.overlay_step_hint),
            valueLabel = lineSizeLabel(style.lyricOverlayCurrentSp, style.lyricOverlayTextSp),
            onDecrease = {
                onLyricOverlayCurrentSp(
                    stepDown(style.lyricOverlayCurrentSp, style.lyricOverlayTextSp),
                )
            },
            onIncrease = {
                onLyricOverlayCurrentSp(
                    stepUp(style.lyricOverlayCurrentSp, style.lyricOverlayTextSp),
                )
            },
            onReset = resetAction(
                style.lyricOverlayCurrentSp != SettingsDefaults.OVERLAY_CURRENT_SP,
            ) { onLyricOverlayCurrentSp(SettingsDefaults.OVERLAY_CURRENT_SP) },
        )
        // ---- 逐字歌词（参照 anylyric 0.2.28）：唱到哪个字亮哪个字 ----
        // 开关放全局；「已唱颜色 / 未唱不透明度」是样式项，随日夜两套。
        GroupLabel(stringResource(R.string.overlay_group_word))
        SwitchRow(
            title = stringResource(R.string.word_by_word),
            subtitle = stringResource(R.string.word_by_word_hint),
            checked = style.wordByWord,
            onCheckedChange = onWordByWord,
            onReset = resetAction(style.wordByWord != SettingsDefaults.OVERLAY_WORD_BY_WORD) {
                onWordByWord(SettingsDefaults.OVERLAY_WORD_BY_WORD)
            },
        )
        if (style.wordByWord) {
            ActionRow(
                title = stringResource(R.string.word_sung_color),
                subtitle = if (style.wordSungColor == 0) {
                    stringResource(R.string.follows_the_text_color_above)
                } else {
                    stringResource(R.string.word_sung_color_sub)
                },
                onClick = { wordSungColorPickerShown = true },
                swatch = if (style.wordSungColor == 0) {
                    if (style.lyricOverlayCurrentColor != 0) style.lyricOverlayCurrentColor
                    else style.lyricOverlayTextColor
                } else style.wordSungColor,
                chevron = true,
                onReset = resetAction(
                    style.wordSungColor != SettingsDefaults.OVERLAY_WORD_SUNG_COLOR,
                ) { onWordSungColor(SettingsDefaults.OVERLAY_WORD_SUNG_COLOR) },
            )
            SliderRow(
                title = stringResource(
                    R.string.word_unsung_alpha,
                ),
                subtitle = stringResource(R.string.word_unsung_alpha_sub),
                value = style.wordUnsungAlpha,
                range = SettingsDefaults.WORD_UNSUNG_ALPHA_MIN..SettingsDefaults.WORD_UNSUNG_ALPHA_MAX,
                onValueChange = { onWordUnsungAlpha(it) },
                onReset = resetAction(
                    style.wordUnsungAlpha != SettingsDefaults.WORD_UNSUNG_ALPHA_DEFAULT,
                ) { onWordUnsungAlpha(SettingsDefaults.WORD_UNSUNG_ALPHA_DEFAULT) },
            )
        }
        } // 正文

        // ---------------- 副行（四卡重组：从原「歌词文字」拆出其他行 + 行距）----------------
        // 只有一行歌词时，其他行与行距都无从作用 —— 整卡收起。
        val multiLine = style.lyricOverlayFullHeight || style.lyricOverlayLines != 1
        OverlayGroup(
            title = stringResource(R.string.overlay_group_secondary),
            subtitle = stringResource(R.string.overlay_secondary_summary),
            expanded = groupSecondary,
            onToggle = { groupSecondary = !groupSecondary },
        ) {
            if (multiLine) {
                // 顺序：字号 → 颜色 → 透明度（压暗）
                StepperRow(
                    title = stringResource(R.string.overlay_context_size),
                    subtitle = stringResource(R.string.overlay_step_hint),
                    valueLabel = lineSizeLabel(style.lyricOverlayContextSp, style.lyricOverlayTextSp),
                    onDecrease = { onLyricOverlayContextSp(stepDown(style.lyricOverlayContextSp, style.lyricOverlayTextSp)) },
                    onIncrease = { onLyricOverlayContextSp(stepUp(style.lyricOverlayContextSp, style.lyricOverlayTextSp)) },
                    onReset = resetAction(
                        style.lyricOverlayContextSp != SettingsDefaults.OVERLAY_CONTEXT_SP,
                    ) { onLyricOverlayContextSp(SettingsDefaults.OVERLAY_CONTEXT_SP) },
                )
                ActionRow(
                    title = stringResource(R.string.overlay_context_color),
                    subtitle = if (style.lyricOverlayContextColor == 0) {
                        stringResource(R.string.follows_the_text_color_above)
                    } else {
                        stringResource(R.string.overlay_context_color_sub)
                    },
                    onClick = { contextColorPickerShown = true },
                    swatch = if (style.lyricOverlayContextColor == 0) {
                        style.lyricOverlayTextColor
                    } else style.lyricOverlayContextColor,
                    chevron = true,
                    onReset = resetAction(
                        style.lyricOverlayContextColor != SettingsDefaults.OVERLAY_CONTEXT_COLOR,
                    ) { onLyricOverlayContextColor(SettingsDefaults.OVERLAY_CONTEXT_COLOR) },
                )
                SliderRow(
                    title = stringResource(R.string.context_line_brightness, style.lyricOverlayDimPercent),
                    subtitle = stringResource(R.string.brightness_kept_for_context_lines),
                    value = style.lyricOverlayDimPercent.toFloat(),
                    range = SettingsDefaults.OVERLAY_DIM_RANGE.first.toFloat()..
                        SettingsDefaults.OVERLAY_DIM_RANGE.last.toFloat(),
                    onValueChange = { onLyricOverlayDimPercent(it.roundToInt().coerceIn(
                        SettingsDefaults.OVERLAY_DIM_RANGE.first,
                        SettingsDefaults.OVERLAY_DIM_RANGE.last,
                    )) },
                    onReset = resetAction(
                        style.lyricOverlayDimPercent != SettingsDefaults.OVERLAY_DIM_PERCENT,
                    ) { onLyricOverlayDimPercent(SettingsDefaults.OVERLAY_DIM_PERCENT) },
                )
                SliderRow(
                    title = if (style.lyricOverlayLineSpacingDp == 0) {
                        stringResource(R.string.lyric_line_spacing_compact)
                    } else {
                        stringResource(R.string.lyric_line_spacing_dp, style.lyricOverlayLineSpacingDp)
                    },
                    subtitle = stringResource(R.string.gap_between_lyric_lines_reduce),
                    value = style.lyricOverlayLineSpacingDp.toFloat(),
                    range = SettingsDefaults.OVERLAY_LINE_SPACING_RANGE.first.toFloat()..
                        SettingsDefaults.OVERLAY_LINE_SPACING_RANGE.last.toFloat(),
                    onValueChange = { onLyricOverlayLineSpacingDp(it.roundToInt().coerceIn(
                        SettingsDefaults.OVERLAY_LINE_SPACING_RANGE.first,
                        SettingsDefaults.OVERLAY_LINE_SPACING_RANGE.last,
                    )) },
                    onReset = resetAction(
                        style.lyricOverlayLineSpacingDp != SettingsDefaults.OVERLAY_LINE_SPACING_DP,
                    ) { onLyricOverlayLineSpacingDp(SettingsDefaults.OVERLAY_LINE_SPACING_DP) },
                )
            } else {
                Text(
                    text = stringResource(R.string.overlay_secondary_single_line_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } // 副行

        // ---------------- 标题（v1.2.54：独立成组，位置 / 对齐 / 颜色 / 大小 / 描边都可调） ----------------
        OverlayGroup(
            title = stringResource(R.string.overlay_group_title),
            subtitle = titleSummary(style),
            expanded = groupTitle,
            onToggle = { groupTitle = !groupTitle },
        ) {
            // 「歌名 + 歌手」两行小字（v1.1.15，默认关闭）。
            SwitchRow(
                title = stringResource(R.string.show_title_and_artist),
                subtitle = if (style.lyricOverlayShowTitle) {
                    stringResource(R.string.adds_two_small_lines_at)
                } else {
                    stringResource(R.string.lyrics_only_no_title_lines)
                },
                checked = style.lyricOverlayShowTitle,
                onCheckedChange = onLyricOverlayShowTitle,
                onReset = resetAction(style.lyricOverlayShowTitle != SettingsDefaults.OVERLAY_SHOW_TITLE) {
                    onLyricOverlayShowTitle(SettingsDefaults.OVERLAY_SHOW_TITLE)
                },
            )
            // 关掉时下面的位置 / 对齐 / 字号 / 颜色 / 描边全部收起：
            // 它们只对「已经显示标题」有意义，留着就是点了没反应的死控件。
            if (style.lyricOverlayShowTitle) {
                ActionRow(
                    title = stringResource(R.string.title_content),
                    subtitle = when (style.lyricOverlayTitleMode) {
                        1 -> stringResource(R.string.title_only_a_more_compact)
                        2 -> stringResource(R.string.artist_only)
                        3 -> stringResource(R.string.title_artist_truncated)
                        else -> stringResource(R.string.both_title_and_artist_default)
                    },
                    onClick = { overlayChoice = OverlayChoice.TITLE_MODE },
                    trailing = OVERLAY_TITLE_MODE_LABELS[style.lyricOverlayTitleMode],
                    chevron = true,
                    onReset = resetAction(
                        style.lyricOverlayTitleMode != SettingsDefaults.OVERLAY_TITLE_MODE,
                    ) { onLyricOverlayTitleMode(SettingsDefaults.OVERLAY_TITLE_MODE) },
                )
                // 位置：上 / 下（v1.2.54）
                ChoiceRow(
                    title = stringResource(R.string.overlay_title_position),
                    subtitle = stringResource(R.string.overlay_title_position_sub),
                    options = listOf(
                        stringResource(R.string.overlay_title_pos_top),
                        stringResource(R.string.overlay_title_pos_bottom),
                    ),
                    selectedIndex = style.lyricOverlayTitlePos.coerceIn(0, 1),
                    onSelect = { onLyricOverlayTitlePos(it) },
                    onReset = resetAction(
                        style.lyricOverlayTitlePos != SettingsDefaults.OVERLAY_TITLE_POS,
                    ) { onLyricOverlayTitlePos(SettingsDefaults.OVERLAY_TITLE_POS) },
                )
                // 对齐：左 / 中 / 右（v1.2.54）
                ChoiceRow(
                    title = stringResource(R.string.overlay_title_align),
                    subtitle = stringResource(R.string.overlay_title_align_sub),
                    options = listOf(
                        stringResource(R.string.overlay_align_left),
                        stringResource(R.string.overlay_align_center),
                        stringResource(R.string.overlay_align_right),
                    ),
                    selectedIndex = style.lyricOverlayTitleAlign.coerceIn(0, 2),
                    onSelect = { onLyricOverlayTitleAlign(it) },
                    onReset = resetAction(
                        style.lyricOverlayTitleAlign != SettingsDefaults.OVERLAY_TITLE_ALIGN,
                    ) { onLyricOverlayTitleAlign(SettingsDefaults.OVERLAY_TITLE_ALIGN) },
                )
                // 大小：独立磅值（v1.2.54 起不再按正文百分比）。标题与正文解耦，
                // 用户直接说「标题 13 磅」，不用先看正文多少磅再心算百分比。
                StepperRow(
                    title = stringResource(R.string.title_size_of_body),
                    subtitle = stringResource(R.string.overlay_title_size_follow),
                    valueLabel = stringResource(R.string.overlay_size_pt, style.lyricOverlayTitleSp),
                    onDecrease = {
                        onLyricOverlayTitleSp(
                            (style.lyricOverlayTitleSp - FONT_STEP_SP)
                                .coerceAtLeast(SettingsDefaults.OVERLAY_FONT_MIN_SP),
                        )
                    },
                    onIncrease = {
                        onLyricOverlayTitleSp(style.lyricOverlayTitleSp + FONT_STEP_SP)
                    },
                    onReset = resetAction(
                        style.lyricOverlayTitleSp != SettingsDefaults.OVERLAY_TITLE_SP,
                    ) { onLyricOverlayTitleSp(SettingsDefaults.OVERLAY_TITLE_SP) },
                )
                // 颜色：0 = 跟随歌词文字色（压到 78%），自选色则原样使用
                ActionRow(
                    title = stringResource(R.string.overlay_title_color),
                    subtitle = if (style.lyricOverlayTitleColor == 0) {
                        stringResource(R.string.follows_the_text_color_above)
                    } else {
                        stringResource(R.string.overlay_title_color_sub)
                    },
                    onClick = { titleColorPickerShown = true },
                    swatch = if (style.lyricOverlayTitleColor == 0) {
                        style.lyricOverlayTextColor
                    } else {
                        style.lyricOverlayTitleColor
                    },
                    chevron = true,
                    onReset = resetAction(
                        style.lyricOverlayTitleColor != SettingsDefaults.OVERLAY_TITLE_COLOR,
                    ) { onLyricOverlayTitleColor(SettingsDefaults.OVERLAY_TITLE_COLOR) },
                )
                // 描边：标题是独立 TextView，所以能单独开描边（歌词做不到按行设）
                SwitchRow(
                    title = stringResource(R.string.overlay_title_outline),
                    subtitle = if (style.lyricOverlayTitleStrokeEnabled) {
                        stringResource(R.string.overlay_title_outline_on)
                    } else {
                        stringResource(R.string.overlay_title_outline_off)
                    },
                    checked = style.lyricOverlayTitleStrokeEnabled,
                    onCheckedChange = onLyricOverlayTitleStrokeEnabled,
                    onReset = resetAction(
                        style.lyricOverlayTitleStrokeEnabled != SettingsDefaults.OVERLAY_TITLE_STROKE_ON,
                    ) { onLyricOverlayTitleStrokeEnabled(SettingsDefaults.OVERLAY_TITLE_STROKE_ON) },
                )
                if (style.lyricOverlayTitleStrokeEnabled) {
                    SliderRow(
                        title = stringResource(
                            R.string.overlay_title_outline_dp,
                            style.lyricOverlayTitleStrokeWidthDp,
                        ),
                        subtitle = stringResource(R.string.outline_width_around_the_text),
                        value = style.lyricOverlayTitleStrokeWidthDp.toFloat(),
                        range = SettingsDefaults.OVERLAY_TITLE_STROKE_WIDTH_RANGE.first.toFloat()..
                            SettingsDefaults.OVERLAY_TITLE_STROKE_WIDTH_RANGE.last.toFloat(),
                        onValueChange = {
                            onLyricOverlayTitleStrokeWidthDp(it.roundToInt().coerceIn(
                                SettingsDefaults.OVERLAY_TITLE_STROKE_WIDTH_RANGE.first,
                                SettingsDefaults.OVERLAY_TITLE_STROKE_WIDTH_RANGE.last,
                            ))
                        },
                        onReset = resetAction(
                            style.lyricOverlayTitleStrokeWidthDp != SettingsDefaults.OVERLAY_TITLE_STROKE_WIDTH_DP,
                        ) { onLyricOverlayTitleStrokeWidthDp(SettingsDefaults.OVERLAY_TITLE_STROKE_WIDTH_DP) },
                    )
                    ActionRow(
                        title = stringResource(R.string.overlay_title_outline_color),
                        subtitle = stringResource(R.string.color_of_the_text_outline),
                        onClick = { titleStrokeColorPickerShown = true },
                        swatch = style.lyricOverlayTitleStrokeColor,
                        chevron = true,
                        onReset = resetAction(
                            style.lyricOverlayTitleStrokeColor != SettingsDefaults.OVERLAY_TITLE_STROKE_COLOR,
                        ) { onLyricOverlayTitleStrokeColor(SettingsDefaults.OVERLAY_TITLE_STROKE_COLOR) },
                    )
                }
            }
        } // 标题

        // ---------------- 窗框（四卡重组：原「背景」卡 + 从文字卡移入的描边）----------------
        // v1.1.51：原来的「底板三档 + 自定义背景开关 + 色板 + 不透明度」四件套
        // 语义重复（同一个结果有两套开关），并成「颜色 + 不透明度」两项；
        // 0% 就是无底板，文字自动换硬描边，不再需要一个开关。
        // 描边属于「框」不属于「字」，与 anylyric 的窗框卡归位一致。
        OverlayGroup(
            title = stringResource(R.string.overlay_group_frame),
            subtitle = backgroundSummary(style),
            expanded = groupBackground,
            onToggle = { groupBackground = !groupBackground },
        ) {
        SliderRow(
            title = stringResource(R.string.background_opacity, style.lyricOverlayBgAlphaPercent),
            subtitle = if (style.lyricOverlayBgAlphaPercent == 0) {
                stringResource(R.string.t_0_no_backdrop_the_background_label)
            } else {
                stringResource(R.string.t_0_is_fully_transparent_100_label)
            },
            value = style.lyricOverlayBgAlphaPercent.toFloat(),
            range = 0f..100f,
            onValueChange = { onLyricOverlayBgAlphaPercent(it.roundToInt().coerceIn(0, 100)) },
            onReset = resetAction(
                style.lyricOverlayBgAlphaPercent != SettingsDefaults.OVERLAY_BG_ALPHA_PERCENT,
            ) { onLyricOverlayBgAlphaPercent(SettingsDefaults.OVERLAY_BG_ALPHA_PERCENT) },
        )
        // 不透明度 0 = 没有底板：颜色 / 圆角 / 边框三项都作用在一块看不见的板上，
        // 一律收起（v1.2.54「不起效的就收起」）。值仍留在盘上，拉回 >0 就复现。
        if (style.lyricOverlayBgAlphaPercent > 0) {
        OverlayBgPalette(
            selected = style.lyricOverlayBgColor,
            onPick = onLyricOverlayBgColor,
        )
        // 预设之外的颜色：色相 / 饱和度 / 亮度三档滑杆，可调出任意颜色
        ActionRow(
            title = stringResource(R.string.background_color),
            subtitle = if (style.lyricOverlayBgAlphaPercent == 0) {
                stringResource(R.string.opacity_is_0_so_the)
            } else {
                stringResource(R.string.beyond_the_preset_swatches_hue)
            },
            onClick = { bgColorPickerShown = true },
            swatch = style.lyricOverlayBgColor,
            chevron = true,
            onReset = resetAction(
                style.lyricOverlayBgColor != SettingsDefaults.OVERLAY_BG_COLOR,
            ) { onLyricOverlayBgColor(SettingsDefaults.OVERLAY_BG_COLOR) },
        )
        // ---- v1.1.52 样式补全：底板圆角 / 边框 ----
        SliderRow(
            title = stringResource(R.string.backdrop_radius_dp, style.lyricOverlayCornerRadiusDp),
            subtitle = stringResource(R.string.corner_radius_of_the_backdrop),
            value = style.lyricOverlayCornerRadiusDp.toFloat(),
            range = SettingsDefaults.OVERLAY_CORNER_RADIUS_RANGE.first.toFloat()..
                SettingsDefaults.OVERLAY_CORNER_RADIUS_RANGE.last.toFloat(),
            onValueChange = { onLyricOverlayCornerRadiusDp(it.roundToInt().coerceIn(
                SettingsDefaults.OVERLAY_CORNER_RADIUS_RANGE.first,
                SettingsDefaults.OVERLAY_CORNER_RADIUS_RANGE.last,
            )) },
            onReset = resetAction(
                style.lyricOverlayCornerRadiusDp != SettingsDefaults.OVERLAY_CORNER_RADIUS_DP,
            ) { onLyricOverlayCornerRadiusDp(SettingsDefaults.OVERLAY_CORNER_RADIUS_DP) },
        )
        SliderRow(
            title = if (style.lyricOverlayBorderWidthDp == 0) {
                stringResource(R.string.backdrop_border_none)
            } else {
                stringResource(R.string.backdrop_border_dp, style.lyricOverlayBorderWidthDp)
            },
            subtitle = if (style.lyricOverlayBorderWidthDp == 0) {
                stringResource(R.string.no_border_default_add_one)
            } else {
                stringResource(R.string.a_thin_border_around_the)
            },
            value = style.lyricOverlayBorderWidthDp.toFloat(),
            range = SettingsDefaults.OVERLAY_BORDER_WIDTH_RANGE.first.toFloat()..
                SettingsDefaults.OVERLAY_BORDER_WIDTH_RANGE.last.toFloat(),
            onValueChange = { onLyricOverlayBorderWidthDp(it.roundToInt().coerceIn(
                SettingsDefaults.OVERLAY_BORDER_WIDTH_RANGE.first,
                SettingsDefaults.OVERLAY_BORDER_WIDTH_RANGE.last,
            )) },
            onReset = resetAction(
                style.lyricOverlayBorderWidthDp != SettingsDefaults.OVERLAY_BORDER_WIDTH_DP,
            ) { onLyricOverlayBorderWidthDp(SettingsDefaults.OVERLAY_BORDER_WIDTH_DP) },
        )
        if (style.lyricOverlayBorderWidthDp > 0) {
            ActionRow(
                title = stringResource(R.string.border_color),
                subtitle = stringResource(R.string.color_of_the_backdrop_border),
                onClick = { borderColorPickerShown = true },
                swatch = style.lyricOverlayBorderColor,
                chevron = true,
                onReset = resetAction(
                    style.lyricOverlayBorderColor != SettingsDefaults.OVERLAY_BORDER_COLOR,
                ) { onLyricOverlayBorderColor(SettingsDefaults.OVERLAY_BORDER_COLOR) },
            )
        }
        } // 不透明度 > 0
        // ---- 文字描边（从文字卡归位到窗框卡：描边属于「框」，与 anylyric 一致）----
        // 先决定「要不要描边」，再决定「多粗 / 什么色」；关掉时两行收起。
        // 描边总开关独立：关 = 纯文字，连可读性阴影都不画。
        SwitchRow(
            title = stringResource(R.string.text_outline),
            subtitle = if (style.lyricOverlayStrokeEnabled) {
                stringResource(R.string.outline_keeps_text_readable)
            } else {
                stringResource(R.string.outline_off_pure_text)
            },
            checked = style.lyricOverlayStrokeEnabled,
            onCheckedChange = onLyricOverlayStrokeEnabled,
            onReset = resetAction(
                style.lyricOverlayStrokeEnabled != SettingsDefaults.OVERLAY_STROKE_ENABLED,
            ) { onLyricOverlayStrokeEnabled(SettingsDefaults.OVERLAY_STROKE_ENABLED) },
        )
        if (style.lyricOverlayStrokeEnabled) {
            SliderRow(
                title = if (style.lyricOverlayStrokeWidthDp == 0) {
                    stringResource(R.string.text_outline_auto)
                } else {
                    stringResource(R.string.text_outline_dp, style.lyricOverlayStrokeWidthDp)
                },
                subtitle = if (style.lyricOverlayStrokeWidthDp == 0) {
                    stringResource(R.string.auto_3dp_without_a_backdrop)
                } else {
                    stringResource(R.string.outline_width_around_the_text)
                },
                value = style.lyricOverlayStrokeWidthDp.toFloat(),
                range = SettingsDefaults.OVERLAY_STROKE_WIDTH_RANGE.first.toFloat()..
                    SettingsDefaults.OVERLAY_STROKE_WIDTH_RANGE.last.toFloat(),
                onValueChange = { onLyricOverlayStrokeWidthDp(it.roundToInt().coerceIn(
                    SettingsDefaults.OVERLAY_STROKE_WIDTH_RANGE.first,
                    SettingsDefaults.OVERLAY_STROKE_WIDTH_RANGE.last,
                )) },
                onReset = resetAction(
                    style.lyricOverlayStrokeWidthDp != SettingsDefaults.OVERLAY_STROKE_WIDTH_DP,
                ) { onLyricOverlayStrokeWidthDp(SettingsDefaults.OVERLAY_STROKE_WIDTH_DP) },
            )
            ActionRow(
                title = stringResource(R.string.outline_color),
                subtitle = stringResource(R.string.color_of_the_text_outline),
                onClick = { strokeColorPickerShown = true },
                swatch = style.lyricOverlayStrokeColor,
                chevron = true,
                onReset = resetAction(
                    style.lyricOverlayStrokeColor != SettingsDefaults.OVERLAY_STROKE_COLOR,
                ) { onLyricOverlayStrokeColor(SettingsDefaults.OVERLAY_STROKE_COLOR) },
            )
        }
        } // 背景

        // ---------------- 行为 ----------------
        OverlayGroup(
            title = stringResource(R.string.behavior),
            subtitle = behaviorSummary(style),
            expanded = groupBehavior,
            onToggle = { groupBehavior = !groupBehavior },
        ) {
        ActionRow(
            title = stringResource(R.string.floating_lyrics_when_paused),
            subtitle = if (style.lyricOverlayPauseMode == 1) {
                stringResource(R.string.hide_on_pause_and_reappear)
            } else {
                stringResource(R.string.fade_to_translucent_so_you)
            },
            onClick = { overlayChoice = OverlayChoice.PAUSE },
            trailing = OVERLAY_PAUSE_LABELS[style.lyricOverlayPauseMode],
            chevron = true,
            onReset = resetAction(
                style.lyricOverlayPauseMode != SettingsDefaults.OVERLAY_PAUSE_MODE,
            ) { onLyricOverlayPauseMode(SettingsDefaults.OVERLAY_PAUSE_MODE) },
        )
        // v1.1.52：歌词行切换时的淡入时长；0 = 直接切换不动画
        SliderRow(
            title = if (style.lyricOverlayFadeMs == 0) {
                stringResource(R.string.line_transition_off)
            } else {
                stringResource(R.string.line_transition_ms, style.lyricOverlayFadeMs)
            },
            subtitle = if (style.lyricOverlayFadeMs == 0) {
                stringResource(R.string.switches_lines_instantly_with_no)
            } else {
                stringResource(R.string.fade_in_duration_for_a)
            },
            value = style.lyricOverlayFadeMs.toFloat(),
            range = SettingsDefaults.OVERLAY_FADE_RANGE.first.toFloat()..
                SettingsDefaults.OVERLAY_FADE_RANGE.last.toFloat(),
            onValueChange = { onLyricOverlayFadeMs(it.roundToInt().coerceIn(
                SettingsDefaults.OVERLAY_FADE_RANGE.first,
                SettingsDefaults.OVERLAY_FADE_RANGE.last,
            )) },
            onReset = resetAction(
                style.lyricOverlayFadeMs != SettingsDefaults.OVERLAY_FADE_MS,
            ) { onLyricOverlayFadeMs(SettingsDefaults.OVERLAY_FADE_MS) },
        )
        // 360 全景时隐藏（v1.4.0）：读车机系统属性 sys.byd.pano，零权限。
        // 放在「隐藏名单」之前：车机上最常见的 360 场景不需要权限、也不需要勾名单。
        SwitchRow(
            title = stringResource(R.string.hide_while_360_pano),
            subtitle = stringResource(R.string.hide_while_360_pano_sub),
            checked = style.lyricOverlayHideWhenPano,
            onCheckedChange = onLyricOverlayHideWhenPano,
            onReset = resetAction(
                style.lyricOverlayHideWhenPano != SettingsDefaults.OVERLAY_HIDE_WHEN_PANO,
            ) { onLyricOverlayHideWhenPano(SettingsDefaults.OVERLAY_HIDE_WHEN_PANO) },
        )
        // v1.1.29：不显示悬浮窗的应用（360 影像 / 视频类等打开时收起浮层）
        ActionRow(
            title = stringResource(R.string.apps_without_the_overlay),
            subtitle = if (style.lyricOverlayHiddenApps.isEmpty()) {
                stringResource(R.string.nothing_configured_yet_floating_lyrics_2)
            } else {
                stringResource(R.string.apps_configured_tap_to_edit, style.lyricOverlayHiddenApps.size)
            },
            onClick = { showHiddenApps = true },
            chevron = true,
            onReset = resetAction(style.lyricOverlayHiddenApps.isNotEmpty()) {
                onLyricOverlayHiddenApps(emptySet())
            },
        )
        } // 行为

        // ---------------- 侧钮（仅车载，v1.2.54 第二版挪到最后） ----------------
        //
        // 它只在车载模式下真正挂出来，所以手机模式下整组不显示 ——
        // 留着就是一个「开了也看不见」的死开关（「不起效的就收起」）。
        // 放在六张样式卡之后：前三张卡是「歌词长什么样」，侧钮是「车上多几颗按钮」，
        // 后者是外设形态，先看外表再看外设。
        if (carMode) {
            OverlayGroup(
                title = stringResource(R.string.oh_show_handles),
                subtitle = if (style.overlayHandles) {
                    stringResource(R.string.oh_show_handles_on)
                } else {
                    stringResource(R.string.oh_show_handles_off)
                },
                expanded = groupHandles,
                onToggle = { groupHandles = !groupHandles },
            ) {
                SwitchRow(
                    title = stringResource(R.string.oh_show_handles),
                    subtitle = if (style.overlayHandles) {
                        stringResource(R.string.oh_show_handles_on)
                    } else {
                        stringResource(R.string.oh_show_handles_off)
                    },
                    checked = style.overlayHandles,
                    onCheckedChange = onOverlayHandles,
                    onReset = resetAction(style.overlayHandles != SettingsDefaults.OVERLAY_HANDLES) {
                        onOverlayHandles(SettingsDefaults.OVERLAY_HANDLES)
                    },
                )
                // 总开关关掉时，下面三颗钮的开关与顺序全部收起
                if (style.overlayHandles) {
                    SideHandleRows(
                        style = style,
                        onOverlayHandle = onOverlayHandle,
                        onOverlayHandleOrder = onOverlayHandleOrder,
                    )
                }
            }
        }

        // v1.1.52：一键恢复默认。悬浮歌词的设置项如今横跨六组三十多项，
        // 逐行点 ↺ 太折磨 —— 给一个总入口，二次确认防误触。
        // 不动的两样：主开关（用户既然开着就是想用，恢复样式不该把它关掉）
        // 与隐藏名单（那是「哪些 App 别打扰我」的意志，不是样式）。
        //
        // v1.2.54 第二版把它从「行为」卡里搬出来单独一行：恢复默认是**兜底**入口，
        // 卡收起时它也跟着消失，用户在最需要它的时候反而找不到。
        ActionRow(
            title = stringResource(R.string.restore_all_defaults),
            subtitle = stringResource(R.string.restores_shape_size_position_font),
            onClick = { showResetAll = true },
        )
    }
    // 关闭态只留一句「打开后有什么可调」，免得这一整块消失得像设置丢了。
    if (!style.lyricOverlay) {
        Text(
            text = stringResource(R.string.once_on_you_can_adjust),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 4.dp),
        )
    }

    // 位置调整（拖拽微调）已在 v1.2.54 第二版搬进「位置与尺寸」折叠卡：
    // 它属于「摆哪儿」这件事，挂在页尾要用户先滚到最下面才找得到。

    // 悬浮歌词剩下的三个选项共用同一个弹层：标题 / 说明 / 选项列表都由 [OverlayChoice] 提供，
    // 选中项右侧打 ✓，点任意一项即生效并关闭（改完引擎会给一次 6 秒前台预览）。
    // v1.1.51 起字号与底板不再是选项 —— 字号是滑杆，底板并进背景的颜色 + 不透明度。
    overlayChoice?.let { choice ->
        val selected = when (choice) {
            OverlayChoice.LINES -> style.lyricOverlayLines
            OverlayChoice.ALIGN -> style.lyricOverlayAlign
            OverlayChoice.PAUSE -> style.lyricOverlayPauseMode
            OverlayChoice.TITLE_MODE -> style.lyricOverlayTitleMode
        }
        AlertDialog(
            onDismissRequest = { overlayChoice = null },
            title = { Text(choice.title) },
            text = {
                Column {
                    Text(
                        choice.intro,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    choice.options.forEach { option ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    when (choice) {
                                        OverlayChoice.LINES -> onLyricOverlayLines(option.value)
                                        OverlayChoice.ALIGN -> onLyricOverlayAlign(option.value)
                                        OverlayChoice.PAUSE -> onLyricOverlayPauseMode(option.value)
                                        OverlayChoice.TITLE_MODE -> onLyricOverlayTitleMode(option.value)
                                    }
                                    overlayChoice = null
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    option.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (option.value == selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                                Text(
                                    option.hint,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (option.value == selected) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = stringResource(R.string.selected),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { overlayChoice = null }) { Text(stringResource(R.string.off)) }
            },
        )
    }

    // 歌词颜色选择弹层（效果图 ㉙E）：预设色板 / 自定义。
    // 选中即落盘，悬浮窗还会顺带给一次 6 秒预览。
    if (colorPickerShown) {
        ColorPickerSheet(
            title = stringResource(R.string.floating_lyric_text_color),
            intro = stringResource(R.string.color_of_the_lyric_line),
            value = style.lyricOverlayTextColor,
            onPick = { argb -> onLyricOverlayTextColor(argb) },
            onDismiss = { colorPickerShown = false },
        )
    }

    // 背景色的任意取色（v1.1.49）。预设列表关掉：上面那块色板就是背景专用的快选，
    // 这里只负责「要一个色板上没有的颜色」。
    if (bgColorPickerShown) {
        ColorPickerSheet(
            title = stringResource(R.string.overlay_background_color),
            intro = stringResource(R.string.changes_hue_only_opacity_comes),
            value = style.lyricOverlayBgColor,
            showPresets = false,
            onPick = { argb -> onLyricOverlayBgColor(argb) },
            onDismiss = { bgColorPickerShown = false },
        )
    }

    // v1.1.52 样式补全：当前行颜色 / 描边颜色 / 边框颜色的任意取色。
    // 预设色板对「文字类」颜色帮助有限（用户调的多是氛围色），直接给 HSV 三滑杆。
    if (currentColorPickerShown) {
        ColorPickerSheet(
            title = stringResource(R.string.current_line_color),
            intro = stringResource(R.string.separate_highlight_color_for_the),
            value = if (style.lyricOverlayCurrentColor == 0) {
                style.lyricOverlayTextColor
            } else {
                style.lyricOverlayCurrentColor
            },
            showPresets = false,
            onPick = { argb -> onLyricOverlayCurrentColor(argb) },
            onDismiss = { currentColorPickerShown = false },
        )
    }
    // 逐字：已唱字颜色（HSV 三滑杆，与当前行色同款取色器）
    if (wordSungColorPickerShown) {
        ColorPickerSheet(
            title = stringResource(R.string.word_sung_color),
            intro = stringResource(R.string.word_sung_color_sub),
            value = if (style.wordSungColor == 0) {
                if (style.lyricOverlayCurrentColor != 0) style.lyricOverlayCurrentColor
                else style.lyricOverlayTextColor
            } else style.wordSungColor,
            showPresets = false,
            onPick = { argb -> onWordSungColor(argb) },
            onDismiss = { wordSungColorPickerShown = false },
        )
    }
    if (strokeColorPickerShown) {
        ColorPickerSheet(
            title = stringResource(R.string.outline_color),
            intro = stringResource(R.string.outline_color_around_the_text),
            value = style.lyricOverlayStrokeColor,
            showPresets = false,
            onPick = { argb -> onLyricOverlayStrokeColor(argb) },
            onDismiss = { strokeColorPickerShown = false },
        )
    }
    if (borderColorPickerShown) {
        ColorPickerSheet(
            title = stringResource(R.string.border_color),
            intro = stringResource(R.string.color_of_the_backdrop_border_2),
            value = style.lyricOverlayBorderColor,
            showPresets = false,
            onPick = { argb -> onLyricOverlayBorderColor(argb) },
            onDismiss = { borderColorPickerShown = false },
        )
    }
    // v1.2.54：其他行颜色 / 标题颜色 / 标题描边颜色。三类都是「取一个色相」的场景，
    // 预设色板帮不上忙，直接给 HSV 三滑杆。
    if (contextColorPickerShown) {
        ColorPickerSheet(
            title = stringResource(R.string.overlay_context_color),
            intro = stringResource(R.string.overlay_context_color_intro),
            value = if (style.lyricOverlayContextColor == 0) {
                style.lyricOverlayTextColor
            } else {
                style.lyricOverlayContextColor
            },
            showPresets = false,
            onPick = { argb -> onLyricOverlayContextColor(argb) },
            onDismiss = { contextColorPickerShown = false },
        )
    }
    if (titleColorPickerShown) {
        ColorPickerSheet(
            title = stringResource(R.string.overlay_title_color),
            intro = stringResource(R.string.overlay_title_color_intro),
            value = if (style.lyricOverlayTitleColor == 0) {
                style.lyricOverlayTextColor
            } else {
                style.lyricOverlayTitleColor
            },
            showPresets = false,
            onPick = { argb -> onLyricOverlayTitleColor(argb) },
            onDismiss = { titleColorPickerShown = false },
        )
    }
    if (titleStrokeColorPickerShown) {
        ColorPickerSheet(
            title = stringResource(R.string.overlay_title_outline_color),
            intro = stringResource(R.string.color_of_the_text_outline),
            value = style.lyricOverlayTitleStrokeColor,
            showPresets = false,
            onPick = { argb -> onLyricOverlayTitleStrokeColor(argb) },
            onDismiss = { titleStrokeColorPickerShown = false },
        )
    }

    // v1.1.52：全部恢复默认的二次确认。确认后按「形态 → 尺寸位置 → 字体 →
    // 背景 → 行为」的分组顺序逐项写回出厂值（值都来自 SettingsDefaults，
    // 与各行 ↺ 的默认完全同源，不会出现两处「默认」不一致）。
    if (showResetAll) {
        AlertDialog(
            onDismissRequest = { showResetAll = false },
            title = { Text(stringResource(R.string.restore_all_defaults_2)) },
            text = {
                Text(stringResource(R.string.all_floating_lyric_styling_shape))
            },
            confirmButton = {
                TextButton(onClick = {
                    // 形态与行数
                    onLyricOverlayFullHeight(SettingsDefaults.OVERLAY_FULL_HEIGHT)
                    onLyricOverlayLines(SettingsDefaults.OVERLAY_LINES)
                    // 全屏形态的尺寸位置
                    onLyricOverlayFullWidthPercent(SettingsDefaults.OVERLAY_FULL_WIDTH_PERCENT)
                    onLyricOverlayFullHeightPercent(SettingsDefaults.OVERLAY_FULL_HEIGHT_PERCENT)
                    onLyricOverlayFullOffsetPercent(SettingsDefaults.OVERLAY_FULL_OFFSET_PERCENT)
                    onLyricOverlayFullYPercent(SettingsDefaults.OVERLAY_FULL_Y_PERCENT)
                    // 单条形态的尺寸位置
                    onLyricOverlayWidthPercent(SettingsDefaults.OVERLAY_WIDTH_PERCENT)
                    onLyricOverlayBoxHeightPercent(SettingsDefaults.OVERLAY_BOX_HEIGHT_PERCENT)
                    onLyricOverlayXPercent(SettingsDefaults.OVERLAY_X_PERCENT)
                    onLyricOverlayYPercent(SettingsDefaults.OVERLAY_Y_PERCENT)
                    // 字体
                    onLyricOverlayTextSp(SettingsDefaults.OVERLAY_TEXT_SP)
                    onLyricOverlayAlign(SettingsDefaults.OVERLAY_ALIGN)
                    onLyricOverlayTextColor(SettingsDefaults.OVERLAY_TEXT_COLOR)
                    onLyricOverlayCurrentColor(SettingsDefaults.OVERLAY_CURRENT_COLOR)
                    onLyricOverlayDimPercent(SettingsDefaults.OVERLAY_DIM_PERCENT)
                    onLyricOverlayStrokeWidthDp(SettingsDefaults.OVERLAY_STROKE_WIDTH_DP)
                    onLyricOverlayStrokeEnabled(SettingsDefaults.OVERLAY_STROKE_ENABLED)
                    onLyricOverlayStrokeColor(SettingsDefaults.OVERLAY_STROKE_COLOR)
                    onLyricOverlayLineSpacingDp(SettingsDefaults.OVERLAY_LINE_SPACING_DP)
                    // 标题
                    onLyricOverlayShowTitle(SettingsDefaults.OVERLAY_SHOW_TITLE)
                    onLyricOverlayTitleSp(SettingsDefaults.OVERLAY_TITLE_SP)
                    onLyricOverlayTitleMode(SettingsDefaults.OVERLAY_TITLE_MODE)
                    // 标题块的位置 / 对齐 / 颜色 / 描边（v1.2.54）
                    onLyricOverlayTitlePos(SettingsDefaults.OVERLAY_TITLE_POS)
                    onLyricOverlayTitleAlign(SettingsDefaults.OVERLAY_TITLE_ALIGN)
                    onLyricOverlayTitleColor(SettingsDefaults.OVERLAY_TITLE_COLOR)
                    onLyricOverlayTitleStrokeEnabled(SettingsDefaults.OVERLAY_TITLE_STROKE_ON)
                    onLyricOverlayTitleStrokeWidthDp(SettingsDefaults.OVERLAY_TITLE_STROKE_WIDTH_DP)
                    onLyricOverlayTitleStrokeColor(SettingsDefaults.OVERLAY_TITLE_STROKE_COLOR)
                    // 当前行 / 其他行（v1.2.54）
                    onLyricOverlayCurrentSp(SettingsDefaults.OVERLAY_CURRENT_SP)
                    onLyricOverlayContextSp(SettingsDefaults.OVERLAY_CONTEXT_SP)
                    onLyricOverlayContextColor(SettingsDefaults.OVERLAY_CONTEXT_COLOR)
                    // 背景
                    onLyricOverlayBgAlphaPercent(SettingsDefaults.OVERLAY_BG_ALPHA_PERCENT)
                    onLyricOverlayBgColor(SettingsDefaults.OVERLAY_BG_COLOR)
                    onLyricOverlayCornerRadiusDp(SettingsDefaults.OVERLAY_CORNER_RADIUS_DP)
                    onLyricOverlayBorderWidthDp(SettingsDefaults.OVERLAY_BORDER_WIDTH_DP)
                    onLyricOverlayBorderColor(SettingsDefaults.OVERLAY_BORDER_COLOR)
                    // 行为
                    onLyricOverlayPauseMode(SettingsDefaults.OVERLAY_PAUSE_MODE)
                    onLyricOverlayFadeMs(SettingsDefaults.OVERLAY_FADE_MS)
                    showResetAll = false
                }) { Text(stringResource(R.string.restore)) }
            },
            dismissButton = {
                TextButton(onClick = { showResetAll = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    // 「不显示悬浮窗的应用」弹窗（v1.1.29）：本机全部可启动应用 + 每行开关。
    // 逐个勾选时整体写回（引擎侧去重 + 剔空白项），名单与检测都即时生效。
    if (showHiddenApps) {
        OverlayHiddenAppsDialog(
            hiddenApps = style.lyricOverlayHiddenApps,
            onToggle = { pkg, checked ->
                val next = style.lyricOverlayHiddenApps.toMutableSet()
                if (checked) next.add(pkg) else next.remove(pkg)
                onLyricOverlayHiddenApps(next)
            },
            onClear = { onLyricOverlayHiddenApps(emptySet()) },
            onDismiss = { showHiddenApps = false },
        )
    }
}
