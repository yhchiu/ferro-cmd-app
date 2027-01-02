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

/** Lets other apps read [StreamGrants] through file descriptors. */
internal object StreamFiles {
    private val grants = StreamGrants(SystemClock::uptimeMillis)
    private val main = Handler(Looper.getMainLooper())

    fun issue(source: Storage, entry: Entry): Entry {
        // An expired grant is refused in any case. Do not keep its source in memory until the next one.
        main.postDelayed(grants::expire, StreamGrants.LIFETIME)
        return grants.issue(source, entry).also {
            Background.changed()
            Background.changed(StreamGrants.START + 1)
        }
    }

    /** Whether [entry] came from [issue]. */
    fun issued(entry: Entry) = entry.at.source.startsWith(StreamGrants.PREFIX)
    /** What other programs read, or will in a moment. */
    fun active() = grants.active()

    fun find(uri: Uri) = grants.find(uri.pathSegments)
    fun revoke(source: Storage) = grants.revoke(source).also { Background.changed() }
    fun stop() = grants.revoke().also { Background.changed() }

    fun open(context: Context, grant: StreamGrants.Grant): ParcelFileDescriptor {
        val stream = grants.open(grant)
        val worker = HandlerThread("FerroStream")
        try {
            worker.start()
            return context.getSystemService(StorageManager::class.java).openProxyFileDescriptor(
                ParcelFileDescriptor.MODE_READ_ONLY, Callback(context.applicationContext, stream, worker), Handler(worker.looper)
            ).also { Background.changed() }
        } catch (e: Exception) {
            stream.close()
            worker.quitSafely()
            throw FileNotFoundException("Unable to create file stream")
        }
    }

    private class Callback(
        private val app: Context, private val stream: StreamGrants.Opened, private val worker: HandlerThread,
    ) : ProxyFileDescriptorCallback() {
        private var reported = false
        override fun onGetSize() = stream.size

        override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
            try {
                return stream.read(offset, data, size)
            } catch (_: Exception) {
                if (!reported) {
                    reported = true
                    val reason = app.localizedContext().getString(
                        if (stream.revoked) R.string.msg_stream_revoked else R.string.msg_stream_interrupted
                    )
                    main.post { Toast.makeText(app, reason, Toast.LENGTH_LONG).show() }
                }
                throw ErrnoException("read", OsConstants.EIO)
            }
        }

        override fun onRelease() {
            try { runCatching { stream.close() } } finally {
                worker.quitSafely()
                Background.changed(StreamGrants.PAUSE + 1)
            }
        }
    }
}
