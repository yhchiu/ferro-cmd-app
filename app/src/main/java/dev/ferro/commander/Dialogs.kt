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
    vm.work?.let { job ->
        AlertDialog(onDismissRequest = {}, title = { Text("正在${job.title}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(job.current, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (job.bytes > 0) Text(bytes(job.bytes))
                }
            }, confirmButton = { TextButton(vm::cancel) { Text("取消") } })
    }

    if (vm.work == null) vm.recovery.firstOrNull()?.let { item ->
        val restore = item.original != null
        val dismiss = { vm.recovery = emptyList<PendingFile>() }
        AlertDialog(onDismissRequest = dismiss,
            title = { Text(if (restore) "復原改名中的原件" else "刪除未完成的輸出？") },
            text = { Text("暫存檔　${vm.display(item.temp)}\n原定路徑　${vm.display(item.target)}\n請先確認檔案，刪除後無法復原。") },
            confirmButton = { TextButton({ vm.recover(item) }) { Text(if (restore) "復原" else "刪除") } },
            dismissButton = {
                TextButton({ vm.recovery = vm.recovery.drop(1) }) { Text("略過") }
                TextButton(dismiss) { Text("關閉") }
            })
        return
    }
    val menu = dialogs.menu ?: return
    val entries = dialogs.entries
    val one = entries.singleOrNull()
    val close = { dialogs.menu = null }
    val go = { at: Location -> close(); vm.navigate(at) }
    val title = when (menu) {
        Menu.NameLines -> "檔名顯示行數"
        Menu.Zip -> "壓縮成 ZIP"
        Menu.Unzip -> "解壓縮至新資料夾"
        Menu.Places -> "儲存位置"
        Menu.History -> "瀏覽歷程"
        Menu.Bookmarks -> "書籤"
        Menu.Options -> "更多選項"
        Menu.DownloadWarning -> "下載警告門檻"
        Menu.Add -> "新增項目"
        Menu.Folder -> "新增資料夾"
        Menu.File -> "新增檔案"
        Menu.Rename -> "重新命名"
        Menu.Delete -> "永久刪除"
        Menu.Sort -> "排序方式"
        Menu.Select -> "進階選取"
        Menu.ExportList -> "產生清單"
        Menu.UndoBatch -> "復原批次重新命名"
        Menu.Properties -> "詳細資訊"
        Menu.Actions -> one?.name ?: "已選取 ${entries.size} 項"
    }
    when (menu) {
        Menu.NameLines -> AlertDialog(onDismissRequest = close, title = { Text(title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (count in 1..5) {
                        Row(Modifier.fillMaxWidth().clickable { vm.changeNameLines(count); close() }.heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(vm.nameLines == count, onClick = null)
                            Text("$count 行", Modifier.padding(start = 12.dp))
                        }
                    }
                }
            }, confirmButton = { TextButton(close) { Text("取消") } })
        Menu.DownloadWarning -> DownloadWarningDialog(vm, close)
        Menu.UndoBatch -> AlertDialog(onDismissRequest = close, title = { Text(title) },
            text = { Text("要復原上一次批次重新命名嗎？若檔案已變更或原名已被占用，將停止復原。") },
            confirmButton = { TextButton({ close(); vm.undoBatch() }) { Text("復原") } },
            dismissButton = { TextButton(close) { Text("取消") } })
        Menu.Select -> SelectionDialog(vm, close)
        Menu.ExportList -> FileListDialog(vm, entries, close)
        Menu.Zip -> {
            var external by rememberSaveable { mutableStateOf(false) }
            NameDialog(title, (one?.name ?: "Archive") + ".zip", close, extra = {
                Text("內建整包解壓與驗證上限為 2 GiB，最多 10,000 項、64 層。")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(external, { external = it })
                    Text("允許超過 2 GiB，由其他工具解壓")
                }
            }) {
                close()
                vm.zip(entries, it, external)
            }
        }
        Menu.Unzip -> if (one != null) NameDialog(title, one.name.dropLast(4).ifBlank { "Archive" }, close) {
            close()
            vm.unzip(one, it)
        }
        Menu.Folder, Menu.File, Menu.Rename -> NameDialog(title, one?.name ?: "", close) { value ->
            close()
            if (one != null) vm.rename(one, value) else vm.create(value, menu == Menu.Folder)
        }
        Menu.Delete -> AlertDialog(onDismissRequest = close, title = { Text(title) },
            text = {
                val name = one?.let { "「${it.name}」" } ?: "這 ${entries.size} 個項目"
                Text("確定刪除$name？資料夾內的所有檔案也會一併刪除，這項操作無法復原。")
            },
            confirmButton = { TextButton({ close(); vm.delete(entries) }) { Text("永久刪除", color = colors.error) } },
            dismissButton = { TextButton(close) { Text("取消") } })
        Menu.Properties -> if (one != null) AlertDialog(onDismissRequest = close, title = { Text(title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    EntryIcon(vm, one, 48.dp)
                    Text(one.name, fontWeight = FontWeight.Bold)
                    Text(vm.display(one.at))
                    Text(if (one.directory) "資料夾" else "${bytes(one.size)}  ·  ${one.size} 位元組")
                    Text("修改時間  ${dateText(one.modified)}")
                }
            }, confirmButton = { TextButton(close) { Text("關閉") } })
        else -> ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.surface) {
            Text(title, Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp), maxLines = 2,
                overflow = TextOverflow.Ellipsis, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
                when (menu) {
                    Menu.Add -> {
                        Choice(Icons.Rounded.CreateNewFolder, "新增資料夾") { dialogs.show(Menu.Folder) }
                        Choice(Icons.AutoMirrored.Rounded.NoteAdd, "新增檔案") { dialogs.show(Menu.File) }
                        Choice(Icons.Rounded.FileDownload, "匯入檔案", "從系統檔案選擇器複製到目前位置") {
                            close()
                            picker.launch(arrayOf("*/*"))
                        }
                    }
                    Menu.Actions -> {
                        val readOnly = entries.any { vm.store[it.at].readOnly }
                        if (entries.isNotEmpty() && entries.all { vm.store[it.at].supportsMove }) {
                            Choice(Icons.Rounded.DriveFileRenameOutline, "批次重新命名") {
                                close()
                                vm.batch = RenameSession(entries)
                            }
                        }
                        if (one != null && !one.directory && vm.store[one.at] is ArchiveStorage) {
                            val source = vm.store[one.at] as ArchiveStorage
                            val mode = if (source.canSeek(one.at)) "Stored 可定位串流" else "需循序解壓"
                            val limit = try {
                                source.checkRead(one.at)
                                "可解壓或下載，另受空間及快取上限限制"
                            } catch (_: StorageError) { "超出安全限制或格式不支援，無法解壓或下載" }
                            Text("$mode · $limit", Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodySmall)
                        }
                        Choice(Icons.Rounded.ContentCopy, "複製到另一個窗格") { close(); vm.prepare(entries, false) }
                        if (!readOnly) {
                            Choice(Icons.AutoMirrored.Rounded.DriveFileMove, "移動到另一個窗格") { close(); vm.prepare(entries, true) }
                            Choice(Icons.Rounded.FolderZip, "壓縮成 ZIP") { dialogs.show(Menu.Zip, entries) }
                        }
                        Choice(Icons.AutoMirrored.Rounded.List, "產生清單") { dialogs.show(Menu.ExportList, entries) }
                        if (one != null) {
                            if (!one.directory) {
                                if (ArchiveStorage.supports(one)) Choice(Icons.Rounded.FolderZip, "瀏覽壓縮檔") {
                                    close()
                                    vm.browse(one)
                                }
                                if (ArchiveStorage.supports(one)) Choice(Icons.Rounded.Check, "驗證 ZIP 完整性",
                                    "逐項檢查 CRC，會讀取整包內容，上限 2 GiB") {
                                    close()
                                    vm.verifyZip(one)
                                }
                                if (!readOnly && one.extension == "zip") Choice(Icons.Rounded.Unarchive, "解壓縮") {
                                    dialogs.show(Menu.Unzip, entries)
                                }
                                if (vm.store[one.at].canSeek(one.at)) {
                                    Choice(Icons.AutoMirrored.Rounded.List, "分頁檢視", "文字、十六進位、跳到檔尾與搜尋") {
                                        close()
                                        vm.viewer = one
                                    }
                                }
                                if (one.size <= TEXT_LIMIT) {
                                    Choice(Icons.Rounded.EditNote, if (readOnly) "預覽文字" else "編輯文字") { close(); vm.edit(one.at) }
                                } else if (!vm.store[one.at].canSeek(one.at)) {
                                    Text("無法定位，請先複製或解壓至本機再分頁檢視", Modifier.padding(horizontal = 24.dp))
                                }
                                Choice(Icons.AutoMirrored.Rounded.OpenInNew, "使用其他應用程式開啟") {
                                    close()
                                    vm.sendFiles(entries, false)
                                }
                                val source = vm.store[one.at]
                                if (source !is LocalStorage && source.canSeek(one.at)) {
                                    Choice(Icons.Rounded.CloudDownload, "下載後開啟") {
                                        close()
                                        vm.sendFiles(entries, false, forceCopy = true)
                                    }
                                }
                            }
                            if (vm.store[one.at].supportsMove) Choice(Icons.Rounded.DriveFileRenameOutline,
                                "重新命名") { dialogs.show(Menu.Rename, entries) }
                            if (one.directory && !readOnly) Choice(Icons.Rounded.StarOutline,
                                if (one.at in vm.bookmarks) "移除書籤" else "加入書籤") { close(); vm.bookmark(one.at) }
                            Choice(Icons.Rounded.Info, "詳細資訊") { dialogs.show(Menu.Properties, entries) }
                        }
                        if (entries.none { it.directory }) Choice(Icons.Rounded.Share, "分享") {
                            close()
                            vm.sendFiles(entries, true)
                        }
                        if (!readOnly) Choice(Icons.Rounded.DeleteOutline, "刪除", danger = true) { dialogs.show(Menu.Delete, entries) }
                    }
                    Menu.Places -> {
                        vm.store.sources.filterIsInstance<LocalStorage>().forEach { source ->
                            val icon = when (source.id) {
                                PRIVATE -> Icons.Rounded.Lock
                                INTERNAL -> Icons.Rounded.PhoneAndroid
                                else -> Icons.Rounded.SdCard
                            }
                            val hint = if (source.id == PRIVATE) "移除應用程式時會一併刪除" else null
                            Choice(icon, source.label, hint) { go(source.root) }
                        }
                        if (!vm.hasAccess) Choice(Icons.Rounded.PhoneAndroid, "允許檔案存取") { close(); ctx.requestAccess() }
                        NetworkPlaces(vm, close)
                        if (vm.hasAccess) {
                            HorizontalDivider(color = colors.outlineVariant)
                            listOf(
                                Triple("Download", "下載", Icons.Rounded.Download),
                                Triple("Documents", "文件", Icons.Rounded.Description),
                                Triple("DCIM", "相機", Icons.Rounded.PhotoCamera),
                                Triple("Pictures", "圖片", Icons.Rounded.Image),
                                Triple("Music", "音樂", Icons.Rounded.MusicNote),
                                Triple("Movies", "影片", Icons.Rounded.Movie),
                            ).forEach { (dir, label, quick) ->
                                Choice(quick, label) { go(Location(INTERNAL, dir)) }
                            }
                        }
                    }
                    Menu.Bookmarks, Menu.History -> {
                        val bookmarks = menu == Menu.Bookmarks
                        val paths = if (bookmarks) vm.bookmarks else vm.pane.history
                        if (paths.isEmpty()) Text(if (bookmarks) "點選路徑旁的星號，即可加入書籤。" else "這個窗格尚無瀏覽歷程。",
                            Modifier.padding(horizontal = 24.dp, vertical = 20.dp))
                        paths.forEach { at ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) {
                                    Choice(if (bookmarks) Icons.Rounded.Star else Icons.Rounded.History,
                                        at.name.ifEmpty { vm.label(at) }, if (at.root) null else vm.display(at)) { go(at) }
                                }
                                if (bookmarks) IconAction(Icons.Rounded.Close, "移除書籤") { vm.bookmark(at) }
                            }
                        }
                    }
                    Menu.Options -> {
                        val options = vm.pane.options
                        vm.archive(vm.pane.folder)?.let { archive ->
                            Choice(Icons.Rounded.Check, "驗證 ZIP 完整性", "逐項檢查 CRC，會讀取整包內容，上限 2 GiB") {
                                close()
                                vm.verifyZip(archive.archive)
                            }
                        }
                        Choice(Icons.Rounded.TextFields, "檔名顯示行數", "清單與格狀最多 ${vm.nameLines} 行") {
                            dialogs.show(Menu.NameLines)
                        }
                        Choice(Icons.Rounded.Restore, "檢查中斷作業") { close(); vm.inspectRecovery() }
                        if (vm.renameLibrary.canUndo) Choice(Icons.AutoMirrored.Rounded.Undo, "復原批次重新命名") {
                            dialogs.show(Menu.UndoBatch)
                        }
                        Choice(Icons.Rounded.Visibility, if (options.hidden) "隱藏點開頭的檔案" else "顯示隱藏檔案") {
                            close()
                            vm.update(options.copy(hidden = !options.hidden))
                        }
                        Choice(Icons.Rounded.SelectAll, "全選") { close(); vm.toggleAll() }
                        Choice(Icons.Rounded.FilterAlt, "進階選取") { dialogs.show(Menu.Select) }
                        Choice(Icons.AutoMirrored.Rounded.CompareArrows, "在另一個窗格開啟目前位置") {
                            close()
                            vm.navigate(vm.pane.folder, vm.panes[1 - vm.active])
                        }
                        Choice(Icons.Rounded.CloudDownload, "下載警告門檻",
                            if (vm.warningMb == 0) "每次下載前詢問" else "超過 ${vm.warningMb} MB 時詢問") {
                            dialogs.show(Menu.DownloadWarning)
                        }
                        Choice(Icons.Rounded.AdminPanelSettings, "管理檔案存取權限") { close(); ctx.requestAccess() }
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
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().focusRequester(focus), label = { Text("名稱") },
                    singleLine = true, isError = name.isNotEmpty() && !valid,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (valid) confirm(name) }))
                extra()
            }
        }, confirmButton = { TextButton({ confirm(name) }, enabled = valid) { Text("確定") } },
        dismissButton = { TextButton(close) { Text("取消") } })
}
