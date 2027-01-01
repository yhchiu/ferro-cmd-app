package dev.ferro.commander

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ferro.commander.core.Entry
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull

class MainActivity : ComponentActivity() {
    private val model by viewModels<CommanderModel>()
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocaleManager.wrapContext(newBase))
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Night else Day) {
                Commander(model)
            }
        }
    }
    override fun onResume() {
        super.onResume()
        model.resume()
    }
}

enum class Menu {
    Places, Bookmarks, History, Add, Folder, File, Rename, Delete,
    Actions, Properties, Options, Sort, Zip, Unzip, Select, ExportList, UndoBatch, DownloadWarning, NameLines,
}

@Stable class Dialogs {
    var menu by mutableStateOf<Menu?>(null)
    var entries by mutableStateOf(emptyList<Entry>())
    fun show(which: Menu, items: List<Entry> = emptyList()) {
        entries = items
        menu = which
    }
}

@Composable fun Commander(vm: CommanderModel) {
    val dialogs = remember { Dialogs() }
    val messages = remember { SnackbarHostState() }
    val pane = vm.pane
    val context = LocalContext.current
    LaunchedEffect(vm, context) {
        vm.fileRequests.collect { context.sendFiles(it.entries, it.share) { vm.discardExports(it.entries) } }
    }
    LaunchedEffect(vm) {
        vm.notices.collect { messages.showSnackbar(it, duration = SnackbarDuration.Short) }
    }
    val batch = vm.batch
    if (batch != null) {
        BatchRenameScreen(vm, batch, dialogs, messages)
        FileDialogs(vm, dialogs)
        return
    }
    vm.viewer?.let {
        FileViewer(vm, it)
        return
    }
    val draft = vm.draft
    if (draft != null) {
        TextEditor(vm, draft, messages)
        FileDialogs(vm, dialogs)
        return
    }
    BackHandler(vm.selection.isNotEmpty() || pane.search || vm.parent(pane.folder) != null || vm.clipboard != null) {
        when {
            vm.selection.isNotEmpty() -> vm.selection = emptySet()
            pane.search -> vm.navigate(pane.folder)
            vm.parent(pane.folder) != null -> vm.navigate(vm.parent(pane.folder)!!)
            else -> vm.cancelPaste()
        }
    }
    Scaffold(
        containerColor = colors.surface,
        snackbarHost = { SnackbarHost(messages) },
        topBar = {
            Column(Modifier.statusBarsPadding()) {
                TopBar(vm, dialogs)
                if (pane.search) {
                    Row(Modifier.fillMaxWidth().clickable {
                        vm.update(pane.options.copy(contents = !pane.options.contents))
                    }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = pane.options.contents, onCheckedChange = {
                            vm.update(pane.options.copy(contents = it))
                        })
                        Text("搜尋 UTF-8 文字檔內容（略過大於 1 MiB 的檔案，ZIP 合計最多 16 MiB）。大檔請用分頁檢視搜尋。", fontSize = 13.sp)
                    }
                }
            }
        },
        bottomBar = { BottomBar(vm, dialogs) },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val wide = maxWidth >= 680.dp
            Column {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    vm.panes.forEachIndexed { index, p ->
                        val selected = index == vm.active
                        val fg by animateColorAsState(if (selected) colors.onPrimary else colors.onSurfaceVariant, label = "paneText")
                        val bg by animateColorAsState(if (selected) colors.primary else colors.surfaceContainer, label = "paneTab")
                        Surface(
                            onClick = { if (selected) dialogs.show(Menu.Places) else vm.activate(index) },
                            modifier = Modifier.weight(1f),
                            color = bg,
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 11.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Surface(shape = RoundedCornerShape(7.dp), color = fg.copy(alpha = .14f)) {
                                    Box(Modifier.size(27.dp), Alignment.Center) {
                                        Text(if (index == 0) "A" else "B", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = fg)
                                    }
                                }
                                Text(if (p.folder.root) vm.label(p.folder) else p.folder.name,
                                    Modifier.weight(1f).padding(horizontal = 8.dp), fontSize = 15.sp,
                                    color = fg, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (selected) Icon(Icons.Rounded.KeyboardArrowDown, "切換位置", Modifier.size(18.dp), tint = fg)
                            }
                        }
                    }
                }
                val scroll = vm.panes.map { p ->
                    val state = rememberLazyGridState()
                    LaunchedEffect(p.folder, p.options, vm.grid) { state.scrollToItem(0) }
                    state
                }
                if (wide) {
                    Row {
                        vm.panes.forEachIndexed { index, _ ->
                            if (index > 0) VerticalDivider(color = colors.outlineVariant)
                            Box(Modifier.weight(1f)) { Browser(vm, index, dialogs, scroll[index], sideBySide = true) }
                        }
                    }
                } else {
                    val pager = rememberPagerState(initialPage = vm.active) { vm.panes.size }
                    LaunchedEffect(vm.active, pager) {
                        if (pager.currentPage != vm.active) {
                            pager.animateScrollToPage(vm.active, animationSpec = tween(260))
                        }
                    }
                    // A drag can settle on the original page, including during a tab animation.
                    LaunchedEffect(pager) {
                        snapshotFlow { if (pager.isScrollInProgress) null else pager.settledPage }
                            .drop(1).filterNotNull().collect(vm::activate)
                    }
                    HorizontalPager(pager, Modifier.fillMaxSize()) { index ->
                        Browser(vm, index, dialogs, scroll[index], sideBySide = false)
                    }
                }
            }
        }
    }
    FileDialogs(vm, dialogs)
}

