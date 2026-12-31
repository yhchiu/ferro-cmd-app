package dev.ferro.commander

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.ferro.commander.core.Protocol
import dev.ferro.commander.core.RemoteProfile
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class NetworkBrowserTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private fun text(label: String) = ui.onNodeWithText(label)
    private fun field(tag: String) = ui.onNodeWithTag(tag)
    private fun add(protocol: Protocol) {
        text("位置").performClick()
        text("新增 " + protocol.title + " 連線").performScrollTo().performClick()
    }
    private fun await(label: String) {
        ui.waitUntil(20_000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun credentialsAreOptInAndKeyModeRequiresAFile() {
        for (protocol in listOf(Protocol.SMB, Protocol.FTP, Protocol.SFTP)) {
            add(protocol)
            text("記住密碼").assertIsOff().performClick()
            text("使用生物辨識或螢幕鎖定解鎖").assertIsOff()
            if (protocol == Protocol.SFTP) {
                text("私鑰").performClick()
                field("sftpPassword").assertDoesNotExist()
                text("記住私鑰").assertIsOff()
                text("記住 Passphrase").assertIsOff()
                field("sftpHost").performTextReplacement("nas.example")
                field("sftpUsername").performTextReplacement("tester")
                text("連線").performClick()
                await("請先匯入 SFTP 私鑰")
            }
            text("取消").performClick()
        }
    }

    @Test fun protocolFieldsAndValidation() {
        add(Protocol.FTP)
        field("ftpPort").assertTextContains("21")
        field("ftpShare").assertTextContains("/")
        field("ftpGuest").performClick()
        field("ftpPassword").assertDoesNotExist()
        ui.onNodeWithText("明文", substring = true).assertExists()
        text("取消").performClick()
        add(Protocol.SFTP)
        field("sftpPort").assertTextContains("22")
        field("sftpGuest").assertDoesNotExist()
        field("sftpPassword").assertExists()
        text("取消").performClick()
        add(Protocol.NFS)
        field("nfsPort").assertTextContains("2049")
        field("nfsPassword").assertDoesNotExist()
        field("nfsHost").performTextReplacement("nas.example")
        field("nfsShare").performTextReplacement("/data")
        field("nfsUid").performTextReplacement("-1")
        text("連線").performClick()
        await("UID 和 GID 必須是非負整數")
        text("取消").performClick()
    }

    @Test fun existingSambaProfilesRemainReadableAlongsideNewConnections() {
        val prefs = ui.activity.getSharedPreferences("migration-test", 0)
        val old = RemoteProfile("nas.example", "Files", guest = true)
        val entry = JSONObject().put("host", old.host).put("share", old.share).put("id", old.id)
            .put("guest", true).put("port", 445).put("username", "").put("domain", "").put("name", "")
        prefs.edit().putString("shares", JSONArray().put(entry).toString()).apply()
        try {
            val nfs = RemoteProfile("nas.example", "/export", Protocol.NFS, uid = 501, gid = 20, mountPort = 999)
            kotlinx.coroutines.runBlocking { RemoteProfiles(prefs).update(nfs.id, nfs) }
            assertEquals(listOf(old, nfs), RemoteProfiles(prefs).saved)
        } finally {
            prefs.edit().clear().apply()
        }
    }

    @Test fun rememberAndForgetPasswordsOnAllThreeProtocols() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("rememberedPasswords") == "true")
        val password = fixturePassword().let { chars -> String(chars).also { chars.fill('\u0000') } }
        val prefs = ui.activity.getSharedPreferences("samba", 0)
        val store = KeystoreCredentials(ui.activity)
        val model = ui.runOnIdle { androidx.lifecycle.ViewModelProvider(ui.activity)[CommanderModel::class.java] }
        for ((protocol, port) in listOf(Protocol.SMB to 1446, Protocol.FTP to 2121, Protocol.SFTP to 2222)) {
            val tag = protocol.name.lowercase()
            val label = "Saved " + protocol.name
            add(protocol)
            field(tag + "Host").performTextReplacement("localhost")
            field(tag + "Port").performTextReplacement(port.toString())
            field(tag + "Share").performTextReplacement(when (protocol) {
                Protocol.FTP -> "/"
                Protocol.SMB -> "Files"
                else -> "/srv/storage"
            })
            field(tag + "Username").performTextReplacement("tester")
            field(tag + "Password").performTextReplacement(password)
            field(tag + "Name").performTextReplacement(label)
            text("記住密碼").performClick()
            text("連線").performClick()
            if (protocol == Protocol.SFTP) {
                await("確認 SFTP 主機指紋")
                text("信任並連線").performClick()
            }
            await("Library.zip")
            val saved = RemoteProfiles(prefs).saved.single { it.name == label }
            assertEquals(Remember(password = true), store.options(saved.id))
            assertFalse(prefs.all.values.any { it.toString().contains(password) })
            ui.runOnIdle { model.disconnect(saved.id) }
            text("位置").performClick()
            text(label).performScrollTo().performClick()
            text("記住密碼").assertIsOn().performClick()
            text("連線").performClick()
            await("Library.zip")
            assertFalse(store.options(saved.id).any)
            ui.runOnIdle { model.disconnect(saved.id, forget = true) }
            ui.waitUntil(10000) { model.remotes[saved.id] == null }
        }
    }

    @Test fun browseNetworkLocationsAndConfirmFirstSftpConnection() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("networkFixture") == "true")
        val password = fixturePassword().let { chars -> String(chars).also { chars.fill('\u0000') } }
        val prefs = ui.activity.getSharedPreferences("samba", 0)
        for (protocol in listOf(Protocol.FTP, Protocol.NFS, Protocol.SFTP)) {
            val tag = protocol.name.lowercase()
            val label = "Test " + protocol.name
            add(protocol)
            field(tag + "Host").performTextReplacement("localhost")
            if (protocol != Protocol.FTP) field(tag + "Share").performTextReplacement("/srv/storage")
            if (protocol == Protocol.NFS) {
                field("nfsMountPort").performTextReplacement("2049")
            } else {
                field(tag + "Port").performTextReplacement(if (protocol == Protocol.SFTP) "2222" else "2121")
                field(tag + "Username").performTextReplacement("tester")
                field(tag + "Password").performTextReplacement(password)
            }
            field(tag + "Name").performTextReplacement(label)
            text("連線").performClick()
            if (protocol == Protocol.SFTP) {
                await("確認 SFTP 主機指紋")
                assertFalse(RemoteProfiles(prefs).saved.any { it.name == label })
                text("信任並連線").performClick()
            }
            await("Library.zip")
            val profile = RemoteProfiles(prefs).saved.single { it.name == label }
            assertEquals(protocol, profile.protocol)
            assertFalse(prefs.getString("shares", "")!!.contains(password))
            if (protocol == Protocol.SFTP) assertTrue(profile.hostKey.startsWith("SHA256:"))
            text("Library.zip").performClick()
            await("Samples")
            text("Samples").performClick()
            await("Tiny.txt")
            text("Tiny.txt").performClick()
            await("UTF-8  ·  唯讀預覽")
            ui.onNodeWithContentDescription("關閉編輯器").performClick()
            text("位置").performClick()
            ui.onNodeWithContentDescription("管理連線 " + label).performClick()
            text("移除連線").performClick()
            text("移除").performClick()
            ui.waitUntil(5_000) { RemoteProfiles(prefs)[profile.id] == null }
            ui.onAllNodesWithText("私人空間").filter(hasAnyAncestor(isDialog())).onFirst().performClick()
        }
    }
}
