package dev.ferro.commander.core

import java.io.InputStream
import java.io.OutputStream
import java.util.ArrayDeque

typealias Progress = (Location, Long) -> Unit

/** A staged writer publishes only on close. On failure it owns cleanup of its private file. */
internal interface StagedUpload {
    fun abort()
}

/** One snapshot of all mounted sources for the duration of an operation. */
class FileStore(val sources: List<Storage>, internal val journal: RecoveryJournal? = null) {
    private val byId = sources.associateBy { it.id }
    init {
        require(sources.isNotEmpty() && byId.size == sources.size)
    }

    operator fun get(at: Location): Storage = byId[at.source] ?: throw StorageError(ErrorCode.LOCATION_OFFLINE)

    internal fun contains(parent: Location, candidate: Location) =
        parent.source == candidate.source && parent.contains(candidate, get(parent).ignoreCase)

    fun list(folder: Location, options: Listing, checkpoint: () -> Unit = {}): List<Entry> {
        val result = browse(folder, options, checkpoint)
        if (result.limited) throw ListingLimit()
        return result.entries
    }

    fun browse(folder: Location, options: Listing, checkpoint: () -> Unit = {}): BrowseResult {
        val queue = ArrayDeque<Location>()
        queue.add(folder)
        val budget = ListingBudget()
        val result = mutableListOf<Entry>()
        val query = options.query.trim()
        var contentBudget = if (get(folder) is ArchiveStorage) 16L * TEXT_LIMIT else Long.MAX_VALUE
        var limited = false
        var skipped = 0
        while (queue.isNotEmpty()) {
            checkpoint()
            val dir = queue.removeFirst()
            try {
                get(dir).scan(dir, checkpoint) { entry ->
                    checkpoint()
                    if (!options.hidden && entry.name.startsWith('.')) return@scan
                    val recurse = query.isNotEmpty() && entry.directory
                    val matches = entry.name.contains(query, ignoreCase = true) ||
                        (options.contents && entry.isText && run {
                            if (entry.size !in 0..TEXT_LIMIT.toLong() || entry.size > contentBudget) {
                                skipped++
                                false
                            } else {
                                contentBudget -= entry.size
                                try {
                                    val source = get(entry.at)
                                    val text = source.checkedInput(entry, checkpoint).use { decodeText(it, entry.size) }
                                    text.contains(query, ignoreCase = true)
                                } catch (_: java.io.IOException) {
                                    skipped++
                                    false
                                }
                            }
                        })
                    if (matches || recurse) budget.charge(entry.at)
                    if (recurse) queue.add(entry.at)
                    if (matches) result.add(entry)
                }
            } catch (_: ListingLimit) {
                limited = true
                break
            } catch (e: java.io.IOException) {
                if (dir == folder) throw e
                skipped++
            }
        }
        checkpoint()
        return BrowseResult(options.sort(result), limited, skipped)
    }

    internal fun requireNew(at: Location) {
        if (get(at).stat(at) != null) throw StorageError(ErrorCode.ALREADY_EXISTS, at.name)
    }

    fun create(at: Location, folder: Boolean) {
        requireNew(at)
        if (folder) get(at).mkdir(at) else writeNew(at) {}
    }

    fun rename(at: Location, name: String) {
        val target = at.parent?.child(name) ?: throw StorageError(ErrorCode.CANNOT_RENAME_ROOT)
        if (target == at) return
        requireNew(target)
        get(at).move(at, target)
    }

    fun importFile(at: Location, input: InputStream, expected: Long = -1, progress: Progress = { _, _ -> }) {
        requireNew(at)
        writeNew(at, expected.coerceAtLeast(0)) { out ->
            input.transferChecked(out, expected) { progress(at, it) }
        }
    }

    internal fun writeNew(at: Location, expected: Long = 0, write: (OutputStream) -> Unit) {
        val storage = get(at)
        storage.requireSpace(expected)
        if (storage is LocalStorage) {
            withOutput(at) { temp ->
                storage.create(temp).buffered().use(write)
                storage.requireSpace(0)
                storage.move(temp, at)
            }
            return
        }
        val stream = storage.create(at)
        if (stream is StagedUpload) {
            try {
                val output = stream.buffered()
                write(output)
                output.close()
            } catch (e: Exception) {
                runCatching { stream.abort() }
                throw e
            }
            return
        }
        try {
            stream.buffered().use(write)
        } catch (e: Exception) {
            runCatching { storage.delete(at) }
            throw e
        }
    }

    internal fun validateSelection(items: List<Location>) {
        val paths = items.toSet()
        if (paths.size != items.size || paths.isEmpty() || paths.any { it.root }) throw StorageError(ErrorCode.INVALID_SELECTION)
        for (item in paths) {
            var parent = item.parent
            while (parent != null) {
                if (parent in paths) throw StorageError(ErrorCode.SELECTION_CONTAINS_CHILD)
                parent = parent.parent
            }
        }
    }

    internal fun validateTransfer(items: List<Location>, folder: Location, move: Boolean) {
        validateSelection(items)
        if (get(folder).readOnly) throw StorageError(ErrorCode.READ_ONLY_DESTINATION)
        if (move && items.any { get(it).readOnly }) throw StorageError(ErrorCode.READ_ONLY_COPY_ONLY)
        for ((id, paths) in items.groupBy { it.source }) {
            (byId[id] as? ArchiveStorage)?.extractionSize(paths)
        }
    }

