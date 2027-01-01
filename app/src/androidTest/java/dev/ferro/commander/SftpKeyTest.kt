package dev.ferro.commander

import androidx.test.platform.app.InstrumentationRegistry
import dev.ferro.commander.core.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.DataInputStream
import java.net.Socket

internal fun DataInputStream.nextKey(): Credentials {
    val size = readInt().also { check(it in 1..MAX_KEY_BYTES) }
    val count = readInt().also { check(it in 0..128) }
    val key = ByteArray(size).also { readFully(it) }
    val bytes = ByteArray(count).also { readFully(it) }
    return Credentials(key = key, passphrase = bytes.decodeToString().toCharArray()).also { bytes.fill(0) }
}

internal fun keyFixture(block: (DataInputStream) -> Unit) {
    assumeTrue(InstrumentationRegistry.getArguments().getString("sshKeyFixture") == "true")
    Socket("localhost", 2624).use { socket ->
        socket.soTimeout = 10000
        block(DataInputStream(socket.getInputStream()))
    }
}

class SftpKeyTest {
    @Test fun authenticateWithOpenSshAndPem() = keyFixture { input ->
        val endpoint = RemoteProfile("localhost", "/", Protocol.SFTP, port = 2622, username = "nobody")
        fun pin(target: RemoteProfile): RemoteProfile {
            val challenge = assertThrows(HostKeyRequired::class.java) {
                SftpStorage.connectKey(target, byteArrayOf(), charArrayOf()).close()
            }
            return target.copy(hostKey = challenge.fingerprint)
        }
        val trusted = pin(endpoint)
        val changed = trusted.copy(port = 2623)
        val mismatch = assertThrows(StorageError::class.java) {
            SftpStorage.connectKey(changed, byteArrayOf(), charArrayOf()).close()
        }
        assertEquals(ErrorCode.SFTP_HOST_KEY_MISMATCH, mismatch.code)
        val edHost = pin(endpoint.copy(port = 2623))
        for (algorithm in listOf("RSA", "ECDSA", "Ed25519")) {
            val kinds = if (algorithm == "Ed25519") 2 else 3
            repeat(kinds) { format ->
                repeat(2) { encrypted ->
                    input.nextKey().use { secret ->
                        val key = secret.key!!
                        val phrase = secret.passphrase!!
                        val target = if (algorithm == "Ed25519") edHost else trusted
                        if (encrypted == 1) {
                            val error = assertThrows(StorageError::class.java) {
                                SftpStorage.connectKey(target, key, phrase + 'x').close()
                            }
                            assertEquals(ErrorCode.SFTP_KEY_PARSE_FAILED, error.code)
                        }
                        try {
                            SftpStorage.connectKey(target, key, phrase).use { server ->
                                assertTrue(server.list(server.root).any { it.name == "Example.txt" })
                            }
                        } catch (error: StorageError) {
                            fail("$algorithm format=$format encrypted=$encrypted ${error.message}")
                        }
                    }
                }
            }
        }
        input.nextKey().use { minimal ->
            SftpStorage.connectKey(trusted, minimal.key!!, charArrayOf()).use { assertTrue(it.connected) }
        }
        input.nextKey().use { wrong ->
            val failure = assertThrows(StorageError::class.java) {
                SftpStorage.connectKey(trusted, wrong.key!!, charArrayOf()).close()
            }
            assertEquals(ErrorCode.SFTP_KEY_AUTH_FAILED, failure.code)
        }
    }
}
