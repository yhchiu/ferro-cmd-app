package dev.ferro.commander

import android.Manifest.permission.POST_NOTIFICATIONS
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import kotlinx.coroutines.CompletableDeferred

/** From Android 13 people decide whether an app may show notifications. Everything works without them, too. */
class NotificationPermission(private val context: Context) {
    internal var launch: () -> Unit = {}
    internal var answer: CompletableDeferred<Unit>? = null

    /** Asks once, when there is something to show for the first time, and waits for the answer. */
    suspend fun ask() {
        val prefs = context.getSharedPreferences("browser", 0)
        if (Build.VERSION.SDK_INT < 33 || prefs.getBoolean(ASKED, false) ||
            context.checkSelfPermission(POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        prefs.edit { putBoolean(ASKED, true) }
        answer = CompletableDeferred()
        launch()
        answer?.await()
        // Shown at last, if something is going on already.
        Background.changed()
    }

    private companion object { const val ASKED = "askedForNotifications" }
}

@Composable fun rememberNotificationPermission(): NotificationPermission {
    val context = LocalContext.current
    val permission = remember(context) { NotificationPermission(context) }
    val launcher = rememberLauncherForActivityResult(RequestPermission()) { permission.answer?.complete(Unit) }
    permission.launch = { launcher.launch(POST_NOTIFICATIONS) }
    return permission
}
