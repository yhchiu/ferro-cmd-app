package dev.ferro.commander.core

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArchiveStorageTest {
    @get:Rule val temp = TemporaryFolder()
    private val disk by lazy { LocalStorage("test", "Disk", temp.root) }
    private val file by lazy { disk.root.child("demo.zip") }

    private fun zip(vararg entries: Pair<String, ByteArray>, stored: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { stream ->
            stream.setComment("中文註解")
            for ((name, bytes) in entries) {
                val entry = ZipEntry(name)
                if (stored) {
                    entry.method = ZipEntry.STORED
                    entry.size = bytes.size.toLong()
                    entry.crc = CRC32().apply { update(bytes) }.value
                }
                stream.putNextEntry(entry)
                stream.write(bytes)
                stream.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun mount(data: ByteArray): ArchiveStorage {
        disk.resolve(file).writeBytes(data)
        return ArchiveStorage.mount(disk, disk.stat(file)!!)
    }

    @Test fun syntheticRootDoesNotReduceExtractionLimits() {
        val entries = Array(MAX_ENTRIES) { ("d$it".padEnd(103, 'x') + "/") to byteArrayOf() }
        val archive = mount(zip(*entries))
        val files = FileStore(listOf(disk, archive))
        files.extract(archive, disk.root.child("all")) { _, _ -> }
        assertEquals(MAX_ENTRIES, temp.root.resolve("all").list()!!.size)
        val path = List(MAX_DEPTH) { "x" }.joinToString("/")
        val deep = mount(zip(path to byteArrayOf(42)))
        files.extract(deep, disk.root.child("out")) { _, _ -> }
        assertTrue(temp.root.resolve("out/$path").exists())
        assertThrows(StorageError::class.java) { mount(zip("$path/x" to byteArrayOf())) }
        assertThrows(StorageError::class.java) { mount(zip(*entries, "oneMore/" to byteArrayOf())) }
    }

    @Test fun implicitFoldersSearchAndSelectiveCopy() {
        val archive = mount(zip("資料/b.txt" to "text".toByteArray(), "empty/" to byteArrayOf(),
            "資料/a.txt" to "other".toByteArray()))
        val files = FileStore(listOf(disk, archive))
        val dir = archive.root.child("資料")
        assertEquals(2, archive.list(archive.root).size)
        assertEquals(listOf("a.txt", "b.txt"), files.list(dir, Listing()).map { it.name })
        val answer = files.list(archive.root, Listing(query = "text", contents = true)).single()
        assertEquals("b.txt", answer.name)
        assertFalse(archive.canSeek(answer.at))
        assertThrows(StorageError::class.java) { files.transfer(listOf(answer.at), disk.root, true) }
        assertThrows(StorageError::class.java) { files.create(dir.child("new"), false) }
        files.transfer(listOf(answer.at, archive.root.child("empty")), disk.root, false)
        assertEquals("text", files.readText(disk.root.child("b.txt")))
        assertNull(disk.stat(disk.root.child("a.txt")))
        assertTrue(disk.stat(disk.root.child("empty"))!!.directory)
        disk.resolve(file).appendText("changed")
        assertThrows(StorageError::class.java) { archive.read(answer.at) }
    }

    @Test fun cancelShortIndexReadsAndCloseEachVerificationHandleExactlyOnce() {
        val data = zip("one" to ByteArray(8), "two" to ByteArray(44), stored = true)
        disk.resolve(file).writeBytes(data)
        var opened = 0
        var closed = 0
        var indexReads = 0
        val indexStart = 2 * (30 + 3) + 8 + 44 // Two Stored records with three-byte names.
        val counted = object : Storage by disk {
            override fun openReader(file: Location): RangeReader {
                opened++
                return object : RangeReader(data.size.toLong()) {
                    override fun fetch(offset: Long, buffer: ByteArray, start: Int, length: Int): Int {
                        // Local records precede the directory. Return the footer and comment in full.
                        val pos = offset.toInt()
                        val n = if (pos in indexStart until data.size - 22) {
                            indexReads++
                            minOf(length, 3)
                        } else length
                        data.copyInto(buffer, start, pos, pos + n)
                        return n
                    }
                    override fun release() { closed++ }
                }
            }
        }
        val item = counted.stat(file)!!
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            ArchiveStorage.mount(counted, item) {
                if (indexReads >= 2) throw java.util.concurrent.CancellationException()
            }
        }
        assertEquals(2, indexReads)
        assertEquals(1, closed)
        val archive = ArchiveStorage.mount(counted, item)
        archive.verify { _, _ -> }
        assertEquals(3, closed)
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            archive.verify { _, n -> if (n > 0) throw java.util.concurrent.CancellationException() }
        }
        assertEquals(4, closed)
        data[30 + "one".length] = 1
        assertThrows(StorageError::class.java) { archive.verify { _, _ -> } }
        assertEquals(5, opened)
        assertEquals(opened, closed)
    }

    @Test fun nestedPageAndVerifyCanCancelBeforeOpeningTheBaseReader() {
        val inner = zip("log" to byteArrayOf(42), stored = true)
        disk.resolve(file).writeBytes(zip("inner.zip" to inner, stored = true))
        var opened = 0
        val counted = object : Storage by disk {
            override fun openReader(file: Location): RangeReader {
                opened++
                return disk.openReader(file)
            }
        }
        val outer = ArchiveStorage.mount(counted, counted.stat(file)!!)
        val nested = ArchiveStorage.mount(outer, outer.list(outer.root).single())
        val item = nested.list(nested.root).single()
        var visits = 0
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            nested.view(item, { if (++visits == 3) throw java.util.concurrent.CancellationException() }) { fail() }
        }
        assertEquals(2, opened)
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            nested.verify { _, _ -> throw java.util.concurrent.CancellationException() }
        }
        assertEquals(2, opened)
        nested.verify { _, _ -> }
        assertEquals(3, opened)
    }

    @Test fun storedMembersSupportNestedWindowsUpToDepthLimit() {
        var data = zip("data" to byteArrayOf(1, 2, 3), stored = true)
        repeat(3) { data = zip("next.zip" to data, stored = true) }
        var current = mount(data)
        repeat(2) { current = ArchiveStorage.mount(current, current.list(current.root).single()) }
        assertEquals(3, current.depth)
        assertTrue(current.dependsOn(disk.id))
        assertThrows(StorageError::class.java) { ArchiveStorage.mount(current, current.list(current.root).single()) }
    }

    @Test fun rejectsUnsafePathsCollisionsAndExcessiveExpansion() {
        val data = byteArrayOf(1)
        for (name in listOf("/root", "../file", "C:/file", "dir//file", "a/./b", "x/".repeat(65) + "file")) {
            assertThrows(StorageError::class.java) { mount(zip(name to data)) }
        }
        assertThrows(StorageError::class.java) { mount(zip("file/child" to data, "file" to data)) }
        assertThrows(StorageError::class.java) { mount(zip("file" to data, "file/child" to data)) }
        val archive = mount(zip("large" to ByteArray(6 * 1024 * 1024)))
        assertThrows(StorageError::class.java) { archive.read(archive.root.child("large")) }
    }

    @Test fun verifyReadsEveryRecordChecksCrcAndCancelsWithoutExtracting() {
        val archive = mount(zip("folder/" to byteArrayOf(), "folder/empty" to byteArrayOf(),
            "a" to ByteArray(160000), "b" to byteArrayOf(7)))
        var bytes = 0L
        val names = mutableSetOf<String>()
        archive.verify { at, count -> bytes += count; names.add(at.name) }
        assertEquals(setOf(file.name, "folder", "empty", "a", "b"), names)
        assertEquals(160001L, bytes)
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            archive.verify { _, n -> if (n > 0) throw java.util.concurrent.CancellationException() }
        }
        for (stored in listOf(true, false)) {
            val data = zip("item" to byteArrayOf(5), stored = stored)
            val index = (0..data.size - 4).first { data[it] == 80.toByte() && data[it + 1] == 75.toByte() &&
                data[it + 2] == 1.toByte() && data[it + 3] == 2.toByte() }
            data[index + 16] = (data[index + 16].toInt() xor 1).toByte()
            val damaged = mount(data)
            val error = assertThrows(StorageError::class.java) { damaged.verify { _, _ -> } }
            assertEquals(ErrorCode.ZIP_CRC_MISMATCH, error.code)
        }
        assertEquals(listOf(file), disk.list(disk.root).map { it.at })
    }

    @Test fun storedCrcAndTruncationErrorsRollBackCopies() {
        val data = zip("item" to byteArrayOf(1, 2, 3), stored = true)
        data[34] = 9
        val archive = mount(data)
        val files = FileStore(listOf(archive, disk))
        assertThrows(StorageError::class.java) {
            files.transfer(listOf(archive.root.child("item")), disk.root, false)
        }
        assertNull(disk.stat(disk.root.child("item")))
        assertThrows(StorageError::class.java) { mount(data.copyOf(data.size - 1)) }
    }
}
