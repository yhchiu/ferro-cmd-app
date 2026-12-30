package dev.ferro.commander

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val codes = listOf(
    "[N]" to "原檔名，不含副檔名", "[E]" to "副檔名", "[A]" to "完整名稱",
    "[N1-3]" to "前 3 個字元", "[N2,4]" to "從第 2 個字元取 4 字", "[N-3-]" to "最後 3 個字元",
    "[P]" to "上層資料夾", "[G]" to "再上一層資料夾", "[S]" to "位元組數",
    "[C]" to "依編號設定產生序號", "[C:3]" to "三位數編號", "[Caa+1]" to "字母編號",
    "[U]" to "後續大寫", "[L]" to "後續小寫", "[F]" to "每個單字首字大寫",
    "[f]" to "英文標題格式", "[n]" to "還原大小寫",
    "[YMD]" to "年月日", "[hms]" to "時分秒", "[Y]-[M]-[D]" to "年、月、日分隔",
    "[T1]" to "使用檔案修改時間", "[T2]" to "使用開啟工具時的時間",
    "[T3]" to "使用調整規則時的時間", "[T4]" to "使用 EXIF 拍攝時間",
    "[R5]" to "五位隨機數", "[[]" to "左方括號", "[]]" to "右方括號",
)

private fun field(text: String) = TextFieldValue(text, TextRange(text.length))

@Composable fun NameMasks(session: RenameSession, showCodes: Boolean, setShowCodes: (Boolean) -> Unit) {
    val rules = session.rules
    var name by remember { mutableStateOf(field(rules.name)) }
    var extension by remember { mutableStateOf(field(rules.extension)) }
    var editingExtension by remember { mutableStateOf(false) }
    LaunchedEffect(rules) {
        if (rules.name != name.text) name = field(rules.name)
        if (rules.extension != extension.text) extension = field(rules.extension)
    }
    fun insert(code: String) {
        val text = if (editingExtension) extension else name
        val changed = text.text.replaceRange(text.selection.min, text.selection.max, code)
        val value = TextFieldValue(changed, TextRange(text.selection.min + code.length))
        if (editingExtension) extension = value else name = value
        session.rules = rules.copy(name = name.text, extension = extension.text)
        setShowCodes(false)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(name, { name = it; session.rules = rules.copy(name = it.text) },
            Modifier.weight(1.9f).onFocusChanged { if (it.isFocused) editingExtension = false }.testTag("nameMask"),
            label = { Text("檔名規則") }, singleLine = true)
        OutlinedTextField(extension, { extension = it; session.rules = rules.copy(extension = it.text) },
            Modifier.weight(1f).onFocusChanged { if (it.isFocused) editingExtension = true }.testTag("extensionMask"),
            label = { Text("副檔名") }, singleLine = true)
    }
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            for (code in listOf("[N]", "[E]", "[C]", "[YMD]", "[hms]")) {
                AssistChip({ insert(code) }, label = { Text(code, fontWeight = FontWeight.Medium, color = colors.primary) })
            }
        }
        IconAction(Icons.Rounded.AddCircleOutline, "插入代碼", colors.primary) { setShowCodes(true) }
    }
    Text("代碼會插入游標位置。以 / 分隔可建立子資料夾。", style = MaterialTheme.typography.bodySmall,
        color = colors.onSurfaceVariant)
    if (showCodes) AlertDialog(onDismissRequest = { setShowCodes(false) },
        title = { Text(if (editingExtension) "插入副檔名代碼" else "插入檔名代碼") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for ((code, description) in codes) {
                    Row(Modifier.fillMaxWidth().clickable { insert(code) }.padding(vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(code, Modifier.width(87.dp), color = colors.primary, fontWeight = FontWeight.Bold)
                        Text(description, fontSize = 14.sp)
                    }
                }
            }
        }, confirmButton = { TextButton({ setShowCodes(false) }) { Text("取消") } })
}

@Composable private fun RowScope.Option(label: String, checked: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.weight(1f).clickable { set(!checked) }.heightIn(min = 42.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null)
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = 14.sp)
    }
}

@Composable fun ReplacementSettings(session: RenameSession) {
    val r = session.rules
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(r.find, { session.rules = r.copy(find = it) },
            Modifier.weight(1f).testTag("find"), label = { Text("搜尋") }, singleLine = true)
        OutlinedTextField(r.replacement, { session.rules = r.copy(replacement = it) },
            Modifier.weight(1f).testTag("replacement"), label = { Text("取代為") }, singleLine = true)
    }
    Spacer(Modifier.height(6.dp))
    Row {
        Option("區分大小寫", r.matchCase) { session.rules = r.copy(matchCase = it) }
        Option("僅取代第一個", r.firstOnly) { session.rules = r.copy(firstOnly = it) }
    }
    Row {
        Option("包含副檔名", r.includeExtension) { session.rules = r.copy(includeExtension = it) }
        Option("正規表示式", r.regex) { session.rules = r.copy(regex = it) }
    }
    Row { Option("符合時取代整個名稱", r.substitute) { session.rules = r.copy(substitute = it) } }
    Text(if (r.regex) "取代內容可用 $1、$2 引用擷取群組。" else "支援 * 和 ? 萬用字元。以 | 分隔多組搜尋與取代文字。",
        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}

@Composable fun CounterSettings(session: RenameSession) {
    val r = session.rules
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(r.start, { session.rules = r.copy(start = it) }, Modifier.weight(1f),
            label = { Text("起始值") }, singleLine = true)
        OutlinedTextField(r.step, { session.rules = r.copy(step = it) }, Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            label = { Text("增量") }, singleLine = true)
    }
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(r.width, { session.rules = r.copy(width = it) }, Modifier.weight(1f),
            label = { Text("位數") }, singleLine = true)
        OutlinedTextField(r.repeat, { session.rules = r.copy(repeat = it) }, Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            label = { Text("每組數量") }, singleLine = true)
    }
    Spacer(Modifier.height(10.dp))
    Text("在檔名插入 [C] 以使用編號。起始值可填字母，位數填 a 會自動補零。拖曳預覽列右側可調整順序。",
        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    if (!r.name.contains("[C") && !r.extension.contains("[C")) {
        TextButton({ session.rules = r.copy(name = r.name + "_[C]") }) { Text("將編號加到檔名末尾") }
    }
}
