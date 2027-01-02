package dev.ferro.commander.servers

import dev.ferro.commander.Relay
import dev.ferro.commander.core.*
import java.util.concurrent.CancellationException
import net.schmizz.sshj.sftp.FileAttributes
import net.schmizz.sshj.sftp.OpenMode
import net.schmizz.sshj.sftp.RenameFlags
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Servers that can or allow less than others. */
class BasicFtpTest {
    @Before fun servers() = Servers.require()

    /** Without REST, MLST and MLSD. Jumps would have to read everything before the place. */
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

    /** One of them is for listings. So a film gets the other one, and listings take turns with it. */
    @Test fun playsAndBrowsesWithTwoConnections() {
        val profile = RemoteProfile(Servers.host!!, "/", Protocol.FTP, port = 2123, username = "tester")
        FtpStorage.connect(profile, Servers.password()).use { server ->
            val places = server.item("Places.bin")
            StreamedFile(server, places).use { file ->
                val buffer = ByteArray(20)
                for (round in 1..3) {
                    for (at in listOf(0L, 4 * GIB)) {
                        assertEquals(20, file.read(at, buffer))
                        assertEquals(place(at), String(buffer))
                    }
                    assertTrue(server.list(server.root).any { it.name == "Places.bin" })
                }
                val stopped = assertThrows(CancellationException::class.java) {
                    server.scan(server.root, {}) { throw CancellationException() }
                }
                assertNotNull(stopped)
                assertTrue(server.connected)
                assertEquals(places, server.item("Places.bin"))
            }
            // There is room again.
            server.openReader(places.at).use { assertEquals(place(0), String(it.bytesAt(0, 20))) }
        }
    }

    /** It accepts every connection, but not that anything is sent to more than one. */
    @Test fun playsWithOneTransferAtATime() {
        val profile = RemoteProfile(Servers.host!!, "/", Protocol.FTP, port = 2124, username = "tester")
        FtpStorage.connect(profile, Servers.password()).use { server ->
            val places = server.item("Places.bin")
            StreamedFile(server, places).use { file ->
                val buffer = ByteArray(20)
                for (at in listOf(0L, 4 * GIB, 2 * GIB, 4 * GIB, 0L)) {
                    assertEquals(20, file.read(at, buffer))
                    assertEquals(place(at), String(buffer))
                }
                // Nobody waits forever for the other one.
                assertThrows(StorageError::class.java) { server.openReader(places.at).use { it.bytesAt(0, 20) } }
                assertEquals(20, file.read(4 * GIB, buffer))
            }
            server.openReader(places.at).use { assertEquals(place(0), String(it.bytesAt(0, 20))) }
        }
    }

    /** Without MLST, the size and the time have to do. */
    @Test fun noticesAnotherFileOfTheSameSize() {
        fun write(letter: Char, age: Int) = Servers.change { sftp ->
            val path = "$FOLDER/changing-plain.bin"
            sftp.open("$path.new", setOf(OpenMode.WRITE, OpenMode.CREAT)).use {
                it.write(4 * MIB - 1, byteArrayOf(letter.code.toByte()), 0, 1)
            }
            val time = System.currentTimeMillis() / 1000 - age
            sftp.setattr("$path.new", FileAttributes.Builder().withAtimeMtime(time, time).build())
            sftp.rename("$path.new", path, setOf(RenameFlags.OVERWRITE))
        }
        write('A', age = 100)
        try {
            FtpStorage.connect(RemoteProfile(Servers.host!!, "/", Protocol.FTP, port = 2123, username = "tester"), Servers.password()).use { server ->
                StreamedFile(server, server.item("changing-plain.bin")).use { file ->
                    val buffer = ByteArray(1)
                    assertEquals(1, file.read(4 * MIB - 1, buffer))
                    assertEquals('A'.code.toByte(), buffer[0])
                    file.read(0, buffer)
                    write('B', age = 50)
                    val failure = assertThrows(StorageError::class.java) { file.read(4 * MIB - 1, buffer) }
                    assertEquals(ErrorCode.FILE_CHANGED_REFRESH, failure.code)
                }
            }
        } finally {
            Servers.change { it.rm("$FOLDER/changing-plain.bin") }
        }
    }
}
