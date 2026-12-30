package dev.ferro.commander

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.*
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.ferro.commander.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import java.io.IOException
import org.json.JSONArray

class Pane(start: Location, options: Listing) {
    var folder by mutableStateOf(start)
    var options by mutableStateOf(options)
    var items by mutableStateOf(emptyList<Entry>())
    var loading by mutableStateOf(true)
    var refreshing by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var capacity by mutableStateOf<Pair<Long, Long>?>(null)
    var search by mutableStateOf(false)
    val history = mutableStateListOf<Location>()
    var job: Job? = null
}

data class Clipboard(val entries: List<Entry>, val move: Boolean, val origin: Int)
data class Work(val title: String, val current: String = "", val bytes: Long = 0)

class Draft(val file: Location, val original: String) {
    var text by mutableStateOf(original)
}

class CommanderModel(private val app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("browser", 0)
    private val messages = Channel<String>(Channel.BUFFERED)
    val notices = messages.receiveAsFlow()
    fun notify(message: String) { messages.trySend(message) }

    var store by mutableStateOf(FileStore(app.mountedStorage()))
        private set
    val hasAccess get() = store.sources.any { it.id == INTERNAL }
    private fun defaultFolder(id: Int): Location {
        val main = store.sources.find { it.id == INTERNAL } ?: return Location(PRIVATE)
        return if (id == 0) main.root else main.root.child("Download")
    }

    private fun restore(value: String?): Location? {
        if (value == null) return null
        return runCatching { Location(value.substringBefore('/'), value.substringAfter('/', "")) }.getOrNull()
    }

    private fun Location.encode() = "$source/$path"

    val panes = List(2) { id ->
        val saved = restore(prefs.getString("pane$id", null))
        val start = saved?.takeIf { store.sources.any { source -> source.id == it.source } } ?: defaultFolder(id)
        Pane(start, Listing(hidden = prefs.getBoolean("hidden", false)))
    }
    var active by mutableIntStateOf(0)
        private set
    val pane get() = panes[active]
    var grid by mutableStateOf(prefs.getBoolean("grid", false))
        private set
    val bookmarks = mutableStateListOf<Location>().apply {
        addAll(prefs.getStringSet("bookmarks", emptySet()).orEmpty().mapNotNull(::restore))
    }
    var selection by mutableStateOf(emptySet<Location>())
    var patterns by mutableStateOf(JSONArray(prefs.getString("patterns", "[]")).let { values ->
        List(values.length()) { values.getString(it) }
    })
        private set
    val selected get() = pane.items.filter { it.at in selection }
    var clipboard by mutableStateOf<Clipboard?>(null)
    var work by mutableStateOf<Work?>(null)
        private set
    private var operation: Job? = null

    fun resume() {
        val previouslyGranted = hasAccess
        store = FileStore(app.mountedStorage())
        panes.forEachIndexed { id, p ->
            val unavailable = store.sources.none { it.id == p.folder.source }
            if (unavailable || (!previouslyGranted && hasAccess)) {
                navigate(defaultFolder(id), p)
            } else load(p)
        }
    }

    fun refresh() = panes.forEach { load(it) }

    fun pullToRefresh(p: Pane) {
        p.refreshing = true
        load(p)
    }

    fun activate(id: Int) {
        if (id != active) {
            active = id
            selection = emptySet()
        }
    }

    fun toggle(at: Location) {
        selection = if (at in selection) selection - at else selection + at
    }

    fun toggleAll() {
        selection = if (selection.size == pane.items.size) emptySet() else pane.items.map { it.at }.toSet()
    }

    fun applyFilter(pattern: String, matches: Set<Location>, action: SelectionAction) {
        patterns = recentPatterns(pattern, patterns)
        prefs.edit { putString("patterns", JSONArray(patterns).toString()) }
        selection = applySelection(selection, matches, action)
        if (matches.isEmpty()) notify("沒有符合的項目")
    }

    fun navigate(at: Location, p: Pane = pane) {
        if (at != p.folder) {
            p.history.remove(p.folder)
            p.history.add(0, p.folder)
            if (p.history.size > 40) p.history.removeAt(p.history.lastIndex)
        }
        p.search = false
        p.options = p.options.copy(query = "", contents = false)
        p.folder = at
        if (p === pane) selection = emptySet()
        p.items = emptyList()
        prefs.edit { putString("pane${panes.indexOf(p)}", at.encode()) }
        load(p)
    }

    fun update(options: Listing, debounce: Boolean = false) {
        if (options.hidden != pane.options.hidden) {
            prefs.edit { putBoolean("hidden", options.hidden) }
            val other = panes[1 - active]
            other.options = other.options.copy(hidden = options.hidden)
            load(other)
        }
        pane.options = options
        if (debounce) selection = emptySet()
        load(pane, debounce)
    }

    fun toggleGrid() {
        grid = !grid
        prefs.edit { putBoolean("grid", grid) }
    }

    fun bookmark(at: Location) {
        if (!bookmarks.remove(at)) bookmarks.add(at)
        prefs.edit { putStringSet("bookmarks", bookmarks.map { it.encode() }.toSet()) }
    }

    fun label(at: Location) = store.sources.find { it.id == at.source }?.label ?: "已離線"
    fun display(at: Location) = if (at.root) label(at) else "${label(at)} / ${at.path}"

    private fun load(p: Pane, debounce: Boolean = false) {
        p.job?.cancel()
        val folder = p.folder
        val options = p.options
        val files = store
        p.job = viewModelScope.launch {
            p.loading = true
            p.error = null
            try {
                if (debounce) delay(300)
                val (items, capacity) = withContext(Dispatchers.IO) {
                    val base = (files[folder] as? LocalStorage)?.resolve(folder)
                    val capacity = if (folder.root && base != null) base.usableSpace to base.totalSpace else null
                    files.list(folder, options) { ensureActive() } to capacity
                }
                p.items = items
                p.capacity = capacity
                if (p === pane && selection.isNotEmpty()) selection = selection.intersect(items.map { it.at }.toSet())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                p.items = emptyList()
                p.error = describe(e)
                if (p === pane) selection = emptySet()
            } finally {
                if (isActive) {
                    p.loading = false
                    p.refreshing = false
                }
            }
        }
    }

    fun prepare(items: List<Entry>, move: Boolean) {
        clipboard = Clipboard(items, move, active)
        activate(1 - active)
        if (pane.search) navigate(pane.folder) else load(pane)
    }

    fun cancelPaste() {
        val origin = clipboard?.origin ?: return
        clipboard = null
        activate(origin)
    }

    fun paste() {
        val pending = clipboard ?: return
        val target = pane.folder
        operate(if (pending.move) "移動" else "複製", success = { clipboard = null }) { files, progress ->
            files.transfer(pending.entries.map { it.at }, target, pending.move, progress)
        }
    }

    fun create(name: String, folder: Boolean) {
        val parent = pane.folder
        operate(if (folder) "新增資料夾" else "新增檔案") { files, _ -> files.create(parent.child(name), folder) }
    }

    fun rename(item: Entry, name: String) {
        operate("重新命名") { files, _ -> files.rename(item.at, name) }
    }

    fun delete(items: List<Entry>) {
        operate("刪除") { files, progress -> files.delete(items.map { it.at }, progress) }
    }

    fun import(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val parent = pane.folder
        val resolver = app.contentResolver
        operate("匯入") { files, progress ->
            for (uri in uris) {
                val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: throw StorageError("無法取得檔名")
                val target = parent.child(name)
                val input = resolver.openInputStream(uri) ?: throw StorageError("無法讀取檔案")
                input.use { files.importFile(target, it, progress) }
            }
        }
    }

    var draft by mutableStateOf<Draft?>(null)

    fun edit(file: Location) {
        var text = ""
        operate("開啟文字檔", announce = false, success = { draft = Draft(file, text) }) { files, _ ->
            text = files.readText(file)
        }
    }

    fun save(name: String? = null) {
        val doc = draft ?: return
        val content = doc.text
        operate("儲存", success = { draft = null }) { files, progress ->
            if (name == null) files.saveText(doc.file, doc.original, content)
            else {
                val bytes = content.toByteArray()
                if (bytes.size > TEXT_LIMIT) throw StorageError("文字編輯器支援 1 MB 以內的檔案")
                files.importFile(doc.file.parent!!.child(name), bytes.inputStream(), progress)
            }
        }
    }

    fun zip(items: List<Entry>, name: String) {
        val folder = pane.folder
        val filename = if (name.endsWith(".zip", true)) name else "$name.zip"
        operate("壓縮") { files, progress ->
            files.compress(items.map { it.at }, folder.child(filename), progress)
        }
    }

    fun unzip(item: Entry, name: String) {
        val folder = pane.folder
        operate("解壓縮") { files, progress ->
            files.extract(item.at, folder.child(name), progress)
        }
    }

    fun cancel() = operation?.cancel()

    private fun operate(
        title: String,
        announce: Boolean = true,
        success: () -> Unit = {},
        action: (FileStore, Progress) -> Unit,
    ) {
        if (work != null) return
        val files = store
        operation = viewModelScope.launch {
            work = Work(title)
            try {
                withContext(Dispatchers.IO) {
                    var transferred = 0L
                    var last = 0L
                    action(files) { item, bytes ->
                        ensureActive()
                        transferred += bytes
                        val now = System.nanoTime()
                        if (now - last > 100_000_000) {
                            last = now
                            work = Work(title, item.name, transferred)
                        }
                    }
                }
                selection = emptySet()
                success()
                if (announce) notify("已完成$title")
            } catch (_: CancellationException) {
                notify("已取消，已完成的項目會保留")
            } catch (e: Exception) {
                notify(describe(e))
            } finally {
                work = null
                refresh()
            }
        }
    }
}

fun describe(e: Exception) = when (e) {
    is StorageError -> e.message ?: "操作失敗"
    is SecurityException -> "權限不足，請確認儲存空間存取設定"
    is IOException -> "讀寫失敗，請確認權限、檔名及可用空間"
    else -> "無法完成操作，請重試"
}
