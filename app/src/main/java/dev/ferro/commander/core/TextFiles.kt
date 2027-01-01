package dev.ferro.commander.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException

const val TEXT_LIMIT = 1024 * 1024
private val textTypes = setOf(
    "txt", "md", "log", "json", "csv", "xml", "html", "css", "js", "kt", "java", "py",
    "yml", "yaml", "ini", "toml", "conf", "sh", "sql", "ts", "srt", "properties", "svg"
)
val Entry.isText: Boolean get() = !directory && (size == 0L || extension in textTypes)

private fun checkSize(size: Long) {
    if (size > TEXT_LIMIT) throw StorageError(ErrorCode.TEXT_TOO_LARGE)
}

fun FileStore.readText(file: Location): String {
    val size = get(file).stat(file)?.size ?: throw StorageError(ErrorCode.FILE_MISSING)
    checkSize(size)
    return get(file).read(file).use { decodeText(it, size) }
}

internal fun decodeText(input: java.io.InputStream, size: Long): String {
    checkSize(size)
    val bytes = ByteArrayOutputStream()
    var count = 0L
    input.transfer(bytes) {
        count += it
        checkSize(count)
    }
    if (count != size) throw StorageError(ErrorCode.FILE_SIZE_CHANGED_REOPEN)
    val text = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
    } catch (_: CharacterCodingException) {
        throw StorageError(ErrorCode.TEXT_NOT_UTF8)
    }
    if ('\u0000' in text) throw StorageError(ErrorCode.TEXT_BINARY_UNSUPPORTED)
    return text
}

fun FileStore.saveText(file: Location, original: String, content: String) {
    val bytes = content.toByteArray()
    checkSize(bytes.size.toLong())
    val volume = get(file)
    if (!volume.supportsReplace) throw StorageError(ErrorCode.REPLACE_UNSUPPORTED)
    volume.requireSpace(bytes.size.toLong())
    withOutput(file) { temp ->
        writeNew(temp, bytes.size.toLong()) { it.write(bytes) }
        if (readText(file) != original) throw StorageError(ErrorCode.TEXT_MODIFIED_SAVE_AS)
        volume.replace(temp, file)
    }
}
