package dev.ferro.commander.core

/** A file that another program reads at any place. The first read opens it and compares it with [entry]. */
class StreamedFile(private val source: Storage, val entry: Entry) : AutoCloseable {
    private var reader: RangeReader? = null

    /** Fills [buffer] unless the file ends before. Returns 0 at the end. */
    fun read(offset: Long, buffer: ByteArray, length: Int = buffer.size): Int {
        if (offset >= entry.size || length == 0) return 0
        val open = reader ?: run {
            if (source.stat(entry.at) != entry) throw StorageError(ErrorCode.FILE_CHANGED_REFRESH)
            source.openReader(entry.at).also { reader = it }
        }
        if (open.size != entry.size) throw StorageError(ErrorCode.FILE_LENGTH_CHANGED)
        val requested = minOf(length.toLong(), entry.size - offset, buffer.size.toLong()).toInt()
        var total = 0
        while (total < requested) total += open.readAt(offset + total, buffer, total, requested - total)
        return total
    }

    override fun close() {
        reader?.close()
    }
}
