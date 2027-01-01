package dev.ferro.commander

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import dev.ferro.commander.core.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SavedLoginTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(ui.activity)[CommanderModel::class.java]
    private val prefs get() = ui.activity.getSharedPreferences("samba", 0)
    private val phase get() = InstrumentationRegistry.getArguments().getString("lockPhase")
    private fun text(label: String) = ui.onNodeWithText(label)

    @Test fun rememberReconnectAndRemove() = keyFixture { input ->
        val store = KeystoreCredentials(ui.activity)
        val fields = Remember(key = true, passphrase = true, locked = phase != null)
        val model = ui.runOnIdle { vm }
        fun mounted() {
            ui.waitUntil(60_000) { model.login == null || model.login?.error != null }
            assertNull(model.login?.error)
            ui.waitUntil(15_000) { ui.onAllNodesWithText("Example.txt").fetchSemanticsNodes().isNotEmpty() }
        }

        if (phase == null || phase == "create") {
            val profile = RemoteProfile("localhost", "/", Protocol.SFTP, 2622, username = "nobody",
                privateKeyLogin = true, name = "Fixture")
            input.nextKey().close()
            val encrypted = input.nextKey()
            val pin = assertThrows(HostKeyRequired::class.java) {
                SftpStorage.connectKey(profile, byteArrayOf(), charArrayOf()).close()
            }
            ui.runOnIdle {
                model.showLogin(protocol = Protocol.SFTP)
                model.connect(encrypted, fields, ui.activity::requestUnlock) { profile.copy(hostKey = pin.fingerprint) }
            }
            mounted()
            assertTrue(encrypted.key!!.all { it == 0.toByte() })
            assertTrue(RemoteProfiles(prefs)[profile.id]!!.privateKeyLogin)
            assertEquals(fields, store.options(profile.id))
            ui.runOnIdle { model.bookmark(model.pane.folder) }
            if (phase == "create") return@keyFixture
            ui.runOnIdle {
                val current = checkNotNull(model.remotes[profile.id])
                kotlinx.coroutines.runBlocking {
                    model.remotes.update(profile.id, current.copy(username = "other"))
                    model.reconcileLogin(profile.id)
                    assertFalse(model.store.sources.any { it.id == profile.id })
                    model.remotes.update(profile.id, current)
                }
            }
        }

        val saved = RemoteProfiles(prefs).saved.single { it.name == "Fixture" }
        assertTrue(model.bookmarks.any { it.source == saved.id })
        text(ui.str(R.string.nav_bookmarks)).performClick()
        text("Fixture").performClick()
        text(ui.str(R.string.remember_private_key)).assertIsOn()
        text(ui.str(R.string.remember_passphrase)).assertIsOn()
        if (phase == null) {
            ui.runOnIdle { model.login!!.importError = UiText.Resource(ErrorCode.SFTP_KEY_SIZE_INVALID.stringRes()) }
            ui.activityRule.scenario.recreate()
            text(ui.str(R.string.action_connect)).assertIsNotEnabled()
            text(ui.str(R.string.sftp_key_use_previous)).performClick()
            text(ui.str(R.string.action_connect)).assertIsEnabled()
            ui.onNodeWithTag("sftpPassphrase").performTextReplacement(java.util.UUID.randomUUID().toString())
            text(ui.str(R.string.action_connect)).performClick()
            ui.waitUntil(15000) { model.login?.error != null }
            assertEquals(UiText.Resource(ErrorCode.SFTP_KEY_PARSE_FAILED.stringRes()), model.login?.error)
            ui.onNodeWithTag("sftpPassphrase").performTextClearance()
        }
        text(ui.str(R.string.action_connect)).performClick()
        if (phase == "cancel") {
            ui.waitUntil(60_000) { model.login?.error != null }
            assertEquals(UiText.Resource(ErrorCode.CREDENTIAL_NOT_UNLOCKED.stringRes()), model.login?.error)
            assertEquals(fields, store.options(saved.id))
            return@keyFixture
        }
        mounted()
        ui.runOnIdle { model.disconnect(saved.id, forget = true) }
        ui.waitUntil(5000) { model.remotes[saved.id] == null && model.bookmarks.none { it.source == saved.id } }
        assertNull(RemoteProfiles(prefs)[saved.id])
        assertEquals(Remember(), store.options(saved.id))
        assertFalse(model.bookmarks.any { it.source == saved.id })
    }
}
