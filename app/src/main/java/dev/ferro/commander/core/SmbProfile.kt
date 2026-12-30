package dev.ferro.commander.core

import java.util.UUID

/** A saved endpoint. Secrets belong only to the live SMB session. */
data class SmbProfile(
    val host: String,
    val share: String,
    val port: Int = 445,
    val username: String = "",
    val domain: String = "",
    val guest: Boolean = false,
    val name: String = "",
    val id: String = "smb-" + UUID.randomUUID(),
) {
    val label get() = name.ifBlank { share + " @ " + host }

    init {
        require(id.startsWith("smb-") && id.length == 40 && id.drop(4) == UUID.fromString(id.drop(4)).toString())
        if (host.isBlank() || host.any { it.isWhitespace() || it.isISOControl() || it in "/\\@?#" } ||
            (':' in host && host.count { it == ':' } < 2)) {
            throw StorageError("請單獨輸入主機名稱或 IP 位址")
        }
        if (port !in 1..65535) throw StorageError("連接埠須介於 1 到 65535")
        if (!smbName(share)) throw StorageError("請輸入單一共享名稱，不含路徑")
        if (!guest && username.isBlank()) throw StorageError("請輸入使用者名稱或選擇訪客登入")
        if (listOf(name, username, domain).any { it.any(Char::isISOControl) }) {
            throw StorageError("連線資料含無效字元")
        }
    }

    fun sameShare(other: SmbProfile) = host.equals(other.host, true) &&
        port == other.port && share.equals(other.share, true)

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
