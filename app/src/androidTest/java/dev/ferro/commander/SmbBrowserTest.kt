package dev.ferro.commander

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.ferro.commander.core.DEFAULT_WARNING_MB
import dev.ferro.commander.core.ErrorCode
import dev.ferro.commander.core.RemoteProfile
import dev.ferro.commander.core.SmbStorage
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class SmbBrowserTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private fun text(label: String) = ui.onNodeWithText(label)
    private fun icon(label: String) = ui.onNodeWithContentDescription(label)
    private fun field(tag: String) = ui.onNodeWithTag("smb" + tag)
    private fun waitFor(label: String) {
        // Messages disappear again, but tell why something does not happen.
        val shown = linkedSetOf<String>()
        try {
            ui.waitUntil(15_000) { ui.texts().also(shown::addAll).contains(label) }
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("$label is not among $shown", e)
        }
    }

    private fun add() {
        text(ui.str(R.string.nav_locations)).performClick()
        text(ui.str(R.string.network_add_connection, "Samba")).performClick()
    }

    private fun openWarningDialog() {
        icon(ui.str(R.string.cd_more_options)).performClick()
        text(ui.str(R.string.menu_settings)).performClick()
        val row = ui.onNodeWithTag("settingsDownloadWarning").performScrollTo()
        // A message about what was done before may cover it for a while.
        ui.waitUntil(15_000) {
            row.performClick()
            ui.onAllNodesWithTag("warningMb").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun warningSettingValidatesPersistsAndResets() {
        val input = ui.onNodeWithTag("warningMb")
        openWarningDialog()
        input.performTextReplacement("-1")
        text(ui.str(R.string.action_save)).assertIsNotEnabled()
        input.performTextReplacement("42")
        text(ui.str(R.string.action_save)).performClick()
        icon(ui.str(R.string.cd_close_settings)).performClick()
        ui.activityRule.scenario.recreate()
        openWarningDialog()
        input.assertTextContains("42")
        text(ui.str(R.string.download_warning_reset, DEFAULT_WARNING_MB)).performClick()
        input.assertTextContains("100")
        text(ui.str(R.string.action_save)).performClick()
        icon(ui.str(R.string.cd_close_settings)).performClick()
        assertEquals(100, ui.activity.getSharedPreferences("browser", 0).getInt("warningMb", -1))
    }

    @Test fun invalidEndpointsAndCancelledLoginsDoNotCreateProfiles() {
        val prefs = ui.activity.getSharedPreferences("samba", 0)
        val before = RemoteProfiles(prefs).saved
        add()
        field("Port").assertTextContains("445")
        field("Host").performTextReplacement("nas.example")
        field("Share").performTextReplacement("Files/subdir")
        field("Password").assertExists()
        field("Guest").performClick()
        field("Password").assertDoesNotExist()
        text(ui.str(R.string.action_connect)).performClick()
        waitFor(ui.errText(ErrorCode.REMOTE_SMB_SHARE_INVALID))
        field("Port").performTextReplacement("0")
        text(ui.str(R.string.action_connect)).performClick()
        waitFor(ui.errText(ErrorCode.REMOTE_PORT_INVALID))
        text(ui.str(R.string.action_cancel)).performClick()
        text(ui.str(R.string.nav_locations)).assertExists()
        assertEquals(before, RemoteProfiles(prefs).saved)
    }

    @Test fun guestShareInSecondPaneSurvivesRecreationAndReconnectsFromBookmark() {
        val port = InstrumentationRegistry.getArguments().getString("smbPort")?.toInt()
        assumeTrue(port != null)
        val profile = RemoteProfile("localhost", "Public", port = port!!, guest = true)
        val prefs = ui.activity.getSharedPreferences("samba", 0)
        // At the top of the list, where it is on the screen whatever else there is.
        val input = File(File(ui.activity.filesDir, PRIVATE), "0-" + UUID.randomUUID().toString() + ".bin")
        val label = "Test NAS"
        input.writeText("round trip")
        try {
            text(ui.str(R.string.nav_refresh)).performClick()
            waitFor(input.name)
            text("B").performClick()
            add()
            field("Host").performTextReplacement(profile.host)
            field("Share").performTextReplacement(profile.share)
            field("Port").performTextReplacement(profile.port.toString())
            field("Guest").performClick()
            field("Name").performTextReplacement(label)
            text(ui.str(R.string.action_connect)).performClick()
            // The name field already contains the label while authentication is in progress.
            waitFor("SMB  ·  localhost/Public")
            val saved = RemoteProfiles(prefs).saved.single { it.name == label }
            assertTrue(saved.guest && saved.sameShare(profile))
            assertFalse(prefs.getString("shares", "")!!.contains("password", true))
            icon(ui.str(R.string.cd_add_bookmark)).performClick()
            text("A").performClick()
            icon(ui.str(R.string.cd_select_item, input.name)).performClick()
            text(ui.str(R.string.action_copy)).performClick()
            text(ui.str(R.string.paste_here)).performClick()
            waitFor(input.name)
            ui.activityRule.scenario.recreate()
            waitFor("SMB  ·  localhost/Public")
            waitFor(input.name)
            openWarningDialog()
            ui.onNodeWithTag("warningMb").performTextReplacement("0")
            text(ui.str(R.string.action_save)).performClick()
            icon(ui.str(R.string.cd_close_settings)).performClick()
            text(input.name).performClick()
            waitFor(ui.str(R.string.download_title_choose_open))
            text(ui.str(R.string.action_stream_open)).assertIsEnabled()
            text(ui.str(R.string.action_download_and_open)).assertIsEnabled()
            text(ui.str(R.string.action_cancel)).performClick()
            openWarningDialog()
            text(ui.str(R.string.download_warning_reset, DEFAULT_WARNING_MB)).performClick()
            text(ui.str(R.string.action_save)).performClick()
            icon(ui.str(R.string.cd_close_settings)).performClick()
            text(ui.str(R.string.nav_locations)).performClick()
            icon(ui.str(R.string.cd_manage_connection, label)).performClick()
            text(ui.str(R.string.network_disconnect)).performClick()
            ui.onNodeWithText(ui.str(R.string.network_status_disconnected), substring = true).assertExists()
            ui.onAllNodesWithText(ui.str(R.string.storage_private)).filter(hasAnyAncestor(isDialog())).onFirst().performClick()
            text(ui.str(R.string.nav_bookmarks)).performClick()
            text(label).performClick()
            text(ui.str(R.string.action_connect)).performClick()
            waitFor("SMB  ·  localhost/Public")
            waitFor(input.name)
            text(ui.str(R.string.nav_locations)).performClick()
            icon(ui.str(R.string.cd_manage_connection, label)).performClick()
            text(ui.str(R.string.network_remove_connection)).performClick()
            text(ui.str(R.string.action_remove)).performClick()
            ui.waitUntil(5_000) { RemoteProfiles(prefs)[saved.id] == null }
        } finally {
            input.delete()
            SmbStorage.connect(profile, charArrayOf()).use { server ->
                val remote = server.root.child(input.name)
                if (server.stat(remote) != null) server.delete(remote)
            }
        }
    }
}
