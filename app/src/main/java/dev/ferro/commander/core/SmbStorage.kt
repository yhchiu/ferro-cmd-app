package dev.ferro.commander.core

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msdtyp.FileTime
import com.hierynomus.mserref.NtStatus
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.msfscc.fileinformation.FileBasicInformation
import com.hierynomus.mssmb2.SMB2CreateDisposition.FILE_CREATE
import com.hierynomus.mssmb2.SMB2CreateDisposition.FILE_OPEN
import com.hierynomus.mssmb2.SMB2Dialect
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.common.SMBRuntimeException
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.paths.PathResolver
import com.hierynomus.smbj.session.SMB2GuestSigningRequiredException
import com.hierynomus.smbj.share.DiskShare
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit

/** One authenticated tree connection, shared by both panes. All calls including close run on IO. */
class SmbStorage private constructor(
    override val profile: RemoteProfile,
    private val client: SMBClient,
    private val sockets: WatchedSockets,
    private val connection: Connection,
    private val disk: DiskShare,
) : RemoteStorage {
    override val supportsMove = true
    override val supportsReplace = true
    override val ignoreCase = true
    override val connected get() = connection.isConnected && disk.isConnected
    override fun whenLost(action: () -> Unit) = sockets.whenLost(action)

    companion object {
        fun connect(profile: RemoteProfile, password: CharArray): SmbStorage = smb(ErrorCode.SMB_CONNECT_FAILED) {
            require(profile.protocol == Protocol.SMB)
            open(profile, password)
        }

        private fun open(
            profile: RemoteProfile, password: CharArray, encrypt: Boolean = false, unsigned: Boolean = false,
        ): SmbStorage {
            val sockets = WatchedSockets()
            val config = SmbConfig.builder()
                .withSocketFactory(sockets)
                .withTimeout(30, TimeUnit.SECONDS)
                .withSigningRequired(!profile.guest)
                .withDfsEnabled(false)
                .withEncryptData(encrypt)
                .apply { if (unsigned) withDialects(SMB2Dialect.SMB_2_1, SMB2Dialect.SMB_2_0_2).withSigningEnabled(false) }
                .build()
            val client = SMBClient(config)
            var mayEncrypt = false
            try {
                val connection = client.connect(profile.host, profile.port)
                val smb3 = connection.negotiatedProtocol.dialect.isSmb3x
                mayEncrypt = !encrypt && !profile.guest && smb3
                if (profile.guest && !smb3 && !unsigned) {
                    // SMBJ signs what guests send with SMB 2, and servers refuse that. An anonymous login works, but
                    // may not change the files that it created itself.
                    try {
                        return open(profile, password, unsigned = true).also { client.close() }
                    } catch (_: Exception) {
                        // Some servers know only the anonymous login.
                    }
                }
                val auth = when {
                    !profile.guest -> AuthenticationContext(profile.username, password, profile.domain)
                    smb3 || unsigned -> AuthenticationContext.guest()
                    else -> AuthenticationContext.anonymous()
                }
                val session = try {
                    connection.authenticate(auth)
                } finally {
                    auth.password.fill('\u0000')
                }
                if (!profile.guest && (session.isGuest || session.isAnonymous)) {
                    throw StorageError(ErrorCode.SMB_GUEST_ONLY)
                }
                val tree = session.connectShare(profile.share) as? DiskShare
                    ?: throw StorageError(ErrorCode.SMB_NOT_DISK_SHARE)
                // Keep all path resolution inside this tree, including server-reported symlinks.
                val disk = DiskShare(tree.smbPath, tree.treeConnect, PathResolver.LOCAL)
                return SmbStorage(profile, client, sockets, connection, disk)
            } catch (e: Throwable) {
                client.close()
                // A share or server that requires encryption refuses clients that did not offer it. With
                // the offer SMBJ encrypts ordinary shares as well, which slows them down.
                if (!mayEncrypt || (e as? SMBApiException)?.status != NtStatus.STATUS_ACCESS_DENIED) throw e
                return try {
                    open(profile, password, encrypt = true)
                } catch (_: Exception) {
                    throw e
                }
            }
        }
    }

    override fun close() = client.close()

    private fun entry(at: Location, attributes: Long, size: Long, modified: FileTime): Entry {
        if (attributes and FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT.value != 0L) {
            throw StorageError(ErrorCode.SMB_UNSUPPORTED_LINK)
        }
        val directory = attributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L
        return Entry(at, directory, if (directory) 0 else size, modified.toEpochMillis())
    }

    override fun stat(path: Location): Entry? = smb {
        try {
            val info = disk.getFileInformation(profile.path(path, allowRoot = true))
            val basic = info.basicInformation
            entry(path, basic.fileAttributes, info.standardInformation.endOfFile, basic.lastWriteTime)
        } catch (e: SMBApiException) {
            when (e.status) {
                NtStatus.STATUS_OBJECT_NAME_NOT_FOUND, NtStatus.STATUS_OBJECT_PATH_NOT_FOUND,
                NtStatus.STATUS_NO_SUCH_FILE -> null
                else -> throw e
            }
        }
    }

    override fun scan(folder: Location, checkpoint: () -> Unit, visit: (Entry) -> Unit) = smb {
        val rights = setOf(AccessMask.FILE_LIST_DIRECTORY, AccessMask.FILE_READ_ATTRIBUTES, AccessMask.FILE_READ_EA)
        disk.openDirectory(profile.path(folder, allowRoot = true), rights, null, SMB2ShareAccess.ALL, FILE_OPEN, null)
            .use { directory ->
                for (info in directory) {
                    if (info.fileName == "." || info.fileName == "..") continue
                    val at = folder.child(info.fileName)
                    profile.path(at)
                    visit(entry(at, info.fileAttributes, info.endOfFile, info.lastWriteTime))
                }
            }
    }

    override fun canSeek(file: Location) = file.source == id && !file.root

    override fun openReader(file: Location): RangeReader = openFile(file)

    private fun openFile(at: Location) = smb {
        val handle = disk.openFile(profile.path(at), setOf(AccessMask.GENERIC_READ),
            null, SMB2ShareAccess.ALL, FILE_OPEN, null)
        try {
            val file = object : RangeReader(handle.fileInformation.standardInformation.endOfFile) {
                override fun fetch(offset: Long, buffer: ByteArray, start: Int, length: Int) = smb {
                    // SMBJ asks for less if the server does not allow as much at once.
                    handle.read(buffer, offset, start, minOf(length, ReadAhead.BLOCK))
                }

                override fun release() = smb { handle.close() }
            }
            val basic = handle.fileInformation.basicInformation
            ReadAhead(file, parallel = 4).apply {
                entry = entry(at, basic.fileAttributes, size, basic.lastWriteTime)
            }
        } catch (e: Throwable) {
            handle.close()
            throw e
        }
    }

    override fun read(file: Location): InputStream = openReader(file)

    override fun create(file: Location): OutputStream = smb {
        val handle = disk.openFile(profile.path(file), setOf(AccessMask.GENERIC_WRITE),
            null, SMB2ShareAccess.ALL, FILE_CREATE, null)
        object : OutputStream() {
            private val output = handle.outputStream
            override fun write(b: Int) = smb { output.write(b) }
            override fun write(b: ByteArray, off: Int, len: Int) = smb { output.write(b, off, len) }
            override fun flush() = smb { output.flush() }
            override fun close() = smb { handle.use { output.close() } }
        }
    }

    override fun mkdir(folder: Location) = smb { disk.mkdir(profile.path(folder)) }

    override fun delete(item: Location) = smb {
        disk.open(profile.path(item), setOf(AccessMask.DELETE), null, SMB2ShareAccess.ALL, FILE_OPEN, null)
            .use { it.deleteOnClose() }
    }

    override fun move(from: Location, to: Location) = rename(from, to, false)
    override fun replace(temp: Location, to: Location) = rename(temp, to, true)

    private fun rename(from: Location, to: Location, replace: Boolean) = smb {
        val destination = profile.path(to)
        disk.open(profile.path(from), setOf(AccessMask.DELETE), null, SMB2ShareAccess.ALL, FILE_OPEN, null)
            .use { it.rename(destination, replace) }
    }

    override fun setModified(item: Location, millis: Long) = smb {
        val keep = FileBasicInformation.DONT_SET
        disk.setFileInformation(profile.path(item),
            FileBasicInformation(keep, keep, FileTime.ofEpochMillis(millis), keep, 0))
    }
}

