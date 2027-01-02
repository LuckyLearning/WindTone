@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.luckylearning.windtone.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.drawText
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.readUtf8Capped
import com.luckylearning.windtone.playback.AudioFx
import com.luckylearning.windtone.playback.EqPresets
import com.luckylearning.windtone.playback.EqTone
import com.luckylearning.windtone.playback.ReplayGainMode
import com.luckylearning.windtone.playback.ReverbPresets
import com.luckylearning.windtone.playback.SoundSchemes
import com.luckylearning.windtone.playback.StereoBalance
import com.luckylearning.windtone.playback.StereoBalanceFx
import com.luckylearning.windtone.playback.TrackVolume
import com.luckylearning.windtone.playback.UserEqPresets

/** 用户 EQ 预设导入文件的字符上限：预设 JSON 只有几 KB，超限基本是选错文件。 */
private const val MAX_EQ_IMPORT_CHARS = 1024 * 1024

// ================================================================ R1 快速听感

/**
 * R1「快速听感」（默认页）。
 *
 * 顺序严格按 Ardot：当前听感状态条（含 A/B）→「一键方案」2 列大卡（11 内置 + 自定义卡）
 * → 常用预设 4 芯片 → 下一步调音卡。预设全量分组与管理动作收进右上「我的预设 / 管理」
 * 独立弹层，不再与方案抢首屏。
 */
@Composable
internal fun EqQuickPage(
    state: AudioFx.EqState,
    actions: EqSheetActions,
    car: Boolean,
    onGoCurve: () -> Unit,
) {
    var managing by remember { mutableStateOf(false) }
    var savingCustom by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val carSuffix = stringResource(R.string.eq_scheme_car_suffix)
    val current = SoundSchemes.byId(state.schemeId)
    val user = state.userPresets.firstOrNull { it.id == state.presetId }
    val builtin = EqPresets.byId(state.presetId)
    val summaryName = user?.name ?: current?.name ?: builtin?.name ?: stringResource(R.string.eq_preset_custom)
    val summaryDesc = user?.let { stringResource(R.string.eq_user_preset_applied) }
        ?: current?.desc ?: builtin?.desc ?: stringResource(R.string.eq_user_preset_custom_hint)
    val summary = if (current != null && current.forCar) summaryName + carSuffix else summaryName
    val abDescription = stringResource(R.string.eq_ab_compare)
    val manageDescription = stringResource(R.string.eq_scheme_manage)
    val nextDescription = stringResource(R.string.eq_next_tune_hint)

    // 当前听感状态条：一句话说清现在是什么声音，右侧 A/B 按住即可对比原声
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(
                "$summary · $summaryDesc",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.eq_ab_short),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .heightIn(min = if (car) CAR_TOUCH_TARGET else 40.dp)
                    .padding(horizontal = 8.dp)
                    .holdToBypass(actions.onBypassed)
                    .semantics { contentDescription = abDescription },
            )
        }
    }

    Spacer(Modifier.height(14.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.eq_section_scheme),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.weight(1f))
        Text(
            stringResource(R.string.eq_scheme_manage),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .heightIn(min = if (car) CAR_TOUCH_TARGET else 36.dp)
                .clickable { managing = true }
                .semantics { contentDescription = manageDescription },
        )
    }

    // 2 列方案大卡：每卡带一句听感描述，选中态品牌红描边
    Spacer(Modifier.height(8.dp))
    val schemeItems = SoundSchemes.ALL.map { scheme ->
        val label = if (scheme.forCar) scheme.name + carSuffix else scheme.name
        EqSchemeItem(label, scheme.desc, state.schemeId == scheme.id) { actions.onScheme(scheme.id) }
    } + listOf(
        EqSchemeItem(
            title = stringResource(R.string.eq_scheme_custom_card),
            desc = stringResource(R.string.eq_scheme_custom_card_desc),
            selected = false,
            onClick = { savingCustom = true },
        ),
    )
    schemeItems.chunked(2).forEach { pair ->
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 8.dp),
        ) {
            pair.forEach { item ->
                Box(Modifier.weight(1f)) {
                    EqSchemeCard(item.title, item.desc, item.selected, car, item.onClick)
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }

    // 常用预设：只留 4 条最高频的芯片，全量分组在管理弹层
    Spacer(Modifier.height(4.dp))
    Text(
        stringResource(R.string.eq_quick_presets_label),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
    )
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(EqPresets.FLAT, EqPresets.BASS_BOOST, EqPresets.CLEAR, EqPresets.DYNAMIC).forEach { p ->
            FilterChip(
                selected = state.presetId == p.id,
                onClick = { actions.onPreset(p.id) },
                label = { Text(p.name, style = MaterialTheme.typography.labelSmall) },
            )
        }
    }

    // 下一步调音卡：告诉用户继续往哪走，点击直达 R2
    Spacer(Modifier.height(12.dp))
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onGoCurve)
            .semantics { contentDescription = nextDescription },
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                "$summary · $summaryDesc",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(R.string.eq_next_tune_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }

    if (savingCustom) {
        EqPresetNameDialog(
            initial = "",
            onDismiss = { savingCustom = false },
            onConfirm = { name ->
                if (actions.onSaveUserPreset(name)) {
                    savingCustom = false
                    postNotice(context.getString(R.string.eq_user_preset_applied))
                } else {
                    postNotice(context.getString(R.string.eq_user_preset_full))
                }
            },
        )
    }
    if (managing) {
        EqPresetManagerDialog(state = state, actions = actions, car = car, onDismiss = { managing = false })
    }
}

