package dev.ferro.commander

import android.app.NotificationManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import dev.ferro.commander.core.*
import java.io.InputStream
import java.security.MessageDigest
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Operations that go on without a screen. They copy from a server into the storage of the app. */
class TransferTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var model: CommanderModel
    private lateinit var server: RemoteProfile
    private lateinit var target: Location
    private val folder get() = (model.store[target] as LocalStorage).resolve(target)

    @Before fun servers() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("networkFixture") == "true")
        // Android asks about notifications only once, and nobody is here to answer. See PlaybackTest for the question.
        app.getSharedPreferences("browser", 0).edit().putBoolean("askedForNotifications", true).commit()
    }

    @After fun clean() {
        if (!::target.isInitialized) return
        val left = folder
        main { model.cancel() }
        BackgroundTest.await("the operation ends") { model.work == null }
        left.deleteRecursively()
        runCatching { scenario.close() }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.model.disconnect(server.id, forget = true) }
            Thread.sleep(1000)
        }
    }

    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)
    private fun launch() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { model = it.model }
    }
    private fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
        instrumentation.uiAutomation.executeShellCommand(command)).bufferedReader().use { it.readText() }

    /** Starts to copy [name] into an empty folder, or to one with [existing]. */
    private fun copy(name: String, host: String = "localhost", port: Int = 1446, existing: String? = null) {
        launch()
        server = RemoteProfile(host, "Files", port = port, username = "tester")
        val login = Credentials(fixturePassword())
        main {
            model.showLogin()
            model.connect(login, Remember(), { error("Nothing to unlock") }) { server }
        }
        BackgroundTest.await("connects", 30_000) { model.login == null }
        val item = (model.store.sources.single { it is RemoteStorage }).let { it.stat(it.root.child(name))!! }
        target = Location(PRIVATE).child("transfer-test")
        folder.mkdirs()
        existing?.let { folder.resolve(name).writeText(it) }
        main {
            model.prepare(listOf(item), move = false)
            model.navigate(target)
            model.paste()
        }
    }

    private fun digest(input: InputStream): String = input.use {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(256 * 1024)
        while (true) {
            val count = it.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
        digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    @Test fun fiveGibWhileTheScreenTurnsAndCloses() {
        val free = StatFs(app.filesDir.path).availableBytes
        assertTrue("$free bytes free", free > 5_500_000_000)
        copy("Film.mp4")
        val start = System.nanoTime()
        BackgroundTest.await("the service starts") { BackgroundTest.service(TransferService::class.java) }
        BackgroundTest.await("keeps the device awake") { staysAwake() }
        scenario.recreate()
        device.pressHome()
        Thread.sleep(3000)
        scenario.close()
        val closed = model.work!!.bytes
        Thread.sleep(3000)
        val before = model
        launch()
        assertSame(before, model)
        assertTrue("goes on without a screen", model.work!!.bytes > closed)
        scenario.close()
        BackgroundTest.await("finishes", 600_000) { model.work == null }
        Log.i("TransferTest", "5 GiB in %.0f s".format((System.nanoTime() - start) / 1e9))
        BackgroundTest.await("the service ends") { !BackgroundTest.service(TransferService::class.java) }
        BackgroundTest.await("lets the device sleep") { !staysAwake() }
        assertEquals(listOf("Film.mp4"), folder.list()!!.toList())
        if (Build.VERSION.SDK_INT < 33) assertTrue("says that it is done", Notices.FINISHED in notifications())
        val original = SmbStorage.connect(server, fixturePassword())
        val expected = original.use { digest(it.read(it.root.child("Film.mp4"))) }
        assertEquals(expected, digest(folder.resolve("Film.mp4").inputStream()))
        launch()
        assertNotSame("nothing was going on any more", before, model)
        BackgroundTest.await("somebody has seen it") { Notices.FINISHED !in notifications() }
    }

    /** What is held now looks like `PARTIAL_WAKE_LOCK 'ferro:transfer'`. The history says it in another way. */
    private fun staysAwake() = Regex("WAKE_LOCK +'ferro:transfer'") in shell("dumpsys power")

    /** What is shown at the moment. From Android 13 nobody has allowed any here. */
    private fun notifications() = app.getSystemService(NotificationManager::class.java).activeNotifications.map { it.id }

    @Test fun aQuestionWaitsUntilSomebodyComesBack() {
        copy("Short.mp4", existing = "the old one")
        BackgroundTest.await("asks") { model.conflict != null }
        Thread.sleep(3000)
        assertFalse("is not work", model.lasting)
        assertFalse("somebody sees it", Notices.QUESTION in notifications())
        scenario.moveToState(Lifecycle.State.CREATED)
        if (Build.VERSION.SDK_INT < 33) BackgroundTest.await("is shown") { Notices.QUESTION in notifications() }
        Thread.sleep(2000)
        assertEquals("the old one", folder.resolve("Short.mp4").readText())
        scenario.moveToState(Lifecycle.State.RESUMED)
        BackgroundTest.await("is gone") { Notices.QUESTION !in notifications() }
        main { model.conflict!!.answer.complete(Decision.Replace) }
        BackgroundTest.await("finishes") { model.work == null }
        assertNotEquals("the old one", folder.resolve("Short.mp4").readText())
        assertEquals(listOf("Short.mp4"), folder.list()!!.toList())
    }

    @Test fun theButtonCancelsAndNothingIsLeft() = slowly {
        scenario.close()
        Thread.sleep(2000)
        assertNotNull(model.work)
        BackgroundTest.stop(TransferService::class.java)
        ends(R.string.msg_operation_cancelled)
    }

    /** Android 15 and later count the hours that an app works without a screen. */
    @Test fun theEndOfTheTimeIsTheEndOfTheOperation() {
        if (Build.VERSION.SDK_INT < 35) return
        shell("device_config put activity_manager data_sync_fgs_timeout_duration 8000")
        try {
            slowly {
                device.pressHome()
                ends(R.string.msg_time_is_up, seconds = 60)
            }
        } finally {
            shell("device_config delete activity_manager data_sync_fgs_timeout_duration")
        }
    }

    private fun slowly(action: () -> Unit) = Relay(mapOf(11_446 to 1446)).use { relay ->
        relay.roundTripMillis = 50
        copy("Film.mp4", relay.host, 11_446)
        BackgroundTest.await("the service starts") { BackgroundTest.service(TransferService::class.java) }
        action()
    }

    private fun ends(message: Int, seconds: Int = 20) {
        BackgroundTest.await("ends", seconds * 1000L) { model.work == null }
        BackgroundTest.await("the service ends") { !BackgroundTest.service(TransferService::class.java) }
        assertEquals(UiText.Resource(message), model.lastMessage)
        assertEquals("nothing is left", emptyList<String>(), folder.list()!!.toList())
    }
}
