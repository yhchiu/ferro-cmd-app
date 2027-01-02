package dev.ferro.commander

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import androidx.annotation.StringRes

/** The notifications of Android, and not the messages on the screen of the app. */
internal object Notices {
    const val STREAMS = "streams"

    fun builder(context: Context, channel: String, @StringRes name: Int): Notification.Builder {
        // Again each time, because the language can change.
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel, context.localizedContext().getString(name), NotificationManager.IMPORTANCE_LOW)
        )
        // Like the icon on the home screen: what is open already comes back.
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
        return Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(open?.let { PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE) })
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
    }
}
