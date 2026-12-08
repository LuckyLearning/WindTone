package com.luckylearning.windtone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.ui.theme.Radius
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.online.BuiltInSearch
import com.luckylearning.windtone.data.online.source.OnlineSourceRegistry
import com.luckylearning.windtone.data.online.script.LxLoadReport
import com.luckylearning.windtone.data.online.script.LxScript
import com.luckylearning.windtone.data.online.script.LxScriptSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * 音源管理：导入 / 启停 / 排序 / 「某平台用哪份脚本」。
 *
 * 为什么要有「排序」和「平台选择」两套东西：
 *  - **排序**决定默认顺序（自动模式下第一个能取到地址的脚本胜出）；
 *  - **平台选择**是洛雪里「音源」那个下拉的手动覆盖 —— 同一个平台装了两份脚本、
 *    其中一份对某类歌（比如无损）更全时，用户可以在不改顺序的前提下只给这个平台换人。
 * 两者叠加后的实际顺序由 `OnlineSourceRegistry.candidates` 给出，与本页展示一致。
 */
@Composable
internal fun SourceManagerPage(
    scripts: List<LxScript>,
    report: LxLoadReport,
    choices: List<PlatformChoice>,
    onChooseSource: (platform: String, ownerId: String?) -> Unit,
    onMove: (LxScript, Int) -> Unit,
    onImport: (String, Boolean) -> Unit,
    onToggle: (LxScript) -> Unit,
    onDelete: (LxScript) -> Unit,
    onReload: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 概览：加载结果 + 隐私说明 + 重新加载
        LxCard(contentPadding = PaddingValues(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.online_source_loaded, report.sources.size),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.online_source_privacy),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = onReload,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(stringResource(R.string.online_reload))
                }
            }
            if (report.errors.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.online_source_errors, report.errors.joinToString("; ")),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        // 导入：输入框与两个入口合在一张卡里
        LxCard(contentPadding = PaddingValues(14.dp)) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(stringResource(R.string.online_source_url_hint)) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                shape = RoundedCornerShape(Radius.m),
            )
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = { onImport(text, true) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(stringResource(R.string.online_import_url))
                }
                TextButton(
                    onClick = { onImport(text, false) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(stringResource(R.string.online_import_code))
                }
            }
        }

        if (choices.isNotEmpty()) {
            LxSectionTitle(stringResource(R.string.online_source_pick_title))
            LxCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    stringResource(R.string.online_source_pick_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                choices.forEach { choice ->
                    PlatformSourceRow(choice = choice, onChoose = onChooseSource)
                }
            }
        }

        LxSectionTitle(
            stringResource(R.string.online_scripts_title),
            count = scripts.size,
        )
        if (scripts.isEmpty()) {
            LxCard(contentPadding = PaddingValues(14.dp)) {
                Text(
                    stringResource(R.string.online_no_script_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LxCard(contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                scripts.forEachIndexed { index, script ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (script.enabled) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                                ),
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                script.name,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                if (script.enabled) stringResource(R.string.online_source_enabled)
                                else stringResource(R.string.online_source_disabled),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        // 顺序即优先级（自动模式下先试上面的）；只有停用的脚本也不影响顺序语义
                        TextButton(
                            enabled = index > 0,
                            onClick = { onMove(script, -1) },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        ) {
                            Text(stringResource(R.string.move_up), style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(
                            enabled = index < scripts.lastIndex,
                            onClick = { onMove(script, 1) },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        ) {
                            Text(stringResource(R.string.move_down), style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(
                            onClick = { onToggle(script) },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        ) {
                            Text(
                                if (script.enabled) stringResource(R.string.off)
                                else stringResource(R.string.on),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        IconButton(onClick = { onDelete(script) }, modifier = Modifier.size(38.dp)) {
                            Icon(
                                Icons.Filled.Delete,
                                stringResource(R.string.delete),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    if (index != scripts.lastIndex) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp)
                                .height(1.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 「某个平台用哪份脚本」的一行。
 *
 * 只有一个候选时不摆下拉（选择没有意义，摆出来反而让人以为还有别的）；
 * 多个候选时点开是「自动 / 各脚本」，与洛雪的音源下拉同义。
 */
@Composable
internal fun PlatformSourceRow(
    choice: PlatformChoice,
    onChoose: (platform: String, ownerId: String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = choice.options.firstOrNull { it.first == choice.selected }?.second
        ?: stringResource(R.string.online_source_auto)
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(choice.title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Box {
            TextButton(
                enabled = choice.options.size > 1,
                onClick = { expanded = true },
            ) { Text(selectedLabel) }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.online_source_auto)) },
                    onClick = {
                        expanded = false
                        onChoose(choice.platform, null)
                    },
                )
                choice.options.forEach { (ownerId, label) ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        onClick = {
                            expanded = false
                            onChoose(choice.platform, ownerId)
                        },
                    )
                }
            }
        }
    }
}

/** 音源管理里「某个平台用哪份脚本」的一行 */
internal data class PlatformChoice(
    val platform: String,
    /** 平台显示名（酷我音乐 / QQ 音乐 …） */
    val title: String,
    /** 用户手选的 ownerId；null = 自动（按脚本顺序） */
    val selected: String?,
    /** ownerId → 脚本名 */
    val options: List<Pair<String, String>>,
)

/**
 * 从注册表现算一份候选表。
 *
 * 不缓存：音源管理是低频弹窗，而注册表在导入 / 停用 / 删除 / 重排后都会整体重建，
 * 缓存反而要多写一套失效逻辑。列表最多几条，算一次是零成本。
 */
internal fun platformChoices(): List<PlatformChoice> =
    OnlineSourceRegistry.platformIds.map { pid ->
        PlatformChoice(
            platform = pid,
            title = platformTitle(pid),
            selected = OnlineSourceRegistry.preferredFor(pid),
            options = OnlineSourceRegistry.sourcesFor(pid).map { it.ownerId to it.providerLabel },
        )
    }

/** 平台名：内置搜索认识的四家用它的表，其余（wy / xm）用脚本源的中文名 */
internal fun platformTitle(id: String): String =
    BuiltInSearch.SOURCE_NAMES[id] ?: LxScriptSource.DISPLAY_NAMES[id] ?: id

internal suspend fun downloadScript(url: String): String? = withContext(Dispatchers.IO) {
    runCatching {
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
        client.newCall(Request.Builder().url(url).build()).execute().use {
            if (!it.isSuccessful) return@withContext null
            it.body?.string()
        }
    }.getOrNull()
}
