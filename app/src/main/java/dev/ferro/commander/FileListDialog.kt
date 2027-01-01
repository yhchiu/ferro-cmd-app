package dev.ferro.commander

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.ferro.commander.core.Entry
import dev.ferro.commander.core.ListFormat

@Composable fun FileListDialog(vm: CommanderModel, entries: List<Entry>, close: () -> Unit) {
    val defaultName = stringResource(R.string.default_list_filename)
    var filename by rememberSaveable { mutableStateOf(defaultName) }
    var format by rememberSaveable { mutableStateOf(ListFormat.Simple) }
    var index by rememberSaveable { mutableIntStateOf(1 - vm.active) }
    val folder = vm.panes[index].folder
    val valid = runCatching { folder.child(filename) }.isSuccess
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.menu_export_list)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(filename, { filename = it }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.list_filename_label)) }, singleLine = true, isError = !valid)
                Spacer(Modifier.height(14.dp))
                Text(pluralStringResource(R.plurals.list_format_header, entries.size, entries.size), color = colors.primary)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ListFormat.entries.forEach { option ->
                        FilterChip(format == option, { format = option }, label = { Text(stringResource(option.labelRes())) })
                    }
                }
                Text(
                    stringResource(if (format == ListFormat.Simple) R.string.list_format_simple_hint else R.string.list_format_detailed_hint),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.list_destination_folder), color = colors.primary)
                vm.panes.forEachIndexed { id, p ->
                    val writable = vm.archive(p.folder) == null
                    Row(Modifier.fillMaxWidth().selectable(index == id, enabled = writable, role = Role.RadioButton,
                        onClick = { index = id }).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(index == id, null, enabled = writable)
                        Spacer(Modifier.width(10.dp))
                        Text((if (id == 0) "A" else "B") + "  ·  " + vm.display(p.folder).asString())
                    }
                }
            }
        },
        confirmButton = {
            TextButton({
                close()
                vm.exportList(entries, folder.child(filename), format)
            }, enabled = valid && entries.isNotEmpty() && vm.archive(folder) == null) {
                Text(stringResource(R.string.action_generate))
            }
        },
        dismissButton = { TextButton(close) { Text(stringResource(R.string.action_cancel)) } }
    )
}
