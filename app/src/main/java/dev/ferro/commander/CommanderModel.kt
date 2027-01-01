package dev.ferro.commander

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.DocumentsContract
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
    var warning by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)
    var capacity by mutableStateOf<Pair<Long, Long>?>(null)
    var search by mutableStateOf(false)
    val history = mutableStateListOf<Location>()
    var job: Job? = null
}

data class Clipboard(val entries: List<Entry>, val move: Boolean, val origin: Int)
data class ExternalFiles(val entries: List<Entry>, val share: Boolean)
data class DownloadRequest(
    val files: ExternalFiles,
    val space: DownloadSpace,
    val answer: CompletableDeferred<DownloadAction>,
    val streamable: Boolean = false,
    val extractionTarget: String? = null,
)
data class Work(val title: String, val current: String = "", val bytes: Long = 0)
data class ConflictRequest(val conflict: Conflict, val answer: CompletableDeferred<Decision>)

class Draft(val file: Location, val original: String) {
    var text by mutableStateOf(original)
}

class CommanderModel(private val app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("browser", 0)
    private val messages = Channel<String>(Channel.BUFFERED)
    val notices = messages.receiveAsFlow()
    fun notify(message: String) { messages.trySend(message) }
    private val external = Channel<ExternalFiles>(Channel.BUFFERED)
    val fileRequests = external.receiveAsFlow()
    var downloadRequest by mutableStateOf<DownloadRequest?>(null)
        private set
    var warningMb by mutableIntStateOf(prefs.getInt("warningMb", DEFAULT_WARNING_MB))
        private set

    fun setDownloadWarning(value: Int) {
        require(value >= 0)
        warningMb = value
        prefs.edit { putInt("warningMb", value) }
    }

    private suspend fun askDownload(
        files: ExternalFiles, space: DownloadSpace, streamable: Boolean, target: String? = null,
    ): DownloadAction =
        withContext(Dispatchers.Main.immediate) {
            val request = DownloadRequest(files, space, CompletableDeferred(), streamable, target)
            downloadRequest = request
            try {
                request.answer.await()
            } finally {
                downloadRequest = null
            }
        }

    init {
        viewModelScope.launch(Dispatchers.IO) { runCatching { app.expireExports() } }
    }

    fun discardExports(items: List<Entry>) {
        viewModelScope.launch(Dispatchers.IO) { runCatching { app.exportCache.discard(items) } }
    }

    fun clearExports() = operate("清除分享快取") { _, _ -> app.exportCache.clean(all = true) }

    fun sendFiles(items: List<Entry>, share: Boolean, forceCopy: Boolean = false) {
        if (items.isEmpty() || items.any { it.directory }) return
        if (items.all { store[it.at] is LocalStorage }) {
            external.trySend(ExternalFiles(items, share))
            return
        }
        var copies = emptyList<Entry>()
        val warning = warningMb
        val one = items.singleOrNull()
        val streamable = !share && !forceCopy && one != null && store[one.at].canSeek(one.at)
        val media = streamable && mime(one!!.name).substringBefore('/') in setOf("audio", "video")
        operate(if (streamable) "開啟檔案" else "下載檔案", announce = false, success = {
            if (external.trySend(ExternalFiles(copies, share)).isFailure) discardExports(copies)
        }, cancelled = { discardExports(copies) }) { files, progress ->
            app.expireExports()
            val blocked = try {
                files.checkExport(items)
                if (downloadSize(items) > MAX_EXTRACTED) ErrorDetail(ErrorCode.EXPORT_CACHE_LIMIT_USE_COPY_OR_STREAM) else null
            } catch (e: StorageError) {
                e.detail
            }
            if (blocked != null && !streamable) throw StorageError(blocked)
            val action = checkDownload(items, warning, { app.exportCache.available() }, streamable, media, blocked) { space ->
                askDownload(ExternalFiles(items, share), space, streamable)
            }
            copies = if (action == DownloadAction.Stream && one != null) {
                listOf(StreamFiles.issue(files[one.at], one))
            } else app.stageExports(files, items, progress)
        }
    }

    private val journal = RecoveryJournal(java.io.File(app.noBackupFilesDir, "operations"))
    private fun snapshot(sources: List<Storage>) = FileStore(sources, journal)
    var store by mutableStateOf(snapshot(app.mountedStorage()))
        private set
    val remotes = RemoteProfiles(app.getSharedPreferences("samba", 0))
    private val sessions get() = store.sources.filterIsInstance<RemoteStorage>()
    private val archives get() = store.sources.filterIsInstance<ArchiveStorage>()
    fun archive(at: Location) = archives.find { it.id == at.source }
    fun parent(at: Location) = at.parent ?: archive(at)?.archive?.at?.parent

    fun browse(item: Entry) {
        val target = pane
        var mounted: ArchiveStorage? = null
        operate("讀取 ZIP 索引", announce = false, success = {
            val source = checkNotNull(mounted)
            store = snapshot(store.sources + source)
            navigate(source.root, target)
        }) { files, progress ->
            mounted = files.mountArchive(item) { progress(item.at, 0) }
        }
    }

    // Keep a layer only while a pane, child mount or pending copy still needs it.
    private fun pruneArchives() {
        val used = panes.mapTo(mutableSetOf()) { it.folder.source }
        clipboard?.entries?.forEach { used.add(it.at.source) }
        val unused = archives.asReversed().filter { layer ->
            if (layer.id in used) {
                used.add(layer.base.id)
                false
            } else true
        }
        removeArchives(unused)
    }

    private fun removeArchives(layers: List<ArchiveStorage>) {
        if (layers.isEmpty()) return
        val ids = layers.map { it.id }.toSet()
        if (clipboard?.entries?.any { it.at.source in ids } == true) clipboard = null
        panes.forEach { it.history.removeAll { at -> at.source in ids } }
        store = snapshot(store.sources.filterNot { it.id in ids })
    }

    private fun detachArchives(id: String) {
        val layers = archives.filter { it.dependsOn(id) }
        panes.forEachIndexed { index, p ->
            if (layers.any { it.id == p.folder.source }) navigate(defaultFolder(index), p)
        }
        removeArchives(layers)
    }
    internal val credentials: CredentialStore = KeystoreCredentials(app)
    private val removing = mutableSetOf<String>()

    var login by mutableStateOf<RemoteLogin?>(null)
        private set

    fun showLogin(profile: RemoteProfile? = null, at: Location? = null, protocol: Protocol = Protocol.SMB) {
        if (profile?.id in removing) return notify("正在清除憑證，請稍候")
        login?.cancel()
        login = RemoteLogin(profile, at, profile?.protocol ?: protocol)
    }

    fun cancelLogin() {
        login?.cancel()
        login = null
    }

    internal fun connect(input: Credentials, remember: Remember, unlock: Unlock, settings: () -> RemoteProfile) {
        val request = login ?: return input.close()
        request.connect(viewModelScope, remotes, credentials, input, remember, unlock, settings, ::reconcileLogin) { server ->
            val old = sessions.find { it.id == server.id }
            if (old != null) detachArchives(old.id)
            store = snapshot(store.sources.filterNot { it.id == server.id } + server)
            login = null
            old?.let { StreamFiles.revoke(it); it.closeAsync() }
            navigate(request.destination ?: server.root)
            panes.filter { it !== pane && it.folder.source == server.id }.forEach { load(it) }
        }
    }

    // Cancellation can arrive after the profile transaction commits but before mount.
    // A live session must never operate under another account's saved identity.
    internal fun reconcileLogin(id: String) {
        val active = sessions.find { it.id == id } ?: return
        if (active.profile != remotes[id]) detach(id, false)
    }

    fun clearCredentials(id: String, forget: Boolean = false) {
        if (!removing.add(id)) return
        if (login?.saved?.id == id) cancelLogin()
        viewModelScope.launch {
            try {
                if (forget) {
                    try {
                        remotes.update(id, null) { credentials.remove(id, it) }
                    } finally {
                        if (remotes[id] == null) detach(id, true)
                    }
                } else {
                    credentials.remove(id)
                    notify("已清除儲存的憑證")
                }
            } catch (e: StorageError) {
                notify(describe(e))
            } finally {
                removing.remove(id)
            }
        }
    }

    fun disconnect(id: String, forget: Boolean = false) {
        if (forget) clearCredentials(id, true) else detach(id, false)
    }

    private fun detach(id: String, forget: Boolean) {
        val server = sessions.find { it.id == id }
        if (server != null) {
            detachArchives(id)
            if (clipboard?.entries?.any { it.at.source == id } == true) clipboard = null
            panes.forEachIndexed { index, p ->
                if (p.folder.source == id) navigate(defaultFolder(index), p)
            }
            store = snapshot(store.sources - server)
            StreamFiles.revoke(server)
            server.closeAsync()
        }
        if (forget) {
            panes.forEach { p -> p.history.removeAll { it.source == id } }
            bookmarks.removeAll { it.source == id }
            saveBookmarks()
            if (renameLibrary.canUndo && renameLibrary.previous().rows.any { it.source.at.source == id }) {
                renameLibrary.clearUndo()
            }
        }
    }

    override fun onCleared() {
        store.sources.forEach { StreamFiles.revoke(it) }
        sessions.forEach { it.closeAsync() }
    }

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
    var nameLines by mutableIntStateOf(prefs.getInt("nameLines", 1).coerceIn(1, 5))
        private set

    fun changeNameLines(count: Int) {
        nameLines = count.coerceIn(1, 5)
        prefs.edit { putInt("nameLines", nameLines) }
    }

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
    var conflict by mutableStateOf<ConflictRequest?>(null)
        private set

    private suspend fun ask(conflict: Conflict): Decision = withContext(Dispatchers.Main.immediate) {
        val request = ConflictRequest(conflict, CompletableDeferred())
        this@CommanderModel.conflict = request
        try {
            request.answer.await()
        } finally {
            this@CommanderModel.conflict = null
        }
    }

    private fun report(title: String, batch: TransferBatch) {
        val suffix = if (batch.skipped > 0) "，略過 ${batch.skipped} 項" else ""
        notify("已完成$title$suffix")
    }

    fun resume() {
        val previouslyGranted = hasAccess
        val volumes = app.mountedStorage()
        store.sources.filterIsInstance<LocalStorage>().filter { old -> volumes.none { it.id == old.id } }
            .forEach { detachArchives(it.id) }
        store = snapshot(volumes + sessions + archives)
        panes.forEachIndexed { id, p ->
            val unavailable = store.sources.none { it.id == p.folder.source }
            if (unavailable || (!previouslyGranted && hasAccess && p.folder.source == PRIVATE)) {
                navigate(defaultFolder(id), p)
            } else load(p)
        }
    }

    fun stopLoading(p: Pane) {
        p.job?.cancel()
        p.loading = false
        p.refreshing = false
        p.warning = "已停止讀取"
        p.items = emptyList()
        if (p === pane) selection = emptySet()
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
        val saved = remotes[at.source]
        if (saved != null && sessions.none { it.id == at.source && it.connected }) {
            activate(panes.indexOf(p))
            showLogin(saved, at)
            return
        }
        if (at != p.folder) {
            p.history.remove(p.folder)
            p.history.add(0, p.folder)
            if (p.history.size > 40) p.history.removeAt(p.history.lastIndex)
        }
        p.search = false
        p.options = p.options.copy(query = "", contents = false)
        p.folder = at
        p.capacity = null
        if (p === pane) selection = emptySet()
        p.items = emptyList()
        if (archive(at) == null) prefs.edit { putString("pane${panes.indexOf(p)}", at.encode()) }
        pruneArchives()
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
        saveBookmarks()
    }

    private fun saveBookmarks() {
        prefs.edit { putStringSet("bookmarks", bookmarks.map { it.encode() }.toSet()) }
    }

    fun label(at: Location) = store.sources.find { it.id == at.source }?.label
        ?: remotes[at.source]?.label ?: "已離線"
    fun display(at: Location) = if (at.root) label(at) else "${label(at)} / ${at.path}"

    private fun load(p: Pane, debounce: Boolean = false) {
        p.job?.cancel()
        val folder = p.folder
        val options = p.options
        val files = store
        p.job = viewModelScope.launch {
            p.loading = true
            p.error = null
            p.warning = null
            try {
                if (debounce) delay(300)
                val (result, capacity) = withContext(Dispatchers.IO) {
                    val base = (files[folder] as? LocalStorage)?.resolve(folder)
                    val capacity = if (folder.root && base != null) base.usableSpace to base.totalSpace else null
                    files.browse(folder, options) { ensureActive() } to capacity
                }
                val items = result.entries
                p.warning = when {
                    result.limited -> "項目或路徑超過上限，只顯示部分結果。請縮小搜尋範圍"
                    result.skipped > 0 -> "因容量限制或無法讀取，略過 ${result.skipped} 項"
                    else -> null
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
        pruneArchives()
    }

    fun paste() {
        val pending = clipboard ?: return
        val target = pane.folder
        val title = if (pending.move) "移動" else "複製"
        operate(title, announce = false, success = { clipboard = null; pruneArchives() }, cancelled = ::cancelPaste) { files, progress ->
            val source = files[pending.entries.first().at] as? ArchiveStorage
            if (source != null) {
                val size = source.extractionSize(pending.entries.map { it.at })
                checkExtraction(files, target, pending.entries, size)
            }
            val batch = TransferBatch(files, ::ask, progress)
            batch.transfer(pending.entries.map { it.at }, target, pending.move)
            report(title, batch)
        }
    }

    fun create(name: String, folder: Boolean) {
        val parent = pane.folder
        operate(if (folder) "新增資料夾" else "新增檔案") { files, _ -> files.create(parent.child(name), folder) }
    }

    fun rename(item: Entry, name: String) {
        operate("重新命名", announce = false) { files, progress ->
            val batch = TransferBatch(files, ::ask, progress)
            batch.rename(item, name)
            report("重新命名", batch)
        }
    }

    fun delete(items: List<Entry>) {
        operate("刪除") { files, progress -> files.delete(items.map { it.at }, progress) }
    }

    fun import(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val parent = pane.folder
        val resolver = app.contentResolver
        operate("匯入", announce = false) { files, progress ->
            val batch = TransferBatch(files, ::ask, progress)
            val budget = ListingBudget()
            val items = uris.map { uri ->
                progress(parent, 0)
                resolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (!cursor.moveToFirst()) return@use null
                    fun number(column: String) = cursor.getColumnIndex(column)
                        .takeIf { it >= 0 && !cursor.isNull(it) }?.let(cursor::getLong)
                    val name = cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
                        ?: return@use null
                    Entry(Location("import").child(name), false, number(OpenableColumns.SIZE) ?: -1L,
                        number(DocumentsContract.Document.COLUMN_LAST_MODIFIED) ?: 0L)
                }?.also { budget.charge(it.at) } ?: throw StorageError(ErrorCode.IMPORT_NAME_UNAVAILABLE)
            }
            batch.importFiles(items, parent) { index ->
                resolver.openInputStream(uris[index]) ?: throw StorageError(ErrorCode.IMPORT_OPEN_FAILED)
            }
            report("匯入", batch)
        }
    }

    var viewer by mutableStateOf<Entry?>(null)
    var draft by mutableStateOf<Draft?>(null)
    var picture by mutableStateOf<Picture?>(null)

    fun preview(item: Entry) {
        var result: Picture? = null
        operate("預覽圖片", announce = false, success = { picture = result }) { files, _ ->
            result = Picture(item, files[item.at].decodePicture(item, 1600))
        }
    }
    val renameLibrary = RenameLibrary(app.getSharedPreferences("batchRename", 0))
    var batch by mutableStateOf<RenameSession?>(null)

    fun applyBatch(session: RenameSession) {
        if (session.pending || session.error != null) return
        val rules = session.rules
        val plan = session.preview
        operate("批次重新命名", success = { batch = null }) { files, progress ->
            val undo = files.batchRename(plan, progress)
            renameLibrary.record(rules, undo)
        }
    }

    fun undoBatch() {
        operate("復原批次重新命名", success = { batch = null }) { files, progress ->
            files.undoRename(renameLibrary.previous(), progress)
            renameLibrary.clearUndo()
        }
    }

    fun edit(file: Location) {
        var text = ""
        operate("開啟文字檔", announce = false, success = { draft = Draft(file, text) }) { files, _ ->
            text = files.readText(file)
        }
    }

    fun save(name: String? = null) {
        val doc = draft ?: return
        val content = doc.text
        var saved = false
        operate("儲存", announce = false, success = { if (saved) draft = null }) { files, progress ->
            val batch = TransferBatch(files, ::ask, progress)
            if (name == null) files.saveText(doc.file, doc.original, content)
            else {
                val bytes = content.toByteArray()
                if (bytes.size > TEXT_LIMIT) throw StorageError(ErrorCode.TEXT_TOO_LARGE)
                batch.generate(doc.file.parent!!.child(name), listOf(doc.file)) { at ->
                    files.importFile(at, bytes.inputStream(), bytes.size.toLong(), progress)
                }
            }
            saved = batch.skipped == 0
            report("儲存", batch)
        }
    }

    fun exportList(items: List<Entry>, target: Location, format: ListFormat) {
        operate("產生清單", announce = false) { files, progress ->
            val batch = TransferBatch(files, ::ask, progress)
            batch.generate(target, items.map { it.at }) { files.writeFileList(items, it, format, progress) }
            report("產生清單", batch)
        }
    }

    fun zip(items: List<Entry>, name: String, allowExternal: Boolean) {
        val folder = pane.folder
        val filename = if (name.endsWith(".zip", true)) name else "$name.zip"
        operate("壓縮", announce = false) { files, progress ->
            val batch = TransferBatch(files, ::ask, progress)
            val inputs = items.map { it.at }
            batch.generate(folder.child(filename), inputs) { files.compress(inputs, it, progress, allowExternal) }
            report("壓縮", batch)
        }
    }

    private suspend fun checkExtraction(files: FileStore, folder: Location, items: List<Entry>, size: Long) {
        val volume = files[folder]
        if (volume.readOnly) throw StorageError(ErrorCode.READ_ONLY_DESTINATION)
        val local = (volume as? LocalStorage)?.resolve(folder)
        checkDownload(listOf(items.first().copy(size = size)), warningMb,
            { local?.let { writableBytes(it.usableSpace) } ?: Long.MAX_VALUE }) { space ->
            askDownload(ExternalFiles(items, false), space, false, display(folder))
        }
    }

    fun verifyZip(item: Entry) {
        operate("ZIP 完整性驗證") { files, progress ->
            files.mountArchive(item) { progress(item.at, 0) }.verify(progress)
        }
    }

    fun unzip(item: Entry, name: String) {
        val folder = item.at.parent ?: return
        operate("解壓縮") { files, progress ->
            val source = files.mountArchive(item) { progress(item.at, 0) }
            checkExtraction(files, folder, listOf(item), source.extractionSize(listOf(source.root)))
            files.extract(source, folder.child(name), progress)
        }
    }

    var recovery by mutableStateOf<List<PendingFile>>(emptyList())

    fun inspectRecovery() {
        var pending = emptyList<PendingFile>()
        operate("檢查中斷作業", announce = false, success = {
            recovery = pending
            if (pending.isEmpty()) notify("已連線的位置沒有待處理的暫存檔")
        }) { files, _ -> pending = journal.pending(files) }
    }

    fun recover(item: PendingFile) {
        recovery = recovery.drop(1)
        operate("處理中斷作業") { files, _ -> journal.recover(files, item) }
    }

    fun cancel() = operation?.cancel()

    private fun operate(
        title: String,
        announce: Boolean = true,
        success: () -> Unit = {},
        cancelled: () -> Unit = {},
        action: suspend (FileStore, Progress) -> Unit,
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
                cancelled()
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
    is IOException -> if (generateSequence<Throwable>(e) { it.cause }.any {
        it.message?.contains("ENOSPC") == true || it.message?.contains("No space left") == true
    }) "本機空間不足，已停止寫入" else "讀寫失敗，請確認權限、檔名及可用空間"
    else -> "無法完成操作，請重試"
}
