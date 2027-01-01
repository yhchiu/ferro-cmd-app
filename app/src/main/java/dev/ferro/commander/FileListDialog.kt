package dev.ferro.commander

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.ferro.commander.core.Entry
import dev.ferro.commander.core.ListFormat

@Composable fun FileListDialog(vm: CommanderModel, entries: List<Entry>, close: () -> Unit) {
    var filename by rememberSaveable { mutableStateOf("清單.txt") }
    var format by rememberSaveable { mutableStateOf(ListFormat.Simple) }
    var index by rememberSaveable { mutableIntStateOf(1 - vm.active) }
    val folder = vm.panes[index].folder
    val valid = runCatching { folder.child(filename) }.isSuccess
    AlertDialog(
        onDismissRequest = close,
        title = { Text("產生清單") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(filename, { filename = it }, Modifier.fillMaxWidth(),
                    label = { Text("清單檔名") }, singleLine = true, isError = !valid)
                Spacer(Modifier.height(14.dp))
                Text("格式  ·  共 ${entries.size} 項", color = colors.primary)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ListFormat.entries.forEach { option ->
                        FilterChip(format == option, { format = option }, label = { Text(stringResource(option.labelRes())) })
                    }
                }
                Text(if (format == ListFormat.Simple) "每行一個名稱，資料夾以 / 結尾。"
                    else "每行列出路徑、大小與修改時間，以定位字元分隔。",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                Text("目的資料夾", color = colors.primary)
                vm.panes.forEachIndexed { id, p ->
                    val writable = vm.archive(p.folder) == null
                    Row(Modifier.fillMaxWidth().selectable(index == id, enabled = writable, role = Role.RadioButton,
                        onClick = { index = id }).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(index == id, null, enabled = writable)
                        Spacer(Modifier.width(10.dp))
                        Text((if (id == 0) "A" else "B") + "  ·  " + vm.display(p.folder))
                    }
                }
            }
        },
        confirmButton = {
            TextButton({
                close()
                vm.exportList(entries, folder.child(filename), format)
            }, enabled = valid && entries.isNotEmpty() && vm.archive(folder) == null) { Text("產生") }
        },
        dismissButton = { TextButton(close) { Text("取消") } }
    )
}
