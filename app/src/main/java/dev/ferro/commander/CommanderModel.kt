package dev.ferro.commander

import android.app.Application
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.*
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.ferro.commander.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import org.json.JSONArray

class Pane(start: Location, options: Listing) {
    var folder by mutableStateOf(start)
    var options by mutableStateOf(options)
    var items by mutableStateOf(emptyList<Entry>())
    var loading by mutableStateOf(true)
    var refreshing by mutableStateOf(false)
    var warning by mutableStateOf<UiText?>(null)
    var error by mutableStateOf<UiText?>(null)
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
    val extractionTarget: UiText? = null,
)
data class Work(val title: UiText, val current: String = "", val bytes: Long = 0)
data class ConflictRequest(val conflict: Conflict, val answer: CompletableDeferred<Decision>)

class Draft(val file: Location, val original: String) {
    var text by mutableStateOf(original)
}

class CommanderModel(private val app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("browser", 0)
    private val themePrefs = ThemePreferences(app)
    var theme by mutableStateOf(themePrefs.load())
        private set

    fun setAppearanceMode(mode: AppearanceMode) {
        val next = theme.copy(appearance = mode)
        theme = next
        themePrefs.save(next)
    }

    fun setThemePalette(preset: ThemePreset) {
        val next = theme.copy(paletteId = preset.id)
        theme = next
        themePrefs.save(next)
    }

    fun applyCustomTheme(spec: CustomThemeSpec) {
        val next = theme.copy(paletteId = CUSTOM_PALETTE_PREFIX + spec.id, customTheme = spec)
        theme = next
        themePrefs.save(next)
    }

    private val messages = Channel<UiText>(Channel.BUFFERED)
    val notices = messages.receiveAsFlow()
    internal var lastMessage: UiText? = null
        private set
    fun notify(message: UiText) {
        messages.trySend(message)
        lastMessage = message
    }

    /** For another app, which Android lets this one open only from its screen. */
    var fileRequest by mutableStateOf<ExternalFiles?>(null)
        private set
    fun filesSent() {
        handedOut = streamed?.takeIf { (_, address) -> address in fileRequest?.entries.orEmpty() }
        streamed = null
        left = false
        fileRequest = null
        Background.changed()
    }

    /** What was opened as a stream: the file, and the address for the other app. */
    private var streamed: Pair<Entry, Entry>? = null
    private var handedOut: Pair<Entry, Entry>? = null
    /** Whether another app has covered this one since then, and not only the question which one to use. */
    private var left = false
    fun left() { left = true }
    /** No other app had any use for this one, maybe because it needs the whole file. */
    var unplayable by mutableStateOf<Entry?>(null)

    private fun checkStream() {
        val (item, address) = handedOut ?: return
        handedOut = null
        if (!left) return
        viewModelScope.launch {
            // The system tells a little later that the other app has closed it.
            repeat(15) {
                val unused = StreamFiles.unused(address)
                if (unused != null) {
                    if (unused) unplayable = item
                    return@launch
                }
                delay(200)
            }
        }
    }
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
        files: ExternalFiles, space: DownloadSpace, streamable: Boolean, target: UiText? = null,
    ): DownloadAction =
        withContext(Dispatchers.Main.immediate) {
            val request = DownloadRequest(files, space, CompletableDeferred(), streamable, target)
            downloadRequest = request
            Background.changed()
            try {
                request.answer.await()
            } finally {
                downloadRequest = null
                Background.changed()
            }
        }

    init {
        NetworkWatch.start(app)
        viewModelScope.launch(Dispatchers.IO) { runCatching { app.expireExports() } }
    }

    fun discardExports(items: List<Entry>) {
        viewModelScope.launch(Dispatchers.IO) { runCatching { app.exportCache.discard(items) } }
    }

    fun clearExports() = operate(R.string.op_progress_clear_cache, R.string.op_done_clear_cache) { _, _ ->
        app.exportCache.clean(all = true)
    }

    fun sendFiles(items: List<Entry>, share: Boolean, forceCopy: Boolean = false) {
        if (items.isEmpty() || items.any { it.directory }) return
        if (items.all { store[it.at] is LocalStorage }) {
            fileRequest = ExternalFiles(items, share)
            return
        }
        var copies = emptyList<Entry>()
        val warning = warningMb
        val one = items.singleOrNull()
        val streamable = !share && !forceCopy && one != null && store[one.at].canSeek(one.at)
        val media = streamable && mime(one!!.name).substringBefore('/') in setOf("audio", "video")
        operate(
            if (streamable) R.string.op_progress_open_file else R.string.op_progress_download_file,
            doneRes = null,
            success = { fileRequest = ExternalFiles(copies, share) },
            cancelled = { discardExports(copies) },
        ) { files, progress ->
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
                listOf(StreamFiles.issue(files[one.at], one).also { streamed = one to it })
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
    private val interrupted = mutableStateMapOf<String, ReconnectingStorage.State>()

    private fun watch(server: ReconnectingStorage) {
        interrupted.remove(server.id)
        server.listener = {
            // Another connection with the same settings may have taken its place.
            val state = server.state
            if (state != ReconnectingStorage.State.Closed) interrupted[server.id] = state
        }
    }

    /** Null while the connection for this pane works, or after the server has refused it. */
    fun connectionNotice(p: Pane): UiText? {
        val layer = archive(p.folder)
        val server = if (layer == null) p.folder.source else sessions.find { layer.dependsOn(it.id) }?.id
        return when (interrupted[server]) {
            ReconnectingStorage.State.Connecting -> UiText.Resource(R.string.msg_connection_retrying)
            ReconnectingStorage.State.Lost ->
                UiText.Resource(if (p.loading) R.string.msg_connection_retrying else R.string.msg_connection_interrupted)
            else -> null
        }
    }

    fun archive(at: Location) = archives.find { it.id == at.source }
    fun parent(at: Location) = at.parent ?: archive(at)?.archive?.at?.parent

    fun browse(item: Entry) {
        val target = pane
        var mounted: ArchiveStorage? = null
        operate(R.string.op_progress_read_zip, doneRes = null, success = {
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
        if (profile?.id in removing) return notify(UiText.Resource(R.string.msg_clearing_credentials_wait))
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
            (server as? ReconnectingStorage)?.let(::watch)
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
                    notify(UiText.Resource(R.string.msg_credentials_cleared))
                }
            } catch (e: StorageError) {
                notify(describeUiText(e))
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
    /** Set after [work] has gone on for a while. Then it also goes on without a screen. */
    var lasting by mutableStateOf(false)
        private set
    /** Nothing goes on until somebody has decided. */
    val undecided get() = conflict != null || downloadRequest != null
    var conflict by mutableStateOf<ConflictRequest?>(null)
        private set

    private suspend fun ask(conflict: Conflict): Decision = withContext(Dispatchers.Main.immediate) {
        val request = ConflictRequest(conflict, CompletableDeferred())
        this@CommanderModel.conflict = request
        Background.changed()
        try {
            request.answer.await()
        } finally {
            this@CommanderModel.conflict = null
            Background.changed()
        }
    }

    private fun report(@StringRes doneRes: Int, @PluralsRes skippedPluralsRes: Int, batch: TransferBatch) {
        if (batch.skipped > 0) notify(UiText.Plural(skippedPluralsRes, batch.skipped))
        else notify(UiText.Resource(doneRes))
    }

    fun resume() {
        checkStream()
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
        p.warning = UiText.Resource(R.string.msg_loading_stopped)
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
        if (matches.isEmpty()) notify(UiText.Resource(R.string.msg_no_matching_items))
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

    fun label(at: Location): UiText = when (at.source) {
        PRIVATE -> UiText.Resource(R.string.storage_private)
        INTERNAL -> UiText.Resource(R.string.storage_internal)
        else -> store.sources.find { it.id == at.source }?.label?.let(UiText::Dynamic)
            ?: remotes[at.source]?.label?.let(UiText::Dynamic)
            ?: UiText.Resource(R.string.status_offline)
    }

    fun display(at: Location): UiText =
        if (at.root) label(at) else UiText.Resource(R.string.path_display_format, label(at), at.path)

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
                    result.limited -> UiText.Resource(R.string.msg_listing_limited_warning)
                    result.skipped > 0 -> UiText.Plural(R.plurals.msg_listing_skipped_warning, result.skipped)
                    else -> null
                }
                p.items = items
                p.capacity = capacity
                if (p === pane && selection.isNotEmpty()) selection = selection.intersect(items.map { it.at }.toSet())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                p.items = emptyList()
                p.error = describeUiText(e)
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
        val progressRes = if (pending.move) R.string.op_progress_move else R.string.op_progress_copy
        val doneRes = if (pending.move) R.string.op_done_move else R.string.op_done_copy
        val skippedRes = if (pending.move) R.plurals.op_done_move_skipped else R.plurals.op_done_copy_skipped
        operate(progressRes, doneRes = null, success = { clipboard = null; pruneArchives() }, cancelled = ::cancelPaste) { files, progress ->
            val source = files[pending.entries.first().at] as? ArchiveStorage
            if (source != null) {
                val size = source.extractionSize(pending.entries.map { it.at })
                checkExtraction(files, target, pending.entries, size)
            }
            val batch = TransferBatch(files, ::ask, progress)
            batch.transfer(pending.entries.map { it.at }, target, pending.move)
            report(doneRes, skippedRes, batch)
        }
    }

    fun create(name: String, folder: Boolean) {
        val parent = pane.folder
        operate(
            if (folder) R.string.op_progress_create_folder else R.string.op_progress_create_file,
            if (folder) R.string.op_done_create_folder else R.string.op_done_create_file,
        ) { files, _ -> files.create(parent.child(name), folder) }
    }

    fun rename(item: Entry, name: String) {
        operate(R.string.op_progress_rename, doneRes = null) { files, progress ->
            val batch = TransferBatch(files, ::ask, progress)
            batch.rename(item, name)
            report(R.string.op_done_rename, R.plurals.op_done_rename_skipped, batch)
        }
    }

    fun delete(items: List<Entry>) {
        operate(R.string.op_progress_delete, R.string.op_done_delete) { files, progress ->
            files.delete(items.map { it.at }, progress)
        }
    }

    fun import(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val parent = pane.folder
        val resolver = app.contentResolver
        operate(R.string.op_progress_import, doneRes = null) { files, progress ->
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
            report(R.string.op_done_import, R.plurals.op_done_import_skipped, batch)
        }
    }

    var viewer by mutableStateOf<Entry?>(null)
    var draft by mutableStateOf<Draft?>(null)
    var picture by mutableStateOf<Picture?>(null)
    var settingsOpen by mutableStateOf(false)

    fun preview(item: Entry) {
        var result: Picture? = null
        operate(R.string.op_progress_preview_image, doneRes = null, success = { picture = result }) { files, _ ->
            result = Picture(item, files[item.at].decodePicture(item, 1600))
        }
    }

    val renameLibrary = RenameLibrary(app.getSharedPreferences("batchRename", 0))
    var batch by mutableStateOf<RenameSession?>(null)

    fun applyBatch(session: RenameSession) {
        if (session.pending || session.error != null) return
        val rules = session.rules
        val plan = session.preview
        operate(R.string.op_progress_batch_rename, R.string.op_done_batch_rename, success = { batch = null }) { files, progress ->
            val undo = files.batchRename(plan, progress)
            renameLibrary.record(rules, undo)
        }
    }

    fun undoBatch() {
        operate(R.string.op_progress_undo_batch_rename, R.string.op_done_undo_batch_rename, success = { batch = null }) { files, progress ->
            files.undoRename(renameLibrary.previous(), progress)
            renameLibrary.clearUndo()
        }
    }

    fun edit(file: Location) {
        var text = ""
        operate(R.string.op_progress_open_text, doneRes = null, success = { draft = Draft(file, text) }) { files, _ ->
            text = files.readText(file)
        }
    }

    fun save(name: String? = null) {
        val doc = draft ?: return
        val content = doc.text
        var saved = false
        operate(R.string.op_progress_save, doneRes = null, success = { if (saved) draft = null }) { files, progress ->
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
            report(R.string.op_done_save, R.plurals.op_done_save_skipped, batch)
        }
    }

    fun exportList(items: List<Entry>, target: Location, format: ListFormat) {
        operate(R.string.op_progress_export_list, doneRes = null) { files, progress ->
            val batch = TransferBatch(files, ::ask, progress)
            batch.generate(target, items.map { it.at }) { files.writeFileList(items, it, format, progress) }
            report(R.string.op_done_export_list, R.plurals.op_done_export_list_skipped, batch)
        }
    }

    fun zip(items: List<Entry>, name: String, allowExternal: Boolean) {
        val folder = pane.folder
        val filename = if (name.endsWith(".zip", true)) name else "$name.zip"
        operate(R.string.op_progress_compress, doneRes = null) { files, progress ->
            val batch = TransferBatch(files, ::ask, progress)
            val inputs = items.map { it.at }
            batch.generate(folder.child(filename), inputs) { files.compress(inputs, it, progress, allowExternal) }
            report(R.string.op_done_compress, R.plurals.op_done_compress_skipped, batch)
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
        operate(R.string.op_progress_verify_zip, R.string.op_done_verify_zip) { files, progress ->
            files.mountArchive(item) { progress(item.at, 0) }.verify(progress)
        }
    }

    fun unzip(item: Entry, name: String) {
        val folder = item.at.parent ?: return
        operate(R.string.op_progress_extract, R.string.op_done_extract) { files, progress ->
            val source = files.mountArchive(item) { progress(item.at, 0) }
            checkExtraction(files, folder, listOf(item), source.extractionSize(listOf(source.root)))
            files.extract(source, folder.child(name), progress)
        }
    }

    var recovery by mutableStateOf<List<PendingFile>>(emptyList())

    fun inspectRecovery() {
        var pending = emptyList<PendingFile>()
        operate(R.string.op_progress_check_recovery, doneRes = null, success = {
            recovery = pending
            if (pending.isEmpty()) notify(UiText.Resource(R.string.msg_no_pending_temp_files))
        }) { files, _ -> pending = journal.pending(files) }
    }

    fun recover(item: PendingFile) {
        recovery = recovery.drop(1)
        operate(R.string.op_progress_recover, R.string.op_done_recover) { files, _ -> journal.recover(files, item) }
    }

    fun cancel() = operation?.cancel()

    /** Android allows only some hours a day without a screen. */
    fun timeIsUp() {
        lasting = false
        outOfTime = true
        operation?.cancel()
    }
    private var outOfTime = false

    private fun operate(
        @StringRes progressRes: Int,
        @StringRes doneRes: Int?,
        success: () -> Unit = {},
        cancelled: () -> Unit = {},
        action: suspend (FileStore, Progress) -> Unit,
    ) {
        if (work != null) return
        val files = store
        val title = UiText.Resource(progressRes)
        operation = viewModelScope.launch {
            work = Work(title)
            lastMessage = null
            outOfTime = false
            val watch = launch {
                var worked = 0L
                while (true) {
                    delay(STEP)
                    if (!undecided) worked += STEP
                    if (worked >= LASTING) lasting = true
                    Background.changed()
                }
            }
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
                if (doneRes != null) notify(UiText.Resource(doneRes))
            } catch (_: CancellationException) {
                cancelled()
                notify(UiText.Resource(if (outOfTime) R.string.msg_time_is_up else R.string.msg_operation_cancelled))
            } catch (e: Exception) {
                notify(describeUiText(e))
            } finally {
                watch.cancel()
                if (lasting || outOfTime) {
                    Background.finished(title, lastMessage ?: UiText.Resource(R.string.notice_finished))
                }
                lasting = false
                work = null
                refresh()
                Background.changed()
            }
        }
    }

    private companion object {
        const val STEP = 500L
        const val LASTING = 2000L
    }
}
