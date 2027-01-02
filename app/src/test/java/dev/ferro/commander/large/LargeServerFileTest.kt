package dev.ferro.commander.large

import dev.ferro.commander.core.*
import dev.ferro.commander.servers.MIB
import dev.ferro.commander.servers.GIB
import dev.ferro.commander.servers.Server
import dev.ferro.commander.servers.Servers
import dev.ferro.commander.servers.item
import dev.ferro.commander.servers.place
import java.io.RandomAccessFile
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Twice the memory that there is, or more, so that nothing can keep a whole file. */
@RunWith(Parameterized::class)
class LargeServerFileTest(private val kind: String) {
    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun kinds() = listOf(Server.SMB3, Server.SFTP, Server.FTP, Server.NFS).map { it.name }
    }

    @get:Rule val temp = TemporaryFolder()
    private val disk by lazy { LocalStorage("local", "Local", temp.root) }

    @Before fun conditions() {
        Servers.require()
        requireLittleMemory()
    }

    private fun connected(action: (RemoteStorage) -> Unit) = Server.valueOf(kind).connect().use(action)

    @Test fun viewsALogOf5GiBInAnArchiveOf20GiB() = connected { server ->
        val before = temporaryFiles()
        val archive = ArchiveStorage.mount(server, server.item("Big.zip"))
        val log = archive.item("events.log")
        assertEquals(5 * GIB, log.size)
        archive.view(log) { checkViewer(it, "END-OF-LOG") }
        assertEquals(before, temporaryFiles())
    }

    @Test fun searches128MiB() = connected { server ->
        val before = temporaryFiles()
        server.view(server.item("Places.bin")) { reader ->
            assertEquals(4 * GIB, reader.findBytes(4 * GIB - 128 * MIB, place(4 * GIB).toByteArray()) {})
        }
        assertEquals(before, temporaryFiles())
    }

    @Test fun verifies512MiB() = connected { server ->
        val archive = ArchiveStorage.mount(server, server.item("Library.zip"))
        var checked = 0L
        archive.verify { _, count -> checked += count }
        assertTrue("$checked bytes", checked > 512 * MIB)
    }

    @Test fun copies128MiBInBothDirections() = connected { server ->
        val files = FileStore(listOf(disk, server))
        RandomAccessFile(temp.root.resolve("film-$kind"), "rw").use {
            it.seek(128 * MIB - 4)
            it.writeBytes("TAIL")
        }
        val source = disk.root.child("film-$kind")
        val there = server.root.child(source.name)
        try {
            files.transfer(listOf(source), server.root, move = false)
            files.delete(listOf(source))
            files.transfer(listOf(there), disk.root, move = false)
        } finally {
            if (server.stat(there) != null) files.delete(listOf(there))
        }
        disk.view(disk.stat(source)!!) {
            assertEquals(128 * MIB, it.size)
            assertEquals("TAIL", String(it.bytesAt(it.size - 4, 4)))
        }
    }

    /** As many as the app allows, at two places each. */
    @Test fun sixteenPlayersAtOnce() = connected { server ->
        val film = server.item("Places.bin")
        val pool = Executors.newFixedThreadPool(16)
        try {
            List(16) { number ->
                pool.submit {
                    StreamedFile(server, film).use { file ->
                        val buffer = ByteArray(128 * 1024)
                        for (at in listOf(number * 8 * MIB, 4 * GIB)) {
                            for (offset in at until at + 4 * MIB step buffer.size.toLong()) {
                                assertEquals(buffer.size, file.read(offset, buffer))
                            }
                            file.read(4 * GIB, buffer)
                            assertEquals(place(4 * GIB), String(buffer, 0, 20))
                        }
                    }
                }
            }.forEach { it.get(100, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
    }

    /** More of them than a list shows, and with more letters than fit into the memory. */
    @Test fun lists200000LongNames() = connected { server ->
        val files = FileStore(listOf(server))
        val folder = server.root.child("Many")
        val all = files.browse(folder, Listing())
        assertTrue(all.limited)
        assertTrue("${all.entries.size} names", all.entries.size in 1000..10_000)
        val name = "long name ".repeat(18) + 199_999
        val one = files.browse(folder, Listing(query = name))
        assertEquals(listOf(name), one.entries.map { it.name })
        assertFalse(one.limited)
    }
}
