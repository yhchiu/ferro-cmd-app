package dev.ferro.commander.core

import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPFile
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.parser.DefaultFTPFileEntryParserFactory
import org.apache.commons.net.ftp.parser.MLSxEntryParser
import java.io.BufferedReader
import java.io.InputStream
import java.io.OutputStream
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** FTPListParseEngine normally buffers the complete response before parsing any entry. */
private class ListingClient : FTPClient() {
    fun scan(path: String, machine: Boolean, visit: (FTPFile) -> Unit) {
        val parser = if (machine) MLSxEntryParser.getInstance()
            else DefaultFTPFileEntryParserFactory().createFileEntryParser(systemType)
        val socket = if (machine) _openDataConnection_("MLSD", path) else {
            if (!changeWorkingDirectory(path)) throw StorageError("FTP 無法進入資料夾")
            _openDataConnection_("LIST", "-a") ?: _openDataConnection_("LIST", null)
        } ?: throw StorageError("FTP 無法列出資料夾")
        socket.use {
            val reader = object : BufferedReader(it.getInputStream().reader(Charsets.UTF_8)) {
                override fun readLine(): String? = buildString {
                    while (true) {
                        val ch = read()
                        if (ch < 0 && isEmpty()) return null
                        if (ch < 0 || ch == 10) break
                        if (length >= 16384) throw StorageError("FTP 目錄記錄過長")
                        if (ch != 13) append(ch.toChar())
                    }
                }
            }
            while (true) {
                val line = parser.readNextEntry(reader) ?: break
                val entry = parser.parseFTPEntry(line) ?: continue
                if (entry.name != "." && entry.name != "..") visit(entry)
            }
        }
        if (!completePendingCommand()) throw StorageError("FTP 目錄讀取未完成")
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
            if (password.any { it == '\r' || it == '\n' || it == '\u0000' }) throw StorageError("FTP 密碼含無效字元")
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
            if (!this) throw StorageError("FTP 伺服器拒絕操作，請檢查路徑與權限")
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
                    throw StorageError("FTP 登入失敗，請檢查帳號與密碼")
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
    @Synchronized override fun stat(path: Location): Entry? = Protocol.FTP.io {
        profile.absolute(path)
        var entry = Entry(root, true)
        if (!path.root) for (name in path.path.split('/')) {
            check(entry.directory)
            var found: FTPFile? = null
            control.scan(profile.absolute(entry.at), machineListing) { if (it.name == name) found = it }
            val child = found ?: return@io null
            if (!child.isDirectory && !child.isFile) throw StorageError("不支援符號連結或特殊檔案")
            entry = child.entry(entry.at.child(name))
        }
        entry
    }

    override fun scan(folder: Location, visit: (Entry) -> Unit) = Protocol.FTP.io {
        check(stat(folder)?.directory == true)
        // Cancellation may leave a pending completion reply. Keep the metadata socket independent.
        val client = login()
        try {
            client.scan(profile.absolute(folder), machineListing) { visit(it.entry(folder.child(it.name))) }
        } finally {
            release(client)
        }
    }

    override fun read(file: Location) = reader(file)

    override fun openReader(file: Location): RangeReader {
        if (!canSeek(file)) throw StorageError("FTP 伺服器不支援定位讀取，請先複製到本機")
        return reader(file)
    }

    private fun reader(file: Location): RangeReader = Protocol.FTP.io {
        val entry = stat(file)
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
                    input = client.retrieveFileStream(profile.absolute(file)) ?: throw StorageError("FTP 無法讀取檔案")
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
        if (stat(at) != null) throw StorageError("目的地已存在")
        return path
    }

    @Synchronized override fun create(file: Location): OutputStream = Protocol.FTP.io {
        vacant(file)
        val temp = file.parent!!.child(".ferro-" + UUID.randomUUID() + ".tmp")
        val path = vacant(temp)
        val client = login()
        val output = try {
            client.storeFileStream(path) ?: throw StorageError("FTP 無法建立檔案")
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
                        client.completePendingCommand().verify()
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
