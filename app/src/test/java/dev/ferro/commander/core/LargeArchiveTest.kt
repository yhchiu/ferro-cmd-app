package dev.ferro.commander.core

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.Timeout

class LargeArchiveTest {
    @get:Rule val temp = TemporaryFolder()
    @get:Rule val limit: Timeout = Timeout.seconds(30)
    private val disk by lazy { CountingStorage(LocalStorage("test", "Disk", temp.root)) }
    private val file by lazy { disk.root.child("large.zip") }
    private val onDisk by lazy { temp.root.resolve("large.zip") }
    private val gib = 1L shl 30

    private fun mount() = ArchiveStorage.mount(disk, disk.stat(file)!!)
    private fun code(action: () -> Unit) = assertThrows(StorageError::class.java) { action() }.code
    private fun deflated(name: String, data: ByteArray) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { it.putNextEntry(ZipEntry(name)); it.write(data) }
    }.toByteArray()

    @Test fun entriesAndPlacesBehind4GiB() {
        sparseZip(onDisk, listOf(Triple("log", 5 * gib, "END-OF-LOG"), Triple("late", 19, "Starts behind 4 GiB"),
            Triple("film", 6 * gib, "END-OF-FILM")))
        val archive = mount()
        fun StreamedFile.text(offset: Long, length: Int) =
            String(ByteArray(length).also { assertEquals(length, read(offset, it)) })
        for ((name, size, tail) in listOf(Triple("log", 5 * gib, "END-OF-LOG"), Triple("late", 19L, "Starts behind 4 GiB"),
            Triple("film", 6 * gib, "END-OF-FILM"))) {
            val item = archive.stat(archive.root.child(name))!!
            assertEquals(size, item.size)
            StreamedFile(archive, item).use { stream ->
                assertEquals(tail, stream.text(size - tail.length, tail.length))
                assertEquals(0, stream.read(size, ByteArray(8)))
            }
            archive.view(item) { assertTrue(it.page(tailOffset(size, false), false).lines.last().endsWith(tail)) }
        }
        assertTrue("${disk.bytes} bytes for 11 GiB", disk.bytes < 256 * 1024)
        assertEquals(0, disk.leaks)
    }

    /** Before the index is read: 4 MiB and 10,000 entries fit into the memory of every phone. */
    @Test fun indexesThatAreTooLargeAreNotRead() {
        val one = listOf(Triple("a", 1L, "a"))
        sparseZip(onDisk, one, length = 4L * 1024 * 1024 + 1)
        assertEquals(ErrorCode.ZIP_INDEX_TOO_LARGE, code { mount() })
        onDisk.delete()
        sparseZip(onDisk, one, count = MAX_ENTRIES + 1L)
        assertEquals(ErrorCode.ZIP_INDEX_TOO_LARGE, code { mount() })
        assertTrue("${disk.bytes} bytes", disk.bytes < 1024)
        assertEquals(0, disk.leaks)
    }

    @Test fun entriesDoNotGrowBeyondTheSizeInTheIndex() {
        val data = deflated("text", ByteArray(5000) { (it * 7).toByte() })
        val index = (0..data.size - 4).first { String(data, it, 4, Charsets.ISO_8859_1) == "PK\u0001\u0002" }
        assertEquals(5000, (data[index + 24].toInt() and 255) + (data[index + 25].toInt() shl 8))
        data[index + 24] = (4999 and 255).toByte()
        data[index + 25] = (4999 shr 8).toByte()
        onDisk.writeBytes(data)
        val archive = mount()
        val output = ByteArrayOutputStream()
        assertEquals(ErrorCode.ZIP_INCOMPLETE, code { archive.read(archive.root.child("text")).use { it.copyTo(output) } })
        assertTrue("${output.size()} bytes", output.size() <= 4999)
        val files = FileStore(listOf(disk, archive))
        assertThrows(StorageError::class.java) { files.extract(archive, disk.root.child("out")) { _, _ -> } }
        assertEquals(listOf("large.zip"), temp.root.list()!!.toList())
        assertEquals(0, disk.leaks)
    }

    @Test fun handlesAreClosedAfterReadingErrorsAndCancelling() {
        sparseZip(onDisk, listOf(Triple("log", 1L shl 20, "END")))
        val archive = mount()
        val log = archive.root.child("log")
        archive.openReader(log).close()
        archive.read(log).close()
        StreamedFile(archive, archive.stat(log)!!).use { it.read(0, ByteArray(10)) }
        assertEquals(0, disk.leaks)
        val files = FileStore(listOf(disk, archive))
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            files.transfer(listOf(log), disk.root, false) { _, count ->
                if (count > 0) throw java.util.concurrent.CancellationException()
            }
        }
        assertEquals(0, disk.leaks)
        // The name in front of the entry no longer matches the index.
        disk.read = { reader, offset, buffer, start, length ->
            reader.readAt(offset, buffer, start, length).also { if (offset == 30L) buffer[start]++ }
        }
        assertEquals(ErrorCode.ZIP_INCOMPLETE, code { archive.openReader(log).close() })
        assertEquals(ErrorCode.ZIP_INCOMPLETE, code { archive.read(log).close() })
        assertEquals(0, disk.leaks)
    }
}
