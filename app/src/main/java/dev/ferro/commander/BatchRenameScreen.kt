package dev.ferro.commander

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.ferro.commander.core.*

private enum class Popup { Library, Save, Codes }

@Composable fun BatchRenameScreen(
    vm: CommanderModel, session: RenameSession, dialogs: Dialogs, messages: SnackbarHostState,
) {
    var popup by rememberSaveable { mutableStateOf<Popup?>(null) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    val library = vm.renameLibrary
    val focus = LocalFocusManager.current
    val list = rememberLazyListState()
    val close = { vm.batch = null }
    BackHandler(onBack = close)
    LaunchedEffect(session.revision, vm.store) { session.refresh(vm.store) }
    val count = remember(session.preview) { session.preview.count { it.changed && it.error == null } }

    Scaffold(
        modifier = Modifier.imePadding(),
        containerColor = colors.surface,
        snackbarHost = { SnackbarHost(messages) },
        topBar = {
            Row(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 60.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconAction(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_close_batch_rename), action = close)
                Text(stringResource(R.string.batch_rename_title), Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (library.canUndo) IconAction(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.menu_undo_batch_rename)) {
                    dialogs.show(Menu.UndoBatch)
                }
                IconAction(Icons.Rounded.RestartAlt, stringResource(R.string.cd_reset_rules)) { session.rules = RenameRules(); page = 0 }
                IconAction(Icons.Rounded.Bookmarks, stringResource(R.string.cd_presets_and_history)) { popup = Popup.Library }
            }
        },
        bottomBar = {
            Surface(color = colors.surfaceContainerLow) {
                Column(Modifier.navigationBarsPadding().fillMaxWidth()) {
                    HorizontalDivider(color = colors.outlineVariant)
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ popup = Popup.Save }) {
                            Icon(Icons.Rounded.BookmarkAdd, null, Modifier.size(19.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.action_save_preset))
                        }
                        Spacer(Modifier.weight(1f))
                        Button(
                            onClick = { focus.clearFocus(); vm.applyBatch(session) },
                            enabled = !session.pending && session.error == null && count > 0,
                            shape = RoundedCornerShape(14.dp), modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text(stringResource(R.string.action_start_rename)) }
                    }
                }
            }
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), state = list) {
            item {
                val tabs = listOf(
                    stringResource(R.string.rename_tab_name),
                    stringResource(R.string.rename_tab_replace),
                    stringResource(R.string.rename_tab_counter),
                )
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    tabs.forEachIndexed { index, label ->
                        val active = page == index
                        Surface(
                            onClick = { focus.clearFocus(); page = index },
                            shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f),
                            color = if (active) colors.primary else colors.surfaceContainer,
                        ) {
                            Box(Modifier.heightIn(min = 44.dp).padding(horizontal = 6.dp), Alignment.Center) {
                                Text(label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                                    color = if (active) colors.onPrimary else colors.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    when (page) {
                        0 -> NameMasks(session, popup == Popup.Codes) { popup = if (it) Popup.Codes else null }
                        1 -> ReplacementSettings(session)
                        else -> CounterSettings(session)
                    }
                }
            }
            stickyHeader {
                Surface(color = colors.surfaceContainerLow) {
                    Column {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.rename_preview_header), Modifier.weight(1f), fontWeight = FontWeight.Bold)
                            Text(stringResource(R.string.rename_preview_changed, count, session.entries.size),
                                color = colors.primary, fontSize = 14.sp)
                        }
                        if (session.pending) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
                        else HorizontalDivider(color = colors.outlineVariant)
                    }
                }
            }
            val error = session.error
            if (error != null && !session.pending) item {
                Text(error.asString(), Modifier.padding(horizontal = 18.dp, vertical = 8.dp), color = colors.error)
            }
            itemsIndexed(session.entries, key = { _, item -> item.at.path }) { index, item ->
                val row = session.preview.getOrNull(index)?.takeIf { it.source.at == item.at }
                RenamePreviewRow(item, row, session)
            }
        }
    }
    when (popup) {
        Popup.Save -> NameDialog(stringResource(R.string.action_save_preset), "", { popup = null }) { label ->
            library.preset(label, session.rules)
            popup = null
            vm.notify(UiText.Resource(R.string.msg_preset_saved, label))
        }
        Popup.Library -> RenamePresets(library, { popup = null }) {
            session.rules = it
            popup = null
            page = 0
        }
        else -> Unit
    }
}

