package dev.ferro.commander.servers

import dev.ferro.commander.core.*
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class FileOperationsTest(private val kind: String) {
    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}") fun kinds() = Server.entries.map { it.name }
    }

    @get:Rule val temp = TemporaryFolder()
    private val local by lazy { LocalStorage("local", "Local", temp.root) }

    @Before fun servers() = Servers.require()

    private fun withFolder(action: (RemoteStorage, FileStore, Location) -> Unit) =
        Server.valueOf(kind).connect().use { server ->
            val files = FileStore(listOf(local, server))
            val folder = server.root.child("Operations-" + kind)
            server.mkdir(folder)
            try { action(server, files, folder) } finally { files.delete(listOf(folder)) }
            assertNull(server.stat(folder))
        }

    @Test fun copiesInBothDirections() = withFolder { server, files, folder ->
        val source = local.root.child("測試 1.bin")
        val bytes = ByteArray(3 * 1024 * 1024 + 13) { (it * 31 + it / 7).toByte() }
        local.create(source).use { it.write(bytes) }
        local.setModified(source, 1_700_000_000_000)

        var sent = 0L
        assertThrows(CancellationException::class.java) {
            files.transfer(listOf(source), folder, move = true) { _, count ->
                sent += count
                if (sent > 1024 * 1024) throw CancellationException()
            }
        }
        assertEquals("a cancelled copy", emptyList<Entry>(), server.list(folder))
        assertEquals(bytes.size.toLong(), local.stat(source)!!.size)

        files.transfer(listOf(source), folder, move = true)
        assertNull(local.stat(source))
        val copy = server.list(folder).single()
        assertEquals(source.name, copy.name)
        assertEquals(1_700_000_000_000, copy.modified)
        assertEquals(copy, server.stat(copy.at))
        server.openReader(copy.at).use { assertArrayEquals(bytes, it.bytesAt(0, bytes.size)) }

        files.transfer(listOf(copy.at), local.root, move = false)
        assertArrayEquals(bytes, local.resolve(source).readBytes())
    }

    /** If both ends wait for each other before every part, this takes 10 seconds. */
    @Test fun sendsWithoutWaiting() = withFolder { server, _, folder ->
        val data = ByteArray(64 * 1024)
        val start = System.nanoTime()
        server.create(folder.child("film")).use { out -> repeat(128) { out.write(data) } }
        val millis = (System.nanoTime() - start) / 1_000_000
        println("$kind: 8 MiB sent in $millis ms")
        assertEquals(8 * MIB, server.stat(folder.child("film"))!!.size)
        assertTrue("$millis ms", millis < 4000)
    }

    @Test fun namesCollisionsAndReplacedText() = withFolder { server, files, folder ->
        val first = folder.child("first.txt")
        val second = folder.child("second.txt")
        for (file in listOf(first, second)) server.create(file).use { it.write(file.name.toByteArray()) }
        assertThrows(StorageError::class.java) { server.create(first).close() }
        assertThrows(StorageError::class.java) { server.move(first, second) }
        assertEquals("second.txt", files.readText(second))
        assertThrows(StorageError::class.java) { server.list(folder.child("absent")) }
        assertNull(server.stat(folder.child("absent")))

        files.rename(first, "改名.txt")
        assertEquals(listOf("second.txt", "改名.txt"), server.list(folder).map { it.name }.sorted())
        if (server.supportsReplace) {
            files.saveText(second, "second.txt", "更改")
            assertEquals("更改", files.readText(second))
            assertEquals(2, server.list(folder).size)
        }
        assertThrows("a folder with files", StorageError::class.java) { server.delete(folder) }
    }

    /** More than one answer of the server holds. */
    @Test fun longListing() = withFolder { server, _, folder ->
        val names = (1..400).map { "%04d-".format(it) + "長檔名".repeat(15) }
        Servers.change { sftp ->
            for (name in names) sftp.open("$FOLDER/${folder.path}/$name", setOf(net.schmizz.sshj.sftp.OpenMode.CREAT)).close()
        }
        assertEquals(names, server.list(folder).map { it.name }.sorted())
    }
}