    internal fun preflight(items: List<Location>, folder: Location, move: Boolean, progress: Progress) {
        val target = get(folder)
        if (target !is LocalStorage) return
        var total = 0L
        for (item in items) {
            if (move && item.source == folder.source) continue
            // Budget the complete selection before publishing even the first merged child.
            val entry = get(item).stat(item) ?: throw StorageError(ErrorCode.SOURCE_MISSING)
            val bytes = downloadSize(tree(entry, progress))
            if (bytes > Long.MAX_VALUE - total) throw StorageError(ErrorCode.TOTAL_SIZE_TOO_LARGE)
            total += bytes
        }
        target.requireSpace(total)
    }

    /** Non-interactive callers require the entire set of target names to be free. */
    fun transfer(items: List<Location>, folder: Location, move: Boolean, progress: Progress = { _, _ -> }) {
        validateTransfer(items, folder, move)
        val targets = items.map { item ->
            if (contains(item, folder)) throw StorageError(ErrorCode.DESTINATION_INSIDE_SOURCE)
            folder.child(item.name).also { requireNew(it) }
        }
        if (targets.distinct().size != targets.size) throw StorageError(ErrorCode.DUPLICATE_SELECTED_NAMES)
        preflight(items, folder, move, progress)
        items.forEachIndexed { index, item -> transferNew(item, targets[index], move, progress) }
    }

    internal fun transferNew(item: Location, target: Location, move: Boolean, progress: Progress) {
        requireNew(target)
        progress(item, 0)
        if (move && item.source == target.source && get(item).supportsMove) {
            get(item).move(item, target)
        } else {
            val source = get(item).stat(item) ?: throw StorageError(ErrorCode.SOURCE_MISSING)
            val copied = mutableListOf<Entry>()
            try {
                copy(source, target, copied, progress)
            } catch (e: Exception) {
                // Only remove destinations created by this operation.
                copied.asReversed().forEach { item ->
                    runCatching { get(target).delete(copyTarget(source, target, item)) }
                }
                throw e
            }
            if (move) {
                // Do not recursively delete the source. New or modified files must survive.
                for (record in copied.asReversed()) {
                    val from = record.at
                    progress(from, 0)
                    if (!record.directory && get(from).stat(from) != record) {
                        throw StorageError(ErrorCode.SOURCE_CHANGED_KEPT)
                    }
                    get(from).delete(from)
                }
            }
        }
    }

    // Reconstruct destinations on demand. Retaining the shared prefix once per member
    // would make both memory usage and the entry budget depend on the output folder.
    private fun copyTarget(source: Entry, out: Location, item: Entry): Location {
        val relative = item.at.path.removePrefix(source.at.path).removePrefix("/")
        return if (relative.isEmpty()) out else out.copy(path = out.path + "/" + relative)
    }

    /** Finish the bounded walk before any changes. Parents precede their children. */
    internal fun tree(root: Entry, progress: Progress): List<Entry> {
        val pending = ArrayDeque<Pair<Entry, Int>>()
        val entries = mutableListOf<Entry>()
        val budget = ListingBudget()
        // The synthetic mount point is not an archive member.
        if (!root.at.root) budget.charge(root.at)
        pending.add(root to if (root.at.root) 0 else 1)
        while (pending.isNotEmpty()) {
            val (item, depth) = pending.removeFirst()
            progress(item.at, 0)
            entries.add(item)
            if (item.directory) get(item.at).scan(item.at, { progress(item.at, 0) }) {
                progress(it.at, 0)
                if (depth >= MAX_DEPTH) throw StorageError(ErrorCode.FOLDER_TOO_DEEP)
                budget.charge(it.at)
                pending.add(it to depth + 1)
            }
        }
        return entries
    }

    private fun copy(source: Entry, out: Location, copied: MutableList<Entry>, progress: Progress) {
        val entries = tree(source, progress)
        val volume = get(out)
        if (volume is LocalStorage) volume.requireSpace(downloadSize(entries))
        for (item in entries) {
            val target = copyTarget(source, out, item)
            progress(item.at, 0)
            if (item.directory) {
                volume.mkdir(target)
                copied.add(item)
            } else {
                get(item.at).checkedInput(item) { progress(item.at, 0) }.use { input ->
                    writeNew(target, item.size) { output ->
                        input.transferChecked(output, item.size) { progress(item.at, it) }
                    }
                    copied.add(item)
                }
                if (volume.stat(target)?.size != item.size) throw StorageError(ErrorCode.WRITTEN_SIZE_MISMATCH)
            }
        }
        for (item in copied.asReversed()) {
            if (item.modified > 0) volume.setModified(copyTarget(source, out, item), item.modified)
        }
    }

    fun delete(items: List<Location>, progress: Progress = { _, _ -> }) {
        validateSelection(items)
        for (item in items) remove(item, progress)
    }

    internal fun remove(item: Location, progress: Progress) {
        progress(item, 0)
        val root = get(item).stat(item) ?: throw StorageError(ErrorCode.FILE_NOT_FOUND)
        for (entry in tree(root, progress).asReversed()) {
            progress(entry.at, 0)
            get(entry.at).delete(entry.at)
        }
    }
}

internal fun InputStream.transfer(output: OutputStream, onChunk: (Long) -> Unit): Long {
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val count = read(buffer)
        if (count < 0) return total
        onChunk(count.toLong())
        output.write(buffer, 0, count)
        total += count
    }
}

internal fun InputStream.transferChecked(output: OutputStream, expected: Long, onChunk: (Long) -> Unit) {
    var remaining = expected
    transfer(output) { count ->
        if (expected >= 0) {
            if (count > remaining) throw StorageError(ErrorCode.SOURCE_SIZE_CHANGED)
            remaining -= count
        }
        onChunk(count)
    }
    if (remaining > 0) throw StorageError(ErrorCode.SOURCE_INCOMPLETE)
}
