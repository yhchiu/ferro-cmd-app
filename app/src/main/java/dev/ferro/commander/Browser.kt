package dev.ferro.commander

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ferro.commander.core.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Browser(vm: CommanderModel, index: Int, dialogs: Dialogs, state: LazyGridState, sideBySide: Boolean) {
    val p = vm.panes[index]
    val usePane = { vm.activate(index) }
    Column(Modifier.fillMaxSize()) {
        LocationBar(vm, p, usePane)
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.outlineVariant)
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            SelectionButtons(vm, dialogs, index, toolbar = true)
            if (p.loading) IconAction(Icons.Rounded.Stop, stringResource(R.string.cd_stop_loading)) { vm.stopLoading(p) }
            val count = p.items.size
            Text(
                pluralStringResource(
                    if (p.options.query.isBlank()) R.plurals.item_count else R.plurals.search_result_count,
                    count,
                    count,
                ),
                Modifier.weight(1f), fontSize = 14.sp, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Row(Modifier.clickable { usePane(); dialogs.show(Menu.Sort) }.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(p.options.order.labelRes()), fontSize = 14.sp, color = colors.primary, fontWeight = FontWeight.Medium)
                Icon(Icons.Rounded.ArrowDropDown, stringResource(R.string.cd_sort_order), Modifier.size(18.dp), tint = colors.primary)
            }
            IconAction(
                if (p.options.descending) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward,
                stringResource(if (p.options.descending) R.string.cd_sort_ascending else R.string.cd_sort_descending),
                colors.primary,
            ) {
                usePane()
                vm.update(p.options.copy(descending = !p.options.descending))
            }
            IconAction(
                if (vm.grid) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                stringResource(if (vm.grid) R.string.cd_view_list else R.string.cd_view_grid),
                colors.onSurfaceVariant,
            ) { vm.toggleGrid() }
        }
        p.warning?.let { Text(it.asString(), Modifier.padding(horizontal = 16.dp), color = colors.error) }
        vm.connectionNotice(p)?.let { Text(it.asString(), Modifier.padding(horizontal = 16.dp), color = colors.error) }
        if (p.loading && !p.refreshing) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        val pull = rememberPullToRefreshState()
        var requested by remember(p) { mutableStateOf(false) }
        // Commit the refreshing state before starting I/O. A local listing can finish
        // before the next composition, leaving Material's indicator at the threshold.
        val refreshing = requested || p.refreshing
        LaunchedEffect(requested) {
            if (requested) {
                vm.pullToRefresh(p)
                requested = false
            }
        }
        PullToRefreshBox(
            state = pull,
            isRefreshing = refreshing,
            onRefresh = { requested = true },
            indicator = {
                if (refreshing || pull.distanceFraction > 0f) {
                    PullToRefreshDefaults.Indicator(pull, refreshing,
                        Modifier.align(Alignment.TopCenter).testTag("refresh-$index"))
                }
            },
            modifier = Modifier.fillMaxSize().testTag("pane-$index").then(if (sideBySide) Modifier.pointerInput(index) {
                val threshold = 52.dp.toPx()
                var distance = 0f
                detectHorizontalDragGestures(
                    onDragStart = { distance = 0f },
                    onHorizontalDrag = { _, delta -> distance += delta },
                    onDragEnd = {
                        if (distance <= -threshold) vm.activate(1)
                        if (distance >= threshold) vm.activate(0)
                    }
                )
            } else Modifier)
        ) {
            FileListing(vm, index, dialogs, state)
        }
    }
}

