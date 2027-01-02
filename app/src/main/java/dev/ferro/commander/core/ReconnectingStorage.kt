package dev.ferro.commander.core

import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Logs in to one server as often as necessary. Closing it forgets the password. */
interface Login : Closeable {
    fun connect(): RemoteStorage
}

/**
 * A server to which the connection comes back. Both panes, all streams and copies share it, and so they
 * share each new attempt, too. What only reads waits for the connection and goes on, at most [patience].
 * What changes something on the server fails, because nobody knows how far it got. See ADR 0005.
 */
class ReconnectingStorage internal constructor(
    first: RemoteStorage, private val login: Login, patience: Long, pauses: List<Long>,
) : RemoteStorage {
    constructor(first: RemoteStorage, login: Login) : this(first, login, 30_000, listOf(1000, 2000, 4000, 8000))

    enum class State { Connected, Lost, Connecting, Refused, Closed }

    override val profile = first.profile
    private val patience = MILLISECONDS.toNanos(patience)
    private val pauses = pauses.map(MILLISECONDS::toNanos)
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()

    @Volatile private var server = first
    @Volatile var state = State.Connected
        private set(value) {
            if (field == value) return
            field = value
            changed.signalAll()
            listener?.invoke()
        }
    /** Called with a lock of this class, and from any thread. */
    @Volatile var listener: (() -> Unit)? = null
    private var refusal: StorageError? = null
    private var attempts = 0
    private var next = System.nanoTime()
    /** When the server has answered last. */
    @Volatile private var answered = next

    init {
        all.add(this)
        first.whenLost { lose(first) }
    }

    /** False once the server has refused the login, or after [close]. */
    override val connected get() = state != State.Refused && state != State.Closed
    override val supportsMove get() = server.supportsMove
    override val supportsReplace get() = server.supportsReplace
    override val ignoreCase get() = server.ignoreCase
    override fun canSeek(file: Location) = server.canSeek(file)

    /** Another network, or the same one again. */
    fun retryNow() = lock.withLock {
        attempts = 0
        next = System.nanoTime()
        changed.signalAll()
    }

    private fun lose(old: RemoteStorage) {
        lock.withLock {
            if (old !== server || state != State.Connected) return
            // The first attempt follows at once, but not if the last one was of no use.
            next = System.nanoTime()
            if (answered < connectedSince) next += pauses[minOf(attempts++, pauses.lastIndex)] else attempts = 0
            state = State.Lost
        }
        retire(old)
    }

    private var connectedSince = next

    /** Waits for a connection that works as far as anybody knows. */
    private fun live(until: Long, checkpoint: () -> Unit): RemoteStorage {
        while (true) {
            checkpoint()
            val current = server
            if (state == State.Connected && !current.connected) lose(current)
            lock.withLock {
                when (state) {
                    State.Connected -> return server
                    State.Closed -> throw ConnectionLost(ErrorCode.CONNECTION_LOST, profile.protocol.title)
                    State.Refused -> throw StorageError(refusal!!.detail)
                    else -> Unit
                }
                val now = System.nanoTime()
                if (now - until >= 0) throw ConnectionLost(ErrorCode.CONNECTION_LOST, profile.protocol.title)
                if (state == State.Lost && now - next >= 0) {
                    state = State.Connecting
                    threads.execute(::connect)
                }
                val turn = if (state == State.Lost) next - now else until - now
                changed.awaitNanos(minOf(turn, until - now, STEP))
            }
        }
    }

    private fun connect() {
        val result = runCatching { login.connect() }
        val fresh = result.getOrNull()
        val unused = lock.withLock {
            if (state == State.Closed) return@withLock fresh
            if (fresh != null) {
                server = fresh
                connectedSince = System.nanoTime()
                state = State.Connected
            } else {
                val error = result.exceptionOrNull() as? StorageError
                if (error?.code in refusals) {
                    refusal = error
                    state = State.Refused
                } else {
                    next = System.nanoTime() + pauses[minOf(attempts++, pauses.lastIndex)]
                    state = State.Lost
                }
            }
            null
        }
        if (unused != null) retire(unused) else fresh?.whenLost { lose(fresh) }
    }

    /** Closing a connection that no longer works can take a while. */
    private fun retire(old: Closeable) = threads.execute { runCatching { old.close() } }

    private inline fun <T> reading(
        noinline checkpoint: () -> Unit = {}, again: () -> Boolean = { true }, action: (RemoteStorage) -> T,
    ): T {
        val until = System.nanoTime() + patience
        while (true) {
            val current = live(until, checkpoint)
            try {
                return action(current).also { answered = System.nanoTime() }
            } catch (e: StorageError) {
                if (e !is ConnectionLost && current.connected) throw e
                lose(current)
                if (!again() || state == State.Closed || System.nanoTime() - until >= 0) throw e
            }
        }
    }

    /** Never twice. So find out first whether the server still answers, after it could have given up on us. */
    private inline fun <T> writing(action: (RemoteStorage) -> T): T {
        if (System.nanoTime() - answered > IDLE) reading { it.probe() }
        val current = live(System.nanoTime() + patience) {}
        try {
            return action(current).also { answered = System.nanoTime() }
        } catch (e: ConnectionLost) {
            lose(current)
            throw e
        }
    }

    private inner class Reader(
        private var from: RemoteStorage, private var open: RangeReader, private val checkpoint: () -> Unit,
    ) : RangeReader(open.size) {
        init { entry = open.entry }

        override fun fetch(offset: Long, buffer: ByteArray, start: Int, length: Int) = reading(::stillWanted) { current ->
            if (current !== from) {
                val fresh = reopen(current)
                retire(open)
                open = fresh
                from = current
                if (isClosed) release()
            }
            open.readAt(offset, buffer, start, length)
        }

        private fun reopen(current: RemoteStorage): RangeReader {
            val item = entry!!
            val fresh = try { current.openReader(item.at) } catch (e: StorageError) {
                if (e is ConnectionLost || current.stat(item.at) == item) throw e
                throw StorageError(ErrorCode.FILE_CHANGED_REFRESH)
            }
            if (fresh.entry == item) return fresh
            retire(fresh)
            throw StorageError(ErrorCode.FILE_CHANGED_REFRESH)
        }

        private fun stillWanted() {
            if (isClosed) throw StorageError(ErrorCode.READER_CLOSED)
            checkpoint()
        }

        override fun release() {
            lock.withLock { changed.signalAll() }
            if (from === server && state == State.Connected) open.close() else retire(open)
        }
    }

    private fun wrap(from: RemoteStorage, input: InputStream, checkpoint: () -> Unit = {}): InputStream =
        if (input is RangeReader && input.entry != null) Reader(from, input, checkpoint) else input

    override fun openReader(file: Location): RangeReader = reading { wrap(it, it.openReader(file)) as RangeReader }
    override fun openChecked(item: Entry, checkpoint: () -> Unit) =
        reading(checkpoint) { wrap(it, it.openChecked(item, checkpoint), checkpoint) as RangeReader }
    override fun openInput(item: Entry, checkpoint: () -> Unit) =
        reading(checkpoint) { wrap(it, it.openInput(item, checkpoint), checkpoint) }
    override fun read(file: Location) = reading { wrap(it, it.read(file)) }
    override fun stat(path: Location) = reading { it.stat(path) }
    override fun probe() = reading { it.probe() }

    override fun scan(folder: Location, checkpoint: () -> Unit, visit: (Entry) -> Unit) {
        // Nobody wants to see the first names again.
        var begun = false
        reading(checkpoint, { !begun }) { current ->
            current.scan(folder, checkpoint) {
                begun = true
                visit(it)
            }
        }
    }

    override fun create(file: Location): OutputStream = writing { it.create(file) }
    override fun mkdir(folder: Location) = writing { it.mkdir(folder) }
    override fun delete(item: Location) = writing { it.delete(item) }
    override fun move(from: Location, to: Location) = writing { it.move(from, to) }
    override fun replace(temp: Location, to: Location) = writing { it.replace(temp, to) }
    override fun setModified(item: Location, millis: Long) = writing { it.setModified(item, millis) }

    /** The end, also for everybody who is still waiting. */
    override fun close() {
        lock.withLock {
            if (state == State.Closed) return
            state = State.Closed
        }
        all.remove(this)
        login.close()
        server.close()
    }

    companion object {
        private val STEP = MILLISECONDS.toNanos(200)
        private val IDLE = MILLISECONDS.toNanos(30_000)
        /** More of these could lock the account, or tell the password to somebody else. */
        private val refusals = setOf(
            ErrorCode.SMB_LOGON_FAILURE, ErrorCode.SMB_ACCESS_DENIED, ErrorCode.SMB_GUEST_ONLY, ErrorCode.SMB_GUEST_SIGNING,
            ErrorCode.FTP_AUTH_FAILED, ErrorCode.SFTP_AUTH_FAILED, ErrorCode.SFTP_KEY_AUTH_FAILED,
            ErrorCode.SFTP_HOST_KEY_REQUIRED, ErrorCode.SFTP_HOST_KEY_MISMATCH,
        )
        private val all = ConcurrentHashMap.newKeySet<ReconnectingStorage>()
        private val threads = Executors.newCachedThreadPool { Thread(it, "FerroReconnect").apply { isDaemon = true } }

        /** Whether [source] has to wait for a connection, possibly as an archive on a server. */
        fun interrupted(source: Storage) = all.any {
            (it.state == State.Lost || it.state == State.Connecting) &&
                (it === source || (source as? ArchiveStorage)?.dependsOn(it.id) == true)
        }

        /** The system says that there is a network. */
        fun networkReturned() = all.forEach { it.retryNow() }
    }
}
