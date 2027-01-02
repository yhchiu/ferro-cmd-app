package dev.ferro.commander.servers

import dev.ferro.commander.Relay
import dev.ferro.commander.core.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class SmbEncryptionTest {
    @Before fun servers() = Servers.require()

    private fun roundTrip(share: String, port: Int) {
        SmbStorage.connect(Servers.smb(share, port), Servers.password()).use { server ->
            assertTrue(server.list(server.root).any { it.name == "Places.bin" })
            server.openReader(server.root.child("Places.bin")).use {
                assertEquals(place(5 * GIB), String(it.bytesAt(5 * GIB, 20)))
            }
            val file = server.root.child("encrypted-$port.txt")
            server.create(file).use { it.write("written".toByteArray()) }
            try {
                assertEquals("written", server.read(file).use { String(it.readBytes()) })
            } finally {
                server.delete(file)
            }
            assertNull(server.stat(file))
        }
    }

    @Test fun shareThatRequiresEncryption() = roundTrip("Encrypted", 1446)
    @Test fun serverThatRequiresEncryption() = roundTrip("Files", 1448)

    private fun refused(profile: RemoteProfile, password: CharArray = Servers.password()) =
        assertThrows(StorageError::class.java) { SmbStorage.connect(profile, password).close() }.code

    /** Every connection is one login. Too many of them with a wrong password lock an account. */
    @Test fun otherSharesAndRefusalsStayAsTheyAre() = Relay(1446, 1447).use { relay ->
        SmbStorage.connect(Servers.smb(relay = relay), Servers.password()).close()
        assertEquals("an ordinary share", 1, relay.connections.getAndSet(0))
        assertEquals(ErrorCode.SMB_LOGON_FAILURE, refused(Servers.smb("Encrypted", relay = relay), "wrong".toCharArray()))
        assertEquals("a wrong password", 1, relay.connections.getAndSet(0))
        assertEquals(ErrorCode.SMB_SHARE_NOT_FOUND, refused(Servers.smb("Absent", relay = relay)))
        assertEquals("no such share", 1, relay.connections.getAndSet(0))
        assertEquals(ErrorCode.SMB_ACCESS_DENIED, refused(Servers.smb("Locked", relay = relay)))
        assertEquals("a share of somebody else", 2, relay.connections.getAndSet(0))
        assertEquals(ErrorCode.SMB_ACCESS_DENIED, refused(Servers.smb("Encrypted", 1447, relay)))
        assertEquals("a server that cannot encrypt", 1, relay.connections.getAndSet(0))
    }
}
