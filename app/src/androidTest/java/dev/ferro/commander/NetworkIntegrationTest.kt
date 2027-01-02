package dev.ferro.commander

import android.system.Os
import androidx.test.platform.app.InstrumentationRegistry
import dev.ferro.commander.core.*
import java.io.File
import java.util.UUID
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** A one-byte length and that many printable ASCII bytes over an isolated adb reverse. */
internal fun fixturePassword(): CharArray = java.net.Socket("localhost", 2625).use { socket ->
    socket.soTimeout = 5000
    val stream = socket.getInputStream()
    val count = stream.read().also { check(it in 1..128) }
    CharArray(count) { stream.read().also { check(it in 33..126) }.toChar() }
}

/** Opt-in isolated, loopback-only services. */
class NetworkIntegrationTest {
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun fixture(test: (CharArray) -> Unit) {
        assumeTrue(InstrumentationRegistry.getArguments().getString("networkFixture") == "true")
        val password = fixturePassword()
        try { test(password) } finally { password.fill('\u0000') }
    }

    @Test fun ftp() = fixture { password ->
        val profile = RemoteProfile("localhost", "/", Protocol.FTP, port = 2121, username = "tester")
        FtpStorage.connect(profile.copy(guest = true, username = ""), charArrayOf()).use {
            assertTrue(it.list(it.root).any { file -> file.name == "Library.zip" })
        }
        FtpStorage.connect(profile, password).use(::exercise)
    }

    @Test fun ftpWithoutRestartOrMachineListings() {
        val port = InstrumentationRegistry.getArguments().getString("basicFtpPort")?.toInt()
        assumeTrue(port != null)
        val profile = RemoteProfile("localhost", "/", Protocol.FTP, port = port!!, guest = true)
        FtpStorage.connect(profile, charArrayOf()).use { server ->
            val listing = server.list(server.root)
            val text = listing.single { it.name == "Example.txt" }
            assertEquals("Ferro Commander", FileStore(listOf(server)).readText(text.at))
            val zip = listing.single { it.name == "Library.zip" }
            assertFalse(server.canSeek(zip.at))
            assertThrows(StorageError::class.java) { server.openReader(zip.at).close() }
            assertThrows(StorageError::class.java) { ArchiveStorage.mount(server, zip) }
        }
    }

    @Test fun sftp() = fixture { password ->
        val profile = RemoteProfile("localhost", "/srv/storage", Protocol.SFTP, port = 2222, username = "tester")
        val challenge = assertThrows(HostKeyRequired::class.java) {
            SftpStorage.connect(profile, charArrayOf()).close()
        }
        assertTrue(challenge.fingerprint.startsWith("SHA256:"))
        val mismatch = profile.copy(hostKey = challenge.fingerprint.reversed())
        val failure = assertThrows(StorageError::class.java) { SftpStorage.connect(mismatch, password).close() }
        assertEquals(ErrorCode.SFTP_HOST_KEY_MISMATCH, failure.code)
        SftpStorage.connect(profile.copy(hostKey = challenge.fingerprint), password).use {
            assertTrue(it.supportsReplace)
            exercise(it)
        }
    }

    @Test fun nfs() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("networkFixture") == "true")
        val profile = RemoteProfile("localhost", "/srv/storage", Protocol.NFS)
        // Android's unprivileged adb reverse cannot bind the standard rpcbind port.
        val mountPort = mountDaemonPort(profile, rpcbindPort = 1111)
        assertEquals(20048, mountPort)
        NfsStorage.connect(profile.copy(mountPort = mountPort)).use(::exercise)
    }

    private fun exercise(server: RemoteStorage) {
        val library = server.stat(server.root.child("Library.zip"))!!
        assertTrue(library.size >= 512L * 1024 * 1024)
        assertTrue(server.canSeek(library.at))
        val archive = ArchiveStorage.mount(server, library)
        val dir = File(app.cacheDir, UUID.randomUUID().toString())
        check(dir.mkdir())
        val local = LocalStorage("local", "Test", dir)
        val files = FileStore(listOf(server, local, archive))
        val tiny = archive.root.child("Samples").child("Tiny.txt")
        assertTrue(files.readText(tiny).contains("小檔案"))
        val folder = server.root.child("Test-" + UUID.randomUUID())
        server.mkdir(folder)
        try {
            assertThrows(StorageError::class.java) { server.list(folder.child("absent")) }
            val source = local.root.child("測試 1.bin")
            val bytes = ByteArray(256 * 1024 + 13) { (it * 31).toByte() }
            files.importFile(source, bytes.inputStream())
            var sent = 0L
            assertThrows(CancellationException::class.java) {
                files.transfer(listOf(source), folder, true) { _, count ->
                    sent += count
                    if (sent > 128 * 1024) throw CancellationException()
                }
            }
            assertTrue(server.list(folder).isEmpty())
            files.transfer(listOf(source), folder, true)
            assertNull(local.stat(source))
            val upload = folder.child(source.name)
            assertEquals(server.stat(upload), server.list(folder).single())
            assertThrows(StorageError::class.java) { server.create(upload).close() }
            server.openReader(upload).use {
                assertArrayEquals(bytes.copyOfRange(90001, 190001), it.bytesAt(90001, 100000))
                it.seek(5)
                assertEquals(bytes[5].toInt() and 255, it.read())
            }
            val uri = app.readUri(StreamFiles.issue(server, server.stat(upload)!!))
            try {
                app.contentResolver.openFileDescriptor(uri, "r")!!.use { descriptor ->
                    assertEquals(bytes.size.toLong(), descriptor.statSize)
                    val chunk = ByteArray(8192)
                    for (offset in listOf(190003, 41)) {
                        val n = Os.pread(descriptor.fileDescriptor, chunk, 0, chunk.size, offset.toLong())
                        assertEquals(chunk.size, n)
                        assertArrayEquals(bytes.copyOfRange(offset, offset + n), chunk)
                    }
                }
            } finally {
                StreamFiles.revoke(server)
            }
            assertThrows(java.io.FileNotFoundException::class.java) {
                app.contentResolver.openFileDescriptor(uri, "r")?.close()
            }
            files.rename(upload, "copy.bin")
            val renamed = folder.child("copy.bin")
            files.transfer(listOf(renamed), local.root, false)
            assertArrayEquals(bytes, File(dir, renamed.name).readBytes())
            files.transfer(listOf(tiny), folder, false)
            val text = folder.child(tiny.name)
            assertThrows(StorageError::class.java) { server.move(renamed, text) }
            if (server.supportsReplace) {
                files.saveText(text, files.readText(text), "更改")
                assertEquals("更改", files.readText(text))
            }
        } finally {
            dir.deleteRecursively()
            files.delete(listOf(folder))
        }
        assertNull(server.stat(folder))
    }
}
