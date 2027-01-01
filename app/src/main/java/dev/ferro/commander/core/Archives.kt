package dev.ferro.commander.core

import java.io.FilterOutputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream


// writeNew owns the destination stream and removes failed archives.
private class BorrowedStream(val stream: OutputStream) : FilterOutputStream(stream) {
    override fun write(bytes: ByteArray, off: Int, len: Int) = stream.write(bytes, off, len)
    override fun close() = flush()
}

fun FileStore.compress(items: List<Location>, destination: Location, progress: Progress = { _, _ -> },
                       allowExternal: Boolean = false) {
    validateSelection(items)
    requireNew(destination)
    if (items.any { contains(it, destination) }) throw StorageError(ErrorCode.ARCHIVE_INSIDE_SOURCE)
    if (items.map { it.name }.distinct().size != items.size) throw StorageError(ErrorCode.DUPLICATE_SELECTED_NAMES)
    val names = ListingBudget()
    val paths = ListingBudget()
    val plan = mutableListOf<Pair<Entry, String>>()
    var total = 0L
    for (item in items) {
        val source = get(item).stat(item) ?: throw StorageError(ErrorCode.SOURCE_MISSING)
        for (entry in tree(source, progress)) {
            val name = source.name + entry.at.path.removePrefix(source.at.path)
            checkZipPath(name)
            val path = if (entry.directory) "$name/" else name
            names.charge(path.length)
            paths.charge(entry.at)
            if (entry.size < 0 || entry.size > Long.MAX_VALUE - total) throw StorageError(ErrorCode.SOURCE_SIZE_INVALID)
            total += entry.size
            if (!allowExternal && total > MAX_EXTRACTED) {
                throw StorageError(ErrorCode.ARCHIVE_OVER_2GIB)
            }
            plan.add(entry to path)
        }
    }
    writeNew(destination) { out ->
        ZipOutputStream(BorrowedStream(out)).use { zip ->
            // Avoid generating deflate streams that trigger our own expansion guard.
            zip.setLevel(Deflater.BEST_SPEED)
            for ((entry, path) in plan) {
                progress(entry.at, 0)
                val info = ZipEntry(path)
                if (entry.modified > 0) info.time = entry.modified
                zip.putNextEntry(info)
                if (!entry.directory) {
                    get(entry.at).checkedInput(entry) { progress(entry.at, 0) }.use { input ->
                        input.transferChecked(zip, entry.size) { progress(entry.at, it) }
                    }
                }
                zip.closeEntry()
                if (entry.size <= MAX_EXTRACTED) checkZipSizes(entry.size, info.compressedSize)
            }
        }
    }
}

fun FileStore.extract(
    archive: Location,
    destination: Location,
    progress: Progress = { _, _ -> },
    maxBytes: Long = MAX_EXTRACTED,
) {
    val item = get(archive).stat(archive) ?: throw StorageError(ErrorCode.ARCHIVE_MISSING)
    val source = mountArchive(item) { progress(archive, 0) }
    source.extractionSize(listOf(source.root), maxBytes)
    extract(source, destination, progress)
}

fun FileStore.extract(source: ArchiveStorage, destination: Location, progress: Progress) {
    if (source.list(source.root).isEmpty()) throw StorageError(ErrorCode.ZIP_EMPTY)
    source.extractionSize(listOf(source.root))
    val files = if (source in sources) this else FileStore(sources + source, journal)
    files.transferNew(source.root, destination, move = false, progress)
}
