package dev.ferro.commander

import android.app.Activity
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dev.ferro.commander.core.ErrorCode
import dev.ferro.commander.core.RemoteProfile
import dev.ferro.commander.core.StorageError
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// A single application manages a single set of aliases, even across Activity recreation.
private val credentialAccess = Mutex()

private const val PROVIDER = "AndroidKeyStore"
private const val VERSION: Byte = 1
private const val HEADER = 2
private const val IV = 12

private fun alias(id: String, locked: Boolean) = "ferro.login.$id.$locked"

private fun Remember.header() = byteArrayOf(VERSION, (
    (if (password) 1 else 0) or (if (key) 2 else 0) or
    (if (passphrase) 4 else 0) or (if (locked) 8 else 0)
).toByte())

private fun ByteArray.options(): Remember {
    require(size >= HEADER + IV + 16 && this[0] == VERSION)
    val flags = this[1].toInt()
    require(flags in 1..15 && flags != 8)
    return Remember(flags and 1 != 0, flags and 2 != 0, flags and 4 != 0, flags and 8 != 0)
}

// Bind the authenticated header to the exact endpoint and identity, excluding its display label.
private fun RemoteProfile.binding(options: Remember): ByteArray {
    val bytes = ByteArrayOutputStream()
    DataOutputStream(bytes).use {
        it.write(options.header())
        it.writeUTF(id)
        it.writeUTF(protocol.name)
        it.writeUTF(host)
        it.writeInt(port)
        it.writeUTF(share)
        it.writeUTF(username)
        it.writeUTF(domain)
        it.writeBoolean(guest)
        it.writeUTF(hostKey)
    }
    return bytes.toByteArray()
}

internal class KeystoreCredentials(context: Context) : CredentialStore {
    private val prefs = context.getSharedPreferences("samba", Context.MODE_PRIVATE)
    private val keys by lazy { KeyStore.getInstance(PROVIDER).apply { load(null) } }

    private fun createKey(name: String, locked: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(name, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        if (locked) spec.setUserAuthenticationRequired(true).setUserAuthenticationParameters(
            0, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL
        )
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
            init(spec.build())
            generateKey()
        }
    }

    private fun record(id: String): ByteArray {
        val encoded = checkNotNull(prefs.getString(id, null))
        require(encoded.length <= MAX_KEY_BYTES * 2)
        return Base64.decode(encoded, Base64.NO_WRAP)
    }

    // Unauthenticated flags are hints for the dialog only. A read always authenticates the full record.
    override fun options(id: String) = runCatching { record(id).options() }.getOrDefault(Remember())

    private suspend fun <T> access(errorCode: ErrorCode, action: suspend () -> T) = withContext(Dispatchers.IO) {
        try {
            credentialAccess.withLock { action() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: StorageError) {
            throw e
        } catch (_: Exception) {
            throw StorageError(errorCode)
        }
    }

    override suspend fun read(profile: RemoteProfile, unlock: Unlock): Credentials {
        var decoded: Credentials? = null
        try {
            access(ErrorCode.CREDENTIAL_DECRYPT_FAILED) {
                val bytes = record(profile.id)
                val saved = bytes.options()
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                val key = keys.getKey(alias(profile.id, saved.locked), null) as SecretKey
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, HEADER, IV))
                if (saved.locked) unlock(cipher)
                cipher.updateAAD(profile.binding(saved))
                val plain = cipher.doFinal(bytes, HEADER + IV, bytes.size - HEADER - IV)
                try {
                    decoded = Credentials.decode(plain, saved)
                } finally {
                    plain.fill(0)
                }
            }
            return checkNotNull(decoded).also { decoded = null }
        } finally {
            decoded?.close()
        }
    }

    // Apply a profile change and its record in one file replacement. A cancelled caller can
    // reload either complete version, even if cancellation races the return from commit().
    private fun commit(id: String, data: String?, profiles: String?) {
        val previous = prefs.getString(id, null)
        val oldProfiles = prefs.getString("shares", null)
        fun write(value: String?, settings: String?) = prefs.edit().putString(id, value).apply {
            if (profiles != null) putString("shares", settings)
        }.commit()
        var success = false
        try {
            success = write(data, profiles)
            check(success)
        } finally {
            // A disk failure still updates the in-memory map. Roll that change back as well.
            if (!success) write(previous, oldProfiles)
        }
    }

    override suspend fun save(
        profile: RemoteProfile, values: Credentials, remember: Remember, unlock: Unlock, profiles: String?,
    ) {
        if (!remember.any) return remove(profile.id, profiles)
        access(ErrorCode.CREDENTIAL_SAVE_FAILED) {
            val name = alias(profile.id, remember.locked)
            val existing = keys.getKey(name, null) as? SecretKey
            val key = existing ?: createKey(name, remember.locked)
            var committed = false
            try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, key)
                if (remember.locked) unlock(cipher)
                cipher.updateAAD(profile.binding(remember))
                check(cipher.iv.size == IV)
                val plain = values.encode(remember)
                val encrypted = try { cipher.doFinal(plain) } finally { plain.fill(0) }
                val data = Base64.encodeToString(remember.header() + cipher.iv + encrypted, Base64.NO_WRAP)
                currentCoroutineContext().ensureActive()
                commit(profile.id, data, profiles)
                committed = true
            } finally {
                // Cleanup cannot change a committed policy. Both aliases are retried on removal.
                if (committed) runCatching { deleteKey(alias(profile.id, !remember.locked)) }
                else if (existing == null) runCatching { deleteKey(name) }
            }
        }
    }

    private fun deleteKey(name: String) {
        if (keys.containsAlias(name)) keys.deleteEntry(name)
    }

    override suspend fun remove(id: String, profiles: String?) {
        access(ErrorCode.CREDENTIAL_REMOVE_FAILED) {
            currentCoroutineContext().ensureActive()
            commit(id, null, profiles)
            deleteKey(alias(id, true))
            deleteKey(alias(id, false))
        }
    }
}

internal suspend fun Activity.requestUnlock(cipher: Cipher) = withContext(Dispatchers.Main.immediate) {
    suspendCancellableCoroutine<Unit> { result ->
        val cancel = CancellationSignal()
        result.invokeOnCancellation { cancel.cancel() }
        val prompt = BiometricPrompt.Builder(this@requestUnlock)
            .setTitle(localizedContext().getString(R.string.biometric_unlock_title))
            .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL)
            .build()
        prompt.authenticate(BiometricPrompt.CryptoObject(cipher), cancel, mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(auth: BiometricPrompt.AuthenticationResult) {
                    if (auth.cryptoObject?.cipher === cipher) result.resume(Unit)
                    else result.resumeWithException(StorageError(ErrorCode.CREDENTIAL_UNLOCK_FAILED))
                }

                override fun onAuthenticationError(code: Int, message: CharSequence) {
                    result.resumeWithException(StorageError(ErrorCode.CREDENTIAL_NOT_UNLOCKED))
                }
            })
    }
}
