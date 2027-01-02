package dev.ferro.commander

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import dev.ferro.commander.core.ReconnectingStorage

/** Tells connections that wait for their next attempt when it is worth one. */
internal object NetworkWatch {
    private var started = false

    @Synchronized fun start(app: Context) {
        if (started) return
        app.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = ReconnectingStorage.networkReturned()
            }
        )
        started = true
    }
}
