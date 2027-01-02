package dev.ferro.commander

import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import dev.ferro.commander.core.*
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Plays videos of the test servers in another app, the module `player`. */
class PlaybackTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var model: CommanderModel

    @Before fun servers() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("networkFixture") == "true")
        model = ui.runOnIdle { ui.activity.model }
    }
    @After fun close() { if (player("state") != null) player("close") }

    @Test fun samba() = plays(RemoteProfile(HOST, "Files", port = 1446, username = "tester"))
    @Test fun samba2() = plays(RemoteProfile(HOST, "Files", port = 1447, username = "tester"))
    @Test fun sftp() = plays(RemoteProfile(HOST, "/srv/storage", Protocol.SFTP, 2222, "tester"))
    @Test fun nfs() = plays(RemoteProfile(HOST, "/srv/storage", Protocol.NFS, 2049, mountPort = 20048))
    @Test fun ftp() = plays(RemoteProfile(HOST, "/", Protocol.FTP, 2122, "tester"))
    /** Somebody leaves the app, which goes on until the player has finished. */
    @Test fun withoutTheApp() = plays(RemoteProfile(HOST, "/srv/storage", Protocol.SFTP, 2222, "tester"), leaves = true)

    /** The film stands behind 4 GiB in an archive of 20 GiB. */
    @Test fun archiveOnSamba() = plays(RemoteProfile(HOST, "Public", port = 1446, guest = true), archive = "Big.zip")

    @Test fun nothingIsSaidAfterwards() {
        val server = RemoteProfile("localhost", "Files", port = 1446, username = "tester")
        connect(server, Credentials(fixturePassword()))
        try {
            click("Short.mp4")
            click(ui.str(R.string.action_stream_open))
            choosePlayer()
            continues(0, "start")
            Thread.sleep(5000)
            player("close")
            Thread.sleep(5000)
            assertNull(model.unplayable)
        } finally {
            instrumentation.runOnMainSync { model.disconnect(server.id, forget = true) }
        }
    }

    /** What stands in an archive is streamed like the files of a server. */
    @Test fun whatThePlayerCannotUseIsOfferedAsADownload() {
        val cache = ui.activity.application.exportCache
        val cached = cache.used()
        val data = ByteArray(4 shl 20) { 'x'.code.toByte() }
        val zip = (model.store[Location(PRIVATE)] as LocalStorage).resolve(Location(PRIVATE)).resolve("Playback test.zip")
        ZipOutputStream(zip.outputStream()).use { out ->
            out.setMethod(ZipOutputStream.STORED)
            out.putNextEntry(ZipEntry("Broken.mp4").apply {
                size = data.size.toLong()
                crc = CRC32().apply { update(data) }.value
            })
            out.write(data)
        }
        try {
            ui.runOnIdle { model.navigate(Location(PRIVATE)) }
            click(zip.name)
            click("Broken.mp4")
            click(ui.str(R.string.action_stream_open))
            choosePlayer()
            await("plays anything") { it.getString("error") != null }
            player("close")
            ui.waitUntil(20_000) { model.unplayable != null }
            assertEquals("nothing was downloaded", cached, cache.used())

            click(ui.str(R.string.action_download_and_open))
            choosePlayer()
            await("plays anything") { it.getString("error") != null }
            assertEquals(cached + data.size, cache.used())
            player("close")
            Thread.sleep(5000)
            assertNull("is not a stream", model.unplayable)
        } finally {
            instrumentation.runOnMainSync { model.navigate(Location(PRIVATE)) }
            zip.delete()
        }
    }

    private fun connect(server: RemoteProfile, login: Credentials) {
        ui.runOnIdle {
            model.showLogin(protocol = server.protocol)
            model.connect(login, Remember(), { error("Nothing to unlock") }) { server }
        }
        ui.waitUntil(30_000) { model.login == null || model.login?.error != null }
        assertNull(model.login?.error)
    }

    /** Starts a command of the player. Answers what it does then, or null if nothing is open. */
    private fun player(command: String, value: Int? = null): Bundle? =
        instrumentation.targetContext.contentResolver.call(CONTROL, command, value?.toString(), null)

    /** Android asks which app to use if there is another one for videos. */
    private fun choosePlayer() {
        val device = UiDevice.getInstance(instrumentation)
        // The app opens it with its next frame, and there are none unless the test waits for something.
        ui.waitUntil(60_000) {
            for (choice in listOf(By.text("Test player").pkg("android"), By.res("android:id/button_once"),
                // Without notifications everything has to work as well.
                By.res("com.android.permissioncontroller:id/permission_deny_button"))) {
                device.findObject(choice)?.click()
            }
            player("state") != null
        }
    }

    private fun await(what: String, seconds: Int = 60, condition: (Bundle) -> Boolean): Bundle {
        val end = SystemClock.uptimeMillis() + seconds * 1000
        var last: Bundle? = null
        while (SystemClock.uptimeMillis() < end) {
            last = runCatching { player("state") }.getOrNull()
            if (last != null && condition(last)) return last
            Thread.sleep(200)
        }
        last?.size()
        throw AssertionError("$what: $last")
    }

    /** New pictures appear, and the time goes on from there. */
    private fun continues(from: Int, what: String) {
        val start = await("$what: no picture") { it.getString("error") == null && it.getInt("position") in from - 500..from + 20_000 }
        await("$what: stands still") {
            it.getInt("frames") > start.getInt("frames") + 5 && it.getInt("position") > start.getInt("position") + 1000
        }
    }

    private fun seek(to: Int) {
        val before = player("seek", to)!!.getInt("seeks")
        await("jump to $to ms") { it.getString("error") != null || it.getInt("seeks") > before }
        continues(to, "after the jump to $to ms")
    }

    /** Everything passes a [Relay], at other ports than those of `adb reverse`. */
    private fun plays(server: RemoteProfile, archive: String? = null, leaves: Boolean = false) {
        val ports = mutableMapOf(server.port + SHIFT to server.port)
        if (server.mountPort != 0) ports[server.mountPort + SHIFT] = server.mountPort
        if (server.protocol == Protocol.FTP) for (port in 24000..24029) ports[port] = port + 10_000
        val profile = server.copy(port = server.port + SHIFT, mountPort = server.mountPort.let { if (it == 0) 0 else it + SHIFT })
        Relay(ports).use { relay -> plays(profile, relay, archive, leaves) }
    }

    private fun plays(profile: RemoteProfile, relay: Relay, archive: String?, leaves: Boolean) {
        val app = ui.activity.application
        val cached = app.exportCache.used()
        var target = profile
        if (profile.protocol == Protocol.SFTP) {
            val key = assertThrows(HostKeyRequired::class.java) { SftpStorage.connect(profile, charArrayOf()).close() }
            target = profile.copy(hostKey = key.fingerprint)
        }
        val before = model.folder()
        val login = if (profile.guest || profile.protocol == Protocol.NFS) Credentials() else Credentials(fixturePassword())
        try {
            connect(target, login)
            if (archive != null) click(archive)
            relay.reset()
            click("Film.mp4")
            click(ui.str(R.string.action_stream_open))
            choosePlayer()

            val start = await("does not start") { it.getBoolean("prepared") || it.getString("error") != null }
            assertNull(start.getString("error"))
            assertEquals(60_000.0, start.getInt("duration").toDouble(), 200.0)
            continues(0, "start")
            // The second half stands behind 4 GiB in the large film.
            for (to in listOf(45_000, 10_000, 30_000)) seek(to)

            assertFalse(player("pause")!!.getBoolean("playing"))
            val paused = player("state")!!.getInt("position")
            Thread.sleep(1500)
            assertEquals(paused.toDouble(), player("state")!!.getInt("position").toDouble(), 200.0)
            player("play")
            continues(paused, "after a pause")

            // No network for five seconds, and something is needed that was not read yet.
            relay.away = true
            relay.cut()
            player("seek", 50_000)
            Thread.sleep(5000)
            relay.away = false
            continues(50_000, "after an interruption")
            ui.waitUntil(30_000) { ui.runOnIdle { model.connectionNotice(model.pane) } == null }

            val mib = relay.received.get() / 1048576.0
            Log.i("PlaybackTest", "${profile.protocol} ${archive ?: ""}: %.1f MiB, %d requests, %d connections"
                .format(mib, relay.requests.get(), relay.connections.get()))
            assertTrue("$mib MiB", mib < if (profile.protocol == Protocol.FTP) 60.0 else 20.0)
            assertEquals("bytes in the cache", cached, app.exportCache.used())

            // What the player has read already goes on for a while, but another place is out of reach.
            if (leaves) {
                ui.activityRule.scenario.close()
                for (to in listOf(20_000, 40_000)) seek(to)
                assertTrue(BackgroundTest.service())
                BackgroundTest.stop()
            } else instrumentation.runOnMainSync { model.disconnect(target.id) }
            player("seek", 5_000)
            await("the player does not notice that the connection ended") { it.getString("error") != null }
        } finally {
            runCatching { player("close") }
            if (!leaves) instrumentation.runOnMainSync { model.disconnect(target.id, forget = true) }
        }
        BackgroundTest.await("the service ends") { !BackgroundTest.service() }
        if (leaves) {
            BackgroundTest.await("the connection is closed") { model.store.sources.none { it is RemoteStorage && it.connected } }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity {
                    assertNotSame(model, it.model)
                    it.model.disconnect(target.id, forget = true)
                }
                Thread.sleep(1000)
            }
        }
        val end = SystemClock.uptimeMillis() + 15_000
        fun streams() = Thread.getAllStackTraces().keys.count { it.name == "FerroStream" }
        while (streams() > 0 && SystemClock.uptimeMillis() < end) Thread.sleep(100)
        assertEquals("streams that are still open", 0, streams())
        if (!leaves) assertEquals(before, model.folder())
    }

    private fun CommanderModel.folder() = pane.folder

    private fun click(label: String) {
        ui.waitUntil(30_000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText(label).performClick()
    }

    private companion object {
        /** See [Relay]. */
        const val HOST = "127.0.0.2"
        const val SHIFT = 10_000
        val CONTROL: Uri = Uri.parse("content://dev.ferro.player.control")
    }
}
