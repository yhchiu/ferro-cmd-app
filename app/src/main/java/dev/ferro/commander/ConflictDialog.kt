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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.ferro.commander.core.*
import java.text.SimpleDateFormat
import java.util.*

@Composable private fun FileFacts(label: String, entry: Entry, location: String) {
    val modified = if (entry.modified > 0)
        SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.TAIWAN).format(Date(entry.modified)) else "時間不明"
    val size = when {
        entry.directory -> "資料夾"
        entry.size < 0 -> "大小不明"
        else -> "${entry.size} B"
    }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Text(location, style = MaterialTheme.typography.bodyMedium)
        Text("$modified  ·  $size", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

@Composable fun ConflictDialog(vm: CommanderModel, request: ConflictRequest) {
    val (source, current, replaceable) = request.conflict
    var renaming by rememberSaveable { mutableStateOf(false) }
    fun answer(choice: Decision) { request.answer.complete(choice) }
    if (renaming) {
        val name = current.name
        val dot = name.lastIndexOf('.').takeIf { it > 0 && !source.directory } ?: name.length
        NameDialog("重新命名", name.take(dot) + " (1)" + name.drop(dot), { renaming = false }) {
            answer(Decision.Rename(it))
        }
        return
    }
    Dialog({ answer(Decision.Cancel) }) {
        Surface(shape = RoundedCornerShape(24.dp), color = colors.surface) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("檔案已存在", fontSize = 21.sp, fontWeight = FontWeight.Bold)
                val knownSource = vm.store.sources.any { it.id == source.at.source }
                FileFacts("來源", source, if (knownSource) vm.display(source.at) else source.name)
                HorizontalDivider(color = colors.outlineVariant)
                FileFacts("目的地", current, vm.display(current.at))
                if (!replaceable) {
                    Text("無法安全覆寫此項目，請重新命名或略過。", color = colors.error, fontSize = 13.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ answer(Decision.Skip) }, Modifier.weight(1f)) { Text("略過") }
                    OutlinedButton({ answer(Decision.SkipAll) }, Modifier.weight(1f)) { Text("全部略過") }
                }
                OutlinedButton({ renaming = true }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.DriveFileRenameOutline, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("重新命名")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton({ answer(Decision.Replace) }, Modifier.weight(1f), enabled = replaceable) { Text("覆寫") }
                    FilledTonalButton({ answer(Decision.ReplaceAll) }, Modifier.weight(1f), enabled = replaceable) { Text("全部覆寫") }
                }
                FilledTonalButton({ answer(Decision.ReplaceOlder) }, Modifier.fillMaxWidth(),
                    enabled = replaceable && source.modified > 0 && current.modified > 0) {
                    Text("覆寫較舊")
                }
                Text("「覆寫較舊」只會取代本批次中修改時間早於來源的檔案。",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                TextButton({ answer(Decision.Cancel) }, Modifier.align(Alignment.End)) { Text("取消") }
            }
        }
    }
}
