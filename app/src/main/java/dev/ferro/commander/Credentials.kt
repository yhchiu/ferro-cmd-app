package dev.ferro.commander

import dev.ferro.commander.core.ErrorCode
import dev.ferro.commander.core.RemoteProfile
import dev.ferro.commander.core.StorageError
import java.io.Closeable
import java.nio.ByteBuffer
import javax.crypto.Cipher

internal const val MAX_KEY_BYTES = 128 * 1024
private const val MAX_CHARS = 4096

internal data class Remember(
    val password: Boolean = false,
    val key: Boolean = false,
    val passphrase: Boolean = false,
    val locked: Boolean = false,
) {
    val any get() = password || key || passphrase
}

// Single owner. Never stringify values, put them in profiles, or restore them into text fields.
internal class Credentials(
    var password: CharArray? = null,
    var key: ByteArray? = null,
    var passphrase: CharArray? = null,
) : Closeable {
    fun copy() = Credentials(password?.copyOf(), key?.copyOf(), passphrase?.copyOf())

    override fun close() {
        password?.fill('\u0000')
        key?.fill(0)
        passphrase?.fill('\u0000')
    }

    fun encode(remember: Remember): ByteArray {
        val pass = if (remember.password) checkNotNull(password) else null
        val bytes = if (remember.key) checkNotNull(key) else null
        val phrase = if (remember.passphrase) checkNotNull(passphrase) else null
        if ((pass?.size ?: 0) > MAX_CHARS || (phrase?.size ?: 0) > MAX_CHARS ||
            (bytes != null && bytes.size !in 1..MAX_KEY_BYTES)) throw StorageError(ErrorCode.CREDENTIAL_TOO_LARGE)
        val buffer = ByteBuffer.allocate(12 + 2 * ((pass?.size ?: 0) + (phrase?.size ?: 0)) + (bytes?.size ?: 0))
        buffer.putInt(pass?.size ?: 0).putInt(bytes?.size ?: 0).putInt(phrase?.size ?: 0)
        pass?.forEach { buffer.putChar(it) }
        bytes?.let { buffer.put(it) }
        phrase?.forEach { buffer.putChar(it) }
        return buffer.array()
    }

    companion object {
        fun decode(plaintext: ByteArray, saved: Remember): Credentials {
            val buffer = ByteBuffer.wrap(plaintext)
            val p = buffer.int
            val k = buffer.int
            val s = buffer.int
            require(p in 0..MAX_CHARS && k in 0..MAX_KEY_BYTES && s in 0..MAX_CHARS)
            require((saved.password || p == 0) && saved.key == (k > 0) && (saved.passphrase || s == 0))
            require(buffer.remaining() == (p + s) * 2 + k)
            return Credentials(
                if (saved.password) CharArray(p) { buffer.char } else null,
                if (saved.key) ByteArray(k).also { buffer.get(it) } else null,
                if (saved.passphrase) CharArray(s) { buffer.char } else null,
            )
        }
    }
}

internal typealias Unlock = suspend (Cipher) -> Unit

internal interface CredentialStore {
    fun options(id: String): Remember
    suspend fun read(profile: RemoteProfile, unlock: Unlock): Credentials
    suspend fun save(profile: RemoteProfile, values: Credentials, remember: Remember, unlock: Unlock, profiles: String? = null)
    suspend fun remove(id: String, profiles: String? = null)
}
