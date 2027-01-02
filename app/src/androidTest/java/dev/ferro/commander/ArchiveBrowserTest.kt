package dev.ferro.commander

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class ArchiveBrowserTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private fun text(label: String) = ui.onNodeWithText(label)
    private fun icon(label: String) = ui.onNodeWithContentDescription(label)
    private fun await(label: String) {
        ui.waitUntil(15_000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun browseSearchPreviewAndCopySelectionAcrossPanes() {
        val root = File(ui.activity.filesDir, PRIVATE)
        val archive = File(root, "Examples.zip")
        val outputs = listOf(File(root, "alpha.txt"), File(root, "beta.txt"))
        assertFalse(archive.exists() || outputs.any { it.exists() })
        try {
            ZipOutputStream(archive.outputStream()).use { zip ->
                for (name in listOf("beta", "alpha", "gamma")) {
                    zip.putNextEntry(ZipEntry("Samples/$name.txt"))
                    zip.write(name.toByteArray())
                    zip.closeEntry()
                }
            }
            text(ui.str(R.string.nav_refresh)).performClick()
            await(archive.name)
            text(archive.name).performClick()
            await(ui.str(R.string.zip_read_only_badge))
            text(ui.str(R.string.action_extract_all)).assertExists()
            icon(ui.str(R.string.cd_search)).performClick()
            ui.onNode(hasSetTextAction()).performTextInput("beta")
            await("beta.txt")
            text("alpha.txt").assertDoesNotExist()
            icon(ui.str(R.string.cd_close_search)).performClick()
            await("Samples")
            text("Samples").performClick()
            await("alpha.txt")
            icon(ui.str(R.string.cd_sort_descending)).performClick()
            icon(ui.str(R.string.cd_sort_ascending)).assertExists()
            ui.activityRule.scenario.recreate()
            await("beta.txt")
            text("alpha.txt").performClick()
            await(ui.str(R.string.editor_status_readonly))
            icon(ui.str(R.string.cd_text_content)).assertTextContains("alpha")
            text(ui.str(R.string.action_save)).assertDoesNotExist()
            icon(ui.str(R.string.cd_close_editor)).performClick()
            icon(ui.str(R.string.cd_select_item, "alpha.txt")).performClick()
            icon(ui.str(R.string.cd_select_item, "beta.txt")).performClick()
            text(ui.str(R.string.action_move)).assertDoesNotExist()
            text(ui.str(R.string.action_delete)).assertDoesNotExist()
            text(ui.str(R.string.action_copy)).performClick()
            text(ui.str(R.string.paste_here)).performClick()
            ui.waitUntil(10_000) { outputs.all { it.exists() && it.readText() == it.nameWithoutExtension } }
            assertFalse(File(root, "gamma.txt").exists())
            text("A").performClick()
            icon(ui.str(R.string.cd_parent_folder)).performClick()
            await("Samples")
            icon(ui.str(R.string.cd_parent_folder)).performClick()
            await(archive.name)
            text(ui.str(R.string.zip_read_only_badge)).assertDoesNotExist()
        } finally {
            outputs.forEach { it.delete() }
            archive.delete()
        }
    }

    private fun inspectLargeLog() {
        await("events.log")
        text("events.log").performClick()
        await(ui.str(R.string.viewer_byte_range, ui.num(0), ui.num(16384), ui.num(5368709120L)))
        text(ui.str(R.string.viewer_end)).performClick()
        ui.waitUntil(20_000) {
            ui.onAllNodesWithText("END-OF-LOG", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithTag("fileRows").performScrollToIndex(0)
        text(ui.str(R.string.viewer_end)).performClick()
        ui.waitUntil(20_000) {
            ui.onAllNodesWithText("END-OF-LOG", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        text(ui.str(R.string.viewer_previous_page)).performClick()
        await(ui.str(R.string.viewer_byte_range, ui.num(5368676352L), ui.num(5368692736L), ui.num(5368709120L)))
        repeat(2) {
            text(ui.str(R.string.viewer_switch_hex)).assertIsEnabled().performClick()
            await(ui.str(R.string.viewer_switch_text))
            text(ui.str(R.string.viewer_switch_text)).assertIsEnabled().performClick()
            await(ui.str(R.string.viewer_switch_hex))
        }
        icon(ui.str(R.string.cd_close_viewer)).performClick()
    }

    @Test fun browseSparseLog() {
        val file = File(File(ui.activity.filesDir, PRIVATE), "events.log")
        assertTrue(file.createNewFile())
        try {
            java.io.RandomAccessFile(file, "rw").use {
                it.seek((5L shl 30) - 11)
                it.writeBytes("END-OF-LOG\n")
            }
            text(ui.str(R.string.nav_refresh)).performClick()
            inspectLargeLog()
        } finally {
            file.delete()
        }
    }

    /** They were enabled before the first page was asked for, and a touch at that moment was lost. */
    @Test fun buttonsOfTheViewerWaitForTheFirstPage() {
        val file = File(File(ui.activity.filesDir, PRIVATE), "events.log")
        file.outputStream().channel.use { it.write(java.nio.ByteBuffer.allocate(1), SIZE - 1) }
        try {
            text(ui.str(R.string.nav_refresh)).performClick()
            await("events.log")
            ui.mainClock.autoAdvance = false
            text("events.log").performClick()
            val end = hasText(ui.str(R.string.viewer_end)) and isEnabled()
            var frames = 0
            while (ui.onAllNodes(end).fetchSemanticsNodes().isEmpty()) {
                assertTrue("The viewer does not open", frames++ < 1_000)
                Thread.sleep(10)
                ui.mainClock.advanceTimeByFrame()
            }
            text(ui.str(R.string.viewer_byte_range, ui.num(0), ui.num(16384), ui.num(SIZE))).assertExists()
            ui.mainClock.autoAdvance = true
            icon(ui.str(R.string.cd_close_viewer)).performClick()
        } finally {
            file.delete()
        }
    }

    @Test fun browseRemoteZipPreviewImageAndCancelBulkExtraction() {
        val port = InstrumentationRegistry.getArguments().getString("zipPort")
        assumeTrue(port != null)
        val model = ui.runOnIdle { ui.activity.model }
        val existing = model.remotes.saved.map { it.id }
        text(ui.str(R.string.nav_locations)).performClick()
        text(ui.str(R.string.network_add_connection, "Samba")).performClick()
        ui.onNodeWithTag("smbHost").performTextReplacement("localhost")
        ui.onNodeWithTag("smbPort").performTextReplacement(port!!)
        ui.onNodeWithTag("smbShare").performTextReplacement("Public")
        ui.onNodeWithTag("smbGuest").performClick()
        text(ui.str(R.string.action_connect)).performClick()
        if (InstrumentationRegistry.getArguments().getString("largeZipPort") == port) {
            await("Big.zip")
            text("Big.zip").performClick()
            inspectLargeLog()
            icon(ui.str(R.string.cd_parent_folder)).performClick()
        }
        await("Library.zip")
        text("Library.zip").performClick()
        await("Samples")
        text("Samples").performClick()
        await("Tiny.txt")
        text("Tiny.txt").performClick()
        await(ui.str(R.string.editor_status_readonly))
        icon(ui.str(R.string.cd_text_content)).assertTextContains("Hello from the Samba ZIP", substring = true)
        icon(ui.str(R.string.cd_close_editor)).performClick()
        text("Picture.png").performClick()
        ui.waitUntil(10_000) { ui.onAllNodesWithContentDescription(ui.str(R.string.cd_image_preview)).fetchSemanticsNodes().isNotEmpty() }
        icon(ui.str(R.string.cd_close_image_preview)).performClick()
        text(ui.str(R.string.action_extract_all)).performClick()
        text(ui.str(R.string.action_ok)).performClick()
        await(ui.str(R.string.download_title_confirm_extract))
        text(ui.str(R.string.action_cancel)).performClick()
        icon(ui.str(R.string.cd_parent_folder)).performClick()
        await("Media")
        text("Media").performClick()
        await("Huge.bin")
        text("Huge.bin").performClick()
        await(ui.str(R.string.download_title_choose_open))
        text(ui.str(R.string.action_stream_open)).assertIsEnabled()
        text(ui.str(R.string.action_cancel)).performClick()
        val added = model.remotes.saved.single { it.id !in existing }
        ui.runOnIdle { model.disconnect(added.id, forget = true) }
        ui.waitUntil(5000) { model.remotes[added.id] == null }
    }

    private companion object { const val SIZE = 20L shl 20 }
}
