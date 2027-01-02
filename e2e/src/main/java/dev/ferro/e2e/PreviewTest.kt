package dev.ferro.e2e

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.widget.EditText
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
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
        plays()
        disconnect()
    }

    @Test fun sftp() {
        connect("SFTP", 2222, "/srv/storage") { click("Trust and connect") }
        click("Film.mp4")
        plays()
        disconnect()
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
    private fun plays() {
        click("Stream")
        choosePlayer()
        await("does not start") { it.getInt("frames") > 5 && it.getInt("duration") in 59_000..61_000 }
        player("seek", 45_000)
        await("does not go on") { it.getInt("frames") > 20 && it.getInt("position") in 46_000..60_000 }
        player("close")
    }

    /** Android asks which app to use if there is another one for videos. */
    private fun choosePlayer() {
        val end = SystemClock.uptimeMillis() + PATIENCE
        while (player("state") == null && SystemClock.uptimeMillis() < end) {
            for (choice in listOf(By.text("Test player"), By.res("android:id/button_once"))) {
                device.findObject(choice.pkg("android"))?.click()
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

    private fun player(command: String, value: Int? = null): Bundle? =
        context.contentResolver.call("dev.ferro.player.control", command, value?.toString(), null)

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
    private fun click(label: String) = click(By.text(label))

    private fun fill(label: String, value: String) {
        find(By.clazz(EditText::class.java).hasDescendant(By.text(label))).text = value
    }

    /** The server tells it: see tools/test-servers/password.py. */
    private fun password(): String = Socket("localhost", 2625).use { socket ->
        val stream = socket.getInputStream()
        String(CharArray(stream.read()) { stream.read().toChar() })
    }

    private companion object {
        const val APP = "dev.ferro.commander"
        const val PATIENCE = 60_000L
    }
}
