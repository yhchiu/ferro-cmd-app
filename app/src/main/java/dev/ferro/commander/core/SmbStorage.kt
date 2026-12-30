package dev.ferro.commander.core

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msdtyp.FileTime
import com.hierynomus.mserref.NtStatus
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.msfscc.fileinformation.FileBasicInformation
import com.hierynomus.mssmb2.SMB2CreateDisposition.FILE_CREATE
import com.hierynomus.mssmb2.SMB2CreateDisposition.FILE_OPEN
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.protocol.commons.socket.ProxySocketFactory
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.paths.PathResolver
import com.hierynomus.smbj.session.SMB2GuestSigningRequiredException
import com.hierynomus.smbj.share.DiskShare
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit

/** One authenticated tree connection, shared by both panes. All calls including close run on IO. */
class SmbStorage private constructor(
    override val profile: RemoteProfile,
    private val client: SMBClient,
    private val connection: Connection,
    private val disk: DiskShare,
) : RemoteStorage {
    override val supportsMove = true
    override val supportsReplace = true
    override val ignoreCase = true
    override val connected get() = connection.isConnected && disk.isConnected

    companion object {
        fun connect(profile: RemoteProfile, password: CharArray): SmbStorage = smb {
            require(profile.protocol == Protocol.SMB)
            val config = SmbConfig.builder()
                .withSocketFactory(ProxySocketFactory(10_000))
                .withTimeout(30, TimeUnit.SECONDS)
                .withSigningRequired(!profile.guest)
                .withDfsEnabled(false)
                .build()
            val client = SMBClient(config)
            try {
                val connection = client.connect(profile.host, profile.port)
                // SMBJ uses different guest contexts for SMB 2 and SMB 3 negotiation.
                val auth = when {
                    !profile.guest -> AuthenticationContext(profile.username, password, profile.domain)
                    connection.negotiatedProtocol.dialect.isSmb3x -> AuthenticationContext.guest()
                    else -> AuthenticationContext.anonymous()
                }
                val session = try {
                    connection.authenticate(auth)
                } finally {
                    auth.password.fill('\u0000')
                }
                if (!profile.guest && (session.isGuest || session.isAnonymous)) {
                    throw StorageError("伺服器只允許訪客存取，請確認帳號或改用訪客登入")
                }
                val tree = session.connectShare(profile.share) as? DiskShare
                    ?: throw StorageError("此共享不是檔案資料夾")
                // Keep all path resolution inside this tree, including server-reported symlinks.
                val disk = DiskShare(tree.smbPath, tree.treeConnect, PathResolver.LOCAL)
                SmbStorage(profile, client, connection, disk)
            } catch (e: Throwable) {
                client.close()
                throw e
            }
        }
    }

    override fun close() = client.close()

    private fun entry(at: Location, attributes: Long, size: Long, modified: FileTime): Entry {
        if (attributes and FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT.value != 0L) {
            throw StorageError("此共享資料夾含有不支援的連結")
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

    override fun openReader(file: Location): RangeReader = smb {
        val handle = disk.openFile(profile.path(file), setOf(AccessMask.GENERIC_READ),
            null, SMB2ShareAccess.ALL, FILE_OPEN, null)
        try {
            object : RangeReader(handle.fileInformation.standardInformation.endOfFile) {
                override fun fetch(offset: Long, buffer: ByteArray, start: Int, length: Int) = smb {
                    // Direct SMB READ has no sequential stream read-ahead.
                    handle.read(buffer, offset, start, minOf(length, 64 * 1024))
                }

                override fun release() = smb { handle.close() }
            }
        } catch (e: Throwable) {
            handle.close()
            throw e
        }
    }

    // Closing an SMBJ stream alone leaves the server handle open.
    override fun read(file: Location): InputStream = smb {
        val handle = disk.openFile(profile.path(file), setOf(AccessMask.GENERIC_READ),
            null, SMB2ShareAccess.ALL, FILE_OPEN, null)
        object : InputStream() {
            private val input = handle.inputStream
            override fun read() = smb { input.read() }
            override fun read(b: ByteArray, off: Int, len: Int) = smb { input.read(b, off, len) }
            override fun close() = smb { handle.use { input.close() } }
        }
    }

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
private inline fun <T> smb(block: () -> T): T = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: StorageError) {
    throw e
} catch (_: SMB2GuestSigningRequiredException) {
    throw StorageError("無法以訪客身分建立簽署連線，請確認帳號與密碼")
} catch (e: SMBApiException) {
    throw StorageError(when (e.status) {
        NtStatus.STATUS_LOGON_FAILURE -> "登入失敗，請確認帳號、密碼與網域"
        NtStatus.STATUS_ACCESS_DENIED -> "Samba 拒絕存取，請確認登入資料與共享權限"
        NtStatus.STATUS_BAD_NETWORK_NAME -> "找不到共享資料夾，請確認共享名稱"
        NtStatus.STATUS_OBJECT_NAME_COLLISION -> "共享資料夾內已有同名項目"
        NtStatus.STATUS_SHARING_VIOLATION -> "檔案正由其他程式使用"
        NtStatus.STATUS_DISK_FULL -> "共享儲存空間不足"
        else -> "Samba 操作失敗，請確認檔案、權限或重新連線"
    })
} catch (_: Exception) {
    throw StorageError("無法連線至 Samba，請確認網路、主機、連接埠與登入資料")
}
