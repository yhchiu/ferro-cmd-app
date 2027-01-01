package dev.ferro.commander.core

import java.io.InputStream
import java.util.UUID

internal const val MAX_ENTRIES = 10_000
internal const val MAX_DEPTH = 64
internal const val MAX_EXTRACTED = 2L * 1024 * 1024 * 1024
private const val MAX_LAYERS = 3

internal fun checkZipPath(path: String) {
    if (path.length > 1024 || ':' in path || '\\' in path ||
        path.count { it == '/' } >= MAX_DEPTH) {
        throw StorageError(ErrorCode.ARCHIVE_PATH_UNSAFE)
    }
}

/** Decoders retain metadata only. Each successful open transfers ownership of the supplied reader. */
interface ArchiveFormat {
    val extension: String
    fun index(reader: RangeReader, checkpoint: () -> Unit): List<ArchiveMember>
}

interface ArchiveMember {
    val path: String
    val directory: Boolean
    val size: Long
    val modified: Long
    val seekable: Boolean
    fun checkRead() {}
    fun open(reader: RangeReader): InputStream
    fun openRange(reader: RangeReader): RangeReader = throw StorageError(ErrorCode.ARCHIVE_MUST_EXTRACT)
}

/** A read-only layer on any seekable source, including a stored member of another archive. */
class ArchiveStorage private constructor(
    val base: Storage,
    val archive: Entry,
    val depth: Int,
    private val records: List<ArchiveMember>,
) : Storage {
    override val id = "archive-" + UUID.randomUUID()
    override val label = archive.name
    override val readOnly = true
    private val entries = linkedMapOf(root to Entry(root, true, modified = archive.modified))
    private val members = hashMapOf<Location, ArchiveMember>()
    private val children: Map<Location?, List<Entry>>

    init {
        val seen = hashSetOf<Location>()
        val budget = ListingBudget()
        for (member in records) {
            checkZipPath(member.path)
            if (member.size < 0) throw StorageError(ErrorCode.ARCHIVE_ENTRY_SIZE_INVALID)
            val at = Location(id, member.path)
            if (at.root || !seen.add(at) || (at in entries && !member.directory)) {
                throw StorageError(ErrorCode.ARCHIVE_DUPLICATE_OR_CONFLICT)
            }
            var parent = at.parent
            while (parent != null) {
                val folder = parent
                val existing = entries[folder]
                if (existing != null) {
                    if (!existing.directory) throw StorageError(ErrorCode.ARCHIVE_PATH_FILE_CONFLICT)
                    break
                }
                budget.charge(folder)
                entries[folder] = Entry(folder, true)
                parent = folder.parent
            }
            if (at !in entries) budget.charge(at)
            entries[at] = Entry(at, member.directory, member.size, member.modified)
            if (!member.directory) members[at] = member
            if (entries.size - 1 > MAX_ENTRIES) throw StorageError(ErrorCode.ARCHIVE_TOO_MANY_ENTRIES)
        }
        children = entries.values.groupBy { it.at.parent }
    }

    companion object {
        private val formats = listOf<ArchiveFormat>(ZipFormat)
        fun supports(item: Entry) = !item.directory && formats.any { it.extension == item.extension }

        fun mount(base: Storage, archive: Entry, checkpoint: () -> Unit = {}): ArchiveStorage {
            val format = formats.firstOrNull { it.extension == archive.extension }
                ?: throw StorageError(ErrorCode.ARCHIVE_FORMAT_UNSUPPORTED)
            val depth = ((base as? ArchiveStorage)?.depth ?: 0) + 1
            if (depth > MAX_LAYERS) throw StorageError(ErrorCode.ARCHIVE_MAX_NESTING)
            if (!base.canSeek(archive.at)) {
                if (base is RemoteStorage) throw StorageError(ErrorCode.ARCHIVE_REMOTE_NO_SEEK)
                throw StorageError(ErrorCode.ARCHIVE_LOCAL_NO_SEEK)
            }
            val index = base.checkedRange(archive, checkpoint).use { reader ->
                format.index(reader, checkpoint)
            }
            return ArchiveStorage(base, archive, depth, index)
        }
    }

    fun dependsOn(source: String): Boolean = base.id == source || (base as? ArchiveStorage)?.dependsOn(source) == true

    fun backedBy(at: Location): Boolean =
        (base.id == at.source && base.sameItem(archive.at, at)) || (base as? ArchiveStorage)?.backedBy(at) == true

    override fun stat(path: Location) = entries[path]
    override fun scan(folder: Location, checkpoint: () -> Unit, visit: (Entry) -> Unit) = list(folder).forEach(visit)

    override fun list(folder: Location): List<Entry> {
        if (entries[folder]?.directory != true) throw StorageError(ErrorCode.ARCHIVE_FOLDER_NOT_FOUND)
        return children[folder].orEmpty()
    }

    /** Sum disjoint subtrees in one walk, with the same output limit as direct extraction. */
    fun extractionSize(paths: Collection<Location>, maxBytes: Long = MAX_EXTRACTED): Long {
        var bytes = 0L
        fun visit(at: Location) {
            val entry = entries[at] ?: throw StorageError(ErrorCode.ARCHIVE_ENTRY_NOT_FOUND)
            if (entry.size > minOf(MAX_EXTRACTED, maxBytes) - bytes) throw StorageError(ErrorCode.ARCHIVE_EXTRACT_SIZE_LIMIT)
            bytes += entry.size
            if (entry.directory) for (child in list(at)) visit(child.at) else checkRead(at)
        }
        paths.forEach(::visit)
        return bytes
    }

    /** Read every explicit record to EOF, including empty files and directory records. */
    fun verify(progress: Progress) {
        extractionSize(listOf(root))
        val buffer = ByteArray(64 * 1024)
        base.checkedRange(archive) { progress(archive.at, 0) }.use { reader ->
            for (record in records) {
                val at = Location(id, record.path)
                progress(at, 0)
                record.open(reader.borrowed()).use { input ->
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        progress(at, count.toLong())
                    }
                }
            }
        }
    }

    private fun <T> open(at: Location, checkpoint: () -> Unit, read: (ArchiveMember, RangeReader) -> T): T {
        val member = members[at] ?: throw StorageError(ErrorCode.ARCHIVE_ENTRY_NOT_FOUND)
        val reader = base.checkedRange(archive, checkpoint)
        try {
            return read(member, reader)
        } catch (e: Throwable) {
            reader.close()
            throw e
        }
    }

    internal fun checkRead(file: Location) =
        members[file]?.checkRead() ?: throw StorageError(ErrorCode.ARCHIVE_ENTRY_NOT_FOUND)

    override fun canSeek(file: Location) = members[file]?.seekable == true
    override fun openReader(file: Location): RangeReader = openReader(file) {}
    internal fun openReader(file: Location, checkpoint: () -> Unit) =
        open(file, checkpoint) { member, reader -> member.openRange(reader) }
    override fun read(file: Location): InputStream = read(file) {}
    internal fun read(file: Location, checkpoint: () -> Unit) =
        open(file, checkpoint) { member, reader -> member.open(reader) }

    private fun immutable(): Nothing = throw StorageError(ErrorCode.ARCHIVE_READ_ONLY)
    override fun create(file: Location) = immutable()
    override fun mkdir(folder: Location) = immutable()
    override fun delete(item: Location) = immutable()
}

fun FileStore.mountArchive(item: Entry, checkpoint: () -> Unit = {}) =
    ArchiveStorage.mount(get(item.at), item, checkpoint)
