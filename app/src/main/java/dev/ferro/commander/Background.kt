package dev.ferro.commander

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore

/**
 * What goes on without a screen. The model with its connections lives as long as a screen needs it, or
 * another program that reads a file. Android keeps the latter running only with a service and a
 * notification. Everything but [changed] belongs to the main thread.
 */
internal object Background {
    private val main = Handler(Looper.getMainLooper())
    private val models = ViewModelStore()
    private val screens = mutableSetOf<MainActivity>()

    /** Set before anything else of the app runs. */
    lateinit var app: Context

    /** The same model as before, if something has gone on in the meantime. */
    fun attach(screen: MainActivity): CommanderModel {
        screens.add(screen)
        val factory = ViewModelProvider.AndroidViewModelFactory.getInstance(screen.application)
        return ViewModelProvider(models, factory)[CommanderModel::class.java]
    }

    fun detach(screen: MainActivity) {
        screens.remove(screen)
        if (!screen.isChangingConfigurations) update()
    }

    /** A file is offered, opened or closed. */
    fun changed(later: Long = 0) { main.postDelayed(::update, later) }

    private fun update() {
        val streams = StreamFiles.active()
        StreamService.starter.update(app, streams.isNotEmpty())
        if (screens.isEmpty() && streams.isEmpty()) models.clear()
    }
}
