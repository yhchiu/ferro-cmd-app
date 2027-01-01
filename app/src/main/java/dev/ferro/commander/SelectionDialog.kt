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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ferro.commander.core.*

@OptIn(ExperimentalFoundationApi::class)
@Composable fun SelectionButtons(vm: CommanderModel, dialogs: Dialogs, index: Int, toolbar: Boolean) {
    val inListToolbar = toolbar && vm.selection.isNotEmpty()
    val advanced = {
        vm.activate(index)
        dialogs.show(Menu.Select)
    }
    val all = vm.active == index && vm.selection.isNotEmpty() && vm.selection.size == vm.pane.items.size
    val toggleDesc = stringResource(
        when {
            inListToolbar && all -> R.string.cd_list_deselect_all
            inListToolbar -> R.string.cd_list_select_all
            all -> R.string.cd_deselect_all
            else -> R.string.cd_select_all
        }
    )
    val advancedDesc = stringResource(
        if (inListToolbar) R.string.cd_list_advanced_select else R.string.cd_advanced_select
    )
    Box(
        Modifier.size(44.dp).clip(CircleShape).combinedClickable(
            onLongClickLabel = stringResource(R.string.cd_advanced_select), onLongClick = advanced,
            onClick = { vm.activate(index); vm.toggleAll() }
        ),
        contentAlignment = Alignment.Center
    ) {
        Icon(if (all) Icons.Rounded.Deselect else Icons.Rounded.SelectAll, toggleDesc, tint = colors.onSurfaceVariant)
    }
    IconAction(Icons.Rounded.FilterAlt, advancedDesc, colors.onSurfaceVariant, advanced)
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
        title = { Text(stringResource(R.string.menu_advanced_select)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box {
                    OutlinedTextField(pattern, { pattern = it }, Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.selection_pattern_label)) },
                        placeholder = { Text(stringResource(R.string.selection_pattern_placeholder)) },
                        singleLine = true,
                        trailingIcon = {
                            IconButton({ history = true }, enabled = vm.patterns.isNotEmpty()) {
                                Icon(Icons.Rounded.History, stringResource(R.string.cd_selection_history))
                            }
                        })
                    DropdownMenu(history, { history = false }, Modifier.heightIn(max = 240.dp)) {
                        vm.patterns.forEach { previous ->
                            DropdownMenuItem(text = { Text(previous, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                onClick = { pattern = previous; history = false })
                        }
                    }
                }
                Text(stringResource(R.string.selection_wildcard_hint), style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SelectionScope.entries.forEach { option ->
                        FilterChip(scope == option, { scope = option }, label = { Text(stringResource(option.labelRes())) },
                            leadingIcon = if (scope == option) {
                                { Icon(Icons.Rounded.Check, null, Modifier.size(16.dp)) }
                            } else null)
                    }
                }
                Text(pluralStringResource(R.plurals.matching_items_count, matches.size, matches.size), color = colors.primary)
                Button({ apply(SelectionAction.Select) }, Modifier.fillMaxWidth(), enabled = pattern.isNotBlank()) {
                    Text(stringResource(R.string.action_select))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ apply(SelectionAction.Remove) }, Modifier.weight(1f),
                        enabled = pattern.isNotBlank(), contentPadding = PaddingValues(8.dp)) {
                        Text(stringResource(R.string.action_remove_selection), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton({ apply(SelectionAction.Invert) }, Modifier.weight(1f),
                        enabled = pattern.isNotBlank(), contentPadding = PaddingValues(8.dp)) {
                        Text(stringResource(R.string.action_invert_selection), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text(stringResource(R.string.action_cancel)) } }
    )
}
