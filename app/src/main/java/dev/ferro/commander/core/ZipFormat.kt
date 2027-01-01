package dev.ferro.commander.core

import java.io.InputStream
import java.nio.ByteBuffer
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.CRC32
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

private const val UINT_MAX = 0xffffffffL
private const val INDEX_LIMIT = 4L * 1024 * 1024

private fun valid(condition: Boolean) {
    if (!condition) throw StorageError(ErrorCode.ZIP_INCOMPLETE)
}

private fun ByteArray.u16(i: Int): Int {
    valid(i >= 0 && i <= size - 2)
    return (this[i].toInt() and 255) or ((this[i + 1].toInt() and 255) shl 8)
}

private fun ByteArray.u32(i: Int) = u16(i).toLong() or (u16(i + 2).toLong() shl 16)
private fun ByteArray.u64(i: Int): Long = (u32(i) or (u32(i + 4) shl 32)).also { valid(it >= 0) }

private fun timestamp(date: Int, time: Int): Long = runCatching {
    LocalDateTime.of(1980 + (date shr 9), (date shr 5) and 15, date and 31,
        time shr 11, (time shr 5) and 63, 2 * (time and 31))
        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}.getOrDefault(0)

/** Single-disk ZIP and ZIP64. Only the directory and the requested local headers are read. */
internal object ZipFormat : ArchiveFormat {
    override val extension = "zip"

    private data class Directory(val count: Long, val offset: Long, val length: Long, val end: Long)

    private fun directory(reader: RangeReader, checkpoint: () -> Unit): Directory {
        val last = reader.size - 22
        var footer = reader.bytesAt(last, 22, checkpoint)
        var end = last
        if (footer.u32(0) != 0x06054b50L || footer.u16(20) != 0) {
            val tail = reader.bytesAt(maxOf(0, last - 65535), minOf(reader.size, 65557L).toInt(), checkpoint)
            val i = (tail.size - 22 downTo 0).firstOrNull {
                tail.u32(it) == 0x06054b50L && it + 22 + tail.u16(it + 20) == tail.size
            } ?: throw StorageError(ErrorCode.ZIP_DIRECTORY_NOT_FOUND)
            footer = tail.copyOfRange(i, i + 22)
            end = reader.size - tail.size + i
        }
        valid(footer.u32(4) == 0L && footer.u16(8) == footer.u16(10))
        val count = footer.u16(10)
        val offset = footer.u32(16)
        val length = footer.u32(12)
        if (count != 65535 && offset != UINT_MAX && length != UINT_MAX) {
            return Directory(count.toLong(), offset, length, end)
        }
        val locator = reader.bytesAt(end - 20, 20, checkpoint)
        valid(locator.u32(0) == 0x07064b50L && locator.u32(4) == 0L && locator.u32(16) == 1L)
        val position = locator.u64(8)
        valid(position <= end - 76)
        val zip64 = reader.bytesAt(position, 56, checkpoint)
        valid(zip64.u32(0) == 0x06064b50L && zip64.u64(4) >= 44 && zip64.u64(16) == 0L)
        valid(zip64.u64(24) == zip64.u64(32))
        return Directory(zip64.u64(32), zip64.u64(48), zip64.u64(40), position)
    }

