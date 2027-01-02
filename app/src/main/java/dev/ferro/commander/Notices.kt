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
    const val TRANSFERS = "transfers"
    private const val QUESTIONS = "questions"

    // 1 and 2 belong to the services.
    const val QUESTION = 3
    const val FINISHED = 4

    private val Context.notifications get() = getSystemService(NotificationManager::class.java)
    /** Null until something is known: one of an earlier process could still be there. */
    private var asked: Boolean? = null

    fun builder(
        context: Context, channel: String, @StringRes name: Int, importance: Int = NotificationManager.IMPORTANCE_LOW,
    ): Notification.Builder {
        // Again each time, because the language can change.
        context.notifications.createNotificationChannel(
            NotificationChannel(channel, context.localizedContext().getString(name), importance)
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

    /** An operation cannot go on without an answer. */
    fun question(context: Context, title: UiText) {
        if (asked == true) return
        asked = true
        val texts = context.localizedContext()
        context.notifications.notify(QUESTION,
            builder(context, QUESTIONS, R.string.channel_questions, NotificationManager.IMPORTANCE_HIGH)
                .setContentTitle(title.resolve(texts)).setContentText(texts.getString(R.string.notice_question))
                .setAutoCancel(true).build())
    }

    fun finished(context: Context, title: UiText, result: UiText) {
        val texts = context.localizedContext()
        context.notifications.notify(FINISHED, builder(context, TRANSFERS, R.string.channel_transfers)
            .setContentTitle(title.resolve(texts)).setContentText(result.resolve(texts))
            .setShowWhen(true).setAutoCancel(true).build())
    }

    fun cancel(context: Context, id: Int) {
        if (id == QUESTION) {
            if (asked == false) return
            asked = false
        }
        context.notifications.cancel(id)
    }
}
