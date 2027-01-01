package dev.ferro.commander.core

import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BatchRenameTest {
    @get:Rule val tmp = TemporaryFolder()
    private val disk by lazy { LocalStorage("disk", "Disk", tmp.newFolder()) }
    private val files by lazy { FileStore(listOf(disk)) }
    private val root get() = disk.root
    private val entries by lazy {
        listOf("a.txt", "b.txt").map { name ->
            val at = root.child(name)
            files.importFile(at, name.byteInputStream())
            disk.stat(at)!!
        }
    }
    private fun preview(rules: RenameRules) =
        files.previewRename(entries, RenameFormatter(rules, entries.size, 0, 0))

    @Test fun previewAndUndoSupportSwappingNames() {
        val plan = preview(RenameRules(find = "a|b", replacement = "b|a"))
        assertTrue(plan.all { it.error == null })
        assertEquals("a.txt", files.readText(entries.first().at))
        val undo = files.batchRename(plan)
        assertEquals("b.txt", files.readText(entries.first().at))
        assertEquals("a.txt", files.readText(entries.last().at))
        files.undoRename(undo)
        entries.forEach { assertEquals(it.name, files.readText(it.at)) }
    }

    @Test fun conflictsAndStalePreviewsCannotOverwriteFiles() {
        assertTrue(preview(RenameRules("same")).all { it.error?.code == ErrorCode.RENAME_DUPLICATE_TARGET })
        val changes = preview(RenameRules("new-[N]"))
        val other = root.child("new-b.txt")
        files.importFile(other, "external".byteInputStream())
        val err = assertThrows(StorageError::class.java) { files.batchRename(changes) }
        assertEquals(ErrorCode.RENAME_ITEM_FAILED, err.code)
        assertEquals("external", files.readText(other))
        assertEquals(ErrorCode.RENAME_TARGET_EXISTS, preview(RenameRules("new-[N]")).last().error?.code)
        entries.forEach { assertEquals(it.name, files.readText(it.at)) }
    }

    @Test fun createsNestedFoldersAndRetainsUnrelatedContentsOnUndo() {
        val undo = files.batchRename(preview(RenameRules("group/[C]/[N]")))
        assertEquals("a.txt", files.readText(Location("disk", "group/1/a.txt")))
        val external = Location("disk", "group/2/external")
        files.create(external, false)
        files.undoRename(undo)
        assertNull(disk.stat(Location("disk", "group/1")))
        assertNotNull(disk.stat(external))
        entries.forEach { assertEquals(it.name, files.readText(it.at)) }
    }

    @Test fun cancellationDuringFinalMovesRollsBackAndCleansTemps() {
        val changes = preview(RenameRules("sub/[N]"))
        assertThrows(CancellationException::class.java) {
            files.batchRename(changes) { _, _ ->
                if (disk.stat(Location("disk", "sub/a.txt")) != null) throw CancellationException()
            }
        }
        assertEquals(2, disk.list(root).size)
        entries.forEach { assertEquals(it.name, files.readText(it.at)) }
    }

    @Test fun undoRejectsReplacedFiles() {
        val undo = files.batchRename(preview(RenameRules("new-[N]")))
        disk.resolve(undo.rows.first().source.at).appendText("edited")
        assertThrows(StorageError::class.java) { files.undoRename(undo) }
        assertTrue(undo.rows.all { disk.stat(it.source.at) != null })
    }
}
