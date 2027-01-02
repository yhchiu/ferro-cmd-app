package dev.ferro.commander

import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ferro.commander.core.Entry
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull

class MainActivity : ComponentActivity() {
    internal lateinit var model: CommanderModel
        private set
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocaleManager.wrapContext(newBase))
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        model = Background.attach(this)
        enableEdgeToEdge()
        setContent {
            FerroTheme(model.theme) {
                val dark = ferroColors.isDark
                DisposableEffect(dark) {
                    val style = if (dark) SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    else SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                    onDispose {}
                }
                Commander(model)
            }
        }
    }
    override fun onResume() {
        super.onResume()
        model.resume()
    }
    override fun onStart() {
        super.onStart()
        Background.shown()
    }
    override fun onStop() {
        super.onStop()
        model.left()
        Background.changed()
    }
    override fun onDestroy() {
        super.onDestroy()
        Background.detach(this)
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
    val notifications = rememberNotificationPermission()
    val files = vm.fileRequest
    LaunchedEffect(files, context) {
        if (files == null) return@LaunchedEffect
        if (StreamFiles.issued(files.entries.first())) notifications.ask()
        vm.filesSent()
        context.sendFiles(files.entries, files.share) { vm.discardExports(files.entries) }
    }
    LaunchedEffect(vm.lasting, context) { if (vm.lasting) notifications.ask() }
    LaunchedEffect(vm, context) {
        vm.notices.collect { messages.showSnackbar(it.resolve(context), duration = SnackbarDuration.Short) }
    }
    if (vm.settingsOpen) {
        SettingsScreen(vm, dialogs, messages)
        FileDialogs(vm, dialogs)
        return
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
            Surface(color = ferroColors.chrome.topBarContainer, contentColor = ferroColors.chrome.onTopBar) {
                Column(Modifier.statusBarsPadding()) {
                    TopBar(vm, dialogs)
                    if (pane.search) {
                        Row(Modifier.fillMaxWidth().clickable {
                            vm.update(pane.options.copy(contents = !pane.options.contents))
                        }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = pane.options.contents, onCheckedChange = {
                                vm.update(pane.options.copy(contents = it))
                            })
                            Text(stringResource(R.string.search_contents_hint), fontSize = 13.sp)
                        }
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
                    val chrome = ferroColors.chrome
                    vm.panes.forEachIndexed { index, p ->
                        val selected = index == vm.active
                        val fg by animateColorAsState(
                            if (selected) chrome.onActivePaneContainer else chrome.onInactivePaneContainer,
                            label = "paneText",
                        )
                        val bg by animateColorAsState(
                            if (selected) chrome.activePaneContainer else chrome.inactivePaneContainer,
                            label = "paneTab",
                        )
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
                                Text(if (p.folder.root) vm.label(p.folder).asString() else p.folder.name,
                                    Modifier.weight(1f).padding(horizontal = 8.dp), fontSize = 15.sp,
                                    color = fg, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (selected) Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.cd_switch_location),
                                    Modifier.size(18.dp), tint = fg)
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
                IconAction(Icons.Rounded.Close, stringResource(R.string.cd_cancel_selection)) { vm.selection = emptySet() }
                Text(pluralStringResource(R.plurals.selected_count, vm.selection.size, vm.selection.size),
                    Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 19.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                SelectionButtons(vm, dialogs, vm.active, toolbar = false)
                IconAction(Icons.Rounded.MoreVert, stringResource(R.string.cd_selection_actions)) {
                    dialogs.show(Menu.Actions, vm.selected)
                }
            }
            p.search -> {
                val focus = remember { FocusRequester() }
                val keyboard = LocalFocusManager.current
                LaunchedEffect(p) { focus.requestFocus() }
                IconAction(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_close_search)) { vm.navigate(p.folder) }
                TextField(p.options.query, { vm.update(p.options.copy(query = it), debounce = true) },
                    Modifier.weight(1f).focusRequester(focus), singleLine = true,
                    placeholder = { Text(stringResource(R.string.search_placeholder)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard.clearFocus() }),
                    colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent))
                IconAction(Icons.Rounded.Clear, stringResource(R.string.cd_clear_search)) {
                    vm.update(p.options.copy(query = ""))
                }
            }
            else -> {
                Spacer(Modifier.width(11.dp))
                Image(painterResource(R.drawable.ic_launcher), null, Modifier.size(34.dp))
                Text(stringResource(R.string.app_name), Modifier.weight(1f).padding(start = 10.dp), fontSize = 21.sp, letterSpacing = (-.65).sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconAction(Icons.Rounded.Search, stringResource(R.string.cd_search)) { p.search = true }
                IconAction(Icons.Rounded.MoreVert, stringResource(R.string.cd_more_options)) { dialogs.show(Menu.Options) }
            }
        }
    }
}

