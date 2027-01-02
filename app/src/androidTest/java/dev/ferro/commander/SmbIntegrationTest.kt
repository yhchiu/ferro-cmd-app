package dev.ferro.commander

import androidx.test.platform.app.InstrumentationRegistry
import android.system.Os
import dev.ferro.commander.core.*
import java.io.File
import java.util.UUID
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt in with a loopback fixture and a disposable credential in memory. */
class SmbIntegrationTest {
    /** The system has to offer the ciphers of SMB 3. */
    @Test fun shareThatRequiresEncryption() {
        val port = InstrumentationRegistry.getArguments().getString("smbPort")?.toInt()
        assumeTrue(port != null)
        val profile = RemoteProfile("localhost", "Encrypted", port = port!!, username = "tester")
        SmbStorage.connect(profile, fixturePassword()).use { server ->
            val file = server.root.child(UUID.randomUUID().toString())
            server.create(file).use { it.write(42) }
            assertEquals(42, server.read(file).use { it.read() })
            server.delete(file)
        }
    }

    @Test fun authenticatedRoundTripAndGuestAccess() {
        val port = InstrumentationRegistry.getArguments().getString("smbPort")?.toInt()
        assumeTrue(port != null)
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val password = fixturePassword()
        val profile = RemoteProfile("localhost", "Files", port = port!!, username = "tester")
        val guest = profile.copy(share = "Public", guest = true, username = "")
        SmbStorage.connect(guest, charArrayOf()).use { server ->
            val file = server.root.child(UUID.randomUUID().toString())
            server.create(file).use { it.write(42) }
            assertEquals(42, server.read(file).use { it.read() })
            server.delete(file)
            assertNull(server.stat(file))
        }
        assertThrows(StorageError::class.java) {
            SmbStorage.connect(guest.copy(guest = false, username = "unknown"), charArrayOf()).close()
        }
        val dir = File(app.cacheDir, UUID.randomUUID().toString())
        check(dir.mkdir())
        val local = LocalStorage("test", "Test", dir)
        val server = try {
            SmbStorage.connect(profile, password)
        } finally {
            password.fill('\u0000')
        }
        server.use {
            val files = FileStore(listOf(local, server))
            val root = server.root.child("Test-" + UUID.randomUUID())
            server.mkdir(root)
            try {
                assertThrows(StorageError::class.java) { server.list(root.child("absent")) }
                assertThrows(StorageError::class.java) {
                    files.transfer(listOf(root), root.copy(path = root.path.uppercase()), false)
                }
                val text = root.child("報告 1.txt")
                files.importFile(text, "首次".byteInputStream())
                assertThrows(StorageError::class.java) { server.create(text).close() }
                val other = root.child("second")
                server.create(other).close()
                assertThrows(StorageError::class.java) { server.move(other, text) }
                files.saveText(text, "首次", "修改")
                files.rename(text, "new.txt")
                val edited = root.child("new.txt")
                assertEquals("修改", files.readText(edited))
                assertEquals(server.stat(edited), server.list(root).single { it.at == edited })
                val snapshot = app.stageExports(files, listOf(server.stat(edited)!!)) { _, _ -> }.single()
                val uri = app.readUri(snapshot)
                assertFalse(uri.toString().contains(server.id))
                assertEquals("修改", app.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() })
                assertThrows(java.io.FileNotFoundException::class.java) {
                    app.contentResolver.openFileDescriptor(uri, "rw")?.close()
                }
                val cache = File(app.cacheDir, snapshot.at.source)
                check(File(cache, snapshot.at.path.substringBefore('/')).setLastModified(1))
                app.expireExports()
                assertFalse(File(cache, snapshot.at.path).exists())

                val source = local.root.child("bytes.bin")
                val bytes = ByteArray(2 * 1024 * 1024 + 7) { (it * 31).toByte() }
                files.importFile(source, bytes.inputStream())
                val remote = root.child(source.name)
                var sent = 0L
                assertThrows(CancellationException::class.java) {
                    files.transfer(listOf(source), root, true) { _, count ->
                        sent += count
                        if (sent > 128 * 1024) throw CancellationException()
                    }
                }
                assertNull(server.stat(remote))
                assertNotNull(local.stat(source))
                files.transfer(listOf(source), root, true)
                assertNull(local.stat(source))
                assertEquals(bytes.size.toLong(), server.stat(remote)!!.size)
                val stream = app.readUri(StreamFiles.issue(server, server.stat(remote)!!))
                app.contentResolver.openFileDescriptor(stream, "r")!!.use { descriptor ->
                    assertEquals(bytes.size.toLong(), descriptor.statSize)
                    val chunk = ByteArray(8192)
                    for (offset in listOf(1_500_003L, 123L)) {
                        assertEquals(chunk.size, Os.pread(descriptor.fileDescriptor, chunk, 0, chunk.size, offset))
                        assertArrayEquals(bytes.copyOfRange(offset.toInt(), offset.toInt() + chunk.size), chunk)
                    }
                }
                StreamFiles.revoke(server)
                assertThrows(java.io.FileNotFoundException::class.java) {
                    app.contentResolver.openFileDescriptor(stream, "r")?.close()
                }
                server.openReader(remote).use { reader ->
                    assertEquals(bytes.size.toLong(), reader.size)
                    reader.seek(reader.size - 5)
                    assertArrayEquals(bytes.copyOfRange(10, 80010), reader.bytesAt(10, 80000))
                    assertArrayEquals(bytes.takeLast(5).toByteArray(), reader.readBytes())
                    assertEquals(-1, reader.read())
                    reader.seek(3)
                    assertEquals(bytes[3].toInt() and 255, reader.read())
                }
                files.transfer(listOf(root), local.root, false)
                assertArrayEquals(bytes, File(dir, root.name + "/" + source.name).readBytes())
                assertThrows(StorageError::class.java) { server.delete(root) }
            } finally {
                files.delete(listOf(root))
                dir.deleteRecursively()
            }
        }
        assertFalse(server.connected)
        assertThrows(StorageError::class.java) { server.list(server.root) }
    }
}
