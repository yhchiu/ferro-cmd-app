package dev.ferro.commander.core

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal const val IMAGE_LIMIT = 8L * 1024 * 1024
internal const val BITMAP_LIMIT = 12 * 1024 * 1024
internal const val METADATA_LIMIT = 256 * 1024

internal fun sampleSize(width: Int, height: Int, edge: Int, maxPixels: Long = 100_000_000L): Int {
    if (width !in 1..32768 || height !in 1..32768 || width.toLong() * height > maxPixels) {
        throw StorageError(ErrorCode.IMAGE_DIMENSIONS_INVALID)
    }
    require(edge > 0)
    var step = 1
    while (true) {
        val w = (width + step - 1) / step
        val h = (height + step - 1) / step
        if (maxOf(w, h) <= edge && 4L * w * h <= BITMAP_LIMIT) return step
        step *= 2
    }
}

/** Locate the TIFF payload without trusting container lengths. */
internal fun InputStream.exifSegment(
    size: Long,
    container: (ByteArray, Int) -> IntRange? = { _, _ -> null },
): ByteArray? {
    if (size < 8) return null
    val data = ByteArray(minOf(size, METADATA_LIMIT.toLong()).toInt())
    var length = 0
    while (length < data.size) {
        val n = read(data, length, data.size - length)
        if (n <= 0) break
        length += n
    }
    if (length < 8) return null
    val buffer = ByteBuffer.wrap(data, 0, length)
    val signature = "Exif\u0000\u0000".toByteArray()
    fun matches(i: Int, prefix: ByteArray) = i <= length - prefix.size && prefix.indices.all { data[i + it] == prefix[it] }
    fun payload(i: Int, count: Int): ByteArray? {
        if (count < 8 || count > length - i) return null
        val start = if (matches(i, signature)) i + signature.size else i
        if (start > i + count - 8) return null
        val header = buffer.order(ByteOrder.BIG_ENDIAN).getInt(start)
        if (header != 0x49492a00 && header != 0x4d4d002a) return null
        return signature + data.copyOfRange(start, i + count)
    }

    if (buffer.getShort(0).toInt() and 0xffff == 0xffd8) {
        var i = 2
        while (i <= length - 4 && data[i] == (-1).toByte()) {
            val marker = data[i + 1].toInt() and 255
            if (marker == 0xda || marker == 0xd9) break
            if (marker == 255) { i++; continue }
            val n = buffer.getShort(i + 2).toInt() and 0xffff
            if (n < 2 || n > length - i - 2) return null
            if (marker == 0xe1 && matches(i + 4, signature)) return payload(i + 4, n - 2)
            i += n + 2
        }
        return null
    }
    if (matches(4, "ftyp".toByteArray())) {
        val range = container(data, length) ?: return null
        if (range.first < 0 || range.last >= length || range.isEmpty()) return null
        return payload(range.first, range.last - range.first + 1)
    }
    val webp = matches(0, "RIFF".toByteArray()) && matches(8, "WEBP".toByteArray())
    if (!webp && buffer.getInt(0) != 0x89504e47.toInt()) return payload(0, length)
    if (webp) buffer.order(ByteOrder.LITTLE_ENDIAN)
    val tag = (if (webp) "EXIF" else "eXIf").toByteArray()
    var i = if (webp) 12 else 8
    while (i <= length - 8) {
        val n = buffer.getInt(if (webp) i + 4 else i)
        if (n < 0 || n > length - i - 8) return null
        if (matches(if (webp) i else i + 4, tag)) return payload(i + 8, n)
        i += 8 + n + if (webp) n % 2 else 4
    }
    return null
}

internal data class PhotoFields(val date: String?, val orientation: Int) {
    val isFlipped get() = orientation in setOf(2, 4, 5, 7)
    val rotationDegrees get() = when (orientation) {
        3, 4 -> 180
        6, 7 -> 90
        5, 8 -> 270
        else -> 0
    }
}

/** Only IFD0 and its EXIF subdirectory are needed. Never allocate from a declared count. */
internal fun photoFields(segment: ByteArray): PhotoFields? {
    if (segment.size < 14 || segment.size > METADATA_LIMIT + 6) return null
    val tiff = ByteBuffer.wrap(segment, 6, segment.size - 6).slice()
    when (tiff.getInt(0)) {
        0x49492a00 -> tiff.order(ByteOrder.LITTLE_ENDIAN)
        0x4d4d002a -> tiff.order(ByteOrder.BIG_ENDIAN)
        else -> return null
    }
    var date: String? = null
    var original: String? = null
    var orientation: Int? = null
    var exif = 0
    fun short(i: Int) = tiff.getShort(i).toInt() and 65535
    fun directory(offset: Int, primary: Boolean): Boolean {
        if (offset !in 8..tiff.limit() - 2) return false
        val count = short(offset)
        if (count > (tiff.limit() - offset - 2) / 12) return false
        for (index in 0 until count) {
            val pos = offset + 2 + index * 12
            val tag = short(pos)
            val type = short(pos + 2)
            val n = tiff.getInt(pos + 4)
            val value = tiff.getInt(pos + 8)
            when (tag) {
                0x0112 -> if (primary && type == 3 && n == 1) orientation = short(pos + 8)
                0x8769 -> if (primary && type == 4 && n == 1) exif = value
                0x0132, 0x9003 -> {
                    if (type != 2 || n !in 19..20 || value !in 8..tiff.limit() - n) continue
                    val text = String(segment, 6 + value, 19, Charsets.US_ASCII)
                    if (tag == 0x9003) original = text else date = text
                }
            }
        }
        return true
    }
    if (!directory(tiff.getInt(4), true)) return null
    if (exif != 0) directory(exif, false)
    if (original == null && date == null && orientation == null) return null
    return PhotoFields(original ?: date, orientation ?: 1)
}