    override fun index(reader: RangeReader, checkpoint: () -> Unit): List<ArchiveMember> {
        val dir = directory(reader, checkpoint)
        if (dir.count > MAX_ENTRIES || dir.length > INDEX_LIMIT) throw StorageError(ErrorCode.ZIP_INDEX_TOO_LARGE)
        valid(dir.offset <= dir.end - dir.length)
        val data = reader.bytesAt(dir.offset, dir.length.toInt(), checkpoint)
        val names = ListingBudget()
        var i = 0
        val result = List(dir.count.toInt()) {
            checkpoint()
            valid(data.u32(i) == 0x02014b50L)
            val flags = data.u16(i + 8)
            val method = data.u16(i + 10)
            val crc = data.u32(i + 16)
            var packed = data.u32(i + 20)
            var size = data.u32(i + 24)
            var offset = data.u32(i + 42)
            val nameLength = data.u16(i + 28)
            val extra = i + 46 + nameLength
            val stop = extra + data.u16(i + 30)
            val next = stop + data.u16(i + 32)
            valid(nameLength in 1..4096 && next <= data.size && data.u16(i + 34) == 0)
            if (flags and 0x41 != 0) throw StorageError(ErrorCode.ZIP_ENCRYPTED_UNSUPPORTED)
            if (data.u16(i + 40) and 0xf000 == 0xa000) throw StorageError(ErrorCode.ZIP_SYMLINK_UNSUPPORTED)
            val raw = data.copyOfRange(i + 46, extra)
            val name = try {
                Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(raw)).toString()
            } catch (_: java.nio.charset.CharacterCodingException) {
                throw StorageError(ErrorCode.ZIP_UTF8_REQUIRED)
            }
            names.charge(name.length)
            if (size == UINT_MAX || packed == UINT_MAX || offset == UINT_MAX) {
                var pos = extra
                while (pos + 4 <= stop && data.u16(pos) != 1) pos += 4 + data.u16(pos + 2)
                valid(pos + 4 <= stop)
                val limit = pos + 4 + data.u16(pos + 2)
                valid(limit <= stop)
                pos += 4
                fun field(value: Long): Long {
                    if (value != UINT_MAX) return value
                    valid(pos + 8 <= limit)
                    return data.u64(pos).also { pos += 8 }
                }
                size = field(size)
                packed = field(packed)
                offset = field(offset)
            }
            valid(offset <= dir.offset - 30 && packed <= dir.offset - offset - 30)
            if (method == 0) valid(size == packed)
            val folder = name.endsWith('/')
            valid(!folder || size == 0L)
            val time = timestamp(data.u16(i + 14), data.u16(i + 12))
            i = next
            ZipMember(name.removeSuffix("/"), folder, size, time, raw, flags, method, crc, packed, offset, dir.offset)
        }
        valid(i == data.size)
        return result
    }
}

internal fun checkZipSizes(size: Long, packed: Long) {
    if (packed < 0 || size > MAX_EXTRACTED || (size > INDEX_LIMIT && packed < size / 1000) ||
        packed > size + maxOf(1024L * 1024, size / 50)) {
        throw StorageError(ErrorCode.ZIP_RATIO_UNSAFE)
    }
}

private class ZipMember(
    override val path: String,
    override val directory: Boolean,
    override val size: Long,
    override val modified: Long,
    private val name: ByteArray,
    private val flags: Int,
    private val method: Int,
    private val crc: Long,
    private val packed: Long,
    private val offset: Long,
    private val end: Long,
) : ArchiveMember {
    override val seekable get() = method == 0

    private fun payload(reader: RangeReader): RangeReader {
        val header = reader.bytesAt(offset, 30)
        valid(header.u32(0) == 0x04034b50L && header.u16(6) == flags && header.u16(8) == method)
        valid(header.u16(26) == name.size)
        val start = offset + 30 + name.size + header.u16(28)
        valid(start >= 0 && start <= end - packed)
        valid(reader.bytesAt(offset + 30, name.size).contentEquals(name))
        return reader.window(start, packed)
    }

    override fun openRange(reader: RangeReader): RangeReader {
        if (!seekable) throw StorageError(ErrorCode.ARCHIVE_COMPRESSED_MUST_EXTRACT)
        return payload(reader)
    }

    override fun checkRead() {
        if (method != 0 && method != 8) throw StorageError(ErrorCode.ZIP_METHOD_UNSUPPORTED)
        checkZipSizes(size, packed)
    }

    override fun open(reader: RangeReader): InputStream {
        checkRead()
        val raw = payload(reader)
        val inflater = if (method == 8) Inflater(true) else null
        val source = if (inflater != null) InflaterInputStream(raw, inflater, 64 * 1024) else raw
        return object : InputStream() {
            private var count = 0L
            private val checksum = CRC32()
            private val one = ByteArray(1)

            override fun read() = if (read(one) < 0) -1 else one[0].toInt() and 255

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                require(off >= 0 && len >= 0 && len <= b.size - off)
                if (len == 0) return 0
                val n = source.read(b, off, minOf(len.toLong(), size - count + 1).toInt())
                if (n < 0) {
                    valid(count == size)
                    if (checksum.value != crc) throw StorageError(ErrorCode.ZIP_CRC_MISMATCH)
                    if (inflater != null) valid(inflater.finished() && inflater.bytesRead == packed)
                } else {
                    count += n
                    valid(count <= size)
                    checksum.update(b, off, n)
                }
                return n
            }

            override fun close() {
                try { source.close() } finally { inflater?.end() }
            }
        }
    }
}
