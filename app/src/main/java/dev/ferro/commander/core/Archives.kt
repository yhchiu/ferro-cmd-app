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
    if (items.any { contains(it, destination) }) throw StorageError("不能在來源資料夾內建立壓縮檔")
    if (items.map { it.name }.distinct().size != items.size) throw StorageError("選取的項目中有重複名稱")
    val names = ListingBudget()
    val paths = ListingBudget()
    val plan = mutableListOf<Pair<Entry, String>>()
    var total = 0L
    for (item in items) {
        val source = get(item).stat(item) ?: throw StorageError("來源已不存在")
        for (entry in tree(source, progress)) {
            val name = source.name + entry.at.path.removePrefix(source.at.path)
            checkZipPath(name)
            val path = if (entry.directory) "$name/" else name
            names.charge(path.length)
            paths.charge(entry.at)
            if (entry.size < 0 || entry.size > Long.MAX_VALUE - total) throw StorageError("來源大小無效")
            total += entry.size
            if (!allowExternal && total > MAX_EXTRACTED) {
                throw StorageError("內容超過 2 GiB，請分批壓縮或勾選由其他工具解壓")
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
