package dev.ferro.commander

import android.content.Context
import android.net.Uri
import android.os.*
import android.os.storage.StorageManager
import android.widget.Toast
import android.system.ErrnoException
import android.system.OsConstants
import dev.ferro.commander.core.*
import java.io.FileNotFoundException
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Short-lived, per-file grants. No server or archive paths are encoded in the URI. */
internal object StreamFiles {
    private const val PREFIX = "stream-"
    private val grants = linkedMapOf<String, Grant>()
    private val main = Handler(Looper.getMainLooper())
    private val descriptors = mutableListOf<Grant>()

    class Grant(val source: Storage, val entry: Entry) {
        @Volatile var revoked = false
    }

    @Synchronized fun issue(source: Storage, entry: Entry): Entry {
        require(!entry.directory && source.canSeek(entry.at))
        val key = PREFIX + UUID.randomUUID()
        if (grants.size >= 16) grants.remove(grants.keys.first())
        grants[key] = Grant(source, entry)
        main.postDelayed({ synchronized(this) { grants.remove(key) } }, TimeUnit.MINUTES.toMillis(30))
        return entry.copy(at = Location(key, entry.name))
    }

    @Synchronized fun find(uri: Uri): Grant? {
        val parts = uri.pathSegments
        val key = parts.firstOrNull() ?: return null
        if (!key.startsWith(PREFIX)) return null
        val grant = grants[key] ?: throw FileNotFoundException()
        if (parts.size != 2 || parts.last() != grant.entry.name) throw FileNotFoundException()
        return grant
    }

    @Synchronized fun revoke(source: Storage) {
        // Open descriptors can outlive the short-lived URI or its place in the grant table.
        for (grant in descriptors + grants.values) {
            if (grant.source === source || (grant.source as? ArchiveStorage)?.dependsOn(source.id) == true) {
                grant.revoked = true
            }
        }
        grants.values.removeAll { it.revoked }
    }

    fun open(context: Context, grant: Grant): ParcelFileDescriptor {
        synchronized(this) {
            if (descriptors.size >= 16 || grant.revoked) throw FileNotFoundException()
            descriptors.add(grant)
        }
        val worker = HandlerThread("FerroStream")
        try {
            worker.start()
            return context.getSystemService(StorageManager::class.java).openProxyFileDescriptor(
                ParcelFileDescriptor.MODE_READ_ONLY, Callback(context.applicationContext, grant, worker), Handler(worker.looper))
        } catch (e: Exception) {
            finished(worker, grant)
            throw FileNotFoundException("Unable to create file stream")
        }
    }

    @Synchronized private fun finished(worker: HandlerThread, grant: Grant) {
        descriptors.remove(grant)
        worker.quitSafely()
    }

    private class Callback(private val app: Context, private val grant: Grant, private val worker: HandlerThread) :
        ProxyFileDescriptorCallback() {
        private var handle: RangeReader? = null
        private var reported = false
        override fun onGetSize() = grant.entry.size

        override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
            try {
                if (grant.revoked) throw FileNotFoundException()
                val entry = grant.entry
                if (offset >= entry.size || size == 0) return 0
                val reader = handle ?: run {
                    if (grant.source.stat(entry.at) != entry) throw FileNotFoundException()
                    grant.source.openReader(entry.at).also { handle = it }
                }
                if (reader.size != entry.size) throw FileNotFoundException()
                val requested = minOf(size.toLong(), entry.size - offset, data.size.toLong()).toInt()
                var total = 0
                while (total < requested) {
                    val n = reader.readAt(offset + total, data, total, requested - total)
                    if (n <= 0) throw FileNotFoundException()
                    total += n
                }
                if (grant.revoked) throw FileNotFoundException()
                return total
            } catch (_: Exception) {
                if (!reported) {
                    reported = true
                    val reason = app.localizedContext().getString(
                        if (grant.revoked) R.string.msg_stream_revoked else R.string.msg_stream_interrupted
                    )
                    main.post { Toast.makeText(app, reason, Toast.LENGTH_LONG).show() }
                }
                throw ErrnoException("read", OsConstants.EIO)
            }
        }

        override fun onRelease() {
            try { runCatching { handle?.close() } } finally { finished(worker, grant) }
        }
    }
}
