package dev.ferro.commander.core

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

class ReadAheadTest {
    private companion object {
        const val KIB = 1024
        const val MIB = 1024L * 1024
        const val READ = 128 * KIB
    }

    /** The content tells the place. No two places of less than 2^40 look the same. */
    private class Source(
        size: Long, private val millis: Long = 0, private val most: Int = Int.MAX_VALUE, private val broken: (Long) -> Boolean = { false },
    ) : RangeReader(size) {
        val bytes = AtomicLong()
        val asked = ConcurrentLinkedQueue<Long>()
        val closes = AtomicInteger()
        val now = AtomicInteger()
        val atOnce = AtomicInteger()
        @Volatile var gate: CountDownLatch? = null

        override fun fetch(offset: Long, buffer: ByteArray, start: Int, length: Int): Int {
            assertEquals("used after it was closed", 0, closes.get())
            asked.add(offset)
            atOnce.accumulateAndGet(now.incrementAndGet(), ::maxOf)
            try {
                gate?.await()
                if (millis > 0) Thread.sleep(millis)
                if (broken(offset)) throw StorageError(ErrorCode.SMB_CONNECT_FAILED)
                val count = minOf(length, most)
                for (i in 0 until count) buffer[start + i] = at(offset + i)
                bytes.addAndGet(count.toLong())
                return count
            } finally {
                now.decrementAndGet()
            }
        }

        override fun release() { closes.incrementAndGet() }
    }

    @get:Rule val limit: Timeout = Timeout.seconds(30)
    private val budget = ReadAhead.Budget(blocks = 96, threads = 24)

    private fun RangeReader.check(offset: Long, length: Int = READ) {
        val data = bytesAt(offset, length)
        for (i in data.indices) if (data[i] != at(offset + i)) fail("wrong byte at ${offset + i}")
    }

    private fun RangeReader.play(from: Long, length: Long) {
        for (offset in from until from + length step READ.toLong()) check(offset, minOf(READ.toLong(), from + length - offset).toInt())
    }

    /** What is on its way when a reader is closed comes to an end first. */
    private fun Source.ended() {
        while (closes.get() == 0) Thread.sleep(1)
        Thread.sleep(20)
        assertEquals(1, closes.get())
    }

    private fun ReadAhead.Budget.isFree(blocks: Int, threads: Int) {
        assertEquals(blocks, this.blocks.availablePermits())
        assertEquals(threads, this.threads.availablePermits())
    }

    private fun Source.settle() {
        var before = -1L
        while (now.get() > 0 || before != bytes.get()) { before = bytes.get(); Thread.sleep(20) }
    }

    @Test fun readingOnWaitsOnlyOnceForManyBlocks() {
        val source = Source(64 * MIB, millis = 50)
        ReadAhead(source, 4, budget).use { reader ->
            val start = System.nanoTime()
            reader.play(0, 16 * MIB)
            val millis = (System.nanoTime() - start) / 1_000_000
            // One after the other takes 6.4 s. Four blocks at once take 0.8 s, and some more until it is up to speed.
            assertTrue("$millis ms", millis < 2000)
            assertTrue("${source.atOnce}", source.atOnce.get() in 4..5)
        }
    }

    @Test fun nothingButWhatIsAskedForAfterAJump() {
        val source = Source(5L shl 30)
        ReadAhead(source, 8, budget).use { reader ->
            for (offset in listOf(0, (5L shl 30) - READ, 3L shl 30, 7L)) reader.check(offset)
            source.settle()
            assertEquals(4L * READ, source.bytes.get())
            assertEquals(4, source.asked.size)
        }
    }

    /** Otherwise somebody who looks for a scene would wait for all that is no longer wanted. */
    @Test fun aJumpEndsWhatHasNotBegun() {
        val source = Source(5L shl 30, millis = 50)
        ReadAhead(source, 4, ReadAhead.Budget(blocks = 96, threads = 1)).use { reader ->
            reader.play(0, 3 * MIB)
            reader.check(4L shl 30)
            source.settle()
            val last = source.asked.filter { it < 4L shl 30 }.max()
            assertTrue("${(last - 3 * MIB) / ReadAhead.BLOCK} blocks", last <= 3 * MIB + ReadAhead.BLOCK)
        }
    }

    /** Neither by many jumps nor by a lot of short reads. */
    @Test fun neverReadsMoreAheadThanWasRead() {
        val random = Random(1)
        for (length in listOf(READ, 4 * KIB, 512)) {
            val source = Source(5L shl 30)
            ReadAhead(source, 8, budget).use { reader ->
                var asked = 0L
                repeat(100) {
                    val from = random.nextLong(4L shl 30)
                    repeat(random.nextInt(1, 6)) { reader.check(from + it * length, length); asked += length }
                }
                source.settle()
                assertTrue("$length: $asked asked, ${source.bytes} read", source.bytes.get() <= 2 * asked)
            }
            source.ended()
        }
        budget.isFree(96, 24)
    }

    @Test fun twoPlacesInTurnAreReadOnce() {
        val source = Source(5L shl 30, millis = 20)
        ReadAhead(source, 4, budget).use { reader ->
            val start = System.nanoTime()
            repeat(64) {
                reader.check(it * READ.toLong())
                reader.check((1L shl 30) + it * READ)
            }
            val millis = (System.nanoTime() - start) / 1_000_000
            assertTrue("$millis ms", millis < 1300) // One after the other takes 2.6 s.
            source.settle()
            assertEquals("no place twice", source.asked.size, source.asked.toSet().size)
            assertTrue("${source.bytes}", source.bytes.get() <= 16 * MIB + 2 * 4 * ReadAhead.BLOCK + 2 * READ)
        }
    }

