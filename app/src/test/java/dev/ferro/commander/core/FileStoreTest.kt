package dev.ferro.commander.core

import java.io.File
import java.nio.file.Files
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val left by lazy { LocalStorage("a", "Left", tmp.newFolder()) }
    private val right by lazy { LocalStorage("b", "Right", tmp.newFolder()) }
    private val store by lazy { FileStore(listOf(left, right)) }
    private val a get() = left.root
    private val b get() = right.root

    @Test fun sortsFoldersFirstAndFindsNestedFilesWithoutHiddenTrees() {
        store.create(a.child("assets"), true)
        store.create(a.child(".cache"), true)
        for (path in listOf("assets/A.txt", ".cache/b.txt", "C.TXT", "z.csv")) {
            store.create(Location("a", path), false)
        }
        assertEquals(listOf("assets", "z.csv", "C.TXT"),
            store.list(a, Listing(descending = true)).map { it.name })
        assertEquals(listOf("A.txt", "C.TXT"), store.list(a, Listing(query = ".txt")).map { it.name })
        assertEquals(3, store.list(a, Listing(query = ".TXT", hidden = true)).size)
    }

    @Test fun rejectsTraversalRootDeletionAndSymlinks() {
        listOf("..", ".", "a/b", "", "a\\b", "a\u0000b").forEach {
            assertThrows(StorageError::class.java) { a.child(it) }
        }
        assertThrows(StorageError::class.java) { Location("a", "../file") }
        assertThrows(StorageError::class.java) { store.delete(listOf(a)) }
        Files.createSymbolicLink(File(left.resolve(a), "link").toPath(), right.resolve(b).toPath())
        assertThrows(StorageError::class.java) { store.create(a.child("link").child("foo"), false) }
    }

    @Test fun createsRenamesAndMovesWithoutClobbering() {
        val f = a.child("file")
        val dir = a.child("dir")
        store.create(dir, true)
        store.create(f, false)
        assertThrows(StorageError::class.java) { store.rename(f, "dir") }
        store.rename(f, "one")
        store.transfer(listOf(a.child("one")), dir, move = true)
        assertNull(left.stat(a.child("one")))
        assertNotNull(left.stat(dir.child("one")))
        store.delete(listOf(dir))
        assertTrue(left.list(a).isEmpty())
    }

    @Test fun streamsEntireTreeAcrossSourcesAndIncludesHiddenFiles() {
        val src = a.child("tree")
        val file = src.child(".hidden")
        store.create(src, true)
        store.create(src.child("empty"), true)
        store.importFile(file, "test".byteInputStream())
        store.transfer(listOf(src), b, move = false)
        assertEquals("test", right.read(b.child("tree").child(".hidden")).bufferedReader().use { it.readText() })
        assertNotNull(left.stat(file))
        store.rename(b.child("tree"), "backup")
        store.transfer(listOf(src), b, move = true)
        assertNull(left.stat(src))
        assertTrue(right.stat(b.child("tree").child("empty"))!!.directory)
    }

    @Test fun preflightsConflictsAndOverlappingSelections() {
        val tree = a.child("tree")
        store.create(tree, true)
        store.create(a.child("other"), false)
        store.create(b.child("other"), false)
        assertThrows(StorageError::class.java) { store.transfer(listOf(tree, a.child("other")), b, false) }
        assertTrue(left.stat(tree)!!.directory)
        assertNull(right.stat(b.child("tree")))
        assertThrows(StorageError::class.java) { store.transfer(listOf(tree), tree, false) }
        assertThrows(StorageError::class.java) { store.delete(listOf(tree, tree.child("x"))) }
    }

    @Test fun cancellingDuringCopyRollsBackOnlyNewFiles() {
        val tree = a.child("tree")
        store.create(tree, true)
        store.importFile(tree.child("file"), ByteArray(150000).inputStream())
        store.create(b.child("existing"), false)
        assertThrows(CancellationException::class.java) {
            store.transfer(listOf(tree), b, move = true) { _, bytes ->
                if (bytes > 0) throw CancellationException()
            }
        }
        assertEquals(listOf("existing"), right.list(b).map { it.name })
        assertEquals(150000L, left.stat(tree.child("file"))!!.size)
    }

    @Test fun aConcurrentChangePreventsRemovalOfSource() {
        val source = a.child("report")
        store.importFile(source, "one".byteInputStream())
        assertThrows(StorageError::class.java) {
            store.transfer(listOf(source), b, move = true) { _, _ ->
                if (right.stat(b.child("report"))?.size == 3L) left.resolve(source).appendText(" two")
            }
        }
        assertEquals("one two", left.resolve(source).readText())
    }
}
