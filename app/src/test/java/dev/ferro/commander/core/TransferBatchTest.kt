package dev.ferro.commander.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CancellationException

class TransferBatchTest {
    @get:Rule val tmp = TemporaryFolder()
    private val left by lazy { LocalStorage("a", "A", tmp.newFolder()) }
    private val right by lazy { LocalStorage("b", "B", tmp.newFolder()) }
    private val files by lazy { FileStore(listOf(left, right)) }
    private val sources = listOf(Location("a", "first"), Location("a", "second"))
    private val targets = sources.map { it.copy(source = "b") }

    private fun prepare() {
        for (item in sources) {
            files.importFile(item, "incoming".byteInputStream())
            left.setModified(item, 100_000)
        }
        for (item in targets) {
            files.importFile(item, "old".byteInputStream())
            right.setModified(item, 50_000)
        }
    }

    @Test fun skipAndRenamePreserveOriginalsAndCanResolveAnotherCollision() = runBlocking {
        prepare()
        val answers = listOf(Decision.Skip, Decision.Rename("first"), Decision.Rename("spare")).iterator()
        val batch = TransferBatch(files, {
            assertEquals(8L, it.incoming.size)
            assertEquals(3L, it.existing.size)
            answers.next()
        })
        batch.transfer(sources, right.root, true)
        assertEquals(1, batch.skipped)
        assertNotNull(left.stat(sources.first()))
        assertNull(left.stat(sources.last()))
        assertEquals("incoming", files.readText(right.root.child("spare")))
        targets.forEach { assertEquals("old", files.readText(it)) }
    }

    @Test fun bulkChoicesAreRememberedOnlyDuringThisBatch() = runBlocking {
        prepare()
        for (choice in listOf(Decision.SkipAll, Decision.ReplaceAll)) {
            var calls = 0
            val batch = TransferBatch(files, { calls++; choice })
            batch.transfer(sources, right.root, false)
            assertEquals(1, calls)
            val expected = if (choice == Decision.SkipAll) "old" else "incoming"
            targets.forEach { assertEquals(expected, files.readText(it)) }
            sources.forEach { assertNotNull(left.stat(it)) }
        }
    }

    @Test fun replaceOlderRequiresStrictlyNewerSourceAndSkipsRemainOnMove() = runBlocking {
        prepare()
        right.setModified(targets.last(), 100_000)
        val batch = TransferBatch(files, { Decision.ReplaceOlder })
        batch.transfer(sources, right.root, true)
        assertEquals(1, batch.skipped)
        assertEquals("incoming", files.readText(targets.first()))
        assertEquals("old", files.readText(targets.last()))
        assertNull(left.stat(sources.first()))
        assertNotNull(left.stat(sources.last()))
    }

    @Test fun cancellationAndConcurrentWritesPreserveBothSides() {
        prepare()
        for (cancel in listOf(true, false)) {
            val batch = TransferBatch(files, { Decision.Replace }) { _, bytes ->
                if (bytes > 0) {
                    if (cancel) throw CancellationException()
                    right.resolve(targets.first()).writeText("external")
                }
            }
            assertThrows(if (cancel) CancellationException::class.java else StorageError::class.java) {
                runBlocking { batch.transfer(sources, right.root, true) }
            }
            assertEquals(if (cancel) "old" else "external", files.readText(targets.first()))
            assertEquals("incoming", files.readText(sources.first()))
            assertEquals(2, right.list(right.root).size)
        }
    }

    @Test fun sameLocationCannotBeOverwrittenAndCancelStopsBatch() {
        prepare()
        val batch = TransferBatch(files, {
            assertFalse(it.canReplace)
            Decision.Cancel
        })
        assertThrows(CancellationException::class.java) {
            runBlocking { batch.transfer(sources, left.root, true) }
        }
        sources.forEach { assertEquals("incoming", files.readText(it)) }
    }

    @Test fun generatedFilesExposeActualSizeAndCleanUpOnSkipOrRename() = runBlocking {
        prepare()
        val target = targets.first()
        for (choice in listOf(Decision.Skip, Decision.Rename("new"))) {
            val batch = TransferBatch(files, {
                assertEquals(6L, it.incoming.size)
                assertEquals(3L, it.existing.size)
                choice
            })
            batch.generate(target, emptyList()) { files.importFile(it, "output".byteInputStream()) }
            assertEquals("old", files.readText(target))
        }
        assertEquals("output", files.readText(right.root.child("new")))
        assertEquals(3, right.list(right.root).size)
    }

    @Test fun mergesDirectoriesWithoutRemovingSkippedFilesOrOtherChildren() = runBlocking {
        val folder = left.root.child("shared")
        val dest = right.root.child("shared")
        files.create(folder, true)
        files.create(dest, true)
        files.importFile(folder.child("keep"), "source".byteInputStream())
        files.importFile(dest.child("keep"), "dest".byteInputStream())
        files.create(folder.child("new"), false)
        files.create(dest.child("unrelated"), false)
        TransferBatch(files, { Decision.Skip }).transfer(listOf(folder), right.root, true)
        assertEquals(listOf("keep"), left.list(folder).map { it.name })
        assertEquals("dest", files.readText(dest.child("keep")))
        assertEquals(3, right.list(dest).size)
        TransferBatch(files, { Decision.Replace }).transfer(listOf(folder), right.root, true)
        assertNull(left.stat(folder))
        assertEquals("source", files.readText(dest.child("keep")))
        assertTrue(right.stat(dest.child("unrelated")) != null)
    }
}