    @Test fun aLookAtTheIndexDoesNotDisturbWhoReadsOn() {
        val source = Source(5L shl 30)
        ReadAhead(source, 4, budget).use { reader ->
            repeat(40) {
                reader.check(it * READ.toLong())
                if (it % 10 == 9) reader.check(4L shl 30, 4 * KIB)
            }
            source.settle()
            val film = source.asked.filter { it < 4L shl 30 }
            assertEquals("no place twice", film.size, film.toSet().size)
        }
    }

    @Test fun allContentsInAnyOrderAndWithShortAnswers() {
        val random = Random(2)
        val size = 9 * MIB + 77
        val source = Source(size, most = 50_000)
        ReadAhead(source, 8, budget).use { reader ->
            var at = 0L
            repeat(3000) {
                val length = random.nextInt(1, 200_000)
                when (random.nextInt(20)) {
                    0 -> at = random.nextLong(size)
                    1 -> at = (at - random.nextLong(300_000)).coerceAtLeast(0)
                    2 -> at = (at + random.nextLong(300_000)).coerceAtMost(size)
                }
                val data = ByteArray(length)
                val count = reader.readAt(at, data)
                if (at >= size) assertEquals(-1, count) else {
                    for (i in 0 until count) if (data[i] != at(at + i)) fail("wrong byte at ${at + i}")
                    at += count
                }
            }
        }
        source.ended()
        budget.isFree(96, 24)
    }

    @Test fun asAStreamFromFrontToBack() {
        val source = Source(3 * MIB + 5)
        val read = ReadAhead(source, 8, budget).use { it.readBytes() }
        assertEquals(3 * MIB + 5, read.size.toLong())
        assertTrue(read.indices.all { read[it] == at(it.toLong()) })
        assertEquals("no byte twice", 3 * MIB + 5, source.bytes.get())
    }

    /** What goes wrong ahead is no error before somebody gets there, and not if it works then. */
    @Test fun anErrorAheadIsTriedAgain() {
        val tried = ConcurrentHashMap.newKeySet<Long>()
        val source = Source(8 * MIB, broken = { it >= MIB && tried.add(it) })
        ReadAhead(source, 4, budget).use { it.play(0, 8 * MIB) }
        assertTrue("${tried.size} errors", tried.size > 20)

        val lasting = Source(8 * MIB, broken = { it >= 2 * MIB })
        ReadAhead(lasting, 4, budget).use { reader ->
            reader.play(0, 2 * MIB)
            val error = assertThrows(StorageError::class.java) { reader.check(2 * MIB) }
            assertEquals(ErrorCode.SMB_CONNECT_FAILED, error.code)
            reader.check(0)
        }
        lasting.ended()
        source.ended()
        budget.isFree(96, 24)
    }

    /** Old orders that wait for their turn are cancelled, and those on their way hold up nobody. */
    @Test fun aJumpDoesNotWaitForWhatWasOrderedBefore() {
        val source = Source(64 * MIB)
        ReadAhead(source, 2, budget).use { reader ->
            reader.play(0, 2 * MIB)
            source.settle()
            val gate = CountDownLatch(1)
            source.gate = gate
            val pool = Executors.newFixedThreadPool(1)
            try {
                // Takes up both threads.
                pool.submit { reader.check(2 * MIB, 512 * KIB) }
                while (source.now.get() < 2) Thread.sleep(1)
                source.gate = null
                reader.check(32 * MIB)
                reader.check(32 * MIB + READ)
                assertTrue("still on their way", source.now.get() >= 1)
            } finally {
                gate.countDown()
                pool.shutdown()
                assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS))
            }
        }
    }

    @Test fun closingStopsReadingAndReturnsTheMemory() {
        val source = Source(64 * MIB)
        val reader = ReadAhead(source, 4, budget)
        reader.play(0, 2 * MIB)
        source.settle()
        val gate = CountDownLatch(1)
        source.gate = gate
        val error = Executors.newSingleThreadExecutor().run {
            submit<Throwable?> { runCatching { reader.play(2 * MIB, 4 * MIB) }.exceptionOrNull() }.also { shutdown() }
        }
        while (source.now.get() == 0) Thread.sleep(1)
        val start = System.nanoTime()
        reader.close()
        assertTrue("waits for nobody", System.nanoTime() - start < 1_000_000_000)
        assertEquals("still in use", 0, source.closes.get())
        gate.countDown()
        assertEquals(ErrorCode.READER_CLOSED, (error.get() as StorageError).code)
        source.ended()
        budget.isFree(96, 24)
        assertThrows(StorageError::class.java) { reader.read() }
    }

    /** More programs than there is memory for. They read one after the other then. */
    @Test fun sixteenFilesShareTheMemory() {
        val sources = List(16) { Source(5L shl 30, millis = 1) }
        val few = ReadAhead.Budget(blocks = 20, threads = 6)
        val readers = sources.map { ReadAhead(it, 8, few) }
        val pool = Executors.newFixedThreadPool(16)
        try {
            readers.map { reader -> pool.submit { reader.play(3L shl 30, 4 * MIB); reader.play(0, 4 * MIB) } }
                .forEach { it.get(25, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
            readers.forEach { it.close() }
        }
        sources.forEach { it.ended() }
        few.isFree(20, 6)
    }
}

private fun at(offset: Long): Byte = ((offset * -0x61c8864680b583ebL) ushr 56).toByte()
