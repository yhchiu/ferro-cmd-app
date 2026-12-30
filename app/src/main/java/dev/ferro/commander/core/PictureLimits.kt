package dev.ferro.commander.core

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal const val IMAGE_LIMIT = 8L * 1024 * 1024
internal const val BITMAP_LIMIT = 12 * 1024 * 1024
internal const val METADATA_LIMIT = 256 * 1024

internal fun sampleSize(width: Int, height: Int, edge: Int, maxPixels: Long = 100_000_000L): Int {
    if (width !in 1..32768 || height !in 1..32768 || width.toLong() * height > maxPixels) {
        throw StorageError("圖片尺寸過大或格式不支援")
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

/** Give ExifInterface only a bounded TIFF payload, never an untrusted container stream. */
internal fun InputStream.exifSegment(size: Long): ByteArray? {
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