@Composable private fun FileListing(vm: CommanderModel, index: Int, dialogs: Dialogs, state: LazyGridState) {
    val p = vm.panes[index]
    val ctx = LocalContext.current
    val usePane = { vm.activate(index) }
    val share = vm.remotes[p.folder.source]
    val archive = vm.archive(p.folder)
    when {
        p.error != null && archive != null -> EmptyState(
            stringResource(R.string.empty_zip_error_title),
            p.error!!.asString(),
            stringResource(R.string.nav_exit_zip),
        ) {
            usePane()
            vm.navigate(archive.archive.at.parent!!)
        }
        p.error != null && share != null -> EmptyState(
            stringResource(R.string.empty_remote_error_title, share.protocol.title),
            p.error!!.asString(),
            stringResource(R.string.action_reconnect),
        ) {
            usePane()
            vm.showLogin(share, p.folder)
        }
        p.error != null -> EmptyState(
            p.error!!.asString(),
            stringResource(R.string.empty_location_error_detail),
            stringResource(R.string.empty_return_to_storage),
        ) {
            usePane()
            vm.navigate(vm.store.sources.find { it.id == p.folder.source }?.root ?: Location(PRIVATE))
        }
        p.items.isEmpty() && !p.loading && p.options.query.isNotBlank() ->
            EmptyState(
                stringResource(R.string.empty_no_matches_title),
                stringResource(R.string.empty_no_matches_detail),
                stringResource(R.string.empty_clear_search),
            ) {
                usePane()
                vm.update(p.options.copy(query = ""))
            }
        p.items.isEmpty() && !p.loading && !vm.hasAccess && p.folder == Location(PRIVATE) ->
            EmptyState(
                stringResource(R.string.empty_access_title),
                stringResource(R.string.empty_access_detail),
                stringResource(R.string.empty_allow_access),
            ) { ctx.requestAccess() }
        p.items.isEmpty() && !p.loading && archive != null ->
            EmptyState(
                stringResource(R.string.empty_folder_title),
                stringResource(R.string.empty_zip_folder_detail),
                stringResource(R.string.cd_parent_folder),
            ) {
                usePane()
                vm.navigate(vm.parent(p.folder)!!)
            }
        p.items.isEmpty() && !p.loading ->
            EmptyState(
                stringResource(R.string.empty_folder_title),
                stringResource(R.string.empty_folder_detail),
                stringResource(R.string.empty_add_item),
            ) {
                usePane()
                dialogs.show(Menu.Add)
            }
        else -> {
            LazyVerticalGrid(
                columns = if (vm.grid) GridCells.Adaptive(106.dp) else GridCells.Fixed(1),
                state = state, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(p.items, key = { it.at.path }) { item ->
                    FileCell(vm, item, item.at in vm.selection && index == vm.active,
                        if (p.options.query.isNotBlank()) vm.display(item.at.parent!!).asString() else null,
                        tap = {
                            usePane()
                            when {
                                vm.selection.isNotEmpty() -> vm.toggle(item.at)
                                item.directory -> vm.navigate(item.at)
                                ArchiveStorage.supports(item) -> vm.browse(item)
                                item.isPreviewImage && item.size in 1..IMAGE_LIMIT -> vm.preview(item)
                                item.isText && item.size <= TEXT_LIMIT -> vm.edit(item.at)
                                item.isText && vm.store[item.at].canSeek(item.at) -> vm.viewer = item
                                else -> vm.sendFiles(listOf(item), false)
                            }
                        }, select = { usePane(); vm.toggle(item.at) },
                        longPress = {
                            usePane()
                            if (vm.selection.isEmpty()) vm.toggle(item.at)
                            else dialogs.show(Menu.Actions, vm.selected)
                        },
                        menu = { usePane(); dialogs.show(Menu.Actions, listOf(item)) })
                }
            }
        }
    }
}

