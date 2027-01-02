package dev.ferro.commander.core

import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPFile
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.parser.DefaultFTPFileEntryParserFactory
import org.apache.commons.net.ftp.parser.MLSxEntryParser
import org.apache.commons.net.ftp.FTPFileEntryParser
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.SocketTimeoutException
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
    /** The server has refused more connections. */
    @Volatile private var crowded = false
    override val supportsMove = true
    override val connected get() = !closed && control.isConnected
    override fun canSeek(file: Location) = restart && file.source == id

    companion object {
        /** Some servers say so only after the password, and with the same code as for a wrong one. */
        private val tooMany = Regex("maximum|too many", RegexOption.IGNORE_CASE)

        /** Reading this much is faster than a new connection. */
        private const val GAP = 256 * 1024L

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
                    throw StorageError(if (tooMany.containsMatchIn(replyString)) ErrorCode.FTP_REJECTED else ErrorCode.FTP_AUTH_FAILED)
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

    /** After an error of the network, nobody knows whether another answer is still to come. */
    @Synchronized private fun <T> shared(action: (ListingClient) -> T): T = Protocol.FTP.io {
        try { action(control) } catch (e: IOException) {
            if (e !is StorageError) runCatching { control.disconnect() }
            throw e
        }
    }

    // Verify each component using the parent listing. Never traverse a reported link.
    override fun stat(path: Location): Entry? = shared { lookup(path, it) {} }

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

    override fun scan(folder: Location, checkpoint: () -> Unit, visit: (Entry) -> Unit): Unit = Protocol.FTP.io {
        separately(checkpoint) { client, checked ->
            check(lookup(folder, client, checked)?.directory == true)
            var stopped: Throwable? = null
            client.scan(profile.absolute(folder), machineListing, checked) {
                // Nobody can use the shared connection before it has received everything.
                if (stopped == null) try { visit(it.entry(folder.child(it.name))) } catch (e: Throwable) {
                    if (client !== control) throw e
                    stopped = e
                }
            }
            stopped?.let { throw it }
        }
    }

    /**
     * Cancellation may leave a pending completion reply. Keep the metadata socket independent, unless the
     * server does not want another connection. Then cancelling has to wait.
     */
    private fun <T> separately(checkpoint: () -> Unit, action: (ListingClient, () -> Unit) -> T): T {
        val client = try { login() } catch (e: Exception) {
            if (!connected) throw e
            return shared { action(it) {} }.also { checkpoint() }
        }
        try {
            return action(client, checkpoint)
        } finally {
            release(client)
        }
    }

    override fun read(file: Location) = reader(file)

    override fun openReader(file: Location): RangeReader {
        if (!canSeek(file)) throw StorageError(ErrorCode.FTP_NO_SEEK)
        return reader(file)
    }

    override fun probe() {
        shared { if (!it.sendNoOp()) throw StorageError(ErrorCode.FTP_REJECTED) }
    }

    override fun openInput(item: Entry, checkpoint: () -> Unit) = openChecked(item, checkpoint)

    override fun openChecked(item: Entry, checkpoint: () -> Unit): RangeReader = Protocol.FTP.io {
        checkpoint()
        val now = separately(checkpoint) { client, checked -> lookup(item.at, client, checked) }
        if (now != item) throw StorageError(ErrorCode.FILE_CHANGED_REFRESH)
        checkpoint()
        reader(item.at, item)
    }

    private fun reader(file: Location, entry: Entry? = stat(file)): RangeReader = Protocol.FTP.io {
        check(entry != null && !entry.directory)
        FtpReader(profile.absolute(file), entry).apply { this.entry = entry }
    }

    /**
     * FTP sends a file from some place to its end, and another place needs another connection. So keep
     * two of them for programs that read at two places in turn, and read on to a place not far ahead.
     */
    private inner class FtpReader(private val path: String, private val opened: Entry) : RangeReader(opened.size) {
        private inner class Transfer(private val session: FTPClient, private val input: InputStream, var next: Long) {
            /** -1 if the server has ended it. */
            fun read(offset: Long, buffer: ByteArray, start: Int, length: Int): Int {
                try {
                    while (next < offset) {
                        val count = input.read(skipped, 0, minOf(skipped.size.toLong(), offset - next).toInt())
                        if (count < 0) return -1
                        next += count
                    }
                    return input.read(buffer, start, length).also { next += it }
                } catch (e: SocketTimeoutException) {
                    throw e
                } catch (_: IOException) {
                    return -1
                }
            }

            fun end() {
                runCatching { input.close() }
                release(session)
            }
        }

        /** The one used last comes last. */
        private val transfers = ArrayDeque<Transfer>()
        private val skipped = ByteArray(16 * 1024)
        private var time: String? = null

        override fun fetch(offset: Long, buffer: ByteArray, start: Int, length: Int) = Protocol.FTP.io {
            trim(if (crowded) 1 else 2)
            // A transfer may be over. Servers do not wait forever for somebody who has paused.
            goOn(offset, buffer, start, length) ?: open(offset).let {
                transfers.add(it)
                it.read(offset, buffer, start, length)
            }
        }

        private fun goOn(offset: Long, buffer: ByteArray, start: Int, length: Int): Int? {
            val near = transfers.filter { offset - it.next in 0..GAP }.minByOrNull { offset - it.next } ?: return null
            transfers.remove(near)
            val count = near.read(offset, buffer, start, length)
            if (count > 0) transfers.add(near) else near.end()
            return count.takeIf { it > 0 }
        }

        private fun open(offset: Long): Transfer {
            check(offset == 0L || restart)
            var tries = 0
            while (true) {
                val client = connect()
                var later = false
                try {
                    verify(client)
                    client.restartOffset = offset
                    client.retrieveFileStream(path)?.let { return Transfer(client, it, offset) }
                    later = !FTPReply.isNegativePermanent(client.replyCode)
                    throw StorageError(ErrorCode.FTP_READ_FAILED)
                } catch (e: Throwable) {
                    release(client)
                    if (!later || ++tries == 4) throw e
                }
                // The server accepts the connection, but has no room for what it should send.
                if (transfers.isNotEmpty()) {
                    trim(0)
                    crowded = true
                }
                Thread.sleep(300)
            }
        }

        /** Ends those that were not used for the longest time. */
        private fun trim(count: Int) { while (transfers.size > count) transfers.removeFirst().end() }

        private fun connect(): FTPClient {
            trim(if (crowded) 0 else 1)
            return if (crowded) again() else try {
                login()
            } catch (e: Exception) {
                // Maybe the server does not want that many connections from one place.
                if (transfers.isEmpty() || (e as? StorageError)?.code == ErrorCode.FTP_AUTH_FAILED) throw e
                transfers.removeFirst().end()
                again().also { crowded = true }
            }
        }

        /** The server may need a moment to see that a connection has ended. */
        private fun again(): FTPClient {
            repeat(2) {
                try { return login() } catch (_: Exception) { Thread.sleep(300) }
            }
            return login()
        }

        /** Another file may have taken the place of this one, even with the same size. */
        private fun verify(client: FTPClient) {
            val same = if (machineListing) client.mlistFile(path)?.entry(opened.at) == opened else {
                val now = client.getModificationTime(path)
                val before = time ?: now.also { time = it }
                now == before && (client.getSize(path) ?: "$size") == "$size"
            }
            if (!same) throw StorageError(ErrorCode.FILE_CHANGED_REFRESH)
        }

        override fun release() {
            transfers.forEach { it.end() }
            transfers.clear()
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

    override fun mkdir(folder: Location) = shared { it.makeDirectory(vacant(folder)).verify() }

    override fun delete(item: Location) = shared {
        val path = profile.absolute(item, writable = true)
        val source = checkNotNull(stat(item))
        (if (source.directory) it.removeDirectory(path) else it.deleteFile(path)).verify()
    }

    override fun move(from: Location, to: Location) = shared {
        checkNotNull(stat(from))
        it.rename(profile.absolute(from, writable = true), vacant(to)).verify()
    }

    @Synchronized override fun setModified(item: Location, millis: Long) {
        if (runCatching { control.hasFeature("MFMT") }.getOrDefault(false)) {
            val time = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC)
            runCatching { control.setModificationTime(profile.absolute(item, true), time.format(Instant.ofEpochMilli(millis))) }
        }
    }
}
