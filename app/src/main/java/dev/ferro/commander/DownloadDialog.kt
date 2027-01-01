package dev.ferro.commander

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.ferro.commander.core.*

@Composable fun DownloadWarningDialog(vm: CommanderModel, close: () -> Unit) {
    var input by rememberSaveable { mutableStateOf(vm.warningMb.toString()) }
    val app = androidx.compose.ui.platform.LocalContext.current
    val usage by produceState<Long?>(null) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { app.exportCache.used() }.getOrNull()
        }
    }
    var confirm by remember { mutableStateOf(false) }
    if (confirm) {
        AlertDialog(onDismissRequest = { confirm = false }, title = { Text("清除分享快取？") },
            text = { Text("其他應用程式可能無法再開啟先前分享的副本。原始檔案會保留。") },
            confirmButton = { TextButton({ close(); vm.clearExports() }) { Text("清除") } },
            dismissButton = { TextButton({ confirm = false }) { Text("取消") } })
        return
    }
    val value = input.toIntOrNull()?.takeIf { it >= 0 }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("下載警告門檻") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("以其他 App 開啟或分享遠端檔案時，下載總量超過門檻才詢問。設為 0 可每次詢問。")
                OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth().testTag("warningMb"),
                    label = { Text("警告門檻") }, suffix = { Text("MB") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = value == null,
                    supportingText = { Text(if (value == null) "請輸入有效的非負整數" else "1 MB = 1,048,576 位元組") })
                Text("分享快取　${usage?.let { bytes(it) } ?: "計算中"} / 2 GiB")
                TextButton({ confirm = true }) { Text("清除分享快取") }
                TextButton({ input = DEFAULT_WARNING_MB.toString() }) { Text("恢復預設值（$DEFAULT_WARNING_MB MB）") }
            }
        },
        confirmButton = {
            Button(onClick = { value?.let(vm::setDownloadWarning); close() }, enabled = value != null) { Text("儲存") }
        },
        dismissButton = { TextButton(close) { Text("取消") } },
    )
}

@Composable private fun SpaceRow(label: String, size: Long, alert: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = colors.onSurfaceVariant)
        Text(bytes(size), fontWeight = FontWeight.Bold, color = if (alert) colors.error else colors.onSurface)
    }
}

@Composable fun DownloadDialog(request: DownloadRequest, warningMb: Int) {
    val (files, space, answer) = request
    val allowed = space.sufficient
    val share = files.share
    val extracting = request.extractionTarget != null
    val dismiss = { answer.complete(DownloadAction.Cancel); Unit }
    AlertDialog(
        onDismissRequest = dismiss,
        icon = {
            Icon(if (allowed) Icons.Rounded.CloudDownload else Icons.Rounded.WarningAmber, null,
                tint = if (allowed) colors.primary else colors.error, modifier = Modifier.size(32.dp))
        },
        title = { Text(when {
            space.blocked != null -> "僅支援串流"
            !allowed -> "本機空間不足"
            extracting -> "確認解壓縮"
            request.streamable -> "選擇開啟方式"
            share -> "下載後分享？"
            else -> "下載後開啟？"
        }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(files.entries.singleOrNull()?.name ?: "已選取 ${files.entries.size} 個檔案",
                    style = MaterialTheme.typography.titleMedium)
                Surface(color = colors.surfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SpaceRow(if (extracting) "解壓後大小" else if (files.entries.size == 1) "檔案大小" else "下載總大小", space.required)
                        if (space.available != Long.MAX_VALUE) {
                            HorizontalDivider(color = colors.outlineVariant)
                            SpaceRow("本機剩餘空間", space.available, alert = !allowed)
                        }
                    }
                }
                if (!extracting) Text("額度已扣除保留的 16 MiB 與現有快取。分享快取上限 2 GiB，可從下載警告門檻清除。")
                if (request.streamable) {
                    if (space.blocked == null) Text("串流會按需讀取，請保持連線。若其他應用程式無法讀取，可改用下載後開啟。")
                    Button({ answer.complete(DownloadAction.Stream) }, Modifier.fillMaxWidth()) {
                        Text("串流開啟")
                    }
                }
                if (extracting) Text("目的資料夾  ·  ${request.extractionTarget}")
                if (allowed && !request.streamable && !extracting) {
                    Text(if (share) "會先將完整檔案下載到本機快取，再分享唯讀副本。"
                        else "會先將完整檔案下載到本機快取，再用其他應用程式開啟。")
                    Text(if (warningMb == 0) "已設定每次下載前詢問" else "下載警告門檻為 $warningMb MB",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                } else if (space.blocked != null) {
                    Text(space.blocked.toUiText().asString(), color = colors.error)
                } else if (!allowed) {
                    Text("請先釋放本機儲存空間，再重新檢查。", color = colors.error)
                    OutlinedButton({ answer.complete(DownloadAction.Refresh) }, Modifier.fillMaxWidth()) {
                        Text("重新檢查")
                    }
                }
            }
        },
        confirmButton = {
            Button({ answer.complete(DownloadAction.Download) }, enabled = allowed) {
                Text(if (extracting) "解壓縮" else if (share) "下載後分享" else "下載後開啟")
            }
        },
        dismissButton = { TextButton(dismiss) { Text("取消") } },
    )
}