/** Never include raw endpoint, login details or server messages in user-facing errors. */
private inline fun <T> smb(lost: ErrorCode = ErrorCode.CONNECTION_LOST, block: () -> T): T = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: StorageError) {
    throw e
} catch (_: SMB2GuestSigningRequiredException) {
    throw StorageError(ErrorCode.SMB_GUEST_SIGNING)
} catch (e: SMBApiException) {
    if (e.status in gone) throw ConnectionLost(ErrorCode.CONNECTION_LOST, Protocol.SMB.title)
    throw StorageError(when (e.status) {
        NtStatus.STATUS_LOGON_FAILURE -> ErrorCode.SMB_LOGON_FAILURE
        NtStatus.STATUS_ACCESS_DENIED -> ErrorCode.SMB_ACCESS_DENIED
        NtStatus.STATUS_BAD_NETWORK_NAME -> ErrorCode.SMB_SHARE_NOT_FOUND
        NtStatus.STATUS_OBJECT_NAME_COLLISION -> ErrorCode.SMB_NAME_COLLISION
        NtStatus.STATUS_SHARING_VIOLATION -> ErrorCode.SMB_SHARING_VIOLATION
        NtStatus.STATUS_DISK_FULL -> ErrorCode.SMB_DISK_FULL
        else -> ErrorCode.SMB_OPERATION_FAILED
    })
} catch (_: IOException) {
    throw ConnectionLost(lost, Protocol.SMB.title)
} catch (_: SMBRuntimeException) {
    throw ConnectionLost(lost, Protocol.SMB.title)
} catch (_: Exception) {
    throw StorageError(ErrorCode.SMB_OPERATION_FAILED)
}

/** The server has forgotten us. */
private val gone = setOf(
    NtStatus.STATUS_NETWORK_NAME_DELETED, NtStatus.STATUS_USER_SESSION_DELETED, NtStatus.STATUS_NETWORK_SESSION_EXPIRED,
    NtStatus.STATUS_CONNECTION_DISCONNECTED, NtStatus.STATUS_CONNECTION_RESET,
)
