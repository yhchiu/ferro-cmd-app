package dev.ferro.commander.core

import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.Semaphore

/**
 * Connections for the contents of files. Each one waits for its answer, so that two of them carry twice
 * as much, and reading does not hold up browsing on [main]. They are closed when the last reader is.
 */
internal class NfsLines(private val profile: RemoteProfile, private val root: ByteArray, private val main: NfsRpc) {
    private val turns = Semaphore(LINES, true)
    private val all = mutableSetOf<NfsRpc>()
    private val idle = ArrayDeque<NfsRpc>()
    private var readers = 0
    private var refused = false
    private var closed = false
    /** What the server allows in one answer. */
    @Volatile private var most = CHUNK

    @Synchronized fun enter() { readers++ }

    @Synchronized fun leave() {
        if (--readers > 0) return
        hangUp()
        refused = false
    }

    @Synchronized fun close() {
        closed = true
        hangUp()
    }

    private fun hangUp() {
        all.forEach { it.close() }
        all.clear()
        idle.clear()
    }

    /** [action] gets a connection and the number of bytes to ask for at most. It may run again. */
    fun <T> use(action: (NfsRpc, Int) -> T): T {
        turns.acquire()
        try {
            val kept = synchronized(this) { idle.removeLastOrNull() }
            if (kept != null) try {
                return action(kept, most)
            } catch (e: IOException) {
                // Servers close what was not used for some minutes, and then all at once.
                if (kept.connected || e is StorageError || e is SocketTimeoutException) throw e
                forgetIdle()
            } finally {
                giveBack(kept)
            }
            val line = connect() ?: return action(main, CHUNK)
            try {
                return action(line, most)
            } finally {
                giveBack(line)
            }
        } finally {
            turns.release()
        }
    }

    @Synchronized private fun giveBack(line: NfsRpc) {
        if (line.connected && line in all) idle.add(line) else all.remove(line)
    }

    @Synchronized private fun forgetIdle() {
        idle.forEach { it.close() }
        all.removeAll(idle.toSet())
        idle.clear()
    }

    /** Null if the server does not want any more connections. */
    private fun connect(): NfsRpc? {
        if (synchronized(this) { refused || closed }) return null
        val line = try {
            NfsRpc(profile, profile.port, PATIENCE).also { line ->
                val before = line.patience
                line.patience = PATIENCE
                // Some accept a connection and then do not answer, so ask for something useful first.
                try { most = limit(line) } catch (e: StorageError) { if (!line.connected) throw e }
                line.patience = before
            }
        } catch (_: IOException) {
            synchronized(this) { refused = true }
            return null
        }
        return synchronized(this) {
            if (readers == 0 || closed) line.close() // Ended in the meantime.
            line.also(all::add)
        }
    }

    /** FSINFO */
    private fun limit(line: NfsRpc): Int {
        val reply = line.call(100003, 3, 19) { opaque(root) }.apply { status() }
        if (reply.flag()) reply.skipExact(84)
        return reply.readInt().toUInt().coerceIn(CHUNK.toUInt(), ReadAhead.BLOCK.toUInt()).toInt()
    }

    private companion object {
        const val LINES = 4
        const val CHUNK = 32768
        const val PATIENCE = 5000
    }
}
