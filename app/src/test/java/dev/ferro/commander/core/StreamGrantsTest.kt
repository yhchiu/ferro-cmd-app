package dev.ferro.commander.core

import java.io.FileNotFoundException
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.Timeout

class StreamGrantsTest {
    @get:Rule val temp = TemporaryFolder()
    @get:Rule val limit: Timeout = Timeout.seconds(30)
    private var now = 1_000L
    private val grants = StreamGrants { now }
    private val disk by lazy { CountingStorage(LocalStorage("disk", "Disk", temp.newFolder())) }
    private val other by lazy { CountingStorage(LocalStorage("other", "Other", temp.newFolder())) }
    private val buffer = ByteArray(64)

    private fun file(storage: Storage = disk, name: String = "film.mkv"): Entry {
        val at = storage.root.child(name)
        if (storage.stat(at) == null) storage.create(at).use { it.write(ByteArray(1000) { i -> i.toByte() }) }
        return storage.stat(at)!!
    }

    /** Issued, and found by the address that the other program gets. */
    private fun grant(storage: Storage = disk, entry: Entry = file(storage)) =
        checkNotNull(find(grants.issue(storage, entry)))
    private fun find(issued: Entry) = grants.find(listOf(issued.at.source, issued.at.path))
    private fun refused(action: () -> Unit) {
        assertThrows(FileNotFoundException::class.java) { action() }
    }

    @Test fun addressesNameOnlyTheFile() {
        val issued = grants.issue(disk, file())
        assertEquals("film.mkv", issued.at.path)
        assertFalse(issued.at.source.contains("disk"))
        assertNotEquals(issued.at.source, grants.issue(disk, file()).at.source)
        val key = issued.at.source
        assertNotNull(grants.find(listOf(key, "film.mkv")))
        refused { grants.find(listOf(key)) }
        refused { grants.find(listOf(key, "other.mkv")) }
        refused { grants.find(listOf(key, "film.mkv", "x")) }
        refused { grants.find(listOf(key.dropLast(1) + "x", "film.mkv")) }
        assertNull("for other kinds of addresses", grants.find(listOf("exports", "film.mkv")))
        assertNull(grants.find(emptyList()))
        disk.mkdir(disk.root.child("folder"))
        assertThrows(IllegalArgumentException::class.java) {
            grants.issue(disk, disk.stat(disk.root.child("folder"))!!)
        }
    }

    @Test fun theOldestOf17GrantsEnds() {
        val issued = List(17) { grants.issue(disk, file()) }
        refused { find(issued[0]) }
        issued.drop(1).forEach { assertNotNull(find(it)) }
    }

    @Test fun whatIsPlayedStaysWhenThereAreTooManyGrants() {
        val issued = List(16) { grants.issue(disk, file()) }
        now++
        val stream = grants.open(find(issued[0])!!)
        grants.open(find(issued[1])!!).close()
        val another = grants.issue(disk, file())
        assertNotNull("is open", find(issued[0]))
        assertNotNull("was used last", find(issued[1]))
        ends(StreamGrants.End.Expired) { find(issued[2]) }
        assertNotNull(find(another))
        stream.close()
    }

    @Test fun grantsEnd30MinutesAfterTheirLastUse() {
        val half = TimeUnit.MINUTES.toMillis(30)
        val never = grants.issue(disk, file())
        val issued = grants.issue(disk, file())
        val stream = grants.open(find(issued)!!)
        now += half - 1
        assertNotNull(find(never))
        now++
        ends(StreamGrants.End.Expired) { find(never) }
        // A long film, which is open all the time.
        now += half * 10
        assertEquals(64, stream.read(100, buffer, 64))
        assertEquals(100.toByte(), buffer[0])
        assertNotNull(find(issued))
        stream.close()
        now += half - 1
        grants.open(find(issued)!!).close()
        now += half - 1
        assertNotNull(find(issued))
        now++
        ends(StreamGrants.End.Expired) { find(issued) }
        assertEquals(0, disk.leaks)
    }

    private fun ends(why: StreamGrants.End, action: () -> Unit) {
        assertEquals(why, assertThrows(StreamGrants.Refused::class.java) { action() }.end)
    }

    /** Then the app offers to download it. */
    @Test fun whatNobodyCouldUse() {
        val issued = grants.issue(disk, file())
        fun unused() = grants.unused(issued.at.source)
        assertEquals("not opened", true, unused())
        val first = grants.open(find(issued)!!)
        assertNull("still open", unused())
        now += 4_999
        first.close()
        assertEquals("closed after a moment", true, unused())
        now += 3_000
        grants.open(find(issued)!!).close()
        assertEquals("opened again", false, unused())
        now += StreamGrants.LIFETIME
        grants.expire()
        assertEquals("long ago", false, unused())

        val small = grants.issue(disk, file())
        grants.open(find(small)!!).use { it.read(0, ByteArray(1000), 1000) }
        assertEquals("some apps read all of it at once", false, grants.unused(small.at.source))
    }

