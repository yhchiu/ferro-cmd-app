package dev.ferro.commander.core

import dev.ferro.commander.MAX_KEY_BYTES
import dev.ferro.commander.readPrivateKey
import org.junit.Assert.*
import org.junit.Test

class KeyImportTest {
    @Test fun boundedReadRejectsEmptyAndOversizeDocuments() {
        val bytes = ByteArray(MAX_KEY_BYTES + 10)
        val stream = bytes.inputStream()
        assertThrows(StorageError::class.java) { readPrivateKey(stream) }
        assertEquals(9, stream.available())
        assertThrows(StorageError::class.java) { readPrivateKey(byteArrayOf().inputStream()) }
        assertEquals(MAX_KEY_BYTES, readPrivateKey(bytes.inputStream(0, MAX_KEY_BYTES)).size)
    }
}
