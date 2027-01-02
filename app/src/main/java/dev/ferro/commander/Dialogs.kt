package dev.ferro.commander

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ferro.commander.core.*

@Composable internal fun Choice(
    icon: ImageVector, title: String, detail: String? = null, danger: Boolean = false, onClick: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 55.dp)
        .padding(horizontal = 24.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (danger) colors.error else colors.primary)
        Column(Modifier.weight(1f).padding(start = 18.dp)) {
            Text(title, color = if (danger) colors.error else colors.onSurface, fontSize = 16.sp)
            if (detail != null) Text(detail, color = colors.onSurfaceVariant, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun FileDialogs(vm: CommanderModel, dialogs: Dialogs) {
    val ctx = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.import(it) }
    vm.picture?.let { image ->
        ImagePreview(image) { vm.picture = null }
        return
    }
    vm.login?.let { login ->
        key(login) { RemoteDialog(vm, login) }
        return
    }
    vm.downloadRequest?.let { request ->
        DownloadDialog(request, vm.warningMb)
        return
    }
    val request = vm.conflict
    if (request != null) {
        key(request) { ConflictDialog(vm, request) }
        return
    }
    vm.unplayable?.takeIf { vm.work == null }?.let { item ->
        val dismiss = { vm.unplayable = null }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(stringResource(R.string.stream_unplayable_title)) },
            text = { Text(stringResource(R.string.stream_unplayable_detail, item.name)) },
            confirmButton = {
                Button({ dismiss(); vm.sendFiles(listOf(item), false, forceCopy = true) }) {
                    Text(stringResource(R.string.action_download_and_open))
                }
            },
            dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.action_close)) } },
        )
        return
    }
    vm.work?.let { job ->
        AlertDialog(onDismissRequest = {}, title = { Text(job.title.asString()) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(job.current, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (job.bytes > 0) Text(bytes(job.bytes))
                }
            }, confirmButton = { TextButton(vm::cancel) { Text(stringResource(R.string.action_cancel)) } })
    }

    if (vm.work == null) vm.recovery.firstOrNull()?.let { item ->
        val restore = item.original != null
        val dismiss = { vm.recovery = emptyList<PendingFile>() }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(stringResource(if (restore) R.string.recovery_restore_title else R.string.recovery_delete_title)) },
            text = { Text(stringResource(R.string.recovery_detail, vm.display(item.temp).asString(), vm.display(item.target).asString())) },
            confirmButton = {
                TextButton({ vm.recover(item) }) {
                    Text(stringResource(if (restore) R.string.action_restore else R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton({ vm.recovery = vm.recovery.drop(1) }) { Text(stringResource(R.string.action_skip)) }
                TextButton(dismiss) { Text(stringResource(R.string.action_close)) }
            },
        )
        return
    }
    val menu = dialogs.menu ?: return
    val entries = dialogs.entries
    val one = entries.singleOrNull()
    val close = { dialogs.menu = null }
    val go = { at: Location -> close(); vm.navigate(at) }
    val title = when (menu) {
        Menu.NameLines -> stringResource(R.string.menu_name_lines)
        Menu.Zip -> stringResource(R.string.menu_compress_zip)
        Menu.Unzip -> stringResource(R.string.menu_extract_to_folder)
        Menu.Places -> stringResource(R.string.menu_storage_locations)
        Menu.History -> stringResource(R.string.menu_browse_history)
        Menu.Bookmarks -> stringResource(R.string.menu_bookmarks)
        Menu.Options -> stringResource(R.string.menu_more_options)
        Menu.DownloadWarning -> stringResource(R.string.menu_download_warning)
        Menu.Add -> stringResource(R.string.menu_add_item)
        Menu.Folder -> stringResource(R.string.menu_new_folder)
        Menu.File -> stringResource(R.string.menu_new_file)
        Menu.Rename -> stringResource(R.string.menu_rename)
        Menu.Delete -> stringResource(R.string.menu_delete_permanently)
        Menu.Sort -> stringResource(R.string.menu_sort_order)
        Menu.Select -> stringResource(R.string.menu_advanced_select)
        Menu.ExportList -> stringResource(R.string.menu_export_list)
        Menu.UndoBatch -> stringResource(R.string.menu_undo_batch_rename)
        Menu.Properties -> stringResource(R.string.menu_properties)
        Menu.Actions -> one?.name ?: pluralStringResource(R.plurals.selected_count, entries.size, entries.size)
    }
    when (menu) {
        Menu.NameLines -> AlertDialog(onDismissRequest = close, title = { Text(title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (count in 1..5) {
                        Row(Modifier.fillMaxWidth().clickable { vm.changeNameLines(count); close() }.heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(vm.nameLines == count, onClick = null)
                            Text(pluralStringResource(R.plurals.name_lines_option, count, count), Modifier.padding(start = 12.dp))
                        }
                    }
                }
            }, confirmButton = { TextButton(close) { Text(stringResource(R.string.action_cancel)) } })
        Menu.DownloadWarning -> DownloadWarningDialog(vm, close)
        Menu.UndoBatch -> AlertDialog(onDismissRequest = close, title = { Text(title) },
            text = { Text(stringResource(R.string.undo_batch_confirm)) },
            confirmButton = { TextButton({ close(); vm.undoBatch() }) { Text(stringResource(R.string.action_undo)) } },
            dismissButton = { TextButton(close) { Text(stringResource(R.string.action_cancel)) } })
        Menu.Select -> SelectionDialog(vm, close)
        Menu.ExportList -> FileListDialog(vm, entries, close)
        Menu.Zip -> {
            var external by rememberSaveable { mutableStateOf(false) }
            val defaultArchive = stringResource(R.string.default_archive_name)
            NameDialog(title, (one?.name ?: defaultArchive) + ".zip", close, extra = {
                Text(stringResource(R.string.zip_limit_notice))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(external, { external = it })
                    Text(stringResource(R.string.zip_allow_external))
                }
            }) {
                close()
                vm.zip(entries, it, external)
            }
        }
        Menu.Unzip -> if (one != null) {
            val defaultArchive = stringResource(R.string.default_archive_name)
            NameDialog(title, one.name.dropLast(4).ifBlank { defaultArchive }, close) {
                close()
                vm.unzip(one, it)
            }
        }
        Menu.Folder, Menu.File, Menu.Rename -> NameDialog(title, one?.name ?: "", close) { value ->
            close()
            if (one != null) vm.rename(one, value) else vm.create(value, menu == Menu.Folder)
        }
        Menu.Delete -> AlertDialog(onDismissRequest = close, title = { Text(title) },
            text = {
                Text(
                    if (one != null) stringResource(R.string.delete_confirm_single, one.name)
                    else pluralStringResource(R.plurals.delete_confirm_multiple, entries.size, entries.size)
                )
            },
            confirmButton = {
                TextButton({ close(); vm.delete(entries) }) {
                    Text(stringResource(R.string.action_delete_permanently), color = colors.error)
                }
            },
            dismissButton = { TextButton(close) { Text(stringResource(R.string.action_cancel)) } })
        Menu.Properties -> if (one != null) AlertDialog(onDismissRequest = close, title = { Text(title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    EntryIcon(vm, one, 48.dp)
                    Text(one.name, fontWeight = FontWeight.Bold)
                    Text(vm.display(one.at).asString())
                    Text(
                        if (one.directory) stringResource(R.string.file_type_folder)
                        else stringResource(R.string.properties_file_size, bytes(one.size), numberText(one.size))
                    )
                    Text(stringResource(R.string.properties_modified, dateText(one.modified)))
                }
            }, confirmButton = { TextButton(close) { Text(stringResource(R.string.action_close)) } })
        else -> ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.surface) {
            Text(title, Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp), maxLines = 2,
                overflow = TextOverflow.Ellipsis, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
                when (menu) {
                    Menu.Add -> {
                        Choice(Icons.Rounded.CreateNewFolder, stringResource(R.string.menu_new_folder)) { dialogs.show(Menu.Folder) }
                        Choice(Icons.AutoMirrored.Rounded.NoteAdd, stringResource(R.string.menu_new_file)) { dialogs.show(Menu.File) }
                        Choice(Icons.Rounded.FileDownload, stringResource(R.string.action_import_files),
                            stringResource(R.string.action_import_files_hint)) {
                            close()
                            picker.launch(arrayOf("*/*"))
                        }
                    }
                    Menu.Actions -> {
                        val readOnly = entries.any { vm.store[it.at].readOnly }
                        if (entries.isNotEmpty() && entries.all { vm.store[it.at].supportsMove }) {
                            Choice(Icons.Rounded.DriveFileRenameOutline, stringResource(R.string.action_batch_rename)) {
                                close()
                                vm.batch = RenameSession(entries)
                            }
                        }
                        if (one != null && !one.directory && vm.store[one.at] is ArchiveStorage) {
                            val source = vm.store[one.at] as ArchiveStorage
                            val mode = stringResource(
                                if (source.canSeek(one.at)) R.string.archive_mode_stored else R.string.archive_mode_sequential
                            )
                            val readable = try {
                                source.checkRead(one.at)
                                true
                            } catch (_: StorageError) { false }
                            val limit = stringResource(
                                if (readable) R.string.archive_status_readable else R.string.archive_status_unreadable
                            )
                            Text(stringResource(R.string.archive_info_format, mode, limit),
                                Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodySmall)
                        }
                        Choice(Icons.Rounded.ContentCopy, stringResource(R.string.action_copy_to_other_pane)) { close(); vm.prepare(entries, false) }
                        if (!readOnly) {
                            Choice(Icons.AutoMirrored.Rounded.DriveFileMove, stringResource(R.string.action_move_to_other_pane)) { close(); vm.prepare(entries, true) }
                            Choice(Icons.Rounded.FolderZip, stringResource(R.string.menu_compress_zip)) { dialogs.show(Menu.Zip, entries) }
                        }
                        Choice(Icons.AutoMirrored.Rounded.List, stringResource(R.string.menu_export_list)) { dialogs.show(Menu.ExportList, entries) }
                        if (one != null) {
                            if (!one.directory) {
                                if (ArchiveStorage.supports(one)) Choice(Icons.Rounded.FolderZip, stringResource(R.string.action_browse_archive)) {
                                    close()
                                    vm.browse(one)
                                }
                                if (ArchiveStorage.supports(one)) Choice(Icons.Rounded.Check, stringResource(R.string.action_verify_zip),
                                    stringResource(R.string.action_verify_zip_hint)) {
                                    close()
                                    vm.verifyZip(one)
                                }
                                if (!readOnly && one.extension == "zip") Choice(Icons.Rounded.Unarchive, stringResource(R.string.action_extract)) {
                                    dialogs.show(Menu.Unzip, entries)
                                }
                                if (vm.store[one.at].canSeek(one.at)) {
                                    Choice(Icons.AutoMirrored.Rounded.List, stringResource(R.string.action_paged_viewer),
                                        stringResource(R.string.action_paged_viewer_hint)) {
                                        close()
                                        vm.viewer = one
                                    }
                                }
                                if (one.size <= TEXT_LIMIT) {
                                    Choice(Icons.Rounded.EditNote,
                                        stringResource(if (readOnly) R.string.action_preview_text else R.string.action_edit_text)) {
                                        close()
                                        vm.edit(one.at)
                                    }
                                } else if (!vm.store[one.at].canSeek(one.at)) {
                                    Text(stringResource(R.string.viewer_non_seekable_hint), Modifier.padding(horizontal = 24.dp))
                                }
                                Choice(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.action_open_with)) {
                                    close()
                                    vm.sendFiles(entries, false)
                                }
                                val source = vm.store[one.at]
                                if (source !is LocalStorage && source.canSeek(one.at)) {
                                    Choice(Icons.Rounded.CloudDownload, stringResource(R.string.action_download_and_open)) {
                                        close()
                                        vm.sendFiles(entries, false, forceCopy = true)
                                    }
                                }
                            }
                            if (vm.store[one.at].supportsMove) Choice(Icons.Rounded.DriveFileRenameOutline,
                                stringResource(R.string.action_rename)) { dialogs.show(Menu.Rename, entries) }
                            if (one.directory && !readOnly) Choice(Icons.Rounded.StarOutline,
                                stringResource(if (one.at in vm.bookmarks) R.string.cd_remove_bookmark else R.string.cd_add_bookmark)) {
                                close()
                                vm.bookmark(one.at)
                            }
                            Choice(Icons.Rounded.Info, stringResource(R.string.menu_properties)) { dialogs.show(Menu.Properties, entries) }
                        }
                        if (entries.none { it.directory }) Choice(Icons.Rounded.Share, stringResource(R.string.action_share)) {
                            close()
                            vm.sendFiles(entries, true)
                        }
                        if (!readOnly) Choice(Icons.Rounded.DeleteOutline, stringResource(R.string.action_delete), danger = true) {
                            dialogs.show(Menu.Delete, entries)
                        }
                    }
                    Menu.Places -> {
                        vm.store.sources.filterIsInstance<LocalStorage>().forEach { source ->
                            val icon = when (source.id) {
                                PRIVATE -> Icons.Rounded.Lock
                                INTERNAL -> Icons.Rounded.PhoneAndroid
                                else -> Icons.Rounded.SdCard
                            }
                            val hint = if (source.id == PRIVATE) stringResource(R.string.storage_private_hint) else null
                            Choice(icon, vm.label(source.root).asString(), hint) { go(source.root) }
                        }
                        if (!vm.hasAccess) Choice(Icons.Rounded.PhoneAndroid, stringResource(R.string.empty_allow_access)) {
                            close()
                            ctx.requestAccess()
                        }
                        NetworkPlaces(vm, close)
                        if (vm.hasAccess) {
                            HorizontalDivider(color = colors.outlineVariant)
                            listOf(
                                Triple("Download", R.string.quick_downloads, Icons.Rounded.Download),
                                Triple("Documents", R.string.quick_documents, Icons.Rounded.Description),
                                Triple("DCIM", R.string.quick_camera, Icons.Rounded.PhotoCamera),
                                Triple("Pictures", R.string.quick_pictures, Icons.Rounded.Image),
                                Triple("Music", R.string.quick_music, Icons.Rounded.MusicNote),
                                Triple("Movies", R.string.quick_movies, Icons.Rounded.Movie),
                            ).forEach { (dir, labelRes, quick) ->
                                Choice(quick, stringResource(labelRes)) { go(Location(INTERNAL, dir)) }
                            }
                        }
                    }
                    Menu.Bookmarks, Menu.History -> {
                        val bookmarks = menu == Menu.Bookmarks
                        val paths = if (bookmarks) vm.bookmarks else vm.pane.history
                        if (paths.isEmpty()) Text(
                            stringResource(if (bookmarks) R.string.bookmarks_empty_hint else R.string.history_empty_hint),
                            Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                        )
                        paths.forEach { at ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) {
                                    Choice(
                                        if (bookmarks) Icons.Rounded.Star else Icons.Rounded.History,
                                        at.name.ifEmpty { vm.label(at).asString() },
                                        if (at.root) null else vm.display(at).asString(),
                                    ) { go(at) }
                                }
                                if (bookmarks) IconAction(Icons.Rounded.Close, stringResource(R.string.cd_remove_bookmark)) {
                                    vm.bookmark(at)
                                }
                            }
                        }
                    }
                    Menu.Options -> {
                        val options = vm.pane.options
                        Choice(Icons.Rounded.Settings, stringResource(R.string.menu_settings),
                            stringResource(R.string.menu_settings_hint)) {
                            close()
                            vm.settingsOpen = true
                        }
                        HorizontalDivider(color = colors.outlineVariant)
                        vm.archive(vm.pane.folder)?.let { archive ->
                            Choice(Icons.Rounded.Check, stringResource(R.string.action_verify_zip),
                                stringResource(R.string.action_verify_zip_hint)) {
                                close()
                                vm.verifyZip(archive.archive)
                            }
                        }
                        Choice(Icons.Rounded.Restore, stringResource(R.string.action_check_interrupted)) { close(); vm.inspectRecovery() }
                        if (vm.renameLibrary.canUndo) Choice(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.menu_undo_batch_rename)) {
                            dialogs.show(Menu.UndoBatch)
                        }
                        Choice(Icons.Rounded.Visibility,
                            stringResource(if (options.hidden) R.string.action_hide_hidden_files else R.string.action_show_hidden_files)) {
                            close()
                            vm.update(options.copy(hidden = !options.hidden))
                        }
                        Choice(Icons.Rounded.SelectAll, stringResource(R.string.action_select_all)) { close(); vm.toggleAll() }
                        Choice(Icons.Rounded.FilterAlt, stringResource(R.string.menu_advanced_select)) { dialogs.show(Menu.Select) }
                        Choice(Icons.AutoMirrored.Rounded.CompareArrows, stringResource(R.string.action_open_in_other_pane)) {
                            close()
                            vm.navigate(vm.pane.folder, vm.panes[1 - vm.active])
                        }
                    }
                    Menu.Sort -> {
                        val options = vm.pane.options
                        Order.entries.forEach { order ->
                            Choice(if (options.order == order) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                stringResource(order.labelRes())) { close(); vm.update(options.copy(order = order)) }
                        }
                    }
                    else -> Unit
                }
            }
        }
    }
}

@Composable fun NameDialog(title: String, initial: String, close: () -> Unit,
                           extra: @Composable () -> Unit = {}, confirm: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    val valid = runCatching { Location("check").child(name) }.isSuccess
    AlertDialog(onDismissRequest = close, title = { Text(title) },
        text = {
            LaunchedEffect(Unit) { focus.requestFocus() }
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().focusRequester(focus),
                    label = { Text(stringResource(R.string.field_name)) },
                    singleLine = true, isError = name.isNotEmpty() && !valid,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (valid) confirm(name) }))
                extra()
            }
        }, confirmButton = { TextButton({ confirm(name) }, enabled = valid) { Text(stringResource(R.string.action_ok)) } },
        dismissButton = { TextButton(close) { Text(stringResource(R.string.action_cancel)) } })
}
