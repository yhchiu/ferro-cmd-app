package dev.ferro.commander.servers

import dev.ferro.commander.Relay
import dev.ferro.commander.core.*
import net.schmizz.sshj.sftp.FileAttributes
import net.schmizz.sshj.sftp.OpenMode
import net.schmizz.sshj.sftp.RenameFlags
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Reads large files the way a player does, from every kind of server. */
@RunWith(Parameterized::class)
class StreamingTest(private val kind: String) {
    companion object {
        /** What Android asks a proxy file descriptor for at once. */
        private const val READ = 128 * 1024

        @JvmStatic @Parameterized.Parameters(name = "{0}") fun kinds() = Server.entries.map { it.name }
    }

    /** A read that never ends is an error as well. */
    @get:Rule val limit: Timeout = Timeout.seconds(60)
    private val server get() = Server.valueOf(kind)
    /** What is fetched ahead at most. */
    private val Server.ahead get() = when (this) {
        Server.SFTP -> 7 * ReadAhead.BLOCK
        Server.FTP -> 0
        Server.NFS -> 2 * ReadAhead.BLOCK
        else -> 4 * ReadAhead.BLOCK
    }
    /** NFS opens connections for a stream. The others use what they have. */
    private val Server.lines get() = if (this == Server.NFS) 3 else 0
    private val Server.quarter get() = if (smb) 0.8 else 1.6

    @Before fun servers() = Servers.require()

    private fun StreamedFile.bytes(offset: Long, length: Int) =
        ByteArray(length).also { assertEquals(length, read(offset, it)) }

    private fun StreamedFile.play(from: Long, length: Long) {
        val buffer = ByteArray(READ)
        for (at in from until from + length step READ.toLong()) assertEquals(READ, read(at, buffer))
    }

    private fun <T> seconds(action: () -> T): Double {
        val start = System.nanoTime()
        action()
        return (System.nanoTime() - start) / 1e9
    }

    @Test fun offsetsOnBothSidesOf2And4GiB() = server.connect().use { storage ->
        StreamedFile(storage, storage.item("Places.bin")).use { file ->
            val end = file.entry.size
            assertEquals(6 * GIB, end)
            for (at in listOf(4 * GIB, 0, 2 * GIB, end - 20, 5 * GIB)) assertEquals(place(at), String(file.bytes(at, 20)))
            for (at in listOf(2 * GIB, 4 * GIB)) {
                assertEquals(place(at - 20) + place(at), String(file.bytes(at - 20, 40)))
            }
            assertEquals(20, file.read(end - 20, ByteArray(READ)))
            assertEquals(0, file.read(end, ByteArray(READ)))
        }
    }

    @Test fun archiveEntriesBehind4GiB() = server.connect().use { storage ->
        val zip = ArchiveStorage.mount(storage, storage.item("Big.zip"))
        StreamedFile(zip, zip.item("late.txt")).use {
            assertEquals("Starts behind 4 GiB.\n", String(it.bytes(0, it.entry.size.toInt())))
        }
        StreamedFile(zip, zip.item("events.log")).use {
            assertEquals("END-OF-LOG\n", String(it.bytes(5 * GIB - 11, 11)))
        }
        StreamedFile(zip, zip.item("Film.mp4")).use { inside ->
            StreamedFile(storage, storage.item("Short.mp4")).use { outside ->
                assertEquals(outside.entry.size, inside.entry.size)
                for (at in listOf(0L, MIB, inside.entry.size - READ)) {
                    assertArrayEquals(outside.bytes(at, READ), inside.bytes(at, READ))
                }
            }
        }
    }

