package dev.ferro.commander.core

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

/** Servers that allow less than the one for the other tests. */
class NfsLinesTest {
    private companion object { const val SIZE = 3L * 1024 * 1024 + 5 }

    private enum class More { Served, Refused, Silent }

    /** Just what a reader needs. It has one file called "film". */
    private class Server(
        val most: Int, val lines: Int = Int.MAX_VALUE, val more: More = More.Served, val info: Boolean = true, val millis: Long = 0,
    ) : AutoCloseable {
        private val listener = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        val sockets = CopyOnWriteArrayList<Socket>()
        val asked = ConcurrentLinkedQueue<Int>()
        val seen = AtomicInteger()
        val profile = listener.localPort.let {
            RemoteProfile(listener.inetAddress.hostAddress!!, "/film", Protocol.NFS, port = it, mountPort = it)
        }

        init {
            thread(isDaemon = true) {
                while (true) {
                    val socket = try { listener.accept() } catch (_: IOException) { break }
                    seen.incrementAndGet()
                    val extra = sockets.size >= lines
                    if (extra && more == More.Refused) { socket.close(); continue }
                    sockets += socket
                    if (!extra) thread(isDaemon = true) {
                        try { serve(socket) } catch (_: IOException) {} finally { socket.close(); sockets -= socket }
                    }
                }
            }
        }

        private fun serve(socket: Socket) {
            val input = DataInputStream(socket.getInputStream())
            val output = DataOutputStream(socket.getOutputStream())
            while (true) {
                val call = XdrInput(input.rpcRecord())
                val xid = call.readInt()
                call.skipExact(8)
                val program = call.readInt()
                call.readInt()
                val procedure = call.readInt()
                repeat(2) { call.readInt(); call.opaque(400) }
                val known = program != 100003 || procedure != 19 || info
                val reply = XdrOutput().apply {
                    for (value in listOf(xid, 1, 0, 0, 0, if (known) 0 else 3)) writeInt(value)
                    if (known) {
                        writeInt(0) // OK
                        if (program == MOUNT_PROGRAM) { opaque(ByteArray(8)); writeInt(1); writeInt(1) }
                        else answer(procedure, call)
                    }
                }.data()
                output.writeInt(reply.size or Int.MIN_VALUE)
                output.write(reply)
            }
        }

        private fun XdrOutput.attributes(type: Int) {
            for (value in listOf(type, 420, 1, 0, 0)) writeInt(value)
            writeLong(SIZE)
            write(ByteArray(56))
        }

        private fun XdrOutput.answer(procedure: Int, call: XdrInput) {
            val handle = call.opaque(64)
            when (procedure) {
                1 -> attributes(if (handle.size == 8) 2 else 1)
                3 -> { opaque(ByteArray(12)); writeInt(1); attributes(1) }
                6 -> {
                    val offset = call.readLong()
                    val wanted = call.readInt().also(asked::add)
                    if (millis > 0) Thread.sleep(millis)
                    val count = minOf(wanted, most, (SIZE - offset).toInt())
                    writeInt(0)
                    writeInt(count)
                    writeInt(0)
                    opaque(ByteArray(count) { at(offset + it) })
                }
                19 -> { writeInt(1); attributes(2); repeat(7) { writeInt(most) } }
                else -> error("procedure $procedure")
            }
        }

        override fun close() {
            listener.close()
            sockets.forEach { it.close() }
        }
    }

    @get:Rule val limit: Timeout = Timeout.seconds(40)

    private fun NfsStorage.check() = openReader(root.child("film")).use { reader ->
        val data = reader.readBytes()
        assertEquals(SIZE, data.size.toLong())
        assertTrue(data.indices.all { data[it] == at(it.toLong()) })
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        repeat(200) { if (condition()) return else Thread.sleep(10) }
        fail(what)
    }

    @Test fun asksForAsMuchAsTheServerAllows() {
        for ((most, expected) in listOf(4096 to 32768, 32768 to 32768, 65536 to 65536, 1 shl 20 to 262144, -1 to 262144)) {
            Server(if (most < 0) 1 shl 20 else most).use { server ->
                NfsStorage.connect(server.profile).use { it.check() }
                assertEquals(expected, server.asked.max())
            }
        }
        Server(32768, info = false).use { server ->
            NfsStorage.connect(server.profile).use { storage ->
                storage.check()
                assertTrue(storage.connected)
                assertEquals(SIZE, storage.stat(storage.root.child("film"))!!.size)
            }
            assertEquals(32768, server.asked.max())
        }
    }

    @Test fun streamsHaveTheirOwnConnectionsUntilTheLastOneIsClosed() = Server(1 shl 20, millis = 2).use { server ->
        NfsStorage.connect(server.profile).use { storage ->
            waitFor("only one connection is left") { server.sockets.size == 1 }
            val pool = Executors.newFixedThreadPool(6)
            try {
                val open = storage.openReader(storage.root.child("film"))
                List(6) { pool.submit { repeat(3) { storage.check() } } }.forEach { it.get(30, TimeUnit.SECONDS) }
                assertTrue("${server.sockets.size}", server.sockets.size in 2..5)
                open.close()
                waitFor("streams release their connections") { server.sockets.size == 1 }
            } finally {
                pool.shutdownNow()
            }
            storage.check()
        }
        waitFor("nothing is left") { server.sockets.isEmpty() }
    }

    /** They share the connection for everything else then, as before version 1.6. */
    @Test fun aServerWithOnlyOneConnection() {
        for (more in listOf(More.Refused, More.Silent)) Server(1 shl 20, lines = 1, more = more).use { server ->
            val rpc = NfsRpc(server.profile, server.profile.port)
            waitFor("connected") { server.sockets.size == 1 }
            val lines = NfsLines(server.profile, ByteArray(8), rpc)
            lines.enter()
            val before = System.nanoTime()
            repeat(3) { lines.use { line, _ -> assertSame(rpc, line) } }
            val millis = (System.nanoTime() - before) / 1_000_000
            assertTrue("$more: $millis ms", millis < if (more == More.Silent) 7000 else 1000)
            assertEquals("asks only once", 2, server.seen.get())
            lines.leave()
            rpc.close()
        }
    }

    @Test fun connectionsThatTheServerEndedAreReplaced() = Server(1 shl 20).use { server ->
        NfsStorage.connect(server.profile).use { storage ->
            storage.openReader(storage.root.child("film")).use { reader ->
                reader.bytesAt(0, 1000)
                val first = server.sockets.toList()
                waitFor("a second connection") { server.sockets.size == 2 }
                server.sockets.toList().last().close()
                assertEquals(at(2_000_000), reader.bytesAt(2_000_000, 10)[0])
                assertTrue(storage.connected)
                assertNotEquals(first, server.sockets.toList())
            }
        }
    }

    @Test fun nothingIsReadAfterTheStorageWasClosed() = Server(1 shl 20).use { server ->
        val storage = NfsStorage.connect(server.profile)
        val reader = storage.openReader(storage.root.child("film"))
        reader.bytesAt(0, 10)
        storage.close()
        assertThrows(StorageError::class.java) { reader.bytesAt(1_000_000, 10) }
        reader.close()
        waitFor("nothing is left") { server.sockets.isEmpty() }
    }
}

private fun at(offset: Long): Byte = ((offset * -0x61c8864680b583ebL) ushr 56).toByte()