    /** As long as the app has to keep running for it. */
    @Test fun whatIsInUse() {
        fun names() = grants.active().map { it.entry.name }
        val film = grant(entry = file(name = "film.mkv"))
        val never = grant(entry = file(name = "never.mkv"))
        assertEquals(listOf("film.mkv", "never.mkv"), names())
        now += StreamGrants.START - 1
        val first = grants.open(film)
        val second = grants.open(film)
        assertEquals("once, although it is open twice", listOf("film.mkv", "never.mkv"), names())
        now++
        assertEquals("nobody wanted the other one", listOf("film.mkv"), names())
        now += StreamGrants.LIFETIME * 2
        assertEquals(listOf("film.mkv"), names())
        first.close()
        now += StreamGrants.PAUSE
        assertEquals(listOf("film.mkv"), names())
        second.close()
        now += StreamGrants.PAUSE - 1
        assertEquals("players open a file again", listOf("film.mkv"), names())
        now++
        assertEquals(emptyList<String>(), names())
        assertNotNull(never)
    }

    @Test fun stoppingEndsEverything() {
        val waiting = grants.issue(other, file(other))
        val stream = grants.open(grant())
        assertEquals(2, grants.active().size)
        grants.revoke()
        assertEquals(emptyList<Any>(), grants.active())
        ends(StreamGrants.End.Stopped) { stream.read(0, buffer, 64) }
        ends(StreamGrants.End.Stopped) { find(waiting) }
        stream.close()
    }

    @Test fun sixteenProgramsMayReadAtOnce() {
        val open = List(16) { grants.open(grant()) }
        ends(StreamGrants.End.TooMany) { grants.open(grant()) }
        open.forEach { assertEquals(64, it.read(0, buffer, 64)) }
        assertEquals(16, disk.leaks)
        open[3].close()
        grants.open(grant()).close()
        open.forEach { it.close() }
        assertEquals(0, disk.leaks)
        repeat(200) { i ->
            grants.open(grant()).use { if (i % 2 == 0) it.read(0, buffer, 64) }
        }
        assertEquals(0, disk.leaks)
    }

    @Test fun disconnectingEndsOnlyWhatComesFromThere() {
        val zip = disk.root.child("films.zip")
        val packed = temp.newFile()
        sparseZip(packed, listOf(Triple("film.mkv", 1000, "END")))
        disk.create(zip).use { out -> packed.inputStream().use { it.copyTo(out) } }
        val archive = ArchiveStorage.mount(disk, disk.stat(zip)!!)

        val direct = grants.open(grant())
        val inArchive = grants.open(grant(archive, archive.stat(archive.root.child("film.mkv"))!!))
        val unused = grants.issue(disk, file())
        val elsewhere = grants.open(grant(other))
        val unusedElsewhere = grants.issue(other, file(other))
        for (stream in listOf(direct, inArchive, elsewhere)) assertEquals(64, stream.read(0, buffer, 64))
        val found = find(unused)!!
        grants.revoke(disk)
        ends(StreamGrants.End.Disconnected) { direct.read(0, buffer, 64) }
        ends(StreamGrants.End.Disconnected) { inArchive.read(0, buffer, 64) }
        ends(StreamGrants.End.Disconnected) { find(unused) }
        ends(StreamGrants.End.Disconnected) { grants.open(found) }
        assertEquals(64, elsewhere.read(0, buffer, 64))
        assertNotNull(find(unusedElsewhere))
        listOf(direct, inArchive, elsewhere).forEach { it.close() }
        assertEquals(0, disk.leaks + other.leaks)
    }

    /** The connection may go away while a program waits for data, which must then not arrive. */
    @Test fun disconnectingDuringARead() {
        val stream = grants.open(grant())
        disk.read = { reader, offset, data, start, length ->
            grants.revoke(disk)
            reader.readAt(offset, data, start, length)
        }
        refused { stream.read(0, buffer, 64) }
        stream.close()
        assertEquals(0, disk.leaks)
    }

    @Test fun severalThreads() {
        val pool = Executors.newFixedThreadPool(8)
        try {
            val results = List(8) { grant(other) }.map { grant ->
                pool.submit(Callable {
                    repeat(200) {
                        val data = ByteArray(8)
                        grants.open(grant).use { stream -> stream.read(it.toLong(), data, 8) }
                        check(data[0] == it.toByte())
                    }
                })
            }
            results.forEach { it.get(20, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
        val open = List(16) { grants.open(grant()) }
        open.forEach { it.close() }
    }
}
