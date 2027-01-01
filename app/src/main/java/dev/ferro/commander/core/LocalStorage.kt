package dev.ferro.commander.core

import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.CREATE_NEW

class LocalStorage(
    override val id: String,
    override val label: String,
    private val base: File,
    internal val freeBytes: () -> Long = { base.usableSpace },
) : Storage {
    override val supportsMove = true
    override val supportsReplace = true

    fun resolve(at: Location): File {
        if (at.source != id) throw StorageError(ErrorCode.LOCATION_INACCESSIBLE)
        var file = base
        if (!at.root) for (part in at.path.split('/')) {
            file = File(file, part)
            if (Files.isSymbolicLink(file.toPath())) throw StorageError(ErrorCode.SYMLINK_UNSUPPORTED)
        }
        return file
    }

    private fun writable(item: Location): File {
        if (item.root) throw StorageError(ErrorCode.CANNOT_MODIFY_STORAGE_ROOT)
        return resolve(item)
    }

    private fun entry(path: Location, file: File): Entry {
        val folder = file.isDirectory
        return Entry(path, folder, if (folder) 0 else file.length(), file.lastModified())
    }

    override fun stat(path: Location): Entry? =
        resolve(path).takeIf { it.exists() }?.let { entry(path, it) }

    override fun sameItem(a: Location, b: Location) =
        a == b || Files.isSameFile(resolve(a).toPath(), resolve(b).toPath())

    override fun scan(folder: Location, checkpoint: () -> Unit, visit: (Entry) -> Unit) {
        Files.newDirectoryStream(resolve(folder).toPath()).use { files ->
            for (path in files) {
                if (Files.isSymbolicLink(path)) throw StorageError(ErrorCode.SYMLINK_IN_FOLDER)
                visit(entry(folder.child(path.fileName.toString()), path.toFile()))
            }
        }
    }

    override fun read(file: Location) = resolve(file).inputStream()
    override fun canSeek(file: Location) = file.source == id && !file.root
    override fun openReader(file: Location): RangeReader {
        val handle = RandomAccessFile(resolve(file), "r")
        try {
            return object : RangeReader(handle.length()) {
                override fun fetch(offset: Long, buffer: ByteArray, start: Int, length: Int): Int {
                    handle.seek(offset)
                    return handle.read(buffer, start, length)
                }

                override fun release() = handle.close()
            }
        } catch (e: Throwable) {
            handle.close()
            throw e
        }
    }

    override fun create(file: Location): java.io.OutputStream {
        requireSpace(0)
        return CheckedOutput(Files.newOutputStream(writable(file).toPath(), CREATE_NEW), this)
    }

    override fun mkdir(folder: Location) {
        requireSpace(0)
        Files.createDirectory(writable(folder).toPath())
    }

    override fun delete(item: Location) = Files.delete(writable(item).toPath())

    override fun move(from: Location, to: Location) {
        Files.move(writable(from).toPath(), writable(to).toPath())
    }

    override fun replace(temp: Location, to: Location) {
        Files.move(writable(temp).toPath(), writable(to).toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }

    override fun setModified(item: Location, millis: Long) {
        writable(item).setLastModified(millis)
    }
}
