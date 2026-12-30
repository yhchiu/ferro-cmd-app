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
) : Storage {
    override val supportsMove = true
    override val supportsReplace = true

    fun resolve(at: Location): File {
        if (at.source != id) throw StorageError("此位置無法存取")
        var file = base
        if (!at.root) for (part in at.path.split('/')) {
            file = File(file, part)
            if (Files.isSymbolicLink(file.toPath())) throw StorageError("不支援符號連結")
        }
        return file
    }

    private fun writable(item: Location): File {
        if (item.root) throw StorageError("無法修改儲存空間根目錄")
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

    override fun list(folder: Location): List<Entry> {
        val files = resolve(folder).listFiles() ?: throw StorageError("無法讀取資料夾，請確認權限")
        return files.map { file ->
            if (Files.isSymbolicLink(file.toPath())) throw StorageError("此資料夾含有不支援的符號連結")
            entry(folder.child(file.name), file)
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

    override fun create(file: Location) = Files.newOutputStream(writable(file).toPath(), CREATE_NEW)

    override fun mkdir(folder: Location) {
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
