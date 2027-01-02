package dev.ferro.commander

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.annotation.StringRes
import androidx.core.app.ServiceCompat

/**
 * Keeps the process running and shows why. Only the service stops itself, after it has shown a
 * notification, because Android ends apps that start one and do not show any.
 */
abstract class BackgroundService internal constructor(
    private val id: Int, private val type: Int, private val starter: Starter,
) : Service() {
    private var shown = false
    /** Null if it is no longer needed. */
    protected abstract fun notification(): Notification?
    /** The button of the notification. */
    protected abstract fun stop()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        starter.running(this)
        if (intent?.action == STOP) stop()
        refresh()
        return START_NOT_STICKY
    }

    internal fun refresh() {
        val content = notification()
        if (content != null || !shown) try {
            ServiceCompat.startForeground(this, id, content ?: channel().build(), type)
            shown = true
        } catch (_: IllegalStateException) {
            // Not now. What it stands for goes on as long as Android lets it.
            return end()
        }
        if (content == null) end()
    }

    protected fun end() {
        starter.ended(this)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        starter.ended(this)
        super.onDestroy()
    }

    protected abstract fun channel(): Notification.Builder

    protected fun button(@StringRes label: Int): Notification.Action = Notification.Action.Builder(
        null, localizedContext().getString(label),
        PendingIntent.getService(this, 0, Intent(this, javaClass).setAction(STOP), PendingIntent.FLAG_IMMUTABLE),
    ).build()

    internal companion object { const val STOP = "stop" }

    internal class Starter(private val service: Class<out BackgroundService>) {
        private var running: BackgroundService? = null
        private var starting = false

        fun running(service: BackgroundService) {
            running = service
            starting = false
        }

        fun ended(service: BackgroundService) { if (running === service) running = null }

        fun update(app: Context, needed: Boolean) {
            running?.let { return it.refresh() }
            if (!needed || starting) return
            try {
                app.startForegroundService(Intent(app, service))
                starting = true
            } catch (_: IllegalStateException) {
                // From Android 12 only while the app is on the screen, or shortly after.
            }
        }
    }
}

/** While another program reads files of a server or an archive. */
class StreamService : BackgroundService(1, STREAMS, starter) {
    override fun stop() = StreamFiles.stop()

    override fun channel() = Notices.builder(this, Notices.STREAMS, R.string.channel_streams)

    override fun notification(): Notification? {
        val files = StreamFiles.active().ifEmpty { return null }
        val texts = localizedContext()
        return channel()
            .setContentTitle(files.singleOrNull()?.entry?.name
                ?: texts.resources.getQuantityString(R.plurals.notice_streams, files.size, files.size))
            .setContentText(files.map { it.source.label }.distinct().joinToString())
            .addAction(button(R.string.action_stop))
            .build()
    }

    internal companion object {
        private val STREAMS = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        val starter = Starter(StreamService::class.java)
    }
}
