package dev.ferro.commander

import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.*
import android.os.storage.StorageManager
import android.widget.Toast
import android.system.ErrnoException
import android.system.OsConstants
import dev.ferro.commander.core.*
import java.io.FileNotFoundException
import java.util.WeakHashMap

/** Why another app gets no more data. */
internal fun describeStreamEnd(e: Exception): UiText = when {
    e is StreamGrants.Refused -> UiText.Resource(when (e.end) {
        StreamGrants.End.Expired -> R.string.msg_stream_expired
        StreamGrants.End.Disconnected -> R.string.msg_stream_revoked
        StreamGrants.End.Stopped -> R.string.msg_stream_stopped
        StreamGrants.End.TooMany -> R.string.msg_stream_too_many
    })
    e is ConnectionLost || e !is StorageError -> UiText.Resource(R.string.msg_stream_interrupted)
    e.code == ErrorCode.FILE_CHANGED_REFRESH || e.code == ErrorCode.FILE_LENGTH_CHANGED ->
        UiText.Resource(R.string.msg_stream_changed)
    else -> describeUiText(e)
}

/** Lets other apps read [StreamGrants] through file descriptors. */
internal object StreamFiles {
    private val grants = StreamGrants(SystemClock::uptimeMillis)
    private val main = Handler(Looper.getMainLooper())

    fun issue(source: Storage, entry: Entry): Entry = grants.issue(source, entry).also {
        changed()
        Background.changed(StreamGrants.START + 1)
    }

    private fun changed() {
        Background.changed()
        // An expired grant is refused in any case. Do not keep its source in memory until the next one.
        main.postDelayed(grants::expire, StreamGrants.LIFETIME + 1)
    }

    /** Whether [entry] came from [issue]. */
    fun issued(entry: Entry) = entry.at.source.startsWith(StreamGrants.PREFIX)
    /** What other programs read, or will in a moment. */
    fun active() = grants.active()
    /** See [StreamGrants.unused]. */
    fun unused(issued: Entry) = grants.unused(issued.at.source)

    fun find(uri: Uri): StreamGrants.Grant? = explained { grants.find(uri.pathSegments) }
    fun revoke(source: Storage) = grants.revoke(source).also { Background.changed() }
    fun stop() = grants.revoke().also { Background.changed() }

    fun open(context: Context, grant: StreamGrants.Grant): ParcelFileDescriptor {
        val stream = explained { grants.open(grant) }
        val worker = HandlerThread("FerroStream")
        try {
            worker.start()
            return context.getSystemService(StorageManager::class.java).openProxyFileDescriptor(
                ParcelFileDescriptor.MODE_READ_ONLY, Callback(stream, worker), Handler(worker.looper)
            ).also { Background.changed() }
        } catch (e: Exception) {
            stream.close()
            worker.quitSafely()
            throw FileNotFoundException("Unable to create file stream")
        }
    }

    /** The other program only learns that it does not work. */
    private inline fun <T> explained(action: () -> T): T = try { action() } catch (e: StreamGrants.Refused) {
        tell(describeStreamEnd(e))
        throw e
    }

    private var told: UiText? = null
    private var toldAt = 0L

    private fun tell(what: UiText) {
        main.post {
            // Players ask for the name, the type and the content.
            val now = SystemClock.uptimeMillis()
            if (what == told && now - toldAt < 5000) return@post
            told = what
            toldAt = now
            val app = Background.app
            Toast.makeText(app, what.resolve(app.localizedContext()), Toast.LENGTH_LONG).show()
            // Android does not show it over other apps if this one may not show notifications.
            if (!app.getSystemService(NotificationManager::class.java).areNotificationsEnabled()) Background.model?.notify(what)
        }
    }

    /** Players open a file several times, and should not repeat it each time. */
    private val waiting = WeakHashMap<StreamGrants.Grant, Unit>()

    private class Callback(
        private val stream: StreamGrants.Opened, private val worker: HandlerThread,
    ) : ProxyFileDescriptorCallback() {
        private var reported = false
        private val explain = Runnable {
            if (ReconnectingStorage.interrupted(stream.grant.source) && waiting.put(stream.grant, Unit) == null) {
                tell(UiText.Resource(R.string.msg_connection_retrying))
            }
        }

        override fun onGetSize() = stream.size

        override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
            main.postDelayed(explain, 3000)
            try {
                return stream.read(offset, data, size)
            } catch (e: Exception) {
                if (!reported) {
                    reported = true
                    tell(describeStreamEnd(e))
                }
                throw ErrnoException("read", OsConstants.EIO)
            } finally {
                main.removeCallbacks(explain)
            }
        }

        override fun onRelease() {
            try { runCatching { stream.close() } } finally {
                worker.quitSafely()
                changed()
                Background.changed(StreamGrants.PAUSE + 1)
            }
        }
    }
}
