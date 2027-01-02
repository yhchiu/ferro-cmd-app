package dev.ferro.commander.core

import java.util.UUID

enum class Protocol(val title: String, val defaultPort: Int) {
    SMB("Samba", 445), FTP("FTP", 21), SFTP("SFTP", 22), NFS("NFS", 2049)
}

interface RemoteStorage : Storage, java.io.Closeable {
    val profile: RemoteProfile
    val connected: Boolean
    /** Called once when [connected] changes without anybody using the connection, if the protocol tells. */
    fun whenLost(action: () -> Unit) {}
    /** Asks the server for something, so that a connection which no longer works shows it. */
    fun probe() { stat(root) }
    /** Opens [item] if it is still the same. */
    fun openChecked(item: Entry, checkpoint: () -> Unit): RangeReader {
        if (stat(item.at) != item) throw StorageError(ErrorCode.FILE_CHANGED_REFRESH)
        checkpoint()
        return openReader(item.at)
    }
    /** From the start, and for all servers. */
    fun openInput(item: Entry, checkpoint: () -> Unit): java.io.InputStream = read(item.at)
    override val id get() = profile.id
    override val label get() = profile.label
}

/** Server replies may contain sensitive information. Only surface our own messages. */
internal inline fun <T> Protocol.io(block: () -> T): T = try {
    block()
} catch (e: StorageError) {
    throw e
} catch (e: java.util.concurrent.CancellationException) {
    throw e
} catch (e: net.schmizz.sshj.sftp.SFTPException) {
    val code = e.statusCode
    // Without an answer of the server there is no code.
    if (code == net.schmizz.sshj.sftp.Response.StatusCode.UNKNOWN) throw ConnectionLost(ErrorCode.CONNECTION_LOST, title)
    if (code == net.schmizz.sshj.sftp.Response.StatusCode.NO_SPACE_ON_FILESYSTEM ||
        code == net.schmizz.sshj.sftp.Response.StatusCode.QUOTA_EXCEEDED) throw StorageError(ErrorCode.SFTP_NO_SPACE)
    throw StorageError(ErrorCode.PROTOCOL_OPERATION_FAILED, title)
} catch (_: java.net.SocketTimeoutException) {
    throw ConnectionLost(ErrorCode.PROTOCOL_TIMEOUT, title)
} catch (_: java.nio.charset.CharacterCodingException) {
    throw StorageError(ErrorCode.PROTOCOL_OPERATION_FAILED, title)
} catch (_: java.io.IOException) {
    throw ConnectionLost(ErrorCode.CONNECTION_LOST, title)
} catch (_: Exception) {
    throw StorageError(ErrorCode.PROTOCOL_OPERATION_FAILED, title)
}

/** Non-secret settings. Credentials are managed independently. */
data class RemoteProfile(
    val host: String,
    val share: String,
    val protocol: Protocol = Protocol.SMB,
    val port: Int = protocol.defaultPort,
    val username: String = "",
    val domain: String = "",
    val guest: Boolean = false,
    val name: String = "",
    val id: String = protocol.name.lowercase() + "-" + UUID.randomUUID(),
    val uid: Int = 1000,
    val gid: Int = 1000,
    val mountPort: Int = 0,
    val hostKey: String = "",
    val privateKeyLogin: Boolean = false,
) {
    val label get() = name.ifBlank { if (protocol == Protocol.SMB) "$share @ $host" else "${protocol.title} · $host" }
    val address get() = host + (if (port == protocol.defaultPort) "" else ":$port") +
        (if (protocol == Protocol.SMB) "/$share" else share)

    init {
        require(!privateKeyLogin || protocol == Protocol.SFTP)
        val prefix = protocol.name.lowercase() + "-"
        val uuid = id.removePrefix(prefix)
        require(id.startsWith(prefix) && uuid.length == 36 && UUID.fromString(uuid).toString() == uuid)
        if (host.isBlank() || host.any { it.isWhitespace() || it.isISOControl() || it in "/\\@?#" } ||
            (':' in host && host.count { it == ':' } < 2)) {
            throw StorageError(ErrorCode.REMOTE_HOST_INVALID)
        }
        if (port !in 1..65535) throw StorageError(ErrorCode.REMOTE_PORT_INVALID)
        if (protocol == Protocol.SMB) {
            if (!smbName(share)) throw StorageError(ErrorCode.REMOTE_SMB_SHARE_INVALID)
        } else {
            if (!share.startsWith('/') || (share != "/" && share.endsWith('/'))) throw StorageError(ErrorCode.REMOTE_PATH_ABSOLUTE)
            Location(id, share.drop(1))
        }
        if (protocol == Protocol.NFS) {
            if (uid < 0 || gid < 0) throw StorageError(ErrorCode.REMOTE_NFS_IDS_INVALID)
            if (mountPort !in 0..65535) throw StorageError(ErrorCode.REMOTE_NFS_MOUNT_PORT_INVALID)
        } else if (!guest && username.isBlank()) throw StorageError(ErrorCode.REMOTE_USERNAME_REQUIRED)
        if (guest && protocol !in setOf(Protocol.SMB, Protocol.FTP)) throw StorageError(ErrorCode.REMOTE_GUEST_UNSUPPORTED)
        if (listOf(name, username, domain).any { it.any(Char::isISOControl) }) {
            throw StorageError(ErrorCode.REMOTE_FIELDS_INVALID_CHARS)
        }
    }

    fun sameShare(other: RemoteProfile) = protocol == other.protocol && host.equals(other.host, true) &&
        port == other.port && share.equals(other.share, protocol == Protocol.SMB)

    fun absolute(at: Location, writable: Boolean = false): String {
        if (at.source != id) throw StorageError(ErrorCode.LOCATION_INACCESSIBLE)
        if (at.root && writable) throw StorageError(ErrorCode.CANNOT_MODIFY_CONNECTION_ROOT)
        return if (at.root) share else share.removeSuffix("/") + "/" + at.path
    }

    internal fun path(at: Location, allowRoot: Boolean = false): String {
        if (at.source != id) throw StorageError(ErrorCode.LOCATION_INACCESSIBLE)
        if (at.root) {
            if (!allowRoot) throw StorageError(ErrorCode.CANNOT_MODIFY_SHARE_ROOT)
            return ""
        }
        if (!at.path.split('/').all(::smbName)) throw StorageError(ErrorCode.REMOTE_SMB_NAME_INVALID)
        return at.path.replace('/', '\\')
    }
}

private fun smbName(part: String) = part.isNotBlank() && part.last() != '.' && part.last() != ' ' &&
    part.none { it.isISOControl() || it in "/\\:*?\"<>|" }