@Composable private fun RenamePreviewRow(item: Entry, row: RenameRow?, session: RenameSession) {
    var offset by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    fun shift(by: Int): Boolean {
        val index = session.entries.indexOf(item)
        if (index + by !in session.entries.indices) return false
        session.move(index, index + by)
        return true
    }
    val error = row?.error
    val changed = row?.changed == true
    val moveUpLabel = stringResource(R.string.a11y_move_up)
    val moveDownLabel = stringResource(R.string.a11y_move_down)
    Row(
        Modifier.fillMaxWidth().zIndex(if (dragging) 1f else 0f)
            .graphicsLayer { translationY = offset }
            .background(if (dragging) ferroColors.chrome.selectedItemContainer else colors.surface)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.name, fontSize = 14.sp, color = colors.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val tint = when {
                    error != null -> colors.error
                    changed -> colors.primary
                    else -> colors.onSurfaceVariant
                }
                Icon(if (error == null) Icons.AutoMirrored.Rounded.ArrowForward else Icons.Rounded.ErrorOutline,
                    null, Modifier.size(16.dp), tint = tint)
                Spacer(Modifier.width(6.dp))
                Text(row?.displayName ?: "…", fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                    color = tint, modifier = Modifier.testTag("new-${item.at.path}"))
            }
            if (error != null) Text(error.toUiText().asString(), color = colors.error, fontSize = 13.sp)
        }
        Icon(Icons.Rounded.DragHandle, stringResource(R.string.cd_reorder_item, item.name),
            Modifier.size(48.dp).semantics {
                customActions = listOf(
                    CustomAccessibilityAction(moveUpLabel) { shift(-1) },
                    CustomAccessibilityAction(moveDownLabel) { shift(1) }
                )
            }.pointerInput(item.at) {
                val distance = 72.dp.toPx()
                detectDragGestures(
                    onDragStart = { dragging = true },
                    onDragCancel = { offset = 0f; dragging = false },
                    onDragEnd = { offset = 0f; dragging = false }
                ) { change, amount ->
                    change.consume()
                    offset += amount.y
                    while (offset > distance / 2 && shift(1)) offset -= distance
                    while (offset < -distance / 2 && shift(-1)) offset += distance
                    offset = offset.coerceIn(-distance, distance)
                }
            }.padding(12.dp), tint = colors.onSurfaceVariant)
    }
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.outlineVariant)
}

@Composable private fun RenamePresets(library: RenameLibrary, close: () -> Unit, choose: (RenameRules) -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(R.string.rename_presets_title)) }, confirmButton = {
        TextButton(close) { Text(stringResource(R.string.action_close)) }
    }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (library.presets.isEmpty()) Text(stringResource(R.string.rename_presets_empty))
            library.presets.forEach { (label, rule) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f).clickable { choose(rule) }.padding(vertical = 14.dp),
                        fontWeight = FontWeight.Medium)
                    IconAction(Icons.Rounded.DeleteOutline, stringResource(R.string.cd_delete_preset, label)) {
                        library.preset(label, null)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(stringResource(R.string.rename_recent_title), fontWeight = FontWeight.Bold, color = colors.primary)
            if (library.history.isEmpty()) Text(stringResource(R.string.rename_history_empty), Modifier.padding(top = 12.dp))
            library.history.forEach { rule ->
                val search = if (rule.find.isEmpty()) "" else "\n${rule.find} → ${rule.replacement}"
                Text("${rule.name}.${rule.extension}$search",
                    Modifier.fillMaxWidth().clickable { choose(rule) }.padding(vertical = 12.dp),
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                HorizontalDivider(color = colors.outlineVariant)
            }
        }
    })
}
