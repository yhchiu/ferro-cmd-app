package dev.ferro.commander

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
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
        ui.waitUntil(15_000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun add() {
        text("位置").performClick()
        text("新增 Samba 連線").performClick()
    }

    private fun warning() {
        icon("更多選項").performClick()
        text("下載警告門檻").performClick()
    }

    @Test fun warningSettingValidatesPersistsAndResets() {
        val input = ui.onNodeWithTag("warningMb")
        warning()
        input.performTextReplacement("-1")
        text("儲存").assertIsNotEnabled()
        input.performTextReplacement("42")
        text("儲存").performClick()
        ui.activityRule.scenario.recreate()
        warning()
        input.assertTextContains("42")
        text("恢復預設值（100 MB）").performClick()
        input.assertTextContains("100")
        text("儲存").performClick()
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
        text("連線").performClick()
        waitFor("請輸入單一共享名稱，不含路徑")
        field("Port").performTextReplacement("0")
        text("連線").performClick()
        waitFor("連接埠須介於 1 到 65535")
        text("取消").performClick()
        text("位置").assertExists()
        assertEquals(before, RemoteProfiles(prefs).saved)
    }

    @Test fun guestShareInSecondPaneSurvivesRecreationAndReconnectsFromBookmark() {
        val port = InstrumentationRegistry.getArguments().getString("smbPort")?.toInt()
        assumeTrue(port != null)
        val profile = RemoteProfile("localhost", "Public", port = port!!, guest = true)
        val prefs = ui.activity.getSharedPreferences("samba", 0)
        val input = File(File(ui.activity.filesDir, PRIVATE), UUID.randomUUID().toString() + ".bin")
        val label = "Test NAS"
        input.writeText("round trip")
        try {
            text("重新整理").performClick()
            waitFor(input.name)
            text("B").performClick()
            add()
            field("Host").performTextReplacement(profile.host)
            field("Share").performTextReplacement(profile.share)
            field("Port").performTextReplacement(profile.port.toString())
            field("Guest").performClick()
            field("Name").performTextReplacement(label)
            text("連線").performClick()
            // The name field already contains the label while authentication is in progress.
            waitFor("SMB  ·  localhost/Public")
            val saved = RemoteProfiles(prefs).saved.single { it.name == label }
            assertTrue(saved.guest && saved.sameShare(profile))
            assertFalse(prefs.getString("shares", "")!!.contains("password", true))
            icon("加入書籤").performClick()
            text("A").performClick()
            icon("選取 " + input.name).performClick()
            text("複製").performClick()
            text("貼到這裡").performClick()
            waitFor(input.name)
            ui.activityRule.scenario.recreate()
            waitFor("SMB  ·  localhost/Public")
            waitFor(input.name)
            warning()
            ui.onNodeWithTag("warningMb").performTextReplacement("0")
            text("儲存").performClick()
            text(input.name).performClick()
            waitFor("選擇開啟方式")
            text("串流開啟").assertIsEnabled()
            text("下載後開啟").assertIsEnabled()
            text("取消").performClick()
            warning()
            text("恢復預設值（100 MB）").performClick()
            text("儲存").performClick()
            text("位置").performClick()
            icon("管理連線 " + label).performClick()
            text("中斷連線").performClick()
            ui.onNodeWithText("未連線", substring = true).assertExists()
            ui.onAllNodesWithText("私人空間").filter(hasAnyAncestor(isDialog())).onFirst().performClick()
            text("書籤").performClick()
            text(label).performClick()
            text("連線").performClick()
            waitFor("SMB  ·  localhost/Public")
            waitFor(input.name)
            text("位置").performClick()
            icon("管理連線 " + label).performClick()
            text("移除連線").performClick()
            text("移除").performClick()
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
