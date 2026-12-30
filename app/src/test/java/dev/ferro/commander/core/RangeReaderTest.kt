package dev.ferro.commander.core

import java.io.RandomAccessFile
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RangeReaderTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun independentCursorsAndSparseFilesUseLongOffsets() {
        val volume = LocalStorage("test", "test", temp.root)
        val at = volume.root.child("sparse")
        val offset = 5L shl 30
        RandomAccessFile(volume.resolve(at), "rw").use {
            it.seek(offset)
            it.write(byteArrayOf(10, 11, 12, 13))
        }
        volume.openReader(at).use { reader ->
            reader.seek(offset + 2)
            assertEquals(12, reader.read())
            assertArrayEquals(byteArrayOf(10, 11), reader.bytesAt(offset, 2))
            assertEquals(13, reader.read())
            assertEquals(-1, reader.read())
            reader.seek(offset)
            assertEquals(4L, reader.skip(Long.MAX_VALUE))
            assertThrows(StorageError::class.java) { reader.window(Long.MAX_VALUE, 5) }
        }
    }

    @Test fun windowsOwnTheHandleAndHonorShortReads() {
        var closes = 0
        val parent = object : RangeReader(16) {
            override fun fetch(offset: Long, buffer: ByteArray, start: Int, length: Int): Int {
                buffer[start] = offset.toByte()
                return 1
            }
            override fun release() { closes++ }
        }
        val view = parent.window(4, 8).window(2, 3)
        assertArrayEquals(byteArrayOf(6, 7, 8), view.bytesAt(0, 3))
        assertEquals(0, view.readAt(3, byteArrayOf()))
        assertEquals(-1, view.readAt(3, ByteArray(1)))
        assertThrows(StorageError::class.java) { view.bytesAt(1, 3) }
        view.close()
        parent.close()
        assertEquals(1, closes)
        assertThrows(StorageError::class.java) { view.read() }
    }
}
