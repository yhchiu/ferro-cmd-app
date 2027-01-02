package dev.ferro.commander.servers

import dev.ferro.commander.Relay
import dev.ferro.commander.core.*
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import net.schmizz.sshj.sftp.FileAttributes
import net.schmizz.sshj.sftp.OpenMode
import net.schmizz.sshj.sftp.RenameFlags
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** The network goes away while something is read, and comes back. */
@RunWith(Parameterized::class)
class InterruptionTest(private val kind: String) {
    companion object {
        private const val READ = 128 * 1024
        @JvmStatic @Parameterized.Parameters(name = "{0}") fun kinds() = Server.entries.map { it.name }
    }

    @get:Rule val limit: Timeout = Timeout.seconds(60)
    private val server get() = Server.valueOf(kind)
    @Before fun servers() = Servers.require()

    private val expected by lazy {
        Servers.change { sftp -> sftp.open("$FOLDER/Short.mp4").use { digest(it.RemoteFileInputStream()) } }.toList()
    }

    /** [at] is called at the start and the quarters. */
    private fun digest(input: InputStream, size: Long = Long.MAX_VALUE, at: (Int) -> Unit = {}): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var done = 0L
        var part = 0
        input.use {
            while (true) {
                if (part < 4 && done >= size / 4 * part) at(part++)
                val count = it.read(buffer)
                if (count < 0) return digest.digest()
                digest.update(buffer, 0, count)
                done += count
            }
        }
    }

    private fun StreamedFile.asStream() = object : InputStream() {
        private var next = 0L
        override fun read() = error("only blocks")
        override fun read(buffer: ByteArray, start: Int, length: Int): Int {
            val data = ByteArray(length)
            val count = read(next, data)
            if (count == 0) return -1
            data.copyInto(buffer, start, 0, count)
            next += count
            return count
        }
        override fun close() = this@asStream.close()
    }

    /** At the start, when nothing was read yet, and three times later. */
    @Test fun playingAndCopyingGoOn() = Relay(*server.ports).use { relay ->
        server.steady(relay).use { storage ->
            val film = storage.item("Short.mp4")
            val cut = { _: Int -> relay.cut() }
            assertEquals("a film", expected, digest(StreamedFile(storage, film).asStream(), film.size, cut).toList())
            assertEquals("a copy", expected, digest(storage.checkedInput(film) {}, film.size, cut).toList())
            val zip = ArchiveStorage.mount(storage, storage.item("Big.zip"))
            val member = zip.item("Film.mp4")
            assertEquals("a film in an archive", expected, digest(StreamedFile(zip, member).asStream(), member.size, cut).toList())
            relay.cut()
            assertTrue("the pane goes on, too", storage.list(storage.root).any { it.name == "Short.mp4" })
            assertTrue(storage.connected)
        }
    }

    /** As long as a player has something left, and a little more. */
    @Test fun aFewSecondsWithoutNetwork() = Relay(*server.ports).use { relay ->
        server.steady(relay).use { storage ->
            StreamedFile(storage, storage.item("Places.bin")).use { file ->
                val buffer = ByteArray(20)
                file.read(0, buffer)
                relay.away = true
                relay.cut()
                val back = Thread { Thread.sleep(2500); relay.away = false }.apply { start() }
                val start = System.nanoTime()
                assertEquals(20, file.read(4 * GIB, buffer))
                val seconds = (System.nanoTime() - start) / 1e9
                assertEquals(place(4 * GIB), String(buffer))
                assertTrue("$seconds s", seconds in 2.0..5.0) // Tries at 0, 1, 3 and 7 seconds.
                back.join()
            }
        }
    }

    @Test fun anotherFileAfterTheInterruption() = Relay(*server.ports).use { relay ->
        val path = "$FOLDER/interrupted-${kind.lowercase()}.bin"
        fun write(letter: Char, age: Int) = Servers.change { sftp ->
            sftp.open("$path.new", setOf(OpenMode.WRITE, OpenMode.CREAT)).use { it.write(4 * MIB - 1, byteArrayOf(letter.code.toByte()), 0, 1) }
            val time = System.currentTimeMillis() / 1000 - age
            sftp.setattr("$path.new", FileAttributes.Builder().withAtimeMtime(time, time).build())
            sftp.rename("$path.new", path, setOf(RenameFlags.OVERWRITE))
        }
        write('A', age = 100)
        try {
            server.steady(relay).use { storage ->
                val item = storage.item(path.substringAfterLast('/'))
                val buffer = ByteArray(1)
                StreamedFile(storage, item).use { file ->
                    file.read(4 * MIB - 1, buffer)
                    assertEquals('A'.code.toByte(), buffer[0])
                    write('B', age = 50)
                    relay.cut()
                    val result = runCatching { file.read(4 * MIB - 1, buffer) }
                    // The handles of NFS outlive a connection and still mean the old file.
                    if (server == Server.NFS && result.isSuccess) assertEquals('A'.code.toByte(), buffer[0])
                    else assertEquals(ErrorCode.FILE_CHANGED_REFRESH, (result.exceptionOrNull() as StorageError).code)
                }
                StreamedFile(storage, item).use { file ->
                    Servers.change { it.rm(path) }
                    relay.cut()
                    val failure = assertThrows(StorageError::class.java) { file.read(0, buffer) }
                    assertEquals(ErrorCode.FILE_CHANGED_REFRESH, failure.code)
                }
            }
        } finally {
            Servers.change { sftp -> if (sftp.statExistence(path) != null) sftp.rm(path) }
        }
    }

    /** Servers lock accounts after a few wrong ones. */
    @Test fun aPasswordThatNoLongerFitsIsTriedOnce() {
        if (server == Server.NFS) return
        Relay(*server.ports).use { relay ->
            val right = server.login(relay)
            val wrong = server.login(relay, "something else".toCharArray())
            val logins = AtomicInteger()
            val changed = object : Login {
                override fun connect(): RemoteStorage { logins.incrementAndGet(); return wrong.connect() }
                override fun close() = wrong.close()
            }
            ReconnectingStorage(right.connect(), changed).use { storage ->
                val item = storage.item("Places.bin")
                relay.cut()
                repeat(3) { assertThrows(StorageError::class.java) { storage.stat(item.at) } }
                assertEquals(1, logins.get())
                assertFalse(storage.connected)
            }
            right.close()
        }
    }

    /** What was deleted or created may have happened before the answer got lost. */
    @Test fun changesAreNotRepeatedButPossibleAgain(): Unit = Relay(*server.ports).use { relay ->
        server.steady(relay).use { storage ->
            val folder = storage.root.child("interrupted-${kind.lowercase()}")
            storage.probe()
            relay.cut()
            // Known at once for some protocols, and only after an error for others.
            runCatching { storage.mkdir(folder) }.onFailure { assertTrue("$it", it is ConnectionLost) }
            if (storage.stat(folder) == null) storage.mkdir(folder)
            storage.delete(folder)
            assertNull(storage.stat(folder))
        }
    }
}
