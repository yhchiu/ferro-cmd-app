package dev.ferro.commander.large

import dev.ferro.commander.core.*
import dev.ferro.commander.servers.GIB
import dev.ferro.commander.servers.MIB
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Fails if somebody gives these tests more memory than a phone gives an app. */
internal fun requireLittleMemory() {
    val limit = Runtime.getRuntime().maxMemory()
    assertTrue("$limit bytes of heap, use the task largeFileTest", limit <= 64 * MIB)
}

/** Files and archives in the folder for temporary files. Viewing and searching must not add any. */
internal fun temporaryFiles(): Map<File, Long> =
    File(System.getProperty("java.io.tmpdir")!!).walk().filter { it.isFile }.associateWith { it.length() }

internal fun checkViewer(reader: RangeReader, tail: String) {
    val last = reader.page(tailOffset(reader.size, false), false)
    assertEquals(reader.size, last.end)
    assertTrue(last.lines.last { it.isNotEmpty() }.endsWith(tail))
    assertEquals(last.anchor, reader.page(last.previous, false).next)
    assertEquals(0L, reader.page(0, false).start)
    val hex = reader.page(tailOffset(reader.size, true), true)
    assertTrue(hex.lines.last().startsWith((reader.size - 1 and 7L.inv()).toString(16).padStart(16, '0')))
    assertEquals(hex.anchor, reader.page(hex.previous, true).next)
}

/** On the phone itself. */
class LargeFileTest {
    @get:Rule val temp = TemporaryFolder()
    private val disk by lazy { LocalStorage("test", "Disk", temp.root) }
    private val files by lazy { FileStore(listOf(disk)) }

    @Before fun memory() = requireLittleMemory()

    private fun file(name: String) = temp.root.resolve(name)
    private fun sameAs(size: Long, tail: String, file: File) {
        assertEquals(size, file.length())
        RandomAccessFile(file, "r").use {
            it.seek(size - tail.length)
            assertEquals(tail, String(ByteArray(tail.length).also(it::readFully)))
        }
    }

    @Test fun viewsALogOf5GiBInAnArchiveOf20GiB() {
        sparseZip(file("big.zip"), listOf(Triple("pad", 15 * GIB, "."), Triple("events.log", 5 * GIB, "END-OF-LOG")))
        assertTrue(file("big.zip").length() > 20 * GIB)
        val before = temporaryFiles()
        val counted = CountingStorage(disk)
        val archive = ArchiveStorage.mount(counted, counted.stat(disk.root.child("big.zip"))!!)
        archive.view(archive.stat(archive.root.child("events.log"))!!) { checkViewer(it, "END-OF-LOG") }
        assertTrue("${counted.bytes} bytes read", counted.bytes < 256 * 1024)
        assertEquals(before, temporaryFiles())
    }

    @Test fun searches2GiB() {
        RandomAccessFile(file("events.log"), "rw").use {
            it.seek(2 * GIB - 3)
            it.writeBytes("needle")
        }
        val before = temporaryFiles()
        val counted = CountingStorage(disk)
        counted.view(counted.stat(disk.root.child("events.log"))!!) { reader ->
            assertEquals(2 * GIB - 3, reader.findBytes(0, "needle".toByteArray()) {})
            assertNull(reader.findBytes(GIB, "absent".toByteArray()) {})
        }
        assertEquals(64 * 1024, counted.largest)
        assertEquals(before, temporaryFiles())
    }

    @Test fun copies1GiB() {
        RandomAccessFile(file("film"), "rw").use {
            it.seek(GIB - 4)
            it.writeBytes("TAIL")
        }
        disk.mkdir(disk.root.child("to"))
        files.transfer(listOf(disk.root.child("film")), disk.root.child("to"), move = false)
        sameAs(GIB, "TAIL", file("to/film"))
    }

    @Test fun verifiesAndExtracts1GiB() {
        sparseZip(file("stored.zip"), listOf(Triple("film", GIB, "TAIL")), checksums = true)
        ZipOutputStream(file("deflated.zip").outputStream().buffered()).use { zip ->
            zip.setLevel(1)
            zip.putNextEntry(ZipEntry("film"))
            // Zeros alone would grow more than 1000 times, which the app refuses.
            val block = ByteArray(64 * 1024).also { java.util.Random(1).nextBytes(it); it.fill(0, 4096) }
            repeat((GIB / block.size).toInt() - 1) { zip.write(block) }
            zip.write(ByteArray(block.size - 4) + "TAIL".toByteArray())
        }
        for (name in listOf("stored.zip", "deflated.zip")) {
            val archive = ArchiveStorage.mount(disk, disk.stat(disk.root.child(name))!!)
            var checked = 0L
            archive.verify { _, count -> checked += count }
            assertEquals(GIB, checked)
            val output = disk.root.child("out")
            FileStore(listOf(disk, archive)).extract(archive, output) { _, _ -> }
            sameAs(GIB, "TAIL", file("out/film"))
            files.delete(listOf(output))
        }
    }

    /** More of them than a list shows, and with more letters than fit into the memory. */
    @Test fun lists200000LongNames() {
        val folder = disk.root.child("many")
        disk.mkdir(folder)
        val name = "long name ".repeat(18)
        try {
            repeat(200_000) { file("many/$name$it").createNewFile() }
            val all = files.browse(folder, Listing())
            assertTrue(all.limited)
            assertTrue("${all.entries.size} names", all.entries.size in 1000..10_000)
            val one = files.browse(folder, Listing(query = "$name${199_999}"))
            assertEquals(listOf("$name${199_999}"), one.entries.map { it.name })
            assertFalse(one.limited)
        } finally {
            // JUnit lists the whole folder at once before it deletes it.
            Files.newDirectoryStream(file("many").toPath()).use { it.forEach(Files::delete) }
        }
    }

    /** As many as other programs may open. Together their blocks would fill the memory. */
    @Test fun sixteenFilesAreReadAheadAtOnce() {
        val readers = List(16) {
            ReadAhead(object : RangeReader(5 * GIB) {
                override fun fetch(offset: Long, buffer: ByteArray, start: Int, length: Int): Int {
                    Thread.sleep(1)
                    return length.also { buffer.fill(1, start, start + length) }
                }
                override fun release() = Unit
            }, 8)
        }
        val pool = Executors.newFixedThreadPool(readers.size)
        try {
            readers.map { reader ->
                pool.submit {
                    val buffer = ByteArray(128 * 1024)
                    for (at in listOf(0L, 4 * GIB)) {
                        reader.seek(at)
                        // Each of them goes on while its blocks are still there.
                        while (reader.position < at + 32 * MIB) assertTrue(reader.read(buffer) > 0)
                    }
                }
            }.forEach { it.get(60, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
            readers.forEach { it.close() }
        }
    }
}
