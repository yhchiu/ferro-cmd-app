package dev.ferro.commander

import android.util.Base64
import androidx.test.platform.app.InstrumentationRegistry
import dev.ferro.commander.core.Protocol
import dev.ferro.commander.core.RemoteProfile
import dev.ferro.commander.core.StorageError
import kotlinx.coroutines.*
import org.junit.Assume.assumeTrue
import org.junit.Assert.*
import org.junit.Test
import java.security.KeyStore
import java.security.SecureRandom

class CredentialStoreTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = app.getSharedPreferences("encrypted-logins", 0)
    private val random = SecureRandom()
    private val noPrompt: Unlock = { error("Unexpected prompt") }

    @Test fun cancelledUnlockPreservesStoredPolicyAndReleasesPendingKey() {
        assumeTrue(app.getSystemService(android.app.KeyguardManager::class.java).isDeviceSecure)
        runBlocking {
            val target = RemoteProfile("storage.example", "Files", username = "tester")
            val original = Remember(password = true)
            val vault = KeystoreCredentials(app)
            val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            fun aliases() = keys.aliases().toList().filter { it.contains(target.id) }
            Credentials(java.util.UUID.randomUUID().toString().toCharArray()).use { values ->
                try {
                    repeat(2) { attempt ->
                        if (attempt == 1) vault.save(target, values, original, noPrompt)
                        val previous = prefs.getString(target.id, null)
                        val before = aliases()
                        val requested = CompletableDeferred<Unit>()
                        val overwrite = launch {
                            vault.save(target, values, original.copy(locked = true)) {
                                requested.complete(Unit)
                                awaitCancellation()
                            }
                        }
                        withTimeout(10000) { requested.await() }
                        val removal = async(start = CoroutineStart.UNDISPATCHED) {
                            KeystoreCredentials(app).remove(target.id)
                        }
                        delay(150)
                        assertFalse(removal.isCompleted)
                        removal.cancelAndJoin()
                        overwrite.cancelAndJoin()
                        assertTrue(overwrite.isCancelled)
                        assertTrue(previous == prefs.getString(target.id, null))
                        assertTrue(before == aliases())
                    }
                    assertEquals(original, vault.options(target.id))
                    vault.read(target, noPrompt).use { assertTrue(it.password.contentEquals(values.password)) }
                } finally {
                    vault.remove(target.id)
                }
            }
        }
    }

    @Test fun deviceKeysBindSavedFieldsToTheirProfile() = runBlocking {
        val vault = KeystoreCredentials(app)
        val target = RemoteProfile("storage.example", "/", Protocol.SFTP, username = "tester")
        val secret = java.util.UUID.randomUUID().toString()
        val input = Credentials(secret.toCharArray(), ByteArray(MAX_KEY_BYTES).also { random.nextBytes(it) },
            (secret + "測試").toCharArray())
        suspend fun rejected(profile: RemoteProfile) {
            try {
                vault.read(profile, noPrompt).close()
                fail("Unexpected access")
            } catch (_: StorageError) {}
        }
        try {
            assertEquals(Remember(), vault.options(target.id))
            vault.save(target, input, Remember(password = true), noPrompt)
            val first = prefs.getString(target.id, null)!!
            assertFalse(first.contains(secret))
            KeystoreCredentials(app).read(target.copy(name = "alias"), noPrompt).use {
                assertTrue(input.password.contentEquals(it.password))
                assertNull(it.key)
                assertNull(it.passphrase)
            }
            rejected(target.copy(username = "other"))
            rejected(target.copy(host = "other.example"))
            rejected(target.copy(hostKey = "changed"))
            vault.save(target, input, Remember(password = true), noPrompt)
            assertFalse(first == prefs.getString(target.id, null))
            for (fields in listOf(Remember(key = true), Remember(passphrase = true),
                    Remember(key = true, passphrase = true))) {
                vault.save(target, input, fields, noPrompt)
                assertEquals(fields, vault.options(target.id))
                vault.read(target, noPrompt).use {
                    assertNull(it.password)
                    assertTrue(it.key.contentEquals(input.key.takeIf { fields.key }))
                    assertTrue(it.passphrase.contentEquals(input.passphrase.takeIf { fields.passphrase }))
                }
            }
            val record = Base64.decode(prefs.getString(target.id, null), Base64.NO_WRAP)
            record[record.lastIndex] = (record.last().toInt() xor 1).toByte()
            prefs.edit().putString(target.id, Base64.encodeToString(record, Base64.NO_WRAP)).commit()
            rejected(target)
        } finally {
            input.close()
            vault.remove(target.id)
        }
        assertFalse(prefs.contains(target.id))
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        assertFalse(keys.aliases().toList().any { it.contains(target.id) })
        assertTrue(input.key!!.all { it == 0.toByte() })
        rejected(target)
    }
}
