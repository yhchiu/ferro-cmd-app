package dev.ferro.commander.core

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

class ReconnectingStorageTest {
    private val profile = RemoteProfile("server.example", "Files", guest = true)
    private fun lost() = ConnectionLost(ErrorCode.CONNECTION_LOST, "Samba")

    /** The server and everybody who has logged in to it. */
    private inner class Server : Login {
        @Volatile var modified = 1L
        @Volatile var size = 1000L
        @Volatile var here = true
        @Volatile var refusal: StorageError? = null
        val logins = AtomicInteger()
        val tried = mutableListOf<Long>()
        val open = mutableListOf<Connection>()
        val writes = AtomicInteger()
        var forgotten = false

        override fun connect(): RemoteStorage {
            synchronized(tried) { tried.add(System.nanoTime() / 1_000_000) }
            logins.incrementAndGet()
            check(!forgotten)
            refusal?.let { throw it }
            if (!here) throw lost()
            return Connection().also { synchronized(open) { open.add(it) } }
        }

        override fun close() { forgotten = true }

        fun cut() = synchronized(open) { open.forEach { it.cut() } }
        fun go() { here = false; cut() }

        inner class Connection : RemoteStorage {
            override val profile = this@ReconnectingStorageTest.profile
            @Volatile override var connected = true
            @Volatile var told: (() -> Unit)? = null
            @Volatile var silent = false
            var closes = 0
            val readers = AtomicInteger()
            override val supportsMove = true
            override fun canSeek(file: Location) = true
            override fun whenLost(action: () -> Unit) { told = action }
            fun cut() { connected = false; told?.invoke() }
            private fun use() { if (silent) { connected = false; throw lost() }; if (!connected) throw lost() }
            private val entry get() = Entry(root.child("film"), false, size, modified)
            override fun stat(path: Location): Entry? { use(); return if (path.root) Entry(root, true) else entry }
            override fun scan(folder: Location, checkpoint: () -> Unit, visit: (Entry) -> Unit) {
                use()
                visit(entry)
                use()
                visit(entry.copy(at = root.child("other")))
            }
            override fun openReader(file: Location): RangeReader {
                use()
                readers.incrementAndGet()
                return object : RangeReader(this@Server.size) {
                    override fun fetch(offset: Long, buffer: ByteArray, start: Int, length: Int): Int {
                        use()
                        buffer[start] = offset.toByte()
                        return 1
                    }
                    override fun release() { readers.decrementAndGet() }
                }.also { it.entry = entry }
            }
            override fun read(file: Location) = openReader(file)
            override fun create(file: Location): OutputStream { use(); return ByteArrayOutputStream() }
            override fun mkdir(folder: Location) {
                writes.incrementAndGet()
                use()
            }
            override fun delete(item: Location) = Unit
            override fun close() { connected = false; closes++ }
        }
    }

    @get:Rule val limit: Timeout = Timeout.seconds(30)
    private val server = Server()
    private fun connected(patience: Long = 2000, pauses: List<Long> = listOf(50, 100, 200, 400)) =
        ReconnectingStorage(server.connect(), server, patience, pauses)
    private val ReconnectingStorage.film get() = root.child("film")
    private fun millis(action: () -> Unit): Long {
        val start = System.nanoTime()
        action()
        return (System.nanoTime() - start) / 1_000_000
    }
    private fun waitFor(condition: () -> Boolean) { while (!condition()) Thread.sleep(2) }

