package dev.ferro.commander.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.util.UUID

const val TEXT_LIMIT = 1024 * 1024
private val textTypes = setOf(
    "txt", "md", "log", "json", "csv", "xml", "html", "css", "js", "kt", "java", "py",
    "yml", "yaml", "ini", "toml", "conf", "sh", "sql", "ts", "srt", "properties", "svg"
)
val Entry.isText: Boolean get() = !directory && (size == 0L || extension in textTypes)

private fun checkSize(size: Long) {
    if (size > TEXT_LIMIT) throw StorageError("文字編輯器支援 1 MB 以內的檔案")
}

fun FileStore.readText(file: Location): String {
    val size = get(file).stat(file)?.size ?: throw StorageError("檔案已不存在")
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
    if (count != size) throw StorageError("檔案大小已變更，請重新開啟")
    val text = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
    } catch (_: CharacterCodingException) {
        throw StorageError("請選擇 UTF-8 文字檔")
    }
    if ('\u0000' in text) throw StorageError("無法編輯二進位檔案")
    return text
}

fun FileStore.saveText(file: Location, original: String, content: String) {
    val bytes = content.toByteArray()
    checkSize(bytes.size.toLong())
    val volume = get(file)
    if (!volume.supportsReplace) throw StorageError("此位置不支援安全覆寫")
    val temp = file.parent!!.child(".ferro-${UUID.randomUUID()}.tmp")
    writeNew(temp) { it.write(bytes) }
    try {
        if (readText(file) != original) throw StorageError("原檔已被修改，請另存新檔")
        volume.replace(temp, file)
    } catch (e: Exception) {
        runCatching { volume.delete(temp) }
        throw e
    }
}