@Composable private fun LocationBar(vm: CommanderModel, p: Pane, activate: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp).heightIn(min = 54.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val archive = vm.archive(p.folder)
        if (p.folder.root && archive == null) {
            val capacity = p.capacity
            Spacer(Modifier.width(14.dp))
            val profile = vm.remotes[p.folder.source]
            if (profile != null) {
                Icon(Icons.Rounded.Dns, null, Modifier.size(20.dp), tint = colors.primary)
                val address = if (profile.protocol == Protocol.SMB) "${profile.host}/${profile.share}" else profile.address
                Text("${profile.protocol.name}  ·  $address", Modifier.weight(1f).padding(start = 10.dp),
                    color = colors.onSurfaceVariant, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else if (capacity != null && capacity.second > 0) {
                CircularProgressIndicator(
                    progress = { 1f - capacity.first.toFloat() / capacity.second },
                    modifier = Modifier.size(20.dp), strokeWidth = 3.dp, trackColor = colors.outlineVariant
                )
                Text(stringResource(R.string.capacity_available, bytes(capacity.first), bytes(capacity.second)),
                    Modifier.weight(1f).padding(start = 10.dp),
                    color = colors.onSurfaceVariant, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else Spacer(Modifier.weight(1f))
        } else {
            IconAction(Icons.Rounded.ArrowUpward, stringResource(R.string.cd_parent_folder), colors.primary) {
                activate()
                vm.navigate(vm.parent(p.folder)!!)
            }
            val scroll = rememberScrollState()
            LaunchedEffect(p.folder, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
            Row(Modifier.weight(1f).horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
                val path = generateSequence(p.folder) { it.parent }.toList().reversed()
                path.forEach { at ->
                    if (at.root && archive != null) Icon(Icons.Rounded.FolderZip, null,
                        Modifier.size(20.dp), tint = colors.primary)
                    if (!at.root) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null,
                        Modifier.size(17.dp), tint = colors.onSurfaceVariant)
                    Text(if (at.root) vm.label(at).asString() else at.name, Modifier.clickable { activate(); vm.navigate(at) }
                        .padding(horizontal = 4.dp, vertical = 12.dp),
                        fontSize = 14.sp, color = if (at == p.folder) colors.onSurface else colors.primary,
                        fontWeight = if (at == p.folder) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
        val saved = p.folder in vm.bookmarks
        if (archive != null) {
            Surface(shape = RoundedCornerShape(8.dp), color = colors.primaryContainer) {
                Text(stringResource(R.string.zip_read_only_badge), Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                    color = colors.onPrimaryContainer, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        } else IconAction(
            if (saved) Icons.Rounded.Star else Icons.Rounded.StarOutline,
            stringResource(if (saved) R.string.cd_remove_bookmark else R.string.cd_add_bookmark),
            if (saved) colors.primary else colors.onSurfaceVariant,
        ) {
            activate()
            vm.bookmark(p.folder)
            vm.notify(UiText.Resource(if (saved) R.string.msg_bookmark_removed else R.string.msg_bookmark_added))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun FileCell(
    vm: CommanderModel, item: Entry, selected: Boolean, location: String?,
    tap: () -> Unit, select: () -> Unit, longPress: () -> Unit, menu: () -> Unit,
) {
    val modifier = Modifier.fillMaxWidth()
        .background(if (selected) ferroColors.chrome.selectedItemContainer else colors.surface)
        .combinedClickable(onClick = tap, onLongClick = longPress)
    val itemActionsDesc = stringResource(R.string.cd_item_actions, item.name)
    if (vm.grid) {
        Box(modifier) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                EntryIcon(vm, item, 58.dp, selected)
                Spacer(Modifier.height(9.dp))
                Text(item.name, textAlign = TextAlign.Center, fontSize = 14.sp, lineHeight = 18.sp,
                    minLines = vm.nameLines, maxLines = vm.nameLines, overflow = TextOverflow.Ellipsis)
            }
            IconButton(menu, Modifier.align(Alignment.TopEnd).size(33.dp)) {
                Icon(Icons.Rounded.MoreVert, itemActionsDesc, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
            }
        }
    } else {
        val selectDesc = stringResource(R.string.cd_select_item, item.name)
        Column(modifier) {
            Row(Modifier.heightIn(min = 72.dp).padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(50.dp).clip(CircleShape)
                    .semantics { contentDescription = selectDesc }
                    .combinedClickable(onClick = select, onLongClick = longPress), Alignment.Center) {
                    EntryIcon(vm, item, 40.dp, selected)
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 9.dp)) {
                    Text(item.name, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp,
                        maxLines = vm.nameLines, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(3.dp))
                    val details = if (item.directory) dateText(item.modified)
                    else stringResource(R.string.file_details_format, bytes(item.size), dateText(item.modified))
                    Text(location ?: details, fontSize = 13.sp, lineHeight = 18.sp, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconAction(Icons.Rounded.MoreVert, itemActionsDesc, colors.onSurfaceVariant, menu)
            }
            HorizontalDivider(Modifier.padding(start = 74.dp, end = 16.dp), color = colors.outlineVariant, thickness = .5.dp)
        }
    }
}

@Composable private fun EmptyState(title: String, text: String, action: String, click: () -> Unit) {
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(22.dp), Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(128.dp).background(colors.primaryContainer.copy(alpha = .55f), CircleShape),
                Alignment.Center) { FolderArt(88.dp, papers = true) }
            Spacer(Modifier.height(24.dp))
            Text(title, fontSize = 21.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(text, fontSize = 14.sp, color = colors.onSurfaceVariant, lineHeight = 23.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(22.dp))
            Button(click, Modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp)) {
                Text(action, fontSize = 15.sp)
            }
        }
    }
}
