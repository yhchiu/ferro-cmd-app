package dev.ferro.commander

import dev.ferro.commander.core.*
import org.junit.Assert.*
import org.junit.Test

class ServerLoginTest {
    @Test fun forgetsEverythingWhenItIsClosed() {
        val input = Credentials("one".toCharArray(), byteArrayOf(1, 2), "two".toCharArray())
        val login = ServerLogin(RemoteProfile("server.example", "Files", username = "tester"), input)
        input.close()
        val kept = ServerLogin::class.java.getDeclaredField("kept").apply { isAccessible = true }.get(login) as Credentials
        assertEquals("one", String(kept.password!!))
        assertArrayEquals(byteArrayOf(1, 2), kept.key)
        assertEquals("two", String(kept.passphrase!!))
        login.close()
        assertTrue(kept.password!!.all { it == '\u0000' } && kept.key!!.all { it == 0.toByte() } && kept.passphrase!!.all { it == '\u0000' })
        assertThrows(StorageError::class.java) { login.connect() }
    }
}
