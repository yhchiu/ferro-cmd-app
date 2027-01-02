package dev.ferro.commander.core

import com.hierynomus.sshj.sftp.RemoteResourceSelector
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.common.SecurityUtils
import net.schmizz.sshj.sftp.*
import net.schmizz.sshj.transport.DisconnectListener
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import net.schmizz.sshj.userauth.UserAuthException
import java.io.OutputStream
import java.security.MessageDigest
import java.security.PublicKey
import java.util.Base64
import java.util.concurrent.Semaphore

class HostKeyRequired(val fingerprint: String) : StorageError(ErrorCode.SFTP_HOST_KEY_REQUIRED)

private class PinnedHost(private val expected: String) : HostKeyVerifier {
    @Volatile var seen: String? = null
        private set

    override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
        val bytes = Buffer.PlainBuffer().putPublicKey(key).compactData
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val fingerprint = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest)
        seen = fingerprint
        return fingerprint == expected
    }

    override fun findExistingAlgorithms(hostname: String, port: Int) = emptyList<String>()
}

class SftpStorage private constructor(
    override val profile: RemoteProfile,
    private val client: SSHClient,
    private val sftp: SFTPClient,
) : RemoteStorage {
    override val supportsMove = true
    override val supportsReplace = sftp.sftpEngine.supportsServerExtension("posix-rename", "openssh.com")
    override val connected get() = client.isConnected && client.isAuthenticated
    override fun whenLost(action: () -> Unit) {
        client.transport.disconnectListener = DisconnectListener { _, _ -> action() }
    }
    /**
     * SSHJ lets 2 MiB come in before the server has to wait for its permission to go on. With more than that
     * on the way for several players, a pane would wait, too.
     */
    private val answers = Semaphore(12)
    override fun canSeek(file: Location) = file.source == id

    companion object {
        init {
            SecurityUtils.setRegisterBouncyCastle(false)
            SshPrivateKey.enableEd25519()
        }

        fun connect(profile: RemoteProfile, password: CharArray) = open(profile) { client ->
            client.authPassword(profile.username, password.copyOf())
        }

        fun connectKey(profile: RemoteProfile, key: ByteArray, passphrase: CharArray) = open(profile) { client ->
            val provider = SshPrivateKey.parse(key, passphrase)
            try {
                client.authPublickey(profile.username, provider)
            } catch (_: UserAuthException) {
                throw StorageError(ErrorCode.SFTP_KEY_AUTH_FAILED)
            }
        }

        private fun open(profile: RemoteProfile, authenticate: (SSHClient) -> Unit): SftpStorage = Protocol.SFTP.io {
            require(profile.protocol == Protocol.SFTP)
            val verifier = PinnedHost(profile.hostKey)
            // Use the intersection of SSHJ defaults and JCA primitives available since API 30.
            val config = DefaultConfig().apply {
                keyExchangeFactories = keyExchangeFactories.filter { it.name.startsWith("ecdh-sha2-") }
                // Preserve the old host-key preference for servers with an existing pin.
                keyAlgorithms = keyAlgorithms.filter {
                    it.name.startsWith("ecdsa-sha2-") || it.name.startsWith("rsa-sha2-")
                } + keyAlgorithms.filter { it.name == "ssh-ed25519" }
            }
            val client = SSHClient(config)
            try {
                client.connectTimeout = 10000
                client.timeout = 30000
                client.addHostKeyVerifier(verifier)
                client.connect(profile.host, profile.port)
                // A write is larger than one packet. Without this its end waits until the server has
                // confirmed the start, which takes up to 40 ms for every 32 KiB.
                client.socket.tcpNoDelay = true
                check(verifier.seen == profile.hostKey)
                authenticate(client)
                SftpStorage(profile, client, client.newSFTPClient())
            } catch (e: Throwable) {
                runCatching { client.close() }
                val seen = verifier.seen
                if (seen != null && profile.hostKey.isEmpty()) throw HostKeyRequired(seen)
                if (seen != null && seen != profile.hostKey) {
                    throw StorageError(ErrorCode.SFTP_HOST_KEY_MISMATCH)
                }
                if (e is UserAuthException) throw StorageError(ErrorCode.SFTP_AUTH_FAILED)
                throw e
            }
        }
    }

    override fun close() {
        runCatching { sftp.close() }
        runCatching { client.close() }
    }

    private fun FileAttributes.entry(at: Location): Entry {
        val dir = type == FileMode.Type.DIRECTORY
        return Entry(at, dir, if (dir) 0 else size, mtime * 1000)
    }

    private fun attributes(at: Location): FileAttributes? {
        profile.absolute(at)
        var current = root
        fun checked(): FileAttributes? {
            val attrs = try {
                sftp.lstat(profile.absolute(current))
            } catch (e: SFTPException) {
                if (e.statusCode == Response.StatusCode.NO_SUCH_FILE) return null
                throw e
            }
            if (attrs.type != FileMode.Type.REGULAR && attrs.type != FileMode.Type.DIRECTORY) {
                throw StorageError(ErrorCode.SYMLINK_OR_SPECIAL_UNSUPPORTED)
            }
            return attrs
        }
        var attrs = checked() ?: return null
        if (!at.root) for (part in at.path.split('/')) {
            check(attrs.type == FileMode.Type.DIRECTORY)
            current = current.child(part)
            attrs = checked() ?: return null
        }
        return attrs
    }

    override fun stat(path: Location) = Protocol.SFTP.io { attributes(path)?.entry(path) }

    override fun scan(folder: Location, checkpoint: () -> Unit, visit: (Entry) -> Unit) = Protocol.SFTP.io {
        check(stat(folder)?.directory == true)
        sftp.ls(profile.absolute(folder), RemoteResourceSelector {
            visit(it.attributes.entry(folder.child(it.name)))
            RemoteResourceSelector.Result.CONTINUE
        })
        Unit
    }

    override fun read(file: Location) = openReader(file)

    override fun openReader(file: Location): RangeReader = Protocol.SFTP.io {
        val item = stat(file)
        check(item != null && !item.directory)
        val handle = sftp.open(profile.absolute(file), setOf(OpenMode.READ))
        val open = object : RangeReader(item.size) {
            override fun fetch(offset: Long, buffer: ByteArray, start: Int, length: Int) = Protocol.SFTP.io {
                // Servers answer with what they allow, many of them with less.
                answers.acquireUninterruptibly()
                try { handle.read(offset, buffer, start, minOf(length, 128 * 1024)) } finally { answers.release() }
            }

            override fun release() = Protocol.SFTP.io { handle.close() }
        }
        ReadAhead(open, parallel = 8).apply { entry = item }
    }

    private fun vacant(at: Location): String {
        val path = profile.absolute(at, writable = true)
        if (stat(at) != null) throw StorageError(ErrorCode.DESTINATION_EXISTS)
        return path
    }

    override fun create(file: Location): OutputStream = Protocol.SFTP.io {
        val handle = sftp.open(vacant(file), setOf(OpenMode.WRITE, OpenMode.CREAT, OpenMode.EXCL))
        object : OutputStream() {
            private var position = 0L
            override fun write(b: Int) = write(byteArrayOf(b.toByte()))
            override fun write(b: ByteArray, off: Int, len: Int) = Protocol.SFTP.io {
                var done = 0
                while (done < len) {
                    val count = minOf(32768, len - done)
                    handle.write(position, b, off + done, count)
                    position += count
                    done += count
                }
            }
            override fun close() = Protocol.SFTP.io { handle.close() }
        }
    }

    override fun mkdir(folder: Location) = Protocol.SFTP.io { sftp.mkdir(vacant(folder)) }

    override fun delete(item: Location) = Protocol.SFTP.io {
        val path = profile.absolute(item, writable = true)
        if (checkNotNull(stat(item)).directory) sftp.rmdir(path) else sftp.rm(path)
    }

    override fun move(from: Location, to: Location) = Protocol.SFTP.io {
        checkNotNull(stat(from))
        sftp.rename(profile.absolute(from, writable = true), vacant(to))
    }

    override fun replace(temp: Location, to: Location) = Protocol.SFTP.io {
        check(supportsReplace && stat(temp)?.directory == false && stat(to)?.directory == false)
        sftp.rename(profile.absolute(temp, true), profile.absolute(to, true), setOf(RenameFlags.OVERWRITE))
    }

    override fun setModified(item: Location, millis: Long) {
        runCatching {
            val attrs = checkNotNull(attributes(item))
            val update = FileAttributes.Builder().withAtimeMtime(attrs.atime, millis / 1000).build()
            sftp.setattr(profile.absolute(item, true), update)
        }
    }
}