    @Test fun readersAndPanesShareOneNewConnection() = connected().use { storage ->
        val readers = List(8) { storage.openReader(storage.film) }
        readers.forEach { assertEquals(7, it.bytesAt(7, 1)[0].toInt()) }
        val pool = Executors.newFixedThreadPool(10)
        try {
            repeat(3) { round ->
                server.cut()
                val reads = readers.map { reader -> pool.submit { assertEquals(99, reader.bytesAt(99, 1)[0].toInt()) } }
                val panes = List(2) { pool.submit { assertEquals(2, storage.list(storage.root).size) } }
                (reads + panes).forEach { it.get(10, TimeUnit.SECONDS) }
                assertEquals(round + 2, server.logins.get())
            }
        } finally {
            pool.shutdown()
        }
        readers.forEach { it.close() }
        waitFor { server.open.all { it.readers.get() == 0 } }
        waitFor { server.open.dropLast(1).all { it.closes == 1 } }
        assertEquals(0, server.open.last().closes)
    }

    /** Some protocols find out only when they are used. */
    @Test fun aConnectionThatOnlySeemsToWork() = connected().use { storage ->
        val reader = storage.openReader(storage.film)
        server.open.single().silent = true
        assertEquals(5, reader.bytesAt(5, 1)[0].toInt())
        assertEquals(2, server.logins.get())
        reader.close()
    }

    @Test fun triesAtOnceAndThenLessAndLessOften() = connected().use { storage ->
        val states = mutableListOf<ReconnectingStorage.State>()
        storage.listener = { synchronized(states) { states.add(storage.state) } }
        server.go()
        assertEquals(ReconnectingStorage.State.Lost, storage.state)
        Thread.sleep(30)
        assertEquals("nobody needs it", 1, server.logins.get())
        val start = System.nanoTime() / 1_000_000
        val pool = Executors.newSingleThreadExecutor()
        val read = pool.submit<Entry?> { storage.stat(storage.film) }
        pool.shutdown()
        waitFor { server.logins.get() == 5 }
        val times = server.tried.drop(1).map { it - start }
        for ((time, expected) in times.zip(listOf(0L, 50L, 150L, 350L))) assertTrue("$times", time in expected..expected + 60)
        server.here = true
        ReconnectingStorage.networkReturned()
        assertTrue(millis { assertEquals(1000L, read.get()!!.size) } < 150)
        assertEquals(ReconnectingStorage.State.Connected, storage.state)
        assertEquals(6, server.logins.get())
        assertEquals(listOf("Lost", "Connecting"), states.take(2).map { it.name })
        assertEquals("Connected", states.last().name)
    }

    /** A server that lets everybody in and then hangs up. */
    @Test fun aConnectionWithoutUseDoesNotCountAsSuccess() = connected(patience = 600).use { storage ->
        server.cut()
        storage.listener = { if (storage.state == ReconnectingStorage.State.Connected) server.open.last().silent = true }
        assertThrows(ConnectionLost::class.java) { storage.stat(storage.film) }
        assertTrue("${server.logins} logins", server.logins.get() in 4..6)
    }

    @Test fun givesUpInTimeAndStartsAgainForTheNextRead() = connected(patience = 300).use { storage ->
        val reader = storage.openReader(storage.film)
        server.go()
        val time = millis { assertEquals(ErrorCode.CONNECTION_LOST, assertThrows(ConnectionLost::class.java) { reader.bytesAt(1, 1) }.code) }
        assertTrue("$time ms", time in 290..500)
        assertTrue("may still come back", storage.connected)
        server.here = true
        assertEquals(1, reader.bytesAt(1, 1)[0].toInt())
    }

    @Test fun aWrongPasswordIsTriedOnlyOnce() = connected().use { storage ->
        val reader = storage.openReader(storage.film)
        for (code in listOf(ErrorCode.SMB_LOGON_FAILURE)) {
            server.refusal = StorageError(code)
            server.cut()
            repeat(3) { assertEquals(code, assertThrows(StorageError::class.java) { reader.bytesAt(1, 1) }.code) }
            assertEquals(code, assertThrows(StorageError::class.java) { storage.list(storage.root) }.code)
            ReconnectingStorage.networkReturned()
            assertThrows(StorageError::class.java) { storage.stat(storage.film) }
        }
        assertEquals(2, server.logins.get())
        assertFalse(storage.connected)
    }