@Composable private fun TopBar(vm: CommanderModel, dialogs: Dialogs) {
    val p = vm.pane
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        when {
            vm.selection.isNotEmpty() -> {
                IconAction(Icons.Rounded.Close, "取消選取") { vm.selection = emptySet() }
                Text("已選取 ${vm.selection.size} 項", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 19.sp)
                SelectionButtons(vm, dialogs, vm.active, toolbar = false)
                IconAction(Icons.Rounded.MoreVert, "選取操作") { dialogs.show(Menu.Actions, vm.selected) }
            }
            p.search -> {
                val focus = remember { FocusRequester() }
                val keyboard = LocalFocusManager.current
                LaunchedEffect(p) { focus.requestFocus() }
                IconAction(Icons.AutoMirrored.Rounded.ArrowBack, "關閉搜尋") { vm.navigate(p.folder) }
                TextField(p.options.query, { vm.update(p.options.copy(query = it), debounce = true) },
                    Modifier.weight(1f).focusRequester(focus), singleLine = true,
                    placeholder = { Text("搜尋此處及子資料夾") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard.clearFocus() }),
                    colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent))
                IconAction(Icons.Rounded.Clear, "清除搜尋") { vm.update(p.options.copy(query = "")) }
            }
            else -> {
                Spacer(Modifier.width(11.dp))
                Image(painterResource(R.drawable.ic_launcher), null, Modifier.size(34.dp))
                Text("Ferro Commander", Modifier.weight(1f).padding(start = 10.dp), fontSize = 21.sp, letterSpacing = (-.65).sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconAction(Icons.Rounded.Search, "搜尋") { p.search = true }
                IconAction(Icons.Rounded.MoreVert, "更多選項") { dialogs.show(Menu.Options) }
            }
        }
    }
}

@Composable private fun RowScope.Tool(icon: ImageVector, label: String, danger: Boolean = false, click: () -> Unit) {
    val fg = if (danger) colors.error else colors.onSurface
    Column(
        Modifier.weight(1f).clickable(onClick = click).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, null, Modifier.size(23.dp), tint = fg)
        Text(label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable private fun BottomBar(vm: CommanderModel, dialogs: Dialogs) {
    val pending = vm.clipboard
    val archive = vm.archive(vm.pane.folder)
    Surface(color = colors.surfaceContainerLow) {
        Column(Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = colors.outlineVariant)
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                when {
                    vm.selection.isNotEmpty() -> {
                        val entries = vm.selected
                        Tool(Icons.Rounded.ContentCopy, "複製") { vm.prepare(entries, false) }
                        if (archive == null) Tool(Icons.AutoMirrored.Rounded.DriveFileMove, "移動") { vm.prepare(entries, true) }
                        if (entries.size == 1 && vm.store[entries.first().at].supportsMove) Tool(Icons.Rounded.DriveFileRenameOutline, "重新命名") { dialogs.show(Menu.Rename, entries) }
                        else if (entries.none { it.directory }) Tool(Icons.Rounded.Share, "分享") { vm.sendFiles(entries, true) }
                        if (archive == null) Tool(Icons.Rounded.DeleteOutline, "刪除", true) { dialogs.show(Menu.Delete, entries) }
                        Tool(Icons.Rounded.MoreHoriz, "更多") { dialogs.show(Menu.Actions, entries) }
                    }
                    pending != null -> {
                        IconAction(Icons.Rounded.Close, "取消貼上", action = vm::cancelPaste)
                        Text((if (pending.move) "移動" else "複製") + " ${pending.entries.size} 項",
                            Modifier.weight(1f), fontWeight = FontWeight.Medium)
                        if (archive == null) IconAction(Icons.Rounded.CreateNewFolder, "新增資料夾") { dialogs.show(Menu.Folder) }
                        else IconAction(Icons.Rounded.Dns, "切換目的地") { dialogs.show(Menu.Places) }
                        Button(onClick = { vm.paste() }, enabled = vm.pane.error == null && archive == null,
                            modifier = Modifier.padding(vertical = 6.dp, horizontal = 6.dp)) { Text("貼到這裡") }
                    }
                    else -> {
                        Tool(Icons.Rounded.Dns, "位置") { dialogs.show(Menu.Places) }
                        Tool(Icons.Rounded.StarOutline, "書籤") { dialogs.show(Menu.Bookmarks) }
                        Tool(Icons.Rounded.History, "歷程") { dialogs.show(Menu.History) }
                        Tool(Icons.Rounded.Refresh, "重新整理") { vm.refresh() }
                        if (archive != null) {
                            if (!archive.base.readOnly) Tool(Icons.Rounded.Unarchive, "全部解壓") {
                                dialogs.show(Menu.Unzip, listOf(archive.archive))
                            } else Tool(Icons.Rounded.Close, "離開 ZIP") { vm.navigate(archive.archive.at.parent!!) }
                        } else FilledIconButton({ dialogs.show(Menu.Add) }, Modifier.padding(horizontal = 10.dp).size(52.dp),
                            shape = RoundedCornerShape(17.dp)) { Icon(Icons.Rounded.Add, "新增", Modifier.size(28.dp)) }
                    }
                }
            }
        }
    }
}
