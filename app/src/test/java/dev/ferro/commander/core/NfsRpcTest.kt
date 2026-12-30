package dev.ferro.commander.core

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.EOFException
import org.junit.Assert.*
import org.junit.Test

class NfsRpcTest {
    @Test fun xdrHandlesPaddingAndUtf8() {
        val bytes = XdrOutput().apply {
            for (i in 0..5) opaque(ByteArray(i))
            string("測試 filename")
            writeLong(1L shl 42)
        }.data()
        val input = XdrInput(bytes)
        for (i in 0..5) assertEquals(i, input.opaque(5).size)
        assertEquals("測試 filename", input.name())
        assertEquals(1L shl 42, input.readLong())
        assertEquals(0, input.available())
    }

    @Test fun badLengthFlagsAndMissingPaddingFailClosed() {
        assertThrows(StorageError::class.java) { XdrInput(byteArrayOf(0, 0, 0, 2)).flag() }
        assertThrows(StorageError::class.java) { XdrInput(byteArrayOf(127, 0, 0, 0)).opaque(64) }
        assertThrows(EOFException::class.java) { XdrInput(byteArrayOf(0, 0, 0, 1, 0)).opaque(64) }
    }

    @Test fun fragmentedTcpRecordsAreReassembledWithinBounds() {
        fun decode(vararg values: Int): ByteArray {
            val out = XdrOutput()
            values.forEach(out::writeInt)
            return DataInputStream(ByteArrayInputStream(out.data())).rpcRecord()
        }
        assertArrayEquals(byteArrayOf(0, 0, 0, 1, 0, 0, 0, 2), decode(4, 1, Int.MIN_VALUE + 4, 2))
        assertThrows(StorageError::class.java) { decode(Int.MAX_VALUE) }
        assertThrows(StorageError::class.java) { decode(*IntArray(257)) }
        assertThrows(EOFException::class.java) { decode(4, 1) }
    }
}
