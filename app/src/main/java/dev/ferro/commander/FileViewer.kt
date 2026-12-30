package dev.ferro.commander

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ferro.commander.core.*
import kotlinx.coroutines.*

@Composable internal fun FileViewer(vm: CommanderModel, item: Entry) {
    val scope = rememberCoroutineScope()
    var generation by remember { mutableLongStateOf(0) }
    var atBottom by rememberSaveable { mutableStateOf(false) }
    var anchor by rememberSaveable { mutableLongStateOf(0L) }
    var hex by rememberSaveable { mutableStateOf(!item.isText) }
    var query by rememberSaveable { mutableStateOf("") }
    var lastHit by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableStateOf<FilePage?>(null) }
    var task by remember { mutableStateOf<Job?>(null) }
    var message by remember { mutableStateOf("") }
    val idle = task == null
    val close = { vm.viewer = null }
    BackHandler(onBack = close)

    fun load(at: Long, asHex: Boolean = hex, search: String? = null, tail: Boolean = false) {
        if (task != null) return
        val files = vm.store
        message = ""
        // Register before starting. A fast local read can finish before launch returns.
        val job = scope.launch(Dispatchers.Main.immediate, start = CoroutineStart.LAZY) {
            try {
                val result = withContext(Dispatchers.IO) {
                    files[item.at].view(item, { ensureActive() }) { reader ->
                        val start = if (search == null) at else {
                            val from = if (lastHit == search && at < reader.size) at + 1 else at
                            reader.findBytes(from, queryBytes(search, asHex)) { ensureActive() }
                                ?: return@view null
                        }
                        ensureActive()
                        reader.page(start, asHex) { ensureActive() }
                    }
                }
                if (result == null) {
                    message = "往後到檔尾沒有符合項目，可回檔首再搜尋"
                } else {
                    if (hex != asHex) query = ""
                    hex = asHex
                    page = result
                    anchor = result.anchor
                    lastHit = search
                    if (search != null) message = "找到於位元組 $anchor"
                    atBottom = tail
                    generation++
                }
            } catch (_: CancellationException) {
                message = "已取消讀取"
            } catch (e: Exception) {
                message = describe(e)
            } finally {
                task = null
            }
        }
        task = job
        job.start()
    }

    LaunchedEffect(item) { load(anchor, tail = atBottom) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconAction(Icons.AutoMirrored.Rounded.ArrowBack, "關閉分頁檢視", action = close)
            Text(item.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton({ load(anchor, !hex) }, enabled = idle) { Text(if (hex) "切換文字" else "切換十六進位") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(query, { if (it.length <= QUERY_LIMIT) query = it }, Modifier.weight(1f),
                label = { Text(if (hex) "十六進位，例如 41 42" else "UTF-8 搜尋，區分大小寫") },
                enabled = idle, singleLine = true)
            if (idle) {
                TextButton({ load(anchor, search = query) }, enabled = query.isNotEmpty()) { Text("找下一個") }
            } else {
                TextButton({ task?.cancel() }) { Text("停止") }
            }
        }
        if (!idle) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (message.isNotEmpty()) Text(message, color = colors.primary, fontSize = 13.sp)
        val current = page
        Text(if (current == null) bytes(item.size) else
            "位元組 ${current.start} 至 ${current.end}（不含） / ${current.size}", fontSize = 12.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton({ load(0) }, enabled = idle) { Text("檔首") }
            TextButton({ load(current?.previous ?: 0L) }, enabled = idle && anchor > 0) { Text("上一頁") }
            TextButton({ load(current?.next ?: 0L) }, enabled = idle && current != null && current.end < item.size) { Text("下一頁") }
            TextButton({ load(tailOffset(item.size, hex), tail = true) }, enabled = idle) { Text("檔尾") }
        }
        HorizontalDivider()
        // Start at the requested row during layout. Avoid forcing a synchronous remeasure
        // from the coroutine that has just replaced the page contents.
        if (current != null) key(generation) {
            val scroll = rememberScrollState()
            val rows = rememberLazyListState(
                initialFirstVisibleItemIndex = if (atBottom) current.lines.lastIndex.coerceAtLeast(0) else 0,
                initialFirstVisibleItemScrollOffset = if (atBottom) 100000 else 0,
            )
            LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("fileRows"), state = rows) {
                items(current.lines.size) { index ->
                    Text(current.lines[index], if (hex) Modifier.horizontalScroll(scroll) else Modifier.fillMaxWidth(),
                        fontFamily = FontFamily.Monospace, fontSize = 13.sp, softWrap = !hex)
                }
            }
        }
    }
}
