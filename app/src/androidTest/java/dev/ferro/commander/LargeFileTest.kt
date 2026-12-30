package dev.ferro.commander

import android.content.Intent
import android.os.*
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import androidx.test.platform.app.InstrumentationRegistry
import dev.ferro.commander.core.*
import java.io.RandomAccessFile
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class LargeFileTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext

    private fun receive(source: Storage, item: Entry, interrupt: () -> Unit) {
        val ready = CountDownLatch(1)
        val done = CountDownLatch(1)
        var resume: Messenger? = null
        var status = 0
        var result = Bundle()
        val receiver = object : ResultReceiver(Handler(Looper.getMainLooper())) {
            override fun onReceiveResult(resultCode: Int, data: Bundle) {
                if (resultCode == 2) {
                    @Suppress("DEPRECATION")
                    resume = data.getParcelable("resume")
                    ready.countDown()
                    return
                }
                ready.countDown()
                result = data
                status = resultCode
                done.countDown()
            }
        }
        val uri = app.readUri(StreamFiles.issue(source, item))
        app.startActivity(Intent(Intent.ACTION_VIEW, uri).apply {
            setClassName(instrumentation.context.packageName, StreamReceiver::class.java.name)
            putExtra("reply", receiver)
            flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK
        })
        assertTrue("receiver did not open", ready.await(35, TimeUnit.SECONDS))
        assertNotNull(resume)
        interrupt()
        resume!!.send(Message.obtain())
        assertTrue("receiver did not return", done.await(35, TimeUnit.SECONDS))
        assertEquals(1, status)
        assertNotEquals(android.os.Process.myUid(), result.getInt("uid"))
        instrumentation.sendStatus(0, Bundle().apply {
            putString("stream", "Ferro PSS ${Debug.getPss()} KiB, receiver PSS ${result.getLong("pss")} KiB\n")
        })
    }

    @Test fun receiverReadsSparseFileAndRevocationInvalidatesOpenDescriptor() {
        val dir = java.nio.file.Files.createTempDirectory(app.cacheDir.toPath(), "stream").toFile()
        val disk = LocalStorage("disk", "disk", dir)
        try {
            val file = disk.root.child("events.log")
            RandomAccessFile(disk.resolve(file), "rw").use {
                it.seek((5L shl 30) - 11)
                it.writeBytes("END-OF-LOG\n")
            }
            val item = disk.stat(file)!!
            receive(disk, item) { StreamFiles.revoke(disk) }
            val uri = app.readUri(StreamFiles.issue(disk, item))
            app.contentResolver.openFileDescriptor(uri, "r")!!.use {
                assertEquals(1, Os.pread(it.fileDescriptor, ByteArray(1), 0, 1, 0))
                repeat(16) { StreamFiles.issue(disk, item) }
                StreamFiles.revoke(disk)
                val error = assertThrows(ErrnoException::class.java) {
                    Os.pread(it.fileDescriptor, ByteArray(1), 0, 1, item.size - 1)
                }
                assertEquals(OsConstants.EIO, error.errno)
            }
        } finally {
            StreamFiles.revoke(disk)
            dir.deleteRecursively()
        }
    }

    @Test fun remoteStoredLogThroughSystemProxyAndDisconnect() {
        val port = InstrumentationRegistry.getArguments().getString("largeZipPort")?.toInt()
        assumeTrue(port != null)
        val remote = SmbStorage.connect(RemoteProfile("localhost", "Public", port = port!!, guest = true), charArrayOf())
        val before = app.exportCache.used()
        try {
            val zip = remote.stat(remote.root.child("Big.zip"))!!
            assertEquals(20L shl 30, zip.size)
            val archive = ArchiveStorage.mount(remote, zip)
            val item = archive.stat(archive.root.child("events.log"))!!
            assertEquals(5L shl 30, item.size)
            archive.view(item) { reader ->
                val tail = reader.page(tailOffset(item.size, false), false)
                assertTrue(tail.lines.any { it.endsWith("END-OF-LOG") })
                assertEquals(tail.anchor, reader.page(tail.previous, false).next)
            }
            receive(archive, item) { remote.close() }
            assertEquals(before, app.exportCache.used())
        } finally {
            StreamFiles.revoke(remote)
            remote.close()
        }
    }
}
