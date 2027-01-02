package dev.ferro.commander.core

import java.io.FileNotFoundException
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Per-file grants for other programs. No server or archive paths are in their addresses. */
internal class StreamGrants(private val millis: () -> Long) {
    /** Why an address does not work, or no longer. */
    enum class End { Expired, Disconnected, Stopped, TooMany }
    class Refused(val end: End) : FileNotFoundException()

    class Grant internal constructor(val source: Storage, val entry: Entry, internal val issued: Long) {
        @Volatile internal var used = issued
        internal var opened: Long? = null
        internal var bytes = 0L
        @Volatile var end: End? = null
            internal set
    }

    /** What one program reads. It outlives the place in the table of its grant. */
    inner class Opened internal constructor(val grant: Grant) : AutoCloseable {
        private val file = StreamedFile(grant.source, grant.entry)
        private var bytes = 0L
        val size get() = grant.entry.size

        fun read(offset: Long, buffer: ByteArray, length: Int): Int {
            check()
            val total = file.read(offset, buffer, length)
            check()
            bytes += total
            return total
        }

        private fun check() { grant.end?.let { throw Refused(it) } }

        override fun close() {
            try { file.close() } finally {
                synchronized(this@StreamGrants) {
                    opened.remove(grant)
                    grant.used = millis()
                    grant.bytes += bytes
                }
            }
        }
    }

    private val grants = linkedMapOf<String, Grant>()
    private val opened = mutableListOf<Grant>()
    /** Programs may still ask for these. */
    private val ended = object : LinkedHashMap<String, End>() {
        override fun removeEldestEntry(eldest: Map.Entry<String, End>) = size > 64
    }

    private fun remove(why: (Grant) -> End?) = grants.entries.removeAll { (key, grant) ->
        why(grant)?.also { ended[key] = it } != null
    }

    /** An entry whose location is the address to hand out. */
    @Synchronized fun issue(source: Storage, entry: Entry): Entry {
        require(!entry.directory && source.canSeek(entry.at))
        expire()
        if (grants.size >= LIMIT) {
            val oldest = (grants.values - opened.toSet()).minByOrNull { it.used } ?: grants.values.first()
            remove { if (it === oldest) End.Expired else null }
        }
        val key = PREFIX + UUID.randomUUID()
        grants[key] = Grant(source, entry, millis())
        return entry.copy(at = Location(key, entry.name))
    }

    /** Null if [path] is not one of these addresses at all. */
    @Synchronized fun find(path: List<String>): Grant? {
        val key = path.firstOrNull() ?: return null
        if (!key.startsWith(PREFIX)) return null
        expire()
        val grant = grants[key] ?: throw ended[key]?.let(::Refused) ?: FileNotFoundException()
        if (path.size != 2 || path.last() != grant.entry.name) throw FileNotFoundException()
        return grant
    }

    @Synchronized fun expire() {
        val now = millis()
        remove { if (it !in opened && now - it.used >= LIFETIME) End.Expired else null }
    }

    /**
     * What another program reads, or will in a moment: many players open a file, close it, and open it
     * again before they start.
     */
    @Synchronized fun active(): List<Grant> {
        val now = millis()
        return opened.filter { it.end == null }.distinct() + grants.values.filter {
            it !in opened && now - it.used < if (it.opened != null) PAUSE else START
        }
    }

    /** Everything without a [source]. */
    @Synchronized fun revoke(source: Storage? = null) {
        // What is open can outlive its grant.
        for (grant in opened + grants.values) {
            if (source == null) grant.end = End.Stopped
            else if (grant.source === source || (grant.source as? ArchiveStorage)?.dependsOn(source.id) == true) {
                grant.end = End.Disconnected
            }
        }
        remove { it.end }
    }

    @Synchronized fun open(grant: Grant): Opened {
        grant.end?.let { throw Refused(it) }
        if (opened.size >= LIMIT) throw Refused(End.TooMany)
        if (grant.opened == null) grant.opened = millis()
        return Opened(grant).also { opened.add(grant) }
    }

    /**
     * Whether a program had no use for the file behind this address: it has not opened it at all, or closed
     * it after a moment without having read all of it. Null while it is open.
     */
    @Synchronized fun unused(key: String): Boolean? {
        val grant = grants[key] ?: return false
        if (grant in opened) return null
        return grant.used - (grant.opened ?: return true) < MOMENT && grant.bytes < grant.entry.size
    }

    companion object {
        const val PREFIX = "stream-"
        const val LIMIT = 16
        /** After it was used last. */
        val LIFETIME = TimeUnit.MINUTES.toMillis(30)
        /** To choose a program and wait until it has opened the file. */
        val START = TimeUnit.MINUTES.toMillis(1)
        val PAUSE = TimeUnit.SECONDS.toMillis(15)
        private val MOMENT = TimeUnit.SECONDS.toMillis(5)
    }
}