@Composable private fun RowScope.Tool(icon: ImageVector, label: String, danger: Boolean = false, click: () -> Unit) {
    val fg = if (danger) colors.error else ferroColors.chrome.onBottomBar
    Column(
        Modifier.weight(1f).clickable(onClick = click).padding(vertical = 10.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, null, Modifier.size(23.dp), tint = fg)
        Text(label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable private fun BottomBar(vm: CommanderModel, dialogs: Dialogs) {
    val pending = vm.clipboard
    val archive = vm.archive(vm.pane.folder)
    val chrome = ferroColors.chrome
    Surface(color = chrome.bottomBarContainer, contentColor = chrome.onBottomBar) {
        Column(Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = colors.outlineVariant)
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                when {
                    vm.selection.isNotEmpty() -> {
                        val entries = vm.selected
                        Tool(Icons.Rounded.ContentCopy, stringResource(R.string.action_copy)) { vm.prepare(entries, false) }
                        if (archive == null) Tool(Icons.AutoMirrored.Rounded.DriveFileMove, stringResource(R.string.action_move)) { vm.prepare(entries, true) }
                        if (entries.size == 1 && vm.store[entries.first().at].supportsMove) {
                            Tool(Icons.Rounded.DriveFileRenameOutline, stringResource(R.string.action_rename)) { dialogs.show(Menu.Rename, entries) }
                        } else if (entries.none { it.directory }) {
                            Tool(Icons.Rounded.Share, stringResource(R.string.action_share)) { vm.sendFiles(entries, true) }
                        }
                        if (archive == null) Tool(Icons.Rounded.DeleteOutline, stringResource(R.string.action_delete), true) {
                            dialogs.show(Menu.Delete, entries)
                        }
                        Tool(Icons.Rounded.MoreHoriz, stringResource(R.string.action_more)) { dialogs.show(Menu.Actions, entries) }
                    }
                    pending != null -> {
                        IconAction(Icons.Rounded.Close, stringResource(R.string.cd_cancel_paste), action = vm::cancelPaste)
                        Text(
                            pluralStringResource(
                                if (pending.move) R.plurals.pending_move_count else R.plurals.pending_copy_count,
                                pending.entries.size,
                                pending.entries.size,
                            ),
                            Modifier.weight(1f),
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (archive == null) IconAction(Icons.Rounded.CreateNewFolder, stringResource(R.string.cd_new_folder)) {
                            dialogs.show(Menu.Folder)
                        } else IconAction(Icons.Rounded.Dns, stringResource(R.string.cd_switch_destination)) {
                            dialogs.show(Menu.Places)
                        }
                        Button(onClick = { vm.paste() }, enabled = vm.pane.error == null && archive == null,
                            modifier = Modifier.padding(vertical = 6.dp, horizontal = 6.dp)) {
                            Text(stringResource(R.string.paste_here))
                        }
                    }
                    else -> {
                        Tool(Icons.Rounded.Dns, stringResource(R.string.nav_locations)) { dialogs.show(Menu.Places) }
                        Tool(Icons.Rounded.StarOutline, stringResource(R.string.nav_bookmarks)) { dialogs.show(Menu.Bookmarks) }
                        Tool(Icons.Rounded.History, stringResource(R.string.nav_history)) { dialogs.show(Menu.History) }
                        Tool(Icons.Rounded.Refresh, stringResource(R.string.nav_refresh)) { vm.refresh() }
                        if (archive != null) {
                            if (!archive.base.readOnly) Tool(Icons.Rounded.Unarchive, stringResource(R.string.action_extract_all)) {
                                dialogs.show(Menu.Unzip, listOf(archive.archive))
                            } else Tool(Icons.Rounded.Close, stringResource(R.string.nav_exit_zip)) {
                                vm.navigate(archive.archive.at.parent!!)
                            }
                        } else FilledIconButton({ dialogs.show(Menu.Add) }, Modifier.padding(horizontal = 10.dp).size(52.dp),
                            shape = RoundedCornerShape(17.dp)) {
                            Icon(Icons.Rounded.Add, stringResource(R.string.cd_add), Modifier.size(28.dp))
                        }
                    }
                }
            }
        }
    }
}
