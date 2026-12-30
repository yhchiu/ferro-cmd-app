package dev.ferro.commander.core

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

open class StorageError(message: String) : IOException(message)

/** A portable location. Connection configuration and credentials never belong in paths. */
data class Location(val source: String, val path: String = "") {
    init {
        require(source.isNotBlank())
        if (path.isNotEmpty()) path.split('/').forEach(::validateName)
    }
    val name get() = path.substringAfterLast('/')
    val root get() = path.isEmpty()
    val parent: Location? get() = if (root) null else copy(path = path.substringBeforeLast('/', ""))
    fun child(name: String): Location {
        validateName(name)
        return copy(path = if (root) name else "$path/$name")
    }

    fun contains(other: Location, ignoreCase: Boolean = false) = source == other.source &&
        (root || other.path.equals(path, ignoreCase) || other.path.startsWith("$path/", ignoreCase))
}

private fun validateName(name: String) {
    if (name.isBlank() || name == "." || name == ".." || name.any { it == '/' || it == '\\' || it.isISOControl() }) {
        throw StorageError("請輸入有效的檔案名稱")
    }
}

data class Entry(
    val at: Location,
    val directory: Boolean,
    val size: Long = 0L,
    val modified: Long = 0L,
) {
    val name get() = at.name
    val extension get() = name.substringAfterLast('.', "").lowercase()
}

/**
 * Blocking operations for one volume or server connection. Implementations must confine
 * access to their root, report missing items as null from stat, and reject overwrites
 * on create / move. A failed listing must throw rather than return partial results.
 */
interface Storage {
    val id: String
    val label: String
    val root get() = Location(id)
    val supportsMove: Boolean get() = false
    val supportsReplace: Boolean get() = false
    val ignoreCase: Boolean get() = false
    val readOnly: Boolean get() = false

    /** Capability checks must not perform I/O. Some containers only allow seeking in stored entries. */
    fun canSeek(file: Location): Boolean = false
    fun openReader(file: Location): RangeReader = throw StorageError("此來源不支援按位置讀取")

    fun stat(path: Location): Entry?
    fun sameItem(a: Location, b: Location): Boolean = a.source == b.source && a.path.equals(b.path, ignoreCase)
    /** The visitor may abort enumeration. Never use a UI result as a complete directory. */
    fun scan(folder: Location, checkpoint: () -> Unit = {}, visit: (Entry) -> Unit)
    fun list(folder: Location): List<Entry> {
        val budget = ListingBudget()
        return buildList { scan(folder) { budget.charge(it.at); add(it) } }
    }
    fun read(file: Location): InputStream
    fun create(file: Location): OutputStream
    fun mkdir(folder: Location)
    fun delete(item: Location) // Files and empty directories only.
    fun move(from: Location, to: Location): Unit = throw StorageError("此位置不支援重新命名")
    fun replace(temp: Location, to: Location): Unit = throw StorageError("此位置不支援安全覆寫")
    fun setModified(item: Location, millis: Long) {}
}

enum class Order(val label: String) { Name("名稱"), Modified("修改日期"), Size("大小"), Type("類型") }

data class Listing(
    val order: Order = Order.Name,
    val descending: Boolean = false,
    val hidden: Boolean = false,
    val query: String = "",
    val contents: Boolean = false,
) {
    fun sort(entries: List<Entry>): List<Entry> {
        val byName = compareBy<Entry, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
        val byField = when (order) {
            Order.Name -> byName
            Order.Size -> compareBy<Entry> { it.size }
            Order.Modified -> compareBy<Entry> { it.modified }
            Order.Type -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.extension }
        }.then(byName)
        return entries.sortedWith(
            compareByDescending<Entry> { it.directory }.then(if (descending) byField.reversed() else byField)
        )
    }
}
