package dev.ferro.commander.core

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.Timeout

/** Somebody else changes a file after it was listed, or while it is open. */
class ChangedFileTest {
    @get:Rule val temp = TemporaryFolder()
    @get:Rule val limit: Timeout = Timeout.seconds(30)
    private val disk by lazy { CountingStorage(LocalStorage("test", "Disk", temp.root)) }
    private val at by lazy { disk.root.child("film.mkv") }
    private val file by lazy { temp.root.resolve("film.mkv") }
    private val buffer = ByteArray(1000)

    private fun code(action: () -> Unit) = assertThrows(StorageError::class.java) { action() }.code
    private fun listed(): Entry {
        file.writeBytes(ByteArray(3000) { 65 })
        return disk.stat(at)!!
    }

    @Test fun replacedByOneOfTheSameSize() {
        val item = listed()
        file.writeBytes(ByteArray(3000) { 66 })
        file.setLastModified(item.modified + 5000)
        assertEquals(ErrorCode.FILE_CHANGED_REFRESH, code { StreamedFile(disk, item).read(0, buffer) })
        assertEquals(ErrorCode.FILE_CHANGED_REFRESH, code { disk.checkedRange(item) {}.close() })
        assertEquals(0, disk.opened)
    }

    @Test fun changedBetweenTheCheckAndOpening() {
        val item = listed()
        for (size in listOf(2999L, 3001L)) {
            disk.size = { size }
            StreamedFile(disk, item).use { stream ->
                assertEquals(ErrorCode.FILE_LENGTH_CHANGED, code { stream.read(0, buffer) })
                assertEquals("stays an error", ErrorCode.FILE_LENGTH_CHANGED, code { stream.read(1000, buffer) })
            }
            assertEquals(ErrorCode.FILE_LENGTH_CHANGED, code { disk.checkedRange(item) {}.close() })
        }
        assertEquals(4, disk.opened)
        assertEquals(0, disk.leaks)
    }

    @Test fun endsBeforeItShould() {
        val item = listed()
        for (end in listOf(-1, 0)) {
            disk.read = { reader, offset, data, start, length ->
                if (offset >= 1500) end else reader.readAt(offset, data, start, minOf(length, (1500 - offset).toInt()))
            }
            StreamedFile(disk, item).use { stream ->
                assertEquals(1000, stream.read(0, buffer))
                assertEquals(ErrorCode.FILE_LENGTH_OR_INCOMPLETE, code { stream.read(1000, buffer) })
            }
            val output = disk.root.child("copy")
            assertThrows(StorageError::class.java) {
                FileStore(listOf(disk)).importFile(output, disk.openReader(at), item.size)
            }
            assertNull(disk.stat(output))
        }
    }

    @Test fun nothingIsOpenedForReadsAtTheEnd() {
        val item = listed()
        StreamedFile(disk, item).use {
            assertEquals(0, it.read(3000, buffer))
            assertEquals(0, it.read(Long.MAX_VALUE, buffer))
            assertEquals(0, it.read(0, buffer, 0))
            assertEquals(0, disk.opened)
            assertEquals(500, it.read(2500, buffer))
        }
        assertEquals(0, disk.leaks)
    }
}
