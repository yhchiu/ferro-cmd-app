package dev.ferro.commander.core

import java.io.File
import java.io.RandomAccessFile
import java.util.zip.CRC32

/** Counts what is asked from another storage, and whether everything that was opened is closed once. */
internal class CountingStorage(private val base: Storage) : Storage by base {
    var opened = 0
    var closed = 0
    var bytes = 0L
    var largest = 0
    val leaks get() = opened - closed

    /** What the reader says and gives, for files that change behind the back of the app. */
    var size: (Long) -> Long = { it }
    var read: (RangeReader, Long, ByteArray, Int, Int) -> Int = { reader, offset, buffer, start, length ->
        reader.readAt(offset, buffer, start, length)
    }

    override fun openReader(file: Location): RangeReader {
        opened++
        val reader = base.openReader(file)
        return object : RangeReader(size(reader.size)) {
            override fun fetch(offset: Long, buffer: ByteArray, start: Int, length: Int): Int {
                largest = maxOf(largest, length)
                return read(reader, offset, buffer, start, length).also { bytes += it.coerceAtLeast(0) }
            }

            override fun release() {
                closed++
                reader.close()
            }
        }
    }
}

/**
 * A ZIP64 file of Stored entries that consist of nothing but their last bytes. It takes no room on the
 * disk. [count] and [length] are what the file says about its index, if not the truth. Only with
 * [checksums] can the entries be read from start to end.
 */
internal fun sparseZip(
    file: File, entries: List<Triple<String, Long, String>>, count: Long? = null, length: Long? = null,
    checksums: Boolean = false,
) {
    val zeros = ByteArray(1024 * 1024)
    val sums = entries.map { (_, size, tail) ->
        val crc = CRC32()
        if (checksums) {
            var rest = size - tail.length
            while (rest > 0) {
                val n = minOf(rest, zeros.size.toLong()).toInt()
                crc.update(zeros, 0, n)
                rest -= n
            }
            crc.update(tail.toByteArray())
        }
        crc.value
    }
    fun RandomAccessFile.little(size: Int, vararg values: Long) {
        for (value in values) repeat(size) { write((value shr 8 * it).toInt()) }
    }
    RandomAccessFile(file, "rw").use { f ->
        val offsets = entries.mapIndexed { i, (name, size, tail) ->
            val start = f.filePointer
            f.little(4, 0x04034b50)
            f.little(2, 45, 0, 0, 0, 33)
            f.little(4, sums[i], 0xffffffff, 0xffffffff)
            f.little(2, name.length.toLong(), 20)
            f.writeBytes(name)
            f.little(2, 1, 16)
            f.little(8, size, size)
            f.seek(f.filePointer + size - tail.length)
            f.writeBytes(tail)
            start
        }
        val index = f.filePointer
        entries.forEachIndexed { i, (name, size, _) ->
            f.little(4, 0x02014b50)
            f.little(2, 45, 45, 0, 0, 0, 33)
            f.little(4, sums[i], 0xffffffff, 0xffffffff)
            f.little(2, name.length.toLong(), 28, 0, 0, 0)
            f.little(4, 0, 0xffffffff)
            f.writeBytes(name)
            f.little(2, 1, 24)
            f.little(8, size, size, offsets[i])
        }
        val said = length ?: (f.filePointer - index)
        f.seek(index + said)
        val end = f.filePointer
        val all = count ?: entries.size.toLong()
        f.little(4, 0x06064b50)
        f.little(8, 44)
        f.little(2, 45, 45)
        f.little(4, 0, 0)
        f.little(8, all, all, said, index)
        f.little(4, 0x07064b50, 0)
        f.little(8, end)
        f.little(4, 1)
        f.little(4, 0x06054b50)
        f.little(2, 0, 0, 0xffff, 0xffff)
        f.little(4, 0xffffffff, 0xffffffff)
        f.little(2, 0)
    }
}
