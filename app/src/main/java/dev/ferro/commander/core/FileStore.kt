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
class FileStore(val sources: List<Storage>) {
    private val byId = sources.associateBy { it.id }
    init {
        require(sources.isNotEmpty() && byId.size == sources.size)
    }

    operator fun get(at: Location): Storage = byId[at.source] ?: throw StorageError("此位置已離線")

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
                                    val text = if (source is FtpStorage) {
                                        source.searchReader(entry.at, checkpoint).use { decodeText(it, entry.size) }
                                    } else readText(entry.at)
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
        if (get(at).stat(at) != null) throw StorageError("「${at.name}」已存在")
    }

    fun create(at: Location, folder: Boolean) {
        requireNew(at)
        if (folder) get(at).mkdir(at) else writeNew(at) {}
    }

    fun rename(at: Location, name: String) {
        val target = at.parent?.child(name) ?: throw StorageError("無法重新命名根目錄")
        if (target == at) return
        requireNew(target)
        get(at).move(at, target)
    }

    fun importFile(at: Location, input: InputStream, progress: Progress = { _, _ -> }) {
        requireNew(at)
        writeNew(at) { input.transfer(it) { bytes -> progress(at, bytes) } }
    }

    internal fun writeNew(at: Location, write: (OutputStream) -> Unit) {
        val storage = get(at)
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
        if (paths.size != items.size || paths.isEmpty() || paths.any { it.root }) throw StorageError("選取的項目無效")
        for (item in paths) {
            var parent = item.parent
            while (parent != null) {
                if (parent in paths) throw StorageError("請勿同時選取資料夾與其內容")
                parent = parent.parent
            }
        }
    }

    internal fun validateTransfer(items: List<Location>, folder: Location, move: Boolean) {
        validateSelection(items)
        if (get(folder).readOnly) throw StorageError("請選擇可寫入的目的資料夾")
        if (move && items.any { get(it).readOnly }) throw StorageError("唯讀項目只能複製")
        for ((id, paths) in items.groupBy { it.source }) {
            (byId[id] as? ArchiveStorage)?.extractionSize(paths)
        }
    }

    /** Non-interactive callers require the entire set of target names to be free. */
    fun transfer(items: List<Location>, folder: Location, move: Boolean, progress: Progress = { _, _ -> }) {
        validateTransfer(items, folder, move)
        val targets = items.map { item ->
            if (contains(item, folder)) throw StorageError("目的地不可位於來源資料夾內")
            folder.child(item.name).also { requireNew(it) }
        }
        if (targets.distinct().size != targets.size) throw StorageError("選取的項目中有重複名稱")
        items.forEachIndexed { index, item -> transferNew(item, targets[index], move, progress) }
    }

    internal fun transferNew(item: Location, target: Location, move: Boolean, progress: Progress) {
        requireNew(target)
        progress(item, 0)
        if (move && item.source == target.source && get(item).supportsMove) {
            get(item).move(item, target)
        } else {
            val source = get(item).stat(item) ?: throw StorageError("來源已不存在")
            val copied = mutableListOf<Copied>()
            try {
                copy(source, target, copied, progress)
            } catch (e: Exception) {
                // Only remove destinations created by this operation.
                copied.asReversed().forEach { runCatching { get(it.target).delete(it.target) } }
                throw e
            }
            if (move) {
                // Do not recursively delete the source. New or modified files must survive.
                for ((record, _) in copied.asReversed()) {
                    val from = record.at
                    progress(from, 0)
                    if (!record.directory && get(from).stat(from) != record) {
                        throw StorageError("來源已變更，已保留原始檔案")
                    }
                    get(from).delete(from)
                }
            }
        }
    }

    private data class Copied(val source: Entry, val target: Location)

    private fun copy(source: Entry, out: Location, copied: MutableList<Copied>, progress: Progress) {
        progress(source.at, 0)
        if (source.directory) {
            get(out).mkdir(out)
            copied.add(Copied(source, out))
            for (child in get(source.at).list(source.at)) copy(child, out.child(child.name), copied, progress)
        } else {
            get(source.at).read(source.at).use { input ->
                writeNew(out) { output ->
                    val count = input.transfer(output) { progress(source.at, it) }
                    if (count != source.size) throw StorageError("來源大小已變更")
                }
                copied.add(Copied(source, out))
            }
            if (get(out).stat(out)?.size != source.size) throw StorageError("寫入的檔案大小不符")
        }
        if (source.modified > 0) get(out).setModified(out, source.modified)
    }

    fun delete(items: List<Location>, progress: Progress = { _, _ -> }) {
        validateSelection(items)
        for (item in items) remove(item, progress)
    }

    internal fun remove(item: Location, progress: Progress) {
        progress(item, 0)
        if (get(item).stat(item)?.directory == true) {
            for (child in get(item).list(item)) remove(child.at, progress)
        }
        get(item).delete(item)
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
