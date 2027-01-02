package dev.ferro.commander

import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import dev.ferro.commander.core.*
import java.io.FileNotFoundException
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** What goes on without a screen of the app. [PlaybackTest] does it with a video. */
class BackgroundTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = java.nio.file.Files.createTempDirectory(app.cacheDir.toPath(), "background").toFile()
    private val disk = LocalStorage("disk", "Somewhere", dir)
    private val item by lazy {
        val at = disk.root.child("film.mkv")
        disk.resolve(at).writeBytes(ByteArray(300_000))
        disk.stat(at)!!
    }

    @After fun clean() {
        StreamFiles.stop()
        dir.deleteRecursively()
    }

    private fun launch() = ActivityScenario.launch(MainActivity::class.java)
    private fun model(scenario: ActivityScenario<MainActivity>): CommanderModel {
        lateinit var model: CommanderModel
        scenario.onActivity { model = it.model }
        return model
    }
    private fun open(at: android.net.Uri): ParcelFileDescriptor = app.contentResolver.openFileDescriptor(at, "r")!!
    private fun read(file: ParcelFileDescriptor) = Os.pread(file.fileDescriptor, ByteArray(100), 0, 100, 200_000)

    @Test fun theServiceRunsAsLongAsTheFileIsOpen() = launch().use {
        val uri = app.readUri(StreamFiles.issue(disk, item))
        await("starts") { service() }
        // Otherwise nobody has allowed notifications, which must not matter.
        if (Build.VERSION.SDK_INT < 33) await("is shown") {
            val shown = app.getSystemService(NotificationManager::class.java).activeNotifications.singleOrNull()?.notification
            shown != null && shown.extras.getString("android.title") == "film.mkv" &&
                shown.extras.getString("android.text") == "Somewhere" && shown.actions.size == 1
        }
        open(uri).use { assertEquals(100, read(it)) }
        Thread.sleep(3000)
        assertTrue("players close a file and open it again", service())
        val file = open(uri)
        Thread.sleep(StreamGrants.PAUSE + 2000)
        assertTrue("still open", service())
        file.close()
        await("ends", StreamGrants.PAUSE + 10_000) { !service() }
        open(uri).use { assertEquals("The address still works", 100, read(it)) }
    }

    @Test fun stoppingEndsWhatIsOpen(): Unit = launch().use {
        val uri = app.readUri(StreamFiles.issue(disk, item))
        open(uri).use { file ->
            assertEquals(100, read(file))
            await("starts") { service() }
            stop()
            await("ends") { !service() }
            // The system may still know some pages.
            assertThrows(ErrnoException::class.java) { Os.pread(file.fileDescriptor, ByteArray(100), 0, 100, 0) }
        }
        assertThrows(FileNotFoundException::class.java) { open(uri).close() }
    }

    @Test fun theModelLivesAsLongAsSomebodyNeedsIt() {
        val first = launch().use { scenario ->
            val model = model(scenario)
            scenario.recreate()
            assertSame("after turning the screen", model, model(scenario))
            StreamFiles.issue(disk, item)
            model
        }
        Thread.sleep(1000)
        launch().use { assertSame("while a file is open", first, model(it)) }
        StreamFiles.stop()
        Thread.sleep(1000)
        launch().use { assertNotSame("nothing was going on", first, model(it)) }
    }

    companion object {
        private val app = InstrumentationRegistry.getInstrumentation().targetContext

        fun await(what: String, millis: Long = 10_000, condition: () -> Boolean) {
            val end = SystemClock.uptimeMillis() + millis
            while (!condition()) {
                assertTrue(what, SystemClock.uptimeMillis() < end)
                Thread.sleep(100)
            }
        }

        /** Whether Android counts the app among those that do something for the user. */
        @Suppress("DEPRECATION") // Still right for the own services.
        fun service(type: Class<*> = StreamService::class.java) = app.getSystemService(ActivityManager::class.java)
            .getRunningServices(100).any { it.service.className == type.name && it.foreground }

        /** The button of the notification, which is not shown to everybody. */
        fun stop(type: Class<*> = StreamService::class.java) {
            app.startService(Intent(app, type).setAction(BackgroundService.STOP))
        }
    }
}
