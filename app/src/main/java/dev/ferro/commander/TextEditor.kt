package dev.ferro.commander

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.SaveAs
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable fun TextEditor(vm: CommanderModel, draft: Draft, messages: SnackbarHostState) {
    var confirmExit by remember { mutableStateOf(false) }
    var saveAs by remember { mutableStateOf(false) }
    val changed = draft.text != draft.original
    val readOnly = vm.store.sources.firstOrNull { it.id == draft.file.source }?.readOnly != false
    val exit = { if (changed) confirmExit = true else vm.draft = null }
    BackHandler(onBack = exit)
    Scaffold(
        modifier = Modifier.imePadding(),
        containerColor = colors.surface,
        snackbarHost = { SnackbarHost(messages) },
        topBar = {
            Row(Modifier.statusBarsPadding().heightIn(min = 62.dp).padding(end = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconAction(Icons.AutoMirrored.Rounded.ArrowBack, "關閉編輯器", action = exit)
                Column(Modifier.weight(1f)) {
                    Text(draft.file.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (readOnly) "UTF-8  ·  唯讀預覽" else if (changed) "UTF-8  ·  尚未儲存" else "UTF-8",
                        fontSize = 12.sp, color = colors.onSurfaceVariant)
                }
                if (!readOnly) IconAction(Icons.Rounded.SaveAs, "另存新檔") { saveAs = true }
                if (!readOnly) Button({ vm.save() }, enabled = changed && vm.store.sources.any {
                    it.id == draft.file.source && it.supportsReplace
                }) { Text("儲存") }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            HorizontalDivider(color = colors.outlineVariant)
            BasicTextField(
                value = draft.text,
                readOnly = readOnly,
                onValueChange = { if (it.length <= 1024 * 1024) draft.text = it else vm.notify("文字過長") },
                textStyle = LocalTextStyle.current.copy(
                    fontFamily = FontFamily.Monospace, color = colors.onSurface, fontSize = 16.sp, lineHeight = 24.sp
                ),
                cursorBrush = SolidColor(colors.primary),
                modifier = Modifier.fillMaxSize().padding(18.dp).semantics { contentDescription = "文字內容" },
            )
        }
    }
    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false },
        title = { Text("放棄尚未儲存的變更？") },
        dismissButton = { TextButton({ confirmExit = false }) { Text("繼續編輯") } },
        confirmButton = { TextButton({ vm.draft = null }) { Text("放棄變更", color = colors.error) } }
    )
    if (saveAs) NameDialog("另存新檔", draft.file.name, { saveAs = false }) {
        saveAs = false
        vm.save(it)
    }
}
