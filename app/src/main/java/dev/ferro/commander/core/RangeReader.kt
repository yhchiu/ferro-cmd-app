package dev.ferro.commander.core

import java.io.InputStream

/**
 * One independently owned handle. Positional reads leave the seek cursor unchanged.
 * Short reads are allowed. EOF is -1, and a premature EOF signals a changed source.
 */
abstract class RangeReader(val size: Long) : InputStream() {
    init { require(size >= 0) }

    var position = 0L
        private set
    @Volatile private var closed = false
    internal val isClosed get() = closed
    /** What was opened, to find out later whether it is still the same. Servers tell it on the way. */
    internal var entry: Entry? = null
    private val single = ByteArray(1)

    protected abstract fun fetch(offset: Long, buffer: ByteArray, start: Int, length: Int): Int
    protected abstract fun release()

    fun readAt(offset: Long, buffer: ByteArray, start: Int = 0, length: Int = buffer.size - start): Int {
        if (closed) throw StorageError(ErrorCode.READER_CLOSED)
        require(offset >= 0 && start >= 0 && length >= 0 && length <= buffer.size - start)
        if (length == 0) return 0
        if (offset >= size) return -1
        val count = minOf(length.toLong(), size - offset).toInt()
        val actual = fetch(offset, buffer, start, count)
        if (actual !in 1..count) throw StorageError(ErrorCode.FILE_LENGTH_OR_INCOMPLETE)
        return actual
    }

    fun seek(offset: Long) {
        require(offset >= 0)
        position = offset
    }

    final override fun read(buffer: ByteArray, off: Int, len: Int): Int =
        readAt(position, buffer, off, len).also { if (it > 0) position += it }

    final override fun read() = if (read(single) < 0) -1 else single[0].toInt() and 255

    final override fun skip(n: Long): Long {
        val delta = n.coerceIn(0L, (size - position).coerceAtLeast(0))
        position += delta
        return delta
    }

    fun bytesAt(offset: Long, length: Int, checkpoint: () -> Unit = {}): ByteArray {
        checkRange(offset, length.toLong())
        val data = ByteArray(length)
        var done = 0
        while (done < length) {
            checkpoint()
            done += readAt(offset + done, data, done)
        }
        return data
    }

    /** Transfers ownership to a window whose reads cannot escape the specified range. */
    fun window(offset: Long, length: Long): RangeReader {
        checkRange(offset, length)
        val parent = this
        return object : RangeReader(length) {
            private val base = offset
            override fun fetch(offset: Long, buffer: ByteArray, start: Int, length: Int) =
                parent.readAt(base + offset, buffer, start, length)
            override fun release() = parent.close()
        }
    }

    /** A member decoder may close this cursor without closing the archive verification session. */
    internal fun borrowed(): RangeReader = object : RangeReader(size) {
        override fun fetch(offset: Long, buffer: ByteArray, start: Int, length: Int) =
            this@RangeReader.readAt(offset, buffer, start, length)
        override fun release() = Unit
    }

    private fun checkRange(offset: Long, length: Long) {
        if (offset < 0 || length < 0 || offset > size - length) throw StorageError(ErrorCode.READ_OUT_OF_RANGE)
    }

    final override fun close() {
        if (!closed) {
            closed = true
            release()
        }
    }
}

/** Keep slow FTP parent scans cancellable even through nested archives. */
internal fun Storage.checkedRange(item: Entry, checkpoint: () -> Unit): RangeReader {
    checkpoint()
    if (!canSeek(item.at)) throw StorageError(ErrorCode.SEEK_COPY_FIRST)
    val reader = if (this is RemoteStorage) openChecked(item, checkpoint) else {
        if (stat(item.at) != item) throw StorageError(ErrorCode.FILE_CHANGED_REFRESH)
        if (this is ArchiveStorage) openReader(item.at, checkpoint) else openReader(item.at)
    }
    if (reader.size != item.size) {
        reader.close()
        throw StorageError(ErrorCode.FILE_LENGTH_CHANGED)
    }
    return reader
}

internal fun Storage.checkedInput(item: Entry, checkpoint: () -> Unit): InputStream = when (this) {
    is RemoteStorage -> openInput(item, checkpoint)
    is ArchiveStorage -> read(item.at, checkpoint)
    else -> read(item.at)
}
