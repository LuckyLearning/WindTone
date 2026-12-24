package com.luckylearning.windtone.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luckylearning.windtone.R

// ================================================================ 弹层（保持原有逻辑）

@Composable
internal fun PlaylistFilesDialog(
    playlist: com.luckylearning.windtone.data.aliyun.AliyunPlaylist,
    query: String,
    onMove: (Int, Int) -> Unit,
    onRemove: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val files = playlist.files.filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(playlist.name) },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                itemsIndexed(files, key = { _, hit -> hit.fileId }) { _, hit ->
                    val realIndex = playlist.files.indexOfFirst { it.fileId == hit.fileId }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(hit.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TextButton(enabled = realIndex > 0, onClick = { onMove(realIndex, realIndex - 1) }) { Text(stringResource(R.string.aliyun_move_up)) }
                        TextButton(
                            enabled = realIndex in 0 until playlist.files.lastIndex,
                            onClick = { onMove(realIndex, realIndex + 1) },
                        ) { Text(stringResource(R.string.aliyun_move_down)) }
                        TextButton(onClick = { onRemove(hit.fileId) }) { Text(stringResource(R.string.aliyun_remove)) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) } },
    )
}

/** 粘贴 refresh_token 的弹层（OpenList 方案的唯一登录动作） */
@Composable
internal fun PasteTokenDialog(
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember { mutableStateOf("") }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.aliyun_paste_token_title)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.aliyun_paste_token_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.trim() },
                    label = { Text(stringResource(R.string.aliyun_refresh_token_field)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = input.isNotBlank(),
                onClick = { onConfirm(input) },
            ) { Text(stringResource(R.string.aliyun_sign_in)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** 扫描完成后给歌单命名（默认用扫描根目录名） */
@Composable
internal fun NameScanDialog(
    defaultName: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember { mutableStateOf(defaultName) }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.aliyun_save_as_playlist)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.aliyun_save_playlist_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(stringResource(R.string.aliyun_playlist_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = input.isNotBlank(),
                onClick = { onConfirm(input) },
            ) { Text(stringResource(R.string.aliyun_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * 调起本机阿里云盘 App。
 *
 * 优先用 PackageManager 解析启动入口（阿里云盘各版本启动 Activity 会变，写死类名容易失效），
 * 再退 `aliyunpan://` scheme；都不行才提示未安装。
 * `com.alicloud.databox` 的包查询在 AndroidManifest.xml 的 `<queries>` 中声明，
 * 否则 Android 11+ 包可见性会让 `getLaunchIntentForPackage` 返回 null。
 */
internal fun openAliyunPan(context: Context) {
    val launch = context.packageManager
        .getLaunchIntentForPackage(ALIYUN_PAN_PACKAGE)
        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val scheme = Intent(Intent.ACTION_VIEW, Uri.parse("aliyunpan://"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val started = listOfNotNull(launch, scheme).any { intent ->
        runCatching { context.startActivity(intent) }.isSuccess
    }
    if (!started) {
        android.widget.Toast.makeText(context, context.getString(R.string.aliyun_toast_app_missing), android.widget.Toast.LENGTH_SHORT).show()
    }
}

private const val ALIYUN_PAN_PACKAGE = "com.alicloud.databox"