    /** The viewer, a thumbnail, listings and two players share one connection. */
    @Test fun severalReadersAtOnce() = server.connect().use { storage ->
        val places = storage.item("Places.bin")
        val zip = ArchiveStorage.mount(storage, storage.item("Library.zip"))
        val picture = zip.stat(zip.root.child("Samples").child("Picture.png"))!!
        val jobs = listOf<() -> Unit>(
            { StreamedFile(storage, places).use { assertEquals(place(2 * GIB), String(it.bytes(2 * GIB, 20))) } },
            { StreamedFile(storage, places).use { assertEquals(place(5 * GIB), String(it.bytes(5 * GIB, 20))) } },
            { storage.view(places) { assertEquals(place(4 * GIB).trim(), it.page(4 * GIB, false).lines.first()) } },
            { zip.read(picture.at).use { assertEquals(picture.size, it.readBytes().size.toLong()) } },
            { assertTrue(storage.list(storage.root).contains(places)) },
        )
        val pool = Executors.newFixedThreadPool(jobs.size)
        try {
            jobs.map { job -> pool.submit { repeat(20) { job() } } }.forEach { it.get(50, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
    }

    /** A player that starts, jumps to the middle and looks at the end. */
    @Test fun onlyWhatIsAskedForCrossesTheNetwork() = Relay(*server.ports).use { relay ->
        server.connect(relay).use { storage ->
            StreamedFile(storage, storage.item("Film.mp4")).use { file ->
                relay.reset()
                file.play(0, 4 * MIB)
                file.play(file.entry.size / 2, 4 * MIB)
                file.bytes(file.entry.size - 64 * 1024, 64 * 1024)
                Thread.sleep(200)
                val asked = 8 * MIB + 64 * 1024
                val moved = relay.received.get()
                println("$kind: asked for %.1f MiB, moved %.1f MiB, %d requests, %d connections".format(
                    asked / 1.0 / MIB, moved / 1.0 / MIB, relay.requests.get(), relay.connections.get()))
                if (server == Server.FTP) {
                    // The server goes on sending until it notices that the connection is closed.
                    assertTrue("$moved bytes", moved < asked + 3 * 8 * MIB)
                    assertTrue("${relay.connections.get()} connections", relay.connections.get() <= 8)
                } else {
                    // After both jumps a few blocks are on their way that nobody waits for any more.
                    assertTrue("$moved bytes", moved < asked * 1.05 + 2 * server.ahead)
                    assertTrue("${relay.connections.get()} connections", relay.connections.get() <= server.lines)
                }
            }
        }
    }

    /** Sound and pictures that are not stored next to each other. Recorded as a basis for improvements. */
    @Test fun twoPlacesInTurn() = Relay(*server.ports).use { relay ->
        server.connect(relay).use { storage ->
            StreamedFile(storage, storage.item("Film.mp4")).use { file ->
                relay.reset()
                repeat(10) {
                    file.play(it * READ.toLong(), READ.toLong())
                    file.play(GIB + it * READ, READ.toLong())
                }
                Thread.sleep(200)
                println("$kind, two places in turn: asked for 2.5 MiB, moved %.1f MiB, %d requests, %d connections".format(
                    relay.received.get() / 1.0 / MIB, relay.requests.get(), relay.connections.get()))
                // FTP needs a login and a connection for the data whenever the place changes.
                assertTrue("${relay.connections.get()}", relay.connections.get() <= if (server == Server.FTP) 8 else server.lines)
            }
        }
    }

    /** A player that leaves out a second sound track, for example. */
    @Test fun smallGaps() = Relay(*server.ports).use { relay ->
        server.connect(relay).use { storage ->
            StreamedFile(storage, storage.item("Places.bin")).use { file ->
                file.bytes(0, 1)
                relay.reset()
                repeat(20) { file.bytes(4 * GIB + it * READ, READ / 2) }
                assertEquals(place(5 * GIB), String(file.bytes(5 * GIB, 20)))
                // For FTP, a login and a connection for the data at each of the two places.
                val most = if (server == Server.FTP) 4 else server.lines
                assertTrue("${relay.connections.get()}", relay.connections.get() <= most)
            }
        }
    }

    /** The delay decides the time here, not the computer. */
    @Test fun farAwayServer() = Relay(*server.ports).use { relay ->
        server.connect(relay).use { storage ->
            StreamedFile(storage, storage.item("Film.mp4")).use { file ->
                file.bytes(0, 1)
                relay.roundTripMillis = 50
                val time = seconds { file.play(0, 4 * MIB) }
                val jumps = List(5) { seconds { file.bytes((it + 1) * 512 * MIB, READ) } }.sorted()
                println("$kind, 50 ms away: 4 MiB in %.2f s, %.0f Mbit/s, a jump takes %.2f s".format(
                    time, 4 * 8.388608 / time, jumps[2]))
                relay.roundTripMillis = 0
                // A quarter of what version 1.5.1 took, and no later start at another place.
                assertTrue("$time s", time < server.quarter)
                if (server != Server.FTP) assertTrue("$jumps s", jumps[2] < 0.3)
            }
        }
    }

    @Test fun browsingWhileThreeFilesArePlayed() = Relay(*server.ports).use { relay ->
        server.connect(relay).use { storage ->
            fun listings() = List(7) { seconds { storage.scan(storage.root, {}) {} } }.sorted()[3]
            val film = storage.item("Film.mp4")
            val stop = AtomicBoolean()
            val pool = Executors.newFixedThreadPool(3)
            try {
                relay.roundTripMillis = 50
                val idle = listings()
                val played = AtomicLong()
                val players = List(3) { number ->
                    pool.submit {
                        StreamedFile(storage, film).use { file ->
                            val buffer = ByteArray(READ)
                            var offset = number * GIB
                            while (!stop.get()) offset += file.read(offset, buffer).also { played.addAndGet(it.toLong()) }
                        }
                    }
                }
                while (played.get() < 3 * MIB) Thread.sleep(10)
                val busy = listings()
                println("$kind, 50 ms away: a listing takes %.2f s, and %.2f s while three files are played".format(idle, busy))
                assertTrue("$busy s instead of $idle s", busy < 2 * idle)
                relay.roundTripMillis = 0
                stop.set(true)
                players.forEach { it.get(30, TimeUnit.SECONDS) }
            } finally {
                stop.set(true)
                pool.shutdown()
            }
        }
    }

    /** What is fetched by several threads has to come together in the right order. */
    @Test fun aCopyIsTheSame() = Relay(*server.ports).use { relay ->
        fun InputStream.digest() = DigestInputStream(this, MessageDigest.getInstance("SHA-256"))
            .also { input -> input.use { it.copyTo(OutputStream.nullOutputStream(), 64 * 1024) } }.messageDigest.digest()
        val expected = Servers.change { sftp ->
            sftp.open("$FOLDER/Short.mp4").use { it.RemoteFileInputStream().digest() }
        }
        server.connect(relay).use { storage ->
            relay.roundTripMillis = 5
            val film = storage.item("Short.mp4")
            assertArrayEquals(expected, storage.checkedInput(film) {}.digest())
            val zip = ArchiveStorage.mount(storage, storage.item("Big.zip"))
            assertArrayEquals(expected, zip.checkedInput(zip.item("Film.mp4")) {}.digest())
        }
    }

    private fun withFile(action: (String, RemoteStorage) -> Unit) {
        val name = "changing-${kind.lowercase()}.bin"
        fun write(path: String, letter: Char) = Servers.change { sftp ->
            sftp.open(path, setOf(OpenMode.WRITE, OpenMode.CREAT, OpenMode.TRUNC)).use { file ->
                val block = ByteArray(32 * 1024) { letter.code.toByte() }
                for (at in 0 until 4 * MIB step block.size.toLong()) file.write(at, block, 0, block.size)
            }
        }
        val path = "$FOLDER/$name"
        write(path, 'A')
        try {
            server.connect().use { action(name, it) }
        } finally {
            Servers.change { it.rm(path) }
        }
    }

    @Test fun fileThatWasReplacedSinceItWasListed() = withFile { name, storage ->
        val path = "$FOLDER/$name"
        val listed = storage.list(storage.root).single { it.name == name }
        StreamedFile(storage, listed).use { assertEquals('A'.code.toByte(), it.bytes(MIB, 1)[0]) }
        Servers.change { sftp ->
            sftp.open("$path.new", setOf(OpenMode.WRITE, OpenMode.CREAT)).use { it.write(4 * MIB - 1, byteArrayOf(66), 0, 1) }
            sftp.rename("$path.new", path, setOf(RenameFlags.OVERWRITE))
            // The same length, and later by more than the whole seconds that SFTP and FTP tell.
            val time = listed.modified / 1000 + 10
            sftp.setattr(path, FileAttributes.Builder().withAtimeMtime(time, time).build())
        }
        assertEquals(listed.size, storage.item(name).size)
        StreamedFile(storage, listed).use { file ->
            assertThrows(StorageError::class.java) { file.read(0, ByteArray(READ)) }
        }
        val failure = assertThrows(StorageError::class.java) { storage.checkedRange(listed) {}.close() }
        assertEquals(ErrorCode.FILE_CHANGED_REFRESH, failure.code)
    }

    /** FTP opens the file again for another place, and then it may be another one. */
    @Test fun fileThatIsReplacedWhileItIsRead() = withFile { name, storage ->
        StreamedFile(storage, storage.item(name)).use { file ->
            assertEquals('A'.code.toByte(), file.bytes(0, 1)[0])
            Servers.change { sftp ->
                val path = "$FOLDER/$name"
                sftp.open("$path.new", setOf(OpenMode.WRITE, OpenMode.CREAT)).use { it.write(4 * MIB - 1, byteArrayOf(66), 0, 1) }
                val time = System.currentTimeMillis() / 1000 + 10
                sftp.setattr("$path.new", FileAttributes.Builder().withAtimeMtime(time, time).build())
                sftp.rename("$path.new", path, setOf(RenameFlags.OVERWRITE))
            }
            if (server == Server.FTP) {
                val failure = assertThrows(StorageError::class.java) { file.read(3 * MIB, ByteArray(READ)) }
                assertEquals(ErrorCode.FILE_CHANGED_REFRESH, failure.code)
            } else {
                // Their handles keep the old file.
                assertEquals('A'.code.toByte(), runCatching { file.bytes(3 * MIB, 1)[0] }.getOrDefault('A'.code.toByte()))
            }
        }
    }

    @Test fun fileThatShrinksWhileItIsRead() = withFile { name, storage ->
        StreamedFile(storage, storage.item(name)).use { file ->
            file.bytes(0, READ)
            Servers.change { it.truncate("$FOLDER/$name", MIB) }
            assertThrows(StorageError::class.java) { file.read(3 * MIB, ByteArray(READ)) }
        }
    }

    @Test fun networkThatGoesAway(): Unit = Relay(*server.ports).use { relay ->
        server.connect(relay).use { storage ->
            val file = StreamedFile(storage, storage.item("Places.bin"))
            file.bytes(0, READ)
            relay.cut()
            val time = seconds {
                // FTP and NFS open new connections for the contents, and go on. An error is fine, other contents are not.
                val result = runCatching { String(file.bytes(4 * GIB, 20)) }
                println("$kind without network: ${result.exceptionOrNull()?.message ?: "goes on"}")
                assertEquals(place(4 * GIB), result.getOrDefault(place(4 * GIB)))
                if (server != Server.FTP && server != Server.NFS) assertTrue(result.exceptionOrNull() is StorageError)
                // The connection itself does not come back, for none of them.
                assertThrows(StorageError::class.java) { storage.stat(storage.root.child("Places.bin")) }
                assertFalse(storage.connected)
            }
            assertTrue("$time s", time < 1)
            runCatching { file.close() }
        }
    }

    /** The server waits for a read, and the app for nothing. */
    @Test fun aLostConnectionIsNoticedBeforeItIsUsed() {
        if (!server.smb && server != Server.SFTP) return // The others have no thread that listens.
        Relay(*server.ports).use { relay ->
            server.connect(relay).use { storage ->
                storage.item("Places.bin")
                assertTrue(storage.connected)
                relay.cut()
                val time = seconds { while (storage.connected) Thread.sleep(5) }
                assertTrue("$time s", time < 1)
            }
        }
    }

    @Test fun repeatedInterruptionsLeaveNothingBehind(): Unit = Relay(*server.ports).use { relay ->
        fun threads() = Thread.getAllStackTraces().keys.filter { thread ->
            // Those of the relay end with its connections. Ours for reading ahead wait for more work for ten seconds.
            thread.isAlive && !thread.name.startsWith("FerroReadAhead") && !thread.name.startsWith("Thread-")
        }.map { it.name }.toSet()
        fun interrupted() {
            val storage = server.connect(relay)
            val file = StreamedFile(storage, storage.item("Places.bin"))
            file.bytes(0, READ)
            relay.cut()
            assertThrows(StorageError::class.java) { storage.stat(storage.root.child("Places.bin")) }
            runCatching { file.close() }
            storage.close()
        }
        interrupted()
        Thread.sleep(200)
        val before = threads()
        val time = seconds { repeat(20) { interrupted() } }
        assertTrue("$time s", time < 20)
        var left = threads() - before
        repeat(40) { if (left.isNotEmpty()) { Thread.sleep(50); left = threads() - before } }
        assertEquals(emptySet<String>(), left)
    }

    /** Nobody says that the connection is gone. Takes half a minute, so only for one of each library. */
    @Test fun serverThatNoLongerAnswers() {
        if (server != Server.SMB3) return
        Relay(*server.ports).use { relay ->
            val storage = server.connect(relay)
            val file = StreamedFile(storage, storage.item("Places.bin"))
            file.bytes(0, READ)
            relay.silent = true
            val time = seconds { assertThrows(StorageError::class.java) { file.bytes(4 * GIB, 20) } }
            assertTrue("$time s", time in 25.0..35.0)
            relay.cut()
            storage.close()
        }
    }
}