/** 方案 2 列大卡（156×62dp，车机 76dp 触控高度），选中态品牌红描边。 */
@Composable
private fun EqSchemeCard(
    title: String,
    desc: String,
    selected: Boolean,
    car: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (car) CAR_TOUCH_TARGET else 62.dp)
            .border(
                width = if (selected) 1.5.dp else 0.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = title },
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                desc,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** 独立「我的预设 / 管理」弹层：全量预设分组 + 保存 / 重命名 / 更新 / 删除 / 导入导出。 */
@Composable
private fun EqPresetManagerDialog(
    state: AudioFx.EqState,
    actions: EqSheetActions,
    car: Boolean,
    onDismiss: () -> Unit,
) {
    var tab by remember {
        mutableStateOf(
            when {
                UserEqPresets.isUserId(state.presetId) -> GroupTab.MINE
                EqPresets.byId(state.presetId)?.group == EqPresets.Group.GENRE -> GroupTab.GENRE
                else -> GroupTab.FEEL
            },
        )
    }
    var editor by remember { mutableStateOf<PresetEditor?>(null) }
    var libraryFull by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val json = AudioFx.exportUserPresetsJson()
        val ok = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
            } != null
        }.getOrDefault(false)
        postNotice(
            if (ok) {
                context.getString(R.string.eq_user_preset_export_ok, state.userPresets.size)
            } else {
                context.getString(R.string.eq_user_preset_export_fail)
            },
        )
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val raw = runCatching {
            context.contentResolver.openInputStream(uri)?.use {
                readUtf8Capped(it, MAX_EQ_IMPORT_CHARS)
            }
        }.getOrNull()
        if (raw == null) {
            postNotice(context.getString(R.string.eq_user_preset_import_read_fail))
            return@rememberLauncherForActivityResult
        }
        val parsed = UserEqPresets.fromExportJson(raw)
        if (parsed == null) {
            postNotice(context.getString(R.string.eq_user_preset_import_bad))
            return@rememberLauncherForActivityResult
        }
        editor = PresetEditor.ConfirmImport(raw = raw, count = parsed.size)
    }
    val user = state.userPresets.firstOrNull { it.id == state.presetId }
    val builtin = EqPresets.byId(state.presetId)

    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.eq_manage_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = tab == GroupTab.FEEL,
                        onClick = { tab = GroupTab.FEEL },
                        label = { Text(EqPresets.Group.FEEL.label) },
                    )
                    FilterChip(
                        selected = tab == GroupTab.GENRE,
                        onClick = { tab = GroupTab.GENRE },
                        label = { Text(EqPresets.Group.GENRE.label) },
                    )
                    FilterChip(
                        selected = tab == GroupTab.MINE,
                        onClick = { tab = GroupTab.MINE },
                        label = { Text(stringResource(R.string.eq_user_presets)) },
                    )
                }
                Text(
                    when (tab) {
                        GroupTab.FEEL -> EqPresets.Group.FEEL.hint
                        GroupTab.GENRE -> EqPresets.Group.GENRE.hint
                        GroupTab.MINE -> stringResource(R.string.eq_user_preset_hint)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) {
                    when (tab) {
                        GroupTab.FEEL -> EqPresets.group(EqPresets.Group.FEEL).forEach { p ->
                            FilterChip(
                                selected = state.presetId == p.id,
                                onClick = { actions.onPreset(p.id) },
                                label = { Text(p.name) },
                            )
                        }
                        GroupTab.GENRE -> EqPresets.group(EqPresets.Group.GENRE).forEach { p ->
                            FilterChip(
                                selected = state.presetId == p.id,
                                onClick = { actions.onPreset(p.id) },
                                label = { Text(p.name) },
                            )
                        }
                        GroupTab.MINE -> state.userPresets.forEach { p ->
                            FilterChip(
                                selected = state.presetId == p.id,
                                onClick = { actions.onUserPreset(p.id) },
                                label = { Text(p.name) },
                            )
                        }
                    }
                }
                if (tab == GroupTab.MINE && state.userPresets.isEmpty()) {
                    Text(
                        stringResource(R.string.eq_user_preset_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(
                            user?.name ?: builtin?.name ?: stringResource(R.string.eq_preset_custom),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Text(
                            when {
                                user != null -> stringResource(R.string.eq_user_preset_applied)
                                builtin != null -> builtin.desc
                                else -> stringResource(R.string.eq_user_preset_custom_hint)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
                if (libraryFull) {
                    Text(
                        stringResource(R.string.eq_user_preset_full),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Spacer(Modifier.height(6.dp))
                // 管理动作按两行排，最小触控高度 48dp（车机 76dp）
                val actionHeight = if (car) CAR_TOUCH_TARGET else 48.dp
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        onClick = {
                            if (state.userPresets.size >= eqUserPresetLimit()) {
                                libraryFull = true
                            } else {
                                libraryFull = false
                                editor = PresetEditor.Create
                            }
                        },
                        modifier = Modifier.heightIn(min = actionHeight),
                    ) { Text(stringResource(R.string.eq_scheme_save_custom)) }
                    if (user != null) {
                        TextButton(
                            onClick = { editor = PresetEditor.Rename(user.id, user.name) },
                            modifier = Modifier.heightIn(min = actionHeight),
                        ) { Text(stringResource(R.string.eq_user_preset_rename)) }
                        TextButton(
                            onClick = { AudioFx.updateUserPreset(user.id) },
                            modifier = Modifier.heightIn(min = actionHeight),
                        ) { Text(stringResource(R.string.eq_user_preset_update)) }
                        TextButton(
                            onClick = { editor = PresetEditor.ConfirmDelete(user.id, user.name) },
                            modifier = Modifier.heightIn(min = actionHeight),
                        ) { Text(stringResource(R.string.eq_user_preset_delete)) }
                    }
                    TextButton(
                        onClick = {
                            if (state.userPresets.isEmpty()) {
                                postNotice(context.getString(R.string.eq_user_preset_export_empty))
                            } else {
                                exportLauncher.launch("windtone-eq-presets.json")
                            }
                        },
                        modifier = Modifier.heightIn(min = actionHeight),
                    ) { Text(stringResource(R.string.eq_user_preset_export)) }
                    TextButton(
                        onClick = { importLauncher.launch(arrayOf("application/json", "text/*", "*/*")) },
                        modifier = Modifier.heightIn(min = actionHeight),
                    ) { Text(stringResource(R.string.eq_user_preset_import)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } },
    )

    when (val current = editor) {
        null -> Unit
        is PresetEditor.ConfirmImport -> AppDialog(
            onDismissRequest = { editor = null },
            title = { Text(stringResource(R.string.eq_user_preset_import_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.eq_user_preset_import_body,
                        current.count,
                        state.userPresets.size,
                        UserEqPresets.MAX_PRESETS,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val outcome = AudioFx.importUserPresetsFromJson(
                        current.raw,
                        UserEqPresets.ImportMode.MERGE,
                    )
                    editor = null
                    tab = GroupTab.MINE
                    val msg = if (outcome == null) {
                        context.getString(R.string.eq_user_preset_import_bad)
                    } else {
                        context.getString(
                            R.string.eq_user_preset_import_done,
                            outcome.added,
                            outcome.updated,
                            outcome.skipped,
                        )
                    }
                    postNotice(msg)
                }) { Text(stringResource(R.string.eq_user_preset_import_merge)) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        val outcome = AudioFx.importUserPresetsFromJson(
                            current.raw,
                            UserEqPresets.ImportMode.REPLACE,
                        )
                        editor = null
                        tab = GroupTab.MINE
                        val msg = if (outcome == null) {
                            context.getString(R.string.eq_user_preset_import_bad)
                        } else {
                            context.getString(
                                R.string.eq_user_preset_import_done_replace,
                                outcome.added,
                                outcome.skipped,
                            )
                        }
                        postNotice(msg)
                    }) { Text(stringResource(R.string.eq_user_preset_import_replace)) }
                    TextButton(onClick = { editor = null }) { Text(stringResource(R.string.cancel)) }
                }
            },
        )
        is PresetEditor.ConfirmDelete -> AppDialog(
            onDismissRequest = { editor = null },
            title = { Text(stringResource(R.string.eq_user_preset_delete)) },
            text = { Text(stringResource(R.string.eq_user_preset_delete_body, current.name)) },
            confirmButton = {
                TextButton(onClick = {
                    AudioFx.deleteUserPreset(current.id)
                    editor = null
                }) { Text(stringResource(R.string.eq_user_preset_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { editor = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
        is PresetEditor.Create, is PresetEditor.Rename -> EqPresetNameDialog(
            initial = if (current is PresetEditor.Rename) current.initial else "",
            onDismiss = { editor = null },
            onConfirm = { name ->
                val ok = when (current) {
                    is PresetEditor.Create -> actions.onSaveUserPreset(name)
                    is PresetEditor.Rename -> AudioFx.renameUserPreset(current.id, name)
                    else -> false
                }
                if (ok) {
                    tab = GroupTab.MINE
                    editor = null
                }
            },
        )
    }
}

private data class EqSchemeItem(
    val title: String,
    val desc: String,
    val selected: Boolean,
    val onClick: () -> Unit,
)

private enum class GroupTab { FEEL, GENRE, MINE }

private sealed class PresetEditor {
    data object Create : PresetEditor()
    data class Rename(val id: String, val initial: String) : PresetEditor()
    data class ConfirmDelete(val id: String, val name: String) : PresetEditor()
    data class ConfirmImport(val raw: String, val count: Int) : PresetEditor()
}

@Composable
private fun EqPresetNameDialog(
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initial) }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.eq_user_preset_name)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(UserEqPresets.MAX_NAME_LENGTH) },
                singleLine = true,
                label = { Text(stringResource(R.string.eq_user_preset_name)) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name) },
                enabled = UserEqPresets.sanitizeName(name) != null,
            ) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

// ================================================================ R2 频段曲线

/**
 * R2「频段曲线」（核心调音）。
 *
 * 76dp 折线预览与 10 行横向滑块合并成一张可拖竖条图，折点与数值实时联动；
 * 「已选频段 + 重置频段」、低音/高音快捷、「按住对比原声」全部贴近曲线，
 * 试听距离从旧版 3 屏缩到 0。
 */
@Composable
internal fun EqCurvePage(state: AudioFx.EqState, actions: EqSheetActions, car: Boolean) {
    val bands = state.bandLevels.size
    var selected by remember(bands) { mutableIntStateOf(0) }
    val safeSelected = selected.coerceIn(0, maxOf(0, bands - 1))
    val selectedFreq = state.centerFreqs.getOrElse(safeSelected) { "" }
    val selectedLevel = state.bandLevels.getOrElse(safeSelected) { 0 }
    val resetDescription = stringResource(R.string.eq_reset_bands)

    // 深色可拖频段曲线画布（与 Ardot R2 深色 296dp 卡一致）
    Surface(
        color = Color(0xFF1C1C1E),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().height(296.dp),
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (bands > 0) {
                EqDraggableCurveCanvas(
                    levels = state.bandLevels,
                    minMb = state.bandMinMb,
                    maxMb = state.bandMaxMb,
                    centerFreqs = state.centerFreqs,
                    selected = safeSelected,
                    onSelect = { selected = it },
                    onLevel = { band, levelMb -> actions.onBand(band, levelMb) },
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
            }
            Text(
                stringResource(R.string.eq_bands_canvas_hint),
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = Color(0xFF98989F),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    Spacer(Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.eq_band_selected, selectedFreq, formatGainDb(selectedLevel)),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        Text(
            stringResource(R.string.eq_reset_bands),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .heightIn(min = if (car) CAR_TOUCH_TARGET else 40.dp)
                .clickable(enabled = state.bandLevels.any { it != 0 }) {
                    state.bandLevels.indices.forEach { actions.onBand(it, 0) }
                }
                .semantics { contentDescription = resetDescription },
        )
    }

    Spacer(Modifier.height(8.dp))
    EqTonePads(state, actions, car)
    Spacer(Modifier.height(10.dp))
    if (state.enabled) EqAbCompareButton(actions.onBypassed, car)
    Spacer(Modifier.height(6.dp))
    Text(
        stringResource(R.string.eq_bands_hint),
        style = MaterialTheme.typography.labelSmall,
        fontSize = 10.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * 可拖竖条曲线画布：零点虚线 + 10 段竖条 + 折线 + 频率刻度。
 *
 * 量程取设备实际 [minMb]..[maxMb]（[EqPresets.previewHeights] 同一口径），
 * 拖动按 ±100 mB（±0.1 dB）步进，选中频段以白色大折点高亮。
 */
@Composable
private fun EqDraggableCurveCanvas(
    levels: IntArray,
    minMb: Int,
    maxMb: Int,
    centerFreqs: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onLevel: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = MaterialTheme.colorScheme.primary
    val muted = Color(0xFF98989F)
    val lineColor = Color.White
    val textMeasurer = rememberTextMeasurer()
    val currentLevels by rememberUpdatedState(levels)
    val currentSelect by rememberUpdatedState(onSelect)
    val currentLevel by rememberUpdatedState(onLevel)
    val currentMin by rememberUpdatedState(minMb)
    val currentMax by rememberUpdatedState(maxMb)

    Box(
        modifier = modifier
            .background(Color(0xFF1C1C1E))
            .semantics { testTag = "eq-curve-canvas" }
            .pointerInput(levels.size) {
                val labelWidth = 24.dp.toPx()
                val rightPad = 8.dp.toPx()
                val bottomPad = 22.dp.toPx()
                val stepMb = 100 // ±0.1 dB 步进
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitPointerEvent().changes.firstOrNull { it.changedToDown() }
                        if (down == null) continue
                        fun apply(x: Float, y: Float) {
                            val arr = currentLevels
                            if (arr.isEmpty()) return
                            val span = (size.width - labelWidth - rightPad).coerceAtLeast(1f)
                            val slot = span / arr.size
                            val band = ((x - labelWidth) / slot).toInt().coerceIn(0, arr.size - 1)
                            currentSelect(band)
                            val zeroY = eqCurveZeroY(size.height.toFloat())
                            val halfRange = eqCurveHalfRange(size.height.toFloat(), bottomPad)
                            val maxAbs = maxOf(kotlin.math.abs(currentMin), kotlin.math.abs(currentMax), 1)
                            val raw = ((zeroY - y) / halfRange) * maxAbs
                            val snapped = ((raw / stepMb).toInt() * stepMb)
                                .coerceIn(currentMin, currentMax)
                            if (snapped != arr[band]) currentLevel(band, snapped)
                        }
                        down.consume()
                        apply(down.position.x, down.position.y)
                        while (true) {
                            val next = awaitPointerEvent()
                            val move = next.changes.firstOrNull { it.pressed }
                            if (move != null) {
                                // 消费掉垂直拖动，避免外层滚动区跟着滚
                                move.consume()
                                apply(move.position.x, move.position.y)
                            }
                            if (next.changes.any { it.changedToUp() } || next.changes.all { !it.pressed }) break
                        }
                    }
                }
            },
    ) {
        // 必须 fillMaxSize：否则 Canvas 高度为 0，所有竖条/折线压在顶部，且与 Box 的触摸坐标错位
        Canvas(Modifier.fillMaxSize().semantics { testTag = "eq-curve-draw" }) {
            val arr = currentLevels
            if (arr.isEmpty()) return@Canvas
            val labelWidth = 24.dp.toPx()
            val rightPad = 8.dp.toPx()
            val bottomPad = 22.dp.toPx()
            val plotWidth = (size.width - labelWidth - rightPad).coerceAtLeast(1f)
            val slot = plotWidth / arr.size
            val zeroY = eqCurveZeroY(size.height)
            val halfRange = eqCurveHalfRange(size.height, bottomPad)
            val maxAbs = maxOf(kotlin.math.abs(currentMin), kotlin.math.abs(currentMax), 1)

            // 左侧刻度与虚线/折点共用同一坐标系，避免硬编码 dp 偏移造成错位
            val tickStyle = TextStyle(fontSize = 9.sp, color = muted)
            val tickHalfHeight = 5.dp.toPx()
            fun tick(text: String, y: Float) {
                drawText(textMeasurer, text, topLeft = Offset(2.dp.toPx(), y - tickHalfHeight), style = tickStyle)
            }
            tick(formatGainDb(currentMax), zeroY - (currentMax.toFloat() / maxAbs) * halfRange)
            tick("0", zeroY)
            tick(formatGainDb(currentMin), zeroY - (currentMin.toFloat() / maxAbs) * halfRange)

            // 零点虚线
            drawLine(
                color = Color(0xFF48484A),
                start = Offset(labelWidth, zeroY),
                end = Offset(size.width - rightPad, zeroY),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
            )

            val points = arr.mapIndexed { i, level ->
                val x = labelWidth + (i + 0.5f) * slot
                val y = zeroY - (level.toFloat() / maxAbs) * halfRange
                Offset(x, y)
            }
            val barWidth = 16.dp.toPx().coerceAtMost(slot * 0.7f)

            // 10 段竖条：正值品牌红，负值灰；选中段不透明度更高
            points.forEachIndexed { i, p ->
                val alpha = if (i == selected) 1f else 0.72f
                drawLine(
                    color = if (arr[i] >= 0) accent.copy(alpha = alpha) else muted.copy(alpha = alpha),
                    start = Offset(p.x, zeroY),
                    end = Offset(p.x, p.y),
                    strokeWidth = barWidth,
                    cap = StrokeCap.Round,
                )
            }
            // 白色折线与折点
            for (i in 0 until points.size - 1) {
                drawLine(
                    color = lineColor,
                    start = points[i],
                    end = points[i + 1],
                    strokeWidth = 1.8.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            points.forEachIndexed { i, p ->
                val r = if (i == selected) 6.dp.toPx() else 3.5.dp.toPx()
                drawCircle(color = lineColor, radius = r, center = p)
                if (i == selected) {
                    drawCircle(
                        color = accent,
                        radius = r * 0.45f,
                        center = p,
                    )
                }
            }
            // 频率标签基线
            drawLine(
                color = Color(0xFF3A3A3C),
                start = Offset(labelWidth, size.height - bottomPad + 2.dp.toPx()),
                end = Offset(size.width - rightPad, size.height - bottomPad + 2.dp.toPx()),
                strokeWidth = 0.5.dp.toPx(),
            )
        }
        // 底部频率标签（与 Canvas 等分槽位对齐：start=24dp / end=8dp）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 8.dp, bottom = 2.dp)
                .align(Alignment.BottomCenter),
        ) {
            currentLevels.indices.forEach { i ->
                Text(
                    centerFreqs.getOrElse(i) { "" },
                    fontSize = 9.sp,
                    color = if (i == selected) Color.White else muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** 低音 / 高音快捷：2 列卡片，步进按钮 40dp（车机 76dp），与频段曲线同一条数据。 */
@Composable
private fun EqTonePads(state: AudioFx.EqState, actions: EqSheetActions, car: Boolean) {
    val treble = EqTone.readTrebleMb(state.bandLevels, state.bandCenterHz)
    val down = stringResource(R.string.eq_tone_down)
    val up = stringResource(R.string.eq_tone_up)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        EqTonePad(
            title = stringResource(R.string.eq_tone_bass),
            valueText = if (state.bassStrength > 0) {
                stringResource(R.string.eq_percent, state.bassStrength / 10)
            } else {
                stringResource(R.string.eq_off)
            },
            downDescription = down,
            upDescription = up,
            car = car,
            onDown = { actions.onBass(EqTone.stepBass(state.bassStrength, -EqTone.BASS_STEP, state.bassMax)) },
            onUp = { actions.onBass(EqTone.stepBass(state.bassStrength, EqTone.BASS_STEP, state.bassMax)) },
            modifier = Modifier.weight(1f),
        )
        EqTonePad(
            title = stringResource(R.string.eq_tone_treble),
            valueText = formatGainDb(treble),
            downDescription = down,
            upDescription = up,
            car = car,
            onDown = {
                actions.onTreble(
                    EqTone.stepTreble(treble, -EqTone.TREBLE_STEP_MB, state.bandMinMb, state.bandMaxMb),
                )
            },
            onUp = {
                actions.onTreble(
                    EqTone.stepTreble(treble, EqTone.TREBLE_STEP_MB, state.bandMinMb, state.bandMaxMb),
                )
            },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun EqTonePad(
    title: String,
    valueText: String,
    downDescription: String,
    upDescription: String,
    car: Boolean,
    onDown: () -> Unit,
    onUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.heightIn(min = if (car) 96.dp else 86.dp),
    ) {
        Column(Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(valueText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val h = if (car) CAR_TOUCH_TARGET else 40.dp
                FilledTonalButton(
                    onClick = onDown,
                    modifier = Modifier.weight(1f).height(h).semantics { contentDescription = "$title $downDescription" },
                ) { Text("−", fontSize = 22.sp) }
                FilledTonalButton(
                    onClick = onUp,
                    modifier = Modifier.weight(1f).height(h).semantics { contentDescription = "$title $upDescription" },
                ) { Text("+", fontSize = 22.sp) }
            }
        }
    }
}

/** 按住期间全部效果器旁路，松手恢复；离开组合必兜一次恢复（不变量）。 */
@Composable
internal fun EqAbCompareButton(onBypassed: (Boolean) -> Unit, car: Boolean) {
    var pressed by remember { mutableStateOf(false) }
    val abDescription = stringResource(R.string.eq_ab_compare)
    Surface(
        color = Color(0xFF1D1D1F),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (car) CAR_TOUCH_TARGET else 52.dp)
            .holdToBypass { value ->
                pressed = value
                onBypassed(value)
            }
            .semantics {
                contentDescription = abDescription
                testTag = "eq-ab-compare"
            },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp),
        ) {
            Text(
                stringResource(if (pressed) R.string.eq_ab_bypassed else R.string.eq_ab_compare),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                modifier = Modifier.weight(1f),
            )
            Text(
                stringResource(R.string.eq_ab_release_hint),
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF98989F),
            )
        }
    }
}

/**
 * 按住手势 → 旁路；松手 / 手势取消 / 离开组合一律恢复。
 *
 * 这是 [AudioFx.setBypassed] 的唯一 UI 守门人：旧版用 `Button` 的 `collectIsPressedAsState`，
 * 若按住期间按钮被移除（关闭总开关、切 Tab、收起弹层），`LaunchedEffect` 被取消而松手事件
 * 永不到来，效果器会永久停在旁路。这里把恢复写进 `DisposableEffect`，覆盖全部离场路径。
 */
@Composable
private fun Modifier.holdToBypass(onBypassed: (Boolean) -> Unit): Modifier {
    val current by rememberUpdatedState(onBypassed)
    var pressed by remember { mutableStateOf(false) }
    LaunchedEffect(pressed) { current(pressed) }
    DisposableEffect(Unit) { onDispose { current(false) } }
    return this.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val down = awaitPointerEvent().changes.firstOrNull { it.changedToDown() }
                if (down == null) continue
                // 按住对比期间消费手势，避免触发外层滚动
                down.consume()
                pressed = true
                while (true) {
                    val next = awaitPointerEvent()
                    next.changes.filter { it.pressed }.forEach { it.consume() }
                    if (next.changes.any { it.changedToUp() } || next.changes.all { !it.pressed }) break
                }
                pressed = false
            }
        }
    }
}

// ================================================================ R3 细节过渡

/** R3「细节过渡」：增强三项 + 混响分段 + 播放过渡 + 设备可用性信息卡。 */
@Composable
internal fun EqDetailsPage(
    state: AudioFx.EqState,
    trackVolume: TrackVolume.State,
    balance: StereoBalanceFx.State,
    actions: EqSheetActions,
    car: Boolean,
) {
    val reverbPreset = ReverbPresets.byId(state.reverbId) ?: ReverbPresets.OFF
    val offLabel = stringResource(R.string.eq_off)

    Spacer(Modifier.height(2.dp))
    Text(stringResource(R.string.eq_section_enhance), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(6.dp))
    // 增强三项收进同一张卡，去掉旧版每项各自的说明卡与额外标题
    EqCardSurface {
        EqSliderRow(
            title = stringResource(R.string.eq_bass_boost),
            valueText = if (state.bassStrength > 0) stringResource(R.string.eq_percent, state.bassStrength / 10) else offLabel,
            value = state.bassStrength.toFloat(),
            range = 0f..state.bassMax.toFloat(),
            onValueChange = { actions.onBass(it.toInt()) },
            car = car,
        )
        EqSliderRow(
            title = stringResource(R.string.eq_virtualizer),
            valueText = if (state.virtualStrength > 0) stringResource(R.string.eq_percent, state.virtualStrength / 10) else offLabel,
            value = state.virtualStrength.toFloat(),
            range = 0f..1000f,
            onValueChange = { actions.onVirtual(it.toInt()) },
            car = car,
        )
        EqSliderRow(
            title = stringResource(R.string.eq_loudness_enhance),
            valueText = if (state.loudnessGain > 0) stringResource(R.string.eq_loudness_mb, state.loudnessGain) else offLabel,
            value = state.loudnessGain.toFloat(),
            range = 0f..state.loudnessMax.toFloat(),
            onValueChange = { actions.onLoudness(it.toInt()) },
            hint = stringResource(R.string.eq_loudness_hint),
            car = car,
        )
    }

    Spacer(Modifier.height(8.dp))
    // 混响分段：档位由平台效果器给死，用一排芯片而不是滑块
    EqCardSurface {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.eq_reverb), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(reverbPreset.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!state.reverbAvailable) {
            Text(
                stringResource(R.string.eq_reverb_unavailable),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            ) {
                ReverbPresets.ALL.forEach { p ->
                    FilterChip(
                        selected = reverbPreset == p,
                        onClick = { actions.onReverb(p.id) },
                        label = { Text(p.name, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }
            Text(
                reverbPreset.desc,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }

    Spacer(Modifier.height(14.dp))
    Text(stringResource(R.string.eq_section_transition), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(6.dp))
    EqPlaybackTransitionCard(trackVolume, balance, actions, car = car)

    Spacer(Modifier.height(8.dp))
    EqInfoCard(
        title = stringResource(R.string.eq_still_available_title),
        body = stringResource(R.string.eq_available_info),
    )
}

/** 统一卡片容器（surfaceVariant / 14dp 圆角 / 12dp 内边距）。 */
@Composable
private fun EqCardSurface(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), content = content)
    }
}

/** 播放过渡：淡入淡出 / 音量平衡 / 声道平衡；不依赖效果器可用性，供 R3 与不可用态共用。 */
@Composable
internal fun EqPlaybackTransitionCard(
    tv: TrackVolume.State,
    balance: StereoBalanceFx.State,
    actions: EqSheetActions,
    car: Boolean,
) {
    EqCardSurface {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.eq_fade_title), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.eq_fade_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = tv.fadeEnabled, onCheckedChange = actions.onFadeEnabled)
        }
        if (tv.fadeEnabled) {
            EqSliderRow(
                title = stringResource(R.string.eq_fade_duration),
                valueText = stringResource(R.string.eq_fade_seconds, "%.1f".format(tv.fadeDurationMs / 1000f)),
                value = tv.fadeDurationMs.toFloat(),
                range = 500f..6000f,
                onValueChange = { actions.onFadeDuration(it.toInt()) },
                car = car,
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.eq_volume_balance_title), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.eq_volume_balance_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = tv.loudnessBalance, onCheckedChange = actions.onLoudnessBalance)
        }
        if (tv.loudnessBalance) {
            Text(stringResource(R.string.eq_replaygain_mode_label), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
            Text(stringResource(R.string.eq_replaygain_mode_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                FilterChip(
                    selected = tv.replayGainMode == ReplayGainMode.TRACK,
                    onClick = { actions.onReplayGainMode(ReplayGainMode.TRACK) },
                    label = { Text(stringResource(R.string.eq_replaygain_mode_track)) },
                )
                FilterChip(
                    selected = tv.replayGainMode == ReplayGainMode.ALBUM,
                    onClick = { actions.onReplayGainMode(ReplayGainMode.ALBUM) },
                    label = { Text(stringResource(R.string.eq_replaygain_mode_album)) },
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        EqSliderRow(
            title = stringResource(R.string.eq_stereo_balance_title),
            valueText = StereoBalance.valueText(balance.balance),
            value = balance.balance.toFloat(),
            range = StereoBalance.MIN.toFloat()..StereoBalance.MAX.toFloat(),
            onValueChange = { actions.onStereoBalance(it.toInt()) },
            hint = stringResource(R.string.eq_stereo_balance_hint),
            car = car,
        )
    }
}

@Composable
private fun EqSliderRow(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    hint: String? = null,
    car: Boolean = false,
) {
    Column(Modifier.padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.heightIn(min = if (car) 48.dp else 32.dp),
        )
        hint?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 曲线零点与半量程：绘制与触摸共用，且给底部频率标签留出净空。 */
private fun eqCurveZeroY(height: Float): Float = height * 0.50f
private fun eqCurveHalfRange(height: Float, bottomPad: Float): Float =
    (height - bottomPad).coerceAtLeast(1f) * 0.42f

/** 增益 mB → 带符号 dB（`0.0` / `+2.4` / `-3.0`），与效果图 ⑲ 的数值口径一致。 */
private fun formatGainDb(levelMb: Int): String =
    if (levelMb == 0) "0.0" else "%+.1f".format(levelMb / 100.0)