    @Test fun anotherFileIsNotReadOn() = connected().use { storage ->
        val reader = storage.openReader(storage.film)
        val checked = storage.openChecked(storage.stat(storage.film)!!) {}
        reader.bytesAt(1, 1)
        server.modified = 2
        assertEquals("the handle is still the old one", 2, reader.bytesAt(2, 1)[0].toInt())
        server.cut()
        for (open in listOf(reader, checked)) {
            assertEquals(ErrorCode.FILE_CHANGED_REFRESH, assertThrows(StorageError::class.java) { open.bytesAt(1, 1) }.code)
        }
        server.modified = 1
        assertEquals(1, reader.bytesAt(1, 1)[0].toInt())
    }

    /** Nobody knows how far it got. */
    @Test fun nothingIsWrittenTwice() = connected().use { storage ->
        server.open.single().silent = true
        assertThrows(ConnectionLost::class.java) { storage.mkdir(storage.root.child("new")) }
        assertEquals(1, server.writes.get())
        // But the next one gets a new connection, before it starts.
        storage.mkdir(storage.root.child("new"))
        assertEquals(2, server.writes.get())
        assertEquals(2, server.logins.get())
    }

    @Test fun aListingStartsAgainOnlyIfNobodyHasSeenAnything() = connected().use { storage ->
        server.open.single().silent = true
        assertEquals(2, storage.list(storage.root).size)
        var seen = 0
        assertThrows(ConnectionLost::class.java) {
            storage.scan(storage.root) { seen++; server.open.last().silent = true }
        }
        assertEquals(1, seen)
    }

    @Test fun waitingEndsWhenItIsCancelledOrClosedOrDisconnected() {
        val storage = connected(patience = 20_000)
        val film = storage.stat(storage.film)!!
        val copied = AtomicInteger()
        val copy = storage.openInput(film) { if (copied.get() == 1) throw CancellationException() }
        val player = storage.openReader(storage.film)
        val pane = storage.openReader(storage.film)
        server.go()
        val pool = Executors.newFixedThreadPool(3)
        try {
            val results = listOf(copy, player, pane).map { input -> pool.submit<Throwable?> { runCatching { input.read() }.exceptionOrNull() } }
            Thread.sleep(50)
            assertTrue(results.none { it.isDone })
            val time = millis {
                copied.set(1)
                assertTrue(results[0].get() is CancellationException)
                player.close()
                assertEquals(ErrorCode.READER_CLOSED, (results[1].get() as StorageError).code)
                storage.close()
                assertTrue(results[2].get() is StorageError)
            }
            assertTrue("$time ms", time < 600)
        } finally {
            pool.shutdown()
        }
        assertTrue(server.forgotten)
        val logins = server.logins.get()
        server.here = true
        ReconnectingStorage.networkReturned()
        assertThrows(StorageError::class.java) { storage.stat(storage.film) }
        assertThrows(StorageError::class.java) { storage.mkdir(storage.root.child("new")) }
        assertEquals(logins, server.logins.get())
        assertFalse(storage.connected)
    }

    /** Disconnected while a login is on its way. Its connection must not stay. */
    @Test fun aLoginThatComesTooLateIsClosed() {
        val arrived = java.util.concurrent.CountDownLatch(1)
        val slow = object : Login {
            override fun connect(): RemoteStorage { arrived.await(); return server.connect() }
            override fun close() = Unit
        }
        val storage = ReconnectingStorage(server.connect(), slow, 5000, listOf(50))
        server.cut()
        val pool = Executors.newSingleThreadExecutor()
        val read = pool.submit<Throwable?> { runCatching { storage.stat(storage.film) }.exceptionOrNull() }
        pool.shutdown()
        waitFor { storage.state == ReconnectingStorage.State.Connecting }
        storage.close()
        assertTrue(read.get() is StorageError)
        arrived.countDown()
        waitFor { server.open.size == 2 && server.open.last().closes == 1 }
    }
}
