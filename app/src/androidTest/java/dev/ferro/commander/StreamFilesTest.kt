package dev.ferro.commander

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.Os
import androidx.test.platform.app.InstrumentationRegistry
import dev.ferro.commander.core.*
import java.io.File
import java.io.FileNotFoundException
import org.junit.Assert.*
import org.junit.Test

/** What the system adds to `StreamGrants`. */
class StreamFilesTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = java.nio.file.Files.createTempDirectory(app.cacheDir.toPath(), "stream").toFile()
    private val disk = LocalStorage("disk", "disk", dir)
    private val item by lazy {
        val at = disk.root.child("film.mkv")
        disk.resolve(at).writeBytes(ByteArray(300_000) { byteAt(it.toLong()) })
        disk.stat(at)!!
    }

    /** The system reads whole pages, so no two of them may look the same. */
    private fun byteAt(at: Long) = (at + at / 4096 * 7).toByte()

    private fun withDisk(test: () -> Unit) = try { test() } finally {
        StreamFiles.revoke(disk)
        dir.deleteRecursively()
    }

    private fun resources(): Pair<Int, Int> =
        Thread.getAllStackTraces().keys.count { it.name == "FerroStream" } to File("/proc/self/fd").list()!!.size

    @Test fun streamsAreReadOnlyAndNamed() = withDisk {
        val uri = app.readUri(StreamFiles.issue(disk, item))
        for (mode in listOf("w", "rw", "wt", "wa")) {
            assertThrows(mode, FileNotFoundException::class.java) {
                app.contentResolver.openFileDescriptor(uri, mode)?.close()
            }
        }
        val wrong = uri.buildUpon().path(uri.pathSegments.first() + "/other.mkv").build()
        assertThrows(FileNotFoundException::class.java) { app.contentResolver.openFileDescriptor(wrong, "r")?.close() }
        app.contentResolver.openFileDescriptor(uri, "r")!!.use {
            assertThrows(android.system.ErrnoException::class.java) { Os.pwrite(it.fileDescriptor, ByteArray(1), 0, 1, 0) }
        }
    }

    /** Players open a file several times, often only to close it again before the end. */
    @Test fun openingAndClosing200TimesLeavesNothingBehind() = withDisk {
        val uri = app.readUri(StreamFiles.issue(disk, item))
        fun open(): ParcelFileDescriptor = app.contentResolver.openFileDescriptor(uri, "r")!!
        fun read(file: ParcelFileDescriptor, at: Long) {
            val data = ByteArray(100)
            assertEquals(100, Os.pread(file.fileDescriptor, data, 0, 100, at))
            assertEquals("at $at", byteAt(at), data[0])
        }
        // The system keeps a thread and a few descriptors for all streams together.
        open().use { read(it, 5) }
        fun settled(): Pair<Int, Int> {
            val end = SystemClock.uptimeMillis() + 15_000
            while (resources().first > 0 && SystemClock.uptimeMillis() < end) Thread.sleep(50)
            System.gc()
            Thread.sleep(200)
            return resources()
        }
        val before = settled()
        repeat(200) { i ->
            val first = open()
            val second = open()
            read(first, i * 1000L)
            if (i % 2 == 0) read(second, 299_900)
            first.close()
            second.close()
            // At most 16 are open at once, and the system reports the end of each a little later.
            val end = SystemClock.uptimeMillis() + 15_000
            while (resources().first > 8 && SystemClock.uptimeMillis() < end) Thread.sleep(5)
            assertTrue("round $i: ${resources()}", resources().first <= 8)
        }
        val after = settled()
        assertEquals("threads", 0, after.first)
        assertTrue("$before before, $after after", after.second <= before.second + 5)
    }
}
