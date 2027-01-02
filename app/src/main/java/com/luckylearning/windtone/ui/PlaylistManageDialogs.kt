package com.luckylearning.windtone.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.R
import com.luckylearning.windtone.data.PlaylistBackup
import com.luckylearning.windtone.data.readUtf8Capped
import com.luckylearning.windtone.data.model.Song
import com.luckylearning.windtone.state.PlaylistInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun PlaylistMetaDialog(
    info: PlaylistInfo,
    onDismiss: () -> Unit,
    onSave: (description: String, tags: String, folder: String) -> Unit,
) {
    var description by remember(info.id) { mutableStateOf(info.description) }
    var tags by remember(info.id) { mutableStateOf(info.tags.joinToString(", ")) }
    var folder by remember(info.id) { mutableStateOf(info.folder) }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pl_meta_edit)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.pl_meta_desc)) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = tags,
                    onValueChange = { tags = it },
                    label = { Text(stringResource(R.string.pl_meta_tags)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = folder,
                    onValueChange = { folder = it },
                    label = { Text(stringResource(R.string.pl_meta_folder)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(description, tags, folder)
                onDismiss()
            }) { Text(stringResource(R.string.pl_meta_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
internal fun PlaylistCoverDialog(
    info: PlaylistInfo,
    songs: List<Song>,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val imageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        loading = true
        failed = false
        scope.launch {
            val path = withContext(Dispatchers.IO) {
                runCatching { PlaylistBackup.copyCoverUri(context, uri) }.getOrNull()
            }
            loading = false
            if (path != null) {
                onPick(path)
                onDismiss()
            } else {
                failed = true
            }
        }
    }
    AppDialog(
        onDismissRequest = { if (!loading) onDismiss() },
        title = { Text(stringResource(R.string.pl_cover_title)) },
        text = {
            Column {
                TextButton(
                    onClick = { imageLauncher.launch(arrayOf("image/*")) },
                    enabled = !loading,
                ) { Text(stringResource(R.string.pl_cover_from_file)) }
                TextButton(
                    onClick = {
                        onPick("")
                        onDismiss()
                    },
                    enabled = !loading,
                ) { Text(stringResource(R.string.pl_cover_clear)) }
                if (failed) {
                    Text(
                        stringResource(R.string.pl_cover_copy_failed),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.pl_cover_from_track_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (songs.isEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.pl_empty_user_title),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(
                        Modifier
                            .heightIn(max = 280.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        songs.forEach { song ->
                            TextButton(
                                onClick = {
                                    onPick("track:${song.stableKey}")
                                    onDismiss()
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    listOf(song.title, song.artist.orEmpty())
                                        .filter { it.isNotBlank() }
                                        .joinToString(" · "),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
internal fun PlaylistCopyDialog(
    info: PlaylistInfo,
    onDismiss: () -> Unit,
    onCopy: (String) -> Unit,
) {
    var name by remember(info.id) {
        mutableStateOf(AppStrings.s(R.string.pl_copy_default, info.name))
    }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pl_copy_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (name.isNotBlank()) onCopy(name.trim())
                    onDismiss()
                },
                enabled = name.isNotBlank(),
            ) { Text(stringResource(R.string.create)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
internal fun PlaylistMergeDialog(
    sourceId: Long,
    targets: List<PlaylistInfo>,
    onDismiss: () -> Unit,
    onMerge: (PlaylistInfo) -> Unit,
) {
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pl_merge_title)) },
        text = {
            if (targets.isEmpty()) {
                Text(stringResource(R.string.pl_merge_no_target))
            } else {
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(targets.filter { it.id != sourceId && !it.virtual }, key = { it.id }) { target ->
                        TextButton(
                            onClick = {
                                onMerge(target)
                                onDismiss()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                listOf(
                                    target.name,
                                    AppStrings.s(R.string.lib_song_count_simple, target.songCount),
                                ).joinToString(" · "),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
internal fun PlaylistImportDialog(
    onDismiss: () -> Unit,
    onImport: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        loading = true
        error = null
        scope.launch {
            val content = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use {
                        readUtf8Capped(it, PlaylistBackup.MAX_IMPORT_JSON_CHARS)
                    }
                }.getOrNull()
            }
            loading = false
            if (content.isNullOrBlank()) {
                // 读失败或超过上限：明确提示，不要把「没反应」留给用户猜
                error = context.getString(R.string.pl_import_read_failed)
            } else {
                text = content
            }
        }
    }
    AppDialog(
        onDismissRequest = { if (!loading) onDismiss() },
        title = { Text(stringResource(R.string.pl_import)) },
        text = {
            Column {
                TextButton(
                    onClick = { fileLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                    enabled = !loading,
                ) { Text(stringResource(R.string.pl_import_pick_file)) }
                error?.let { msg ->
                    Text(
                        text = msg,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text(stringResource(R.string.pl_import_path_hint)) },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onImport(text)
                    onDismiss()
                },
                enabled = text.isNotBlank() && !loading,
            ) { Text(stringResource(R.string.pl_import_apply)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
