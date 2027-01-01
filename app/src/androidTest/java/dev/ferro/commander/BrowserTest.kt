package dev.ferro.commander

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.exifinterface.media.ExifInterface
import dev.ferro.commander.core.ErrorCode
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class BrowserTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun text(label: String) = ui.onNodeWithText(label)
    private fun icon(label: String) = ui.onNodeWithContentDescription(label)
    private fun pane(index: Int) = ui.onNodeWithTag("pane-$index")
    private fun waitFor(label: String) {
        ui.waitUntil(10_000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun exifPreviewReadsThePhotoTimestampInsteadOfItsModificationTime() {
        val photo = File(File(ui.activity.filesDir, PRIVATE), "photo.jpg")
        assertFalse(photo.exists())
        try {
            val pixels = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            photo.outputStream().use { pixels.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            pixels.recycle()
            ExifInterface(photo).apply {
                setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2020:05:07 16:38:42")
                saveAttributes()
            }
            text(ui.str(R.string.nav_refresh)).performClick()
            waitFor(photo.name)
            icon(ui.str(R.string.cd_select_item, photo.name)).performClick()
            text(ui.str(R.string.action_more)).performClick()
            text(ui.str(R.string.action_batch_rename)).performClick()
            ui.onNodeWithTag("nameMask").performTextReplacement("[T4][YMD]_[hms]_[N]")
            waitFor("20200507_163842_photo.jpg")
            text(ui.str(R.string.action_start_rename)).assertIsEnabled()
        } finally {
            photo.delete()
        }
    }

    @Test fun batchRenamePreviewsConflictsAppliesRulesAndUndoesAfterClosing() {
        val root = File(ui.activity.filesDir, PRIVATE)
        val originals = listOf(File(root, "first.txt"), File(root, "second.txt"))
        val outputs = listOf(File(root, "img-01.txt"), File(root, "img-02.txt"))
        assertFalse((originals + outputs).any { it.exists() })
        try {
            originals.forEach { it.writeText(it.name) }
            text(ui.str(R.string.nav_refresh)).performClick()
            waitFor("first.txt")
            icon(ui.str(R.string.cd_select_all)).performClick()
            text(ui.str(R.string.action_more)).performClick()
            text(ui.str(R.string.action_batch_rename)).performClick()
            ui.onNodeWithTag("nameMask").performTextReplacement("same")
            waitFor(ui.errText(ErrorCode.RENAME_DUPLICATE_TARGET))
            text(ui.str(R.string.action_start_rename)).assertIsNotEnabled()
            ui.onNodeWithTag("nameMask").performTextReplacement("img-[C:2]")
            waitFor("img-02.txt")
            assertTrue(originals.all { it.exists() })
            text(ui.str(R.string.action_save_preset)).performClick()
            ui.onNode(hasAnyAncestor(isDialog()) and hasSetTextAction()).performTextInput("photos")
            text(ui.str(R.string.action_ok)).performClick()
            icon(ui.str(R.string.cd_reset_rules)).performClick()
            icon(ui.str(R.string.cd_presets_and_history)).performClick()
            text("photos").performClick()
            waitFor("img-02.txt")
            text(ui.str(R.string.action_start_rename)).assertIsEnabled().performClick()
            ui.waitUntil(10_000) { outputs.all { it.isFile } }
            icon(ui.str(R.string.cd_more_options)).performClick()
            text(ui.str(R.string.menu_undo_batch_rename)).performClick()
            text(ui.str(R.string.action_undo)).performClick()
            ui.waitUntil(10_000) { originals.all { it.isFile } }
            originals.forEach { assertEquals(it.name, it.readText()) }
            assertTrue(outputs.none { it.exists() })
        } finally {
            (originals + outputs).forEach { it.delete() }
        }
    }

    @Test fun batchPreviewReordersCounterAndSupportsSearchReplace() {
        val root = File(ui.activity.filesDir, PRIVATE)
        val originals = listOf(File(root, "p1.jpg"), File(root, "p2.jpg"))
        assertFalse(originals.any { it.exists() })
        try {
            originals.forEach { it.writeText(it.name) }
            text(ui.str(R.string.nav_refresh)).performClick()
            waitFor("p2.jpg")
            icon(ui.str(R.string.cd_select_all)).performClick()
            text("p1.jpg").performTouchInput { longClick() }
            text(ui.str(R.string.action_batch_rename)).performClick()
            text(ui.str(R.string.rename_tab_counter)).performClick()
            text(ui.str(R.string.action_append_counter)).performClick()
            waitFor("p1_1.jpg")
            icon(ui.str(R.string.cd_reorder_item, "p1.jpg")).performTouchInput {
                swipe(center, center.copy(y = center.y + height * 1.65f))
            }
            waitFor("p1_2.jpg")
            text(ui.str(R.string.rename_tab_replace)).performClick()
            ui.onNodeWithTag("find").performTextInput("p")
            ui.onNodeWithTag("replacement").performTextInput("photo")
            waitFor("photo2_1.jpg")
            icon(ui.str(R.string.cd_close_batch_rename)).performClick()
            text(ui.plural(R.plurals.selected_count, 2)).assertExists()
            assertTrue(originals.all { it.isFile })
        } finally {
            originals.forEach { it.delete() }
        }
    }

    @Test fun longPressOpensActionsForTheWholeSelection() {
        val root = File(ui.activity.filesDir, PRIVATE)
        val input = listOf(File(root, "one.txt"), File(root, "two.txt"))
        assertFalse(input.any { it.exists() })
        try {
            input.forEach { it.writeText("test") }
            text(ui.str(R.string.nav_refresh)).performClick()
            waitFor("one.txt")
            text("one.txt").performTouchInput { longClick() }
            text(ui.plural(R.plurals.selected_count, 1)).assertExists()
            text("two.txt").performClick()
            icon(ui.str(R.string.cd_select_item, "one.txt")).performTouchInput { longClick() }
            text(ui.str(R.string.action_copy_to_other_pane)).assertExists()
            ui.onAllNodesWithText(ui.plural(R.plurals.selected_count, 2)).assertCountEquals(2)
        } finally {
            input.forEach { it.delete() }
        }
    }

    @Test fun exportListUsesOtherPaneAndPreservesVisibleOrder() {
        val root = File(ui.activity.filesDir, PRIVATE)
        val input = listOf(File(root, "b.txt"), File(root, "a.txt"))
        val folder = File(root, "lists")
        val output = File(folder, ui.str(R.string.default_list_filename))
        assertFalse(folder.exists() || input.any { it.exists() })
        try {
            input.forEach { it.writeText("test") }
            folder.mkdir()
            text(ui.str(R.string.nav_refresh)).performClick()
            text("B").performClick()
            waitFor(folder.name)
            text(folder.name).performClick()
            text("A").performClick()
            input.forEach { icon(ui.str(R.string.cd_select_item, it.name)).performClick() }
            text(ui.str(R.string.action_more)).performClick()
            text(ui.str(R.string.menu_export_list)).performClick()
            text(ui.str(R.string.action_generate)).performClick()
            ui.waitUntil(10_000) { output.exists() && output.length() > 0 }
            assertEquals("a.txt\nb.txt\n", output.readText())
            text("B").performClick()
            waitFor(output.name)
            icon(ui.str(R.string.cd_parent_folder)).performClick()
        } finally {
            input.forEach { it.delete() }
            output.delete()
            folder.delete()
        }
    }

    @Test fun conflictShowsBothSizesAndCanRenameOrOverwrite() {
        val root = File(ui.activity.filesDir, PRIVATE)
        val input = File(root, "conflict.txt")
        val folder = File(root, "destination")
        val old = File(folder, input.name)
        val renamed = File(folder, "conflict (1).txt")
        assertFalse(input.exists() || folder.exists())
        try {
            input.writeText("incoming")
            folder.mkdir()
            old.writeText("old")
            text(ui.str(R.string.nav_refresh)).performClick()
            waitFor(input.name)
            icon(ui.str(R.string.cd_select_item, input.name)).performClick()
            text(ui.str(R.string.action_copy)).performClick()
            text(folder.name).performClick()
            waitFor(input.name)
            text(ui.str(R.string.paste_here)).performClick()
            waitFor(ui.str(R.string.conflict_title))
            ui.onNode(hasAnyAncestor(isDialog()) and hasText(ui.str(R.string.size_bytes_exact, ui.num(8)), substring = true)).assertExists()
            ui.onNode(hasAnyAncestor(isDialog()) and hasText(ui.str(R.string.size_bytes_exact, ui.num(3)), substring = true)).assertExists()
            text(ui.str(R.string.action_rename)).performClick()
            text(ui.str(R.string.action_ok)).performClick()
            waitFor(renamed.name)
            assertEquals("incoming", renamed.readText())
            assertEquals("old", old.readText())
            text("A").performClick()
            icon(ui.str(R.string.cd_select_item, input.name)).performClick()
            text(ui.str(R.string.action_move)).performClick()
            text(ui.str(R.string.paste_here)).performClick()
            waitFor(ui.str(R.string.conflict_title))
            text(ui.str(R.string.action_overwrite)).performClick()
            ui.waitUntil(10_000) { !input.exists() }
            assertEquals("incoming", old.readText())
            icon(ui.str(R.string.cd_parent_folder)).performClick()
        } finally {
            input.delete()
            old.delete()
            renamed.delete()
            folder.delete()
        }
    }

    @Test fun advancedSelectionIsAvailableByLongPressAndRemembersConditions() {
        val root = File(ui.activity.filesDir, PRIVATE)
        val file = File(root, "sample.TXT")
        val folder = File(root, "samples.txt")
        assertFalse(file.exists() || folder.exists())
        try {
            file.writeText("test")
            folder.mkdir()
            text(ui.str(R.string.nav_refresh)).performClick()
            waitFor(file.name)
            icon(ui.str(R.string.cd_select_all)).performTouchInput { longClick() }
            ui.onNode(hasSetTextAction()).performTextInput("*.txt")
            text(ui.str(R.string.selection_scope_files)).performClick()
            text(ui.plural(R.plurals.matching_items_count, 1)).assertExists()
            text(ui.str(R.string.action_select)).performClick()
            text(ui.plural(R.plurals.selected_count, 1)).assertExists()
            ui.activityRule.scenario.recreate()
            icon(ui.str(R.string.cd_advanced_select)).performClick()
            icon(ui.str(R.string.cd_selection_history)).performClick()
            text("*.txt").performClick()
            text(ui.plural(R.plurals.matching_items_count, 2)).assertExists()
            text(ui.str(R.string.action_invert_selection)).performClick()
            text(ui.plural(R.plurals.selected_count, 1)).assertExists()
            icon(ui.str(R.string.cd_advanced_select)).performClick()
            ui.onNode(hasSetTextAction()).performTextInput("*")
            text(ui.str(R.string.selection_scope_folders)).performClick()
            text(ui.str(R.string.action_remove_selection)).performClick()
            text(ui.plural(R.plurals.selected_count, 1)).assertDoesNotExist()
            icon(ui.str(R.string.cd_select_all)).performClick()
            text(ui.plural(R.plurals.selected_count, 2)).assertExists()
        } finally {
            file.delete()
            folder.delete()
        }
    }

    @Test fun localRefreshHidesIndicatorAndFilenameRowsPersist() {
        val files = List(3) { File(File(ui.activity.filesDir, PRIVATE), "wide-name-".repeat(13) + "$it.txt") }
        val file = files.first()
        fun choose(lines: Int) {
            icon(ui.str(R.string.cd_more_options)).performClick()
            text(ui.str(R.string.menu_settings)).performClick()
            ui.onNodeWithTag("settingsNameLines").performScrollTo().performClick()
            text(ui.plural(R.plurals.name_lines_option, lines)).performClick()
            icon(ui.str(R.string.cd_close_settings)).performClick()
        }
        try {
            for (added in files) {
                assertTrue(added.createNewFile())
                pane(0).performTouchInput { swipeDown() }
                waitFor(added.name)
                ui.waitUntil(5000) { ui.onAllNodesWithTag("refresh-0").fetchSemanticsNodes().isEmpty() }
            }
            val height = ui.onNodeWithText(file.name, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.height
            choose(3)
            assertEquals(3, ui.activity.getSharedPreferences("browser", 0).getInt("nameLines", -1))
            assertTrue(ui.onNodeWithText(file.name, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.height > height * 2)
            ui.activityRule.scenario.recreate()
            waitFor(file.name)
            assertTrue(ui.onNodeWithText(file.name, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.height > height * 2)
            icon(ui.str(R.string.cd_view_grid)).performClick()
            val tall = ui.onNodeWithText(file.name, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.height
            choose(1)
            assertTrue(ui.onNodeWithText(file.name, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.height < tall / 2)
            icon(ui.str(R.string.cd_view_list)).performClick()
        } finally {
            files.forEach { it.delete() }
        }
    }

    @Test fun swipeRefreshSortAndCancelPasteReturnToSource() {
        val root = File(ui.activity.filesDir, PRIVATE)
        val alpha = File(root, "alpha.txt")
        val beta = File(root, "beta.txt")
        assertFalse(alpha.exists() || beta.exists())
        try {
            pane(0).performTouchInput { swipeLeft() }
            pane(1).performTouchInput { swipeRight() }
            alpha.writeText("a")
            beta.writeText("b")
            pane(0).performTouchInput { swipeDown() }
            waitFor("beta.txt")
            icon(ui.str(R.string.cd_sort_descending)).performClick()
            icon(ui.str(R.string.cd_sort_ascending)).assertExists()
            ui.waitUntil(5000) {
                text("beta.txt").fetchSemanticsNode().boundsInRoot.top <
                    text("alpha.txt").fetchSemanticsNode().boundsInRoot.top
            }
            for (action in listOf(ui.str(R.string.action_move), ui.str(R.string.action_copy))) {
                icon(ui.str(R.string.cd_select_item, "beta.txt")).performClick()
                text(action).performClick()
                pane(1).assertExists()
                icon(ui.str(R.string.cd_cancel_paste)).performClick()
                pane(0).assertExists()
                icon(ui.str(R.string.cd_sort_ascending)).assertExists()
            }
            assertEquals("b", beta.readText())
        } finally {
            alpha.delete()
            beta.delete()
        }
    }

    @Test fun createSelectCopyAcrossPanesAndConfirmDelete() {
        val root = File(ui.activity.filesDir, PRIVATE)
        val output = File(root, "out")
        val input = File(root, "note.txt")
        assertFalse(input.exists())
        assertFalse(output.exists())
        try {
            icon(ui.str(R.string.cd_add)).performClick()
            text(ui.str(R.string.menu_new_folder)).performClick()
            ui.onNode(hasSetTextAction()).performTextInput("out")
            text(ui.str(R.string.action_ok)).performClick()
            waitFor("out")
            icon(ui.str(R.string.cd_add)).performClick()
            text(ui.str(R.string.menu_new_file)).performClick()
            ui.onNode(hasSetTextAction()).performTextInput("note.txt")
            text(ui.str(R.string.action_ok)).performClick()
            waitFor("note.txt")
            icon(ui.str(R.string.cd_select_item, "note.txt")).performClick()
            text(ui.str(R.string.action_copy)).performClick()
            waitFor("out")
            text("out").performClick()
            icon(ui.str(R.string.cd_parent_folder)).assertExists()
            text(ui.str(R.string.paste_here)).performClick()
            waitFor("note.txt")
            assertTrue(File(output, "note.txt").isFile)
            icon(ui.str(R.string.cd_select_item, "note.txt")).performClick()
            text(ui.str(R.string.action_delete)).performClick()
            text(ui.str(R.string.action_cancel)).performClick()
            assertTrue(File(output, "note.txt").isFile)
            text(ui.str(R.string.action_delete)).performClick()
            ui.onNode(hasText(ui.str(R.string.action_delete_permanently)) and hasClickAction()).performClick()
            ui.waitUntil(5000) { !File(output, "note.txt").exists() }
            assertTrue(input.isFile)
            icon(ui.str(R.string.cd_parent_folder)).performClick()
        } finally {
            input.delete()
            File(output, "note.txt").delete()
            output.delete()
        }
    }

    @Test fun editAndArchiveText() {
        val root = File(ui.activity.filesDir, PRIVATE)
        val input = File(root, "draft.txt")
        val archive = File(root, "draft.txt.zip")
        val output = File(root, "expanded")
        assertFalse(input.exists() || archive.exists() || output.exists())
        try {
            icon(ui.str(R.string.cd_add)).performClick()
            text(ui.str(R.string.menu_new_file)).performClick()
            ui.onNode(hasSetTextAction()).performTextInput("draft.txt")
            text(ui.str(R.string.action_ok)).performClick()
            waitFor("draft.txt")
            text("draft.txt").performClick()
            waitFor(ui.str(R.string.action_save))
            icon(ui.str(R.string.cd_text_content)).performTextInput("Ferro")
            text(ui.str(R.string.action_save)).performClick()
            ui.waitUntil(10_000) { input.readText() == "Ferro" }
            waitFor("draft.txt")
            icon(ui.str(R.string.cd_item_actions, "draft.txt")).performClick()
            text(ui.str(R.string.menu_compress_zip)).performClick()
            text(ui.str(R.string.action_ok)).performClick()
            waitFor("draft.txt.zip")
            icon(ui.str(R.string.cd_item_actions, "draft.txt.zip")).performClick()
            text(ui.str(R.string.action_extract)).performClick()
            ui.onNode(hasSetTextAction()).performTextReplacement("expanded")
            text(ui.str(R.string.action_ok)).performClick()
            waitFor("expanded")
            assertEquals("Ferro", File(output, "draft.txt").readText())
        } finally {
            input.delete()
            archive.delete()
            File(output, "draft.txt").delete()
            output.delete()
        }
    }
}
