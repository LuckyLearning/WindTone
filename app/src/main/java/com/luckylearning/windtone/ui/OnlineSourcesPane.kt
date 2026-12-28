package com.luckylearning.windtone.ui
import com.luckylearning.windtone.ui.theme.LocalSmoothFlags


import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.online.BuiltInSearch
import com.luckylearning.windtone.data.online.script.LxLoadReport
import com.luckylearning.windtone.data.online.script.LxScript
import com.luckylearning.windtone.data.online.script.LxScriptSource
import com.luckylearning.windtone.data.online.script.LxSourceCatalog
import com.luckylearning.windtone.data.online.source.OnlineSourceRegistry
import com.luckylearning.windtone.ui.theme.Radius
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request

/** 超过这个长度的输入视为整份脚本文本，不再塞进输入框（脚本常 600KB，直接渲染会卡顿）。 */
private const val MAX_INLINE_CODE = 4000

/** 导入音源的结果：成功带音源名用于提示，失败带可直接显示给用户的原因。 */
internal sealed interface ImportOutcome {
    data class Success(val name: String) : ImportOutcome
    data class Failure(val message: String) : ImportOutcome
}

/**
 * 音源管理：导入 / 启停 / 排序 / 「某个平台用哪份音源脚本」。
 *
 * 术语（与界面一致）：
 *  - **平台**：酷我 / 酷狗 / QQ / 网易云 / 咪咕，歌单和歌曲的归属；
 *  - **音源**：用户从 JS 导入的脚本（如 fish_music、幻音音源），一个脚本可以同时给多个平台供链。
 *
 * 为什么要有「排序」和「平台音源」两套东西：
 *  - **排序**决定同一平台的默认顺序（自动模式下第一个能取到地址的音源胜出）；
 *  - **平台音源**是手动覆盖 —— 同一个平台装了两份音源、其中一份对某类歌（比如无损）
 *    更全时，用户可以在不改顺序的前提下只给这个平台换一份。
 * 两者叠加后的实际顺序由 `OnlineSourceRegistry.candidates` 给出，与本页展示一致。
 */
