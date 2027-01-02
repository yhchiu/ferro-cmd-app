package dev.ferro.commander.core

import java.io.File
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.TimeUnit

internal const val EXPORTS = "exports"
private const val PENDING = ".pending-"
private val exportLock = Any()

/** Serialize admission, publication and collection across activity instances. */
internal class ExportCache(private val root: File, private val limit: Long = MAX_EXTRACTED) {
    private val cache = LocalStorage(EXPORTS, EXPORTS, root)
    private fun visit(folder: File, action: (File) -> Unit) {
        if (!folder.isDirectory) return
        Files.newDirectoryStream(folder.toPath()).use { entries ->
            for (path in entries) action(path.toFile())
        }
    }

    fun used(): Long = synchronized(exportLock) {
        var total = 0L
        fun add(folder: File) {
            visit(folder) { if (it.isDirectory) add(it) else total += it.length() }
        }
        add(root)
        total
    }

    fun available() = minOf(writableBytes(root.parentFile!!.usableSpace), (limit - used()).coerceAtLeast(0))

    fun clean(all: Boolean = false) = synchronized(exportLock) {
        val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
        visit(root) {
            if (all || it.name.startsWith(PENDING) || it.lastModified() < cutoff) {
                if (!it.deleteRecursively() && all) throw StorageError(ErrorCode.EXPORT_CACHE_DELETE_PARTIAL)
            }
        }
    }

    fun discard(items: List<Entry>) = synchronized(exportLock) {
        val item = items.firstOrNull() ?: return@synchronized
        if (item.at.source != EXPORTS) return@synchronized
        val batch = item.at.path.substringBefore('/')
        if (runCatching { UUID.fromString(batch).toString() }.getOrNull() == batch) {
            File(root, batch).deleteRecursively()
        }
    }

    fun stage(files: FileStore, items: List<Entry>, progress: Progress): List<Entry> = synchronized(exportLock) {
        val size = downloadSize(items)
        if (size > limit) throw StorageError(ErrorCode.EXPORT_CACHE_LIMIT)
        files.checkExport(items)
        if (!DownloadSpace(size, available()).sufficient) throw StorageError(ErrorCode.EXPORT_SPACE_OR_CACHE_LOW)
        root.mkdirs()
        val key = UUID.randomUUID().toString()
        val pending = cache.root.child(PENDING + key)
        val ready = cache.root.child(key)
        cache.mkdir(pending)
        val targets = FileStore(listOf(cache))
        try {
            val result = items.mapIndexed { index, entry ->
                progress(entry.at, 0)
                val source = files[entry.at]
                // Servers compare it while they open it.
                if (entry.directory || (source !is RemoteStorage && source.stat(entry.at) != entry)) {
                    throw StorageError(ErrorCode.SOURCE_CHANGED_RESELECT)
                }
                val parent = pending.child(index.toString())
                cache.mkdir(parent)
                val at = parent.child(entry.name)
                val checkpoint = { progress(entry.at, 0) }
                val open = if (source is RemoteStorage) source.openChecked(entry, checkpoint) else source.checkedInput(entry, checkpoint)
                open.use { input ->
                    targets.importFile(at, input, entry.size) { _, count ->
                        progress(entry.at, count)
                    }
                }
                if (cache.stat(at)?.size != entry.size) throw StorageError(ErrorCode.DOWNLOADED_SIZE_MISMATCH)
                entry.copy(at = ready.child(index.toString()).child(entry.name))
            }
            progress(ready, 0)
            cache.move(pending, ready)
            result
        } finally {
            cache.resolve(pending).deleteRecursively()
        }
    }
}

internal fun FileStore.checkExport(items: List<Entry>) {
    for ((id, group) in items.groupBy { it.at.source }) {
        val archive = get(Location(id)) as? ArchiveStorage ?: continue
        archive.extractionSize(group.map { it.at })
        group.forEach { archive.checkRead(it.at) }
    }
}
