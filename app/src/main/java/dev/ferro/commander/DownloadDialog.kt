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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.ferro.commander.core.*

@Composable fun DownloadWarningDialog(vm: CommanderModel, close: () -> Unit) {
    var input by rememberSaveable { mutableStateOf(vm.warningMb.toString()) }
    val app = LocalContext.current
    val usage by produceState<Long?>(null) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { app.exportCache.used() }.getOrNull()
        }
    }
    var confirm by remember { mutableStateOf(false) }
    if (confirm) {
        AlertDialog(onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.clear_cache_title)) },
            text = { Text(stringResource(R.string.clear_cache_message)) },
            confirmButton = { TextButton({ close(); vm.clearExports() }) { Text(stringResource(R.string.action_clear)) } },
            dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.action_cancel)) } })
        return
    }
    val value = input.toIntOrNull()?.takeIf { it >= 0 }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.menu_download_warning)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.download_warning_description))
                OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth().testTag("warningMb"),
                    label = { Text(stringResource(R.string.download_warning_label)) }, suffix = { Text("MB") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = value == null,
                    supportingText = {
                        Text(
                            if (value == null) stringResource(R.string.download_warning_invalid)
                            else stringResource(R.string.download_warning_unit_hint, numberText(1_048_576L))
                        )
                    })
                val usageText = usage?.let { bytes(it) } ?: stringResource(R.string.share_cache_calculating)
                Text(stringResource(R.string.share_cache_usage, usageText))
                TextButton({ confirm = true }) { Text(stringResource(R.string.action_clear_share_cache)) }
                TextButton({ input = DEFAULT_WARNING_MB.toString() }) {
                    Text(stringResource(R.string.download_warning_reset, DEFAULT_WARNING_MB))
                }
            }
        },
        confirmButton = {
            Button(onClick = { value?.let(vm::setDownloadWarning); close() }, enabled = value != null) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = { TextButton(close) { Text(stringResource(R.string.action_cancel)) } },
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
        title = {
            Text(stringResource(when {
                space.blocked != null -> R.string.download_title_stream_only
                !allowed -> R.string.download_title_no_space
                extracting -> R.string.download_title_confirm_extract
                request.streamable -> R.string.download_title_choose_open
                share -> R.string.download_title_confirm_share
                else -> R.string.download_title_confirm_open
            }))
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    files.entries.singleOrNull()?.name ?: pluralStringResource(
                        R.plurals.selected_files_count, files.entries.size, files.entries.size
                    ),
                    style = MaterialTheme.typography.titleMedium,
                )
                Surface(color = colors.surfaceContainer, shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SpaceRow(
                            stringResource(when {
                                extracting -> R.string.download_label_extracted_size
                                files.entries.size == 1 -> R.string.download_label_file_size
                                else -> R.string.download_label_total_size
                            }),
                            space.required,
                        )
                        if (space.available != Long.MAX_VALUE) {
                            HorizontalDivider(color = colors.outlineVariant)
                            SpaceRow(stringResource(R.string.download_label_free_space), space.available, alert = !allowed)
                        }
                    }
                }
                if (!extracting) Text(stringResource(R.string.download_quota_hint))
                if (request.streamable) {
                    if (space.blocked == null) Text(stringResource(R.string.download_stream_hint))
                    Button({ answer.complete(DownloadAction.Stream) }, Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.action_stream_open))
                    }
                }
                request.extractionTarget?.let { target ->
                    Text(stringResource(R.string.download_extract_target, target.asString()))
                }
                if (allowed && !request.streamable && !extracting) {
                    Text(stringResource(if (share) R.string.download_copy_share_hint else R.string.download_copy_open_hint))
                    Text(
                        if (warningMb == 0) stringResource(R.string.download_threshold_always_note)
                        else stringResource(R.string.download_threshold_value_note, warningMb),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    )
                } else if (space.blocked != null) {
                    Text(space.blocked.toUiText().asString(), color = colors.error)
                } else if (!allowed) {
                    Text(stringResource(R.string.download_free_space_hint), color = colors.error)
                    OutlinedButton({ answer.complete(DownloadAction.Refresh) }, Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.action_recheck))
                    }
                }
            }
        },
        confirmButton = {
            Button({ answer.complete(DownloadAction.Download) }, enabled = allowed) {
                Text(stringResource(when {
                    extracting -> R.string.action_extract
                    share -> R.string.action_download_and_share
                    else -> R.string.action_download_and_open
                }))
            }
        },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
