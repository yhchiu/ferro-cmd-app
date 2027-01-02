package dev.ferro.commander

import dev.ferro.commander.core.*

/** Keeps what is needed to log in again while there is a connection, in memory only. See ADR 0005. */
internal class ServerLogin(private val profile: RemoteProfile, input: Credentials) : Login {
    private val kept = input.copy()
    private var forgotten = false

    override fun connect(): RemoteStorage {
        val input = synchronized(this) {
            if (forgotten) throw StorageError(ErrorCode.READER_CLOSED)
            kept.copy()
        }
        return input.use {
            val password = input.password ?: charArrayOf()
            when (profile.protocol) {
                Protocol.SMB -> SmbStorage.connect(profile, password)
                Protocol.FTP -> FtpStorage.connect(profile, password)
                Protocol.NFS -> NfsStorage.connect(profile)
                Protocol.SFTP -> if (profile.privateKeyLogin) {
                    SftpStorage.connectKey(profile, checkNotNull(input.key), input.passphrase ?: charArrayOf())
                } else SftpStorage.connect(profile, password)
            }
        }
    }

    @Synchronized override fun close() {
        forgotten = true
        kept.close()
    }
}
