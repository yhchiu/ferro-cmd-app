package dev.ferro.commander

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.ferro.commander.core.*

@Composable private fun FileFacts(label: String, entry: Entry, location: String) {
    val modified = dateTimeSecondsText(entry.modified)
    val size = when {
        entry.directory -> stringResource(R.string.file_type_folder)
        entry.size < 0 -> stringResource(R.string.size_unknown)
        else -> stringResource(R.string.size_bytes_exact, numberText(entry.size))
    }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Text(location, style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.file_details_format, modified, size),
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

@Composable fun ConflictDialog(vm: CommanderModel, request: ConflictRequest) {
    val (source, current, replaceable) = request.conflict
    var renaming by rememberSaveable { mutableStateOf(false) }
    fun answer(choice: Decision) { request.answer.complete(choice) }
    if (renaming) {
        val name = current.name
        val dot = name.lastIndexOf('.').takeIf { it > 0 && !source.directory } ?: name.length
        NameDialog(stringResource(R.string.menu_rename), name.take(dot) + " (1)" + name.drop(dot), { renaming = false }) {
            answer(Decision.Rename(it))
        }
        return
    }
    Dialog({ answer(Decision.Cancel) }) {
        Surface(shape = RoundedCornerShape(24.dp), color = colors.surface) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.conflict_title), fontSize = 21.sp, fontWeight = FontWeight.Bold)
                val knownSource = vm.store.sources.any { it.id == source.at.source }
                FileFacts(stringResource(R.string.conflict_source), source,
                    if (knownSource) vm.display(source.at).asString() else source.name)
                HorizontalDivider(color = colors.outlineVariant)
                FileFacts(stringResource(R.string.conflict_destination), current, vm.display(current.at).asString())
                if (!replaceable) {
                    Text(stringResource(R.string.conflict_not_replaceable), color = colors.error, fontSize = 13.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ answer(Decision.Skip) }, Modifier.weight(1f)) { Text(stringResource(R.string.action_skip)) }
                    OutlinedButton({ answer(Decision.SkipAll) }, Modifier.weight(1f)) { Text(stringResource(R.string.action_skip_all)) }
                }
                OutlinedButton({ renaming = true }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.DriveFileRenameOutline, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_rename))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton({ answer(Decision.Replace) }, Modifier.weight(1f), enabled = replaceable) {
                        Text(stringResource(R.string.action_overwrite))
                    }
                    FilledTonalButton({ answer(Decision.ReplaceAll) }, Modifier.weight(1f), enabled = replaceable) {
                        Text(stringResource(R.string.action_overwrite_all))
                    }
                }
                FilledTonalButton({ answer(Decision.ReplaceOlder) }, Modifier.fillMaxWidth(),
                    enabled = replaceable && source.modified > 0 && current.modified > 0) {
                    Text(stringResource(R.string.action_overwrite_older))
                }
                Text(stringResource(R.string.conflict_overwrite_older_hint),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                TextButton({ answer(Decision.Cancel) }, Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }
    }
}
