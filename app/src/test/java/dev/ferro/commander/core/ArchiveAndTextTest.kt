package dev.ferro.commander.core

import java.util.concurrent.CancellationException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArchiveAndTextTest {
    @get:Rule val tmp = TemporaryFolder()
    private val disk by lazy { LocalStorage("disk", "Disk", tmp.newFolder()) }
    private val store by lazy { FileStore(listOf(disk)) }
    private val archive = Location("disk", "test.zip")
    private val dest = Location("disk", "out")
    private val text = Location("disk", "notes.txt")

    @Test fun roundTripPreservesNamesContentsAndEmptyFolders() {
        val source = Location("disk", "資料")
        store.create(source, true)
        store.create(source.child("empty"), true)
        store.importFile(source.child("文字.txt"), "範例".byteInputStream())
        store.compress(listOf(source), archive)
        store.extract(archive, dest)
        assertEquals("範例", store.readText(dest.child("資料").child("文字.txt")))
        assertTrue(disk.stat(dest.child("資料").child("empty"))!!.directory)
        assertThrows(StorageError::class.java) { store.extract(archive, dest) }
        assertThrows(StorageError::class.java) { store.compress(listOf(source), source.child("own.zip")) }
    }

    @Test fun oversizedZipRequiresExplicitExternalModeBeforeWriting() {
        val size = 5L * 1024 * 1024 * 1024
        java.io.RandomAccessFile(disk.resolve(text), "rw").use { it.setLength(size) }
        assertThrows(StorageError::class.java) { store.compress(listOf(text), archive) }
        assertNull(disk.stat(archive))
        store.compress(listOf(text), archive, allowExternal = true)
        val zip = store.mountArchive(disk.stat(archive)!!)
        assertEquals(size, zip.list(zip.root).single().size)
        assertThrows(StorageError::class.java) { zip.extractionSize(listOf(zip.root)) }
        assertThrows(StorageError::class.java) { zip.verify { _, _ -> fail("unexpected data read") } }
    }

    @Test fun denseZerosCompressAndReadBackWithinSafetyLimits() {
        val size = 6L * 1024 * 1024
        java.io.RandomAccessFile(disk.resolve(text), "rw").use { it.setLength(size) }
        store.compress(listOf(text), archive)
        store.extract(archive, dest)
        assertEquals(size, disk.stat(dest.child(text.name))!!.size)
    }

    private fun makeArchive(name: String) {
        ZipOutputStream(disk.create(archive)).use {
            it.putNextEntry(ZipEntry("first"))
            it.write(0)
            it.putNextEntry(ZipEntry(name))
            it.write(ByteArray(4096))
        }
    }

    @Test fun invalidZipNamesCannotEscapeAndPartialResultsAreRemoved() {
        for (path in listOf("../escape", "/absolute", "a/../../escape", "C:/root", "a\\b")) {
            makeArchive(path)
            assertThrows(StorageError::class.java) { store.extract(archive, dest) }
            assertNull(disk.stat(dest))
            assertNull(disk.stat(disk.root.child("escape")))
            disk.delete(archive)
        }
    }

    @Test fun extractLimitsAndCancellationCleanUp() {
        makeArchive("nested/second")
        assertThrows(StorageError::class.java) { store.extract(archive, dest, maxBytes = 256) }
        assertNull(disk.stat(dest))
        assertThrows(CancellationException::class.java) {
            store.extract(archive, dest, { _, count -> if (count > 1) throw CancellationException() })
        }
        assertNull(disk.stat(dest))
    }

    @Test fun editsAreAtomicAndDoNotOverwriteConcurrentChanges() {
        store.importFile(text, "原文".byteInputStream())
        store.saveText(text, "原文", "新內容")
        assertThrows(StorageError::class.java) { store.saveText(text, "原文", "其他內容") }
        assertEquals("新內容", store.readText(text))
        assertEquals(1, disk.list(disk.root).size)
    }

    @Test fun textReaderRejectsMalformedBinaryAndOversizedInput() {
        for (data in listOf(byteArrayOf(-1), byteArrayOf(0), ByteArray(TEXT_LIMIT + 1))) {
            store.importFile(text, data.inputStream())
            assertThrows(StorageError::class.java) { store.readText(text) }
            disk.delete(text)
        }
    }

    /** The editor keeps the whole text in memory, so the size has to be checked first. */
    @Test fun editorAcceptsOneMebibyteAndNothingMore() {
        store.importFile(text, ByteArray(TEXT_LIMIT) { 65 }.inputStream())
        assertEquals(TEXT_LIMIT, store.readText(text).length)
        disk.resolve(text).appendText("A")
        assertEquals(ErrorCode.TEXT_TOO_LARGE, assertThrows(StorageError::class.java) { store.readText(text) }.code)
        // The size that was listed may be wrong by now.
        assertEquals(ErrorCode.TEXT_TOO_LARGE, assertThrows(StorageError::class.java) {
            decodeText(ByteArray(TEXT_LIMIT + 1) { 65 }.inputStream(), 10)
        }.code)
    }

    @Test fun contentSearchIsOptionalAndSkipsInvalidText() {
        store.importFile(text, "hello World".byteInputStream())
        store.importFile(disk.root.child("binary.log"), byteArrayOf(-1).inputStream())
        val filter = Listing(query = "world")
        assertTrue(store.list(disk.root, filter).isEmpty())
        assertEquals(listOf(text), store.list(disk.root, filter.copy(contents = true)).map { it.at })
    }
}
