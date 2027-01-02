package dev.ferro.e2e

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.widget.EditText
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.DataInputStream
import java.net.Socket
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * Uses the app as people do: nothing but what is on the screen. Needs a device in English, the module
 * `player` and the servers of `tools/with-test-servers.sh`.
 */
class PreviewTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.context
    private val device = UiDevice.getInstance(instrumentation)

    @Before fun start() {
        device.executeShellCommand("pm clear $APP")
        context.startActivity(context.packageManager.getLaunchIntentForPackage(APP)!!
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    }

    @After fun stop() {
        player("close")
        device.executeShellCommand("am force-stop $APP")
    }

    @Test fun samba() {
        connect("Samba", 1446, "Files")
        click("Big.zip")
        click("events.log")
        click("End")
        find(By.textContains("END-OF-LOG"))
        device.pressBack()
        click("Film.mp4")
        plays { goesOnInTheBackground() }
        disconnect()
    }

    @Test fun sftp() {
        connect("SFTP", 2222, "/srv/storage") { click("Trust and connect") }
        click("Film.mp4")
        plays()
        disconnect()
    }

    /**
     * A server and a login with Ed25519, and a key behind a passphrase. Android offers none of what this
     * takes in every version, so it comes from Bouncy Castle, where it is looked up by name.
     */
    @Test fun sftpWithKey() {
        val (key, passphrase) = key()
        player("file", data = key)
        click("Locations")
        click("Add SFTP connection")
        fill("Host name or IP", "localhost")
        fill("Port", "2623")
        fill("Username", "nobody")
        click("Private key")
        // On the system images for tests, `player` answers instead of the picker of Android.
        click("Import private key (OpenSSH or PEM)")
        find(By.text("Private key imported; tap to replace"))
        fill("Passphrase (optional)", passphrase)
        click("Connect")
        click("Trust and connect")
        find(By.text("Example.txt"))
    }

    private fun connect(kind: String, port: Int, folder: String, confirm: () -> Unit = {}) {
        click("Locations")
        click("Add $kind connection")
        fill("Host name or IP", "localhost")
        fill("Port", port.toString())
        fill(if (kind == "Samba") "Share name" else "Start path", folder)
        fill("Username", "tester")
        fill("Password", password())
        click("Connect")
        confirm()
    }

    /** From the list of files into the player, and to a place behind 4 GiB. */
    private fun plays(meanwhile: () -> Unit = {}) {
        click("Stream")
        choosePlayer()
        await("does not start") { it.getInt("frames") > 5 && it.getInt("duration") in 59_000..61_000 }
        player("seek", 45_000)
        await("does not go on") { it.getInt("frames") > 20 && it.getInt("position") in 46_000..60_000 }
        meanwhile()
        // The app would ask whether the player could not use the file if it was closed at once.
        Thread.sleep(5_000)
        player("close")
    }

    /**
     * Android freezes apps that are not on the screen after some seconds. Those with less than 250 here
     * do something that people notice.
     */
    private fun goesOnInTheBackground() {
        player("seek", 5_000)
        Thread.sleep(20_000)
        val during = rank()
        player("seek", 40_000)
        await("does not go on in the background") { it.getInt("position") in 41_000..60_000 }
        assertTrue("rank $during", during <= 250)
        player("close")
        device.pressHome()
        val end = SystemClock.uptimeMillis() + PATIENCE
        while (rank() <= 250 && SystemClock.uptimeMillis() < end) Thread.sleep(500)
        assertTrue("rank ${rank()} without a player", rank() > 250)
        context.startActivity(context.packageManager.getLaunchIntentForPackage(APP)!!)
    }

    private fun rank(): Int {
        val process = device.executeShellCommand("pidof $APP").trim()
        return device.executeShellCommand("cat /proc/$process/oom_score_adj").trim().toInt()
    }

    /** Android asks which app to use if there is another one for videos. */
    private fun choosePlayer() {
        val end = SystemClock.uptimeMillis() + PATIENCE
        while (player("state") == null && SystemClock.uptimeMillis() < end) {
            for (choice in listOf(By.text("Test player").pkg("android"), By.res("android:id/button_once"),
                // Without notifications everything has to work as well.
                By.res("com.android.permissioncontroller:id/permission_deny_button"))) {
                device.findObject(choice)?.click()
            }
            Thread.sleep(200)
        }
    }

    private fun disconnect() {
        click("Locations")
        click(By.descStartsWith("Manage connection"))
        click("Disconnect")
        find(By.textContains("Disconnected"))
    }

    private fun player(command: String, value: Int? = null, data: ByteArray? = null): Bundle? =
        context.contentResolver.call("dev.ferro.player.control", command, value?.toString(),
            data?.let { Bundle().apply { putByteArray("data", it) } })

    private fun await(what: String, condition: (Bundle) -> Boolean) {
        val end = SystemClock.uptimeMillis() + PATIENCE
        var last: Bundle? = null
        while (SystemClock.uptimeMillis() < end) {
            last = player("state")
            if (last != null && condition(last)) return
            Thread.sleep(200)
        }
        last?.size()
        throw AssertionError("$what: $last")
    }

    private fun find(what: BySelector): UiObject2 = device.wait(Until.findObject(what.pkg(APP)), PATIENCE)
        ?: throw AssertionError("$what is not among " +
            device.findObjects(By.pkg(APP)).mapNotNull { it.text ?: it.contentDescription })

    private fun click(what: BySelector) = find(what).click()
    /** Buttons do nothing while the app reads something. */
    private fun click(label: String) = click(By.text(label).enabled(true))

    private fun fill(label: String, value: String) {
        val field = By.clazz(EditText::class.java).hasDescendant(By.text(label))
        // The last ones of a long form are below the screen.
        if (!device.wait(Until.hasObject(By.copy(field).pkg(APP)), 2_000)) find(By.scrollable(true)).scroll(Direction.DOWN, 1f)
        find(field).text = value
    }

    /** The server tells it: see tools/test-servers/password.py. */
    private fun password(): String = Socket("localhost", 2625).use { socket ->
        val stream = socket.getInputStream()
        String(CharArray(stream.read()) { stream.read().toChar() })
    }

    /** The last of the keys for both servers: Ed25519 as PKCS #8 with a passphrase. See tools/ssh_key_fixture.py. */
    private fun key(): Pair<ByteArray, String> = Socket("localhost", 2624).use { socket ->
        val stream = DataInputStream(socket.getInputStream())
        List(16) {
            val (size, count) = stream.readInt() to stream.readInt()
            ByteArray(size).also(stream::readFully) to ByteArray(count).also(stream::readFully).decodeToString()
        }.last()
    }

    private companion object {
        const val APP = "dev.ferro.commander"
        const val PATIENCE = 60_000L
    }
}
