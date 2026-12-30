package dev.ferro.commander

import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import dev.ferro.commander.core.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The fixture has a tiny deflated text member near the beginning and a large stored member after it. */
class RemoteZipTest {
    @Test fun openingTextReadsOnlyIndexAndChosenRanges() {
        val port = InstrumentationRegistry.getArguments().getString("zipPort")?.toInt()
        assumeTrue(port != null)
        SmbStorage.connect(RemoteProfile("localhost", "Public", port = port!!, guest = true), charArrayOf()).use { remote ->
            var received = 0L
            val counted = object : Storage by remote {
                override fun read(file: Location): Nothing = error("Unexpected sequential read of archive")
                override fun openReader(file: Location): RangeReader {
                    val handle = remote.openReader(file)
                    return object : RangeReader(handle.size) {
                        override fun fetch(offset: Long, buffer: ByteArray, start: Int, length: Int): Int =
                            handle.readAt(offset, buffer, start, length).also { if (it > 0) received += it }
                        override fun release() = handle.close()
                    }
                }
            }
            val entry = remote.stat(remote.root.child("Library.zip"))!!
            assertTrue(entry.size >= 512L * 1024 * 1024)
            val archive = ArchiveStorage.mount(counted, entry)
            val files = FileStore(listOf(counted, archive))
            val samples = archive.list(archive.root).single { it.name == "Samples" }
            val text = files.list(samples.at, Listing()).single { it.name == "Tiny.txt" }
            val index = received
            assertTrue(index in 1..131072L)
            assertTrue(files.readText(text.at).contains("Hello from the Samba ZIP"))
            val payload = received - index
            assertTrue(payload in 1..65536L)
            InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
                putString("stream", "ZIP bytes=${entry.size}, index=$index, open=$payload, total=$received\n")
            })
        }
    }
}
