package dev.ferro.commander.core

import java.util.UUID

enum class Protocol(val title: String, val defaultPort: Int) {
    SMB("Samba", 445), FTP("FTP", 21), SFTP("SFTP", 22), NFS("NFS", 2049)
}

interface RemoteStorage : Storage, java.io.Closeable {
    val profile: RemoteProfile
    val connected: Boolean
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
    if (code == net.schmizz.sshj.sftp.Response.StatusCode.NO_SPACE_ON_FILESYSTEM ||
        code == net.schmizz.sshj.sftp.Response.StatusCode.QUOTA_EXCEEDED) throw StorageError("SFTP 空間或配額不足")
    throw StorageError("$title 操作失敗，請檢查連線、路徑與權限")
} catch (_: java.net.SocketTimeoutException) {
    throw StorageError("$title 連線逾時")
} catch (_: Exception) {
    throw StorageError("$title 操作失敗，請檢查連線、路徑與權限")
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
            throw StorageError("請單獨輸入主機名稱或 IP 位址")
        }
        if (port !in 1..65535) throw StorageError("連接埠須介於 1 到 65535")
        if (protocol == Protocol.SMB) {
            if (!smbName(share)) throw StorageError("請輸入單一共享名稱，不含路徑")
        } else {
            if (!share.startsWith('/') || (share != "/" && share.endsWith('/'))) throw StorageError("請輸入以 / 開頭的絕對路徑")
            Location(id, share.drop(1))
        }
        if (protocol == Protocol.NFS) {
            if (uid < 0 || gid < 0) throw StorageError("UID 和 GID 必須是非負整數")
            if (mountPort !in 0..65535) throw StorageError("掛載埠須介於 1 到 65535，留空可自動查詢")
        } else if (!guest && username.isBlank()) throw StorageError("請輸入使用者名稱")
        if (guest && protocol !in setOf(Protocol.SMB, Protocol.FTP)) throw StorageError("此協定不支援訪客登入")
        if (listOf(name, username, domain).any { it.any(Char::isISOControl) }) {
            throw StorageError("連線資料含無效字元")
        }
    }

    fun sameShare(other: RemoteProfile) = protocol == other.protocol && host.equals(other.host, true) &&
        port == other.port && share.equals(other.share, protocol == Protocol.SMB)

    fun absolute(at: Location, writable: Boolean = false): String {
        if (at.source != id) throw StorageError("此位置無法存取")
        if (at.root && writable) throw StorageError("無法修改連線根目錄")
        return if (at.root) share else share.removeSuffix("/") + "/" + at.path
    }

    internal fun path(at: Location, allowRoot: Boolean = false): String {
        if (at.source != id) throw StorageError("此位置無法存取")
        if (at.root) {
            if (!allowRoot) throw StorageError("無法修改共享根目錄")
            return ""
        }
        if (!at.path.split('/').all(::smbName)) throw StorageError("此檔名無法用於 Samba 共享")
        return at.path.replace('/', '\\')
    }
}

private fun smbName(part: String) = part.isNotBlank() && part.last() != '.' && part.last() != ' ' &&
    part.none { it.isISOControl() || it in "/\\:*?\"<>|" }
