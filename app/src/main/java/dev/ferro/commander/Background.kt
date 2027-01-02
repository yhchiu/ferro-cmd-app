package dev.ferro.commander

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore

/**
 * What goes on without a screen. The model with its connections lives as long as somebody needs it: a
 * screen, another program that reads a file, or an operation that has not finished. Android keeps the
 * latter two running only with a service and a notification. Everything but [changed] belongs to the
 * main thread.
 */
internal object Background {
    private val main = Handler(Looper.getMainLooper())
    private val models = ViewModelStore()
    var model: CommanderModel? = null
        private set
    private val screens = mutableSetOf<MainActivity>()

    /** Set before anything else of the app runs. */
    lateinit var app: Context

    private val visible get() = screens.any { it.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) }

    /** The same model as before, if something has gone on in the meantime. */
    fun attach(screen: MainActivity): CommanderModel {
        screens.add(screen)
        val factory = ViewModelProvider.AndroidViewModelFactory.getInstance(screen.application)
        return ViewModelProvider(models, factory)[CommanderModel::class.java].also { model = it }
    }

    fun detach(screen: MainActivity) {
        screens.remove(screen)
        if (!screen.isChangingConfigurations) update()
    }

    fun shown() {
        Notices.cancel(app, Notices.FINISHED)
        update()
    }

    /** A file is offered, opened or closed, an operation goes on, or it has to wait for somebody. */
    fun changed(later: Long = 0) { main.postDelayed(::update, later) }

    private fun update() {
        val streams = StreamFiles.active().isNotEmpty()
        StreamService.starter.update(app, streams)
        val model = model ?: return
        TransferService.starter.update(app, model.lasting)
        val title = model.work?.title.takeIf { model.undecided && !visible }
        if (title != null) Notices.question(app, title) else Notices.cancel(app, Notices.QUESTION)
        if (screens.isEmpty() && !streams && model.work == null && model.fileRequest == null) {
            this.model = null
            models.clear()
        }
    }

    /** Nobody was there to see it. */
    fun finished(title: UiText, result: UiText) { if (!visible) Notices.finished(app, title, result) }
}
