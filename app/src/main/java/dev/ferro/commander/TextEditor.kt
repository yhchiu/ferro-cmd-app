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
import androidx.compose.ui.res.stringResource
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
    val textContentDesc = stringResource(R.string.cd_text_content)
    BackHandler(onBack = exit)
    Scaffold(
        modifier = Modifier.imePadding(),
        containerColor = colors.surface,
        snackbarHost = { SnackbarHost(messages) },
        topBar = {
            Row(Modifier.statusBarsPadding().heightIn(min = 62.dp).padding(end = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconAction(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_close_editor), action = exit)
                Column(Modifier.weight(1f)) {
                    Text(draft.file.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        stringResource(when {
                            readOnly -> R.string.editor_status_readonly
                            changed -> R.string.editor_status_unsaved
                            else -> R.string.editor_status_utf8
                        }),
                        fontSize = 12.sp, color = colors.onSurfaceVariant,
                    )
                }
                if (!readOnly) IconAction(Icons.Rounded.SaveAs, stringResource(R.string.cd_save_as)) { saveAs = true }
                if (!readOnly) Button({ vm.save() }, enabled = changed && vm.store.sources.any {
                    it.id == draft.file.source && it.supportsReplace
                }) { Text(stringResource(R.string.action_save)) }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            HorizontalDivider(color = colors.outlineVariant)
            BasicTextField(
                value = draft.text,
                readOnly = readOnly,
                onValueChange = {
                    if (it.length <= 1024 * 1024) draft.text = it
                    else vm.notify(UiText.Resource(R.string.msg_text_too_long))
                },
                textStyle = LocalTextStyle.current.copy(
                    fontFamily = FontFamily.Monospace, color = colors.onSurface, fontSize = 16.sp, lineHeight = 24.sp
                ),
                cursorBrush = SolidColor(colors.primary),
                modifier = Modifier.fillMaxSize().padding(18.dp).semantics { contentDescription = textContentDesc },
            )
        }
    }
    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false },
        title = { Text(stringResource(R.string.editor_discard_title)) },
        dismissButton = { TextButton({ confirmExit = false }) { Text(stringResource(R.string.editor_keep_editing)) } },
        confirmButton = { TextButton({ vm.draft = null }) { Text(stringResource(R.string.editor_discard_changes), color = colors.error) } }
    )
    if (saveAs) NameDialog(stringResource(R.string.editor_save_as_title), draft.file.name, { saveAs = false }) {
        saveAs = false
        vm.save(it)
    }
}
