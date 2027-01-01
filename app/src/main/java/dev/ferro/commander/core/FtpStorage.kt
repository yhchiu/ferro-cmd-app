package dev.ferro.commander.core

import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPFile
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.parser.DefaultFTPFileEntryParserFactory
import org.apache.commons.net.ftp.parser.MLSxEntryParser
import org.apache.commons.net.ftp.FTPFileEntryParser
import java.io.InputStream
import java.io.OutputStream
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private val listHeader = Regex("total +[0-9]+")

internal fun readListing(
    source: InputStream, parser: FTPFileEntryParser, machine: Boolean, checkpoint: () -> Unit = {}, visit: (FTPFile) -> Unit,
) {
    val reader = java.io.InputStreamReader(source, Charsets.UTF_8.newDecoder()).buffered()
    val line = StringBuilder()
    while (true) {
        val ch = reader.read()
        if (ch < 0 || ch == 10) {
            checkpoint()
            val row = line.toString().removeSuffix("\r")
            line.setLength(0)
            if (row.isNotEmpty() && (machine || !listHeader.matches(row))) {
                val entry = parser.parseFTPEntry(row) ?: throw StorageError(ErrorCode.FTP_LISTING_UNSUPPORTED)
                if (entry.name != "." && entry.name != "..") visit(entry)
            }
            if (ch < 0) return
        } else {
            if (line.length >= 16384) throw StorageError(ErrorCode.FTP_LISTING_LINE_TOO_LONG)
            line.append(ch.toChar())
        }
    }
}

/** FTPListParseEngine normally buffers the complete response before parsing any entry. */
private class ListingClient : FTPClient() {
    fun scan(path: String, machine: Boolean, checkpoint: () -> Unit = {}, visit: (FTPFile) -> Unit) {
        val parser = if (machine) MLSxEntryParser.getInstance()
            else DefaultFTPFileEntryParserFactory().createFileEntryParser(systemType)
        if (parser is org.apache.commons.net.ftp.parser.MVSFTPEntryParser ||
            parser is org.apache.commons.net.ftp.parser.VMSFTPEntryParser) {
            throw StorageError(ErrorCode.FTP_REQUIRES_MLSD)
        }
        val socket = if (machine) _openDataConnection_("MLSD", path) else {
            if (!changeWorkingDirectory(path)) throw StorageError(ErrorCode.FTP_CWD_FAILED)
            _openDataConnection_("LIST", "-a") ?: _openDataConnection_("LIST", null)
        } ?: throw StorageError(ErrorCode.FTP_LIST_FAILED)
        try {
            socket.use { readListing(it.getInputStream(), parser, machine, checkpoint, visit) }
        } catch (e: Exception) {
            // A pending reply must never be interpreted as a later command's reply.
            runCatching { disconnect() }
            throw e
        }
        if (!completePendingCommand()) throw StorageError(ErrorCode.FTP_LIST_INCOMPLETE)
    }
}

