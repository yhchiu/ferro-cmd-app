package dev.ferro.commander.core

import java.io.FileNotFoundException
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Short-lived, per-file grants for other programs. No server or archive paths are in their addresses. */
internal class StreamGrants(private val millis: () -> Long) {
    class Grant(val source: Storage, val entry: Entry, internal val expires: Long) {
        @Volatile var revoked = false
            internal set
    }

    /** What one program reads. It outlives the time and the place in the table of its grant. */
    inner class Opened internal constructor(private val grant: Grant) : AutoCloseable {
        private val file = StreamedFile(grant.source, grant.entry)
        val size get() = grant.entry.size
        val revoked get() = grant.revoked

        fun read(offset: Long, buffer: ByteArray, length: Int): Int {
            if (revoked) throw FileNotFoundException()
            val total = file.read(offset, buffer, length)
            if (revoked) throw FileNotFoundException()
            return total
        }

        override fun close() {
            try { file.close() } finally { synchronized(this@StreamGrants) { opened.remove(grant) } }
        }
    }

    private val grants = linkedMapOf<String, Grant>()
    private val opened = mutableListOf<Grant>()

    /** An entry whose location is the address to hand out. */
    @Synchronized fun issue(source: Storage, entry: Entry): Entry {
        require(!entry.directory && source.canSeek(entry.at))
        expire()
        if (grants.size >= LIMIT) grants.remove(grants.keys.first())
        val key = PREFIX + UUID.randomUUID()
        grants[key] = Grant(source, entry, millis() + LIFETIME)
        return entry.copy(at = Location(key, entry.name))
    }

    /** Null if [path] is not one of these addresses at all. */
    @Synchronized fun find(path: List<String>): Grant? {
        val key = path.firstOrNull() ?: return null
        if (!key.startsWith(PREFIX)) return null
        expire()
        val grant = grants[key] ?: throw FileNotFoundException()
        if (path.size != 2 || path.last() != grant.entry.name) throw FileNotFoundException()
        return grant
    }

    @Synchronized fun expire() {
        grants.values.removeAll { it.expires <= millis() }
    }

    @Synchronized fun revoke(source: Storage) {
        // What is open can outlive its grant.
        for (grant in opened + grants.values) {
            if (grant.source === source || (grant.source as? ArchiveStorage)?.dependsOn(source.id) == true) {
                grant.revoked = true
            }
        }
        grants.values.removeAll { it.revoked }
    }

    @Synchronized fun open(grant: Grant): Opened {
        if (opened.size >= LIMIT || grant.revoked) throw FileNotFoundException()
        return Opened(grant).also { opened.add(grant) }
    }

    companion object {
        private const val PREFIX = "stream-"
        const val LIMIT = 16
        val LIFETIME = TimeUnit.MINUTES.toMillis(30)
    }
}
