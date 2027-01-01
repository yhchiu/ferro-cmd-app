package dev.ferro.commander

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ferro.commander.core.*

@OptIn(ExperimentalFoundationApi::class)
@Composable fun SelectionButtons(vm: CommanderModel, dialogs: Dialogs, index: Int, toolbar: Boolean) {
    val prefix = if (toolbar && vm.selection.isNotEmpty()) "清單" else ""
    val advanced = {
        vm.activate(index)
        dialogs.show(Menu.Select)
    }
    val all = vm.active == index && vm.selection.isNotEmpty() && vm.selection.size == vm.pane.items.size
    Box(
        Modifier.size(44.dp).clip(CircleShape).combinedClickable(
            onLongClickLabel = "進階選取", onLongClick = advanced,
            onClick = { vm.activate(index); vm.toggleAll() }
        ),
        contentAlignment = Alignment.Center
    ) {
        Icon(if (all) Icons.Rounded.Deselect else Icons.Rounded.SelectAll,
            prefix + if (all) "取消全選" else "全選", tint = colors.onSurfaceVariant)
    }
    IconAction(Icons.Rounded.FilterAlt, prefix + "進階選取", colors.onSurfaceVariant, advanced)
}

@Composable fun SelectionDialog(vm: CommanderModel, close: () -> Unit) {
    var pattern by rememberSaveable { mutableStateOf("") }
    var scope by rememberSaveable { mutableStateOf(SelectionScope.Both) }
    var history by remember { mutableStateOf(false) }
    val items = vm.pane.items
    val matches = remember(pattern, scope, items) {
        if (pattern.isBlank()) emptySet() else {
            val filter = NameFilter(pattern, scope)
            items.filter(filter::matches).mapTo(mutableSetOf()) { it.at }
        }
    }
    fun apply(action: SelectionAction) {
        vm.applyFilter(pattern, matches, action)
        close()
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("進階選取") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box {
                    OutlinedTextField(pattern, { pattern = it }, Modifier.fillMaxWidth(),
                        label = { Text("名稱條件") }, placeholder = { Text("例如 *.txt 或 照片*") },
                        singleLine = true,
                        trailingIcon = {
                            IconButton({ history = true }, enabled = vm.patterns.isNotEmpty()) {
                                Icon(Icons.Rounded.History, "選取條件歷程")
                            }
                        })
                    DropdownMenu(history, { history = false }, Modifier.heightIn(max = 240.dp)) {
                        vm.patterns.forEach { previous ->
                            DropdownMenuItem(text = { Text(previous, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                onClick = { pattern = previous; history = false })
                        }
                    }
                }
                Text("不分大小寫，* 可代表任意長度的文字。", style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SelectionScope.entries.forEach { option ->
                        FilterChip(scope == option, { scope = option }, label = { Text(stringResource(option.labelRes())) },
                            leadingIcon = if (scope == option) {
                                { Icon(Icons.Rounded.Check, null, Modifier.size(16.dp)) }
                            } else null)
                    }
                }
                Text("符合 ${matches.size} 個項目", color = colors.primary)
                Button({ apply(SelectionAction.Select) }, Modifier.fillMaxWidth(), enabled = pattern.isNotBlank()) {
                    Text("選取")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ apply(SelectionAction.Remove) }, Modifier.weight(1f),
                        enabled = pattern.isNotBlank(), contentPadding = PaddingValues(8.dp)) { Text("移除選取") }
                    OutlinedButton({ apply(SelectionAction.Invert) }, Modifier.weight(1f),
                        enabled = pattern.isNotBlank(), contentPadding = PaddingValues(8.dp)) { Text("反向選取") }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("取消") } }
    )
}
