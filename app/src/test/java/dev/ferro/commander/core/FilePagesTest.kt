package dev.ferro.commander.core

import java.io.RandomAccessFile
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FilePagesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val disk by lazy { LocalStorage("test", "test", tmp.root) }
    private val log by lazy { disk.root.child("events.log") }

    @Test fun tailReverseAndHexHaveLongOffsetsAndBoundedReads() {
        val size = 5L * 1024 * 1024 * 1024
        RandomAccessFile(disk.resolve(log), "rw").use {
            it.setLength(size)
            it.seek(size - 4)
            it.writeBytes("TAIL")
        }
        disk.view(disk.stat(log)!!) { reader ->
            val last = reader.page(tailOffset(size, false), false)
            assertEquals(size, last.end)
            assertTrue(last.lines.last().endsWith("TAIL"))
            assertEquals(last.anchor, reader.page(last.previous, false).next)
            val hex = reader.page(tailOffset(size, true), true)
            assertTrue(hex.lines.last().startsWith("000000013ffffff8"))
            assertTrue(hex.lines.last().endsWith("54 41 49 4C "))
            assertEquals(size - 4, reader.findBytes(last.anchor, queryBytes("54 41 49 4C", true)) {})
            assertThrows(CancellationException::class.java) {
                reader.findBytes(0, "TAIL".toByteArray()) { if (it >= 65536) throw CancellationException() }
            }
        }
    }

    /** The size of the file must not matter for memory and for what crosses the network. */
    @Test fun pagesAndSearchReadSmallBlocks() {
        RandomAccessFile(disk.resolve(log), "rw").use {
            it.setLength(5L shl 30)
            it.seek(1L shl 20)
            it.writeBytes("needle")
        }
        val counted = CountingStorage(disk)
        counted.view(counted.stat(log)!!) { reader ->
            for (anchor in listOf(0L, 3L shl 30, tailOffset(reader.size, false))) {
                counted.bytes = 0
                reader.page(anchor, false)
                assertTrue("${counted.bytes} bytes for a page", counted.bytes <= 16 * 1024 + 3)
                counted.bytes = 0
                reader.page(anchor, true)
                assertTrue("${counted.bytes} bytes for a page", counted.bytes <= 1024)
            }
            counted.bytes = 0
            counted.largest = 0
            assertEquals(1L shl 20, reader.findBytes(0, "needle".toByteArray()) {})
            assertEquals(64 * 1024, counted.largest)
            assertEquals((1L shl 20) + 64 * 1024, counted.bytes)
        }
        assertEquals(0, counted.leaks)
    }

    @Test fun handlesEmptyFilesChangesAndMalformedQueries() {
        disk.resolve(log).createNewFile()
        val entry = disk.stat(log)!!
        disk.view(entry) {
            assertEquals(0, it.page(0, false).end)
            assertNull(it.findBytes(0, byteArrayOf(1)) {})
        }
        disk.resolve(log).writeText("changed")
        assertThrows(StorageError::class.java) { disk.view(entry) { fail() } }
        for (q in listOf("", "a", "-0", "zz", "00".repeat(513))) {
            assertThrows(StorageError::class.java) { queryBytes(q, true) }
        }
    }

    @Test fun adjacentUtf8PagesDoNotSplitCodePointsAndKmpFindsAcrossBlocks() {
        val text = "a".repeat(16383) + "🌱" + "b".repeat(49147) + "abababac"
        disk.resolve(log).writeText(text)
        disk.view(disk.stat(log)!!) { reader ->
            val first = reader.page(0, false)
            val second = reader.page(first.next, false)
            assertEquals(first.end, second.start)
            assertTrue(first.lines.last().endsWith("🌱"))
            assertTrue(second.lines.first().startsWith("b"))
            assertEquals(65536L, reader.findBytes(0, "ababac".toByteArray()) {})
            assertEquals(65534L, reader.findBytes(0, "abababac".toByteArray()) {})
            assertNull(reader.findBytes(0, "abc".toByteArray()) {})
        }
    }
}