/** One serialized metadata connection. Each in-flight RETR or STOR needs its own control socket. */
class FtpStorage private constructor(
    override val profile: RemoteProfile,
    private val password: CharArray,
) : RemoteStorage {
    private val sessions = ConcurrentHashMap.newKeySet<FTPClient>()
    @Volatile private var closed = false
    private lateinit var control: ListingClient
    private var restart = false
    private var machineListing = false
    override val supportsMove = true
    override val connected get() = !closed && control.isConnected
    override fun canSeek(file: Location) = restart && file.source == id

    companion object {
        fun connect(profile: RemoteProfile, password: CharArray): FtpStorage = Protocol.FTP.io {
            require(profile.protocol == Protocol.FTP)
            if (password.any { it == '\r' || it == '\n' || it == '\u0000' }) throw StorageError(ErrorCode.FTP_PASSWORD_INVALID_CHARS)
            val storage = FtpStorage(profile, if (profile.guest) charArrayOf() else password.copyOf())
            try {
                storage.apply {
                    control = login()
                    restart = control.hasFeature("REST", "STREAM")
                    machineListing = control.hasFeature("MLST")
                    control.changeWorkingDirectory(profile.share).verify()
                }
            } catch (e: Throwable) {
                storage.close()
                throw e
            }
        }

        private fun Boolean.verify() {
            if (!this) throw StorageError(ErrorCode.FTP_REJECTED)
        }
    }

    private fun login(): ListingClient {
        val client = ListingClient()
        sessions.add(client)
        try {
            check(!closed)
            return client.apply {
                connectTimeout = 10000
                defaultTimeout = 30000
                setDataTimeout(Duration.ofSeconds(30))
                controlEncoding = "UTF-8"
                connect(profile.host, profile.port)
                FTPReply.isPositiveCompletion(replyCode).verify()
                if (!login(if (profile.guest) "anonymous" else profile.username, String(password))) {
                    throw StorageError(ErrorCode.FTP_AUTH_FAILED)
                }
                enterLocalPassiveMode()
                setIpAddressFromPasvResponse(false)
                setUseEPSVwithIPv4(true)
                setFileType(FTP.BINARY_FILE_TYPE).verify()
                check(!closed)
            }
        } catch (e: Throwable) {
            release(client)
            throw e
        }
    }

    private fun release(client: FTPClient) {
        runCatching { client.disconnect() }
        sessions.remove(client)
    }

    override fun close() {
        closed = true
        password.fill('\u0000')
        sessions.forEach { release(it) }
    }

    private fun FTPFile.entry(at: Location) = Entry(at, isDirectory, if (isFile) size else 0, timestamp?.timeInMillis ?: 0)

    // Verify each component using the parent listing. Never traverse a reported link.
    @Synchronized override fun stat(path: Location): Entry? = Protocol.FTP.io { lookup(path, control) {} }

    private fun lookup(path: Location, client: ListingClient, checkpoint: () -> Unit): Entry? {
        profile.absolute(path)
        var entry = Entry(root, true)
        if (!path.root) for (name in path.path.split('/')) {
            check(entry.directory)
            var found: FTPFile? = null
            client.scan(profile.absolute(entry.at), machineListing, checkpoint) {
                if (it.name == name) found = it
            }
            val child = found ?: return null
            if (!child.isDirectory && !child.isFile) throw StorageError(ErrorCode.SYMLINK_OR_SPECIAL_UNSUPPORTED)
            entry = child.entry(entry.at.child(name))
        }
        return entry
    }

    override fun scan(folder: Location, checkpoint: () -> Unit, visit: (Entry) -> Unit) = Protocol.FTP.io {
        // Cancellation may leave a pending completion reply. Keep the metadata socket independent.
        val client = login()
        try {
            check(lookup(folder, client, checkpoint)?.directory == true)
            client.scan(profile.absolute(folder), machineListing, checkpoint) { visit(it.entry(folder.child(it.name))) }
        } finally {
            release(client)
        }
    }

    override fun read(file: Location) = reader(file)

    override fun openReader(file: Location): RangeReader {
        if (!canSeek(file)) throw StorageError(ErrorCode.FTP_NO_SEEK)
        return reader(file)
    }

    internal fun checkedReader(item: Entry, checkpoint: () -> Unit): RangeReader = Protocol.FTP.io {
        checkpoint()
        val client = login()
        try {
            if (lookup(item.at, client, checkpoint) != item) throw StorageError(ErrorCode.FILE_CHANGED_REFRESH)
            checkpoint()
            reader(item.at, item)
        } finally {
            release(client)
        }
    }

    private fun reader(file: Location, entry: Entry? = stat(file)): RangeReader = Protocol.FTP.io {
        check(entry != null && !entry.directory)
        object : RangeReader(entry.size) {
            private var session: FTPClient? = null
            private var input: InputStream? = null
            private var next = 0L

            override fun fetch(offset: Long, buffer: ByteArray, start: Int, length: Int) = Protocol.FTP.io {
                if (offset != next || input == null) {
                    release()
                    check(offset == 0L || restart)
                    val client = login()
                    session = client
                    client.restartOffset = offset
                    input = client.retrieveFileStream(profile.absolute(file)) ?: throw StorageError(ErrorCode.FTP_READ_FAILED)
                }
                input!!.read(buffer, start, length).also { next = offset + it }
            }

            override fun release() {
                runCatching { input?.close() }
                input = null
                session?.let { this@FtpStorage.release(it) }
                session = null
            }
        }
    }

    private fun vacant(at: Location): String {
        val path = profile.absolute(at, writable = true)
        if (stat(at) != null) throw StorageError(ErrorCode.DESTINATION_EXISTS)
        return path
    }

    private fun FTPClient.uploadFailure(): Nothing = throw StorageError(when (replyCode) {
        FTPReply.INSUFFICIENT_STORAGE, FTPReply.STORAGE_ALLOCATION_EXCEEDED -> ErrorCode.FTP_NO_SPACE
        else -> ErrorCode.FTP_UPLOAD_FAILED
    })

    @Synchronized override fun create(file: Location): OutputStream = Protocol.FTP.io {
        vacant(file)
        val temp = file.parent!!.child(".ferro-" + UUID.randomUUID() + ".tmp")
        val path = vacant(temp)
        val client = login()
        val output = try {
            client.storeFileStream(path) ?: client.uploadFailure()
        } catch (e: Exception) {
            release(client)
            throw e
        }
        object : OutputStream(), StagedUpload {
            private var finished = false
            override fun write(b: Int) = Protocol.FTP.io { output.write(b) }
            override fun write(b: ByteArray, off: Int, len: Int) = Protocol.FTP.io { output.write(b, off, len) }
            override fun close() {
                if (finished) return
                try {
                    Protocol.FTP.io {
                        output.close()
                        if (!client.completePendingCommand()) client.uploadFailure()
                        move(temp, file)
                        finished = true
                        release(client)
                    }
                } finally {
                    if (!finished) abort()
                }
            }
            override fun abort() {
                if (finished) return
                finished = true
                runCatching { output.close() }
                release(client)
                synchronized(this@FtpStorage) { runCatching { control.deleteFile(path) } }
            }
        }
    }

    @Synchronized override fun mkdir(folder: Location) = Protocol.FTP.io { control.makeDirectory(vacant(folder)).verify() }

    @Synchronized override fun delete(item: Location) = Protocol.FTP.io {
        val path = profile.absolute(item, writable = true)
        val source = checkNotNull(stat(item))
        (if (source.directory) control.removeDirectory(path) else control.deleteFile(path)).verify()
    }

    @Synchronized override fun move(from: Location, to: Location) = Protocol.FTP.io {
        checkNotNull(stat(from))
        control.rename(profile.absolute(from, writable = true), vacant(to)).verify()
    }

    @Synchronized override fun setModified(item: Location, millis: Long) {
        if (runCatching { control.hasFeature("MFMT") }.getOrDefault(false)) {
            val time = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC)
            runCatching { control.setModificationTime(profile.absolute(item, true), time.format(Instant.ofEpochMilli(millis))) }
        }
    }
}
