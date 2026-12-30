package dev.ferro.commander.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream

class WriteGuardTest {
    @get:Rule val tmp = TemporaryFolder()
    private var free = LOCAL_RESERVE + 100
    private val source by lazy { LocalStorage("a", "A", tmp.newFolder()) }
    private val dest by lazy { LocalStorage("b", "B", tmp.newFolder()) { free } }
    private val journal by lazy { RecoveryJournal(tmp.newFolder()) }
    private val files by lazy { FileStore(listOf(source, dest), journal) }

    @Test fun replacementNeedsFullNewSizeAndPreservesOldFile() = runBlocking {
        val item = source.root.child("file")
        val out = dest.root.child("file")
        source.resolve(item).writeBytes(ByteArray(101))
        dest.resolve(out).writeText("original")
        val batch = TransferBatch(files, { Decision.Replace })
        assertThrows(StorageError::class.java) { runBlocking { batch.transfer(listOf(item), dest.root, false) } }
        assertEquals("original", dest.resolve(out).readText())
        assertEquals(1, dest.list(dest.root).size)
        free++
        batch.transfer(listOf(item), dest.root, false)
        assertEquals(101L, dest.stat(out)!!.size)
        assertTrue(journal.pending(files).isEmpty())
    }

    @Test fun unknownSizeAndChangingSpaceAreCheckedDuringWrites() {
        val out = dest.root.child("file")
        free = LOCAL_RESERVE + 4L * 1024 * 1024
        var moved = 0L
        assertThrows(StorageError::class.java) {
            files.importFile(out, ByteArrayInputStream(ByteArray(128 * 1024))) { _, n ->
                moved += n
                if (moved > 65536) free = LOCAL_RESERVE
            }
        }
        assertEquals(131072L, moved)
        assertTrue(dest.list(dest.root).isEmpty())
    }

    @Test fun importsCheckTheWholeBatchAndRejectTruncatedOrOverlongProviders() {
        val batch = TransferBatch(files, { Decision.Replace })
        val items = listOf("a", "b").map { Entry(Location("import", it), false, 60) }
        assertThrows(StorageError::class.java) {
            runBlocking { batch.importFiles(items, dest.root) { error("must not open") } }
        }
        val out = dest.root.child("a")
        dest.resolve(out).writeText("original")
        for (n in listOf(59, 61)) {
            assertThrows(StorageError::class.java) {
                runBlocking { batch.importFiles(items.take(1), dest.root) { ByteArray(n).inputStream() } }
            }
            assertEquals("original", dest.resolve(out).readText())
            assertEquals(1, dest.list(dest.root).size)
            assertTrue(journal.pending(files).isEmpty())
        }
        runBlocking { batch.importFiles(listOf(items.first().copy(size = -1)), dest.root) { "ok".byteInputStream() } }
        assertEquals("ok", dest.resolve(out).readText())
    }

    @Test fun skippedConflictsNeedNoSpaceInCopiesOrImports() = runBlocking {
        val a = source.root.child("a")
        val b = source.root.child("b")
        source.resolve(a).writeBytes(ByteArray(101))
        source.resolve(b).writeBytes(ByteArray(10))
        val out = dest.root.child("a")
        dest.resolve(out).writeText("original")
        TransferBatch(files, { Decision.Skip }).transfer(listOf(a, b), dest.root, false)
        assertEquals(10, dest.stat(dest.root.child("b"))!!.size)
        dest.delete(dest.root.child("b"))
        val items = listOf(source.stat(a)!!, source.stat(b)!!)
        TransferBatch(files, { Decision.Skip }).importFiles(items, dest.root) { index ->
            assertEquals(1, index)
            ByteArray(10).inputStream()
        }
        assertEquals("original", dest.resolve(out).readText())
        assertEquals(10, dest.stat(dest.root.child("b"))!!.size)
    }

    @Test fun localMovesIncludingReplacementsDoNotCopyData() = runBlocking {
        val folder = dest.root.child("folder")
        dest.mkdir(folder)
        val items = listOf("a", "b").map { dest.root.child(it) }
        items.forEach { dest.resolve(it).writeBytes(ByteArray(101)) }
        dest.resolve(folder.child("b")).writeText("old")
        free = LOCAL_RESERVE
        TransferBatch(files, { Decision.Replace }) { _, n -> assertEquals(0L, n) }
            .transfer(items, folder, true)
        for (item in items) {
            assertNull(dest.stat(item))
            assertEquals(101, dest.stat(folder.child(item.name))!!.size)
        }
    }

    @Test fun mergedMoveChecksAllChildrenBeforeMovingAny() {
        val folder = source.root.child("merge")
        val out = dest.root.child("merge")
        source.mkdir(folder)
        dest.mkdir(out)
        for (name in listOf("a", "b")) source.resolve(folder.child(name)).writeBytes(ByteArray(60))
        assertThrows(StorageError::class.java) {
            runBlocking { TransferBatch(files, { Decision.Replace }).transfer(listOf(folder), dest.root, true) }
        }
        assertTrue(dest.list(out).isEmpty())
        assertEquals(2, source.list(folder).size)
    }

    @Test fun recoveryNeverDeletesAnOriginalOrOverwritesAConflict() {
        val original = dest.root.child("report")
        dest.resolve(original).writeText("original")
        val record = journal.begin(original, dest.stat(original)!!)
        dest.move(original, record.temp)
        dest.resolve(original).writeText("new")
        val pending = journal.pending(files).single()
        assertThrows(StorageError::class.java) { journal.recover(files, pending) }
        assertEquals("original", dest.resolve(record.temp).readText())
        dest.delete(original)
        journal.recover(files, pending)
        assertEquals("original", dest.resolve(original).readText())
        val output = journal.begin(original, null)
        dest.resolve(output.temp).writeText("partial")
        journal.recover(files, journal.pending(files).single())
        assertEquals("original", dest.resolve(original).readText())
        assertTrue(journal.pending(files).isEmpty())
    }

    @Test fun preflightRejectsCombinedCopiesBeforePublishingTheFirst() {
        val items = listOf("first", "second").map { source.root.child(it) }
        items.forEach { source.resolve(it).writeBytes(ByteArray(60)) }
        assertThrows(StorageError::class.java) { files.transfer(items, dest.root, false) }
        assertTrue(dest.list(dest.root).isEmpty())
    }

    @Test fun deepTreesFailBeforeCopyOrDelete() {
        val root = source.root.child("deep")
        var at = root
        repeat(66) { source.mkdir(at); at = at.child("child") }
        assertThrows(StorageError::class.java) { files.transfer(listOf(root), dest.root, false) }
        assertThrows(StorageError::class.java) { files.delete(listOf(root)) }
        assertTrue(dest.list(dest.root).isEmpty())
        assertNotNull(source.stat(at.parent!!))
    }
}
