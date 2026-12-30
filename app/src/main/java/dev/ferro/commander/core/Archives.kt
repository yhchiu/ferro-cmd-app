package dev.ferro.commander.core

import java.io.FilterOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

private const val MAX_ENTRIES = 10_000
private const val MAX_DEPTH = 64
private const val MAX_EXTRACTED = 2L * 1024 * 1024 * 1024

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
            var total = 0
            fun add(entry: Entry, name: String, depth: Int) {
                progress(entry.at, 0)
                if (++total > MAX_ENTRIES || depth > MAX_DEPTH) throw StorageError("項目過多或資料夾層級過深")
                val info = ZipEntry(if (entry.directory) "$name/" else name)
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
    requireNew(destination)
    val storage = get(destination)
    val created = linkedSetOf<Location>()
    val folders = mutableSetOf<Location>()
    val seen = mutableSetOf<Location>()
    fun mkdir(at: Location) {
        if (at in folders) return
        if (created.size > MAX_ENTRIES) throw StorageError("解壓縮項目過多")
        storage.mkdir(at)
        created.add(at)
        folders.add(at)
    }

    try {
        mkdir(destination)
        ZipInputStream(get(archive).read(archive).buffered()).use { zip ->
            var total = 0L
            while (true) {
                progress(archive, 0)
                val entry = zip.nextEntry ?: break
                val path = entry.name.removeSuffix("/")
                val parts = path.split('/')
                if (parts.size > MAX_DEPTH || ':' in parts.first() || '\\' in path) {
                    throw StorageError("壓縮檔含有不支援的路徑")
                }
                var at = destination
                for ((index, part) in parts.withIndex()) {
                    at = at.child(part)
                    if (index < parts.lastIndex) mkdir(at)
                }
                if (!seen.add(at) || created.size > MAX_ENTRIES) throw StorageError("壓縮檔項目重複或過多")
                if (entry.isDirectory) {
                    if (zip.read() != -1) throw StorageError("資料夾項目格式錯誤")
                    mkdir(at)
                } else {
                    writeNew(at) { output ->
                        zip.transfer(output) { bytes ->
                            total += bytes
                            if (total > maxBytes) throw StorageError("解壓縮內容超過大小限制")
                            progress(at, bytes)
                        }
                    }
                    created.add(at)
                    if (entry.time > 0) storage.setModified(at, entry.time)
                }
                zip.closeEntry()
            }
            if (seen.isEmpty()) throw StorageError("ZIP 檔案無效或沒有內容")
        }
    } catch (e: Exception) {
        for (at in created.toList().asReversed()) runCatching { storage.delete(at) }
        throw e
    }
}
