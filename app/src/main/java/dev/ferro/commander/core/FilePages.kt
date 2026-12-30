package dev.ferro.commander.core

internal const val QUERY_LIMIT = 1024
private const val TEXT_PAGE = 16 * 1024
private const val HEX_PAGE = 1024

internal data class FilePage(
    val anchor: Long, val start: Long, val end: Long, val size: Long,
    val hex: Boolean, val lines: List<String>,
) {
    val previous get() = (anchor - pageBytes(hex)).coerceAtLeast(0)
    val next get() = anchor + minOf(size - anchor, pageBytes(hex).toLong())
}

private fun pageBytes(hex: Boolean) = if (hex) HEX_PAGE else TEXT_PAGE

internal fun tailOffset(size: Long, hex: Boolean): Long {
    return (size - pageBytes(hex)).coerceAtLeast(0)
}

/** Use identical boundaries on adjacent pages, including split four-byte UTF-8 characters. */
internal fun RangeReader.page(anchor: Long, hex: Boolean): FilePage {
    require(anchor in 0..size)
    val count = minOf(size - anchor, pageBytes(hex).toLong()).toInt()
    val bytes = bytesAt(anchor, minOf(size - anchor, count + if (hex) 0L else 3L).toInt())
    if (hex) {
        val digits = "0123456789ABCDEF"
        val rows = (0 until count step 8).map { row ->
            buildString {
                append((anchor + row).toString(16).padStart(16, '0'))
                append("  ")
                for (i in row until minOf(row + 8, count)) {
                    val value = bytes[i].toInt() and 255
                    append(digits[value shr 4]).append(digits[value and 15]).append(' ')
                }
            }
        }
        return FilePage(anchor, anchor, anchor + count, size, true, rows)
    }
    fun boundary(pos: Int): Int {
        var i = pos
        while (i < bytes.size && i - pos < 3 && bytes[i].toInt() and 0xc0 == 0x80) i++
        return i
    }
    val begin = if (anchor == 0L) 0 else boundary(0)
    val end = boundary(count)
    val text = String(bytes, begin, end - begin, Charsets.UTF_8).replace('\u0000', '␀')
    val rows = buildList {
        for (line in text.lineSequence()) {
            var p = 0
            while (line.length - p > 512) {
                val stop = p + if (line[p + 511].isHighSurrogate()) 511 else 512
                add(line.substring(p, stop))
                p = stop
            }
            add(line.substring(p))
        }
    }
    return FilePage(anchor, anchor + begin, anchor + end, size, false, rows)
}

internal fun queryBytes(input: String, hex: Boolean): ByteArray {
    if (input.isEmpty() || input.length > QUERY_LIMIT) throw StorageError("請輸入 1 至 1024 個字元")
    if (!hex) return input.toByteArray()
    val s = input.filterNot { it.isWhitespace() }
    if (s.isEmpty() || s.length % 2 != 0 || s.any { it.digitToIntOrNull(16) == null }) {
        throw StorageError("請輸入成對的十六進位數字，例如 41 42")
    }
    return ByteArray(s.length / 2) { i -> (16 * s[2 * i].digitToInt(16) + s[2 * i + 1].digitToInt(16)).toByte() }
}

/** KMP keeps only the matched length across short reads and block boundaries. */
internal fun RangeReader.findBytes(from: Long, needle: ByteArray, checkpoint: (Long) -> Unit): Long? {
    require(from in 0..size && needle.size in 1..4 * QUERY_LIMIT)
    val prefix = IntArray(needle.size)
    var matched = 0
    for (i in 1 until needle.size) {
        while (matched > 0 && needle[i] != needle[matched]) matched = prefix[matched - 1]
        if (needle[i] == needle[matched]) matched++
        prefix[i] = matched
    }
    matched = 0
    var offset = from
    val block = ByteArray(64 * 1024)
    while (offset < size) {
        checkpoint(offset)
        val n = readAt(offset, block)
        for (i in 0 until n) {
            while (matched > 0 && block[i] != needle[matched]) matched = prefix[matched - 1]
            if (block[i] == needle[matched]) matched++
            if (matched == needle.size) return offset + i + 1 - matched
        }
        offset += n
    }
    return null
}

internal fun <T> Storage.view(item: Entry, block: (RangeReader) -> T): T {
    if (!canSeek(item.at)) throw StorageError("無法定位，請先複製或解壓至一般資料夾")
    if (stat(item.at) != item) throw StorageError("檔案已變更，請重新整理")
    return openReader(item.at).use {
        if (it.size != item.size) throw StorageError("檔案長度已變更")
        block(it)
    }
}
