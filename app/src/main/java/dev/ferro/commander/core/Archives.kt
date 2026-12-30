package dev.ferro.commander.core

import java.io.FilterOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream


// writeNew owns the destination stream and removes failed archives.
private class BorrowedStream(val stream: OutputStream) : FilterOutputStream(stream) {
    override fun write(bytes: ByteArray, off: Int, len: Int) = stream.write(bytes, off, len)
    override fun close() = flush()
}

fun FileStore.compress(items: List<Location>, destination: Location, progress: Progress = { _, _ -> }) {
    validateSelection(items)
    requireNew(destination)
    if (items.any { contains(it, destination) }) throw StorageError("不能在來源資料夾內建立壓縮檔")
    if (items.map { it.name }.distinct().size != items.size) throw StorageError("選取的項目中有重複名稱")
    writeNew(destination) { out ->
        ZipOutputStream(BorrowedStream(out)).use { zip ->
            val names = ListingBudget()
            fun add(entry: Entry, name: String, depth: Int) {
                progress(entry.at, 0)
                if (depth > MAX_DEPTH) throw StorageError("項目過多或資料夾層級過深")
                checkZipPath(name)
                val info = ZipEntry(if (entry.directory) "$name/" else name)
                names.charge(info.name.length)
                if (entry.modified > 0) info.time = entry.modified
                zip.putNextEntry(info)
                if (!entry.directory) {
                    val size = get(entry.at).read(entry.at).use { input ->
                        input.transfer(zip) { progress(entry.at, it) }
                    }
                    if (size != entry.size) throw StorageError("來源大小已變更")
                }
                zip.closeEntry()
                if (entry.directory) {
                    for (child in get(entry.at).list(entry.at)) add(child, "$name/${child.name}", depth + 1)
                }
            }
            for (item in items) {
                val source = get(item).stat(item) ?: throw StorageError("來源已不存在")
                add(source, source.name, 1)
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
    val item = get(archive).stat(archive) ?: throw StorageError("壓縮檔已不存在")
    val source = mountArchive(item) { progress(archive, 0) }
    source.extractionSize(listOf(source.root), maxBytes)
    extract(source, destination, progress)
}

fun FileStore.extract(source: ArchiveStorage, destination: Location, progress: Progress) {
    if (source.list(source.root).isEmpty()) throw StorageError("ZIP 檔案沒有內容")
    source.extractionSize(listOf(source.root))
    val files = if (source in sources) this else FileStore(sources + source, journal)
    files.transferNew(source.root, destination, move = false, progress)
}
