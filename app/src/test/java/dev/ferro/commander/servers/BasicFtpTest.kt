package dev.ferro.commander.servers

import dev.ferro.commander.Relay
import dev.ferro.commander.core.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** A server without REST, MLST and MLSD. Jumps would have to read everything before the place. */
class BasicFtpTest {
    @Before fun servers() = Servers.require()

    @Test fun readsFromTheStartButNeverStreams() {
        val profile = RemoteProfile(Servers.host!!, "/", Protocol.FTP, port = 2120, guest = true)
        Relay(2120, *(23100..23129).toList().toIntArray()).use { relay ->
            FtpStorage.connect(profile.copy(host = relay.host), charArrayOf()).use { server ->
                val listing = server.list(server.root).associateBy { it.name }
                assertEquals("Ferro Commander", FileStore(listOf(server)).readText(listing.getValue("Example.txt").at))
                val zip = listing.getValue("Library.zip")
                relay.reset()
                assertFalse(server.canSeek(zip.at))
                assertThrows(StorageError::class.java) { server.openReader(zip.at).close() }
                assertThrows(StorageError::class.java) { ArchiveStorage.mount(server, zip) }
                assertThrows(StorageError::class.java) { StreamedFile(server, zip).read(1000, ByteArray(10)) }
                assertTrue("${relay.received.get()} bytes", relay.received.get() < 64 * 1024)
            }
        }
    }
}
