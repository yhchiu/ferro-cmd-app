package dev.ferro.commander

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.ferro.commander.core.ErrorCode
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
        text(ui.str(R.string.nav_locations)).performClick()
        text(ui.str(R.string.network_add_connection, protocol.title)).performScrollTo().performClick()
    }
    private fun await(label: String) {
        ui.waitUntil(20_000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun credentialsAreOptInAndKeyModeRequiresAFile() {
        for (protocol in listOf(Protocol.SMB, Protocol.FTP, Protocol.SFTP)) {
            add(protocol)
            text(ui.str(R.string.remember_password)).assertIsOff().performClick()
            text(ui.str(R.string.unlock_with_biometrics)).assertIsOff()
            if (protocol == Protocol.SFTP) {
                text(ui.str(R.string.auth_mode_private_key)).performClick()
                field("sftpPassword").assertDoesNotExist()
                text(ui.str(R.string.remember_private_key)).assertIsOff()
                text(ui.str(R.string.remember_passphrase)).assertIsOff()
                field("sftpHost").performTextReplacement("nas.example")
                field("sftpUsername").performTextReplacement("tester")
                text(ui.str(R.string.action_connect)).performClick()
                await(ui.errText(ErrorCode.SFTP_KEY_REQUIRED))
            }
            text(ui.str(R.string.action_cancel)).performClick()
        }
    }

    @Test fun protocolFieldsAndValidation() {
        add(Protocol.FTP)
        field("ftpPort").assertTextContains("21")
        field("ftpShare").assertTextContains("/")
        field("ftpGuest").performClick()
        field("ftpPassword").assertDoesNotExist()
        text(ui.str(R.string.ftp_plaintext_warning)).assertExists()
        text(ui.str(R.string.action_cancel)).performClick()
        add(Protocol.SFTP)
        field("sftpPort").assertTextContains("22")
        field("sftpGuest").assertDoesNotExist()
        field("sftpPassword").assertExists()
        text(ui.str(R.string.action_cancel)).performClick()
        add(Protocol.NFS)
        field("nfsPort").assertTextContains("2049")
        field("nfsPassword").assertDoesNotExist()
        field("nfsHost").performTextReplacement("nas.example")
        field("nfsShare").performTextReplacement("/data")
        field("nfsUid").performTextReplacement("-1")
        text(ui.str(R.string.action_connect)).performClick()
        await(ui.errText(ErrorCode.REMOTE_NFS_IDS_INVALID))
        text(ui.str(R.string.action_cancel)).performClick()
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
            text(ui.str(R.string.remember_password)).performClick()
            text(ui.str(R.string.action_connect)).performClick()
            if (protocol == Protocol.SFTP) {
                await(ui.str(R.string.sftp_host_key_title))
                text(ui.str(R.string.sftp_trust_and_connect)).performClick()
            }
            await("Library.zip")
            val saved = RemoteProfiles(prefs).saved.single { it.name == label }
            assertEquals(Remember(password = true), store.options(saved.id))
            assertFalse(prefs.all.values.any { it.toString().contains(password) })
            ui.runOnIdle { model.disconnect(saved.id) }
            text(ui.str(R.string.nav_locations)).performClick()
            text(label).performScrollTo().performClick()
            text(ui.str(R.string.remember_password)).assertIsOn().performClick()
            text(ui.str(R.string.action_connect)).performClick()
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
                field("nfsMountPort").performTextReplacement("20048")
            } else {
                field(tag + "Port").performTextReplacement(if (protocol == Protocol.SFTP) "2222" else "2121")
                field(tag + "Username").performTextReplacement("tester")
                field(tag + "Password").performTextReplacement(password)
            }
            field(tag + "Name").performTextReplacement(label)
            text(ui.str(R.string.action_connect)).performClick()
            if (protocol == Protocol.SFTP) {
                await(ui.str(R.string.sftp_host_key_title))
                assertFalse(RemoteProfiles(prefs).saved.any { it.name == label })
                text(ui.str(R.string.sftp_trust_and_connect)).performClick()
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
            await(ui.str(R.string.editor_status_readonly))
            ui.onNodeWithContentDescription(ui.str(R.string.cd_close_editor)).performClick()
            text(ui.str(R.string.nav_locations)).performClick()
            ui.onNodeWithContentDescription(ui.str(R.string.cd_manage_connection, label)).performClick()
            text(ui.str(R.string.network_remove_connection)).performClick()
            text(ui.str(R.string.action_remove)).performClick()
            ui.waitUntil(5_000) { RemoteProfiles(prefs)[profile.id] == null }
            ui.onAllNodesWithText(ui.str(R.string.storage_private)).filter(hasAnyAncestor(isDialog())).onFirst().performClick()
        }
    }
}
