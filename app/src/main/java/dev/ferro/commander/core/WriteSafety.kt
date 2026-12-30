package dev.ferro.commander.core

import java.io.*
import java.nio.file.Files
import java.util.UUID

const val LOCAL_RESERVE = 16L * 1024 * 1024
fun writableBytes(free: Long) = (free.coerceAtLeast(0) - LOCAL_RESERVE).coerceAtLeast(0)
internal fun Storage.requireSpace(bytes: Long) {
    if (this !is LocalStorage) return
    val free = freeBytes()
    if (bytes < 0 || free < LOCAL_RESERVE || bytes > writableBytes(free)) {
        throw StorageError("本機空間不足，需另保留 16 MiB")
    }
}

/** Subtract bytes in flight between filesystem queries, including unknown-length output. */
internal class CheckedOutput(stream: OutputStream, private val disk: LocalStorage) : FilterOutputStream(stream) {
    private var allowance = 0L
    private fun checkWrite(n: Int) {
        if (n > allowance) {
            val available = writableBytes(disk.freeBytes())
            if (n > available) throw StorageError("本機空間不足，已停止寫入")
            allowance = minOf(available, 1024L * 1024)
        }
        allowance -= n
    }

    override fun write(b: Int) {
        checkWrite(1)
        out.write(b)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        checkWrite(len)
        out.write(b, off, len)
    }
}

data class PendingFile(val target: Location, val temp: Location, val original: Entry?, val observed: Entry? = null)

/** Private records precede staging. Never infer a file's purpose from a directory listing. */
class RecoveryJournal(private val directory: File) {
    fun begin(target: Location, original: Entry?): PendingFile {
        val item = pendingFile(target, original)
        directory.mkdirs()
        val record = File(directory, item.temp.name)
        FileOutputStream(record).use { file ->
            val data = DataOutputStream(file)
            data.writeUTF(target.source)
            data.writeUTF(target.path)
            data.writeBoolean(original != null)
            if (original != null) {
                data.writeBoolean(original.directory)
                data.writeLong(original.size)
                data.writeLong(original.modified)
            }
            file.fd.sync()
        }
        return item
    }

    fun forget(temp: Location) { File(directory, temp.name).delete() }

    fun pending(files: FileStore): List<PendingFile> = buildList {
        if (!directory.isDirectory) return@buildList
        Files.newDirectoryStream(directory.toPath()).use { records ->
            for (path in records) {
                val record = path.toFile()
                val item = try {
                    DataInputStream(record.inputStream()).use { data ->
                        val target = Location(data.readUTF(), data.readUTF())
                        val original = if (data.readBoolean()) {
                            Entry(target, data.readBoolean(), data.readLong(), data.readLong())
                        } else null
                        PendingFile(target, target.parent!!.child(record.name), original)
                    }
                } catch (_: IOException) {
                    continue
                }
                val source = files.sources.find { it.id == item.temp.source } ?: continue
                val found = source.stat(item.temp)
                if (found == null) forget(item.temp) else add(item.copy(observed = found))
                if (size >= 100) break
            }
        }
    }

    /** Only called after the user confirms the displayed file and action. */
    fun recover(files: FileStore, item: PendingFile) {
        val source = files[item.temp]
        val actual = source.stat(item.temp) ?: throw StorageError("找不到暫存檔")
        if (item.observed != actual) throw StorageError("暫存檔已變更，請重新檢查")
        if (item.original != null) {
            if (item.original.copy(at = item.temp) != actual) throw StorageError("原件資料已變更，請手動檢查")
            files.requireNew(item.target)
            source.move(item.temp, item.target)
        } else {
            if (actual.directory) throw StorageError("暫存項目不是檔案")
            source.delete(item.temp)
        }
        forget(item.temp)
    }
}

internal fun pendingFile(target: Location, original: Entry?): PendingFile {
    val kind = if (original == null) "write" else "rename"
    return PendingFile(target, target.parent!!.child(".ferro-$kind-${UUID.randomUUID()}.tmp"), original)
}

internal inline fun <T> FileStore.withOutput(target: Location, block: (Location) -> T): T {
    val source = get(target)
    val temp = (journal?.begin(target, null) ?: pendingFile(target, null)).temp
    try {
        return block(temp)
    } finally {
        runCatching {
            if (source.stat(temp) != null) source.delete(temp)
            journal?.forget(temp)
        }
    }
}