@Composable
internal fun SourceManagerPage(
    scripts: List<LxScript>,
    report: LxLoadReport,
    choices: List<PlatformChoice>,
    onChooseSource: (platform: String, ownerId: String?) -> Unit,
    onMove: (LxScript, Int) -> Unit,
    onImport: suspend (text: String, isUrl: Boolean) -> ImportOutcome,
    onImportCatalog: suspend (entry: LxSourceCatalog.Entry, preferredUrl: String?) -> ImportOutcome,
    onToggle: (LxScript) -> Unit,
    onDelete: (LxScript) -> Unit,
    onReload: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var pastedCode by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val clipboardEmptyMsg = stringResource(R.string.online_import_clipboard_empty)
    val networkErrMsg = stringResource(R.string.online_import_error_network)

    // 默认在线音源清单：拉取仓库清单 → 勾选条目 → 逐份导入本机
    var catalog by remember { mutableStateOf<LxSourceCatalog.Result?>(null) }
    var catalogLoading by remember { mutableStateOf(false) }
    var catalogError by remember { mutableStateOf<String?>(null) }
    var catalogNotice by remember { mutableStateOf<String?>(null) }
    var selectedCatalogIds by remember { mutableStateOf(emptySet<String>()) }
    var selectedUrlByEntry by remember { mutableStateOf(emptyMap<String, String>()) }
    var importingCatalogIds by remember { mutableStateOf(emptySet<String>()) }
    val importedHomeUrls = remember(scripts) {
        scripts.map { it.homepage }.filter { it.isNotBlank() }.toSet()
    }
    val catalogFailedMsg = stringResource(R.string.online_catalog_failed)

    fun fetchCatalog() {
        if (catalogLoading || importingCatalogIds.isNotEmpty()) return
        catalogLoading = true
        catalogError = null
        catalogNotice = null
        scope.launch {
            val result = LxSourceCatalog.fetchCatalog()
            catalog = result
            selectedCatalogIds = emptySet()
            selectedUrlByEntry = emptyMap()
            catalogError = if (result == null) catalogFailedMsg else null
            catalogLoading = false
        }
    }

    fun importCatalogEntries(entries: List<LxSourceCatalog.Entry>) {
        if (entries.isEmpty() || importingCatalogIds.isNotEmpty()) return
        val ids = entries.map { it.id }.toSet()
        catalogError = null
        catalogNotice = null
        importingCatalogIds = ids
        scope.launch {
            var ok = 0
            var fail = 0
            entries.forEach { entry ->
                val outcome = runCatching { onImportCatalog(entry, selectedUrlByEntry[entry.id]) }
                    .getOrDefault(ImportOutcome.Failure(""))
                when (outcome) {
                    is ImportOutcome.Success -> ok++
                    is ImportOutcome.Failure -> fail++
                }
            }
            importingCatalogIds = emptySet()
            selectedCatalogIds = selectedCatalogIds - ids
            catalogNotice = AppStrings.s(R.string.online_catalog_import_summary, ok, fail)
        }
    }

    val pasted = pastedCode
    val draft = pasted ?: text.trim()
    val isUrl = pasted == null && looksLikeUrl(text)

    fun clearDraft() {
        text = ""
        pastedCode = null
        error = null
    }

    fun pasteFromClipboard() {
        val clip = clipboard.getText()?.text?.trim().orEmpty()
        if (clip.isEmpty()) {
            error = clipboardEmptyMsg
            return
        }
        error = null
        if (clip.length > MAX_INLINE_CODE && !looksLikeUrl(clip)) {
            pastedCode = clip
            text = ""
        } else {
            pastedCode = null
            text = clip
        }
    }

    fun submit() {
        val input = pasted ?: text.trim()
        if (importing || input.isBlank()) return
        importing = true
        error = null
        scope.launch {
            val outcome = try {
                onImport(input, isUrl)
            } catch (t: Throwable) {
                ImportOutcome.Failure(t.message ?: networkErrMsg)
            }
            when (outcome) {
                is ImportOutcome.Success -> {
                    text = ""
                    pastedCode = null
                }
                is ImportOutcome.Failure -> error = outcome.message
            }
            importing = false
        }
    }

    val loadedByOwner = OnlineSourceRegistry.all.groupBy { it.ownerId }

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
                        stringResource(R.string.online_source_loaded, report.scripts, report.sources.size),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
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

        // 默认在线音源清单：从指定仓库获取，勾选后选择导入，脚本只落到本机
        LxSectionTitle(stringResource(R.string.online_catalog_title))
        LxCard(contentPadding = PaddingValues(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(
                            R.string.online_catalog_source,
                            LxSourceCatalog.REPO_URL.removePrefix("https://"),
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        stringResource(R.string.online_catalog_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                TextButton(
                    onClick = { fetchCatalog() },
                    enabled = !catalogLoading && importingCatalogIds.isEmpty(),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    if (catalogLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(R.string.online_catalog_fetching),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    } else {
                        Text(
                            if (catalog == null) stringResource(R.string.online_catalog_fetch)
                            else stringResource(R.string.online_catalog_refresh),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
            catalogError?.let { message ->
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        message,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            catalogNotice?.let { message ->
                Spacer(Modifier.height(6.dp))
                Text(
                    message,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            val result = catalog
            val navInstant = LocalSmoothFlags.current.navInstant
            AnimatedVisibility(
                visible = result != null,
                enter = if (navInstant) EnterTransition.None else fadeIn() + expandVertically(),
                exit = if (navInstant) ExitTransition.None else fadeOut() + shrinkVertically(),
            ) {
                if (result != null) {
                    val selectableIds = result.entries
                        .filter { it.homeUrl !in importedHomeUrls }
                        .map { it.id }
                        .toSet()
                    val allSelected = selectableIds.isNotEmpty() && selectedCatalogIds == selectableIds
                    Column(Modifier.fillMaxWidth()) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TextButton(
                                onClick = {
                                    selectedCatalogIds = if (allSelected) emptySet() else selectableIds
                                },
                                enabled = importingCatalogIds.isEmpty(),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    if (allSelected) stringResource(R.string.online_catalog_clear_selection)
                                    else stringResource(R.string.online_catalog_select_all),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                            Button(
                                onClick = {
                                    importCatalogEntries(result.entries.filter { it.id in selectedCatalogIds })
                                },
                                enabled = selectedCatalogIds.isNotEmpty() && importingCatalogIds.isEmpty(),
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(Radius.m),
                                contentPadding = PaddingValues(vertical = 8.dp),
                            ) {
                                Text(
                                    stringResource(
                                        R.string.online_catalog_import_selected,
                                        selectedCatalogIds.size,
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                        result.entries.forEach { entry ->
                            val imported = entry.homeUrl in importedHomeUrls
                            val busy = entry.id in importingCatalogIds
                            val editable = !imported && !busy && importingCatalogIds.isEmpty()
                            val mirrorUrl = entry.mirrorUrl
                            val currentUrl = selectedUrlByEntry[entry.id] ?: entry.preferredUrl
                            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = entry.id in selectedCatalogIds,
                                        onCheckedChange = { checked ->
                                            selectedCatalogIds = if (checked) {
                                                selectedCatalogIds + entry.id
                                            } else {
                                                selectedCatalogIds - entry.id
                                            }
                                        },
                                        enabled = editable,
                                    )
                                    Text(
                                        entry.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (imported) {
                                        Text(
                                            stringResource(R.string.online_catalog_imported),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    } else {
                                        TextButton(
                                            onClick = { importCatalogEntries(listOf(entry)) },
                                            enabled = !busy && importingCatalogIds.isEmpty(),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        ) {
                                            if (busy) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(14.dp),
                                                    strokeWidth = 2.dp,
                                                )
                                            } else {
                                                Text(
                                                    stringResource(R.string.online_catalog_import),
                                                    style = MaterialTheme.typography.labelSmall,
                                                )
                                            }
                                        }
                                    }
                                }
                                // README 中为该音源提供的在线地址；原始 / 加速可切换，下载失败自动回退
                                Row(
                                    Modifier.fillMaxWidth().padding(start = 44.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (mirrorUrl != null) {
                                        val links = listOf(
                                            stringResource(R.string.online_catalog_link_original) to entry.originalUrl,
                                            stringResource(R.string.online_catalog_link_mirror) to mirrorUrl,
                                        )
                                        links.forEach { (label, url) ->
                                            val chosen = currentUrl == url
                                            Box(
                                                Modifier
                                                    .clip(RoundedCornerShape(Radius.s))
                                                    .background(
                                                        if (chosen) MaterialTheme.colorScheme.primaryContainer
                                                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                                                    )
                                                    .clickable(enabled = editable) {
                                                        selectedUrlByEntry = selectedUrlByEntry + (entry.id to url)
                                                    }
                                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                                            ) {
                                                Text(
                                                    label,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (chosen) MaterialTheme.colorScheme.onPrimaryContainer
                                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        currentUrl.removePrefix("https://"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 导入音源：一个输入框自动识别链接 / 脚本文本，粘贴与导入分开，导入中锁定输入
        LxSectionTitle(stringResource(R.string.online_import_title))
        LxCard(contentPadding = PaddingValues(14.dp)) {
            Text(
                stringResource(R.string.online_import_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            if (pasted != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Radius.s))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(
                            R.string.online_import_pasted_code,
                            "${(pasted.length / 1024).coerceAtLeast(1)} KB",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(
                        enabled = !importing,
                        onClick = { clearDraft() },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(stringResource(R.string.online_import_clear), style = MaterialTheme.typography.labelSmall)
                    }
                }
            } else {
                OutlinedTextField(
                    value = text,
                    onValueChange = { value ->
                        if (!importing) {
                            error = null
                            if (value.length > MAX_INLINE_CODE && !looksLikeUrl(value)) {
                                // 整份脚本直接折叠成一条摘要，避免输入框逐帧排版几十万字符
                                pastedCode = value
                                text = ""
                            } else {
                                text = value
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(
                            stringResource(R.string.online_import_placeholder),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                        )
                    },
                    enabled = !importing,
                    minLines = if (isUrl) 1 else 2,
                    maxLines = if (isUrl) 1 else 5,
                    shape = RoundedCornerShape(Radius.m),
                    textStyle = MaterialTheme.typography.bodySmall,
                    trailingIcon = if (text.isNotEmpty() && !importing) {
                        {
                            IconButton(onClick = { clearDraft() }, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.online_import_clear),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    } else {
                        null
                    },
                )
            }
            error?.let { message ->
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        message,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    onClick = { pasteFromClipboard() },
                    enabled = !importing,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(stringResource(R.string.online_import_paste))
                }
                Button(
                    onClick = { submit() },
                    enabled = draft.isNotBlank() && !importing,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(Radius.m),
                    contentPadding = PaddingValues(vertical = 10.dp),
                ) {
                    if (importing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.online_import_busy))
                    } else {
                        Icon(
                            Icons.Filled.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        val actionRes = when {
                            draft.isBlank() -> R.string.online_import_action
                            isUrl -> R.string.online_import_action_url
                            else -> R.string.online_import_action_code
                        }
                        Text(stringResource(actionRes))
                    }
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
                    val failed = report.errors.any { it.startsWith("${script.name}:") }
                    val platforms = loadedByOwner[script.id]
                        .orEmpty()
                        .map { shortPlatformName(it.id) }
                        .distinct()
                    val statusText = when {
                        failed -> stringResource(R.string.online_source_load_failed)
                        script.enabled -> stringResource(R.string.online_source_enabled)
                        else -> stringResource(R.string.online_source_disabled)
                    }
                    val version = script.version.trim().takeIf { it.isNotEmpty() }
                        ?.let { if (it.startsWith("v", ignoreCase = true)) it else "v$it" }
                    val subtitle = listOfNotNull(
                        platforms.takeIf { it.isNotEmpty() }?.joinToString(" / "),
                        statusText,
                        version,
                    ).joinToString(" · ")
                    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(
                                Modifier
                                    .padding(top = 6.dp)
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            failed -> MaterialTheme.colorScheme.error
                                            script.enabled -> MaterialTheme.colorScheme.primary
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                        },
                                    ),
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    script.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (failed) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        // 操作单独占一行，名称与支持平台 / 版本 / 状态不再被按钮挤到截断。
                        // 顺序即优先级（自动模式下先试上面的）；只有停用的脚本也不影响顺序语义
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(
                                enabled = index > 0,
                                onClick = { onMove(script, -1) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text(stringResource(R.string.move_up), style = MaterialTheme.typography.labelSmall)
                            }
                            TextButton(
                                enabled = index < scripts.lastIndex,
                                onClick = { onMove(script, 1) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text(stringResource(R.string.move_down), style = MaterialTheme.typography.labelSmall)
                            }
                            TextButton(
                                onClick = { onToggle(script) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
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
 * 「某个平台用哪份音源」的一行。
 *
 * 只有一个候选时直接显示音源名（没有可选性，不再摆一个禁用下拉让人误以为能点）；
 * 多个候选时点开是「自动 / 各音源」，即跨平台用的音源切换入口。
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
        if (choice.options.size > 1) {
            Box {
                TextButton(
                    onClick = { expanded = true },
                ) { Text(selectedLabel) }
                AppMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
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
        } else {
            Text(
                choice.options.firstOrNull()?.second.orEmpty(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .widthIn(max = 170.dp)
                    .padding(end = 10.dp),
            )
        }
    }
}

/**
 * 详情页（歌单 / 榜单等）里就地切换当前平台音源的胶囊。
 *
 * 不弹整页：点开就是「自动 + 各音源」，选完立刻生效并回写当前音源名；
 * 选项为空（还没导入任何音源）时只显示「未导入音源」的静态胶囊。
 */
@Composable
internal fun InlineSourcePicker(
    options: List<Pair<String, String>>,
    selected: String?,
    onChoose: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    // 手选的脚本若已停用 / 删除（如刚在管理页操作完但还没重载），按注册表同样的口径回落到自动
    val active = selected?.takeIf { owner -> options.any { it.first == owner } }
    val effective = options.firstOrNull { it.first == active }?.second ?: options.firstOrNull()?.second
    val label = when {
        options.isEmpty() -> stringResource(R.string.online_source_none)
        active == null -> stringResource(R.string.online_source_auto_with, effective.orEmpty())
        else -> effective.orEmpty()
    }
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.online_sheet_source_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(8.dp))
        Box {
            Row(
                Modifier
                    .clip(RoundedCornerShape(Radius.pill))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(enabled = options.isNotEmpty()) { expanded = true }
                    .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (options.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 220.dp),
                )
                if (options.isNotEmpty()) {
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.online_sheet_source_switch),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            AppMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.online_source_auto)) },
                    trailingIcon = {
                        if (active == null) {
                            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    },
                    onClick = {
                        expanded = false
                        onChoose(null)
                    },
                )
                options.forEach { (ownerId, name) ->
                    DropdownMenuItem(
                        text = { Text(name) },
                        trailingIcon = {
                            if (active == ownerId) {
                                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                        },
                        onClick = {
                            expanded = false
                            onChoose(ownerId)
                        },
                    )
                }
            }
        }
    }
}

/** 音源管理里「某个平台用哪份音源」的一行 */
internal data class PlatformChoice(
    val platform: String,
    /** 平台显示名（酷我音乐 / QQ 音乐 …） */
    val title: String,
    /** 用户手选的 ownerId；null = 自动（按脚本顺序） */
    val selected: String?,
    /** ownerId → 音源名 */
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

/** 平台短名，用于音源行的「支持平台」摘要 */
internal fun shortPlatformName(id: String): String = when (id) {
    "kw" -> "酷我"
    "kg" -> "酷狗"
    "tx" -> "QQ"
    "wy" -> "网易云"
    "mg" -> "咪咕"
    "qs" -> "汽水"
    else -> platformTitle(id)
}

/** 输入是否为单个链接（没有换行和空白），用于自动切换导入方式 */
internal fun looksLikeUrl(raw: String): Boolean {
    val t = raw.trim()
    if (t.isEmpty() || t.any { it.isWhitespace() }) return false
    return t.startsWith("http://", ignoreCase = true) || t.startsWith("https://", ignoreCase = true)
}

internal suspend fun downloadScript(url: String): String? = withContext(Dispatchers.IO) {
    runCatching {
        val client = com.luckylearning.windtone.data.online.OnlineHttp.client(
            connectSeconds = 15, readSeconds = 20, callSeconds = 30,
        )
        client.newCall(Request.Builder().url(url).build()).execute().use {
            if (!it.isSuccessful) return@withContext null
            it.body?.string()
        }
    }.getOrNull()
}
