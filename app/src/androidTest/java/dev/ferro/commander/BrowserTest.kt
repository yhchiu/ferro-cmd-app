package dev.ferro.commander

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.exifinterface.media.ExifInterface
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
            text("重新整理").performClick()
            waitFor(photo.name)
            icon("選取 photo.jpg").performClick()
            text("更多").performClick()
            text("批次重新命名").performClick()
            ui.onNodeWithTag("nameMask").performTextReplacement("[T4][YMD]_[hms]_[N]")
            waitFor("20200507_163842_photo.jpg")
            text("開始重新命名").assertIsEnabled()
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
            text("重新整理").performClick()
            waitFor("first.txt")
            icon("全選").performClick()
            text("更多").performClick()
            text("批次重新命名").performClick()
            ui.onNodeWithTag("nameMask").performTextReplacement("same")
            waitFor("有重複的目的名稱")
            text("開始重新命名").assertIsNotEnabled()
            ui.onNodeWithTag("nameMask").performTextReplacement("img-[C:2]")
            waitFor("img-02.txt")
            assertTrue(originals.all { it.exists() })
            text("儲存預設").performClick()
            ui.onNode(hasAnyAncestor(isDialog()) and hasSetTextAction()).performTextInput("photos")
            text("確定").performClick()
            icon("重設規則").performClick()
            icon("預設與歷程").performClick()
            text("photos").performClick()
            waitFor("img-02.txt")
            text("開始重新命名").assertIsEnabled().performClick()
            ui.waitUntil(10_000) { outputs.all { it.isFile } }
            icon("更多選項").performClick()
            text("復原批次重新命名").performClick()
            text("復原").performClick()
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
            text("重新整理").performClick()
            waitFor("p2.jpg")
            icon("全選").performClick()
            text("p1.jpg").performTouchInput { longClick() }
            text("批次重新命名").performClick()
            text("編號").performClick()
            text("將編號加到檔名末尾").performClick()
            waitFor("p1_1.jpg")
            icon("調整 p1.jpg 的順序").performTouchInput {
                swipe(center, center.copy(y = center.y + height * 1.65f))
            }
            waitFor("p1_2.jpg")
            text("搜尋取代").performClick()
            ui.onNodeWithTag("find").performTextInput("p")
            ui.onNodeWithTag("replacement").performTextInput("photo")
            waitFor("photo2_1.jpg")
            icon("關閉批次重新命名").performClick()
            text("已選取 2 項").assertExists()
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
            text("重新整理").performClick()
            waitFor("one.txt")
            text("one.txt").performTouchInput { longClick() }
            text("已選取 1 項").assertExists()
            text("two.txt").performClick()
            icon("選取 one.txt").performTouchInput { longClick() }
            text("複製到另一個窗格").assertExists()
            ui.onAllNodesWithText("已選取 2 項").assertCountEquals(2)
        } finally {
            input.forEach { it.delete() }
        }
    }

    @Test fun exportListUsesOtherPaneAndPreservesVisibleOrder() {
        val root = File(ui.activity.filesDir, PRIVATE)
        val input = listOf(File(root, "b.txt"), File(root, "a.txt"))
        val folder = File(root, "lists")
        val output = File(folder, "清單.txt")
        assertFalse(folder.exists() || input.any { it.exists() })
        try {
            input.forEach { it.writeText("test") }
            folder.mkdir()
            text("重新整理").performClick()
            text("B").performClick()
            waitFor(folder.name)
            text(folder.name).performClick()
            text("A").performClick()
            input.forEach { icon("選取 ${it.name}").performClick() }
            text("更多").performClick()
            text("產生清單").performClick()
            text("產生").performClick()
            ui.waitUntil(10_000) { output.exists() && output.length() > 0 }
            assertEquals("a.txt\nb.txt\n", output.readText())
            text("B").performClick()
            waitFor(output.name)
            icon("上一層").performClick()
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
            text("重新整理").performClick()
            waitFor(input.name)
            icon("選取 conflict.txt").performClick()
            text("複製").performClick()
            text(folder.name).performClick()
            waitFor(input.name)
            text("貼到這裡").performClick()
            waitFor("檔案已存在")
            ui.onNode(hasAnyAncestor(isDialog()) and hasText("8 B", substring = true)).assertExists()
            ui.onNode(hasAnyAncestor(isDialog()) and hasText("3 B", substring = true)).assertExists()
            text("重新命名").performClick()
            text("確定").performClick()
            waitFor(renamed.name)
            assertEquals("incoming", renamed.readText())
            assertEquals("old", old.readText())
            text("A").performClick()
            icon("選取 conflict.txt").performClick()
            text("移動").performClick()
            text("貼到這裡").performClick()
            waitFor("檔案已存在")
            text("覆寫").performClick()
            ui.waitUntil(10_000) { !input.exists() }
            assertEquals("incoming", old.readText())
            icon("上一層").performClick()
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
            text("重新整理").performClick()
            waitFor(file.name)
            icon("全選").performTouchInput { longClick() }
            ui.onNode(hasSetTextAction()).performTextInput("*.txt")
            text("檔案").performClick()
            text("符合 1 個項目").assertExists()
            text("選取").performClick()
            text("已選取 1 項").assertExists()
            ui.activityRule.scenario.recreate()
            icon("進階選取").performClick()
            icon("選取條件歷程").performClick()
            text("*.txt").performClick()
            text("符合 2 個項目").assertExists()
            text("反向選取").performClick()
            text("已選取 1 項").assertExists()
            icon("進階選取").performClick()
            ui.onNode(hasSetTextAction()).performTextInput("*")
            text("資料夾").performClick()
            text("移除選取").performClick()
            text("已選取 1 項").assertDoesNotExist()
            icon("全選").performClick()
            text("已選取 2 項").assertExists()
        } finally {
            file.delete()
            folder.delete()
        }
    }

    @Test fun localRefreshHidesIndicatorAndFilenameRowsPersist() {
        val files = List(3) { File(File(ui.activity.filesDir, PRIVATE), "wide-name-".repeat(13) + "$it.txt") }
        val file = files.first()
        fun choose(lines: Int) {
            icon("更多選項").performClick()
            text("檔名顯示行數").performClick()
            text("$lines 行").performClick()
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
            icon("格狀檢視").performClick()
            val tall = ui.onNodeWithText(file.name, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.height
            choose(1)
            assertTrue(ui.onNodeWithText(file.name, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.height < tall / 2)
            icon("清單檢視").performClick()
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
            icon("切換為遞減").performClick()
            icon("切換為遞增").assertExists()
            ui.waitUntil(5000) {
                text("beta.txt").fetchSemanticsNode().boundsInRoot.top <
                    text("alpha.txt").fetchSemanticsNode().boundsInRoot.top
            }
            for (action in listOf("移動", "複製")) {
                icon("選取 beta.txt").performClick()
                text(action).performClick()
                pane(1).assertExists()
                icon("取消貼上").performClick()
                pane(0).assertExists()
                icon("切換為遞增").assertExists()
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
            icon("新增").performClick()
            text("新增資料夾").performClick()
            ui.onNode(hasSetTextAction()).performTextInput("out")
            text("確定").performClick()
            waitFor("out")
            icon("新增").performClick()
            text("新增檔案").performClick()
            ui.onNode(hasSetTextAction()).performTextInput("note.txt")
            text("確定").performClick()
            waitFor("note.txt")
            icon("選取 note.txt").performClick()
            text("複製").performClick()
            waitFor("out")
            text("out").performClick()
            icon("上一層").assertExists()
            text("貼到這裡").performClick()
            waitFor("note.txt")
            assertTrue(File(output, "note.txt").isFile)
            icon("選取 note.txt").performClick()
            text("刪除").performClick()
            text("取消").performClick()
            assertTrue(File(output, "note.txt").isFile)
            text("刪除").performClick()
            ui.onNode(hasText("永久刪除") and hasClickAction()).performClick()
            ui.waitUntil(5000) { !File(output, "note.txt").exists() }
            assertTrue(input.isFile)
            icon("上一層").performClick()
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
            icon("新增").performClick()
            text("新增檔案").performClick()
            ui.onNode(hasSetTextAction()).performTextInput("draft.txt")
            text("確定").performClick()
            waitFor("draft.txt")
            text("draft.txt").performClick()
            waitFor("儲存")
            icon("文字內容").performTextInput("Ferro")
            text("儲存").performClick()
            ui.waitUntil(10_000) { input.readText() == "Ferro" }
            waitFor("draft.txt")
            icon("draft.txt 的操作").performClick()
            text("壓縮成 ZIP").performClick()
            text("確定").performClick()
            waitFor("draft.txt.zip")
            icon("draft.txt.zip 的操作").performClick()
            text("解壓縮").performClick()
            ui.onNode(hasSetTextAction()).performTextReplacement("expanded")
            text("確定").performClick()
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
