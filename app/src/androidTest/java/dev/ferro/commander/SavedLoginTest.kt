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
        text("書籤").performClick()
        text("Fixture").performClick()
        text("記住私鑰").assertIsOn()
        text("記住 Passphrase").assertIsOn()
        if (phase == null) {
            ui.runOnIdle { model.login!!.importError = "私鑰不可為空" }
            ui.activityRule.scenario.recreate()
            text("連線").assertIsNotEnabled()
            text("改用原來的私鑰").performClick()
            text("連線").assertIsEnabled()
            ui.onNodeWithTag("sftpPassphrase").performTextReplacement(java.util.UUID.randomUUID().toString())
            text("連線").performClick()
            ui.waitUntil(15000) { model.login?.error != null }
            assertTrue(model.login?.error?.contains("Passphrase") == true)
            ui.onNodeWithTag("sftpPassphrase").performTextClearance()
        }
        text("連線").performClick()
        if (phase == "cancel") {
            ui.waitUntil(60_000) { model.login?.error != null }
            assertTrue(model.login?.error?.contains("解鎖") == true)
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
